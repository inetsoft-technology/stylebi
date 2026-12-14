/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.uql.tabular;

import inetsoft.uql.XDataSource;
import inetsoft.uql.util.Config;
import inetsoft.util.ThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/**
 * Derives a {@link TabularQuerySchema} — the parameters needed to build a query,
 * their types, their descriptions, and which of them apply when — from a
 * connector's query class.
 *
 * <p>Nothing here is connector-specific. Everything comes from three sources the
 * connector already provides:
 *
 * <ol>
 *    <li>reflection over {@code @Property}, which gives the authoritative set of
 *        settable parameters along with their types and validation;</li>
 *    <li>the {@code @View} layout, which gives descriptions resolved through the
 *        connector's resource bundle, grouping, and the format examples that sit
 *        beside a field as LABEL elements;</li>
 *    <li>probing, which gives the dependency matrix — see
 *        {@link #buildDependencyMatrix}.</li>
 * </ol>
 *
 * <p>Reflection and layout are combined rather than one being preferred: a class
 * that declares {@code @View} gets a tree covering only the properties that
 * annotation references, but any other {@code @Property} is still settable, so the
 * reflected set is the one that decides membership and the tree only enriches it.
 */
public class TabularSchemaExtractor {
   /**
    * Extracts the schema for a data source type, resolving the query class through
    * the connector's own classloader.
    *
    * @param dataSourceType the registered type key, e.g. {@code "Rest.GitHub"}
    *
    * @return the schema, or {@code null} if the type is not registered or its
    *         query class cannot be instantiated
    */
   public TabularQuerySchema extract(String dataSourceType) {
      try {
         Config config = Config.getConfig();
         String queryClass = config.getQueryClass(dataSourceType);

         if(queryClass == null) {
            LOG.debug("No query class registered for tabular type: {}", dataSourceType);
            return null;
         }

         // through the connector's classloader -- Class.forName would not find it
         Class<?> cls = config.getClass(dataSourceType, queryClass);
         TabularQuery prototype = (TabularQuery) cls.getDeclaredConstructor().newInstance();

         return extract(prototype, dataSourceType);
      }
      catch(Exception ex) {
         LOG.warn("Failed to extract tabular query schema for type: " + dataSourceType, ex);
         return null;
      }
   }

   /**
    * Extracts the schema from a query instance. The instance is read, and copies of
    * its class are created for probing, but the instance itself is not modified.
    */
   public TabularQuerySchema extract(TabularQuery prototype, String dataSourceType) {
      Class<?> cls = prototype.getClass();
      TabularQuerySchema schema = new TabularQuerySchema();
      schema.setDataSourceType(dataSourceType != null ? dataSourceType : prototype.getType());
      schema.setQueryClass(cls.getName());

      // reflection decides membership
      Map<String, TabularQuerySchema.Param> byName = new LinkedHashMap<>();

      for(PropertyMeta prop : TabularUtil.findProperties(cls)) {
         byName.put(prop.getName(), createParam(prop, new HashSet<>(), 0));
      }

      // the layout enriches, and gives the presentation order
      List<String> ordered = new ArrayList<>();
      TabularView root = new LayoutCreator().createLayout(prototype);
      enrich(root.getViews(), byName, ordered, schema.getNotes(), null, false);

      List<TabularQuerySchema.Param> params = new ArrayList<>();

      for(String name : ordered) {
         params.add(byName.get(name));
      }

      // properties the @View annotation never mentions are still settable
      for(Map.Entry<String, TabularQuerySchema.Param> e : byName.entrySet()) {
         if(!ordered.contains(e.getKey())) {
            params.add(e.getValue());
            schema.getUnreferencedParams().add(e.getKey());
         }
      }

      schema.setParams(params);
      schema.setDependencyMatrix(buildDependencyMatrix(cls, prototype.getDataSource(), params));

      return schema;
   }

