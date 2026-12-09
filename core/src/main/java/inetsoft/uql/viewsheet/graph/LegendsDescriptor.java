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
package inetsoft.uql.viewsheet.graph;

import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GDefaults;
import inetsoft.report.StyleConstants;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.AssetObject;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.util.ContentObject;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.awt.*;
import java.awt.geom.Dimension2D;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * LegendsDescriptor is a bean that holds the general attributes of the
 * legends area of a chart.
 *
 * @version 10.0
 * @author InetSoft Technology Corp.
 */
public class LegendsDescriptor implements AssetObject, ContentObject {
   /**
    * No legend will be shown.
    */
   public static final int NO_LEGEND = 0;
   /**
    * The legend will be placed beside the top side of the chart and tiled
    * horizontally.
    */
   public static final int TOP = 1;
   /**
    * The legend will be placed beside the right side of the chart and tiled
    * vertically.
    */
   public static final int RIGHT = 2;
   /**
    * The legend will be placed beside the bottom side of the chart and tiled
    * horizontally.
    */
   public static final int BOTTOM = 3;
   /**
    * The legend will be placed beside the left side of the chart and tiled
    * vertically.
    */
   public static final int LEFT = 4;
   /**
    * The legend will be flaoted on the top of the chart.
    */
   public static final int IN_PLACE = 5;

   /**
    * Create a new instance of LegendsDescriptor.
    */
   public LegendsDescriptor() {
      fmt = new CompositeTextFormat();
      initDefaultFormat();
      fmt.getCSSFormat().setCSSType(CSSConstants.CHART_LEGEND_TITLE);
      colorDesc = new LegendDescriptor();
      shapeDesc = new LegendDescriptor();
      sizeDesc = new LegendDescriptor();
   }

   public void initDefaultFormat() {
      initDefaultFormat(VizContext.LEGACY);
   }

   public void initDefaultFormat(VizContext ctx) {
      TextFormat deffmt = fmt.getDefaultFormat();
      deffmt.setColor(ctx.modern ?
                         VSChartChromeDefaults.titleColor(ctx) : GDefaults.DEFAULT_TEXT_COLOR);
      // font follows "is a viewsheet chart", not the modern gate
      deffmt.setFont(ctx != VizContext.LEGACY ? VSAssemblyInfo.getDefaultFont(VSUtil.getDefaultFont()) :
                        VSUtil.getDefaultFont());
      deffmt.setBackground(VSChartChromeDefaults.legendFill(ctx, option));
      deffmt.setAlpha(50);
      // the frame follows the layout, which changes without a re-seed
      border.setValue(VSChartChromeDefaults.legendBorder(ctx, option), CompositeValue.Type.DEFAULT);
   }

   public boolean isRoundCorners() {
      return roundCorners;
   }

   public void setRoundCorners(boolean roundCorners) {
      this.roundCorners = roundCorners;
   }

   /**
    * Whether a deliberate restyle (creation, Modernize, a mark switch or Reset all) gave this
    * chart the modern date-comparison legend; a marked chart without it keeps the classic box.
    */
   public boolean isSeededComparisonLegend() {
      return seededComparisonLegend;
   }

   public void setSeededComparisonLegend(boolean seededComparisonLegend) {
      this.seededComparisonLegend = seededComparisonLegend;
   }

   /**
    * Whether a deliberate restyle gave this chart the modern node colour and node size legends.
    */
   public boolean isSeededNodeLegend() {
      return seededNodeLegend;
   }

   public void setSeededNodeLegend(boolean seededNodeLegend) {
      this.seededNodeLegend = seededNodeLegend;
   }

   /**
    * Get the color used by the legends border.
    */
   public Color getBorderColor() {
      return this.borderColor.get();
   }

   /**
    * Set the color used to present the legends border.
    * @param color border color
    */
   public void setBorderColor(Color color) {
      setBorderColor(color, true);
   }

   /**
    * Set the color used to present the legends border.
    * @param color border color
    * @param force if true always sets the USER value; otherwise only sets the USER value if
    *              it's different from the current value
    */
   public void setBorderColor(Color color, boolean force) {
      if(force || !Tool.equals(color, getBorderColor())) {
         setBorderColor(color, CompositeValue.Type.USER);
      }
   }

   /**
    * Set the color used to present the legends border.
    * @param color border color
    * @param type the type of value to set: DEFAULT, CSS, USER
    */
   public void setBorderColor(Color color, CompositeValue.Type type) {
      this.borderColor.setValue(color, type);
   }

   /**
    * Get border of the legends.
    */
   public int getBorder() {
      return this.border.get();
   }

