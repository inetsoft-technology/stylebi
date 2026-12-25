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

import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.rest.*;
import inetsoft.uql.rest.json.lookup.LookupService;
import inetsoft.uql.rest.pagination.HttpResponseParameterParser;
import inetsoft.uql.tabular.TabularDataSource;
import inetsoft.uql.tabular.TabularQuery;

public class EndpointJsonRuntime extends RestJsonRuntime {
   /**
    * Run a working copy of the query that a subclass made in its own {@code runQuery}, and hand
    * what the run reported back to the query it was called with.
    *
    * <p>The runner records its by-products (response shape, sample rows, timeout, row-limit and
    * completion flags) on the query it is given, which is the working copy here. The caller
    * ({@code TabularHandler.execute}) reads them from the query it passed in, and
    * {@code TabularQuery.clone()} clears them on every copy, so without this copy-back a runtime
    * that clones again reports nothing, with no error.</p>
    *
    * @param original the query this runtime was called with.
    * @param copy     the working copy to run; it carries any per-run adjustments.
    */
   protected final XTableNode runQueryCopy(TabularQuery original, TabularQuery copy,
                                           VariableTable params)
   {
      try {
         return super.runQuery(copy, params);
      }
      finally {
         original.setResponseShape(copy.getResponseShape(), copy.isResponseShapeTruncated());
         original.setSampleRows(copy.getSampleRows(), copy.isSampleRowsTruncated());
         original.setTimedOutSeconds(copy.getTimedOutSeconds());
         original.setRowLimitReached(copy.isRowLimitReached());
         original.setRunCompleted(copy.isRunCompleted());
      }
   }

   @Override
   public void testDataSource(TabularDataSource ds, VariableTable params) throws Exception {
      if(!(ds instanceof EndpointJsonDataSource)) {
         throw new IllegalArgumentException(
            "Only subclasses of EndpointJsonDataSource are supported");
      }

      EndpointJsonDataSource dataSource = (EndpointJsonDataSource) ds;

      if(dataSource.getTestSuffix() == null) {
         super.testDataSource(ds, params);
         return;
      }

      RestJsonQuery query = new RestJsonQuery(dataSource.getType());
      query.setDataSource(dataSource);
      query.setSuffix(dataSource.getTestSuffix());
      query.setIgnoreBaseUrl(dataSource.isIgnoreBaseUrlForTest());

      RestQuotaManager.withQuota(dataSource, () -> testDataSource(dataSource, query));
   }

   @Override
   protected QueryRunner getQueryRunner(AbstractRestQuery q) {
      final EndpointJsonQuery<?> query = (EndpointJsonQuery<?>) q;
      final JsonTransformer transformer = new JsonTransformer();
      final JsonRestDataIteratorStrategyFactory factory = new JsonRestDataIteratorStrategyFactory(
         transformer, new HttpResponseParameterParser(transformer));
      final LookupService lookupService = new LookupService();
      return new EndpointJsonQueryRunner(query, factory, lookupService, transformer);
   }

   private void testDataSource(EndpointJsonDataSource dataSource, RestJsonQuery query)
      throws Exception
   {
      try(HttpHandler handler = new HttpHandler();
          HttpResponse response = handler.executeRequest(RestRequest.fromQuery(query)))
      {
         dataSource.validateTestResponse(response);
      }
      catch(RestResponseException e) {
         throw dataSource.translateTestFailure(e);
      }
   }
}
