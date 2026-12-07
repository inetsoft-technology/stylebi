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
package inetsoft.uql.rest.datasource.graphql;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.*;

/**
 * Reads the {@code errors} member of a GraphQL answer. A GraphQL server reports a failed or
 * partly denied query in an HTTP 200 answer, so the member has to be read to tell the user why a
 * query produced no data or empty columns.
 */
final class GraphQLErrors {
   private GraphQLErrors() {
   }

   /**
    * @return a semicolon-joined rendering of every message in a GraphQL {@code errors} array, or
    *         {@code null} if {@code errorsNode} isn't a non-empty array (no errors reported, or
    *         the body wasn't shaped like a GraphQL response at all).
    */
   static String extractErrorMessages(JsonNode errorsNode) {
      if(errorsNode == null || !errorsNode.isArray() || errorsNode.isEmpty()) {
         return null;
      }

      StringBuilder messages = new StringBuilder();

      for(JsonNode error : errorsNode) {
         if(messages.length() > 0) {
            messages.append("; ");
         }

         messages.append(error.path("message").asText("(no message)"));
      }

      return messages.toString();
   }

   /**
    * @param answer the parsed GraphQL answer.
    *
    * @return the distinct messages of the answer's {@code errors} array, each followed by the
    *         field path it names, joined and capped in length, or {@code null} if the answer
    *         reports no errors.
    */
   static String describe(Object answer) {
      if(!(answer instanceof Map<?, ?> map) || !(map.get("errors") instanceof List<?> errors) ||
         errors.isEmpty())
      {
         return null;
      }

      final Set<String> messages = new LinkedHashSet<>();

      for(Object error : errors) {
         messages.add(describeError(error));
      }

      final StringBuilder result = new StringBuilder();
      int shown = 0;

      for(String message : messages) {
         if(shown == MAX_MESSAGES || result.length() >= MAX_LENGTH) {
            result.append("; ... (").append(messages.size() - shown).append(" more)");
            break;
         }

         if(shown > 0) {
            result.append("; ");
         }

         result.append(message);
         shown++;
      }

      return result.toString();
   }

   /**
    * @return true if the answer has a {@code data} member that is not null.
    */
   static boolean hasData(Object answer) {
      return answer instanceof Map<?, ?> map && map.get("data") != null;
   }

   private static String describeError(Object error) {
      if(!(error instanceof Map<?, ?> map)) {
         return String.valueOf(error);
      }

      final Object message = map.get("message");
      final StringBuilder text = new StringBuilder(message == null ? "(no message)" :
                                                      message.toString());

      if(map.get("path") instanceof List<?> path && !path.isEmpty()) {
         final StringJoiner joined = new StringJoiner(".");
         path.forEach(step -> joined.add(String.valueOf(step)));
         text.append(" (at ").append(joined).append(')');
      }

      return text.toString();
   }

   private static final int MAX_MESSAGES = 10;
   private static final int MAX_LENGTH = 1000;
}
