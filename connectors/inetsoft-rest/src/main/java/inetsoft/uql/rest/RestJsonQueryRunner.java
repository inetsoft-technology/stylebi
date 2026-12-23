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
package inetsoft.uql.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.spi.json.JsonProvider;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.XTableNode;
import inetsoft.uql.tabular.SandboxSampleableQuery;
import inetsoft.uql.rest.json.*;
import inetsoft.uql.rest.json.lookup.*;
import inetsoft.uql.util.*;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandles;
import java.util.*;

public class RestJsonQueryRunner extends AbstractQueryRunner<RestJsonQuery> {
    public RestJsonQueryRunner(RestJsonQuery query,
                               RestDataIteratorStrategyFactory<RestJsonQuery, Object> factory,
                               LookupService lookupService,
                               JsonTransformer transformer)
    {
        super(query);
        this.factory = factory;
       this.lookupService = lookupService;
        this.transformer = transformer;
        this.jsonProvider = JsonTransformer.getJsonProvider();
    }

    @Override
    public XTableNode runStream() {
        final BaseJsonTable table = getTable();

        if(!Tool.isEmptyString(query.getJsonMetadata())) {
            try {
                // parse and apply json path for metadata
                table.setJsonMetadata(selectData(query.getJsonMetadata(), query.getValidJsonPath(),
                                                 transformer));
            }
            catch(Exception ex) {
                CoreTool.addUserMessage(ResourceBundle.getBundle(
                   "inetsoft.uql.rest.json.Bundle",
                   ThreadContext.getLocale()).getString("inetsoft.uql.rest.json.parseMetadataException"));
                LOG.error("Failed to parse JSON metadata.", ex);
            }
        }

        table.beginStreamedLoading();
        warnLookupsBelowExpansion(query);

        boolean sampled = false;

        try(RestDataIteratorStrategy<Object> strategy = factory.createStrategy(query)) {
            strategy.setTouchTimestamp(getTouchTimestamp());

            while(hasNext(strategy, table)) {
                final Object json = strategy.next();

                if(json == null) {
                    break;
                }

                // A response was received and parsed. QueryRunner.run() collapses an empty
                // result to null, so say here that the run itself completed (see
                // TabularQuery.isRunCompleted) and a zero-row refusal does not blame credentials;
                // failures never reach this line.
                if(!isCancelled()) {
                    query.setRunCompleted(true);
                }

                final Object selectedData = selectResponse(json);

                // first page only, from what jsonPath selected and before loadStreamed flattens it
                if(!sampled) {
                    sampled = true;
                    sampleRows(selectedData);
                }

                table.loadStreamed(selectedData);
            }

            reportRowLimit(strategy, table);
        }
        catch(Exception ex) {
            if(!(ex instanceof InterruptedException) || !isCancelled()) {
                logException(ex);
            }
        }

        return table;
    }

    /**
     * Runs the lookups of a response and applies the query's JSON path to it. A runtime whose
     * responses can carry their own error report (GraphQL) overrides this to read it.
     *
     * @return the data the table is loaded with.
     */
    protected Object selectResponse(Object json) throws Exception {
        doLookups(query, json);
        return selectData(json, query.getValidJsonPath(), transformer);
    }

    /**
     * Record a bounded sample of the selected rows on the query when the caller asked for one
     * (TabularQuery.getSampleRowLimit, 0 by default), swallowing anything that goes wrong: the
     * sample is a by-product and must not cost the caller the table. The deployment property
     * rest.sample.rows is the ceiling on the request, and at 0 it turns sampling off.
     */
    protected void sampleRows(Object selectedData) {
        try {
            final int requested = query.getSampleRowLimit();

            if(requested <= 0) {
                return;
            }

            final int ceiling = Integer.parseInt(
                SreeEnv.getProperty(SAMPLE_ROWS_PROPERTY,
                                    Integer.toString(JsonRowSampler.DEFAULT_MAX_ROWS)));

            if(ceiling <= 0) {
                return;
            }

            // no sample from a sandbox-sampleable query (GraphQL) makes the external service
            // sample the built table instead, keyed by column name; keep that for wrapped records
            final JsonRowSampler.Result result =
                JsonRowSampler.sample(selectedData, Math.min(requested, ceiling),
                                      !(query instanceof SandboxSampleableQuery));
            query.setSampleRows(result.getRows(), result.isTruncated());
        }
        catch(Exception ex) {
            LOG.debug("Failed to sample rows for " + query.getClass().getSimpleName(), ex);
        }
    }

