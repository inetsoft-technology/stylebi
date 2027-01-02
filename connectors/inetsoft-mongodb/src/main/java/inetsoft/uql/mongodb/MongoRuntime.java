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
package inetsoft.uql.mongodb;

import com.mongodb.client.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.JsonTable;
import inetsoft.util.ResourceCache;
import inetsoft.util.Tool;
import org.apache.commons.lang3.ArrayUtils;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@SuppressWarnings("unused")
public class MongoRuntime extends TabularRuntime implements TabularCatalogProvider {
   public Object getQueryResults(Document query, MongoDatabase db) {
      return getQueryResults(query, db, 0);
   }

   /**
    * @param maxRows the most documents an aggregate may read, or 0 for no limit. Applied while
    *                reading the cursor, so a capped read (a sandbox sample, bug #82630) stops after
    *                that many documents instead of loading the whole collection and trimming it.
    */
   @SuppressWarnings("unchecked")
   public Object getQueryResults(Document query, MongoDatabase db, int maxRows) {
      // Bug #84726: the connector is read-only; refuse before anything is sent to MongoDB
      requireReadOnlyQuery(query);

      // cannot run a command as this will be batched and that isn't supported
      // by the runcommand method
      if(query.get("aggregate") != null) {
         String collectionName = (String) query.get("aggregate");
         MongoCollection<Document> collection = db.getCollection(collectionName);
         ArrayList<Document> docs = new ArrayList<>();

         Object queryPipeline = query.get("pipeline");
         List<Document> pipelines = new ArrayList<>();

         if(queryPipeline instanceof List) {
            pipelines = (List<Document>) queryPipeline;
         }

         AggregateIterable<Document> result = collection.aggregate(pipelines);

         if(query.containsKey("allowDiskUse")) {
            result.allowDiskUse(query.getBoolean("allowDiskUse"));
         }

         if(query.containsKey("bypassDocumentValidation")) {
            result.bypassDocumentValidation(query.getBoolean("bypassDocumentValidation"));
         }

         if(query.containsKey("maxTimeMS")) {
            // Document.parse yields Integer/Double/Long depending on the literal, so read as Number
            result.maxTime(((Number) query.get("maxTimeMS")).longValue(), TimeUnit.MILLISECONDS);
         }

         if(maxRows > 0) {
            result.batchSize(maxRows);

            try(MongoCursor<Document> cursor = result.iterator()) {
               while(docs.size() < maxRows && cursor.hasNext()) {
                  docs.add(cursor.next());
               }
            }

            return docs;
         }

         result.forEach((java.util.function.Consumer<Document>) docs::add);
         return docs;
      }
      else {
         Document results = db.runCommand(query);

         // if inline is set in the query, the data returned is in 'results' instead
         // of 'result'
         if(query.get("mapReduce") != null) {
            boolean isInline = false;

            if(query.get("out") instanceof Document) {
               Document outDoc = (Document) query.get("out");
               isInline = outDoc.get("inline") != null;
            }

            return isInline ? results.get("results") : results.get("result");
         }

         if(query.get("group") != null) {
            return results.get("retval");
         }

         if(query.get("distinct") != null) {
            return results.get("values");
         }

         if(query.get("count") != null) {
            return results.get("n");
         }

         return results.get("result");
      }
   }

   /**
    * Bug #84726: the connector is read-only. Refuses, before anything reaches MongoDB, a query
    * that is not a read command or that carries a writing stage. Applied to the final parsed
    * query (after variable substitution).
    * <ul>
    *   <li>Every query document is scanned: a {@code $out} or {@code $merge} key anywhere in it
    *   (a top-level stage, or inside a {@code $lookup}, {@code $unionWith} or {@code $facet}
    *   sub-pipeline) is refused.</li>
    *   <li>{@code getQueryResults} takes the aggregate path whenever {@code aggregate} is set;
    *   any other command is run through {@code runCommand} by its first key, which must be one
    *   of {@link #READ_COMMANDS} (compared case-insensitively).</li>
    *   <li>{@code mapReduce} is only allowed with {@code out: {inline: 1}}.</li>
    * </ul>
    *
    * @throws IllegalArgumentException if the query could write.
    */
   static void requireReadOnlyQuery(Document query) {
      if(query == null || query.isEmpty() || containsWriteStage(query)) {
         throw new IllegalArgumentException(READ_ONLY_MESSAGE);
      }

      if(query.get("aggregate") != null) {
         return;
      }

      String command = query.keySet().iterator().next().toLowerCase(Locale.ROOT);

      if(!READ_COMMANDS.contains(command)) {
         throw new IllegalArgumentException(READ_ONLY_MESSAGE);
      }

      if("mapreduce".equals(command) &&
         !(query.get("out") instanceof Document &&
           ((Document) query.get("out")).get("inline") != null))
      {
         throw new IllegalArgumentException(READ_ONLY_MESSAGE);
      }
   }

   private static boolean containsWriteStage(Object value) {
      if(value instanceof Map) {
         for(Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
            if(WRITE_STAGES.contains(String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT)) ||
               containsWriteStage(entry.getValue()))
            {
               return true;
            }
         }
      }
      else if(value instanceof Iterable) {
         for(Object item : (Iterable<?>) value) {
            if(containsWriteStage(item)) {
               return true;
            }
         }
      }

