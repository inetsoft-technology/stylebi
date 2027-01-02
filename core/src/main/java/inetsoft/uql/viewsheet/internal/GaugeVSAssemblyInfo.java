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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.StyleConstants;
import inetsoft.report.gui.viewsheet.gauge.VSGauge;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.awt.*;
import java.io.PrintWriter;
import java.util.List;

/**
 * GaugeVSAssemblyInfo stores basic gauge assembly information.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class GaugeVSAssemblyInfo extends RangeOutputVSAssemblyInfo implements DescriptionableAssemblyInfo
{
   /**
    * The default face id without theme of the VSGauge.
    */
   /** The face of a new gauge: the modern semicircle (picker id of face 11006). */
   private static final int DEFAULT_FACE_ID = 11000;

   /**
    * Constructor.
    */
   public GaugeVSAssemblyInfo() {
      super();
      // the design size of the default face, the modern semicircle
      setPixelSize(new Dimension(200, 126));
      setFace(DEFAULT_FACE_ID);
      // no target until one is entered; the modern faces draw one only when it is defined
      setTargetValue(null);
   }

   /**
    * If the runtime label is visible.
    * @return the label visibility of the assembly.
    */
   public boolean isLabelVisible() {
      return Boolean.parseBoolean(labelVisibleValue.getRuntimeValue(true) + "");
   }

   /**
    * If the design time label is visible.
    * @return the label visibility of the assembly.
    */
   public boolean getLabelVisibleValue() {
      return Boolean.parseBoolean(labelVisibleValue.getDValue());
   }

   /**
    * Set the runtime label visibility.
    * @param visible the specified label visibility.
    */
   public void setLabelVisible(boolean visible) {
      labelVisibleValue.setRValue(visible);
   }

   /**
    * Set the design time label visiblity
    */
   public void setLabelVisibleValue(boolean visible) {
      labelVisibleValue.setDValue(visible + "");
   }

   /**
    * If the runtime range indicator is visible: the outer range band of the arcs, the strip under
    * the progress bar, the unlit segment tints. The value itself is still coloured by the ranges
    * when it is off. The modern bullet, whose bands are its background, ignores it.
    */
   public boolean isRangeBandVisible() {
      return Boolean.parseBoolean(rangeBandVisibleValue.getRuntimeValue(true) + "");
   }

   /** If the design time range indicator is visible. */
   public boolean getRangeBandVisibleValue() {
      return Boolean.parseBoolean(rangeBandVisibleValue.getDValue());
   }

   /** Set the runtime range indicator visibility. */
   public void setRangeBandVisible(boolean visible) {
      rangeBandVisibleValue.setRValue(visible);
   }

   /** Set the design time range indicator visibility. */
   public void setRangeBandVisibleValue(boolean visible) {
      rangeBandVisibleValue.setDValue(visible + "");
   }

   /**
    * If the runtime end marker is visible. The marker is the dot at the end of the value on the
    * modern gauge faces; other faces ignore it.
    * @return the end marker visibility of the assembly.
    */
   public boolean isMarkerVisible() {
      return Boolean.parseBoolean(markerVisibleValue.getRuntimeValue(true) + "");
   }

   /**
    * If the design time end marker is visible.
    * @return the end marker visibility of the assembly.
    */
   public boolean getMarkerVisibleValue() {
      return Boolean.parseBoolean(markerVisibleValue.getDValue());
   }

   /**
    * Set the runtime end marker visibility.
    * @param visible the specified end marker visibility.
    */
   public void setMarkerVisible(boolean visible) {
      markerVisibleValue.setRValue(visible);
   }

   /**
    * Set the design time end marker visibility.
    */
   public void setMarkerVisibleValue(boolean visible) {
      markerVisibleValue.setDValue(visible + "");
   }

    /**
    * Get the runtime value fill.
    * @return the value fill of the assembly.
    */
   public Color getValueFillColor() {
     return Tool.getColorData(vfColorValue.getRValue());
   }

   /**
    * Set the runtime value fill color
    * @param vf the specified value fill.
    */
   public void setValueFillColor(Color vf) {
      this.vfColorValue.setRValue(vf);
   }

   /**
    * Get the design time label is visible.
    * @return the value fill value of the assembly.
    */
   public String getValueFillColorValue() {
      return vfColorValue.getDValue();
   }

   /**
    * Set the value fill value (expression or RGB number) to this assembly.
    * @param vfval the specified value fill value.
    */
   public void setValueFillColorValue(String vfval) {
      this.vfColorValue.setDValue(vfval);
   }

   /**
    * Get the runtime band background color of the modern bullet.
    * @return the color, or null for the face's default tints.
    */
   public Color getBandColor() {
      return Tool.getColorData(bandColorValue.getRValue());
   }

   /**
    * Set the runtime band background color.
    */
   public void setBandColor(Color color) {
      bandColorValue.setRValue(color);
   }

   /**
    * Get the design time band background color value (expression or RGB number).
    */
   public String getBandColorValue() {
      return bandColorValue.getDValue();
   }

   /**
    * Set the design time band background color value (expression or RGB number).
    */
   public void setBandColorValue(String val) {
      bandColorValue.setDValue(val);
   }

   /**
    * Get the runtime color of the target line of the modern bullet.
    * @return the color, or null to use the bar color.
    */
   public Color getTargetColor() {
      return Tool.getColorData(targetColorValue.getRValue());
   }

   /**
    * Set the runtime target line color.
    */
   public void setTargetColor(Color color) {
      targetColorValue.setRValue(color);
   }

   /**
    * Get the design time target line color value (expression or RGB number).
    */
   public String getTargetColorValue() {
      return targetColorValue.getDValue();
   }

   /**
    * Set the design time target line color value (expression or RGB number).
    */
   public void setTargetColorValue(String val) {
      targetColorValue.setDValue(val);
   }

   /**
    * Get the runtime caption of the modern gauges, the text beside the value.
    * @return the caption, or null when there is none.
    */
   public String getCaption() {
      Object val = captionValue.getRuntimeValue(true);
      String str = val == null ? null : val.toString();
      return str == null || str.isEmpty() ? null : str;
   }

   /**
    * Set the runtime caption.
    */
   public void setCaption(String caption) {
      captionValue.setRValue(caption);
   }

   /**
    * Get the design time caption (text, variable or expression).
    */
   public String getCaptionValue() {
      return captionValue.getDValue();
   }

   /**
    * Set the design time caption.
    */
   public void setCaptionValue(String caption) {
      captionValue.setDValue(caption == null || caption.isEmpty() ? null : caption);
   }

   /**
    * Get the runtime color of the caption.
    * @return the color, or null for the face's default caption color.
    */
   public Color getCaptionColor() {
      return Tool.getColorData(captionColorValue.getRValue());
   }

   /**
    * Set the runtime caption color.
    */
   public void setCaptionColor(Color color) {
      captionColorValue.setRValue(color);
   }

   /**
    * Get the design time caption color value (expression or RGB number).
    */
   public String getCaptionColorValue() {
      return captionColorValue.getDValue();
   }

   /**
    * Set the design time caption color value (expression or RGB number).
    */
   public void setCaptionColorValue(String val) {
      captionColorValue.setDValue(val);
   }

   /**
    * Get the runtime caption font as "Family-STYLE-size", for example "Default-BOLD-12".
    * @return the font string, or null for the face's default caption font.
    */
   public String getCaptionFont() {
      Object val = captionFontValue.getRuntimeValue(true);
      String str = val == null ? null : val.toString();
      return str == null || str.isEmpty() ? null : str;
   }

   /**
    * Set the runtime caption font.
    */
   public void setCaptionFont(String font) {
      captionFontValue.setRValue(font);
   }

   /**
    * Get the design time caption font ("Family-STYLE-size").
    */
   public String getCaptionFontValue() {
      return captionFontValue.getDValue();
   }

   /**
    * Set the design time caption font ("Family-STYLE-size").
    */
   public void setCaptionFontValue(String font) {
      captionFontValue.setDValue(font == null || font.isEmpty() ? null : font);
   }

   /**
    * Write attributes.
    * @param writer the specified writer.
    */
   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);

      writer.print(" labelVisible=\"" + isLabelVisible() + "\"");
      writer.print(" labelVisibleValue=\"" + labelVisibleValue.getDValue() + "\"");
      writer.print(" markerVisible=\"" + markerVisibleValue.getDValue() + "\"");
      writer.print(" rangeBandVisible=\"" + rangeBandVisibleValue.getDValue() + "\"");
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseAttributes(Element elem) {
      super.parseAttributes(elem);

      labelVisibleValue.setDValue(getAttributeStr(elem, "labelVisible", "true"));
      markerVisibleValue.setDValue(getAttributeStr(elem, "markerVisible", "true"));
      rangeBandVisibleValue.setDValue(getAttributeStr(elem, "rangeBandVisible", "true"));
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(vfColorValue.getDValue() != null) {
         writer.print("<valueFill>");
         writer.print("<![CDATA[" + Tool.cdataText(vfColorValue.getDValue()) + "]]>");
         writer.println("</valueFill>");
      }

      if(bandColorValue.getDValue() != null) {
         writer.print("<bandFill>");
         writer.print("<![CDATA[" + bandColorValue.getDValue() + "]]>");
         writer.println("</bandFill>");
      }

      if(captionValue.getDValue() != null) {
         writer.print("<caption>");
         writer.print("<![CDATA[" + Tool.splitCDATAEnd(captionValue.getDValue()) + "]]>");
         writer.println("</caption>");
      }

      if(captionColorValue.getDValue() != null) {
         writer.print("<captionColor>");
         writer.print("<![CDATA[" + Tool.splitCDATAEnd(captionColorValue.getDValue()) + "]]>");
         writer.println("</captionColor>");
      }

      if(captionFontValue.getDValue() != null) {
         writer.print("<captionFont>");
         writer.print("<![CDATA[" + Tool.splitCDATAEnd(captionFontValue.getDValue()) + "]]>");
         writer.println("</captionFont>");
      }

      if(targetColorValue.getDValue() != null) {
         writer.print("<targetColor>");
         writer.print("<![CDATA[" + targetColorValue.getDValue() + "]]>");
         writer.println("</targetColor>");
      }
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    * @param isSiteAdminImport flag to force into current organization if site admin.
    */
   @Override
   protected void parseContents(Element elem, boolean isSiteAdminImport) throws Exception {
      super.parseContents(elem, isSiteAdminImport);

      vfColorValue.setDValue(Tool.getChildValueByTagName(elem, "valueFill"));
      // a gauge saved without a target has none (the older default of 80 is always written)
      if(Tool.getChildNodeByTagName(elem, "targetValue") == null &&
         Tool.getChildNodeByTagName(elem, "target") == null)
      {
         setTargetValue(null);
      }

      bandColorValue.setDValue(Tool.getChildValueByTagName(elem, "bandFill"));
      targetColorValue.setDValue(Tool.getChildValueByTagName(elem, "targetColor"));
      captionValue.setDValue(Tool.getChildValueByTagName(elem, "caption"));
      captionColorValue.setDValue(Tool.getChildValueByTagName(elem, "captionColor"));
      captionFontValue.setDValue(Tool.getChildValueByTagName(elem, "captionFont"));
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = super.copyViewInfo(info, deep);
      GaugeVSAssemblyInfo cinfo = (GaugeVSAssemblyInfo) info;

      if(!Tool.equals(labelVisibleValue, cinfo.labelVisibleValue) ||
         !Tool.equals(isLabelVisible(), cinfo.isLabelVisible()))
      {
         labelVisibleValue = cinfo.labelVisibleValue;
         result = true;
      }

      if(!Tool.equals(rangeBandVisibleValue, cinfo.rangeBandVisibleValue) ||
         !Tool.equals(isRangeBandVisible(), cinfo.isRangeBandVisible()))
      {
         rangeBandVisibleValue = cinfo.rangeBandVisibleValue;
         result = true;
      }

      if(!Tool.equals(markerVisibleValue, cinfo.markerVisibleValue) ||
         !Tool.equals(isMarkerVisible(), cinfo.isMarkerVisible()))
      {
         markerVisibleValue = cinfo.markerVisibleValue;
         result = true;
      }

      if(!Tool.equals(vfColorValue, cinfo.vfColorValue) ||
         !Tool.equals(getValueFillColorValue(), cinfo.getValueFillColorValue()))
      {
         vfColorValue = cinfo.vfColorValue;
         result = true;
      }

      if(!Tool.equals(bandColorValue, cinfo.bandColorValue) ||
         !Tool.equals(getBandColorValue(), cinfo.getBandColorValue()))
      {
         bandColorValue = cinfo.bandColorValue;
         result = true;
      }

      if(!Tool.equals(captionValue, cinfo.captionValue) ||
         !Tool.equals(getCaption(), cinfo.getCaption()))
      {
         captionValue = cinfo.captionValue;
         result = true;
      }

      if(!Tool.equals(captionColorValue, cinfo.captionColorValue) ||
         !Tool.equals(getCaptionColorValue(), cinfo.getCaptionColorValue()))
      {
         captionColorValue = cinfo.captionColorValue;
         result = true;
      }

      if(!Tool.equals(captionFontValue, cinfo.captionFontValue) ||
         !Tool.equals(getCaptionFont(), cinfo.getCaptionFont()))
      {
         captionFontValue = cinfo.captionFontValue;
         result = true;
      }

      if(!Tool.equals(targetColorValue, cinfo.targetColorValue) ||
         !Tool.equals(getTargetColorValue(), cinfo.getTargetColorValue()))
      {
         targetColorValue = cinfo.targetColorValue;
         result = true;
      }

      return result;
   }

   /**
    * Get the object css default type.
    */
   @Override
   public String getObjCSSType() {
      return CSSConstants.GAUGE;
   }

   /**
    * Set the format to this assembly info.
    * @param fmt the specified format.
    */
   @Override
   public void setFormat(VSCompositeFormat fmt) {
      VSCompositeFormat nfmt = fmt == null ? VSGauge.getDefaultFormat(getFace()) : fmt;
      super.setFormat(nfmt);
   }

   /**
    * Reset runtime values.
    */
   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      labelVisibleValue.setRValue(null);
      markerVisibleValue.setRValue(null);
      rangeBandVisibleValue.setRValue(null);
      vfColorValue.setRValue(null);
      bandColorValue.setRValue(null);
      targetColorValue.setRValue(null);
      captionValue.setRValue(null);
      captionColorValue.setRValue(null);
      captionFontValue.setRValue(null);

      if(getBindingInfo() == null || getBindingInfo().isEmpty()) {
         setValue(null);
      }
   }

   /**
    * Set the default vsobject format.
    */
   @Override
   protected void setDefaultFormat(boolean border, boolean setFormat, boolean fill) {
      super.setDefaultFormat(border, setFormat, fill);

      int align = StyleConstants.H_CENTER | StyleConstants.V_CENTER;
      getFormat().getDefaultFormat().setAlignmentValue(align);
   }

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   @Override
   public GaugeVSAssemblyInfo clone(boolean shallow) {
      try {
         GaugeVSAssemblyInfo info = (GaugeVSAssemblyInfo) super.clone(shallow);

         if(!shallow) {
            if(labelVisibleValue != null) {
               info.labelVisibleValue = (DynamicValue) labelVisibleValue.clone();
            }

            if(markerVisibleValue != null) {
               info.markerVisibleValue = (DynamicValue) markerVisibleValue.clone();
            }

            if(rangeBandVisibleValue != null) {
               info.rangeBandVisibleValue = (DynamicValue) rangeBandVisibleValue.clone();
            }

            if(vfColorValue != null) {
               info.vfColorValue = (DynamicValue) vfColorValue.clone();
            }

            if(bandColorValue != null) {
               info.bandColorValue = (DynamicValue) bandColorValue.clone();
            }

            if(targetColorValue != null) {
               info.targetColorValue = (DynamicValue) targetColorValue.clone();
            }

            if(captionValue != null) {
               info.captionValue = (DynamicValue) captionValue.clone();
            }

            if(captionColorValue != null) {
               info.captionColorValue = (DynamicValue) captionColorValue.clone();
            }

            if(captionFontValue != null) {
               info.captionFontValue = (DynamicValue) captionFontValue.clone();
            }
         }

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone GaugeVSAssemblyInfo", ex);
      }

      return null;
   }

   /*
    * Get the view dynamic values.
    * @return the view dynamic values.
    */
   @Override
   public List<DynamicValue> getViewDynamicValues(boolean all) {
      List<DynamicValue> list = super.getViewDynamicValues(all);
      list.add(vfColorValue);
      list.add(bandColorValue);
      list.add(targetColorValue);
      list.add(captionValue);
      list.add(captionColorValue);
      list.add(captionFontValue);
      return list;
   }

   /**
    * Get the assembly name, which is a description for current assembly
    * @return descriptionName
    */
   public String getDescriptionName() {
      return this.descriptionName;
   }

   /**
    * {@inheritDoc}
    */
   public void setDescriptionName(String descriptionName) {
      this.descriptionName = descriptionName;
   }

   private DynamicValue vfColorValue = new DynamicValue(null, XSchema.COLOR);
   private DynamicValue bandColorValue = new DynamicValue(null, XSchema.COLOR);
   private DynamicValue targetColorValue = new DynamicValue(null, XSchema.COLOR);
   private DynamicValue captionValue = new DynamicValue(null, XSchema.STRING);
   private DynamicValue captionColorValue = new DynamicValue(null, XSchema.COLOR);
   private DynamicValue captionFontValue = new DynamicValue(null, XSchema.STRING);
   private DynamicValue labelVisibleValue = new DynamicValue("true", XSchema.BOOLEAN);
   private DynamicValue markerVisibleValue = new DynamicValue("true", XSchema.BOOLEAN);
   private DynamicValue rangeBandVisibleValue = new DynamicValue("true", XSchema.BOOLEAN);
   private static final Logger LOG = LoggerFactory.getLogger(GaugeVSAssemblyInfo.class);
   private String descriptionName;
}
