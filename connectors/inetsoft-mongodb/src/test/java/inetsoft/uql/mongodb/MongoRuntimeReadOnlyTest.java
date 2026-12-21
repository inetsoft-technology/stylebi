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
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84726: the connector is read-only. A write command or a writing pipeline stage must be
 * refused before anything is sent to MongoDB. No MongoDB is needed: the database is a mock and
 * must never be touched by a refused query.
 */
class MongoRuntimeReadOnlyTest {
   @ParameterizedTest
   @ValueSource(strings = {
      "{aggregate:'t', pipeline:[{$out:'x'}]}",
      "{aggregate:'t', pipeline:[{$match:{a:1}}, {$merge:{into:'x'}}]}",
      "{aggregate:'t', pipeline:[{$out:{db:'d', coll:'x'}}]}",
      "{aggregate:'t', pipeline:[{$lookup:{from:'u', as:'r', pipeline:[{$out:'x'}]}}]}",
      "{aggregate:'t', pipeline:[{$unionWith:{coll:'u', pipeline:[{$merge:{into:'x'}}]}}]}",
      "{aggregate:'t', pipeline:[{$facet:{f:[{$limit:1}, {$out:'x'}]}}]}",
      "{insert:'t', documents:[{a:1}]}",
      "{update:'t', updates:[{q:{}, u:{$set:{a:1}}}]}",
      "{delete:'t', deletes:[{q:{}, limit:0}]}",
      "{drop:'t'}",
      "{dropDatabase:1}",
      "{findAndModify:'t', query:{}, remove:true}",
      "{createIndexes:'t', indexes:[]}",
      "{create:'t'}",
      "{renameCollection:'d.t', to:'d.u'}",
      "{INSERT:'t', documents:[{a:1}]}",
      "{drop:'t', aggregate:null}",
      "{mapReduce:'t', map:'function(){}', reduce:'function(){}', out:'x'}",
      "{mapReduce:'t', map:'function(){}', reduce:'function(){}', out:{replace:'x'}}",
      "{Aggregate:'t', pipeline:[{$out:'x'}]}",
      "{}"
   })
   void writeQueryIsRefusedBeforeReachingMongo(String query) {
      MongoDatabase db = mock(MongoDatabase.class);
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> new MongoRuntime().getQueryResults(Document.parse(query), db));
      assertTrue(ex.getMessage().contains("read-only"), ex.getMessage());
      verifyNoInteractions(db);
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "{aggregate:'t', pipeline:[]}",
      "{aggregate:'t', pipeline:[{$match:{a:1}}, {$limit:5}]}",
      "{aggregate:'t', pipeline:[{$group:{_id:'$out', n:{$sum:1}}}]}",
      "{aggregate:'t', pipeline:[{$project:{m:{$mergeObjects:['$a','$b']}}}]}",
      "{aggregate:'t', pipeline:[{$lookup:{from:'u', as:'r', pipeline:[{$limit:1}]}}]}"
   })
   @SuppressWarnings("unchecked")
   void readOnlyAggregateStillRuns(String query) {
      MongoDatabase db = mock(MongoDatabase.class);
      MongoCollection<Document> collection = mock(MongoCollection.class);
      AggregateIterable<Document> it = mock(AggregateIterable.class);
      when(db.getCollection(anyString())).thenReturn(collection);
      when(collection.aggregate(anyList())).thenReturn(it);

      new MongoRuntime().getQueryResults(Document.parse(query), db);
      verify(collection).aggregate(anyList());
   }

   @Test
   void readCommandsStillRun() {
      MongoDatabase db = mock(MongoDatabase.class);
      when(db.runCommand(any(Document.class))).thenReturn(new Document("n", 3));

      assertEquals(3, new MongoRuntime().getQueryResults(Document.parse("{count:'t'}"), db));
      new MongoRuntime().getQueryResults(Document.parse("{distinct:'t', key:'a'}"), db);
      new MongoRuntime().getQueryResults(Document.parse(
         "{mapReduce:'t', map:'function(){}', reduce:'function(){}', out:{inline:1}}"), db);
      verify(db, times(3)).runCommand(any(Document.class));
   }
}