   /**
    * Extracts the current, redacted connection-level configuration of a data source itself --
    * the {@code TabularDataSourceConfig} counterpart of {@link #extract(TabularQuery, String)},
    * which describes the QUERY built against it instead.
    *
    * <p>Same reflection {@link #extract(TabularQuery, String)} already runs
    * ({@link TabularUtil#findProperties}), pointed at {@code dataSource}'s own class rather than
    * a query class -- {@code TabularDataSource} subclasses declare their connection fields
    * (URL, host, tenant, whatever else) with the identical {@code @Property} annotation a query's
    * fields carry, so no per-connector code is needed here any more than in {@code extract}
    * itself. A property carrying {@code @Property(password = true)} never has its value read
    * into the response; only whether one is set. Credentials are also echoed through properties
    * that are not flagged (an inherited {@code getUser()} returning the API key, an unflagged
    * {@code apiKey}), so the secret values the data source holds -- flagged properties, secret
    * composite items, the credential's own secret getters, and unflagged properties whose name
    * ends in Key/Token/Secret/Password -- are collected first, and any other field or item
    * equal to (or, for 8+ character secrets, containing) one of them is masked the same way.
    *
    * @param dataSource the data source instance to describe. {@code null} is not accepted --
    *                    the caller resolves the path to an instance first, the same as every
    *                    other entry point in this package.
    *
    * @return the redacted configuration, or an empty field list if reflection finds nothing
    *         (a data source type with no {@code @Property}-annotated connection state).
    */
   public TabularDataSourceConfig extractDataSourceConfig(XDataSource dataSource) {
      TabularDataSourceConfig config = new TabularDataSourceConfig();
      config.setDataSourceType(dataSource.getType());

      List<TabularDataSourceConfig.Field> fields = new ArrayList<>();
      List<PropertyMeta> props = TabularUtil.findProperties(dataSource.getClass());
      Object[] values = new Object[props.size()];
      boolean[] passwords = new boolean[props.size()];
      boolean[] backstops = new boolean[props.size()];
      Set<String> secrets = new LinkedHashSet<>();

      // Pass 1: read every property once and collect the secret values the datasource holds,
      // wherever they are printed from. A credential is routinely echoed through a property that
      // was not flagged as a password (an inherited getUser() returning the API key, an unflagged
      // apiKey getter, an HttpParameter built without the secret flag), so masking only the flagged
      // property leaves the same value readable elsewhere.
      for(int i = 0; i < props.size(); i++) {
         PropertyMeta prop = props.get(i);
         Property property = prop.getProperty();
         passwords[i] = property != null && property.password();

         try {
            values[i] = prop.getValue(dataSource);
         }
         catch(Exception ex) {
            LOG.debug("Could not read '{}' off {}", prop.getName(), dataSource.getClass(), ex);
            values[i] = null;
         }

         Object value = values[i];

         if(value == null) {
            continue;
         }

         if(isCompositeValue(value)) {
            collectCompositeSecrets(
               value, passwords[i] || isAuthenticationProperty(prop.getName()), secrets);
         }
         else if(passwords[i]) {
            if(value instanceof CharSequence) {
               addSecret(secrets, value.toString());
            }
         }
         else if(SECRET_NAME.matcher(prop.getName()).matches() && value instanceof CharSequence &&
            !value.toString().isBlank())
         {
            backstops[i] = true;
            addSecret(secrets, value.toString());
         }
      }

      collectCredentialSecrets(dataSource, secrets);

      // Pass 2: build the fields, masking anything that is, or contains, a collected secret.
      for(int i = 0; i < props.size(); i++) {
         PropertyMeta prop = props.get(i);
         TabularDataSourceConfig.Field field = new TabularDataSourceConfig.Field();
         field.setName(prop.getName());
         field.setLabel(prop.getDisplayLabel());
         field.setPassword(passwords[i]);

         Object value = values[i];

         if(passwords[i]) {
            field.setConfigured(value != null && !isEmptyValue(value));
         }
         else if(isCompositeValue(value)) {
            applyComposite(field, value, prop.getName(), secrets);
         }
         else if(backstops[i] || value != null && containsSecret(String.valueOf(value), secrets)) {
            field.setPassword(true);
            field.setValue(null);
            field.setConfigured(true);
         }
         else {
            field.setValue(value == null ? null : String.valueOf(value));
         }

         fields.add(field);
      }

      config.setFields(fields);

      return config;
   }

   private static boolean isAuthenticationProperty(String name) {
      return name != null && name.toLowerCase(Locale.ROOT).startsWith("authentication");
   }

   private static void addSecret(Set<String> secrets, String value) {
      if(value != null && !value.isBlank()) {
         secrets.add(value);
      }
   }

   /**
    * Adds the values held by a composite property. With {@code all} every element counts (a
    * password or authentication property); otherwise only elements flagged secret do.
    */
   private static void collectCompositeSecrets(Object value, boolean all, Set<String> secrets) {
      if(value instanceof char[] chars) {
         if(all) {
            addSecret(secrets, new String(chars));
         }

         return;
      }

      if(value instanceof Map<?, ?> map) {
         if(all) {
            for(Object v : map.values()) {
               if(v instanceof CharSequence) {
                  addSecret(secrets, v.toString());
               }
            }
         }

         return;
      }

      List<Object> elements = elementsOf(value);

      if(elements == null) {
         return;
      }

      for(Object element : elements) {
         if(element instanceof HttpParameter param) {
            if(all || param.isSecret()) {
               addSecret(secrets, param.getValue());
            }
         }
         else if(all && (element instanceof String || element instanceof Number)) {
            addSecret(secrets, element.toString());
         }
      }
   }

   /**
    * Adds the secret values of the data source's credential. An explicit list of getters, not a
    * name pattern: a pattern over-collects (tokenUri, authorizationUri and the like are plain
    * endpoints) and over-masking those hides what the caller needs to see.
    */
   private static void collectCredentialSecrets(XDataSource dataSource, Set<String> secrets) {
      if(!(dataSource instanceof TabularDataSource<?> tabular)) {
         return;
      }

      Object credential;

      try {
         credential = tabular.getCredential();
      }
      catch(Exception ex) {
         LOG.debug("Could not read the credential off {}", dataSource.getClass(), ex);
         return;
      }

      if(credential == null) {
         return;
      }

      for(String getter : CREDENTIAL_SECRET_GETTERS) {
         try {
            Method method = credential.getClass().getMethod(getter);

            if(method.getReturnType() == String.class) {
               addSecret(secrets, (String) method.invoke(credential));
            }
         }
         catch(NoSuchMethodException ex) {
            // this credential type does not carry that field
         }
         catch(Exception ex) {
            LOG.debug("Could not read '{}' off {}", getter, credential.getClass(), ex);
         }
      }
   }

