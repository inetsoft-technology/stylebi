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
    * @return the colour a run draws when neither it nor its cell box sets one, as
    *         {@code #rrggbb}.
    */
   public String getTitleInk() {
      return titleInk;
   }

   public void setTitleInk(String titleInk) {
      this.titleInk = titleInk;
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
    * @return the height a too tall title with a two-line legend needs, else 0.
    */
   public int getNeedHeight() {
      return needHeight;
   }

   public void setNeedHeight(int needHeight) {
      this.needHeight = needHeight;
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

   /**
    * @return the match and driver of each cell box that has rules, in reading order.
    */
   public List<RichTitleBoxPreview> getBoxes() {
      return boxes;
   }

   public void setBoxes(List<RichTitleBoxPreview> boxes) {
      this.boxes = boxes == null ? new ArrayList<>() : boxes;
   }

   /**
    * @return the chart's colour series in legend order, a hidden colour legend's too; only the
    *         items the legend hides one by one are left out; empty for none.
    */
   public List<RichTitleSeriesModel> getSeries() {
      return series;
   }

   public void setSeries(List<RichTitleSeriesModel> series) {
      this.series = series == null ? new ArrayList<>() : series;
   }

   /**
    * @return true if some colour legend of the chart is shown.
    */
   public boolean isColorLegendShown() {
      return colorLegendShown;
   }

   public void setColorLegendShown(boolean colorLegendShown) {
      this.colorLegendShown = colorLegendShown;
   }

   /**
    * @return true if the dialog offers to hide the colour legend: it shows, and the title has a
    *         key or a visible text run names each of its series.
    */
   public boolean isLegendOffer() {
      return legendOffer;
   }

   public void setLegendOffer(boolean legendOffer) {
      this.legendOffer = legendOffer;
   }

   /**
    * @return true if the title has a key and the chart's plot gives it no entries.
    */
   public boolean isKeyEmpty() {
      return keyEmpty;
   }

   public void setKeyEmpty(boolean keyEmpty) {
      this.keyEmpty = keyEmpty;
   }

   /**
    * @return the generated spoken sentence, whatever alt text the draft sets, or null.
    */
   public String getSpoken() {
      return spoken;
   }

   public void setSpoken(String spoken) {
      this.spoken = spoken;
   }

   /**
    * @return true if exports add the info text as a footnote: the option is on and the
    *         title has an info symbol.
    */
   public boolean isFootnoteNote() {
      return footnoteNote;
   }

   public void setFootnoteNote(boolean footnoteNote) {
      this.footnoteNote = footnoteNote;
   }

   /**
    * @return the title font when the server lacks it, else null.
    */
   public String getMissingTitleFont() {
      return missingTitleFont;
   }

   public void setMissingTitleFont(String missingTitleFont) {
      this.missingTitleFont = missingTitleFont;
   }

   /**
    * @return why the alt text expression failed, "" for no message, or null if it did not.
    */
   public String getAltTextError() {
      return altTextError;
   }

   public void setAltTextError(String altTextError) {
      this.altTextError = altTextError;
   }

   /**
    * @return the legends the title's legend draws from with their stored symbol size, or null
    *         when the title has no legend run or no legend resolves.
    */
   public RichTitleLegendSymbolsModel getLegendSymbols() {
      return legendSymbols;
   }

   public void setLegendSymbols(RichTitleLegendSymbolsModel legendSymbols) {
      this.legendSymbols = legendSymbols;
   }

   /**
    * @return true if the chart is too small to draw the footer.
    */
   public boolean isDropped() {
      return dropped;
   }

   public void setDropped(boolean dropped) {
      this.dropped = dropped;
   }

   /**
    * @return true if a run of the footer shows the update time and the chart's data has none.
    */
   public boolean isNoTime() {
      return noTime;
   }

   public void setNoTime(boolean noTime) {
      this.noTime = noTime;
   }

   private ResolvedRichTitle title;
   // written only when true
   @JsonInclude(JsonInclude.Include.NON_DEFAULT)
   private boolean dropped;
   @JsonInclude(JsonInclude.Include.NON_DEFAULT)
   private boolean noTime;
   private boolean dark;
   private int laneWidth;
   private int laneHeight;
   private String background;
   private String titleInk;
   private boolean tooTall;
   private int setHeight;
   // written only when set
   @JsonInclude(JsonInclude.Include.NON_DEFAULT)
   private int needHeight;
   private boolean sample;
   private String plainValue;
   private String flatText;
   private List<RichTitleRunPreview> runs = new ArrayList<>();
   private List<RichTitleBoxPreview> boxes = new ArrayList<>();
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private List<RichTitleSeriesModel> series = new ArrayList<>();
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private boolean colorLegendShown;
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private boolean legendOffer;
   // written only when true
   @JsonInclude(JsonInclude.Include.NON_DEFAULT)
   private boolean keyEmpty;
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private String spoken;
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private boolean footnoteNote;
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private String missingTitleFont;
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private String altTextError;
   @JsonInclude(JsonInclude.Include.NON_NULL)
   private RichTitleLegendSymbolsModel legendSymbols;
}