   /**
    * Set border of the legends.
    * @param i border line style
    */
   public void setBorder(int i) {
      setBorder(i, true);
   }

   /**
    * Set border of the legends.
    * @param i border line style
    * @param force if true always sets the USER value; otherwise only sets the USER value if
    *              it's different from the current value
    */
   public void setBorder(int i, boolean force) {
      if(force || i != getBorder()) {
         setBorder(i, CompositeValue.Type.USER);
      }
   }

   /**
    * Set border of the legends.
    * @param i border line style
    * @param type the type of value to set: DEFAULT, CSS, USER
    */
   public void setBorder(int i, CompositeValue.Type type) {
      this.border.setValue(i, type);
   }

   /**
    * Whether the author set the legends border color.
    */
   public boolean hasBorderColorUserValue() {
      return borderColor.hasUserValue();
   }

   /**
    * Whether the author set the legends border.
    */
   public boolean hasBorderUserValue() {
      return border.hasUserValue();
   }

   /**
    * Get the legends layout option.
    */
   public int getLayout() {
      return this.option;
   }

   /**
    * Set the legends layout option.
    */
   public void setLayout(int opt) {
      this.option = opt;
   }

   /**
    * Whether the author chose the legends position or size.
    */
   public boolean isUserLayout() {
      return userLayout;
   }

   public void setUserLayout(boolean userLayout) {
      this.userLayout = userLayout;
   }

   /**
    * Set the layout as the author's choice.
    */
   public void setAuthorLayout(int layout) {
      this.option = layout;
      this.userLayout = true;
   }

   /**
    * Set the preferred size as the author's choice.
    */
   public void setAuthorPreferredSize(Dimension2D size) {
      this.preferredSize = size;
      this.userLayout = true;
   }

   // the position and size every classic creation wrote
   private boolean derivedUserLayout() {
      return option != RIGHT || preferredSize != null;
   }

   /**
    * Get a legend descriptor for the color field.
    * @return a legend descriptor, <code>null</code> If the color legend don't
    * need to show.
    */
   public LegendDescriptor getColorLegendDescriptor() {
      return this.colorDesc;
   }

   /**
    * Set a legend descriptor for the color field.
    */
   public void setColorLegendDescriptor(LegendDescriptor desc) {
      this.colorDesc = desc;
   }

   /**
    * Get a legend descriptor for the shape or texture field.
    * @return a legend descriptor, <code>null</code> If the shape, texture or
    * line legend don't need to show.
    */
   public LegendDescriptor getShapeLegendDescriptor() {
      return this.shapeDesc;
   }

   /**
    * Set a legend descriptor for the shape or texture field.
    */
   public void setShapeLegendDescriptor(LegendDescriptor desc) {
      this.shapeDesc = desc;
   }

   /**
    * Get a legend descriptor for the size field.
    * @return a legend descriptor, <code>null</code> If the size legend don't
    * need to show.
    */
   public LegendDescriptor getSizeLegendDescriptor() {
      return this.sizeDesc;
   }

   /**
    * Set a legend descriptor for the size field.
    */
   public void setSizeLegendDescriptor(LegendDescriptor desc) {
      this.sizeDesc = desc;
   }

   /**
    * Get the preferred size for legends if set by the user, if the width/height
    * is between 0-1, will treat it as proportion, otherwise treat it as really
    * size.
    * @return the preferred size, <code>null</code> if no size is set.
    */
   public Dimension2D getPreferredSize() {
      return preferredSize;
   }

   /**
    * Set the preferred size for legends.
    */
   public void setPreferredSize(Dimension2D size) {
      this.preferredSize = size;
   }

   /**
    * Get the text format for the title area in legends.
    */
   public CompositeTextFormat getTitleTextFormat() {
      return fmt;
   }

   /**
    * Set the text format for the title area in legends.
    */
   public void setTitleTextFormat(CompositeTextFormat fmt) {
      this.fmt = fmt;
   }

   /**
    * Get the count of the legends.
    */
   public int getLegendCount() {
      int count = 0;

      if(colorDesc != null) {
         count++;
      }

      if(shapeDesc != null) {
         count++;
      }

      if(sizeDesc != null) {
         count++;
      }

      return count;
   }

   /**
    * Get the gap between the legend and the axis/plot
    */
   public int getGap() {
      return gap.get();
   }

   /**
    * Set the gap between the legend and the axis/plot
    * @param gap gap size
    */
   public void setGap(int gap) {
      setGap(gap, CompositeValue.Type.USER);
   }