   /**
    * Equal to a secret (any length; over-masking on equality is harmless), or containing one of at
    * least {@link #MIN_CONTAINED_SECRET_LENGTH} characters ("Bearer token" and the like).
    */
   private static boolean containsSecret(String text, Set<String> secrets) {
      if(text == null || text.isBlank()) {
         return false;
      }

      for(String secret : secrets) {
         if(text.equals(secret) ||
            secret.length() >= MIN_CONTAINED_SECRET_LENGTH && text.contains(secret))
         {
            return true;
         }
      }

      return false;
   }

   private static boolean isCompositeValue(Object value) {
      return value != null && (value.getClass().isArray() || value instanceof Collection<?> ||
         value instanceof Map<?, ?> || value instanceof RestParameters);
   }

   private static List<Object> elementsOf(Object value) {
      if(value instanceof Collection<?> c && !(value instanceof List)) {
         return new ArrayList<>(c);
      }

      return TabularUtil.compositeElementsOf(value);
   }

   private static boolean isEmptyValue(Object value) {
      if(value instanceof char[] chars) {
         return chars.length == 0;
      }

      if(value instanceof Map<?, ?> map) {
         return map.isEmpty();
      }

      if(isCompositeValue(value)) {
         List<Object> elements = elementsOf(value);
         return elements == null || elements.isEmpty();
      }

      return String.valueOf(value).isBlank();
   }

   /**
    * Serialize an array/collection/map valued property as {@code items}, field by field. No
    * element's {@code toString} is ever called: {@link HttpParameter#toString} prints the value
    * even when the parameter is secret, and an unknown element type's is unknowable.
    */
   private static void applyComposite(TabularDataSourceConfig.Field field, Object value,
                                      String propertyName, Set<String> secrets)
   {
      if(value instanceof char[] chars) {
         field.setConfigured(chars.length > 0);
         return;
      }

      List<Map<String, Object>> items = new ArrayList<>();

      if(value instanceof Map<?, ?> map) {
         // Keys only: a map's values have no secret flag to consult.
         for(Object key : map.keySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", key instanceof CharSequence ? key.toString() : null);
            items.add(item);
         }
      }
      else {
         List<Object> elements = elementsOf(value);
         boolean authProperty = isAuthenticationProperty(propertyName);

         if(elements != null) {
            for(Object element : elements) {
               items.add(toItem(element, authProperty, secrets));
            }
         }
      }

      field.setItems(items);
   }

   private static Map<String, Object> toItem(Object element, boolean authProperty,
                                             Set<String> secrets)
   {
      Map<String, Object> item = new LinkedHashMap<>();

      if(element instanceof HttpParameter param) {
         // Every element of an authentication property is masked regardless of its own flag:
         // a credential typed into such a property without ticking "secret" is still a credential.
         boolean masked = param.isSecret() || authProperty ||
            containsSecret(param.getValue(), secrets);
         item.put("name", param.getName());
         item.put("type", param.getType() == null ? null : param.getType().name());
         item.put("secret", param.isSecret());

         if(masked) {
            item.put("value", null);
            item.put("configured", param.getValue() != null && !param.getValue().isBlank());
         }
         else {
            item.put("value", param.getValue());
         }
      }
      else if(element == null) {
         item.put("name", null);
      }
      else if(element instanceof String || element instanceof Number ||
         element instanceof Boolean || element instanceof Enum<?>)
      {
         if(containsSecret(element.toString(), secrets)) {
            item.put("value", null);
            item.put("configured", true);
         }
         else {
            item.put("value", element.toString());
         }
      }
      else {
         // Unknown element type (including nested arrays): name only, never its value or toString.
         item.put("name", element.getClass().isArray() ? null :
            TabularUtil.compositeElementName(element));
      }

      return item;
   }

   /**
    * Of the named parameters, those that do not apply to the query as it currently stands.
    *
    * <p>The counterpart of the dependency matrix, asked of one configured query rather than of a
    * class: it answers "given what is already set, is this parameter read?". Setting one that is
    * not is the failure mode a caller cannot see — the value is stored on the bean and never looked
    * at, so the request goes out as though it had never been given and the result is a plausible
    * wrong answer rather than an error.
    *
    * <p>A name this class does not recognize is not reported here. Whether a parameter exists is a
    * different question from whether it applies, and the caller checks it against the schema.
    */
   public Set<String> findInapplicable(TabularQuery query, Collection<String> names) {
      Set<String> inapplicable = new LinkedHashSet<>();

      if(names == null || names.isEmpty()) {
         return inapplicable;
      }

      try {
         TabularView root = new LayoutCreator().createLayout(query);
         Probe visible = evaluate(root, query);

         for(String name : names) {
            // Only parameters the layout actually places can be judged. One the @View annotation
            // never references has no visibility condition to evaluate, so there is no ground to
            // call it inapplicable.
            if(visible.known.contains(name) && !visible.allVisible.contains(name)) {
               inapplicable.add(name);
            }
         }
      }
      catch(Exception ex) {
         // Reporting nothing is the safe direction: this check exists to warn, and a check that
         // could not run must not turn into a claim that every parameter is wrong.
         LOG.debug("Failed to evaluate parameter applicability for " + query.getClass(), ex);
      }

      return inapplicable;
   }

