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

import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.awt.Color;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A progress run: a thin bar whose fill shows a value against a target.
 */
public class ProgressRun extends TitleRun {
   /**
    * The bar width of a bar that takes the rest of its line.
    */
   public static final int FILL = 0;
   /**
    * The narrowest a bar that takes the rest of its line is drawn.
    */
   public static final int FILL_MIN_WIDTH = 40;
   /**
    * The width a bar gets when it is switched to a fixed width.
    */
   public static final int DEFAULT_FIXED_WIDTH = 96;
   public static final int MIN_FIXED_WIDTH = 16;
   public static final int MAX_FIXED_WIDTH = 1000;
   public static final int DEFAULT_HEIGHT = 8;
   public static final int MIN_HEIGHT = 2;
   public static final int MAX_HEIGHT = 16;
   public static final Color DEFAULT_FILL_LIGHT = new Color(0x0490FF);
   public static final Color DEFAULT_FILL_DARK = new Color(0x4FA5FF);

   public ProgressRun(String id, String value, String target) {
      setId(id);
      this.value = new DynamicValue2(value, XSchema.STRING);
      this.target = new DynamicValue2(target, XSchema.STRING);
   }

   public DynamicValue2 getValue() {
      return value;
   }

   /**
    * Sets the value's design value.
    */
   public void setValue(String value) {
      this.value.setDValue(value);
   }

   public DynamicValue2 getTarget() {
      return target;
   }

   /**
    * Sets the target's design value.
    */
   public void setTarget(String target) {
      this.target.setDValue(target);
   }

   /**
    * @return the fixed width in px, or FILL for a bar that takes the rest of its line.
    */
   public int getBarWidth() {
      return barWidth;
   }

   /**
    * Sets the fixed width; 0 or less is FILL, anything else is kept within the fixed range.
    */
   public void setBarWidth(int barWidth) {
      this.barWidth = barWidth <= 0 ? FILL :
         Math.max(MIN_FIXED_WIDTH, Math.min(MAX_FIXED_WIDTH, barWidth));
   }

   /**
    * @return true if the bar takes the rest of its line.
    */
   public boolean isFill() {
      return barWidth == FILL;
   }

   public int getBarHeight() {
      return barHeight;
   }