   /**
    * Set the gap between the legend and the axis/plot
    * @param gap gap size
    * @param type the type of value to set: DEFAULT, CSS, USER
    */
   public void setGap(int gap, CompositeValue.Type type) {
      this.gap.setValue(gap, type);
   }

   /**
    * Clear the gap between the legend and the axis/plot at one tier, so the value falls back to the
    * tier below it. Clearing USER hands the gap back to a stylesheet's value, or to the default when
    * there is none; writing a 0 there instead would shadow the stylesheet permanently.
    * @param type the type of value to clear: CSS or USER
    */
   public void resetGap(CompositeValue.Type type) {
      gap.resetValue(type);
   }

   /**
    * Whether the legend gap carries an opinion: an author's value, a deliberate zero included, or a
    * CSS one. Zero is the descriptor's unset marker, so a non-zero value implies an opinion even
    * where its tier is not recorded; the user tier is checked first so a deliberate zero is not read
    * as no opinion.
    *
    * One state this cannot see: a CSS-set zero reads as no opinion, because CompositeValue records
    * cssDefined privately with no accessor. The value comparison is what covers the CSS tier at all,
    * and it cannot distinguish a CSS zero from an untouched descriptor. Not a behaviour change - the
    * resolver's own current == 0 test collapsed the same case before this method existed.
    */
   public boolean hasGapValue() {
      return gap.hasUserValue() || getGap() != 0;
   }

   /**
    * Whether the author set the legend gap.
    */
   public boolean hasGapUserValue() {
      return gap.hasUserValue();
   }

   /**
    * Get the alignment of the legends against the plot: 0 for the default layout, or
    * GraphConstants.LEFT_ALIGNMENT, CENTER_ALIGNMENT or RIGHT_ALIGNMENT (start, center, end: left
    * to right for a top or bottom row, top to bottom for a left or right column).
    */
   public int getAlignment() {
      return alignment.get();
   }

   /**
    * Set the alignment of a top or bottom legend row against the plot.
    * @param alignment 0, or GraphConstants.LEFT_ALIGNMENT, CENTER_ALIGNMENT or RIGHT_ALIGNMENT
    */
   public void setAlignment(int alignment) {
      setAlignment(alignment, CompositeValue.Type.USER);
   }

   /**
    * Set the alignment of a top or bottom legend row against the plot.
    * @param alignment 0, or GraphConstants.LEFT_ALIGNMENT, CENTER_ALIGNMENT or RIGHT_ALIGNMENT
    * @param type the type of value to set: DEFAULT, CSS, USER
    */
   public void setAlignment(int alignment, CompositeValue.Type type) {
      this.alignment.setValue(alignment, type);
   }

   /**
    * Whether the author set the legend alignment.
    */
   public boolean hasAlignmentUserValue() {
      return alignment.hasUserValue();
   }

   /**
    * Whether the legend padding carries an opinion: an author's value or a stylesheet's.
    */
   public boolean hasPaddingValue() {
      return padding.hasUserValue() || getPadding() != null;
   }

   /**
    * Whether the author set the legend padding.
    */
   public boolean hasPaddingUserValue() {
      return padding.hasUserValue();
   }

   /**
    * Clear the legend padding at one tier, so the value falls back to the tier below it.
    * @param type the type of value to clear: CSS or USER
    */
   public void resetPadding(CompositeValue.Type type) {
      padding.resetValue(type);
   }

   /**
    * Get the legend item/title padding
    */
   public Insets getPadding() {
      return padding.get();
   }

   /**
    * Set the legend item/title padding
    * @param padding padding
    */
   public void setPadding(Insets padding) {
      setPadding(padding, CompositeValue.Type.USER);
   }

   /**
    * Set the legend item/title padding
    * @param padding padding
    * @param type the type of value to set: DEFAULT, CSS, USER
    */
   public void setPadding(Insets padding, CompositeValue.Type type) {
      this.padding.setValue(padding, type);
   }

   /**
    * Create a copy of this object.
    */
   @Override
   public Object clone() {
      try {
         LegendsDescriptor des = (LegendsDescriptor) super.clone();

         if(fmt != null) {
            des.fmt = (CompositeTextFormat) fmt.clone();
         }

         if(colorDesc != null) {
            des.colorDesc = (LegendDescriptor) colorDesc.clone();
         }

         if(shapeDesc != null) {
            des.shapeDesc = (LegendDescriptor) shapeDesc.clone();
         }

         if(sizeDesc != null) {
            des.sizeDesc = (LegendDescriptor) sizeDesc.clone();
         }

         des.borderColor = (CompositeValue<Color>) borderColor.clone();
         des.border = (CompositeValue<Integer>) border.clone();
         des.gap = (CompositeValue<Integer>) gap.clone();
         des.alignment = (CompositeValue<Integer>) alignment.clone();
         des.padding = (CompositeValue<Insets>) padding.clone();

         return des;
      }
      catch(Exception exc) {
         LOG.error("Failed to clone LegendsDescriptor", exc);
         return null;
      }
   }