   /**
    * Builds the map from an enumerated parameter's value to the parameters that
    * value turns on.
    *
    * <p>This is done by probing rather than by reading the connector's source. For
    * each candidate value, a throwaway query is created, the value is set, a layout
    * is built, and {@link TabularUtil#callViewMethods} is asked to evaluate the
    * visibility conditions. That call only invokes {@code visibleMethod} and
    * {@code enabledMethod}, so probing stays local: it does not fetch dropdown
    * contents and does not reach the network.
    *
    * <p>Probing beats parsing the condition methods because it reports what those
    * methods actually return. A condition that ORs two cases, or that reads a
    * second parameter as well, needs no special handling here — it simply produces
    * the answer it produces.
    *
    * <p>Two passes. The first varies one parameter at a time. Any parameter that is
    * conditional but never appeared in that pass is gated on a combination rather
    * than a single value, so a second pass varies pairs, looking only for those.
    * Parameters that stay visible across every value of an axis are dropped from
    * that axis: they are not gated on it.
    */
   Map<String, Map<String, List<String>>> buildDependencyMatrix(
      Class<?> cls, XDataSource dataSource, List<TabularQuerySchema.Param> params)
   {
      Map<String, Map<String, List<String>>> matrix = new LinkedHashMap<>();
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(cls);
      List<Axis> axes = findAxes(params);

      // A property whose setter has already failed to return once is not offered to probe() again
      // -- see poison(). Removed from the list rather than skipped in the loop below, because the
      // second pass reads this same list to find its inner axes and must not reach it either.
      //
      // This covers what was poisoned BEFORE this call. An axis poisoned by the first pass below is
      // still in the list, so the second pass checks again for itself.
      axes.removeIf(axis -> isPoisoned(pmap, axis.name));

      Probe baseline = probe(cls, dataSource, Collections.emptyMap());

      if(axes.isEmpty() || baseline == null) {
         return matrix;
      }

      Map<String, Map<String, List<String>>> firstPass = new LinkedHashMap<>();

      for(Axis axis : axes) {
         Map<String, Set<String>> raw = new LinkedHashMap<>();

         for(Object value : axis.values) {
            Probe result = probe(cls, dataSource, Collections.singletonMap(axis.name, value));

            if(result == null || isSelfGating(axis.name, baseline, result)) {
               raw = null;
               break;
            }

            raw.put(String.valueOf(value), result.conditionalVisible);
         }

         Map<String, List<String>> gated = dropUngated(raw);

         if(!gated.isEmpty()) {
            firstPass.put(axis.name, gated);
         }
      }

      matrix.putAll(firstPass);
      addCombinationGates(cls, dataSource, params, axes, pmap, firstPass, matrix);

      return matrix;
   }

   /**
    * Second probing pass, for parameters gated on two values at once.
    *
    * <p>Rather than trying every pair of parameters, this follows the shape such a
    * gate actually has: the second parameter is itself only relevant under the
    * first. A link relation matters only for a link-header link parameter, and a
    * link parameter matters only under link pagination — so the pairs worth trying
    * are exactly those the first pass already found, combined with the enumerated
    * parameters that same value turns on. That keeps this to a few dozen probes
    * instead of a combinatorial sweep, and it looks precisely where a second-level
    * gate can be.
    *
    * <p>A parameter gated on three conditions at once, or on two unrelated ones,
    * is still missed. It then appears in the schema as conditional, with a
    * visibility method and no matrix entry — which says "this applies sometimes,
    * and the condition is not described here" rather than claiming it never
    * applies.
    */
   private void addCombinationGates(Class<?> cls, XDataSource dataSource,
                                    List<TabularQuerySchema.Param> params, List<Axis> axes,
                                    Map<String, PropertyMeta> pmap,
                                    Map<String, Map<String, List<String>>> firstPass,
                                    Map<String, Map<String, List<String>>> matrix)
   {
      Set<String> reached = new HashSet<>();
      firstPass.values().forEach(rows -> rows.values().forEach(reached::addAll));

      Set<String> unreached = new LinkedHashSet<>();

      for(TabularQuerySchema.Param param : params) {
         if(param.isConditional() && !reached.contains(param.getName())) {
            unreached.add(param.getName());
         }
      }

      if(unreached.isEmpty()) {
         return;
      }

      Map<String, Axis> byName = new HashMap<>();
      axes.forEach(axis -> byName.put(axis.name, axis));

      for(Map.Entry<String, Map<String, List<String>>> outer : firstPass.entrySet()) {
         Axis outerAxis = byName.get(outer.getKey());

         if(outerAxis == null) {
            continue;
         }

         for(Map.Entry<String, List<String>> row : outer.getValue().entrySet()) {
            // The matrix is keyed by the value's TEXT, because it is published as JSON. Setting a
            // property needs the value itself: handed "true" for a boolean setter, the reflective
            // invocation fails, PropertyMeta.setValue swallows it, and the probe runs with the
            // outer axis still at its default -- so every gate under a boolean outer axis would be
            // missed, silently and while looking like there was nothing to find.
            Object outerValue = valueFor(outerAxis, row.getKey());

            if(outerValue == null) {
               continue;
            }

            for(String gatedName : row.getValue()) {
               Axis inner = byName.get(gatedName);

               if(inner == null || unreached.isEmpty()) {
                  continue;
               }

               Map<String, List<String>> found = new LinkedHashMap<>();

               for(Object value : inner.values) {
                  // Poison is checked HERE, per value, rather than being left to the list this
                  // reads having been filtered. That filter ran before the first pass, and this is
                  // where an axis hidden at baseline is first reached at all -- probe0 declines to
                  // write it while its panel is shut, so the first pass never enters its setter and
                  // never poisons it. What did not return is the PROPERTY, not one of its values,
                  // so the remaining values are abandoned with it, and so is every later outer row
                  // that reveals the same property. Without this, one broken setter strands a
                  // thread per revealing axis instead of one for the life of the process.
                  if(isPoisoned(pmap, inner.name)) {
                     break;
                  }

                  Map<String, Object> combo = new LinkedHashMap<>();
                  combo.put(outer.getKey(), outerValue);
                  combo.put(inner.name, value);
                  Probe result = probe(cls, dataSource, combo);

                  if(result == null) {
                     continue;
                  }

                  Set<String> visible = result.conditionalVisible;
                  visible.retainAll(unreached);

                  if(!visible.isEmpty()) {
                     found.put(outer.getKey() + "=" + row.getKey() + " & " +
                                  inner.name + "=" + value,
                               new ArrayList<>(visible));
                  }
               }

               if(!found.isEmpty()) {
                  matrix.put(outer.getKey() + " & " + inner.name, found);
                  found.values().forEach(unreached::removeAll);
               }
            }
         }
      }
   }

