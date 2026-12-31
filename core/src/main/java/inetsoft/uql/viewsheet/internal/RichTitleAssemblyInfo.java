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
package inetsoft.uql.viewsheet.internal;

import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssemblyRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The info of an assembly that can show a rich title. Only a {@link VSAssemblyInfo} implements
 * it. The first methods are the host's own, most others have a default that fits an assembly
 * with a title bar.
 */
public interface RichTitleAssemblyInfo {
   /**
    * @return the host of an assembly, or null when the assembly can't show a rich title now.
    */
   static RichTitleAssemblyInfo of(Assembly assembly) {
      return assembly instanceof VSAssembly vsAssembly &&
         vsAssembly.getVSAssemblyInfo() instanceof RichTitleAssemblyInfo host &&
         host.isRichTitleHost() ? host : null;
   }

   /**
    * Check whether the assembly can show a rich title now. A type that can only in one of its
    * modes says so here.
    */
   default boolean isRichTitleHost() {
      return true;
   }

   /**
    * Get the rich title.
    * @return the rich title, or null when the title is plain text.
    */
   RichTitle getRichTitle();

   /**
    * Set the rich title.
    * @param richTitle the rich title, or null for a plain text title.
    */
   void setRichTitle(RichTitle richTitle);

   /**
    * Get the fitted titles of this info, made on first use. A clone, shallow or deep, starts
    * with its own.
    */
   ResolvedTitleCache getRichTitleCache();

   String getName();

   String getAbsoluteName();

   int getZIndex();

   Viewsheet getViewsheet();

   FormatInfo getFormatInfo();

   Dimension getPixelSize();

   /**
    * Check when the title's values run: with the assembly's data values, on every update of the
    * assembly, or with its view values, once per view.
    * @return true for the data values. False needs the values in the view dynamic values only.
    */
   default boolean isTitleEvaluatedWithData() {
      return false;
   }

   /**
    * Get the values to run for the title: the rich title's when one is set. A host whose plain
    * title can be an expression returns that value otherwise.
    */
   default List<DynamicValue> getTitleDynamicValues() {
      RichTitle rich = getRichTitle();
      return rich == null ? List.of() : rich.getDynamicValues();
   }

   /**
    * Get the format the rich title's runs inherit from.
    */
   default VSCompositeFormat getRichTitleFormat() {
      return getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
   }

   /**
    * Get the space between the title lane's edges and its rich content.
    * @return the title border, as the browser draws it, plus the title padding.
    */
   default Insets getRichTitleInsets() {
      return RichTitleLane.insets(this);
   }

   /**
    * Get the width of the rich title's content box in an assembly drawn at a given width.
    * @param objectWidth the width the assembly is drawn at.
    */
   default int getRichTitleLaneWidth(int objectWidth) {
      Insets insets = getRichTitleInsets();
      return objectWidth - insets.left - insets.right;
   }

   /**
    * Get the least height of the rich title lane.
    */
   default int getRichTitleMinHeight() {
      return VSDensityDefaults.titleHeight(getRichTitleContext());
   }

   /**
    * Get the height the author set for the title.
    * @return the height, or 0 when the title sets its own.
    */
   default int getRichTitleSetHeight() {
      return this instanceof TitledVSAssemblyInfo titled && titled.isUserTitleHeight() ?
         titled.getTitleHeightValue() : 0;
   }

   /**
    * Check whether the rich title sets the height of its lane.
    * @return true if the rich title is active and the author set no height.
    */
   default boolean isRichTitleAutoHeight() {
      return isRichTitleActive() && (this instanceof TitledVSAssemblyInfo titled ?
         !titled.isUserTitleHeight() : getRichTitleSetHeight() == 0);
   }

   /**
    * Get the series colours the rich title's runs can follow.
    * @return the series colours, or {@link SeriesColors#NONE} for an assembly without series.
    */
   default SeriesColors getSeriesColors() {
      return SeriesColors.NONE;
   }

   /**
    * Get the legend entries for the rich title's keys.
    * @return the key entries, or {@link KeyEntries#NONE} for an assembly without a legend.
    */
   default KeyEntries getKeyEntries() {
      return KeyEntries.NONE;
   }

   /**
    * Get the points of the rich title's trends. They are runtime state: a clone keeps them, but
    * they are not stored or compared.
    * @return the points, or {@link TrendPoints#NONE} for an assembly without a trend.
    */
   default TrendPoints getTrendPoints() {
      return TrendPoints.NONE;
   }

   /**
    * Get the colour of a progress bar, an icon or a trend that has none of its own.
    * @param dark true for the colour in a dark look.
    * @return an opaque colour, or null for the default one.
    */
   default Color getRichTitleAccent(boolean dark) {
      return null;
   }

   /**
    * Check whether a value of the rich title is never shown in part: without room in a Fill
    * column it shrinks, goes compact and then leaves an ellipsis, as in an Auto column.
    * @return true to never cut a value; false lets the edge of a Fill column cut it.
    */
   default boolean isRichTitleValueWhole() {
      return false;
   }

   /**
    * Get the locale the rich title writes numbers and dates in.
    * @return the locale, or null for the server's.
    */
   default Locale getRichTitleLocale() {
      return null;
   }

   // --- the same for every host, not meant to be overridden

   /**
    * Get the look and density the rich title is drawn with.
    */
   default VizContext getRichTitleContext() {
      return VizContext.of((VSAssemblyInfo) this);
   }