   /**
    * Print the key to identify this content object. If the keys of two content
    * objects are equal, the content objects are equal too.
    */
   @Override
   public boolean printKey(PrintWriter writer) throws Exception {
      throw new RuntimeException("Unsupported method called!");
   }

   /**
    * Check if equals another object.
    */
   @Override
   public boolean equalsContent(Object obj) {
      if(!(obj instanceof LegendsDescriptor)) {
         return false;
      }

      LegendsDescriptor desc = (LegendsDescriptor) obj;

      return Tool.equals(fmt, desc.fmt) &&
         Tool.equalsContent(colorDesc, desc.colorDesc)
         && Tool.equalsContent(sizeDesc, desc.sizeDesc)
         && Tool.equalsContent(shapeDesc, desc.shapeDesc)
         && Tool.equals(borderColor, desc.borderColor)
         && Tool.equals(border, desc.border)
         && roundCorners == desc.roundCorners
         && seededComparisonLegend == desc.seededComparisonLegend
         && seededNodeLegend == desc.seededNodeLegend
         && option == desc.option
         && Tool.equals(preferredSize, desc.preferredSize)
         && userLayout == desc.userLayout
         && Tool.equals(gap, desc.gap)
         && Tool.equals(alignment, desc.alignment)
         && Tool.equals(padding, desc.padding);
   }

