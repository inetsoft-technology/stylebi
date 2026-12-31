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

import inetsoft.uql.XFormatInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A run of text whose value may be a variable or a script.
 */
public class TextRun extends TitleRun {
   public static final String DEFAULT_NULL_TEXT = "\u2014";

   /**
    * The source of a run that shows when the component's data was read.
    */
   public static final String LAST_UPDATED = "lastUpdated";

   public TextRun(String id, String value) {
      setId(id);
      this.value = new DynamicValue2(value, XSchema.STRING);
   }

   public DynamicValue2 getValue() {
      return value;
   }

   /**
    * Sets the design value.
    */
   public void setValue(String value) {
      this.value.setDValue(value);
   }

   /**
    * @return the format, or null for the TITLE format's.
    */
   public XFormatInfo getFormat() {
      return format;
   }

   public void setFormat(XFormatInfo format) {
      this.format = format;
   }

   /**
    * @return the text shown for a null value.
    */
   public String getNullText() {
      return nullText == null ? DEFAULT_NULL_TEXT : nullText;
   }

   public void setNullText(String nullText) {
      this.nullText = nullText;
   }

   /**
    * @return true if the run is a value that is never cut or shrunk below its floor.
    */
   public boolean isValueRun() {
      return valueRun;
   }

   public void setValueRun(boolean valueRun) {
      this.valueRun = valueRun;
   }

   /**
    * @return true if one space sets the run off from a text run before it on its line.
    */
   public boolean isSpaceBefore() {
      return spaceBefore;
   }

   public void setSpaceBefore(boolean spaceBefore) {
      this.spaceBefore = spaceBefore;
   }

   /**
    * @return true if a number above zero shows a plus sign, and one that rounds to zero no sign.
    */
   public boolean isSigned() {
      return signed;
   }

   public void setSigned(boolean signed) {
      this.signed = signed;
   }

   /**
    * @return where the run takes its value from, as stored, or null for its own value.
    */
   public String getSource() {
      return source;
   }

   /**
    * Sets where the run takes its value from; null or empty for its own value. A run with a
    * source shows its no-data text until the value is known.
    */
   public void setSource(String source) {
      this.source = source == null || source.isEmpty() ? null : source;

      if(this.source != null && value.getDValue() != null && value.getDValue().isEmpty()) {
         value.setDValue(null);
      }
   }

   /**
    * @return true if the run shows when the component's data was read.
    */
   public boolean isLastUpdated() {
      return LAST_UPDATED.equals(source);
   }

   /**
    * Shows a value in place of the design one; only used on a runtime copy.
    */
   void showValue(Object value) {
      this.value = scriptedValue(value);
   }

   /**
    * @return how the run gives way while it shows their text, or null to be cut anywhere.
    */
   ShortTexts getShortTexts() {
      return shortTexts;
   }

   /**
    * Sets how the run gives way while it shows their text; only used on a runtime copy.
    */
   public void setShortTexts(ShortTexts shortTexts) {
      this.shortTexts = shortTexts;
   }

   /**
    * Writes the attribute of the plus sign, only when set.
    */
   protected void writeSigned(PrintWriter writer) {
      if(signed) {
         writer.print(" signed=\"true\"");
      }
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      if(source != null) {
         writer.print(" source=\"" + Tool.escape(source) + "\"");
      }

      if(valueRun) {
         writer.print(" valueRun=\"true\"");
      }

      if(spaceBefore) {
         writer.print(" spaceBefore=\"true\"");
      }

      writeSigned(writer);
   }

   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> values = new ArrayList<>();

      if(source == null) {
         values.add(value);
      }

      values.addAll(super.getDynamicValues());
      return values;
   }

   /**
    * @return the driver's runtime value, or the value's when there is no driver.
    */
   @Override
   public Object getDriverValue() {
      return hasDriver() ? super.getDriverValue() : value.getRuntimeValue(true);
   }

   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();
      value.setRValue(null);
   }

   @Override
   public void fillSample() {
      super.fillSample();

      if(source != null || VSUtil.isDynamicValue(value.getDValue())) {
         showValue("0");
      }
   }

   /**
    * @return the XML element name of the run.
    */
   protected String getTagName() {
      return "text";
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<" + getTagName());
      writeCommonAttributes(writer);

      if(nullText != null) {
         writer.print(" nullText=\"" + Tool.escape(Tool.replaceXMLIllegalChars(nullText)) +
                      "\"");
      }

      writer.println(">");
      String text = value.getDValue() == null ? "" : value.getDValue();
      writer.print("<value><![CDATA[" + Tool.cdataText(text) + "]]></value>");

      if(format != null) {
         format.writeXML(writer);
      }

      writeDriver(writer);
      writeTrailingChildren(writer);
      writer.println("</" + getTagName() + ">");
   }

   @Override
   void parseXML(Element elem) throws Exception {
      parseCommonAttributes(elem);
      nullText = Tool.getAttribute(elem, "nullText");
      setValueRun("true".equals(Tool.getAttribute(elem, "valueRun")));
      setSpaceBefore("true".equals(Tool.getAttribute(elem, "spaceBefore")));
      setSigned("true".equals(Tool.getAttribute(elem, "signed")));
      String text = Tool.getChildValueByTagName(elem, "value");
      value.setDValue(text == null ? "" : text);
      setSource(Tool.getAttribute(elem, "source"));
      Element fnode = Tool.getChildNodeByTagName(elem, "XFormatInfo");

      if(fnode != null) {
         format = new XFormatInfo();
         format.parseXML(fnode);
      }

      parseDriver(elem);
   }

   @Override
   public TextRun clone() {
      TextRun copy = (TextRun) super.clone();
      copy.value = (DynamicValue2) value.clone();
      copy.format = format == null ? null : (XFormatInfo) format.clone();
      return copy;
   }

   @Override
   public boolean equals(Object obj) {
      if(!super.equals(obj)) {
         return false;
      }

      TextRun run = (TextRun) obj;
      return Objects.equals(value.getDValue(), run.value.getDValue()) &&
         Objects.equals(format, run.format) && Objects.equals(nullText, run.nullText) &&
         isValueRun() == run.isValueRun() && isSpaceBefore() == run.isSpaceBefore() &&
         signed == run.signed && Objects.equals(source, run.source);
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), value.getDValue(), format, nullText,
                          isValueRun(), isSpaceBefore(), signed, source);
   }

   @Override
   String getNamePrefix() {
      return "text";
   }

   @Override
   void applyScript(TitleProperty prop, Object value) {
      super.applyScript(prop, value);

      switch(prop) {
      case VALUE:
         this.value = scriptedValue(value);
         break;
      case FORMAT:
         setFormat((XFormatInfo) value);
         break;
      case NULL_TEXT:
         setNullText((String) value);
         break;
      default:
         break;
      }
   }

   private boolean valueRun;
   private boolean spaceBefore;
   private boolean signed;
   private DynamicValue2 value;
   private XFormatInfo format;
   private String nullText;
   private String source;
   // never saved
   private ShortTexts shortTexts;
}