   /**
    * The axis value whose text is the given matrix key.
    *
    * <p>Matched by text rather than carried alongside because the matrix is what gets published,
    * and giving its rows a second, object-valued shadow copy purely to re-probe them would be one
    * more thing to keep in step.
    *
    * @return the value, or {@code null} if no value of this axis has that text.
    */
   private Object valueFor(Axis axis, String text) {
      for(Object value : axis.values) {
         if(String.valueOf(value).equals(text)) {
            return value;
         }
      }

      return null;
   }

   /**
    * Whether setting a parameter is what makes that parameter itself appear.
    *
    * <p>Some setters have side effects beyond the property — growing the list a
    * panel's visibility is computed from, for instance. Probing such a parameter
    * reports its own panel turning on, along with every sibling in it, and reads as
    * "this parameter gates its neighbours" when nothing of the sort is true: the
    * real gate is elsewhere, usually a button. Comparing against the baseline
    * catches it, and the axis is dropped rather than described wrongly.
    */
   private boolean isSelfGating(String axis, Probe baseline, Probe result) {
      return !baseline.allVisible.contains(axis) && result.allVisible.contains(axis);
   }

   /**
    * Sets the given values on a fresh query and evaluates the visibility conditions.
    *
    * <p>Run on a pooled thread under a deadline. Every value a probe writes reaches a connector's
    * own setter, and a setter is ordinary code in a plugin jar this class cannot audit -- there are
    * eighty-nine of them -- so the call is a trust boundary rather than a local method call.
    * Without a deadline, a setter that does not return takes the request thread with it, and on a
    * path whose caller retries, one such setter costs a thread per attempt.
    *
    * @return what is visible under those values, or {@code null} if the probe could
    *         not be run
    */
   private Probe probe(Class<?> cls, XDataSource dataSource, Map<String, Object> values) {
      // Connector code runs on the pool thread, so the caller's context has to travel with it --
      // the same reason callEditorMethods hands its principal to the threads it starts. The
      // principal is all that travels: the one reader of TabularUtil's session id is
      // callButtonMethods, and a probe never calls it.
      Principal principal = ThreadContext.getContextPrincipal();
      Future<Probe> task = PROBES.submit(() -> {
         ThreadContext.setContextPrincipal(principal);

         try {
            return probe0(cls, dataSource, values);
         }
         finally {
            // A pooled thread outlives the probe, and a principal left on it would answer for
            // whoever borrows it next.
            ThreadContext.setContextPrincipal(null);
         }
      });

      try {
         return task.get(probeTimeoutMs, TimeUnit.MILLISECONDS);
      }
      catch(TimeoutException ex) {
         // Best-effort: a setter looping with no blocking call in it offers the interrupt nowhere
         // to land, and Thread.stop is gone. What bounds the damage is poison(), not this.
         task.cancel(true);
         poison(cls, values);
         return null;
      }
      catch(InterruptedException ex) {
         // Same signal as the timeout branch, for the same reason: if the setter really is stuck,
         // the pooled thread is lost either way and an interrupt is the only thing left to offer a
         // BLOCKING one. Not poisoned, though -- an interrupt says the waiter was told to stop, not
         // that the setter would never have returned, and poisoning on that would drop an axis for
         // the life of the process over a shutdown.
         task.cancel(true);
         Thread.currentThread().interrupt();
         return null;
      }
      catch(ExecutionException ex) {
         LOG.debug("Failed to probe visibility for {} with {}", cls.getName(), values,
                   ex.getCause());
         return null;
      }
   }