   /**
    * Write xml representation.
    * @param writer the destination print writer.
    */
   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<legendsDescriptor");
      writeAttributes(writer);
      writer.println(">");
      writeContents(writer);
      writer.println("</legendsDescriptor>");
   }

   /**
    * Write attributes to a XML segment.
    */
   protected void writeAttributes(PrintWriter writer) {
      writer.print(" borderColor=\"" + borderColor + "\"");
      writer.print(" border=\"" + border + "\"");
      writer.print(" roundCorners=\"" + roundCorners + "\"");
      writer.print(" seededComparisonLegend=\"" + seededComparisonLegend + "\"");
      writer.print(" seededNodeLegend=\"" + seededNodeLegend + "\"");
      writer.print(" option=\"" + option + "\"");

      if(preferredSize != null) {
         writer.print(" preferredSize=\"" + preferredSize.getWidth() +
                      "," + preferredSize.getHeight() + "\"");
      }

      DerivedUserFlag.write(writer, "userLayout", userLayout, derivedUserLayout());

      writer.print(" gap=\"" + gap + "\"");
      GapZeroMarker.write(writer, "gapZero", gap);
      writer.print(" padding=\"" + padding + "\"");
      String align = alignment.toString();

      // an unset value writes nothing, so a classic chart's XML is unchanged
      if(!align.isEmpty()) {
         writer.print(" alignment=\"" + align + "\"");
      }
   }

   /**
    * Write the content part(child node) of XML segment.
    */
   protected void writeContents(PrintWriter writer) {
      if(fmt != null) {
         fmt.writeXML(writer);
      }

      if(colorDesc != null) {
         writer.println("<colorLegendDescriptor>");
         colorDesc.writeXML(writer);
         writer.println("</colorLegendDescriptor>");
      }

      if(shapeDesc != null) {
         writer.println("<shapeLegendDescriptor>");
         shapeDesc.writeXML(writer);
         writer.println("</shapeLegendDescriptor>");
      }

      if(sizeDesc != null) {
         writer.println("<sizeLegendDescriptor>");
         sizeDesc.writeXML(writer);
         writer.println("</sizeLegendDescriptor>");
      }
   }

   /**
    * Method to parse an xml segment about parameter element information.
    */
   @Override
   public void parseXML(Element tag) throws Exception {
      parseAttributes(tag);
      parseContents(tag);
   }

   /**
    * Parse attributes to an XML segment.
    */
   protected void parseAttributes(Element tag) throws Exception {
      String val;

      if((val = Tool.getAttribute(tag, "borderColor")) != null) {
         borderColor.parse(val);
      }

      if((val = Tool.getAttribute(tag, "border")) != null) {
         border.parse(val);
      }

      if((val = Tool.getAttribute(tag, "roundCorners")) != null) {
         roundCorners = "true".equals(val);
      }

      if((val = Tool.getAttribute(tag, "seededComparisonLegend")) != null) {
         seededComparisonLegend = "true".equals(val);
      }

      if((val = Tool.getAttribute(tag, "seededNodeLegend")) != null) {
         seededNodeLegend = "true".equals(val);
      }

      if((val = Tool.getAttribute(tag, "option")) != null) {
         option = Integer.parseInt(val);
      }

      if((val = Tool.getAttribute(tag, "preferredSize")) != null) {
         try {
            preferredSize = new DimensionD(
               Double.valueOf(val.substring(0, val.indexOf(','))).doubleValue(),
               Double.valueOf(val.substring(val.indexOf(',') + 1)).doubleValue());
         }
         catch(Exception e) {
         }
      }

      // after the position and the size, as the derivation reads both
      userLayout = DerivedUserFlag.parse(Tool.getAttribute(tag, "userLayout"),
                                         derivedUserLayout());

      if((val = Tool.getAttribute(tag, "gap")) != null) {
         gap.parse(val);
      }

      GapZeroMarker.dropUnmarked(gap, Tool.getAttribute(tag, "gapZero"));

      if((val = Tool.getAttribute(tag, "padding")) != null) {
         padding.parse(val);
      }

      if((val = Tool.getAttribute(tag, "alignment")) != null) {
         alignment.parse(val);
      }
   }

   /**
    * Parse the content part(child node) of XML segment.
    * @param tag the specified xml element.
    */
   protected void parseContents(Element tag) throws Exception {
      Element node = Tool.getChildNodeByTagName(tag, "colorLegendDescriptor");

      if(node != null) {
         node = Tool.getFirstChildNode(node);
         colorDesc = new LegendDescriptor();
         colorDesc.parseXML(node);
      }

      node = Tool.getChildNodeByTagName(tag, "shapeLegendDescriptor");

      if(node != null) {
         node = Tool.getFirstChildNode(node);
         shapeDesc = new LegendDescriptor();
         shapeDesc.parseXML(node);
      }

      node = Tool.getChildNodeByTagName(tag, "sizeLegendDescriptor");

      if(node != null) {
         node = Tool.getFirstChildNode(node);
         sizeDesc = new LegendDescriptor();
         sizeDesc.parseXML(node);
      }

      node = Tool.getChildNodeByTagName(tag, "compositeTextFormat");

      if(node != null) {
         fmt = new CompositeTextFormat();
         fmt.getCSSFormat().setCSSType(CSSConstants.CHART_LEGEND_TITLE);
         fmt.parseXML(node);
      }
   }

   /**
    * Get the dynamic property values.
    */
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> list = new ArrayList<>();

      list.addAll(colorDesc.getDynamicValues());
      list.addAll(shapeDesc.getDynamicValues());
      list.addAll(sizeDesc.getDynamicValues());
      return list;
   }

   /**
    * The tiered value behind one of the legends' look properties, by field name: borderColor,
    * border, gap, padding or alignment.
    */
   public CompositeValue<?> chromeValue(String field) {
      switch(field) {
      case "borderColor":
         return borderColor;
      case "border":
         return border;
      case "gap":
         return gap;
      case "padding":
         return padding;
      case "alignment":
         return alignment;
      default:
         throw new IllegalArgumentException("Not a legends look property: " + field);
      }
   }

   public void resetCompositeValues(CompositeValue.Type type) {
      borderColor.resetValue(type);
      border.resetValue(type);
      gap.resetValue(type);
      padding.resetValue(type);
      alignment.resetValue(type);
   }

   // the values whose default tier a marked chart saves
   List<CompositeValue<?>> savedDefaults() {
      return List.of(borderColor, border, alignment);
   }

   private CompositeValue<Color> borderColor = new CompositeValue<>(Color.class,
                                                                    GDefaults.DEFAULT_LINE_COLOR);
   private CompositeValue<Integer> border = new CompositeValue<>(Integer.class,
                                                                 StyleConstants.THIN_LINE);
   private boolean roundCorners = false;
   private boolean seededComparisonLegend = false;
   private boolean seededNodeLegend = false;
   private LegendDescriptor colorDesc;
   private LegendDescriptor shapeDesc;
   private LegendDescriptor sizeDesc;
   private int option = RIGHT;
   private Dimension2D preferredSize;
   private boolean userLayout = false;
   private CompositeTextFormat fmt;
   private CompositeValue<Integer> gap = new CompositeValue<>(Integer.class, 0);
   private CompositeValue<Integer> alignment = new CompositeValue<>(Integer.class, 0);
   private CompositeValue<Insets> padding = new CompositeValue<>(Insets.class, null);

   private static final Logger LOG = LoggerFactory.getLogger(LegendsDescriptor.class);
}