   /**
    * Sets the height, kept within the height range.
    */
   public void setBarHeight(int barHeight) {
      this.barHeight = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, barHeight));
   }

   /**
    * @return the track colour, or null for the muted tone's fill.
    */
   public RunColor getTrack() {
      return track;
   }

   /**
    * Sets the track colour; a series colour is dropped.
    */
   public void setTrack(RunColor track) {
      this.track = isSeries(track) ? null : track;
   }

   /**
    * Sets the fill colour; a series colour is dropped.
    */
   @Override
   public void setForeground(RunColor foreground) {
      super.setForeground(isSeries(foreground) ? null : foreground);
   }

   /**
    * @return the text spoken when the ratio is missing.
    */
   public String getNullText() {
      return nullText == null ? TextRun.DEFAULT_NULL_TEXT : nullText;
   }

   public void setNullText(String nullText) {
      this.nullText = nullText;
   }

   /**
    * @return true if the text beside the bar says its percentage; only on a runtime copy.
    */
   public boolean isSilent() {
      return silent;
   }

   public void setSilent(boolean silent) {
      this.silent = silent;
   }

   /**
    * @return value / target, or null when either is no finite number or the target is 0 or less.
    */
   public Double ratio() {
      // not scalar: a multi-value array is no number
      Double v = number(value.getRuntimeValue(false));
      Double t = number(target.getRuntimeValue(false));

      if(v == null || t == null || t <= 0) {
         return null;
      }

      double ratio = v / t;
      return Double.isFinite(ratio) && Double.isFinite(ratio * 100) ? ratio : null;
   }

   /**
    * @return the part of the track the fill covers, 0 to 1; 0 when the ratio is missing.
    */
   public double fraction() {
      Double ratio = ratio();
      return ratio == null ? 0 : Math.max(0, Math.min(1, ratio));
   }

   /**
    * @return a number, or text parsed after trimming; null for anything else or a non-finite value.
    */
   public static Double number(Object value) {
      double number;

      if(value instanceof Number) {
         number = ((Number) value).doubleValue();
      }
      else if(value instanceof String) {
         try {
            number = Double.parseDouble(((String) value).trim());
         }
         catch(NumberFormatException ex) {
            return null;
         }
      }
      else {
         return null;
      }

      return Double.isFinite(number) ? number : null;
   }

   /**
    * @return the fill colour of a bar with no colour of its own.
    */
   public static Color defaultFill(boolean dark) {
      return dark ? DEFAULT_FILL_DARK : DEFAULT_FILL_LIGHT;
   }

   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> values = new ArrayList<>();
      values.add(value);
      values.add(target);
      values.addAll(super.getDynamicValues());
      return values;
   }

   /**
    * @return the driver's runtime value, or the ratio when there is no driver.
    */
   @Override
   public Object getDriverValue() {
      return hasDriver() ? super.getDriverValue() : ratio();
   }

   /**
    * @return true if a script hid the run, or if hidden when empty and the ratio is missing,
    *         whatever the driver.
    */
   @Override
   public boolean isHidden() {
      return isScriptHidden() || isHideWhenEmpty() && ratio() == null;
   }

   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();
      value.setRValue(null);
      target.setRValue(null);
   }

   @Override
   public void fillSample() {
      super.fillSample();
      value.setRValue(1);
      target.setRValue(1);
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      if(barWidth != FILL) {
         writer.print(" barWidth=\"" + barWidth + "\"");
      }

      if(barHeight != DEFAULT_HEIGHT) {
         writer.print(" barHeight=\"" + barHeight + "\"");
      }

      if(track != null) {
         writer.print(" track=\"" + track.toAttribute() + "\"");
      }
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<progress");
      writeCommonAttributes(writer);

      if(nullText != null) {
         writer.print(" nullText=\"" + Tool.escape(Tool.replaceXMLIllegalChars(nullText)) +
                      "\"");
      }

      writer.println(">");
      writer.print("<value><![CDATA[" + Tool.cdataText(designText(value)) + "]]></value>");
      writer.print("<target><![CDATA[" + Tool.cdataText(designText(target)) + "]]></target>");
      writeDriver(writer);
      writeTrailingChildren(writer);
      writer.println("</progress>");
   }

   @Override
   void parseXML(Element elem) throws Exception {
      parseCommonAttributes(elem);
      setForeground(getForeground());
      setBarWidth(parseInt(Tool.getAttribute(elem, "barWidth"), FILL));
      setBarHeight(parseInt(Tool.getAttribute(elem, "barHeight"), DEFAULT_HEIGHT));
      setTrack(RunColor.parse(Tool.getAttribute(elem, "track")));
      nullText = Tool.getAttribute(elem, "nullText");
      String text = Tool.getChildValueByTagName(elem, "value");
      value.setDValue(text == null ? "" : text);
      text = Tool.getChildValueByTagName(elem, "target");
      target.setDValue(text == null ? "" : text);
      parseDriver(elem);
   }

   private static String designText(DynamicValue2 dv) {
      return dv.getDValue() == null ? "" : dv.getDValue();
   }

   // the attribute's whole number, else the default
   private static int parseInt(String text, int defaultValue) {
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

   private static boolean isSeries(RunColor color) {
      return color != null && color.getSeries() != null;
   }

   @Override
   public ProgressRun clone() {
      ProgressRun copy = (ProgressRun) super.clone();
      copy.value = (DynamicValue2) value.clone();
      copy.target = (DynamicValue2) target.clone();
      return copy;
   }

   @Override
   public boolean equals(Object obj) {
      if(!super.equals(obj)) {
         return false;
      }

      ProgressRun run = (ProgressRun) obj;
      return Objects.equals(value.getDValue(), run.value.getDValue()) &&
         Objects.equals(target.getDValue(), run.target.getDValue()) &&
         barWidth == run.barWidth && barHeight == run.barHeight &&
         Objects.equals(track, run.track) && Objects.equals(nullText, run.nullText);
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), value.getDValue(), target.getDValue(), barWidth,
                          barHeight, track, nullText);
   }

   @Override
   String getNamePrefix() {
      return "progress";
   }

   @Override
   void applyScript(TitleProperty prop, Object value) {
      super.applyScript(prop, value);

      switch(prop) {
      case VALUE:
         this.value = scriptedValue(value);
         break;
      case TARGET:
         target = scriptedValue(value);
         break;
      case TRACK:
         setTrack((RunColor) value);
         break;
      case NULL_TEXT:
         setNullText((String) value);
         break;
      default:
         break;
      }
   }

   private DynamicValue2 value;
   private DynamicValue2 target;
   private int barWidth = FILL;
   private int barHeight = DEFAULT_HEIGHT;
   private RunColor track;
   private String nullText;
   // only on a runtime copy
   private transient boolean silent;
}
