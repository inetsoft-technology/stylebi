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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.StyleFont;
import inetsoft.report.filter.Highlight;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.awt.Font;
import java.io.PrintWriter;
import java.io.Serializable;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A run of content inside a cell of a rich title.
 */
public abstract class TitleRun implements Cloneable, Serializable {
   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   /**
    * @return the font, or null to inherit.
    */
   public Font getFont() {
      return font;
   }

   public void setFont(Font font) {
      this.font = font;
   }

   /**
    * @return the foreground, or null to inherit.
    */
   public RunColor getForeground() {
      return foreground;
   }

   public void setForeground(RunColor foreground) {
      this.foreground = foreground;
   }

   public boolean isBreakBefore() {
      return breakBefore;
   }

   public void setBreakBefore(boolean breakBefore) {
      this.breakBefore = breakBefore;
   }

   /**
    * @return the driver, or null to use the run's value (a symbol has no value).
    */
   public DynamicValue2 getDriver() {
      return driver;
   }

   /**
    * Sets the driver's design value; null or empty clears it.
    */
   public void setDriver(String value) {
      driver = value == null || value.isEmpty() ? null : new DynamicValue2(value, XSchema.STRING);
   }

   /**
    * @return true if the driver is set and its design value is not empty.
    */
   protected boolean hasDriver() {
      return driverValue() != null;
   }

   public boolean isHideWhenEmpty() {
      return hideWhenEmpty;
   }

   public void setHideWhenEmpty(boolean hideWhenEmpty) {
      this.hideWhenEmpty = hideWhenEmpty;
   }

   /**
    * @return the highlight rules of the run, or null for none.
    */
   public RunHighlightGroup getHighlightGroup() {
      return highlightGroup;
   }

   public void setHighlightGroup(RunHighlightGroup highlightGroup) {
      this.highlightGroup = highlightGroup;
   }

   /**
    * @return the driver's runtime value, or null when there is no driver.
    */
   public Object getDriverValue() {
      return hasDriver() ? driver.getRuntimeValue(true) : null;
   }

   /**
    * @return true for null, and for a number that is NaN or infinite.
    */
   public static boolean isEmptyValue(Object value) {
      if(value == null) {
         return true;
      }

      if(value instanceof Number) {
         double number = ((Number) value).doubleValue();
         return Double.isNaN(number) || Double.isInfinite(number);
      }

      return false;
   }

   /**
    * @return true if the run is hidden when empty and is empty: a run that follows a series
    *         when the series is absent or its driver is set and empty, any other run when its
    *         driver value is empty.
    */
   public boolean isHidden() {
      if(isScriptHidden()) {
         return true;
      }

      if(!hideWhenEmpty) {
         return false;
      }

      if(getSeries() != null) {
         return Boolean.FALSE.equals(seriesPresent) ||
            hasDriver() && isEmptyValue(getDriverValue());
      }

      return isEmptyValue(getDriverValue());
   }

   /**
    * @return the series the design foreground follows, or null; a scripted colour doesn't change
    *         when the run hides.
    */
   public SeriesKey getSeries() {
      if(isScripted(TitleProperty.COLOR)) {
         return designSeries;
      }

      return foreground == null ? null : foreground.getSeries();
   }

   /**
    * @return whether the run's series is in the chart's data at runtime, or null when unknown.
    */
   public Boolean getSeriesPresent() {
      return seriesPresent;
   }

   public void setSeriesPresent(Boolean seriesPresent) {
      this.seriesPresent = seriesPresent;
   }

   /**
    * @return the name of the rule that matched at runtime, or null.
    */
   public String getMatchName() {
      return matchName;
   }

   public void setMatchName(String matchName) {
      this.matchName = matchName;
   }

   /**
    * @return the rule that matched at runtime, or null for none.
    */
   public RunHighlight getMatch() {
      if(highlightGroup == null || matchName == null) {
         return null;
      }

      Highlight rule = highlightGroup.getHighlight(matchName);
      return rule instanceof RunHighlight ? (RunHighlight) rule : null;
   }

   /**
    * @return the run's dynamic values, ending with the driver when set.
    */
   public List<DynamicValue> getDynamicValues() {
      return hasDriver() ? List.of(driver) : List.of();
   }

