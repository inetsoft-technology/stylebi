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

import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A draft resolved as the chart would draw it.
 */
public class RichTitlePreviewModel implements Serializable {
   /**
    * @return the resolved title, in the form the chart model carries.
    */
   public ResolvedRichTitle getTitle() {
      return title;
   }

   public void setTitle(ResolvedRichTitle title) {
      this.title = title;
   }

   public int getLaneWidth() {
      return laneWidth;
   }

   public void setLaneWidth(int laneWidth) {
      this.laneWidth = laneWidth;
   }

   public int getLaneHeight() {
      return laneHeight;
   }

   public void setLaneHeight(int laneHeight) {
      this.laneHeight = laneHeight;
   }

   /**
    * @return the title format's background as {@code #rrggbb}, or null for none.
    */
   public String getBackground() {
      return background;
   }

   public void setBackground(String background) {
      this.background = background;
   }

   /**
    * @return true if the content and insets are taller than the author's title height.
    */
   public boolean isTooTall() {
      return tooTall;
   }

   public void setTooTall(boolean tooTall) {
      this.tooTall = tooTall;
   }

   /**
    * @return the author's title height, or 0 when the height is automatic.
    */
   public int getSetHeight() {
      return setHeight;
   }

   public void setSetHeight(int setHeight) {
      this.setHeight = setHeight;
   }

   /**
    * @return true if the chart's data in the composer is cut at the sample size.
    */
   public boolean isSample() {
      return sample;
   }

   public void setSample(boolean sample) {
      this.sample = sample;
   }

   /**
    * @return the plain title the draft converts to.
    */
   public String getPlainValue() {
      return plainValue;
   }

   public void setPlainValue(String plainValue) {
      this.plainValue = plainValue;
   }

   /**
    * @return the draft's one-line text.
    */
   public String getFlatText() {
      return flatText;
   }

   public void setFlatText(String flatText) {
      this.flatText = flatText;
   }

   /**
    * @return true if the chart has the dark look.
    */
   public boolean isDark() {
      return dark;
   }

   public void setDark(boolean dark) {
      this.dark = dark;
   }

   /**
    * @return the match and driver of each run, in reading order.
    */
   public List<RichTitleRunPreview> getRuns() {
      return runs;
   }

   public void setRuns(List<RichTitleRunPreview> runs) {
      this.runs = runs == null ? new ArrayList<>() : runs;
   }

   private ResolvedRichTitle title;
   private boolean dark;
   private int laneWidth;
   private int laneHeight;
   private String background;
   private boolean tooTall;
   private int setHeight;
   private boolean sample;
   private String plainValue;
   private String flatText;
   private List<RichTitleRunPreview> runs = new ArrayList<>();
}
