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

package inetsoft.web.wiz.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

/**
 * Request body for {@code POST /api/wiz/viewsheet/hyperlink} (set) and
 * {@code POST /api/wiz/viewsheet/hyperlink/read}.
 *
 * <p>{@code { runtimeId, viewsheetIdentifier?, assemblyName?, field?, target?, header?,
 * link: { linkType, webLink?, assetLinkPath?, ... }, linkUri? } }.
 *
 * <p>The spot is named the way a chat user names it, not by Composer cell coordinates: a bound
 * {@code field}, plus a chart {@code target} ({@code field}, {@code axis}, {@code title},
 * {@code emptyPlot}) or a table {@code header} flag. The service translates it into the region
 * the hyperlink dialog addresses, against the assembly's own type and rendered table.
 * {@code link} is the same agent-facing object the Composer hyperlink endpoints take (see
 * {@code AssemblyHyperlinkService}); it is ignored by the read.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class HyperlinkRequest {
   public String getRuntimeId() {
      return runtimeId;
   }

   public void setRuntimeId(String runtimeId) {
      this.runtimeId = runtimeId;
   }

   /** Durable identifier used to reopen a reaped runtime and as the persist target. */
   public String getViewsheetIdentifier() {
      return viewsheetIdentifier;
   }

   public void setViewsheetIdentifier(String viewsheetIdentifier) {
      this.viewsheetIdentifier = viewsheetIdentifier;
   }

   /** Optional; the sole/primary wiz assembly when absent. */
   public String getAssemblyName() {
      return assemblyName;
   }

   public void setAssemblyName(String assemblyName) {
      this.assemblyName = assemblyName;
   }

   /** The bound field the link attaches to: a chart field, a table column, a crosstab measure. */
   public String getField() {
      return field;
   }

   public void setField(String field) {
      this.field = field;
   }

   /** {@code field}, {@code axis}, {@code title}, {@code emptyPlot} or {@code whole}. */
   public String getTarget() {
      return target;
   }

   public void setTarget(String target) {
      this.target = target;
   }

   /** A plain table's column header rather than its data cells. */
   public boolean isHeader() {
      return header;
   }

   public void setHeader(boolean header) {
      this.header = header;
   }

   public Map<String, Object> getLink() {
      return link;
   }

   public void setLink(Map<String, Object> link) {
      this.link = link;
   }

   public String getLinkUri() {
      return linkUri;
   }

   public void setLinkUri(String linkUri) {
      this.linkUri = linkUri;
   }

   private String runtimeId;
   private String viewsheetIdentifier;
   private String assemblyName;
   private String field;
   private String target;
   private boolean header;
   private Map<String, Object> link;
   private String linkUri;
}