   public void resetRuntimeValues() {
      if(driver != null) {
         driver.setRValue(null);
      }

      matchName = null;
      seriesPresent = null;
   }

   /**
    * Puts in values the run shows at its normal height with, to measure a title without its data.
    * A design text that is neither a variable nor an expression stays.
    */
   public void fillSample() {
      if(hasDriver()) {
         driver.setRValue(1);
      }
   }

   public abstract void writeXML(PrintWriter writer);

   abstract void parseXML(Element elem) throws Exception;

   /**
    * Parses a run element.
    * @return the run, or null for an unknown tag.
    */
   public static TitleRun parse(Element elem) throws Exception {
      TitleRun run;

      switch(elem.getTagName()) {
      case "text":
         run = new TextRun(null, null);
         break;
      case "symbol":
         run = new SymbolRun(null, null);
         break;
      case "badge":
         run = new BadgeRun(null, null);
         break;
      case "key":
         run = new KeyRun(null);
         break;
      case "progress":
         run = new ProgressRun(null, "", "");
         break;
      case "icon":
         run = new IconRun(null, null);
         break;
      case "trend":
         run = new TrendRun(null, null);
         break;
      default:
         return null;
      }

      run.parseXML(elem);
      return run;
   }

   /**
    * Writes the attributes shared by every run, each only when not default.
    */
   protected void writeCommonAttributes(PrintWriter writer) {
      writer.print(" id=\"" + Tool.escape(id) + "\"");

      if(name != null) {
         writer.print(" name=\"" + Tool.escape(Tool.replaceXMLIllegalChars(name)) + "\"");
      }

      writeKindAttributes(writer);

      if(font != null) {
         writer.print(" font=\"" + Tool.escape(StyleFont.toString(font)) + "\"");
      }

      if(foreground != null) {
         writer.print(" fg=\"" + foreground.toAttribute() + "\"");
      }

      if(breakBefore) {
         writer.print(" breakBefore=\"true\"");
      }

      if(hideWhenEmpty) {
         writer.print(" hideWhenEmpty=\"true\"");
      }
   }

   /**
    * Writes the attributes of the run's kind, right after its id, each only when not default.
    */
   protected void writeKindAttributes(PrintWriter writer) {
   }

   protected void parseCommonAttributes(Element elem) throws Exception {
      id = Tool.getAttribute(elem, "id");
      setName(Tool.getAttribute(elem, "name"));
      font = StyleFont.decode(Tool.getAttribute(elem, "font"));
      foreground = RunColor.parse(Tool.getAttribute(elem, "fg"));
      breakBefore = "true".equals(Tool.getAttribute(elem, "breakBefore"));
      hideWhenEmpty = "true".equals(Tool.getAttribute(elem, "hideWhenEmpty"));
      Element gnode = Tool.getChildNodeByTagName(elem, "HighlightGroup");
      highlightGroup = null;

      if(gnode != null) {
         highlightGroup = new RunHighlightGroup();
         highlightGroup.parseXML(gnode);
      }
   }

   /**
    * Writes the driver child, only when set; it follows the run's other children.
    */
   protected void writeDriver(PrintWriter writer) {
      if(hasDriver()) {
         writer.print("<driver><![CDATA[" + Tool.cdataText(driverValue()) + "]]></driver>");
      }
   }

   /**
    * @return true if the run writes children after its driver.
    */
   protected boolean hasTrailingChildren() {
      return hasRules();
   }

   /**
    * Writes the children that follow the driver, the rules last.
    */
   protected void writeTrailingChildren(PrintWriter writer) {
      if(hasRules()) {
         highlightGroup.writeXML(writer);
      }
   }

   // the rules when at least one has a condition, else null
   private RunHighlightGroup ruleGroup() {
      return hasRules() ? highlightGroup : null;
   }

   private boolean hasRules() {
      return highlightGroup != null && highlightGroup.hasRules();
   }

   protected void parseDriver(Element elem) {
      setDriver(Tool.getChildValueByTagName(elem, "driver"));
   }