   /**
    * One probe, as it runs on the pool thread.
    *
    * <p>Two rules govern the writes, and both follow the interactive path's intent rather than
    * being invented here. A value is applied only where the layout does not place that parameter at
    * all or currently shows it -- the question {@link TabularUtil#setValuesToBean} asks when a
    * dialog submits a form. And values are applied ONE AT A TIME with the conditions re-evaluated in
    * between -- what the dialog's refresh round trip does.
    *
    * <p>Both matter because a setter is not a pure function of its argument. {@link #isSelfGating}
    * already records the family: setters that grow the list a panel's visibility is computed from.
    * Reached in a state no dialog can produce -- a value written into a field that is not on
    * screen, on an instance where nothing else has been set -- such a setter can do considerably
    * worse than mislead, up to not returning at all.
    *
    * <p>Applying one value at a time is also the only order in which {@link #addCombinationGates}
    * can work: its second parameter is by definition not shown until the first has been applied,
    * so a single combined write would silently drop it.
    *
    * <p>The visibility question is answered STRICTLY here, and that is where this parts company
    * with {@code setValuesToBean}: that method reads the per-node {@code TabularView#isVisible}
    * flag, while this reads the ancestor-aware walk {@link #collectVisible} performs.
    * {@code LayoutCreator} sets the flag true on every node it builds and {@code callVisibleMethod}
    * does not propagate a false down, so a field inside a hidden panel reports itself visible --
    * and the case that motivated this rule is exactly such a field. The per-node flag is the right
    * question for a form the user was looking at; it is not enough for one nobody rendered.
    */
   private Probe probe0(Class<?> cls, XDataSource dataSource, Map<String, Object> values)
      throws Exception
   {
      Object probe = cls.getDeclaredConstructor().newInstance();

      // The probe has to stand where the real query stands. A visibility condition may read the
      // data source -- a connector varies what it offers by which account it is pointed at --
      // and a probe built without one would answer for a query nobody is going to run.
      if(dataSource != null && probe instanceof TabularQuery) {
         ((TabularQuery) probe).setDataSource(dataSource);
      }

      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(cls);
      TabularView root = new LayoutCreator().createLayout(probe);
      Probe state = evaluate(root, probe);

      for(Map.Entry<String, Object> e : values.entrySet()) {
         PropertyMeta prop = pmap.get(e.getKey());

         if(prop == null) {
            return null;
         }

         // Placed by the layout but not currently shown: this value cannot be applied, so there is
         // no state to report. Answering null is right rather than merely safe -- reporting the
         // baseline instead would describe an axis that was never varied as one that gates nothing.
         if(state.known.contains(e.getKey()) && !state.allVisible.contains(e.getKey())) {
            return null;
         }

         prop.setValue(probe, e.getValue());
         state = evaluate(root, probe);
      }

      values.keySet().forEach(state.conditionalVisible::remove);

      return state;
   }

   /**
    * Evaluates the connector's visibility conditions against the bean as it stands, and reports
    * what they show.
    *
    * <p>Only {@code visibleMethod} and {@code enabledMethod} are invoked, which is what keeps this
    * local: it does not resolve dropdown contents and does not reach the network.
    */
   private Probe evaluate(TabularView root, Object bean) {
      TabularUtil.callViewMethods(root.getViews(), bean);

      Probe out = new Probe();
      collectVisible(root.getViews(), true, false, out);

      return out;
   }

   /**
    * Records that a setter did not return, so the property it belongs to is never probed again.
    *
    * <p>Keyed on the class that DECLARES the setter rather than on the query class being probed. A
    * setter inherited by every REST connector is then one entry instead of one per connector, so
    * the threads such a setter strands are bounded by how many broken setters exist rather than by
    * how many data sources anyone happens to ask about.
    *
    * <p>Only the value applied LAST is blamed. {@link #addCombinationGates} applies its outer value
    * first, and an outer axis has already completed a probe of its own in the first pass -- an axis
    * whose setter hangs is poisoned and dropped before the pair pass can reach it. So when a
    * two-value probe times out, what hung is the value applied second.
    */
   private void poison(Class<?> cls, Map<String, Object> values) {
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(cls);
      String name = null;

      for(String candidate : values.keySet()) {
         name = candidate;
      }

      PropertyMeta prop = name == null ? null : pmap.get(name);
      String key = prop == null ? null : poisonKey(prop, name);

      if(key != null) {
         POISONED.add(key);
      }

      LOG.warn("A tabular query setter did not return within {}ms while probing {} with {}. Its " +
               "thread cannot be reclaimed, so {} is not probed again in this process; whatever " +
               "it gates is left undescribed rather than guessed.",
               probeTimeoutMs, cls.getName(), values, key != null ? key : name);
   }

   private static boolean isPoisoned(Map<String, PropertyMeta> pmap, String name) {
      PropertyMeta prop = pmap.get(name);
      return prop != null && POISONED.contains(poisonKey(prop, name));
   }

   private static String poisonKey(PropertyMeta prop, String name) {
      Method setter = prop.getDescriptor().getWriteMethod();

      return (setter == null ? "?" : setter.getDeclaringClass().getName()) + "#" + name;
   }

   /**
    * FOR TESTS: shortens the deadline, so a case about a setter that does not return costs
    * milliseconds instead of seconds.
    */
   static void setProbeTimeout(long ms) {
      probeTimeoutMs = ms;
   }

   /** FOR TESTS: forgets which setters have hung, so one case cannot decide the next one. */
   static void clearPoisoned() {
      POISONED.clear();
   }

   /**
    * A view is only really shown when every panel containing it is shown too, so
    * visibility is carried down rather than read off each node. The same applies to
    * being conditional: a field with no condition of its own inside a conditional
    * panel is still conditional.
    */
   private void collectVisible(TabularView[] views, boolean ancestorVisible,
                               boolean ancestorConditional, Probe out)
   {
      if(views == null) {
         return;
      }

      for(TabularView view : views) {
         String method = view.getVisibleMethod();
         boolean conditional = ancestorConditional || method != null && !method.isEmpty();
         boolean visible = ancestorVisible && view.isVisible();

         if(view.getEditor() != null && view.getValue() != null) {
            out.known.add(view.getValue());

            if(visible) {
               out.allVisible.add(view.getValue());

               // a parameter with no condition anywhere above it applies regardless, so
               // listing it under every value of an axis would say nothing
               if(conditional) {
                  out.conditionalVisible.add(view.getValue());
               }
            }
         }

         collectVisible(view.getViews(), visible, conditional, out);
      }
   }

