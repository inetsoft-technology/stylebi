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

import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.rest.json.RestDataIteratorStrategyFactory;
import inetsoft.uql.rest.RestJsonQueryRunner;
import inetsoft.uql.rest.json.JsonTransformer;
import inetsoft.uql.rest.json.RestJsonQuery;
import inetsoft.uql.rest.json.lookup.LookupService;
import inetsoft.util.CoreTool;
import inetsoft.util.ThreadContext;

import java.util.HashSet;
import java.util.ResourceBundle;
import java.util.Set;

/**
 * Runs a GraphQL query and reads the {@code errors} member of each answer, which a GraphQL server
 * returns with HTTP 200. An answer with errors and no data fails with the server's messages
 * instead of the error the JSON path raises on the missing data; an answer with errors and data
 * that the JSON path can use loads the data and tells the user the messages.
 */
public class GraphQLQueryRunner extends RestJsonQueryRunner {
   public GraphQLQueryRunner(RestJsonQuery query,
                             RestDataIteratorStrategyFactory<RestJsonQuery, Object> factory,
                             LookupService lookupService, JsonTransformer transformer)
   {
      super(query, factory, lookupService, transformer);
   }

   @Override
   protected Object selectResponse(Object json) throws Exception {
      final String errors = GraphQLErrors.describe(json);

      if(errors == null) {
         return super.selectResponse(json);
      }

      if(!GraphQLErrors.hasData(json)) {
         throw new GraphQLResponseException(format("inetsoft.uql.rest.json.graphqlErrors", errors),
                                            null);
      }

      final Object selected;

      try {
         selected = super.selectResponse(json);
      }
      catch(Exception ex) {
         // the path points into a part of the answer the errors explain; the path error stays in
         // the log
         throw new GraphQLResponseException(format("inetsoft.uql.rest.json.graphqlErrors", errors),
                                            ex);
      }

      // A paged query receives errors page after page; tell the user once. The message is raised
      // at error level because a result that came with an error message is not cached (see
      // AssetDataCache), and a cache hit does not replay the message: the user would see the
      // columns that came back empty without the reason.
      if(warned.add(errors)) {
         CoreTool.addUserMessage(format("inetsoft.uql.rest.json.graphqlPartialErrors", errors),
                                 ConfirmException.ERROR);
      }

      return selected;
   }

   private static String format(String key, String errors) {
      return String.format(ResourceBundle.getBundle("inetsoft.uql.rest.json.Bundle",
                                                    ThreadContext.getLocale()).getString(key),
                           errors);
   }

   private final Set<String> warned = new HashSet<>();

   private static final class GraphQLResponseException extends RuntimeException {
      GraphQLResponseException(String message, Throwable cause) {
         super(message, cause);
      }
   }
}
