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
package inetsoft.uql.rest.json;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.InvalidJsonException;
import com.jayway.jsonpath.JsonPath;
import inetsoft.test.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, CredentialTestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class JsonTransformerTest {
   private Object transform(String body) {
      return new JsonTransformer().transform(
         new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
   }

   @Test
   void jsonLinesReturnsAllRows() {
      Object result = transform(
         "{\"id\":1}\n{\"id\":2}\n{\"id\":3}\n{\"id\":4}\n{\"id\":5}\n");
      assertInstanceOf(List.class, result);
      List<?> list = (List<?>) result;
      assertEquals(5, list.size());
      assertEquals(Map.of("id", 1), list.get(0));
      assertEquals(Map.of("id", 5), list.get(4));
   }

   @Test
   void jsonLinesWithBlankLinesAndCrlf() {
      Object result = transform("{\"id\":1}\r\n\r\n{\"id\":2}\r\n\n  {\"id\":3}");
      assertEquals(3, ((List<?>) result).size());
   }

   @Test
   void singleObjectUnchanged() {
      Object result = transform("{\"id\":1}");
      assertEquals(Map.of("id", 1), result);
      assertEquals(Map.of("id", 1), transform("{\"id\":1}\n\n"));
   }

   @Test
   void singleElementArrayStaysList() {
      Object result = transform("[{\"id\":1}]");
      assertInstanceOf(List.class, result);
      assertEquals(List.of(Map.of("id", 1)), result);
   }

   @Test
   void emptyArrayStaysEmptyList() {
      assertEquals(List.of(), transform("[]"));
   }

   @Test
   void arrayLines() {
      assertEquals(List.of(List.of(1, 2), List.of(3, 4)), transform("[1,2]\n[3,4]\n"));
   }

   @Test
   void arrayBodyIsNotFlattened() {
      assertEquals(List.of(Map.of("a", 1), Map.of("a", 2)), transform("[{\"a\":1},{\"a\":2}]"));
   }

   @Test
   void garbageTailKeepsFirstValue() {
      assertEquals(Map.of("a", 1), transform("{\"a\":1} garbage"));
      assertEquals(Map.of("a", 1), transform("{\"a\":1}\n}"));
   }

   @Test
   void scalarTailKeepsFirstValue() {
      assertEquals(Map.of("a", 1), transform("{\"a\":1} 2"));
      assertEquals(Map.of("a", 1), transform("{\"a\":1}\nnull"));
      assertEquals(Map.of("a", 1), transform("{\"a\":1}\n{\"a\":2}\n3"));
   }

   @Test
   void truncatedJsonLinesKeepsCompleteValues() {
      Object result = transform("{\"id\":1}\n{\"id\":2}\n{\"id\":");
      assertEquals(List.of(Map.of("id", 1), Map.of("id", 2)), result);
   }

   @Test
   void truncatedSecondLineKeepsFirstValue() {
      assertEquals(Map.of("id", 1), transform("{\"id\":1}\n{\"id\":"));
   }

   @Test
   void emptyBodyStillThrows() {
      for(String body : new String[] { "", "  \n" }) {
         Exception expected = assertThrows(InvalidJsonException.class, () ->
            JsonPath.using(Configuration.builder()
                              .jsonProvider(JsonTransformer.getJsonProvider()).build())
               .parse(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8))));
         Exception actual = assertThrows(InvalidJsonException.class, () -> transform(body));
         assertEquals(expected.getMessage(), actual.getMessage());
         assertTrue(actual.getMessage().contains("No content to map"));
      }
   }

   @Test
   void literalNullBodyIsNull() {
      assertNull(transform("null"));
   }

   @Test
   void pathOverloadReadsSingleValue() {
      Object result = new JsonTransformer().transform(
         new ByteArrayInputStream("{\"user\":{\"verified\":true}}".getBytes(StandardCharsets.UTF_8)),
         "$.user.verified");
      assertEquals(Boolean.TRUE, result);
   }

   @Test
   void invalidInputPrefixIsSkipped() {
      Object result = transform("ï»¿{\"id\":1}\n{\"id\":2}");
      assertEquals(2, ((List<?>) result).size());
   }

   @Test
   void jivePrefixIsSkipped() {
      Object result = transform("throw 'allowIllegalResourceCall is false.';\n{\"id\":1}\n{\"id\":2}");
      assertEquals(2, ((List<?>) result).size());
   }
}
