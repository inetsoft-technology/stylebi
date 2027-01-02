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
package inetsoft.web.viewsheet.service;

import inetsoft.report.TableLens;
import jakarta.servlet.http.HttpServletResponse;

import java.awt.Point;
import java.io.IOException;
import java.io.OutputStream;
import java.util.function.BiConsumer;

public class ExportResponse {
   public ExportResponse(OutputStream output) {
      this.output = output;
      this.response = null;
   }

   public ExportResponse(HttpServletResponse response) {
      this.response = response;
      this.output = null;
   }

   public boolean isHttp() {
      return response != null;
   }

   public void setHeader(String name, String value) {
      if(response == null) {
         throw new IllegalStateException("Header cannot be set on direct export response");
      }

      response.setHeader(name, value);
   }

   public void setContentType(String type) {
      if(response == null) {
         throw new IllegalStateException("Header cannot be set on direct export response");
      }

      response.setContentType(type);
   }

   public void setContentLength(int length) {
      if(response == null) {
         throw new IllegalStateException("Header cannot be set on direct export response");
      }

      response.setContentLength(length);
   }

   public OutputStream getOutputStream() throws IOException {
      if(response != null) {
         return response.getOutputStream();
      }
      else {
         return output;
      }
   }

   /**
    * Optional observer a CSV export calls with each table assembly name and its lens just before
    * the table is written (Bug #80182).
    */
   public BiConsumer<String, TableLens> getTableObserver() {
      return tableObserver;
   }

   public void setTableObserver(BiConsumer<String, TableLens> tableObserver) {
      this.tableObserver = tableObserver;
   }

   /**
    * Whether the export writes the execution and Export History audit records. True for every
    * export a person asked for; an internal render the caller takes to look at its own work
    * (not delivered as an export) turns it off.
    */
   public boolean isAuditExport() {
      return auditExport;
   }

   public void setAuditExport(boolean auditExport) {
      this.auditExport = auditExport;
   }

   /**
    * Whether a chart that scrolls on the page is fitted into its assembly region instead of being
    * expanded to its full content size (Bug #84880). Off by default, so a viewer or scheduler
    * export keeps the "Expand Components" behavior. Honored by the exporters that extend
    * AbstractVSExporter.
    */
   public boolean isFitCharts() {
      return fitCharts;
   }

   public void setFitCharts(boolean fitCharts) {
      this.fitCharts = fitCharts;
   }

   /**
    * The viewsheet position drawn at the top-left pixel of an exported PNG, for a caller that
    * looks for an assembly in the image. Set after a PNG export of a single state to a stream;
    * <tt>null</tt> for other formats, for an HTTP response, and for several states (bookmarks),
    * whose images are stacked and have no common origin.
    */
   public Point getImageOrigin() {
      return imageOrigin;
   }

   public void setImageOrigin(Point imageOrigin) {
      this.imageOrigin = imageOrigin;
   }

   private Point imageOrigin;
   private BiConsumer<String, TableLens> tableObserver;
   private boolean fitCharts;
   private boolean auditExport = true;
   private final OutputStream output;
   private final HttpServletResponse response;
}
