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
package inetsoft.uql.rest.datasource.xero;

import inetsoft.uql.rest.json.EndpointJsonQuery;
import inetsoft.uql.rest.json.SuffixTemplate;
import inetsoft.uql.rest.json.TemplateComponent;
import inetsoft.uql.rest.pagination.*;
import inetsoft.uql.tabular.*;
import inetsoft.sree.SreeEnv;

import java.util.List;
import java.util.Map;

@View(vertical = true, value = {
   @View1("endpoint"),
   @View1(type = ViewType.PANEL, align = ViewAlign.LEFT, visibleMethod = "isCustomEndpoint",
      elements = {
         @View2(value = "templateEndpt"),
         @View2(type = ViewType.BUTTON, text = "Apply Endpoint Template",
            button = @Button(type = ButtonType.METHOD, method = "applyEndpointTemplate"))
      }),
   @View1(value = "customEndpt", visibleMethod = "isCustomEndpoint"),
   @View1("parameters"),
   @View1("additionalParameters"),
   @View1("jsonPath"),
   @View1(type = ViewType.LABEL, text = "Example: $.store.book"),
   @View1("expanded"),
   @View1(value = "expandedPath", visibleMethod = "isExpanded"),
   @View1(value = "timeout"),
   @View1(type = ViewType.PANEL, col = 1, align = ViewAlign.LEFT, visibleMethod = "isLookupEnabled",
      elements = {
      @View2(type = ViewType.BUTTON, text = "Add Lookup Query", paddingRight = 20,
         button = @Button(type = ButtonType.METHOD, method = "addLookupQuery",
            enabledMethod = "isAddLookupQueryButtonEnabled")),
      @View2(type = ViewType.BUTTON, text = "Remove Lookup Query",
         button = @Button(type = ButtonType.METHOD, method = "removeLookupQuery",
            enabledMethod = "isRemoveLookupQueryButtonEnabled"))
   }),
   @View1(value = "lookupEndpoint0", visibleMethod = "isLookupEndpointVisible0"),
   @View1(value = "lookupEndpoint1", visibleMethod = "isLookupEndpointVisible1"),
   @View1(value = "lookupEndpoint2", visibleMethod = "isLookupEndpointVisible2"),
   @View1(value = "lookupEndpoint3", visibleMethod = "isLookupEndpointVisible3"),
   @View1(value = "lookupEndpoint4", visibleMethod = "isLookupEndpointVisible4"),
   @View1(type = ViewType.PANEL, colspan = 2, elements = {
      @View2(value = "lookupExpanded", visibleMethod = "isLookupEndpointVisible0", paddingRight = 30),
      @View2(value = "lookupTopLevelOnly", visibleMethod = "isLookupExpandTopVisible", align = ViewAlign.FILL)
   }),
   //Pagination for custom endpoints
   @View1(value = "paginationType", visibleMethod = "isCustomEndpoint"),
   @View1(type = ViewType.PANEL, visibleMethod = "isCustomEndpoint", elements = {
      // page count
      @View2(value = "totalPagesParamValue", visibleMethod = "isPageCountPagination", row = 0, col = 0),
      @View2(type = ViewType.EDITOR, value = "totalPagesParamType", visibleMethod = "isPageCountPagination", row = 0, col = 2),

      // iteration
      @View2(value = "hasNextParamValue", visibleMethod = "isIterationPagination", row = 1, col = 0),
      @View2(type = ViewType.EDITOR, value = "hasNextParamType", visibleMethod = "isIterationPagination", row = 1, col = 2),
      @View2(value = "pageOffsetParamToReadValue", visibleMethod = "isIterationPagination", row = 2, col = 0),
      @View2(type = ViewType.EDITOR, value = "pageOffsetParamToReadType", visibleMethod = "isIterationPagination", row = 2, col = 2),
      @View2(value = "pageOffsetParamToWriteValue", visibleMethod = "isIterationPagination", row = 3, col = 0),
      @View2(type = ViewType.EDITOR, value = "pageOffsetParamToWriteType", visibleMethod = "isIterationPagination", row = 3, col = 2),
      @View2(value = "incrementOffset", visibleMethod = "isIterationPagination", row = 4),

      // link iteration
      @View2(value = "linkParamValue", visibleMethod = "isLinkIterationPagination", row = 5, col = 0),
      @View2(type = ViewType.EDITOR, value = "linkParamType", visibleMethod = "isLinkIterationPagination", row = 5, col = 2),
      @View2(value = "linkRelation", visibleMethod = "isLinkHeaderParamDisplayed", row = 6),

      // total count
      @View2(value = "totalCountParamValue", visibleMethod = "isTotalCountPagination", row = 7, col = 0),
      @View2(type = ViewType.EDITOR, value = "totalCountParamType", visibleMethod = "isTotalCountPagination", row = 7, col = 2),

      // total count + offset
      @View2(value = "offsetParamValue", visibleMethod = "isTotalCountAndOffsetPagination", row = 8, col = 0),
      @View2(type = ViewType.EDITOR, value = "offsetParamType", visibleMethod = "isTotalCountAndOffsetPagination", row = 8, col = 2),

      // shared
      @View2(value = "pageNumberParamToWriteValue", visibleMethod = "isPageCountOrTotalCountAndPagePagination", row = 9, col = 0),
      @View2(type = ViewType.EDITOR, value = "pageNumberParamToWriteType", visibleMethod = "isPageCountOrTotalCountAndPagePagination", row = 9, col = 2),
      @View2(value = "zeroBasedPageIndex", visibleMethod = "isPageCountOrTotalCountAndPagePagination", row = 10),
      @View2(value = "maxResultsPerPage", visibleMethod = "isTotalCountPagination", row = 11),
   }),
})
public class XeroQuery extends EndpointJsonQuery<XeroEndpoint> {
   public XeroQuery() {
      super(XeroDataSource.TYPE);
      setJsonPath("$");
   }