   /**
    * @return the attribute's whole number, else the default.
    */
   static int parseInt(String text, int defaultValue) {
      if(text == null) {
         return defaultValue;
      }

      try {
         return Integer.parseInt(text.trim());
      }
      catch(NumberFormatException ex) {
         return defaultValue;
      }
   }

   /**
    * @return the colour, or null for one that follows a series.
    */
   static RunColor withoutSeries(RunColor color) {
      return color != null && color.getSeries() != null ? null : color;
   }

   // the driver's design value, null when unset or empty
   private String driverValue() {
      String text = driver == null ? null : driver.getDValue();
      return text == null || text.isEmpty() ? null : text;
   }

   @Override
   public TitleRun clone() {
      try {
         TitleRun copy = (TitleRun) super.clone();
         copy.driver = driver == null ? null : (DynamicValue2) driver.clone();
         copy.highlightGroup =
            highlightGroup == null ? null : (RunHighlightGroup) highlightGroup.clone();
         copy.scripted = scripted == null ? null : EnumSet.copyOf(scripted);
         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(obj == null || getClass() != obj.getClass()) {
         return false;
      }

      TitleRun run = (TitleRun) obj;

      // StyleFont.toString may rewrite a default family, so compare the encoded form
      return Objects.equals(id, run.id) && Objects.equals(name, run.name) &&
         breakBefore == run.breakBefore &&
         hideWhenEmpty == run.hideWhenEmpty &&
         Objects.equals(ruleGroup(), run.ruleGroup()) &&
         Objects.equals(foreground, run.foreground) &&
         Objects.equals(font == null ? null : StyleFont.toString(font),
                        run.font == null ? null : StyleFont.toString(run.font)) &&
         Objects.equals(driverValue(), run.driverValue());
   }

   @Override
   public int hashCode() {
      RunHighlightGroup group = ruleGroup();
      return Objects.hash(id, name, breakBefore, hideWhenEmpty, foreground,
                          font == null ? null : StyleFont.toString(font), driverValue(),
                          group == null ? null : group.getRules());
   }

   /**
    * @return the stored name, or null when the run goes by its default name.
    */
   public String getName() {
      return name;
   }

   /**
    * Sets the name, trimmed; blank clears it.
    */
   public void setName(String name) {
      this.name = name == null || name.isBlank() ? null : name.strip();
   }

   /**
    * @return what the default names of the run's kind start with.
    */
   abstract String getNamePrefix();

   /**
    * Puts a script's value in place of the design one; only used on a runtime copy.
    */
   void applyScript(TitleProperty prop, Object value) {
      switch(prop) {
      case DRIVER:
         driver = scriptedValue(value);
         break;
      case VISIBLE:
         if(!Boolean.FALSE.equals(value)) {
            return;
         }

         break;
      case COLOR:
         designSeries = getSeries();
         setForeground((RunColor) value);
         break;
      case FONT:
         setFont((Font) value);
         break;
      default:
         break;
      }

      if(scripted == null) {
         scripted = EnumSet.noneOf(TitleProperty.class);
      }

      scripted.add(prop);
   }

   /**
    * @return a value that is neither literal nor evaluated, so a null is missing and no
    *         translation replaces it.
    */
   static DynamicValue2 scriptedValue(Object value) {
      DynamicValue2 result = new DynamicValue2("=", XSchema.STRING);
      result.setRValue(value);
      return result;
   }

   /**
    * @return true if a script set the property on this runtime copy.
    */
   public boolean isScripted(TitleProperty prop) {
      return scripted != null && scripted.contains(prop);
   }

   /**
    * @return true if a script hid the run or its cell on this runtime copy.
    */
   public boolean isScriptHidden() {
      return isScripted(TitleProperty.VISIBLE);
   }

   private String id;
   private Font font;
   private RunColor foreground;
   private boolean breakBefore;
   private DynamicValue2 driver;
   private boolean hideWhenEmpty;
   private RunHighlightGroup highlightGroup;
   private String matchName;
   // runtime only, set by the sandbox
   private Boolean seriesPresent;
   private String name;
   // only on a runtime copy
   private transient Set<TitleProperty> scripted;
   private transient SeriesKey designSeries;
}