   /**
    * Check whether the rich title is drawn, which needs a modern marked assembly.
    * @return true if a rich title is set and the assembly is modern marked.
    */
   default boolean isRichTitleActive() {
      return getRichTitle() != null && getRichTitleContext().modern;
   }

   /**
    * Get the rich title with the values scripts gave it, to draw and read; never store it.
    * @return the runtime title, or null when the title is plain text.
    */
   default RichTitle getRuntimeRichTitle() {
      RichTitle rich = getRichTitle();
      return rich == null ? null : rich.runtimeTitle();
   }

   /**
    * Get the rich title to draw in a look: the runtime title, which a host may give colours that
    * can be read on its background.
    * @param dark true for the dark look.
    * @return the title, never to be stored, or null when the title is plain text.
    */
   default RichTitle getDrawnRichTitle(boolean dark) {
      return getRuntimeRichTitle();
   }

   /**
    * Get the translator of the assembly's text IDs for its rich title runs, with the locale of
    * the title's numbers and dates.
    * @return the translator, which leaves every run as it is when the assembly has no text IDs.
    */
   default RunTranslator getRunTranslator() {
      return RichTitleLocalization.translator(getViewsheet(), getName()).in(getRichTitleLocale());
   }

   /**
    * Resolve the rich title at the lane width of the assembly's own pixel size.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle() {
      return resolveRichTitle(getRichTitleContext().dark);
   }

   /**
    * Resolve the rich title at the lane width of the assembly's own pixel size for a given look.
    * @param dark true to resolve tones for a dark assembly.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle(boolean dark) {
      return resolveRichTitle(dark, false);
   }

   /**
    * Resolve the rich title at the lane width of the assembly's own pixel size for a given look.
    * @param dark true to resolve tones for a dark assembly.
    * @param export true to leave out the info symbols, as an export draws it.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle(boolean dark, boolean export) {
      if(!isRichTitleActive()) {
         return null;
      }

      return resolveRichTitle(getRichTitleLaneWidth(getPixelSize().width), dark, export);
   }

   /**
    * Resolve the rich title at a given lane width.
    * @param laneWidth the width of the lane's content box.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle(int laneWidth) {
      return resolveRichTitle(laneWidth, getRichTitleContext().dark);
   }

   /**
    * Resolve the rich title at a given lane width for a given look.
    * @param laneWidth the width of the lane's content box.
    * @param dark true to resolve tones for a dark assembly.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle(int laneWidth, boolean dark) {
      return resolveRichTitle(laneWidth, dark, false);
   }

   /**
    * Resolve the rich title at a given lane width for a given look.
    * @param laneWidth the width of the lane's content box.
    * @param dark true to resolve tones for a dark assembly.
    * @param export true to leave out the info symbols, as an export draws it.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle(int laneWidth, boolean dark, boolean export) {
      return resolveRichTitle(laneWidth, dark, export, 0);
   }

   /**
    * Resolve the rich title at a given lane width clear of a lead at the lane's top right.
    * @param laneWidth the width of the lane's content box.
    * @param dark true to resolve tones for a dark assembly.
    * @param export true to leave out the info symbols, as an export draws it.
    * @param lead the width the rows beside the lane's top right keep clear, 0 for none.
    * @return the resolved title, or null unless the rich title is active.
    */
   default ResolvedRichTitle resolveRichTitle(int laneWidth, boolean dark, boolean export,
                                              int lead)
   {
      return RichTitleLane.resolve(this, laneWidth, dark, export, lead);
   }

   /**
    * Get the sentence a screen reader says for the rich title.
    * @return the spoken title, or null when the rich title is not active or says nothing.
    */
   default String getSpokenTitle() {
      return isRichTitleActive() ? RichTitleLane.spoken(this, getRuntimeRichTitle()) : null;
   }

   /**
    * Get the text of the active rich title with one line per title row, for a format that has
    * only text.
    * @return the lines, empty when the rich title is not active or has no text.
    */
   default List<String> getRichTitleLines() {
      return isRichTitleActive() ? RichTitleText.flattenRows(
         getRuntimeRichTitle(), getRichTitleFormat(), getRunTranslator()) : List.of();
   }

   /**
    * Get the title a script reads: the text of the rich title's title run, else the one-line
    * title.
    * @return the title text, or null when the title run has no value.
    */
   default String getScriptTitle() {
      return RichTitleLane.scriptText(this);
   }

   /**
    * Get what a screen reader says for the title as the running script reads it: the sentence
    * of an active rich title, else the one-line title.
    * @return the spoken title, or null when it says nothing.
    */
   default String getScriptSpokenTitle() {
      return RichTitleLane.scriptSpoken(this);
   }

   /**
    * Take the mark of a script write to the rich title.
    * @return true if a script changed the title since the mark was last taken.
    */
   default boolean takeTitleWritten() {
      RichTitle rich = getRichTitle();
      return rich != null && rich.takeWritten();
   }

   /**
    * Get the assemblies the thresholds of the rich title's rules read.
    * @param set the set stores the assemblies depended on.
    */
   default void getRichTitleDependeds(Set<AssemblyRef> set) {
      RichTitle rich = getRichTitle();

      if(rich != null) {
         RichTitleLane.dependeds(rich, getViewsheet(), set);
      }
   }
}
