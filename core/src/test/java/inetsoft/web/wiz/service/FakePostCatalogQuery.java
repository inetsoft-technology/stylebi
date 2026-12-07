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

import inetsoft.uql.tabular.Property;
import inetsoft.uql.tabular.RestParameters;
import inetsoft.uql.tabular.TabularQuery;
import inetsoft.uql.tabular.View;
import inetsoft.uql.tabular.View1;

import java.util.Map;

/**
 * Minimal, REAL (non-mock) stand-in for a catalogue connector with POST endpoints, modeled on
 * {@code CopperQuery}/{@code ClockifyQuery} (a POST endpoint's {@code bodyTemplate} kept on a
 * private field, copied into {@code requestBody} only by the dialog button method
 * {@code populateRequestBodyTemplate(String)}) and {@code InfluxDBQuery} (a POST endpoint with no
 * template). Setting the endpoint decides the request type, as {@code updatePagination} does, and
 * a GET endpoint clears the body.
 *
 * <ul>
 *   <li>{@code Search}: POST with the template {@value #SEARCH_TEMPLATE}.</li>
 *   <li>{@code Report}: POST with the template {@value #REPORT_TEMPLATE}.</li>
 *   <li>{@code Query}: POST, no template.</li>
 *   <li>{@code List}: GET.</li>
 * </ul>
 */
@View(vertical = true, value = {
   @View1("endpoint"),
   @View1("parameters"),
   @View1("requestType"),
   @View1("requestBody"),
   @View1("suffix"),
   @View1("jsonPath"),
   @View1("expanded"),
   @View1("expandedPath"),
})
public class FakePostCatalogQuery extends TabularQuery {
   static final String SEARCH_TEMPLATE = "{\"page_size\":200}";
   static final String REPORT_TEMPLATE = "{\"report\":\"summary\"}";

   public FakePostCatalogQuery() {
      super("FakePostCatalog");
   }

   @Property(label = "Endpoint", required = true)
   public String getEndpoint() {
      return endpoint;
   }

   public void setEndpoint(String endpoint) {
      if(endpoint != null && endpoint.equals(this.endpoint)) {
         return;
      }

      this.endpoint = endpoint;
      Endpoint def = ENDPOINTS.get(endpoint);

      if(def != null && def.post()) {
         requestType = "POST";
         bodyTemplate = def.bodyTemplate();
      }
      else {
         requestType = "GET";
         bodyTemplate = null;
         requestBody = null;
      }
   }

   @Property(label = "Parameters", required = true)
   public RestParameters getParameters() {
      return parameters;
   }

   public void setParameters(RestParameters parameters) {
      this.parameters = parameters;
   }

   @Property(label = "Request Type")
   public String getRequestType() {
      return requestType;
   }

   @Property(label = "Request Body")
   public String getRequestBody() {
      return requestBody;
   }

   /** Ignores null, exactly {@code InfluxDBQuery.setRequestBody}: the case that a null write cannot clear. */
   public void setRequestBody(String requestBody) {
      if(requestBody != null) {
         this.requestBody = requestBody;
      }
   }

   @Property(label = "Suffix")
   public String getSuffix() {
      return endpoint == null ? null : "/" + endpoint.toLowerCase();
   }

   /** No-op, matching {@code EndpointJsonQuery.setSuffix}. */
   public void setSuffix(String suffix) {
   }

   @Property(label = "Json Path")
   public String getJsonPath() {
      return jsonPath;
   }

   public void setJsonPath(String jsonPath) {
      this.jsonPath = jsonPath;
   }

   @Property(label = "Expanded")
   public Boolean getExpanded() {
      return expanded;
   }

   public void setExpanded(Boolean expanded) {
      this.expanded = expanded;
   }

   @Property(label = "Expanded Path")
   public String getExpandedPath() {
      return expandedPath;
   }

   public void setExpandedPath(String expandedPath) {
      this.expandedPath = expandedPath;
   }

   /** The dialog button method, exactly {@code CopperQuery.populateRequestBodyTemplate}. */
   public void populateRequestBodyTemplate(String sessionId) {
      setRequestBody(bodyTemplate);
   }

   public boolean isPaged() {
      return false;
   }

   public String[][] getEndpoints() {
      return ENDPOINTS.keySet().stream()
         .map(name -> new String[] { name, name })
         .toArray(String[][]::new);
   }

   public String[][] getLookupEndpoints(int index) {
      return new String[0][];
   }

   private record Endpoint(boolean post, String bodyTemplate) {
   }

   private static final Map<String, Endpoint> ENDPOINTS = Map.of(
      "Search", new Endpoint(true, SEARCH_TEMPLATE),
      "Report", new Endpoint(true, REPORT_TEMPLATE),
      "Query", new Endpoint(true, null),
      "List", new Endpoint(false, null));

   private String endpoint;
   private String requestType = "GET";
   private String requestBody;
   private String bodyTemplate;
   private RestParameters parameters = new RestParameters();
   private String jsonPath;
   private Boolean expanded;
   private String expandedPath;
}