   @Override
   protected void updatePagination(XeroEndpoint endpoint) {
      if(endpoint.isPaged()) {
         paginationSpec = PaginationSpec.builder()
            .type(PaginationType.PAGE)
            .pageNumberParamToWrite(PaginationParamType.QUERY, "page")
            .recordCountPath(endpoint.getPaginationPath())
            .build();
      }
      else {
         paginationSpec = PaginationSpec.builder()
            .type(PaginationType.NONE)
            .build();
      }
   }

   /**
    * Reading one record by the optional trailing path id (e.g. {@code /Invoices/{id}}) returns
    * a single-resource response that is not a page of a list, so it must not be paginated.
    * The decision is made at run time from the current parameter value; the persisted
    * pagination spec is not changed.
    */
   @Override
   public PaginationType getPaginationType() {
      return isSingleRecordRead() ? PaginationType.NONE : super.getPaginationType();
   }

   @Override
   public PaginationSpec getPaginationSpec() {
      return isSingleRecordRead() ? NO_PAGINATION : super.getPaginationSpec();
   }

   @Override
   public boolean isPaged() {
      return !isSingleRecordRead() && super.isPaged();
   }

   /**
    * Determines if the query is a read of a single record, that is, the selected endpoint is
    * a paged one, its last path segment is an optional variable (the record id), and that
    * variable has a value. Required path variables (e.g. the project id of the projects
    * endpoints) are not considered.
    */
   private boolean isSingleRecordRead() {
      if(isCustomEndpoint() || getEndpoint() == null) {
         return false;
      }

      final XeroEndpoint xeroEndpoint = getEndpointMap().get(getEndpoint());

      if(xeroEndpoint == null || !xeroEndpoint.isPaged() || xeroEndpoint.getSuffix() == null) {
         return false;
      }

      final List<TemplateComponent> path =
         new SuffixTemplate(xeroEndpoint.getSuffix()).getPath();

      if(path.isEmpty()) {
         return false;
      }

      final TemplateComponent last = path.get(path.size() - 1);

      if(!last.isVariable() || last.isRequired()) {
         return false;
      }

      final RestParameters params = getParameters();

      if(params == null) {
         return false;
      }

      for(RestParameter parameter : params.getParameters()) {
         if(last.getValue().equals(parameter.getName())) {
            return parameter.getValue() != null && !parameter.getValue().trim().isEmpty();
         }
      }

      return false;
   }

   @Override
   public Map<String, XeroEndpoint> getEndpointMap() {
      if("true".equals(SreeEnv.getProperty("debug.endpoints"))) {
         return Endpoints.load(XeroEndpoints.class);
      }

      return Singleton.INSTANCE.endpoints;
   }

   private static final PaginationSpec NO_PAGINATION =
      PaginationSpec.builder().type(PaginationType.NONE).build();

   enum Singleton {
      INSTANCE;
      private final Map<String, XeroEndpoint> endpoints =
         Endpoints.load(XeroEndpoints.class);
    }
}
