/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.uql.rest.json;

import inetsoft.test.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A chunked InfluxDB v1 query answers with one JSON object per series on separate lines. All of
 * them must be read, not just the first.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, CredentialTestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class JsonTransformerChunkedTest {
   private static final String PATH = "$.results[0].series[*].values[*]";

   private static InputStream stream(String json) {
      return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
   }

   private static String series(String host, int... values) {
      final StringBuilder rows = new StringBuilder();

      for(int v : values) {
         rows.append(rows.length() == 0 ? "" : ",").append("[\"t\",").append(v).append("]");
      }

      return "{\"results\":[{\"statement_id\":0,\"series\":[{\"name\":\"cpu\",\"tags\":{\"host\":\""
         + host + "\"},\"columns\":[\"time\",\"usage_user\"],\"values\":[" + rows + "]}]}]}";
   }

   @Test
   void chunkedResponseReadsEverySeries() {
      final String body = series("db-1", 1, 2) + "\n" + series("db-2", 3) + "\n" +
         series("db-3", 4, 5, 6) + "\n";

      final List<?> rows = (List<?>) new JsonTransformer().transform(stream(body), PATH);

      assertEquals(6, rows.size());
   }

   private static String partialSeries(String host, boolean partial, int... values) {
      final String body = series(host, values);
      // statement-level flag, as InfluxDB sets it on every chunk but the last of a statement
      return partial ? body.replace("}]}]}", "}],\"partial\":true}]}") : body;
   }

   @Test
   @SuppressWarnings("unchecked")
   void chunkedResponseDropsPartialFlagOfFinishedStatement() {
      final String body = partialSeries("db-1", true, 1, 2) + "\n" +
         partialSeries("db-2", true, 3) + "\n" + partialSeries("db-3", false, 4) + "\n";

      final java.util.Map<String, Object> json =
         (java.util.Map<String, Object>) new JsonTransformer().transform(stream(body));
      final java.util.Map<String, Object> statement =
         (java.util.Map<String, Object>) ((List<?>) json.get("results")).get(0);

      assertEquals(3, ((List<?>) statement.get("series")).size());
      assertNull(statement.get("partial"));
   }

   @Test
   @SuppressWarnings("unchecked")
   void chunkedResponseCutShortStaysPartial() {
      final String body = partialSeries("db-1", true, 1) + "\n" +
         partialSeries("db-2", true, 2) + "\n";

      final java.util.Map<String, Object> json =
         (java.util.Map<String, Object>) new JsonTransformer().transform(stream(body));
      final java.util.Map<String, Object> statement =
         (java.util.Map<String, Object>) ((List<?>) json.get("results")).get(0);

      assertEquals(Boolean.TRUE, statement.get("partial"));
   }

   @Test
   void chunkedResponseKeepsSeriesAsOneList() throws IOException {
      final String body = series("db-1", 1) + "\n" + series("db-2", 2) + "\n";

      final List<?> series = (List<?>) new JsonTransformer()
         .transform(stream(body), "$.results[0].series");

      assertEquals(2, series.size());
   }

   @Test
   void unchunkedResponseIsUnchanged() {
      final String body = "{\"results\":[{\"statement_id\":0,\"series\":["
         + "{\"name\":\"cpu\",\"values\":[[\"t\",1],[\"t\",2]]},"
         + "{\"name\":\"cpu\",\"values\":[[\"t\",3]]}]}]}\n";

      final List<?> rows = (List<?>) new JsonTransformer().transform(stream(body), PATH);

      assertEquals(3, rows.size());
   }

   // a multi-value body that is not "results" objects is read as JSON Lines (#83484), only the
   // "results" form is merged as chunks
   @Test
   void otherJsonLinesReadsAllValues() {
      final Object json = new JsonTransformer().transform(stream("{\"a\":1}\n{\"a\":2}"));

      final List<?> values = (List<?>) json;

      assertEquals(2, values.size());
      assertEquals(1, ((java.util.Map<?, ?>) values.get(0)).get("a"));
      assertEquals(2, ((java.util.Map<?, ?>) values.get(1)).get("a"));
   }

   @Test
   void chunkedResponseWithNonResultsValueFailsLoudly() {
      final String body = series("db-1", 1) + "\n{\"error\":\"boom\"}\n";

      assertThrows(RuntimeException.class,
                   () -> new JsonTransformer().transform(stream(body), PATH));
   }

   @Test
   @SuppressWarnings("unchecked")
   void chunkedResponseKeepsErrorOfALaterChunk() {
      final String body = partialSeries("db-1", true, 1, 2) + "\n" +
         "{\"results\":[{\"statement_id\":0,\"error\":\"max-row-limit exceeded\"}]}\n";
      final java.util.Map<String, Object> json =
         (java.util.Map<String, Object>) new JsonTransformer().transform(stream(body));
      final java.util.Map<String, Object> statement =
         (java.util.Map<String, Object>) ((List<?>) json.get("results")).get(0);
      assertEquals("max-row-limit exceeded", statement.get("error"));
      assertEquals(Boolean.TRUE, statement.get("partial"));
   }
}
