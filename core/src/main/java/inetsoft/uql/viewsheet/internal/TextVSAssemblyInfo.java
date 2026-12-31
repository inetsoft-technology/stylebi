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

import inetsoft.report.Hyperlink.Ref;
import inetsoft.report.StyleConstants;
import inetsoft.report.StyleFont;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.PrintWriter;
import java.text.DateFormat;
import java.text.DecimalFormat;
import java.text.Format;
import java.text.NumberFormat;
import java.util.*;
import java.util.List;

/**
 * TextVSAssemblyInfo stores basic text assembly information.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class TextVSAssemblyInfo extends ClickableOutputVSAssemblyInfo
   implements DescriptionableAssemblyInfo, RichTitleAssemblyInfo
{
   /**
    * Constructor.
    */
   public TextVSAssemblyInfo() {
      super();

      popOptionValue = new DynamicValue2(NO_POP_OPTION + "", XSchema.INTEGER);
      popLocationValue.setDValue(PopLocation.MOUSE.toString());
      textValue = new DynamicValue("text", XSchema.STRING);
   }

   /**
    * Initialize the default format.
    */
   @Override
   public void initDefaultFormat() {
      setDefaultFormat(true);
      VizContext ctx = VizContext.of(this);

      // a new marked text starts at its tier's control height
      if(ctx.modern && takesDensitySize() && !isCard()) {
         setPixelSize(defaultSize(ctx));
      }
   }

   /**
    * Set the default vsobject format.
    * @param border border color.
    */
   @Override
   protected void setDefaultFormat(boolean border) {
      VSCompositeFormat format = new VSCompositeFormat();
      format.getDefaultFormat().setWrappingValue(true);
      format.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 11));
      format.getDefaultFormat().setForegroundValue("0x2b2b2b");
      format.getDefaultFormat().setAlignmentValue(StyleConstants.H_LEFT | StyleConstants.V_CENTER);
      format.getCSSFormat().setCSSType(getObjCSSType());

      //Fixed bug #23941 that text assembly's border should have default "border colors".
      if(border) {
         BorderColors bcolors = new BorderColors(
            DEFAULT_BORDER_COLOR, DEFAULT_BORDER_COLOR,
            DEFAULT_BORDER_COLOR, DEFAULT_BORDER_COLOR);
         format.getDefaultFormat().setBorderColorsValue(bcolors);
      }

      setFormat(format);
      setCSSDefaults();
      // this type is on bypassesBaseChrome, so the base never seeded it and never called the hook
      // for it; invoke it here so a fresh text assembly carries its own gate-dependent values
      seedChromeDefaults(VizContext.of(this));
   }

   @Override
   protected void seedChromeDefaults(VizContext ctx) {
      // returns at bypassesBaseChrome, which is correct: the base's object border and card radius
      // are not this type's, and its own setDefaultFormat owns them
      super.seedChromeDefaults(ctx);

      VSCompositeFormat objFormat = getFormat();

      if(objFormat == null) {
         return;
      }

      VSFormat def = objFormat.getDefaultFormat();
      // a legacy restore keeps a stored value foreground that no modern seed wrote
      if(!ctx.keepsStored(def.getForegroundValue(),
                          VSOutputChromeDefaults.valueForegroundValue(
                             VizContext.of(VizMark.MODERN_LIGHT)),
                          VSOutputChromeDefaults.valueForegroundValue(
                             VizContext.of(VizMark.MODERN_DARK))))
      {
         def.setForegroundValue(VSOutputChromeDefaults.valueForegroundValue(ctx));
      }

      // only when creation wrote one: setDefaultFormat(false) writes no border colours, and
      // inventing one here would change the stored asset for an unmarked assembly
      if(def.getBorderColorsValue() != null &&
         writesBorderColor(ctx, VSOutputChromeDefaults.holdsValueBorder(def.getBorderColorsValue())))
      {
         Color border = ctx.modern ? VSOutputChromeDefaults.valueBorderColor(ctx)
            : DEFAULT_BORDER_COLOR;
         def.setBorderColorsValue(new BorderColors(border, border, border, border));
      }

      if(isCard()) {
         seedCard(def, ctx);
      }
   }

   // the look of the modern card, which other texts don't have; a restored classic one keeps its
   private static void seedCard(VSFormat def, VizContext ctx) {
      if(ctx.modern) {
         Color border = VSObjectChromeDefaults.objectBorderColor(ctx);
         VSObjectChromeDefaults.seedModernCard(def, ctx);
         def.setBorderColorsValue(new BorderColors(border, border, border, border));
         def.setRoundCornerValue(VSObjectChromeDefaults.cardCornerRadius());
      }
      else if(ctx.transition) {
         clearCard(def);
      }
   }

   // undefined, as in a text that never was a card
   private static void clearCard(VSFormat def) {
      def.setBackgroundValue(null, false);
      def.setAlphaValue(100, false);
      def.setBordersValue(null, false);
      def.setRoundCornerValue(0, false);
   }

   /**
    * Gives a text that was just made a card the look of the modern card and its padding. Only
    * defaults are written: what the author set stays.
    */
   public void seedCardChrome() {
      if(!isCard()) {
         return;
      }

      if(!isUserPadding() && !isCssPaddingDefined() && NO_PADDING.equals(getPadding())) {
         setPadding(cardPadding());
      }

      if(getFormat() != null) {
         seedCard(getFormat().getDefaultFormat(), VizContext.of(this));
      }
   }

   /**
    * Takes the look and the padding of {@link #seedCardChrome} back when a card is turned into a
    * normal text. A padding the author changed stays.
    */
   public void clearCardChrome() {
      if(!isUserPadding() && !isCssPaddingDefined() && cardPadding().equals(getPadding())) {
         setPadding((Insets) NO_PADDING.clone());
      }

      if(getFormat() != null) {
         VizContext ctx = VizContext.of(this);
         VSFormat def = getFormat().getDefaultFormat();
         Color border = ctx.modern ?
            VSOutputChromeDefaults.valueBorderColor(ctx) : DEFAULT_BORDER_COLOR;
         clearCard(def);
         def.setBorderColorsValue(new BorderColors(border, border, border, border));
      }
   }

   private static Insets cardPadding() {
      return new Insets(KpiCard.DEFAULT_PADDING, KpiCard.DEFAULT_PADDING,
                        KpiCard.DEFAULT_PADDING, KpiCard.DEFAULT_PADDING);
   }

   /**
    * Makes this new info a card of another's settings, before its defaults are written.
    */
   void initCard(TextVSAssemblyInfo card) {
      if(card.isCard()) {
         kpiCard = card.kpiCard.clone();
         richTitle = card.richTitle == null ? null : card.richTitle.clone();
         setPadding(cardPadding());
      }
   }

   /**
    * Not reached by a restore, Modernize or Revert, so a text already on a dashboard keeps its
    * height until the dashboard's density changes.
    */
   @Override
   protected void seedDensitySize(VizContext ctx) {
      // a card's height comes from its content, whatever the density
      if(ctx.modern && !isCard() && followsDensitySize()) {
         setPixelSize(defaultSize(ctx));
      }
   }

   // an auto-size text's height comes from its content
   @Override
   public boolean takesDensitySize() {
      return !isAutoSize();
   }

   // only a tier height: 20 is the legacy height, never a seeded one
   @Override
   public boolean followsDensitySize() {
      if(isCard()) {
         return !isUserSize();
      }

      return takesDensitySize() && !isUserSize() &&
         VSDensityDefaults.isControlHeight(getPixelSize().height);
   }

   @Override
   protected Dimension defaultSize(VizContext ctx) {
      int width = getPixelSize().width;
      return new Dimension(width, isCard() ? getCardContentHeight(width) :
         VSDensityDefaults.controlHeight(ctx));
   }

   @Override
   public void resetSize(VizContext ctx) {
      // a card nobody resized already has its height
      if(!isCard() || isUserSize()) {
         super.resetSize(ctx);
      }
   }

   @Override
   public boolean densitySizeIsHeightOnly() {
      return true;
   }

   /**
    * Get the text value.
    * @return the text value of the text assembly.
    */
   public String getTextValue() {
      return textValue.getDValue();
   }

   /* #25659, forcing a min-height causes text to be misaligned (vertically) in
      some cases after scaling.
   @Override
   public void setLayoutSize(Dimension layoutsize) {
      VSCompositeFormat fmt = getFormat();
      Font font = fmt.getFont();

      // force a text to be at least text height for two reasons:
      // 1. layout change causing text clipped off is almost never desirable
      // 2. height shrinkage makes label vertical alignment with input
      //    controls (which don't scale vertically) hard to maintain
      if(font != null && layoutsize != null) {
         setScaledSize(layoutsize);
         FontRenderContext frc = new FontRenderContext(new AffineTransform(), true, true);
         LineMetrics metrix = font.getLineMetrics("X", frc);
         Dimension psize = getPixelSize();
         int textH = (int) Math.ceil(metrix.getHeight());
         int minH = (psize != null) ? Math.min(psize.height, textH) : textH;
         int h = (int) Math.max(layoutsize.height, minH);

         layoutsize = new Dimension(layoutsize.width, h);
      }

      super.setLayoutSize(layoutsize);
   }
   */

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   @Override
   public TextVSAssemblyInfo clone(boolean shallow) {
      try {
         TextVSAssemblyInfo info = (TextVSAssemblyInfo) super.clone(shallow);

         if(!shallow) {
            info.textValue = (DynamicValue) textValue.clone();
            info.autoSize = (DynamicValue) autoSize.clone();
            info.scaleVertical = (DynamicValue) scaleVertical.clone();
            info.urlValue = (DynamicValue) urlValue.clone();
            info.kpiCard = kpiCard == null ? null : kpiCard.clone();
            info.richTitle = richTitle == null ? null : richTitle.clone();
         }

         info.richTitleCache = null;

         if(popOptionValue != null) {
            info.popOptionValue = (DynamicValue2) popOptionValue.clone();
         }

         if(popLocationValue != null) {
            info.popLocationValue = (DynamicValue) popLocationValue.clone();
         }

         if(popComponentValue != null) {
            info.popComponentValue = (DynamicValue) popComponentValue.clone();
         }

         if(alphaValue != null) {
            info.alphaValue = (DynamicValue) alphaValue.clone();
         }

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone TextVSAssemblyInfo", ex);
      }

      return null;
   }

   /**
    * Get hyperlink ref.
    */
   @Override
   public Ref getHyperlinkRef() {
      return super.getHyperlinkRef(getValue());
   }

   /**
    * Get hyperlink and drill info.
    */
   @Override
   public Ref[] getHyperlinks() {
      return super.getHyperlinks(getValue());
   }

   /**
    * Set the text value.
    * @param value the specified value.
    */
   public void setTextValue(String value) {
      this.textValue.setDValue(value);
   }

   /**
    * Set the text value. On a card it is the text of the value piece, and null goes back to the
    * piece's own value.
    * @param value the specified value.
    */
   public void setText(String value) {
      if(isCard()) {
         if(richTitle != null) {
            richTitle.overrideRun(KpiCardNames.VALUE_RUN, TitleProperty.VALUE,
                                  value == null ? RichTitle.INHERIT : value);
         }

         return;
      }

      setValue(null); // clear the runtime value if it's set explicitly
      textValue.setRValue(value);
   }

   /**
    * Get the text.
    * @return the text of the text assembly, for a card one line per row of its pieces.
    */
   public String getText() {
      if(isCard()) {
         RichTitle rich = getRuntimeRichTitle();
         List<String> lines = rich == null ? List.of() :
            RichTitleText.flattenRows(rich, getRichTitleFormat(), getRunTranslator());
         return lines.isEmpty() ? null : String.join("\n", lines);
      }

      // if text is explicitly set (e.g. from script), use it instead of value
      // @by stephenwebster, Resolve bug1415649472487, fix backwards compatibility
      // problem.  We can assume that values set in script have already been
      // explicitly formatted if the value is a string.  For other types, we should
      // expect the GUI formatting to still get applied.
      if(textValue.getRValue() != null &&
         textValue.getRValue() instanceof String &&
         !textValue.getRValue().equals(textValue.getDValue()))
      {
         return textValue.getRValue().toString();
      }

      if(getViewsheet() != null && getName() != null &&
         VSUtil.getTextID(getViewsheet(), getName()) != null)
      {
         String localizedText = Tool.localizeTextID(VSUtil.getTextID(getViewsheet(), getName()));

         if(localizedText != null) {
            return localizedText;
         }
      }

      Object rval = getValue();
      Format fmt = getValueFormat();

      // actually 0 is not the same as null, per request from salesforce
      if(fmt instanceof NumberFormat && rval == null) {
         rval = (double) 0;
      }

      // don't format num to be formatted as date so aggregate of date
      // (e.g. count) won't be treated as a date
      String text;

      try {
         text = XUtil.format(fmt, rval, true);
      }
      catch(IllegalArgumentException ex) {
         // value doesn't match the format (e.g. a String for {0,number}), show it as is
         text = Tool.toString(rval);
      }

      return (text == null || text.length() == 0) ? null : text;
   }

   /**
    * Get the format the bound value is shown with.
    * @return the object's format, else the one that came with the data, or null for neither.
    */
   public Format getValueFormat() {
      VSCompositeFormat vfmt = getFormat();
      Format fmt = vfmt == null ? null :
         TableFormat.getFormat(vfmt.getFormat(), vfmt.getFormatExtent(), getViewerLocale());
      return fmt == null ? getDefaultFormat() : fmt;
   }

   private static Locale getViewerLocale() {
      Locale locale = Catalog.getCatalog().getLocale();
      return locale == null ? Locale.getDefault() : locale;
   }

   /**
    * Get the value.
    * @return the value.
    */
   @Override
   public Object getValue() {
      Object obj = super.getValue();

      return obj == null || "text".equals(obj) ? textValue.getRuntimeValue(true) : obj;
   }

   /**
    * Get the view dynamic values.
    * @return the view dynamic values.
    */
   @Override
   public List<DynamicValue> getViewDynamicValues(boolean all) {
      List<DynamicValue> list = super.getViewDynamicValues(all);
      list.add(textValue);
      list.add(autoSize);
      list.add(scaleVertical);
      list.add(urlValue);

      // here only: the other list runs with the view too
      if(isCard()) {
         list.addAll(kpiCard.getDataValues());
         list.addAll(getTitleDynamicValues());
      }

      return list;
   }

   /**
    * Get the view dynamic values.
    * @return the view dynamic values.
    */
   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> list = super.getDynamicValues();
      list.add(textValue);
      list.add(autoSize);
      list.add(scaleVertical);
      list.add(urlValue);

      return list;
   }

   /**
    * Rename the depended. This method should be called when an assembly or
    * other named variables are renamed. It updates of the dynamic references
    * to use the new name.
    * @param oname the specified old name.
    * @param nname the specified new name.
    */
   @Override
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      String script = getScript();
      // they run where the bare new name is the card's object
      Map<DynamicValue, String> texts = isCard() && KpiCardNames.isOwnObject(nname) ?
         getScripts(getDynamicValues(), super.getViewDynamicValues(true)) : Map.of();
      super.renameDepended(oname, nname, vs);

      // in a card's script the name means the card's own object
      if(isCard() && KpiCardNames.isNamesake(oname, nname)) {
         setScript(KpiCardNames.renameNamesake(oname, nname, script, vs));
      }

      VSUtil.renameDynamicValueDepended(oname, nname, textValue, vs);
      VSUtil.renameDynamicValueDepended(oname, nname, autoSize, vs);
      VSUtil.renameDynamicValueDepended(oname, nname, scaleVertical, vs);
      VSUtil.renameDynamicValueDepended(oname, nname, urlValue, vs);
      texts.forEach((value, text) -> value.setDValue(
         "=" + ComponentScriptRenamer.renameQualified(oname, nname, text, vs)));

      if(isCard()) {
         kpiCard.renameDepended(oname, nname, vs);
         renameTitleDepended(oname, nname, vs);
      }
   }

   // the expressions among the values, without their equals sign
   @SafeVarargs
   private static Map<DynamicValue, String> getScripts(List<? extends DynamicValue>... lists) {
      Map<DynamicValue, String> texts = new IdentityHashMap<>();

      for(List<? extends DynamicValue> list : lists) {
         for(DynamicValue value : list) {
            if(value != null && VSUtil.isScriptValue(value.getDValue())) {
               texts.put(value, value.getDValue().substring(1));
            }
         }
      }

      return texts;
   }

   private void renameTitleDepended(String oname, String nname, Viewsheet vs) {
      if(richTitle == null) {
         return;
      }

      if(!KpiCardNames.isNamesake(oname, nname)) {
         richTitle.renameDepended(oname, nname, vs);
         return;
      }

      // a variable is the input of that name, the bare name in an expression the card's object
      Map<DynamicValue, String> texts = getScripts(richTitle.getDynamicValues());
      Map<ExpressionValue, String> thresholds = new IdentityHashMap<>();

      for(TitleRun run : richTitle.getRuns()) {
         putThresholds(run.getHighlightGroup(), thresholds);
      }

      for(TitleCell cell : richTitle.getCells()) {
         putThresholds(cell.getBox() == null ? null : cell.getBox().getHighlightGroup(),
                       thresholds);
      }

      richTitle.renameDepended(oname, nname, vs);
      texts.forEach((value, text) -> value.setDValue(
         "=" + KpiCardNames.renameNamesake(oname, nname, text, vs)));
      thresholds.forEach((value, text) -> value.setExpression(
         KpiCardNames.renameNamesake(oname, nname, text, vs)));
   }

   // the expressions the rules compare with, and their texts
   private static void putThresholds(RunHighlightGroup group, Map<ExpressionValue, String> texts) {
      if(group == null) {
         return;
      }

      for(RunHighlight rule : group.getRules()) {
         ConditionList list = rule.getConditionGroup();

         for(int i = 0; list != null && i < list.getSize(); i += 2) {
            if(list.getXCondition(i) instanceof Condition condition) {
               for(Object value : condition.getValues()) {
                  if(value instanceof ExpressionValue expression) {
                     texts.put(expression, expression.getExpression());
                  }
               }
            }
         }
      }
   }

   /**
    * Write attributes.
    * @param writer the specified writer.
    */
   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);
      writer.print(" popOption=\"" + getPopOption() + "\"");
      writer.print(" popOptionValue=\"" + getPopOptionValue() + "\"");
      writer.print(" popLocationValue=\"" + getPopLocationValue() + "\"");
      writer.print(" popLocation=\"" + getPopLocation() + "\"");
      writer.print(" autoSize=\"" + isAutoSize() + "\"");
      // persist the stored design values, not their boolean views, so a
      // $(var), =expr or truthy literal such as "yes" is not rewritten to
      // false; null falls back to the default parseAttributes uses
      String scaleVerticalValue = scaleVertical.getDValue();
      String urlDValue = urlValue.getDValue();
      String autoSizeValue = autoSize.getDValue();
      writer.print(" scaleVerticalValue=\"" +
         Tool.escape(scaleVerticalValue == null ? "true" : scaleVerticalValue) + "\"");
      writer.print(" urlValue=\"" + Tool.escape(urlDValue == null ? "false" : urlDValue) + "\"");
      writer.print(" autoSizeValue=\"" +
         Tool.escape(autoSizeValue == null ? "false" : autoSizeValue) + "\"");
      writer.print(" keepSpace=\"" + isKeepSpace() + "\"");
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);
      // a card's text changes with its data, so its design text is written
      Object val = isCard() ? textValue.getDValue() : getText();
      String localizedText = isCard() ? null :
         Tool.localizeTextID(VSUtil.getTextID(getViewsheet(), getName()));
      val = localizedText == null ? val : localizedText;

      if(val != null) {
         writer.print("<text>");
         writer.print("<![CDATA[" + Tool.cdataText(String.valueOf(val)) + "]]>");
         writer.println("</text>");
      }

      if(textValue.getDValue() != null) {
         writer.print("<textValue>");
         writer.print("<![CDATA[" + Tool.cdataText(textValue.getDValue()) + "]]>");
         writer.println("</textValue>");
      }

      if(popComponentValue != null && popComponentValue.getDValue() != null) {
         writer.print("<popComponentValue>");
         writer.print("<![CDATA[" + popComponentValue.getDValue() + "]]>");
         writer.println("</popComponentValue>");
      }

      if(popComponentValue != null && getPopComponent() != null) {
         writer.print("<popComponent>");
         writer.print("<![CDATA[" + getPopComponent() + "]]>");
         writer.println("</popComponent>");
      }

      if(popLocationValue != null && getPopLocation() != null) {
         writer.print("<popLocation>");
         writer.print("<![CDATA[" + getPopLocation() + "]]>");
         writer.println("</popLocation>");
      }
      if(popLocationValue != null && getPopLocationValue() != null) {
         writer.print("<popLocationValue>");
         writer.print("<![CDATA[" + getPopLocationValue() + "]]>");
         writer.println("</popLocationValue>");
      }

      if(alphaValue != null && alphaValue.getDValue() != null) {
         writer.print("<alphaValue>");
         writer.print("<![CDATA[" + alphaValue.getDValue() + "]]>");
         writer.println("</alphaValue>");
      }

      if(alphaValue != null && getAlpha() != null) {
         writer.print("<alpha>");
         writer.print("<![CDATA[" + getAlpha() + "]]>");
         writer.println("</alpha>");
      }

      if(kpiCard != null) {
         kpiCard.writeXML(writer);

         if(richTitle != null) {
            richTitle.writeXML(writer);
         }
      }
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseAttributes(Element elem) {
      super.parseAttributes(elem);

      String prop = getAttributeStr(elem, "popOption", "" + NO_POP_OPTION);
      setPopOptionValue(Integer.parseInt(prop));

      if(Tool.getAttribute(elem, "popLocationValue") != null) {
         setPopLocationValue(PopLocation.valueOf(getAttributeStr(elem, "popLocationValue","MOUSE")));
      }

      autoSize.setDValue(Tool.getAttribute(elem, "autoSizeValue"));
      scaleVertical.setDValue(getAttributeStr(elem, "scaleVerticalValue", "true"));
      keepSpace = "true".equals(Tool.getAttribute(elem, "keepSpace"));
      urlValue.setDValue(getAttributeStr(elem, "urlValue", "false"));
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    * @param isSiteAdminImport flag to force into current organization if site admin.
    */
   @Override
   protected void parseContents(Element elem, boolean isSiteAdminImport) throws Exception {
      super.parseContents(elem, isSiteAdminImport);

      Element anode = Tool.getChildNodeByTagName(elem, "popComponentValue");
      anode = anode == null ? Tool.getChildNodeByTagName(elem, "popComponent") : anode;

      if(Tool.getValue(anode) != null) {
         popComponentValue.setDValue(Tool.getValue(anode));
      }

      anode = Tool.getChildNodeByTagName(elem, "popLocation");
      anode = anode == null ? Tool.getChildNodeByTagName(elem, "popLocation") : anode;

      if(Tool.getValue(anode) != null) {
         popLocationValue.setRValue(PopLocation.valueOf(Tool.getValue(anode)));
      }

      anode = Tool.getChildNodeByTagName(elem, "popLocationValue");
      anode = anode == null ? Tool.getChildNodeByTagName(elem, "popLocationValue") : anode;

      if(Tool.getValue(anode) != null) {
         popLocationValue.setDValue(PopLocation.valueOf(Tool.getValue(anode)).toString());
      }

      anode = Tool.getChildNodeByTagName(elem, "alphaValue");
      anode = anode == null ? Tool.getChildNodeByTagName(elem, "alpha") : anode;

      if(Tool.getValue(anode) != null) {
         alphaValue.setDValue(Tool.getValue(anode));
      }

      textValue.setDValue(getContentsStr(elem, "text", ""));
      parseCard(elem);
   }

   // a rich title without the card's settings is dropped, settings without one get a fresh title
   private void parseCard(Element elem) throws Exception {
      kpiCard = Tool.getChildObjectByTagName(elem, KpiCard.TAG, KpiCard::new);
      richTitle = kpiCard == null ? null :
         Tool.getChildObjectByTagName(elem, "richTitle", RichTitle::new);

      if(kpiCard != null && richTitle == null) {
         richTitle = KpiCardLayouts.build(kpiCard);
      }
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = super.copyViewInfo(info, deep);
      TextVSAssemblyInfo cinfo = (TextVSAssemblyInfo) info;

      if(!Tool.equals(popOptionValue, cinfo.popOptionValue) ||
         !Tool.equals(getPopOption(), cinfo.getPopOption()))
      {
         popOptionValue = cinfo.popOptionValue;
         result = true;
      }

     if(!Tool.equals(popComponentValue, cinfo.popComponentValue) ||
         !Tool.equals(getPopComponent(), cinfo.getPopComponent()))
      {
         popComponentValue = cinfo.popComponentValue;
         result = true;
      }

      if(!Tool.equals(popLocationValue, cinfo.popLocationValue))
      {
         popLocationValue = cinfo.popLocationValue;
         result = true;
      }

      if(!Tool.equals(alphaValue, cinfo.alphaValue) ||
         !Tool.equals(getAlpha(), cinfo.getAlpha()))
      {
         alphaValue = cinfo.alphaValue;
         result = true;
      }

      if(!Tool.equals(textValue, cinfo.textValue) ||
         !Tool.equals(getText(), cinfo.getText()))
      {
         textValue = cinfo.textValue;
         result = true;
      }

      if(!Tool.equals(autoSize, cinfo.autoSize)) {
         autoSize = cinfo.autoSize;
         result = true;
      }

      if(!Tool.equals(scaleVertical, cinfo.scaleVertical)) {
         scaleVertical = cinfo.scaleVertical;
         result = true;
      }

      if(!Tool.equals(urlValue, cinfo.urlValue)) {
         urlValue = cinfo.urlValue;
         result = true;
      }

      // copied with the input data, which it is a part of
      if(!Tool.equals(kpiCard, cinfo.kpiCard)) {
         result = true;
      }

      if(!Tool.equals(richTitle, cinfo.richTitle)) {
         richTitle = cinfo.richTitle;
         result = true;
      }

      return result;
   }

   @Override
   protected int copyInputDataInfo(VSAssemblyInfo info, int hint) {
      hint = super.copyInputDataInfo(info, hint);
      KpiCard card = ((TextVSAssemblyInfo) info).kpiCard;

      if(!Tool.equals(kpiCard, card)) {
         if(kpiCard == null || !kpiCard.hasSameData(card)) {
            hint |= VSAssembly.INPUT_DATA_CHANGED | VSAssembly.BINDING_CHANGED;
         }

         setKpiCard(card);
      }

      return hint;
   }

   /**
    * Get the object css default type.
    */
   @Override
   public String getObjCSSType() {
      return CSSConstants.TEXT;
   }

   /**
    * Reset runtime values.
    */
   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      textValue.setRValue(null);
      autoSize.setRValue(null);
      scaleVertical.setRValue(null);
      urlValue.setRValue(null);
      popOptionValue.setRValue(null);
      popComponentValue.setRValue(null);
      popLocationValue.setRValue(null);
      alphaValue.setRValue(null);

      if(isCard()) {
         kpiCard.resetRuntimeValues();

         if(richTitle != null) {
            richTitle.resetRuntimeValues();
         }
      }

      if(getBindingInfo() == null || getBindingInfo().isEmpty()) {
         setValue(null);
      }
   }

   /**
    * Set the auto size value of this object. If set, the text auto expends.
    */
   public void setAutoSize(boolean autoSize) {
      this.autoSize.setRValue(autoSize);
   }

   /**
    * Get the auto size value of this object. A card ignores the stored one.
    */
   public boolean isAutoSize() {
      return !isCard() && "true".equals(autoSize.getRuntimeValue(true) + "");
   }

   /**
    * Set the auto size value of this object.
    */
   public void setAutoSizeValue(boolean autoSize) {
      this.autoSize.setDValue(autoSize + "");
   }

   /**
    * Get the auto size value of this object.
    */
   public boolean getAutoSizeValue() {
      return "true".equals(autoSize.getDValue());
   }

   /**
    * Set the auto size value of this object. If set, the text auto expends.
    */
   public void setScaleVertical(boolean scaleVertical) {
      this.scaleVertical.setRValue(scaleVertical);
   }

   /**
    * Get the auto size value of this object.
    */
   public boolean isScaleVertical() {
      return "true".equals(scaleVertical.getRuntimeValue(true) + "");
   }

   /**
    * Set the auto size value of this object.
    */
   public void setScaleVerticalValue(boolean scaleVertical) {
      this.scaleVertical.setDValue(scaleVertical + "");
   }

   /**
    * Get the auto size value of this object.
    */
   public boolean getScaleVerticalValue() {
      return "true".equals(scaleVertical.getDValue());
   }

   @Override
   public Point2D.Double getSizeScale(Point2D.Double scaleRatio) {
      return new Point2D.Double(scaleRatio.x, isScaleVertical() ? scaleRatio.y : 1.0);
   }

   /**
    * Check whether space should be treated as nbsp in html. Currently this is only used
    * for backward compatibility with 12.2. It may be exposed if such option is needed
    * in the future.
    */
   public boolean isKeepSpace() {
      return keepSpace;
   }

   public void setUrl(boolean url) {
      this.urlValue.setRValue(url);
   }

   // a card ignores the stored one
   public boolean isUrl() {
      return !isCard() && "true".equals(this.urlValue.getRValue() + "");
   }

   public void setUrlValue(boolean url) {
      this.urlValue.setDValue(url + "");
   }

   public boolean getUrlValue() {
      return "true".equals(urlValue.getDValue());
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

   /**
    * get display text for text element, it is parse parameter value of default/runtime value.
    */
   public String getDisplayText() {
      return this.displayText;
   }

   /**
    * set display text for text element, it is parse parameter value of default/runtime value.
    */
   public void setDisplayText(String text) {
      this.displayText = text;
   }

   /**
    * Check whether the text is a KPI card, whatever its mark.
    */
   public boolean isCard() {
      return kpiCard != null;
   }

   /**
    * Check whether the text has a shadow. A card shows none and keeps the stored value.
    */
   @Override
   public boolean isShadow() {
      return !isCard() && super.isShadow();
   }

   /**
    * Get the settings of a KPI card.
    * @return the settings, or null for a normal text.
    */
   public KpiCard getKpiCard() {
      return kpiCard;
   }

   /**
    * Set the settings of a KPI card.
    * @param card the settings, or null for a normal text, which has no card values either.
    */
   public void setKpiCard(KpiCard card) {
      kpiCard = card;

      if(card == null) {
         cardData = null;
      }
   }

   /**
    * Get the pieces of a KPI card.
    * @return the rich title, or null for a normal text.
    */
   @Override
   public RichTitle getRichTitle() {
      return isCard() ? richTitle : null;
   }

   @Override
   public void setRichTitle(RichTitle title) {
      richTitle = title;
   }

   /**
    * Get the pieces with the values scripts gave them, completed as the card shows them, and the
    * default font family of a piece replaced by the object's.
    */
   @Override
   public RichTitle getRuntimeRichTitle() {
      RichTitle rich = isCard() ? RichTitleAssemblyInfo.super.getRuntimeRichTitle() : null;

      if(rich == null) {
         return null;
      }

      RichTitle copy = rich.clone();
      KpiCardPieces.complete(copy, getRichTitleFormat(), getRunTranslator(), textParameters);

      if(cardData != null && cardData.targetTexts() != null) {
         for(TitleRun run : copy.getRuns()) {
            if(run instanceof TextRun text) {
               text.setShortTexts(cardData.targetTexts());
            }
         }
      }

      Font font = getFormat() == null ? null : getFormat().getFont();

      if(font == null || StyleFont.isDefaultFont(font)) {
         return copy;
      }

      for(TitleRun run : copy.getRuns()) {
         run.setFont(inFamily(run.getFont(), font));

         if(run.getHighlightGroup() != null) {
            for(RunHighlight rule : run.getHighlightGroup().getRules()) {
               rule.setFont(inFamily(rule.getFont(), font));
            }
         }
      }

      return copy;
   }

   /**
    * Get the pieces to draw. The muted, the good and the bad tone are darkened, or lightened,
    * until they can be read on what the card is drawn on; a colour the author chose stays.
    */
   @Override
   public RichTitle getDrawnRichTitle(boolean dark) {
      RichTitle rich = getRuntimeRichTitle();

      if(rich == null) {
         return null;
      }

      Color fill = getDrawnFill(dark);

      for(Tone tone : new Tone[] { Tone.MUTED, Tone.GOOD, Tone.BAD }) {
         Color ink = tone.ink(dark);
         Color readable = KpiCardBox.readable(ink, fill);

         if(!readable.equals(ink)) {
            KpiCardPieces.replaceTone(rich, tone, RunColor.fixed(readable));
         }
      }

      return rich;
   }

   /**
    * Set the page an output draws the card on, when it is not that of the card's dashboard.
    * @param page the opaque colour of the page, or null for the dashboard's.
    */
   public void setDrawnPage(Color page) {
      drawnPage = page;
   }

   // the opaque colour behind the pieces, over the page
   private Color getDrawnFill(boolean dark) {
      Color page = drawnPage == null ? getPage(dark) : drawnPage;
      Color fill = getCardBox(getCardSize(), dark).fill();
      return fill == null ? page : VSObjectChromeDefaults.flattenOver(fill, page);
   }

   private Color getPage(boolean dark) {
      Color page = VSObjectChromeDefaults.pageBackground(
         VizContext.of(dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT));
      VSCompositeFormat sheet =
         getViewsheet() == null ? null : getViewsheet().getVSAssemblyInfo().getFormat();

      if(sheet != null && sheet.getBackground() != null) {
         page = VSObjectChromeDefaults.flattenOver(sheet.getBackground(), page);
      }

      return page;
   }

   /**
    * Get the card as the script running on this thread sees it.
    */
   public TextVSAssemblyInfo scriptView() {
      TextVSAssemblyInfo view = clone(true);
      view.setRichTitle(richTitle == null ? null : richTitle.scriptTitle());
      return view;
   }

   /**
    * Get the sentence of a card with its pieces as the card shows them.
    */
   @Override
   public String getScriptSpokenTitle() {
      if(!isRichTitleActive()) {
         return RichTitleAssemblyInfo.super.getScriptSpokenTitle();
      }

      return scriptView().getSpokenTitle();
   }

   @Override
   public RunTranslator getRunTranslator() {
      return KpiCardPieces.withParameters(
         RichTitleAssemblyInfo.super.getRunTranslator(), textParameters);
   }

   /**
    * Set the values of the parameters inside a card's texts, as {@code {parameter.name}}.
    * @param vars the values, or null to show the texts as they are written.
    */
   public void setTextParameters(VariableTable vars) {
      textParameters = vars;
   }

   private static Font inFamily(Font font, Font object) {
      if(!StyleFont.isDefaultFont(font)) {
         return font;
      }

      StyleFont styled = (StyleFont) font;
      return new StyleFont(object.getName(), styled.getStyle(), styled.getSize(),
                           styled.getUnderlineStyle(), styled.getStrikelineStyle());
   }

   /**
    * Match the highlights for drawing. A card keeps the text's and draws none; a scheduled alert
    * asks {@link #isHighlighted}, which still answers for them.
    */
   @Override
   public void updateHighlight(VariableTable vars, Object querySandbox) {
      if(isCard()) {
         clearHighlight();
      }
      else {
         super.updateHighlight(vars, querySandbox);
      }
   }

   @Override
   public boolean isRichTitleHost() {
      return isCard();
   }

   @Override
   public ResolvedTitleCache getRichTitleCache() {
      synchronized(this) {
         if(richTitleCache == null) {
            richTitleCache = new ResolvedTitleCache();
         }

         return richTitleCache;
      }
   }

   /**
    * Get the format the pieces inherit from: the object's, with the number format that came with
    * the data when the object has none.
    */
   @Override
   public VSCompositeFormat getRichTitleFormat() {
      VSCompositeFormat format = getFormat();
      Format data = getDataFormat();

      if(data == null) {
         return format;
      }

      XFormatInfo info = new XFormatInfo(data);
      VSCompositeFormat shown = format.clone();
      shown.getUserDefinedFormat().setFormatValue(info.getFormat());
      shown.getUserDefinedFormat().setFormatExtentValue(info.getFormatSpec());
      return shown;
   }

   // the format of the data where the card shows it, else null
   private Format getDataFormat() {
      VSCompositeFormat format = getFormat();
      Format data = getDefaultFormat();
      // a date's format says nothing about a count of dates
      return format == null || format.getFormat() != null ||
         data instanceof DateFormat && getCardValue(KpiCardNames.VALUE) instanceof Number ?
         null : data;
   }

   /**
    * Get the locale a card writes its numbers in, the one the same text without a card has: the
    * viewer's, or that of a number format that came with the data.
    */
   @Override
   public Locale getRichTitleLocale() {
      if(!isCard()) {
         return null;
      }

      return getDataFormat() instanceof DecimalFormat data ?
         data.getDecimalFormatSymbols().getLocale() : getViewerLocale();
   }

   @Override
   public boolean isRichTitleValueWhole() {
      return isCard();
   }

   @Override
   public TrendPoints getTrendPoints() {
      return !isCard() || cardData == null ? TrendPoints.NONE :
         new TrendPoints(cardData.trend(), null);
   }

   @Override
   public Insets getRichTitleInsets() {
      KpiCardBox box = getCardBox();
      return box == null ? RichTitleAssemblyInfo.super.getRichTitleInsets() : box.contentInsets();
   }

   @Override
   public int getRichTitleLaneWidth(int objectWidth) {
      return Math.max(0, RichTitleAssemblyInfo.super.getRichTitleLaneWidth(objectWidth));
   }

   @Override
   public int getRichTitleMinHeight() {
      return 0;
   }

   /**
    * Get the height of the card, which its content never changes while it is drawn.
    */
   @Override
   public int getRichTitleSetHeight() {
      return measuring ? 0 : getCardSize().height;
   }

   /**
    * Get the opaque accent of a card.
    * @param dark true for the accent of the dark look.
    * @return the author's accent, else the first colour of the look's palette, or null for a
    * normal text.
    */
   @Override
   public Color getRichTitleAccent(boolean dark) {
      if(!isCard()) {
         return null;
      }

      return kpiCard.getAccent() != null ? kpiCard.getAccent() :
         VSChartPaletteDefaults.activePalette(
            VizContext.of(dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT))[0];
   }

   /**
    * Get the values of the card's last run.
    * @return the values, or null before the first run.
    */
   public KpiCardData getCardData() {
      return cardData;
   }

   public void setCardData(KpiCardData data) {
      cardData = data;
   }

   /**
    * Take the values of a card's last run and the pieces that show them, for a copy made before.
    */
   public void copyCardState(TextVSAssemblyInfo card) {
      cardData = card.cardData;
      richTitle = card.richTitle == null ? null : card.richTitle.clone();
      setDefaultFormat(card.getDefaultFormat());
   }

   /**
    * Get what {@code card.<name>} reads in the card's own expressions.
    * @return the value, or null when it is missing.
    */
   public Object getCardValue(String name) {
      Object value = readCardValue(name);
      // no number is a missing value
      return TitleRun.isEmptyValue(value) ? null : value;
   }

   private Object readCardValue(String name) {
      if(cardData != null) {
         return cardData.get(name);
      }

      if(KpiCardNames.VALUE.equals(name)) {
         BindingInfo binding = getBindingInfo();
         // not getValue(), which falls back to the static text
         Object value = binding == null || binding.isEmpty() ? null : super.getValue();
         return "".equals(value) ? null : value;
      }

      if(KpiCardNames.TARGET.equals(name) && isCard() && kpiCard.isTargetTyped()) {
         return ProgressRun.number(kpiCard.getTarget().getRuntimeValue(true));
      }

      return null;
   }

   /**
    * Get what {@code field['column']} reads in the card's own expressions.
    * @return the cell's value, or null when it is missing.
    */
   public Object getCardField(String column) {
      return cardData == null ? null : cardData.fields().get(column);
   }

   /**
    * Get the size the card is drawn at.
    */
   public Dimension getCardSize() {
      Dimension size = getLayoutSize();
      return size != null && size.width > 0 && size.height > 0 ? size : getPixelSize();
   }

   /**
    * Get the card's box at the size it is drawn at, in the look of its mark.
    * @return the box, or null for a normal text.
    */
   public KpiCardBox getCardBox() {
      return getCardBox(getCardSize(), getRichTitleContext().dark);
   }

   /**
    * Get the card's box, made from the present format on every call.
    * @param size the size to draw the card at.
    * @param dark true for the default accent and the tint strength of the dark look.
    * @return the box, or null for a normal text.
    */
   public KpiCardBox getCardBox(Dimension size, boolean dark) {
      return !isCard() ? null : KpiCardBox.of(
         kpiCard, size, getFormat(), getPadding(), getRichTitleAccent(dark), dark);
   }

   /**
    * Resolve the card's pieces at the size the card is drawn at.
    * @param dark true to resolve tones for a dark card.
    * @param export true to leave out the info symbols, as an export draws it.
    * @return the resolved title, or null unless the text is a modern marked card.
    */
   public ResolvedRichTitle resolveCardTitle(boolean dark, boolean export) {
      return resolveRichTitle(getRichTitleLaneWidth(getCardSize().width), dark, export);
   }

   /**
    * Get the height a card has unless its author set one. It depends on the settings, the fonts
    * and the width, never on the data: a piece that has no value now counts as if it had one.
    * @param width the width of the card.
    * @return the height, at least {@link KpiCard#DEFAULT_HEIGHT}, or this text's own height when
    * it is not a card.
    */
   public int getCardContentHeight(int width) {
      if(!isCard()) {
         return getPixelSize().height;
      }

      TextVSAssemblyInfo sample = clone(false);
      ResolvedRichTitle resolved = sample.resolveSample(width);
      return resolved == null ? KpiCard.DEFAULT_HEIGHT :
         Math.max(KpiCard.DEFAULT_HEIGHT, resolved.getLaneHeight());
   }

   // for a clone that is thrown away
   private ResolvedRichTitle resolveSample(int width) {
      measuring = true;
      cardData = KpiCardData.sample(kpiCard);

      if(getVizMark() == null) {
         setVizMark(VizMark.MODERN_LIGHT);
      }

      if(richTitle != null) {
         richTitle.resetRuntimeValues();

         for(TitleRun run : richTitle.getRuns()) {
            run.setHideWhenEmpty(false);
            run.fillSample();
         }
      }

      return resolveRichTitle(getRichTitleLaneWidth(width));
   }

   // input data
   private DynamicValue textValue;
   private String displayText = null; // string values after parse parameters
   private DynamicValue autoSize = new DynamicValue("false", XSchema.BOOLEAN);
   private DynamicValue scaleVertical = new DynamicValue("true", XSchema.BOOLEAN);
   private DynamicValue urlValue = new DynamicValue("false", XSchema.BOOLEAN);
   private boolean keepSpace = false;
   private String descriptionName;
   // both null for a normal text
   private KpiCard kpiCard;
   private RichTitle richTitle;
   // runtime only
   private transient KpiCardData cardData;
   private transient VariableTable textParameters;
   private transient Color drawnPage;
   private transient ResolvedTitleCache richTitleCache;
   // a clone that measures its content
   private transient boolean measuring;

   private static final Insets NO_PADDING = new Insets(0, 0, 0, 0);
   private static final Logger LOG = LoggerFactory.getLogger(TextVSAssemblyInfo.class);
}