    /**
     * Tell the user, once per run, about lookups whose column cannot appear: a lookup whose path
     * has more array levels than the table expands is still requested, but its result is nested in
     * an array that the table writes into a single cell. The rows and columns are not changed.
     */
    protected void warnLookupsBelowExpansion(RestJsonQuery query) {
        final List<JsonLookupQuery> lookups = query.getLookupQueries();

        if(lookups == null || lookups.isEmpty()) {
            return;
        }

        // same decision as AbstractQueryRunner.createTable()
        final boolean endpointLookupExpanded = query instanceof EndpointJsonQuery<?> &&
            ((EndpointJsonQuery<?>) query).isLookupExpanded();

        if(!query.isExpanded() && !endpointLookupExpanded) {
            return;
        }

        final boolean topLevelOnly = !query.isExpanded() || query.isExpandTop();
        final String expandedPath = query.getExpandedPath();

        if(!topLevelOnly && Tool.isEmptyString(expandedPath)) {
            // every array is expanded
            return;
        }

        final String rowPath = query.getValidJsonPath();
        // a top level only table expands one array level; an array in the row path counts
        final int expandedLevels = Math.max(countArrayLevels(rowPath), 1);

        for(JsonLookupQuery lookupQuery : lookups) {
            final String lookupPath = lookupQuery.getLookupEndpoint().jsonPath();
            final int lookupLevels = countArrayLevels(lookupPath);

            if(lookupLevels <= expandedLevels) {
                continue;
            }

            if(!topLevelOnly) {
                final String name = relativeArrayName(rowPath, lookupPath);

                if(expandedPath.equals(name) || expandedPath.startsWith(name + ".")) {
                    continue;
                }
            }

            CoreTool.addUserWarning(String.format(ResourceBundle.getBundle(
               "inetsoft.uql.rest.json.Bundle", ThreadContext.getLocale())
                  .getString("inetsoft.uql.rest.json.lookupBelowExpansion"), lookupPath));
            return;
        }
    }

    /**
     * Count the array levels of a JSON path: the bracket groups that are not a plain index or a
     * quoted name. A recursive descent counts as unknown and is reported as no array levels.
     */
    private static int countArrayLevels(String path) {
        if(path == null || path.contains("..")) {
            return 0;
        }

        int count = 0;
        int i = 0;

        while(i < path.length()) {
            if(path.charAt(i) == '[') {
                int depth = 1;
                int j = i + 1;

                while(j < path.length() && depth > 0) {
                    final char c = path.charAt(j++);
                    depth += c == '[' ? 1 : c == ']' ? -1 : 0;
                }

                final String content = path.substring(i + 1, Math.max(i + 1, j - 1));

                if(!content.matches("\\s*-?\\d+\\s*") && !content.matches("\\s*['\"].*['\"]\\s*")) {
                    count++;
                }

                i = j;
            }
            else {
                i++;
            }
        }

        return count;
    }

    /**
     * The dotted column name of the lookup's last array relative to the row, which is what
     * Expanded Array Path is matched against.
     */
    private static String relativeArrayName(String rowPath, String lookupPath) {
        final String row = dottedName(rowPath);
        final String lookup = dottedName(lookupPath.substring(0, lookupPath.lastIndexOf('[')));
        return !row.isEmpty() && lookup.startsWith(row + ".") ? lookup.substring(row.length() + 1)
            : lookup;
    }

    private static String dottedName(String path) {
        String name = path == null ? "" : path.replaceAll("\\[[^\\]]*\\]", "");

        if(name.startsWith("$")) {
            name = name.substring(1);
        }

        return name.startsWith(".") ? name.substring(1) : name;
    }

    protected boolean hasNext(RestDataIteratorStrategy<Object> strategy, BaseJsonTable table) throws Exception {
        return !isCancelled() && (table.getMaxRows() <= 0 || table.size() < table.getMaxRows()) && strategy.hasNext();
    }