   /**
    * Keeps only the parameters an axis actually gates. One that is visible for
    * every value of the axis is visible for reasons of its own, and saying it
    * depends on the axis would be wrong.
    */
   private Map<String, List<String>> dropUngated(Map<String, Set<String>> raw) {
      Map<String, List<String>> gated = new LinkedHashMap<>();

      if(raw == null || raw.isEmpty()) {
         return gated;
      }

      Set<String> everywhere = null;

      for(Set<String> visible : raw.values()) {
         if(everywhere == null) {
            everywhere = new HashSet<>(visible);
         }
         else {
            everywhere.retainAll(visible);
         }
      }

      for(Map.Entry<String, Set<String>> e : raw.entrySet()) {
         List<String> names = new ArrayList<>(e.getValue());
         names.removeAll(everywhere);
         gated.put(e.getKey(), names);
      }

      boolean any = gated.values().stream().anyMatch(names -> !names.isEmpty());

      return any ? gated : new LinkedHashMap<>();
   }

   /**
    * The parameters worth varying: those with a fixed set of values. Booleans count
    * — they gate as often as enumerations do. Values fetched at runtime do not,
    * since they are not known here.
    */
   private List<Axis> findAxes(List<TabularQuerySchema.Param> params) {
      List<Axis> axes = new ArrayList<>();

      for(TabularQuerySchema.Param param : params) {
         boolean runtimeTags = param.getTagsMethod() != null && !param.getTagsMethod().isEmpty();

         if(!param.getTags().isEmpty() && !runtimeTags) {
            axes.add(new Axis(param.getName(), new ArrayList<Object>(param.getTags())));
         }
         else if("boolean".equals(param.getJavaType()) ||
                 Boolean.class.getName().equals(param.getJavaType()))
         {
            axes.add(new Axis(param.getName(), Arrays.<Object>asList(Boolean.TRUE, Boolean.FALSE)));
         }
      }

      return axes;
   }

   private TabularQuerySchema.Param createParam(PropertyMeta prop, Set<Class<?>> seen, int depth) {
      TabularQuerySchema.Param param = new TabularQuerySchema.Param();
      param.setName(prop.getName());
      param.setLabel(prop.getDisplayLabel());

      Class<?> type = prop.getDescriptor().getPropertyType();
      param.setJavaType(type == null ? null : type.getName());

      Property property = prop.getProperty();

      if(property != null) {
         param.setRequired(property.required());
         param.setPassword(property.password());
         param.setMin(Double.isNaN(property.min()) ? null : property.min());
         param.setMax(Double.isNaN(property.max()) ? null : property.max());
         param.setPattern(Arrays.asList(property.pattern()));
      }

      PropertyEditor editor = prop.getEditor();

      if(editor != null) {
         param.setTags(Arrays.asList(editor.tags()));
         param.setTagLabels(Arrays.asList(editor.labels()));
         param.setTagsMethod(emptyToNull(editor.tagsMethod()));
         param.setDependsOn(Arrays.asList(editor.dependsOn()));
         param.setEnabledMethod(emptyToNull(editor.enabledMethod()));
      }

      param.setElementParams(extractElementParams(type, seen, depth));

      return param;
   }

   /**
    * A parameter can hold a composite, or a list of them — an HTTP parameter, a
    * query parameter, a column definition. Filling one in means filling in its own
    * parameters, so they are described here too.
    */
   private List<TabularQuerySchema.Param> extractElementParams(Class<?> type, Set<Class<?>> seen,
                                                               int depth)
   {
      List<TabularQuerySchema.Param> elements = new ArrayList<>();

      if(type == null || depth >= MAX_NESTING) {
         return elements;
      }

      Class<?> element = type.isArray() ? type.getComponentType() : type;

      if(isScalar(element) || !seen.add(element)) {
         return elements;
      }

      try {
         for(PropertyMeta prop : TabularUtil.findProperties(element)) {
            elements.add(createParam(prop, seen, depth + 1));
         }
      }
      catch(Exception ex) {
         LOG.debug("Failed to describe element type: " + element.getName(), ex);
      }

      return elements;
   }

