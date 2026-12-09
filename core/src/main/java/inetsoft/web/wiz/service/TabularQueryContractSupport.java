/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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

package inetsoft.web.wiz.service;

import inetsoft.uql.tabular.DerivedRequestBodyQuery;
import inetsoft.uql.tabular.PropertyMeta;
import inetsoft.uql.tabular.TabularQuery;
import inetsoft.uql.tabular.TabularQuerySchema;
import inetsoft.uql.tabular.TabularSchemaExtractor;
import inetsoft.uql.tabular.TabularUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The one general routine for filling a {@link TabularQuery}'s bean properties from a flat,
 * connector-agnostic {@code queryParams} map -- by the connector's own property names, using
 * only declarative metadata (@Property/@PropertyEditor) the connector already publishes.
 *
 * <p>Replaces {@code TabularEndpointBindingSupport}'s five hand-written, kind-specific methods
 * (one per: endpoint selection, custom suffix, named-connector lookup chain, custom lookup
 * chain) with three general capabilities driven off that same metadata -- composite-by-name
 * filling (Kind A only, see {@link #fillNamedSkeleton}), {@code dependsOn} topological
 * ordering, and {@code tagsMethod} candidate validation -- plus two narrow, name-pattern rules
 * that have no declarative equivalent (custom lookup URL placeholder validation, POST refusal)
 * and one type-based rule (a {@code java.io.File} property accepts a string path).
 *
 * <p>Shared by the SAME two callers {@code TabularEndpointBindingSupport} was:
 * {@code WorksheetTableService.buildTabularTable} (wiz-services' {@code /api/wiz/ws/table}
 * write path) and {@code WorksheetAgentController.addTabularTable} (the composer MCP plugin's
 * own {@code add_table} op) -- so "how to fill a connector-agnostic query via reflection" has
 * exactly one implementation instead of two independently-drifting copies.</p>
 *
 * <p>Every write here is read back before being trusted. A connector's setter is free to
 * silently no-op on bad input (an unknown lookup name, a name mismatch on a composite whose
 * setter compares by position) rather than throw -- exactly the "tool accepted malformed input
 * and produced a plausible-but-wrong result" failure mode this codebase's plugin testing
 * principle calls out. Reading every write back is what turns that silent failure into a loud
 * one.</p>
 */
public final class TabularQueryContractSupport {

   private TabularQueryContractSupport() {}

   private static final String TEMPLATE_ENDPOINT_PROPERTY = "templateEndpt";

   /**
    * Fill {@code query}'s bean properties from {@code queryParams}, by the connector's own
    * property names.
    *
    * <p>{@code schema} MUST be {@code new TabularSchemaExtractor().extract(query,
    * dataSourceType)} against the SAME {@code query} instance -- its {@code params} list order
    * is the only reliable tie-break for the topological sort below: {@code pmap} is an
    * unordered {@code HashMap}, and {@code java.beans.Introspector}'s descriptor order is not
    * guaranteed to be declaration order, whereas the schema's params list is explicitly built in
    * {@code @View} declaration order.</p>
    *
    * <p>TWO-LAYER VALIDATION BOUNDARY, restated because getting it backwards produces the
    * single most confusing failure this contract can produce. Everything through step 3 (the
    * topological sort) validates TOP-LEVEL names against {@code schema}/{@code pmap}, which
    * needs no live query state. Everything from there down validates NESTED keys against a
    * composite SKELETON that only exists correctly once that param's own {@code dependsOn}
    * prerequisites were written in an EARLIER iteration of the same loop -- guaranteed by the
    * topological order, never by iteration order over {@code queryParams} itself. A composite
    * skeleton derives its legal key set from whatever else is currently set on the bean; reading
    * it before its prerequisite is set returns a skeleton built for nothing, and every nested
    * key the caller sent would be reported UNKNOWN when the real problem is that the
    * prerequisite was never set (or was rejected earlier in the same request).</p>
    *
    * @return a redacted, human-readable description of what was set -- for the empty-columns
    *         error message the caller builds if the query still returns no data.
    */
   public static String applyQueryContract(TabularQuery query, Map<String, PropertyMeta> pmap,
                                            TabularQuerySchema schema,
                                            Map<String, Object> queryParams, String dsName)
      throws Exception
   {
      if(queryParams == null || queryParams.isEmpty()) {
         throw new IllegalArgumentException(
            "tabularSource.queryParams is required -- it is the whole of what addresses the " +
            "data. Ask GET /api/wiz/tabular/query-schema for the names this data source accepts.");
      }

      // templateEndpt is only a dialog-side convenience: the Composer's "Apply Endpoint Template"
      // button (a @Button METHOD, applyEndpointTemplate) copies the template's URL and pagination
      // into the query. Writing the property alone changes nothing, so accepting it would return
      // page 1 only, with no signal -- refuse it by name instead (bug #81842).
      Object template = queryParams.get(TEMPLATE_ENDPOINT_PROPERTY);

      if(template != null && !text(template).isBlank()) {
         throw new IllegalArgumentException(
            "'" + TEMPLATE_ENDPOINT_PROPERTY + "' (" + text(template) + ") is not supported: an " +
            "endpoint template is only applied by the Composer's 'Apply Endpoint Template' " +
            "button, so setting it here would change nothing. Set 'customEndpt' (the URL suffix) " +
            "and the pagination properties (paginationType, linkParamValue, ...) directly " +
            "instead.");
      }

      List<String> unknownTop = new ArrayList<>();

      for(String name : queryParams.keySet()) {
         if(schema.getParam(name) == null) {
            unknownTop.add(name);
         }
      }

      if(!unknownTop.isEmpty()) {
         throw new IllegalArgumentException(
            "'" + String.join("', '", unknownTop) + "' is not a parameter of data source '" +
            dsName + "'. It accepts: " + String.join(", ", new TreeSet<>(pmap.keySet())) + ".");
      }

      // A SCALAR param that is unconditionally required (isRequired(), never "required once some
      // other value is chosen" -- see TabularQuerySchema.Param#isRequired's own javadoc) but
      // simply absent from queryParams was never checked here: the loop below only ever iterates
      // queryParams.keySet(), so a key nobody sent is a key nobody's absence is ever noticed for.
      // Collected as one report, not one round trip per missing field, matching every other
      // "report everything wrong before making a live call" check in this file.
      //
      // Composite-typed params (Kind A, e.g. "parameters") are deliberately excluded, and this
      // leaves a KNOWN, NOT-CLOSED gap: a composite marked required=true that is omitted from
      // queryParams ENTIRELY is caught by nothing -- not this check (excluded here) and not
      // fillNamedSkeleton below (which only ever visits keys the caller actually supplied). This
      // is a pre-existing gap, not introduced by this change, and is left open deliberately
      // rather than closed unconditionally: a composite's required-ness is frequently
      // endpoint-/choice-dependent (e.g. an endpoint with no required path parameters has nothing
      // to fill), and this static, top-level annotation has no way to distinguish "always
      // required" from "required once some endpoint/value is chosen" the way isConditional() does
      // for simple visibility gates. Requiring the composite KEY itself to always be present
      // would reject callers who correctly omitted an empty/inapplicable one -- see
      // FakeNamedConnectorQuery#getParameters and TabularQueryContractSupportTest's
      // setsEndpointAndBuildsSuffix-family tests, which supply "endpoint" with no "parameters"
      // key and correctly expect success. Closing this gap properly would need per-endpoint-aware
      // validation this check doesn't have the context to do.
      List<String> missingRequired = new ArrayList<>();

      for(TabularQuerySchema.Param param : schema.getParams()) {
         if(!param.isRequired()) {
            continue;
         }

         PropertyMeta prop = pmap.get(param.getName());
         Class<?> type = prop == null ? null : prop.getDescriptor().getPropertyType();

         if(type != null && TabularSchemaExtractor.isCompositeType(type)) {
            continue;
         }

         Object value = queryParams.get(param.getName());

         if(value == null || (value instanceof String s && s.isBlank())) {
            missingRequired.add(param.getName());
         }
      }

      if(!missingRequired.isEmpty()) {
         throw new IllegalArgumentException(
            "'" + dsName + "' requires " + String.join(", ", missingRequired) +
            " -- queryParams is missing " + (missingRequired.size() == 1 ? "it" : "them") + ".");
      }

      validateCustomLookupUrls(queryParams);

      List<String> order = topologicalSort(queryParams.keySet(), schema, dsName);
      List<String> applied = new ArrayList<>();

      // A GraphQL query is POST-only in practice (monday.com answers a GET with 404), so a caller
      // that did not name requestType gets POST here. Only this path defaults it: GET stays a
      // valid mode when asked for, and the connector's own constructor default is left alone.
      PropertyMeta defaultTypeProp = pmap.get("requestType");

      if(query instanceof DerivedRequestBodyQuery && defaultTypeProp != null &&
         defaultTypeProp.getDescriptor().getWriteMethod() != null &&
         isBlank(queryParams.get("requestType")))
      {
         invokeWriteMethod(defaultTypeProp, query, "POST");
      }

      for(String name : order) {
         if(query instanceof DerivedRequestBodyQuery && "requestType".equals(name) &&
            isBlank(queryParams.get(name)))
         {
            continue;
         }

         TabularQuerySchema.Param param = schema.getParam(name);
         PropertyMeta prop = pmap.get(name);
         Object value = canonicalStaticTag(param, name, queryParams.get(name), dsName);
         Class<?> type = prop.getDescriptor().getPropertyType();
         boolean composite = TabularSchemaExtractor.isCompositeType(type) && type != File.class;

         // TAGSMETHOD VALIDATION, before the write, only for a non-composite param -- the same
         // composite test the write branch below uses, not a class-name-specific exclusion.
         if(!composite && param.getTagsMethod() != null && !param.getTagsMethod().isEmpty()) {
            validateTagsMethod(query, param, name, value, dsName);
         }

         if(composite) {
            Object skeleton = prop.getValue(query);
            List<Object> elements = TabularUtil.compositeElementsOf(skeleton);
            boolean namesOk = elements != null && !elements.isEmpty() &&
               elements.stream().allMatch(e -> TabularUtil.compositeElementName(e) != null);

            if(namesOk) {
               fillNamedSkeleton(query, prop, name, value, dsName,
                                 hasCatalogueEndpoint(query, pmap));
            }
            else {
               throw new IllegalArgumentException(
                  kindBRefusalMessage(name, pmap.get("endpoint") != null));
            }
         }
         else if(type == File.class) {
            String path = requireString(value, name);
            File file = resolveTargetFile(query, path, dsName);
            invokeWriteMethod(prop, query, file);
            Object readBack = prop.getValue(query);

            if(!(readBack instanceof File f) ||
               !f.getCanonicalPath().equals(file.getCanonicalPath()))
            {
               throw new IllegalStateException(
                  "Failed to point '" + dsName + "' at '" + name + "'=" + describe(prop, path) +
                  "; see the server log for the reflection failure.");
            }

            checkExcelAmbiguity(query, schema, name, path, queryParams, dsName);
         }
         else {
            Object coerced = coerceParam(prop, name, text(value));
            invokeWriteMethod(prop, query, coerced);
            Object readBack = prop.getValue(query);

            if(!Objects.equals(text(readBack), text(coerced)) &&
               !isBlankWriteNormalizedToDefault(query, prop, coerced, readBack) &&
               !isInapplicableNow(query, name))
            {
               // A value the connector reads back differently is a request it will not accept
               // as asked, so the caller must be told why: IllegalArgumentException is what the
               // error handler passes through; any other type becomes the generic server error.
               throw new IllegalArgumentException(readBackMismatchMessage(prop, name, coerced, readBack));
            }
         }

         applied.add(name + "=" + describe(prop, prop.getValue(query)));
      }

      warnInapplicable(query, queryParams.keySet(), dsName);

      // A connector whose file identity is a String (not a java.io.File) never reaches
      // checkExcelAmbiguity above, and only knows its workbook's sheets once the filled query has
      // been read. It reports an unnamed sheet of a multi-sheet workbook through this hook.
      Object ambiguous = callQueryMethod(query, "getAmbiguousSheetRefusal", dsName);

      if(ambiguous instanceof String refusal && !refusal.isBlank()) {
         throw new IllegalArgumentException(refusal);
      }

      // POST CHECK, after the whole fill: updatePagination(endpoint), a side effect of writing
      // endpoint above, is what decides requestType. A catalogue connector's POST endpoint takes
      // queryParams.requestBody (written above) or, when that is absent, the catalogue template
      // its dialog button would copy in; it is refused by name only when both are empty, so it is
      // never sent with an empty body. Otherwise only a query whose body is a plain, directly
      // settable property (the generic REST query) may be POST: a query that overrides
      // getRequestBody builds the body from other properties, so a body written here would never
      // be sent.
      PropertyMeta requestTypeProp = pmap.get("requestType");

      if(requestTypeProp != null && "POST".equals(requestTypeProp.getValue(query))) {
         Object endpointValue = queryParams.get("endpoint");
         String subject = endpointValue != null && !text(endpointValue).isBlank()
            ? "Endpoint '" + text(endpointValue) + "' of '" + dsName + "'"
            : "The query on '" + dsName + "'";

         if(pmap.get("endpoint") != null) {
            PropertyMeta bodyProp = pmap.get(TabularEndpointBindingSupport.REQUEST_BODY_PROPERTY);

            // queryParams restates the whole query, so a body it omits goes back to the template
            // instead of keeping one an earlier call set: resetOmittedToDefaults cannot clear it on
            // a connector whose setter ignores null (InfluxDB, 42matters), and an edit that
            // switches endpoints must not send the previous endpoint's body.
            if(bodyProp != null && bodyProp.getDescriptor().getWriteMethod() != null &&
               isBlank(queryParams.get(TabularEndpointBindingSupport.REQUEST_BODY_PROPERTY)))
            {
               TabularEndpointBindingSupport.resetBodyToTemplate(query, bodyProp);
            }

            TabularEndpointBindingSupport.requirePostRequestBody(query, pmap, subject);
         }
         else if(!(query instanceof DerivedRequestBodyQuery) &&
            !hasPlainRequestBody(pmap.get("requestBody")))
         {
            throw new IllegalArgumentException(
               subject + " is a POST query whose request body is built from other properties of " +
               "the query rather than set directly, which cannot be created this way yet.");
         }
      }

      return String.join(", ", applied);
   }

   private static boolean isBlank(Object value) {
      return value == null || text(value).isBlank();
   }

   private static final Set<String> STATIC_TAG_PARAMS = Set.of("requestType", "contentType");

   /**
    * The legal spelling of a {@code requestType}/{@code contentType} value. Both are fixed
    * lists (GET/POST, five media types) that nothing else enforces on write: an unlisted value
    * would be stored, and a request type such as PUT would then run as a GET. A value that
    * differs only in case is mapped to the listed one; anything else is refused by name.
    */
   private static Object canonicalStaticTag(TabularQuerySchema.Param param, String name,
                                            Object value, String dsName)
   {
      if(!STATIC_TAG_PARAMS.contains(name) || value == null || param.getTags() == null ||
         param.getTags().isEmpty())
      {
         return value;
      }

      String requested = text(value).trim();

      for(String tag : param.getTags()) {
         if(tag.equalsIgnoreCase(requested)) {
            return tag;
         }
      }

      throw new IllegalArgumentException(
         "'" + name + "' has no value '" + requested + "' on '" + dsName + "'. Legal values: " +
         String.join(", ", param.getTags()) + ".");
   }

   /**
    * Whether {@code requestBody} is a plain property: present and settable, and its getter not
    * overridden by a subclass of the class that declares it (an override is how a query derives
    * the body from other properties).
    */
   private static boolean hasPlainRequestBody(PropertyMeta bodyProp) {
      if(bodyProp == null || bodyProp.getDescriptor().getReadMethod() == null ||
         bodyProp.getDescriptor().getWriteMethod() == null)
      {
         return false;
      }

      Method getter = bodyProp.getDescriptor().getReadMethod();

      for(Class<?> c = getter.getDeclaringClass().getSuperclass(); c != null;
          c = c.getSuperclass())
      {
         try {
            c.getDeclaredMethod(getter.getName());
            return false;
         }
         catch(NoSuchMethodException ignore) {
            // not declared at this level
         }
      }

      return true;
   }

   /**
    * Whether a blank write read back as something else only because the connector's getter
    * turns a blank value into its default (for example GraphQL {@code variables}: blank reads
    * back as {@code "{}"}). That is the caller's "no value" taking effect, not a write that
    * was ignored, so it is accepted. A blank write the setter really dropped on a query that
    * holds some other value still reads back that other value, which is not the default, and
    * keeps failing the read-back check.
    */
   private static boolean isBlankWriteNormalizedToDefault(TabularQuery query, PropertyMeta prop,
                                                          Object written, Object readBack)
      throws Exception
   {
      if(written != null && !text(written).isBlank()) {
         return false;
      }

      return Objects.equals(text(readBack), text(prop.getValue(defaultsOf(query))));
   }

   /**
    * Put every settable top-level param of the connector that {@code queryParams} does not name
    * back to the connector's default, so a request that restates the whole query (edit_table's
    * {@code queryParams} form, run against a clone of the LIVE query) does not keep a value an
    * earlier call set. Run it before {@link #applyQueryContract}; on a freshly created query every
    * value already is the default and nothing is written.
    *
    * <p>The default is read off a fresh instance of the same query class, the way a fresh add
    * would see it -- never a blind {@code null}, which is wrong for a primitive or a non-null
    * default. A composite (Kind A) param keeps its skeleton, which the connector derives from
    * other params, and only has its element values cleared, in the omitted composite and in the
    * omitted elements of a supplied one alike, matching what {@code applyEndpointContract} does
    * for an endpoint's parameters.
    */
   public static void resetOmittedToDefaults(TabularQuery query, Map<String, PropertyMeta> pmap,
                                             TabularQuerySchema schema,
                                             Map<String, Object> queryParams)
      throws Exception
   {
      TabularQuery fresh = defaultsOf(query);

      for(TabularQuerySchema.Param param : schema.getParams()) {
         PropertyMeta prop = pmap.get(param.getName());

         if(prop == null || prop.getDescriptor().getWriteMethod() == null) {
            continue;
         }

         Class<?> type = prop.getDescriptor().getPropertyType();

         if(TabularSchemaExtractor.isCompositeType(type) && type != File.class) {
            clearCompositeValues(query, prop);
         }
         else if(!isSupplied(param.getName(), pmap, queryParams)) {
            resetToDefault(query, defaultsFor(query, fresh, pmap, prop), prop);
         }
      }
   }

   /**
    * Second pass of {@link #resetOmittedToDefaults}, run after {@link #applyQueryContract}: put
    * every omitted settable param whose default is derived from the params it {@code dependsOn}
    * back to that default, now computed from the values the request has applied. ServerFile's
    * delimiter is detected from the file in fileFolder, so before the request is applied the
    * default is the detection on the file being replaced; an omitted delimiter would then keep
    * the old file's value, or the explicit one that matches it, and the new file would be read
    * with it. A param that does not depend on others, a supplied param and a composite are not
    * touched, and when the dependencies did not change the pass writes nothing.
    */
   public static void resetOmittedDerivedDefaults(TabularQuery query,
                                                  Map<String, PropertyMeta> pmap,
                                                  TabularQuerySchema schema,
                                                  Map<String, Object> queryParams)
   {
      TabularQuery fresh = defaultsOf(query);

      for(TabularQuerySchema.Param param : schema.getParams()) {
         PropertyMeta prop = pmap.get(param.getName());

         if(prop == null || prop.getDescriptor().getWriteMethod() == null ||
            isSupplied(param.getName(), pmap, queryParams))
         {
            continue;
         }

         Class<?> type = prop.getDescriptor().getPropertyType();
         String[] dependsOn = prop.getDependsOn();

         if((TabularSchemaExtractor.isCompositeType(type) && type != File.class) ||
            dependsOn == null || dependsOn.length == 0)
         {
            continue;
         }

         resetToDefault(query, defaultsFor(query, fresh, pmap, prop), prop);
      }
   }

   /**
    * Whether the request supplies {@code name}, by its own key or through a property that shares
    * its value ({@link inetsoft.uql.tabular.Property#aliasOf()}, in either direction).
    */
   private static boolean isSupplied(String name, Map<String, PropertyMeta> pmap,
                                     Map<String, Object> queryParams)
   {
      if(queryParams.containsKey(name)) {
         return true;
      }

      PropertyMeta own = pmap.get(name);

      if(own != null && own.getProperty() != null && !own.getProperty().aliasOf().isEmpty() &&
         queryParams.containsKey(own.getProperty().aliasOf()))
      {
         return true;
      }

      for(String supplied : queryParams.keySet()) {
         PropertyMeta other = pmap.get(supplied);

         if(other != null && other.getProperty() != null &&
            name.equals(other.getProperty().aliasOf()))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * The defaults to compare {@code prop} against. A property whose default is derived from the
    * params it {@code dependsOn} (ServerFile's delimiter, detected from the file in fileFolder)
    * has no default of its own on a bare instance, so such a property is read off a fresh
    * instance that carries the live query's values for those params; otherwise an omitted
    * delimiter would be "reset" to the file-less fallback and break a file that needs another one.
    */
   private static TabularQuery defaultsFor(TabularQuery query, TabularQuery fresh,
                                           Map<String, PropertyMeta> pmap, PropertyMeta prop)
   {
      String[] dependsOn = prop.getDependsOn();

      if(dependsOn == null || dependsOn.length == 0) {
         return fresh;
      }

      TabularQuery derived = defaultsOf(query);

      for(String name : dependsOn) {
         PropertyMeta dep = pmap.get(name);

         if(dep != null && !name.equals(prop.getName()) &&
            dep.getDescriptor().getWriteMethod() != null)
         {
            dep.setValue(derived, dep.getValue(query));
         }
      }

      return derived;
   }

   /**
    * Put one named top-level property back to the connector's default; a property the connector
    * does not expose is left alone. For the endpoint and suffix forms, whose optional
    * {@code jsonPath}/{@code expanded}/{@code expandedPath} (and custom lookup levels'
    * {@code jsonPath}/{@code key}) were otherwise only written when supplied.
    */
   public static void resetToDefault(TabularQuery query, TabularQuery defaults,
                                     Map<String, PropertyMeta> pmap, String name)
   {
      PropertyMeta prop = pmap.get(name);

      if(prop != null && prop.getDescriptor().getWriteMethod() != null) {
         resetToDefault(query, defaults, prop);
      }
   }

   private static void resetToDefault(TabularQuery query, TabularQuery fresh, PropertyMeta prop) {
      Object current = prop.getValue(query);
      Object dflt = prop.getValue(fresh);

      if(!Objects.equals(text(current), text(dflt))) {
         prop.setValue(query, dflt);
      }
   }

   private static void clearCompositeValues(TabularQuery query, PropertyMeta prop)
      throws Exception
   {
      Object skeleton = prop.getValue(query);
      List<Object> elements = TabularUtil.compositeElementsOf(skeleton);
      boolean namesOk = elements != null && !elements.isEmpty() &&
         elements.stream().allMatch(e -> TabularUtil.compositeElementName(e) != null);

      if(!namesOk ||
         elements.stream().allMatch(e -> TabularUtil.compositeElementValue(e) == null))
      {
         return;
      }

      for(Object element : elements) {
         TabularUtil.compositeElementSetValue(element, null);
      }

      invokeWriteMethod(prop, query, skeleton);
   }

   /**
    * A new query of {@code query}'s own class bound to the same data source: what a fresh add
    * starts from, built the way {@code TabularUtil.createQuery} builds one. A connector getter
    * that derives its default from the data source reads the same one it would on a fresh add.
    * Build it once per apply and pass it to {@link #resetToDefault}.
    */
   public static TabularQuery defaultsOf(TabularQuery query) {
      try {
         TabularQuery fresh = query.getClass().getDeclaredConstructor().newInstance();
         fresh.setDataSource(query.getDataSource());
         return fresh;
      }
      catch(ReflectiveOperationException ex) {
         throw new IllegalStateException(
            "Cannot read the defaults of " + query.getClass().getSimpleName() + ": it has no " +
            "accessible no-argument constructor.", ex);
      }
   }

   /**
    * Order {@code names} so that every param whose {@code dependsOn} names another param IN
    * THIS SAME SET is written after it -- a deterministic Kahn's-algorithm topological sort,
    * seeded by the connector's own {@code @View} declaration order ({@code schema.getParams()})
    * so ties break the same way the connector's dialog would render them, not by iteration
    * order over an unordered map.
    *
    * <p>A self-referential {@code dependsOn} (a param naming itself) is defused rather than
    * treated as a cycle -- not observed in any shipped connector, but cheap to make safe.</p>
    */
   private static List<String> topologicalSort(Set<String> names, TabularQuerySchema schema,
                                                String dsName)
   {
      List<String> seed = new ArrayList<>();

      for(TabularQuerySchema.Param p : schema.getParams()) {
         if(names.contains(p.getName())) {
            seed.add(p.getName());
         }
      }

      Map<String, List<String>> edges = new LinkedHashMap<>();

      for(String n : seed) {
         TabularQuerySchema.Param p = schema.getParam(n);
         List<String> deps = new ArrayList<>();

         if(p != null && p.getDependsOn() != null) {
            for(String d : p.getDependsOn()) {
               if(names.contains(d) && !d.equals(n)) {
                  deps.add(d);
               }
            }
         }

         edges.put(n, deps);
      }

      List<String> remaining = new ArrayList<>(seed);
      List<String> resolved = new ArrayList<>();
      Set<String> resolvedSet = new LinkedHashSet<>();

      while(!remaining.isEmpty()) {
         String next = null;

         for(String candidate : remaining) {
            if(resolvedSet.containsAll(edges.get(candidate))) {
               next = candidate;
               break;
            }
         }

         if(next == null) {
            throw new IllegalStateException(
               "The connector for '" + dsName + "' declares a dependsOn cycle among: " +
               String.join(", ", remaining) + ". This is a connector bug (its own " +
               "@PropertyEditor annotations), not a request error.");
         }

         resolved.add(next);
         resolvedSet.add(next);
         remaining.remove(next);
      }

      return resolved;
   }

   /**
    * Validate one already-supplied scalar value against its param's {@code tagsMethod}
    * candidate list -- subsumes endpoint-name validation, lookup-chain-name validation, and (now
    * that this runs for ANY tagsMethod-bearing param, not just endpoint/lookup) Excel sheet-name
    * validation, all as one generic check.
    */
   private static void validateTagsMethod(TabularQuery query, TabularQuerySchema.Param param,
                                           String name, Object value, String dsName)
   {
      String[][] candidates = TabularUtil.invokeTagsMethod(query, param.getTagsMethod());

      if(candidates == null || candidates.length == 0 || !hasNonBlankValue(candidates)) {
         // a tags method that answers nothing, or only a blank placeholder (for example the
         // Excel sheet list before a file has been read), has not loaded its choices yet: there
         // is no closed list to check the value against
         return;
      }

      String requested = text(value);
      boolean known = false;

      for(String[] c : candidates) {
         if(c != null && c.length > 1 && Objects.equals(requested, c[1])) {
            known = true;
            break;
         }
      }

      if(!known) {
         List<String> sample = new ArrayList<>();

         for(String[] c : candidates) {
            if(c != null && c.length > 1 && c[1] != null) {
               sample.add(c[1]);
            }
         }

         Collections.sort(sample);
         List<String> capped = sample.size() > 20 ? sample.subList(0, 20) : sample;
         String label = param.getLabel() == null ? name : param.getLabel();

         throw new IllegalArgumentException(
            "'" + name + "' has no value '" + requested + "' among '" + dsName + "''s " + label +
            " choices. Choices: " + String.join(", ", capped) + ".");
      }
   }

   private static boolean hasNonBlankValue(String[][] candidates) {
      for(String[] c : candidates) {
         if(c != null && c.length > 1 && c[1] != null && !c[1].isBlank()) {
            return true;
         }
      }

      return false;
   }

   /**
    * Fill a Kind A composite's live skeleton by name -- the SAME routine for
    * {@code EndpointJsonQuery.parameters} (a {@code RestParameters}) and
    * {@code ODataQuery.functionParameters} (an {@code HttpParameter[]}), or any future
    * composite of any shape whose live value, once its own {@code dependsOn} prerequisites are
    * set, resolves to a non-empty collection of named elements. No per-class code: the caller
    * (the composite branch of {@link #applyQueryContract}) already confirmed the skeleton is
    * non-empty and every element carries a name before calling this.
    */
   private static void fillNamedSkeleton(TabularQuery query, PropertyMeta prop, String name,
                                         Object requestedValue, String dsName,
                                         boolean enforceChoices) throws Exception
   {
      if(!(requestedValue instanceof Map)) {
         throw new IllegalArgumentException(
            "'" + name + "' must be a JSON object of {parameterName: value}, got: " +
            shapeOf(requestedValue) + ".");
      }

      Object skeleton = prop.getValue(query);
      List<Object> elements = TabularUtil.compositeElementsOf(skeleton);

      if(elements == null || elements.isEmpty()) {
         throw new IllegalStateException(
            "Could not read the parameter contract for '" + name + "' of '" + dsName + "'.");
      }

      @SuppressWarnings("unchecked")
      Map<String, Object> supplied = new LinkedHashMap<>((Map<String, Object>) requestedValue);
      List<String> missing = new ArrayList<>();
      List<String> invalid = new ArrayList<>();
      Map<String, String> filled = new LinkedHashMap<>();

      for(Object element : elements) {
         String elementName = TabularUtil.compositeElementName(element);
         Object v = supplied.remove(elementName);
         String vText = v == null ? null : text(v);

         if(vText != null && !vText.isBlank()) {
            String trimmed = vText.trim();
            String placeholder = TabularUtil.compositeElementPlaceholder(element);

            // A closed placeholder list is enforced only for a catalogue endpoint: a query built
            // from a hand-written suffix carries placeholders the caller wrote itself.
            String resolved = enforceChoices
               ? RestParameterChoices.resolveValue(placeholder, trimmed) : trimmed;

            if(resolved == null) {
               invalid.add(invalidValueText(elementName, trimmed, placeholder));
               continue;
            }

            TabularUtil.compositeElementSetValue(element, resolved);
            filled.put(elementName, resolved);
         }
         else if(Boolean.TRUE.equals(TabularUtil.compositeElementRequired(element))) {
            missing.add(elementName);
         }
      }

      requireValidParameters("'" + name + "' of '" + dsName + "'", missing, supplied.keySet(),
                             invalid, describeElements(elements));

      // The skeleton object itself, not a copy -- some composite getters (RestParameters,
      // HttpParameter[]) return a FRESH value on every call, so mutating elements in place does
      // not persist without this explicit write-back.
      invokeWriteMethod(prop, query, skeleton);

      Object readBack = prop.getValue(query);
      List<Object> readBackElements = TabularUtil.compositeElementsOf(readBack);

      for(Map.Entry<String, String> f : filled.entrySet()) {
         Object match = readBackElements == null ? null : readBackElements.stream()
            .filter(e -> f.getKey().equals(TabularUtil.compositeElementName(e)))
            .findFirst().orElse(null);
         String actual = match == null ? null : TabularUtil.compositeElementValue(match);

         if(!f.getValue().equals(actual)) {
            throw new IllegalStateException(
               "Setting '" + name + "." + f.getKey() + "' to '" + f.getValue() + "' appears " +
               "to have had no effect: reading it back returned " +
               (actual == null ? "null" : "'" + actual + "'") + " instead. See the server log.");
         }
      }
   }

   /**
    * Refuse a parameter map that misses required names and/or carries names the contract does not
    * declare. Both findings are reported in ONE single-line message together with the full
    * contract: a caller using another endpoint's names otherwise sees only the missing ones and
    * has no way to learn that its keys were wrong, and a multi-line message is truncated
    * downstream. Shared by {@link #fillNamedSkeleton} and
    * {@link TabularEndpointBindingSupport#applyEndpointContract}.
    *
    * @param subject  what the contract belongs to, e.g. {@code Endpoint 'Range Query'}.
    * @param missing  required parameter names with no value supplied.
    * @param unknown  supplied keys the contract does not declare.
    * @param contract the described contract, e.g. {@code name (required), other}.
    */
   static void requireValidParameters(String subject, Collection<String> missing,
                                      Collection<String> unknown, String contract)
   {
      requireValidParameters(subject, missing, unknown, List.of(), contract);
   }

   /**
    * As {@link #requireValidParameters(String, Collection, Collection, String)}, and also refuses
    * values that match none of a parameter's closed choice list, in the same single message.
    *
    * @param invalid one {@link #invalidValueText} entry per refused value.
    */
   static void requireValidParameters(String subject, Collection<String> missing,
                                      Collection<String> unknown, Collection<String> invalid,
                                      String contract)
   {
      if(missing.isEmpty() && unknown.isEmpty() && invalid.isEmpty()) {
         return;
      }

      StringBuilder message = new StringBuilder(subject);

      if(!missing.isEmpty()) {
         message.append(" requires parameter(s) with no value supplied: ")
            .append(String.join(", ", missing)).append('.');
      }

      if(!unknown.isEmpty()) {
         message.append(missing.isEmpty() ? " has" : " It also has")
            .append(" no parameter(s) named: ").append(String.join(", ", unknown)).append('.');
      }

      if(!invalid.isEmpty()) {
         message.append(missing.isEmpty() && unknown.isEmpty() ? " has" : " It also has")
            .append(" invalid value(s): ").append(String.join("; ", invalid)).append('.');
      }

      message.append(" Its parameters are: ").append(contract).append('.');

      if(!missing.isEmpty()) {
         message.append(" Supply the missing ones; do not guess an identifier.");
      }

      throw new IllegalArgumentException(message.toString());
   }

   private static String describeElements(List<Object> elements) {
      return elements.stream()
         .map(e -> RestParameterChoices.describeParameter(
            TabularUtil.compositeElementName(e),
            Boolean.TRUE.equals(TabularUtil.compositeElementRequired(e)),
            TabularUtil.compositeElementPlaceholder(e)))
         .collect(Collectors.joining(", "));
   }

   /**
    * One refused value for {@link #requireValidParameters}: {@code Name = 'value' (must be one
    * of: A | B)} for a closed list, {@code Name = 'value' (must be a date in the format: F)} for a
    * date-format placeholder, single-line whatever the caller sent.
    */
   static String invalidValueText(String name, String value, String placeholder) {
      List<String> choices = RestParameterChoices.closedChoices(placeholder);
      String expected = choices.isEmpty()
         ? "must be a date in the format: " + RestParameterChoices.describeDateFormats(
            RestParameterChoices.dateFormats(placeholder)) +
            (RestParameterChoices.acceptsDayOffset(placeholder)
               ? " or a day offset from today such as -3days" : "")
         : "must be one of: " + RestParameterChoices.describeChoices(choices);

      return name + " = '" + RestParameterChoices.oneLine(value, 60) + "' (" + expected + ")";
   }

   /**
    * Whether the query is bound to a catalogue endpoint: its {@code endpoint} property is set and
    * is not the hand-written-suffix {@value TabularEndpointBindingSupport#CUSTOM_ENDPOINT}.
    */
   static boolean hasCatalogueEndpoint(TabularQuery query,
                                       Map<String, PropertyMeta> pmap)
   {
      PropertyMeta endpointProp = pmap.get("endpoint");

      if(endpointProp == null) {
         return false;
      }

      Object endpoint = endpointProp.getValue(query);
      return endpoint instanceof String s && !s.isBlank() &&
         !TabularEndpointBindingSupport.CUSTOM_ENDPOINT.equals(s.trim());
   }

   private static String shapeOf(Object value) {
      if(value == null) {
         return "null";
      }

      if(value instanceof List) {
         return "an array";
      }

      return "a " + value.getClass().getSimpleName();
   }

   /**
    * Kind B refusal -- a composite whose live skeleton is empty/unnamed even after its own
    * dependsOn prerequisites are set (e.g. {@code EndpointJsonQuery.additionalParameters},
    * which starts null and has no dependsOn at all). Refused by name, never dropped silently;
    * see the design doc's section 3.4 for why this codebase cannot yet build a fresh element
    * list (the element classes carry no {@code @Property} of their own).
    */
   private static String kindBRefusalMessage(String name, boolean namedConnector) {
      // A named connector (one with an endpoint property) refuses a hand-written suffix, so
      // pointing it there sends the caller to a second refusal; its endpoint-level settings
      // (additionalParameters, customEndpt) are written by add_table/edit_table itself.
      String advice = namedConnector
         ? "This connector has a predefined endpoint catalogue, so it does not accept a " +
           "hand-written suffix either."
         : "For an additional query-string or header value on a REST endpoint, write it " +
           "directly into the endpoint's URL suffix / parameters instead.";
      return "'" + name + "' is a composite parameter this connector builds from a list of " +
         "new elements, which is not supported yet. " + advice + " " +
         "This connector's own query-schema does not carry a usable " +
         "element description for '" + name + "' either (its element type declares no " +
         "per-field metadata), so there is no other endpoint to check before concluding this " +
         "connector has no way to express it through this API today.";
   }

   /**
    * CUSTOM LOOKUP URL PLACEHOLDER VALIDATION -- a narrow, name-pattern rule with no
    * declarative equivalent (there is no {@code @PropertyEditor} shape for "this string must
    * contain a literal token whose index is this level's own position"), run BEFORE any write
    * so a malformed template never reaches the connector even once. Dropping this would convert
    * a pre-flight refusal into a silent, metered failure: every row of the lookup would request
    * the same URL, one billed request per row, with no error anywhere.
    */
   private static void validateCustomLookupUrls(Map<String, Object> queryParams) {
      for(int i = 0; i <= 4; i++) {
         String name = "lookupUrl" + i;

         if(!queryParams.containsKey(name)) {
            continue;
         }

         String value = text(queryParams.get(name));

         if(value == null || value.isBlank()) {
            throw new IllegalArgumentException("'" + name + "' must not be blank.");
         }

         String placeholder = "{param" + (i + 1) + "}";

         if(!value.contains(placeholder)) {
            throw new IllegalArgumentException(
               "'" + name + "' must contain the literal placeholder '" + placeholder + "' so " +
               "the id extracted via this level's jsonPath/key is substituted into the " +
               "request -- got: '" + value + "'.");
         }
      }
   }

   /**
    * EXCEL MULTI-SHEET AMBIGUITY REFUSAL, run immediately after a successful File-typed write.
    * ServerFile's own default (first sheet) is deterministic but silent -- a multi-sheet
    * workbook bound without naming a sheet builds a table from the wrong one during annotation,
    * poisoning everything read from that file, with no error anywhere. This message is a
    * cross-repo contract: wiz-services' tabularFileClient.ts parses it by regex.
    */
   private static void checkExcelAmbiguity(TabularQuery query, TabularQuerySchema schema,
                                           String fileParamName, String fileValue,
                                           Map<String, Object> queryParams, String dsName)
   {
      Object excel = callQueryMethod(query, "isExcel", dsName);

      if(!(excel instanceof Boolean isExcel) || !isExcel) {
         return;
      }

      List<String> sheets = excelSheetNames(query, dsName);

      if(sheets.size() <= 1) {
         return;
      }

      TabularQuerySchema.Param sheetParam = findSheetParam(schema, fileParamName);

      if(sheetParam != null && !queryParams.containsKey(sheetParam.getName())) {
         throw new IllegalArgumentException(
            "'" + fileValue + "' of '" + dsName + "' has " + sheets.size() + " sheets, so one " +
            "has to be named: " + String.join(", ", sheets) + ". Supply it as queryParams." +
            sheetParam.getName() + ".");
      }
   }

   /**
    * The sheet-selecting param for a given file param, matched EXACTLY to the wiz-side design's
    * own heuristic so both sides agree on which property is "the sheet one": a String param
    * with a non-empty tagsMethod whose dependsOn includes the file param's name.
    */
   private static TabularQuerySchema.Param findSheetParam(TabularQuerySchema schema,
                                                           String fileParamName)
   {
      for(TabularQuerySchema.Param p : schema.getParams()) {
         if("java.lang.String".equals(p.getJavaType()) &&
            p.getTagsMethod() != null && !p.getTagsMethod().isEmpty() &&
            p.getDependsOn() != null && p.getDependsOn().contains(fileParamName))
         {
            return p;
         }
      }

      return null;
   }

   /** The workbook's sheet names, blanks dropped -- the connector answers {@code [""]} for a miss. */
   private static List<String> excelSheetNames(TabularQuery query, String dsName) {
      Object names = callQueryMethod(query, "getExcelSheetNames", dsName);
      List<String> sheets = new ArrayList<>();

      if(names instanceof String[] array) {
         for(String n : array) {
            if(n != null && !n.isBlank()) {
               sheets.add(n);
            }
         }
      }

      return sheets;
   }

   /**
    * Resolve {@code relativePath} against the connector's root folder, refusing anything that
    * leaves it. The root folder IS the grant -- a {@code ServerFileDataSource} authorizes one
    * directory and nothing above it -- so an absolute path or a {@code ".."} segment is refused
    * by shape, and the resolved path is checked against the root canonically too, since a
    * symlink inside the root satisfies the shape check and still points out.
    *
    * <p>{@code getRootFolder()} is reached by name: the class declaring it lives in the
    * connector plugin and is not visible from core. A connector that does not answer it is left
    * to resolve the path itself rather than blocked.</p>
    */
   private static File resolveTargetFile(TabularQuery query, String relativePath, String dsName)
      throws Exception
   {
      String normalized = relativePath.replace('\\', '/');

      if(new File(normalized).isAbsolute() || normalized.startsWith("/") ||
         normalized.matches("^[A-Za-z]:.*"))
      {
         throw new IllegalArgumentException(
            "'" + relativePath + "' must be relative to the data source's root folder, not an " +
            "absolute path.");
      }

      for(String segment : normalized.split("/")) {
         if("..".equals(segment)) {
            throw new IllegalArgumentException(
               "'" + relativePath + "' must not contain '..'. The data source's root folder " +
               "is the whole of what it grants access to.");
         }
      }

      String root = (String) callQueryMethod(query, "getRootFolder", dsName);
      File file = root == null || root.isBlank()
         ? new File(normalized) : new File(root, normalized);

      if(root != null && !root.isBlank()) {
         String rootPath = new File(root).getCanonicalPath();
         String filePath = file.getCanonicalPath();

         if(!filePath.equals(rootPath) && !filePath.startsWith(rootPath + File.separator)) {
            throw new IllegalArgumentException(
               "'" + relativePath + "' resolves outside the data source's root folder.");
         }
      }

      if(!file.exists()) {
         throw new IllegalArgumentException(
            "Data source '" + dsName + "' has no file at '" + relativePath + "'. Browse the " +
            "data source to see what it holds; the path is relative to its root folder.");
      }

      return file;
   }

   private static String requireString(Object value, String name) {
      String s = text(value);

      if(s == null || s.isBlank()) {
         throw new IllegalArgumentException("'" + name + "' must not be blank.");
      }

      return s;
   }

   /**
    * The refusal for a write the connector reads back differently. It names the parameter, the
    * value asked for and the value held, and, when the parameter {@code dependsOn} others, those
    * parameters: a getter derived from them (for example {@code unpivotData || firstRowHeader})
    * is why the asked-for value cannot take effect.
    */
   private static String readBackMismatchMessage(PropertyMeta prop, String name, Object wanted,
                                                 Object readBack)
   {
      StringBuilder msg = new StringBuilder();
      msg.append("Setting '").append(name).append("' to ").append(describe(prop, wanted))
         .append(" is refused: reading it back returned ").append(describe(prop, readBack))
         .append(" instead.");
      String[] dependsOn = prop.getDependsOn();

      if(dependsOn != null && dependsOn.length > 0) {
         msg.append(" Its value is forced by ")
            .append(String.join(", ", dependsOn))
            .append(" and cannot be set independently; change that setting or omit '")
            .append(name).append("'.");
      }
      else {
         msg.append(" '").append(name).append("' is not directly settable on this connector.");
      }

      return msg.toString();
   }


   /**
    * Whether the layout hides {@code name} given everything written so far. A hidden parameter's
    * getter may legitimately report a value other than the one just stored (for example a getter
    * that returns {@code field && otherProperty()}), so a read-back mismatch on it is the
    * dependency rather than a failed write; {@link #warnInapplicable} still reports it. A
    * parameter the layout shows keeps the strict check.
    */
   private static boolean isInapplicableNow(TabularQuery query, String name) {
      return new TabularSchemaExtractor().findInapplicable(query, Set.of(name)).contains(name);
   }

   /**
    * Log the parameters that were set but do not apply to the rest of the request. Kept out of
    * the response deliberately: a table that built correctly must not come back looking like it
    * failed; the caller that wants to know beforehand asks the schema, whose dependency matrix
    * says which parameters each choice turns on.
    */
   private static void warnInapplicable(TabularQuery query, Set<String> names, String dsName) {
      Set<String> inapplicable = new TabularSchemaExtractor().findInapplicable(query, names);

      if(!inapplicable.isEmpty()) {
         LOG.warn("Tabular query on '{}' was given parameters that do not apply to the rest of " +
                     "the request and will not be read: {}. See the dependency matrix in " +
                     "GET /api/wiz/tabular/query-schema for what each choice turns on.",
                  dsName, String.join(", ", inapplicable));
      }
   }

   /**
    * A JSON value as the text {@link #coerceParam} converts. A composite arrives as a Map and
    * is handled separately ({@link #fillNamedSkeleton}) before this is ever called on it.
    */
   private static String text(Object value) {
      return value == null ? null : String.valueOf(value);
   }

   /**
    * A value as it should appear in a message -- and never a secret. What is built here can be
    * embedded verbatim in an exception a caller sees, so a connector declaring an API key as a
    * query parameter must not have it printed back.
    */
   private static String describe(PropertyMeta prop, Object value) {
      if(prop != null && prop.getProperty() != null && prop.getProperty().password()) {
         return value == null ? "null" : "***";
      }

      if(value == null) {
         return "null";
      }

      return value instanceof String ? "'" + value + "'" : String.valueOf(value);
   }

   /**
    * Convert one parameter's text to the type its setter takes. A value the setter's type
    * cannot hold is refused with both the parameter name and what it expected, rather than
    * silently becoming {@code 0} or {@code false}.
    */
   private static Object coerceParam(PropertyMeta prop, String name, String raw) {
      Class<?> type = prop.getDescriptor().getWriteMethod().getParameterTypes()[0];

      if(raw == null) {
         if(type.isPrimitive()) {
            throw new IllegalArgumentException(
               "Parameter '" + name + "' has no value, and it cannot be cleared: it is a " +
               type.getSimpleName() + ".");
         }

         return null;
      }

      String value = raw.trim();

      try {
         if(type == String.class) {
            // Not trimmed: a delimiter of " " is a legitimate value.
            return raw;
         }
         else if(type == boolean.class || type == Boolean.class) {
            if(!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
               throw new NumberFormatException(value);
            }

            return Boolean.valueOf(value);
         }
         else if(type == int.class || type == Integer.class) {
            return Integer.valueOf(value);
         }
         else if(type == long.class || type == Long.class) {
            return Long.valueOf(value);
         }
         else if(type == short.class || type == Short.class) {
            return Short.valueOf(value);
         }
         else if(type == double.class || type == Double.class) {
            return Double.valueOf(value);
         }
         else if(type == float.class || type == Float.class) {
            return Float.valueOf(value);
         }
         else if(type == char.class || type == Character.class) {
            // Refused rather than truncated, for the same reason "12x" is not read as 12: taking
            // charAt(0) off a longer string writes something the caller did not ask for and
            // reports success, which is the whole failure class this method exists to close.
            if(value.length() != 1) {
               throw new IllegalArgumentException(
                  "Parameter '" + name + "' expects a single character, got \"" + value + "\".");
            }

            return value.charAt(0);
         }
         else if(type.isEnum()) {
            @SuppressWarnings({ "unchecked", "rawtypes" })
            Object constant = Enum.valueOf((Class<Enum>) type, value);

            return constant;
         }
      }
      catch(IllegalArgumentException ex) {
         String expected = type.isEnum()
            ? "one of " + Arrays.toString(type.getEnumConstants()) : "a " + type.getSimpleName();

         throw new IllegalArgumentException(
            "Parameter '" + name + "' expects " + expected + ", got \"" + raw + "\".");
      }

      throw new IllegalArgumentException(
         "Parameter '" + name + "' is a " + type.getSimpleName() +
         ", which cannot be supplied as text.");
   }

   /**
    * Write a property through its setter directly, so a failed write throws. {@code
    * PropertyMeta.setValue} swallows the invocation failure with a {@code LOG.error} and
    * returns, which on this path would leave the connector's default in place and report
    * success having silently ignored the value.
    */
   private static void invokeWriteMethod(PropertyMeta prop, Object bean, Object value)
      throws Exception
   {
      try {
         prop.getDescriptor().getWriteMethod().invoke(bean, value);
      }
      catch(InvocationTargetException ex) {
         Throwable cause = ex.getCause() == null ? ex : ex.getCause();
         String shown = prop.getProperty() != null && prop.getProperty().password()
            ? "***" : String.valueOf(value);

         throw new IllegalArgumentException(
            "Setting '" + prop.getName() + "' to \"" + shown + "\" failed: " +
            (cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage()),
            cause);
      }
   }

   /**
    * Invoke a connector method core cannot see the declaring type of. A connector that does not
    * answer is left alone rather than blocked, because these calls sharpen an error message or
    * a default, never the check that makes the build correct.
    */
   private static Object callQueryMethod(TabularQuery query, String method, String dsName) {
      try {
         return query.getClass().getMethod(method).invoke(query);
      }
      catch(Exception ex) {
         LOG.debug("Could not call {}() on the query for '{}'", method, dsName, ex);
         return null;
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(TabularQueryContractSupport.class);
}