    protected void doLookups(RestJsonQuery query, Object json) throws Exception {
        for(JsonLookupQuery lookupQuery : query.getLookupQueries()) {
            final JsonLookupEndpoint endpoint = lookupQuery.getLookupEndpoint();
            // todo transformations can be memoized if endpoints repeat paths
            final Object transformedJson;

            try {
                transformedJson = transformer.transform(json, endpoint.jsonPath());
            }
            catch(PathNotFoundException e) {
                if(jsonProvider.isArray(json)) {
                    // The jsonPath is a property/leaf path (e.g. "$.id"), but this row is
                    // actually the top-level response of an unpaged query -- an array of all
                    // rows, not a single row object -- so the path can never structurally
                    // apply. Silently returning here would drop the lookup entirely with no
                    // trace, as in #76690 WBT-004.
                    throw new IllegalStateException(
                       "customLookups[" + query.getLookupDepth() + "].jsonPath \"" +
                       endpoint.jsonPath() + "\" could not be applied to the top-level " +
                       "response, which is an array of " + jsonProvider.length(json) +
                       " row(s) (typical of an unpaged endpoint) -- jsonPath must select the " +
                       "row(s) to look up, not a field within a single row; use \"$\" (or an " +
                       "array-of-rows path) and let \"key\" select the id field instead.", e);
                }

                // Path is absent because it is empty or null
                return;
            }

            if(isCancelled()) {
                break;
            }

            if(jsonProvider.isMap(transformedJson)) {
                doLookupOnEntity(query, lookupQuery, transformedJson);
            }
            else if(jsonProvider.isArray(transformedJson)) {
                final BaseJsonTable table = getTable();
                final int maxRows = table.getMaxRows();
                final int lookups = jsonProvider.length(transformedJson);
                final int length = maxRows > 0 ? Math.min(maxRows - table.size(), lookups) : lookups;

                for(int i = 0; i < length; i++) {
                    final Object jsonEntity = jsonProvider.getArrayIndex(transformedJson, i);
                    final Object newEntity = doLookupOnEntity(query, lookupQuery, jsonEntity);

                    if(jsonEntity instanceof String) {
                       jsonProvider.setArrayIndex(json, i, newEntity);
                    }
                }

                // entities past the row limit get no lookup, but their field with the lookup's
                // name is moved the same way so that the column stays consistent
                final String lookupName = getLookupName(query, lookupQuery);

                for(int i = Math.max(length, 0); i < lookups; i++) {
                    moveCollidingField(jsonProvider.getArrayIndex(transformedJson, i), lookupName);
                }
            }
            else if(transformedJson != null) {
                throw new IllegalStateException(
                   "customLookups[" + query.getLookupDepth() + "].jsonPath \"" +
                   endpoint.jsonPath() + "\" resolved to a scalar value, not an object or " +
                   "array -- jsonPath must select the row(s) to look up, not a single field; " +
                   "use \"$\" (or an array-of-rows path) and let \"key\" select the id field " +
                   "instead.");
            }
        }
    }

    /**
     * @param lookupQuery the lookup query to do the lookup on.
     * @param jsonEntity  a json object on which to look for a lookup key.
     */
    private Object doLookupOnEntity(RestJsonQuery parentQuery, JsonLookupQuery lookupQuery,
                                  Object jsonEntity) throws Exception
    {
        RestJsonQuery queryFromLookupQuery;

        if(query instanceof EndpointJsonQuery) {
            final EndpointQuery endpointQuery =
               lookupService.createQueryFromLookupQuery((EndpointJsonQuery<?>) query,
                                                        (EndpointJsonQuery<?>) parentQuery,
                                                        lookupQuery, jsonEntity);
            // move after the key is read, before a skipped lookup returns
            moveCollidingField(jsonEntity, getLookupName(parentQuery, lookupQuery));

           if(!(endpointQuery instanceof EndpointJsonQuery<?>)) {
               return null;
           }

            queryFromLookupQuery = (EndpointJsonQuery<?>) endpointQuery;
        }
        else {
            queryFromLookupQuery = lookupService.createQueryFromLookupQuery(query, parentQuery,
                                                                lookupQuery, jsonEntity);
            // move after the key is read, before a skipped lookup returns
            moveCollidingField(jsonEntity, getLookupName(parentQuery, lookupQuery));

            // the entity doesn't have the lookup key
            if(queryFromLookupQuery == null) {
                return null;
            }
        }

        Object lookupJson = runLookupQuery(queryFromLookupQuery);

        if(jsonProvider.isMap(lookupJson) && queryFromLookupQuery.isExpanded()) {
            final int expandLevels = queryFromLookupQuery.isExpandTop() ? 1 : 0;
            final LookupMap lookupMap = new LookupMap(expandLevels);
            lookupMap.putAll(((Map<?, ?>) lookupJson));

            lookupJson = lookupMap;
        }
        else if(jsonProvider.isArray(lookupJson) && queryFromLookupQuery.isExpanded()) {
            final int expandLevels = queryFromLookupQuery.isExpandTop() ? 1 : 0;
            final LookupList lookupList = new LookupList(expandLevels);
            jsonProvider.toIterable(lookupJson).forEach(lookupList::add);

            lookupJson = lookupList;
        }

        if(queryFromLookupQuery instanceof EndpointJsonQuery<?>) {
           jsonProvider.setProperty(jsonEntity, ((EndpointJsonQuery<?>)queryFromLookupQuery).getEndpoint(),
                                    lookupJson);
        }
       else if(!(jsonEntity instanceof String)) {
          jsonProvider.setProperty(jsonEntity,
                                   "lookup" + (queryFromLookupQuery.getLookupDepth()),
                                   lookupJson);
       }

       return lookupJson;
    }