   /**
    * Walks the layout to attach what only the layout knows: the bundle-resolved
    * description, the panel a parameter sits in, its visibility condition, and the
    * examples placed beside it.
    *
    * <p>A LABEL is attached to the field it follows, which is where it is rendered
    * and what it is written to explain. One that follows no field is kept as a note
    * on the schema instead of being dropped.
    */
   private void enrich(TabularView[] views, Map<String, TabularQuerySchema.Param> byName,
                       List<String> ordered, List<String> notes, String group,
                       boolean ancestorConditional)
   {
      if(views == null) {
         return;
      }

      TabularQuerySchema.Param previous = null;

      for(TabularView view : views) {
         String method = view.getVisibleMethod();
         boolean conditional = ancestorConditional || method != null && !method.isEmpty();

         if(view.getType() == ViewType.LABEL) {
            String text = view.getDisplayLabel() != null ? view.getDisplayLabel() : view.getText();

            if(text != null && !text.isEmpty()) {
               if(previous != null) {
                  previous.getHints().add(text);
               }
               else {
                  notes.add(text);
               }
            }

            continue;
         }

         String name = view.getValue();
         TabularQuerySchema.Param param = name == null ? null : byName.get(name);

         if(param != null && view.getEditor() != null) {
            if(!ordered.contains(name)) {
               ordered.add(name);
            }

            if(view.getDisplayLabel() != null && !view.getDisplayLabel().isEmpty()) {
               param.setLabel(view.getDisplayLabel());
            }

            param.setGroup(group);
            param.setVisibleMethod(emptyToNull(method));
            param.setConditional(conditional);
            param.setRequired(param.isRequired() || view.isRequired());
            param.setEditorType(name(view.getEditor().getType()));
            param.setEditorSubtype(name(view.getEditor().getSubtype()));
            previous = param;
         }

         String childGroup = group;

         if(view.getType() == ViewType.PANEL) {
            String text = view.getDisplayLabel() != null ? view.getDisplayLabel() : view.getText();
            childGroup = text != null && !text.isEmpty() ? text : group;
         }

         enrich(view.getViews(), byName, ordered, notes, childGroup, conditional);
      }
   }

   private static boolean isScalar(Class<?> cls) {
      return cls == null || cls.isPrimitive() || cls.isEnum() || cls == String.class ||
         Number.class.isAssignableFrom(cls) || cls == Boolean.class || cls == Character.class ||
         cls == File.class || Date.class.isAssignableFrom(cls) || cls.getName().startsWith("java.");
   }

   /**
    * Whether a property type is a composite -- built from its own further settable fields --
    * rather than a plain, directly-writable value. {@code java.io.File} is scalar under
    * {@link #isScalar}, so it never answers {@code true} here; a file-typed property is handled
    * as its own, separate case (a string path resolved against the connector's root folder).
    */
   public static boolean isCompositeType(Class<?> cls) {
      return !isScalar(cls);
   }

   private String name(Enum<?> value) {
      return value == null ? null : value.name();
   }

   private String emptyToNull(String value) {
      return value == null || value.isEmpty() ? null : value;
   }

   /**
    * One parameter to vary while probing, and the values to try.
    */
   private static final class Axis {
      Axis(String name, List<Object> values) {
         this.name = name;
         this.values = values;
      }

      private final String name;
      private final List<Object> values;
   }

   /**
    * What one probe saw.
    */
   private static final class Probe {
      /** every parameter the layout places, whether or not it is currently shown */
      private final Set<String> known = new LinkedHashSet<>();
      private final Set<String> allVisible = new LinkedHashSet<>();
      private final Set<String> conditionalVisible = new LinkedHashSet<>();
   }

   private static final int MAX_NESTING = 2;

   /**
    * How long one probe may run before the axis it was probing is abandoned.
    *
    * <p>A probe is reflection over an in-memory bean, so a connector that behaves finishes in
    * microseconds. The bound is this loose because the only thing it has to separate is "slow"
    * from "never returns": a setter that genuinely took a second would still be a defect worth
    * surfacing rather than a case worth accommodating.
    */
   private static final long DEFAULT_PROBE_TIMEOUT_MS = 2000;

   private static volatile long probeTimeoutMs = DEFAULT_PROBE_TIMEOUT_MS;

   /**
    * Probes run here rather than on the caller's thread, so one that does not return can be
    * abandoned.
    *
    * <p>Cached rather than fixed. An abandoned probe keeps its thread for the life of the process
    * -- a tight loop in a setter offers the interrupt nowhere to land, and Thread.stop was removed
    * in JDK 20 -- so a fixed pool would be consumed by exactly the failures this exists to
    * survive. The leak is bounded by {@link #POISONED} instead: a property is probed at most once
    * after it hangs.
    */
   private static final ExecutorService PROBES = Executors.newCachedThreadPool(runnable -> {
      Thread thread = new Thread(runnable, "TabularSchemaProbe");
      thread.setDaemon(true);

      return thread;
   });

   /** Setters that did not return, keyed by declaring class -- see {@link #poison}. */
   private static final Set<String> POISONED = ConcurrentHashMap.newKeySet();

   private static final int MIN_CONTAINED_SECRET_LENGTH = 8;

   /**
    * Names of unflagged scalar properties that hold a credential. Anchored on purpose: tokenUri,
    * tokenExpiration and tokenPattern are not secrets.
    */
   private static final Pattern SECRET_NAME = Pattern.compile(
      "^(?:.*(?:Key|Token|Secret|Password)|[pP]assword|[tT]oken|[sS]ecret)$");

   private static final List<String> CREDENTIAL_SECRET_GETTERS = List.of(
      "getApiKey", "getApiToken", "getApiSecret", "getSiteToken", "getAccountToken",
      "getSecretKey", "getAuthorizationToken", "getClientKey", "getClientSecret",
      "getAccessToken", "getRefreshToken", "getPassword", "getSecurityToken", "getToken",
      "getOauthToken", "getTokenSecret", "getConsumerKey", "getConsumerSecret",
      "getAccountKey", "getAuthorizationCode");

   private static final Logger LOG = LoggerFactory.getLogger(TabularSchemaExtractor.class);
}
