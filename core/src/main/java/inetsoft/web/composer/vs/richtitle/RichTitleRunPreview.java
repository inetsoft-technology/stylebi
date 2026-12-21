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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFinding;

import java.io.Serializable;
import java.util.List;

/**
 * What the preview found for one run: its matched rule and its driver.
 */
public class RichTitleRunPreview implements Serializable {
   public RichTitleRunPreview() {
   }

   public RichTitleRunPreview(String id, String match, String driverType, String driverText) {
      this.id = id;
      this.match = match;
      this.driverType = driverType;
      this.driverText = driverText;
   }

   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   /**
    * @return the name of the matched rule, or null for none.
    */
   public String getMatch() {
      return match;
   }

   public void setMatch(String match) {
      this.match = match;
   }

   /**
    * @return the type the condition dialog offers for the driver.
    */
   public String getDriverType() {
      return driverType;
   }

   public void setDriverType(String driverType) {
      this.driverType = driverType;
   }

   /**
    * @return the driver as text, or null when it is empty.
    */
   public String getDriverText() {
      return driverText;
   }

   public void setDriverText(String driverText) {
      this.driverText = driverText;
   }

   /**
    * @return the one-line text a text run shows, or null for another run.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getText() {
      return text;
   }

   public void setText(String text) {
      this.text = text;
   }

   /**
    * @return the font, character and script findings of the run, or null for none.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public List<RichTitleFinding> getFindings() {
      return findings == null || findings.isEmpty() ? null : findings;
   }

   public void setFindings(List<RichTitleFinding> findings) {
      this.findings = findings;
   }

   private String id;
   private List<RichTitleFinding> findings;
   private String match;
   private String driverType;
   private String driverText;
   private String text;
}