    /**
     * Get the name a lookup result is attached under in the parent entity.
     */
    private String getLookupName(RestJsonQuery parentQuery, JsonLookupQuery lookupQuery) {
        if(query instanceof EndpointJsonQuery) {
            return lookupQuery.getLookupEndpoint().endpoint();
        }

        return "lookup" + (parentQuery.getLookupDepth() + 1);
    }

    /**
     * Move a parent field that has the lookup's name so the lookup result doesn't overwrite it.
     */
    private void moveCollidingField(Object jsonEntity, String lookupName) {
        final String newName = lookupService.moveCollidingField(jsonEntity, lookupName);

        if(newName != null && !collisionWarned) {
            collisionWarned = true;
            LOG.warn("The field \"{}\" has the name of a lookup and is renamed to \"{}\"",
                     lookupName, newName);
        }
    }

    /**
     * Run the lookup query and return the result.
     */
    private Object runLookupQuery(RestJsonQuery lookupQuery) throws Exception {
        final List<Object> data = new ArrayList<>();

        try(final RestDataIteratorStrategy<Object> strategy = factory.createStrategy(lookupQuery)) {
            strategy.setLiveMode(isLiveMode());
            strategy.setTouchTimestamp(getTouchTimestamp());
            strategy.setLookup(true);

            while(strategy.hasNext()) {
                final Object json = strategy.next();

                if(json == null || isCancelled()) {
                    break;
                }

                // The lookup endpoint's own excludes, not the top-level query's: the page is
                // stripped before doLookups so nested lookups and the graft never carry them.
                removeExcludedFields(lookupQuery, json);
                doLookups(lookupQuery, json);
                final Object selectedJson = selectData(json, lookupQuery.getValidJsonPath(), transformer);

                if(jsonProvider.isArray(selectedJson)) {
                    jsonProvider.toIterable(selectedJson).forEach(data::add);
                }
                else if(jsonProvider.isMap(selectedJson)) {
                    data.add(selectedJson);
                }
                else if(selectedJson != null) {
                    LOG.debug("Lookup returned non-JSON value: {}", data);
                    data.add(Collections.singletonMap("Value", data));
                }
            }
        }
        catch(NullPointerException ex) {
            logException(ex);
        }

        return data;
    }

   /**
    * Removes, in place, the fields the query's endpoint declares as never to be exposed from a
    * raw response. Called on every path that hands a response body, or anything derived from it,
    * out of the runner. Nothing to remove here: only endpoint queries declare any.
    */
   protected void removeExcludedFields(Object json) {
   }

   /**
    * Removes, in place, the fields the given lookup query's own endpoint declares as never to be
    * exposed. Nothing to remove here: only endpoint queries declare any.
    */
   protected void removeExcludedFields(RestJsonQuery lookupQuery, Object json) {
   }

   @Override
   public String generateMetadata() {
      try(RestDataIteratorStrategy<Object> strategy = factory.createStrategy(query)) {
         strategy.setTouchTimestamp(getTouchTimestamp());
         final Object json = strategy.next();

         if(json == null) {
            return "{}";
         }

         // The metadata is shown in the query editor and saved with the query, so it must not
         // carry a field the endpoint declares as never to be exposed.
         removeExcludedFields(json);

         ObjectMapper mapper = new ObjectMapper();
         return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(json);
      }
      catch(Exception ex) {
         if(!(ex instanceof InterruptedException) || !isCancelled()) {
            logException(ex);
         }
      }

      return "{}";
   }

   private static final String SAMPLE_ROWS_PROPERTY = "rest.sample.rows";
   private static final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
   protected final RestDataIteratorStrategyFactory<RestJsonQuery, Object> factory;
   private final LookupService lookupService;
   protected final JsonTransformer transformer;
   private final JsonProvider jsonProvider;
   private boolean collisionWarned;
}