      return false;
   }

   public XTableNode runQuery(TabularQuery query, VariableTable params) {
      MongoQuery query0 = (MongoQuery) query;
      MongoDataSource ds = (MongoDataSource) query.getDataSource();
      String qstr = query0.getQueryString();

      try {
         com.mongodb.MongoClient mongoClient = pool.get(ds);

         MongoDatabase db = mongoClient.getDatabase(ds.getDB());
         Document queryDoc = Document.parse(qstr);

         int maxRows = TabularUtil.getMaxRows(query, params);
         final JsonTable table = new JsonTable();
         table.setMaxRows(maxRows);
         table.applyQueryColumnTypes(query);
         table.load(toJavaValues(getQueryResults(queryDoc, db, maxRows)));
         return table;
      }
      catch(Exception ex) {
         LOG.warn("Failed to execute MongoDB query: " + qstr, ex);
         Tool.addUserMessage("Failed to execute MongoDB query: " + qstr +
                             " (" + ex.getMessage() + ")");
         handleError(params, ex, () -> null);
      }

      return null;
   }

   /**
    * Bug #85661: replace the driver's Decimal128, which is a Number and so would be kept in the
    * table, where the core can't read it back from a swap file. Arrays in a document are shown as
    * text, so they are left alone.
    */
   @SuppressWarnings("unchecked")
   private static Object toJavaValues(Object results) {
      if(results instanceof List) {
         ((List<Object>) results).replaceAll(MongoRuntime::toJavaValue);
         return results;
      }

      return toJavaValue(results);
   }

   @SuppressWarnings("unchecked")
   private static Object toJavaValue(Object value) {
      if(value instanceof Decimal128) {
         Decimal128 decimal = (Decimal128) value;

         if(decimal.isNaN() || decimal.isInfinite()) {
            return decimal.doubleValue();
         }

         // not bigDecimalValue(), which throws on negative zero. Parsing the text keeps its
         // scale, so one -0.00 doesn't turn the whole column into double
         return new BigDecimal(decimal.toString());
      }

      if(value instanceof Map) {
         ((Map<String, Object>) value).entrySet()
            .forEach(entry -> entry.setValue(toJavaValue(entry.getValue())));
      }

      return value;
   }

   public void testDataSource(TabularDataSource<?> ds0, VariableTable params) throws Exception {
      MongoDataSource ds = (MongoDataSource) ds0;
      com.mongodb.MongoClient mongoClient = pool.get(ds);
      mongoClient.listDatabaseNames().first();

      String db = ds.getDB();
      String[] dbs = ds.getDatabaseNames();

      if(db != null && !db.isEmpty() && dbs.length > 0 && !ArrayUtils.contains(dbs, db)) {
         throw new RuntimeException("Database is not found: " + db);
      }
   }

   @Override
   public TabularCatalog listDatasets(TabularDataSource<?> dataSource) throws Exception {
      MongoDataSource ds = (MongoDataSource) dataSource;
      requireDatabase(ds);

      com.mongodb.MongoClient mongoClient = pool.get(ds);
      MongoDatabase db = mongoClient.getDatabase(ds.getDB());
      return MongoCatalog.listDatasets(db);
   }

   @Override
   public TabularDatasetSchema describeDataset(TabularDataSource<?> dataSource, String datasetId)
      throws Exception
   {
      MongoDataSource ds = (MongoDataSource) dataSource;
      requireDatabase(ds);

      com.mongodb.MongoClient mongoClient = pool.get(ds);
      MongoDatabase db = mongoClient.getDatabase(ds.getDB());
      return MongoCatalog.describeDataset(db, datasetId);
   }

   /**
    * An unconfigured database must throw, not silently enumerate nothing (and must not be
    * confused with "the database exists but holds no collections", which is a different, legal,
    * empty result). Checked before {@link #pool}/{@code getDatabase} are even reached, so a
    * blank/null database name never reaches the driver at all. Mirrors
    * {@code CassandraRuntime.requireKeyspace}.
    */
   private static void requireDatabase(MongoDataSource ds) throws Exception {
      if(ds.getDB() == null || ds.getDB().isBlank()) {
         throw new Exception("Data source '" + ds.getName() +
            "' has no database configured; cannot enumerate its collections.");
      }
   }

   private static final String READ_ONLY_MESSAGE =
      "Only read-only queries are allowed (aggregate without $out or $merge, count, distinct, " +
      "find, group, inline mapReduce); the MongoDB connector is read-only.";
   private static final Set<String> READ_COMMANDS =
      Set.of("aggregate", "count", "distinct", "find", "group", "mapreduce");
   private static final Set<String> WRITE_STAGES = Set.of("$out", "$merge");
   private static final Logger LOG = LoggerFactory.getLogger(MongoRuntime.class.getName());
   private static final ResourceCache<MongoDataSource, com.mongodb.MongoClient> pool =
      new ResourceCache<MongoDataSource, com.mongodb.MongoClient>(100, 60000 * 5) {
         protected com.mongodb.MongoClient create(MongoDataSource key) throws Exception {
            return key.getMongoClient();
         }

         @Override
         protected void processRemoved(com.mongodb.MongoClient value) {
            value.close();
         }
      };
}
