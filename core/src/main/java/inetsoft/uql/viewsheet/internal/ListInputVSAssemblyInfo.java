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
import inetsoft.report.TableDataPath;
import inetsoft.uql.Condition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.Color;
import java.awt.Insets;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * ListInputVSAssemblyInfo, the assembly info of a list input assembly.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public abstract class ListInputVSAssemblyInfo extends InputVSAssemblyInfo
   implements ListBindableVSAssemblyInfo, ListValueInfo
{
   /**
    * Constructor.
    */
   public ListInputVSAssemblyInfo() {
      super();
      this.stype = ListInputVSAssembly.NONE_SOURCE;

      values = new String[0];
      labels = new String[0];
   }

   /**
    * Get the list data.
    * @return the list data of this assembly info.
    */
   @Override
   public ListData getListData() {
      return data;
   }

   /**
    * Set the list data to this assembly info.
    * @param data the specified list data.
    */
   @Override
   public void setListData(ListData data) {
      this.data = data;
   }

   /**
    * Get the runtime list data.
    * @return the list data of this assembly info.
    */
   public ListData getRListData() {
      return rdata;
   }

   /**
    * Set the runtime list data to this assembly info.
    * @param rdata the runtime list data.
    */
   public void setRListData(ListData rdata) {
      this.rdata = rdata;
   }

   /**
    * Drop the runtime (data derived) item list: values, labels, formats and, unless this is a
    * form input whose runtime list data cannot be rebuilt from the cached data, the runtime
    * list data. The list is rebuilt by the sandbox from the data source on the next reset, so
    * snapshots that are always followed by a reset (undo/redo checkpoints) need not hold it.
    * The arrays are replaced, never emptied in place, since a shallow clone shares them with
    * the live assembly.
    */
   public void clearRuntimeList() {
      values = new Object[0];
      labels = new String[0];
      formats = new VSCompositeFormat[0];

      if(!form) {
         rdata = null;
      }
   }

   /**
    * Get the source type.
    * @return the source type of this assembly info.
    */
   @Override
   public int getSourceType() {
      return stype;
   }

   /**
    * Set the source type to this assembly info.
    * @param stype the specified source type.
    */
   @Override
   public void setSourceType(int stype) {
      this.stype = stype;
   }

   /**
    * Check if is sort by value
    */
   public boolean isSortByValue() {
      return sortByValue;
   }

   /**
    * Set sort by value
    */
   public void setSortByValue(boolean sortByValue) {
      this.sortByValue = sortByValue;
   }

   /**
    * Set the run time sort type.
    * @param type the sort type, one of the following: XConstants.SORT_ASC,
    * XConstants.SORT_DESC, XConstants.SORT_NONE.
    */
   public void setSortType(int type) {
      sortTypeValue.setRValue(type);
   }

   /**
    * Get the run time sort type.
    * @return the sort type of this assembly info.
    */
   public int getSortType() {
      return sortTypeValue.getIntValue(false, XConstants.SORT_ASC);
   }

   /**
    * Get the design time sort type.
    * @return the sort type of this assembly info.
    */
   public int getSortTypeValue() {
      return sortTypeValue.getIntValue(true, XConstants.SORT_ASC);
   }

   /**
    * Set the design time sort type.
    * @param type the sort type, one of the following: XConstants.SORT_ASC,
    * XConstants.SORT_DESC, XConstants.SORT_NONE.
    */
   public void setSortTypeValue(int type) {
      sortTypeValue.setDValue(type + "");
   }

   /**
    * Set the checkbox/radiobutton height.
    */
   public void setCellHeight(int h) {
      this.cellHeight = h;
   }

   /**
    * The option row height to draw: the tier row for a marked type that takes one, while its
    * author has not set the row and it is stored at the legacy height; the stored row otherwise.
    */
   public int getCellHeight() {
      if(!takesDensityRow() || userCellHeight || cellHeight != AssetUtil.defh ||
         getVizMark() == null)
      {
         return cellHeight;
      }

      return VSDensityDefaults.cellHeight(VizContext.of(this));
   }

   /**
    * The stored option row height.
    */
   public int getCellHeightValue() {
      return cellHeight;
   }

   /**
    * Whether the author set the option row height.
    */
   public boolean isUserCellHeight() {
      return userCellHeight;
   }

   public void setUserCellHeight(boolean userCellHeight) {
      this.userCellHeight = userCellHeight;
   }

   /**
    * Whether this type's option row follows density. Overridden by the titled option lists.
    */
   protected boolean takesDensityRow() {
      return false;
   }

   /**
    * Get the run time embedded data top or bottom.
    */
   public boolean isEmbeddedDataDown() {
      return edataDownValue.getBooleanValue(false, false);
   }

   /**
    * Set the run time embedded data top or bottom.
    */
   public void setEmbeddedDataDown(boolean edataDown) {
      edataDownValue.setRValue(edataDown);
   }

   /**
    * Get the design time embedded data top or bottom.
    */
   public boolean isEmbeddedDataDownValue() {
      return edataDownValue.getBooleanValue(true, false);
   }

   /**
    * Set the design time embedded data top or bottom.
    */
   public void setEmbeddedDataDownValue(boolean edataDown) {
      edataDownValue.setDValue(edataDown + "");
   }

   public void setSelectFirstItem(boolean value) {
      selectFirstItem.setRValue(value);
   }

   public boolean isSelectFirstItem() {
      return selectFirstItem.getBooleanValue(false, false);
   }

   public void setSelectFirstItemValue(boolean value) {
      selectFirstItem.setDValue(value + "");
   }

   public boolean getSelectFirstItemValue() {
      return selectFirstItem.getBooleanValue(true, false);
   }

   public String getDefaultValue() {
      return defaultValue;
   }

   public void setDefaultValue(String defaultValue) {
      this.defaultValue = defaultValue;
   }

   /**
    * Get the binding info.
    * @return the binding info of this assembly info.
    */
   @Override
   public BindingInfo getBindingInfo() {
      return binding;
   }

   /**
    * Get the list binding info.
    * @return the list binding info of this assembly info.
    */
   @Override
   public ListBindingInfo getListBindingInfo() {
      return binding;
   }

   /**
    * Set the list binding info to this assembly info.
    * @param binding the specified list binding info.
    */
   @Override
   public void setListBindingInfo(ListBindingInfo binding) {
      this.binding = binding;
   }

   /**
    * Get the values of this assembly info.
    * @return the values of this assembly info.
    */
   public Object[] getValues() {
      return values;
   }

   /**
    * Set the values of this assembly info.
    * @param values the values of this assembly info.
    */
   public void setValues(Object[] values) {
      this.values = values == null ? new Object[0] : values;

      for(int i = 0; i < this.values.length; i++) {
         this.values[i] = getInputData(getDataType(), values[i]);

         if(getDataType().equals("boolean") && this.values[i] == null){
            this.values[i] = "";
         }
      }
   }

   /**
    * Get the labels of this assembly info.
    * @return the labels of this assembly info.
    */
   public String[] getLabels() {
      return labels;
   }

   /**
    * Set the labels of this assembly info.
    * @param labels the labels of this assembly info.
    */
   public void setLabels(String[] labels) {
      this.labels = labels == null ? new String[0] : labels;
   }

   /**
    * Get the viewsheet formats.
    * @return the viewsheet formats.
    */
   public VSCompositeFormat[] getFormats() {
      return formats;
   }

   /**
    * Set the viewsheet formats.
    * @param formats the specified viewsheet formats.
    */
   public void setFormats(VSCompositeFormat[] formats) {
      this.formats = formats == null ? new VSCompositeFormat[0] : formats;
   }

   /**
    * Get the data type.
    * @return the data type of this list data.
    */
   @Override
   public String getDataType() {
      ListBindingInfo info = getListBindingInfo();
      String dtype = null;

      // The property dialog keeps the query binding after the user turns the query off, so a
      // stored binding only counts while the list actually reads from it.
      boolean bindingUsed = stype == ListInputVSAssembly.BOUND_SOURCE ||
         stype == ListInputVSAssembly.MERGE_SOURCE;

      if(bindingUsed && info != null && !info.isEmpty()) {
         dtype = info.getDataType();
      }

      // use this.data directly without getListData(), otherwise there
      // is an infinite recursion
      //ListData data = getListData();

      if(dtype == null && data != null && !data.isEmpty()) {
         dtype = data.getDataType();
      }

      if(dtype == null) {
         dtype = super.getDataType();
      }

      dtype = dtype == null ? XSchema.STRING : dtype;

      return dtype;
   }

   /**
    * Bug 19601 need to get embedded data type explicitly
    * Get the embedded data type.
    * @return the data type of this list data.
    */
   public String getEmbeddedDataType() {
      String dtype = XSchema.STRING;

      // use this.data directly without getListData(), otherwise there
      // is an infinite recursion
      //ListData data = getListData();

      if(XSchema.STRING.equals(dtype) && data != null && !data.isEmpty()) {
         dtype = data.getDataType();
      }

      if(XSchema.STRING.equals(dtype)) {
         dtype = super.getDataType();
      }

      return dtype;
   }

   /**
    * Write attributes.
    * @param writer the specified writer.
    */
   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);

      writer.print(" sourceType=\"" + stype + "\"");
      writer.print(" cellHeight=\"" + cellHeight + "\"");

      if(userCellHeight) {
         writer.print(" userCellHeight=\"true\"");
      }

      writer.print(" form=\"" + form + "\"");
      writer.print(" sortType=\"" + getSortType() + "\"");
      writer.print(" sortTypeValue=\"" + sortTypeValue.getDValue() + "\"");
      writer.print(" edataDown=\"" + isEmbeddedDataDown() + "\"");
      writer.print(" edataDownValue=\"" + edataDownValue.getDValue() + "\"");
      writer.print(" selectFirstItem=\"" + selectFirstItem.getDValue() + "\"");
   }

   /**
    * Parse attributes.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseAttributes(Element elem) {
      super.parseAttributes(elem);

      this.stype = Integer.parseInt(Tool.getAttribute(elem, "sourceType"));
      this.form = "true".equals(Tool.getAttribute(elem, "form"));
      sortTypeValue.setDValue(
         VSUtil.getAttributeStr(elem, "sortType", XConstants.SORT_ASC + ""));
      edataDownValue.setDValue(
         VSUtil.getAttributeStr(elem, "edataDown", "false"));
      selectFirstItem.setDValue(VSUtil.getAttributeStr(elem, "selectFirstItem", "false"));

      String str = Tool.getAttribute(elem, "cellHeight");

      if(str != null) {
         this.cellHeight = Integer.parseInt(str);
      }

      userCellHeight = "true".equals(Tool.getAttribute(elem, "userCellHeight"));
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(data != null) {
         data.setDataType(getEmbeddedDataType());
         data.writeXML(writer);
      }

      if(binding != null) {
         binding.writeXML(writer);
      }

      // the runtime list is rebuilt by the sandbox, so a state snapshot may omit it
      final boolean writeList = !SKIP_RUNTIME_LIST.get();

      if(writeList && values != null && values.length > 0) {
         writer.print("<values>");

         for(int i = 0; i < values.length; i++) {
            String str = getMillisString(values[i], getDataType());

            if(str == null) {
               str = Tool.getDataString(values[i], getDataType());
            }

            writer.print("<value" + Tool.cdataDataAttr(str) + ">");
            writer.print("<![CDATA[" + Tool.cdataData(str) + "]]>");
            writer.print("</value>");
         }

         writer.println("</values>");
      }

      if(writeList && labels != null && labels.length > 0) {
         writer.print("<labels>");

         for(int i = 0; i < labels.length; i++) {
            writer.print("<label>");
            writer.print("<![CDATA[" + Tool.cdataText(Tool.localize(labels[i])) + "]]>");
            writer.print("</label>");
         }

         writer.println("</labels>");
      }

      if(writeList && formats != null && formats.length > 0) {
         // the items usually share one format object, so write each distinct format once
         // and the index of its format for each item (-1 for no format)
         Map<VSCompositeFormat, Integer> distinct = new IdentityHashMap<>();
         StringBuilder indexes = new StringBuilder();
         boolean nullSlot = false;
         writer.print("<formats count=\"" + formats.length + "\">");

         for(int i = 0; i < formats.length; i++) {
            Integer index = -1;

            if(formats[i] == null) {
               nullSlot = true;
            }
            else {
               index = distinct.get(formats[i]);

               if(index == null) {
                  index = distinct.size();
                  distinct.put(formats[i], index);
                  formats[i].writeXML(writer);
               }
            }

            indexes.append(i == 0 ? "" : ",").append(index);
         }

         // all items share one format, no index list is needed
         if(distinct.size() != 1 || nullSlot) {
            writer.print("<formatIndexes>" + indexes + "</formatIndexes>");
         }

         writer.println("</formats>");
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

      Element dnode = Tool.getChildNodeByTagName(elem, "listData");

      if(dnode != null) {
         data = new ListData();
         data.parseXML(dnode);
      }

      Element bnode = Tool.getChildNodeByTagName(elem, "bindingInfo");

      if(bnode != null) {
         binding = new ListBindingInfo();
         binding.parseXML(bnode);
      }

      Element valuesNode = Tool.getChildNodeByTagName(elem, "values");

      if(valuesNode != null) {
         NodeList valuesList = Tool.getChildNodesByTagName(valuesNode, "value");

         if(valuesList != null && valuesList.getLength() > 0) {
            values = new Object[valuesList.getLength()];

            for(int i = 0; i < valuesList.getLength(); i++) {
               // a date saved before #77605 may have a Buddhist or Japanese year
               values[i] = getPersistentData(getDataType(),
                  Tool.getCDATAData(valuesList.item(i)), false);
            }
         }
      }

      Element labelsNode = Tool.getChildNodeByTagName(elem, "labels");

      if(labelsNode != null) {
         NodeList labelsList = Tool.getChildNodesByTagName(labelsNode, "label");

         if(labelsList != null && labelsList.getLength() > 0) {
            labels = new String[labelsList.getLength()];

            for(int i = 0; i < labelsList.getLength(); i++) {
               labels[i] = Tool.getValue(labelsList.item(i));
            }
         }
      }

      Element formatsNode = Tool.getChildNodeByTagName(elem, "formats");

      if(formatsNode != null) {
         NodeList formatsList =
            Tool.getChildNodesByTagName(formatsNode, "VSCompositeFormat");

         String count = Tool.getAttribute(formatsNode, "count");

         if(count != null) {
            formats = parseFormats(formatsNode, formatsList, Integer.parseInt(count));
         }
         // an asset saved before #82541 has one format per item
         else if(formatsList != null && formatsList.getLength() > 0) {
             formats = new VSCompositeFormat[formatsList.getLength()];

            for(int i = 0; i < formatsList.getLength(); i++) {
               formats[i] = new VSCompositeFormat();
               formats[i].parseXML((Element) formatsList.item(i));
            }
         }
      }
   }

   /**
    * Parse the item formats written as distinct formats plus a format index per item.
    * Items with the same index share one format object, as they do at runtime.
    */
   private static VSCompositeFormat[] parseFormats(Element formatsNode, NodeList formatsList,
                                                   int count)
      throws Exception
   {
      VSCompositeFormat[] distinct =
         new VSCompositeFormat[formatsList == null ? 0 : formatsList.getLength()];

      for(int i = 0; i < distinct.length; i++) {
         distinct[i] = new VSCompositeFormat();
         distinct[i].parseXML((Element) formatsList.item(i));
      }

      VSCompositeFormat[] result = new VSCompositeFormat[count];
      Element indexesNode = Tool.getChildNodeByTagName(formatsNode, "formatIndexes");

      // no index list: every item has the one format
      if(indexesNode == null) {
         Arrays.fill(result, distinct.length > 0 ? distinct[0] : null);
         return result;
      }

      String[] indexes = Tool.getValue(indexesNode).split(",");

      for(int i = 0; i < count && i < indexes.length; i++) {
         int index = Integer.parseInt(indexes[i].trim());
         result[i] = index >= 0 && index < distinct.length ? distinct[index] : null;
      }

      return result;
   }

   /**
    * Reset runtime values.
    */
   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      sortTypeValue.setRValue(null);
      edataDownValue.setRValue(null);
      selectFirstItem.setRValue(null);
   }

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   @Override
   public ListInputVSAssemblyInfo clone(boolean shallow) {
      try {
         ListInputVSAssemblyInfo info = (ListInputVSAssemblyInfo) super.clone(shallow);

         if(!shallow) {
            if(binding != null) {
               info.binding = (ListBindingInfo) binding.clone();
            }

            if(data != null) {
               info.data = (ListData) data.clone();
            }

            if(rdata != null) {
               info.rdata = (ListData) rdata.clone();
            }

            info.sortTypeValue = (DynamicValue2) sortTypeValue.clone();
            info.edataDownValue = (DynamicValue2) edataDownValue.clone();
            info.selectFirstItem = (DynamicValue2) selectFirstItem.clone();
         }

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone ListInputVSAssemblyInfo", ex);
      }

      return null;
   }

   /**
    * Copy the assembly info.
    * @param info the specified viewsheet assembly info.
    * @return the hint to reset view, data or worksheet data.
    */
   @Override
   public int copyInfo(VSAssemblyInfo info) {
      int hint = VSAssembly.NONE_CHANGED;

      TableDataPath path1 = new TableDataPath(-1, TableDataPath.OBJECT);
      TableDataPath path2 = new TableDataPath(-1, TableDataPath.DETAIL);

      hint = hint | checkFormatChange(path1, info);
      hint = hint | checkFormatChange(path2, info);

      if(isEmbeddedDataDown()) {
         hint = hint | VSAssembly.INPUT_DATA_CHANGED;
      }

      return hint | super.copyInfo(info);
   }

   /**
    * Check if the format of the labels are changed.
    */
   private int checkFormatChange(TableDataPath path, VSAssemblyInfo info) {
      VSCompositeFormat fmt1 = getFormatInfo().getFormat(path);
      VSCompositeFormat fmt2 = info.getFormatInfo().getFormat(path);

      // need to repopulate labels if format changed
      if(fmt1 == null && fmt2 != null && fmt2.getFormat() != null ||
         fmt2 == null && fmt1 != null && fmt1.getFormat() != null ||
         fmt1 != null && fmt2 != null &&
         (!Tool.equals(fmt1.getFormat(), fmt2.getFormat()) ||
          !Tool.equals(fmt1.getFormatExtent(), fmt2.getFormatExtent())))
      {
         return VSAssembly.INPUT_DATA_CHANGED;
      }

      return 0;
   }

   /**
    * Copy the input data part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return new hint.
    */
   @Override
   protected int copyInputDataInfo(VSAssemblyInfo info, int hint) {
      hint = super.copyInputDataInfo(info, hint);
      ListInputVSAssemblyInfo linfo = (ListInputVSAssemblyInfo) info;

      if(stype != linfo.stype) {
         stype = linfo.stype;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
         hint |= VSAssembly.BINDING_CHANGED;
      }

      if(!Tool.equals(data, linfo.data)) {
         data = linfo.data;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      if(!Tool.equals(rdata, linfo.rdata)) {
         rdata = linfo.rdata;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      if(!Tool.equals(binding, linfo.binding)) {
         binding = linfo.binding;
         fireBindingEvent();
         hint |= VSAssembly.INPUT_DATA_CHANGED;
         hint |= VSAssembly.BINDING_CHANGED;
      }

      if(form != linfo.form) {
         form = linfo.form;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      // DynamicValue.equals compares only the design value, so also compare the runtime
      // value, which scripts set through setSortType/setEdataDown
      if(!Tool.equals(sortTypeValue, linfo.sortTypeValue) ||
         getSortType() != linfo.getSortType())
      {
         sortTypeValue = linfo.sortTypeValue;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      if(!Tool.equals(edataDownValue, linfo.edataDownValue) ||
         isEmbeddedDataDown() != linfo.isEmbeddedDataDown())
      {
         edataDownValue = linfo.edataDownValue;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      if(!Tool.equals(selectFirstItem, linfo.selectFirstItem) ||
         isSelectFirstItem() != linfo.isSelectFirstItem())
      {
         selectFirstItem = linfo.selectFirstItem;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      if(!Tool.equals(getDefaultValue(),linfo.getDefaultValue())) {
         setDefaultValue(linfo.getDefaultValue());
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      return hint;
   }

   @Override
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = super.copyViewInfo(info, deep);
      ListInputVSAssemblyInfo cinfo = (ListInputVSAssemblyInfo) info;

      if(cellHeight != cinfo.cellHeight) {
         cellHeight = cinfo.cellHeight;
         result = true;
      }

      if(userCellHeight != cinfo.userCellHeight) {
         userCellHeight = cinfo.userCellHeight;
         result = true;
      }

      return result;
   }

   @Override
   protected void seedColors(VizContext ctx) {
      int row = cellHeight;
      super.seedColors(ctx);
      cellHeight = row;
   }

   @Override
   protected void replaceItemFormats(UnaryOperator<VSCompositeFormat> replacement) {
      // a new array, as the clone of this info shares it with the original
      if(formats != null) {
         formats = Arrays.stream(formats).map(replacement).toArray(VSCompositeFormat[]::new);
      }
   }

   /**
    * The modern title lane for an input widget: unfilled, with a bottom rule. Deliberately not an
    * override and not called from here - ComboBoxVSAssemblyInfo also extends this class and is not
    * a titled card, so each type that wants the lane calls this from its own seedChromeDefaults.
    *
    * The legacy branch nulls the rule colour rather than restoring one, and leaves the background
    * undefined rather than defined-null, because that is what a gate-off creation writes: these
    * titles have never carried a rule or a fill.
    */
   /**
    * The dark ink for an input widget's item labels. They paint from the DETAIL composite, whose
    * foreground is VSFormat's own "0" - black, and unreadable on a dark card. Only dark moves:
    * light and legacy keep the black they have always had, so the legacy branch restores it rather
    * than clearing it. Not called from here, for the same reason as seedInputTitleLane.
    */
   protected final void seedInputValueInk(VizContext ctx) {
      VSCompositeFormat cellFormat =
         getFormatInfo().getFormat(new TableDataPath(-1, TableDataPath.DETAIL));

      if(cellFormat != null) {
         VSFormat def = cellFormat.getDefaultFormat();
         def.setForegroundValue(
            ctx.dark ? VSObjectChromeDefaults.darkForegroundValue() : BLACK_VALUE, ctx.dark);
         // getForeground() falls back to the fg field when the value yields nothing
         def.setForeground(null, false);
      }
   }

   protected final void seedInputTitleLane(VizContext ctx) {
      VSCompositeFormat titleFormat = getFormatInfo().getFormat(TITLEPATH);

      if(titleFormat == null) {
         return;
      }

      VSFormat def = titleFormat.getDefaultFormat();
      // Modern vertically centers the title text instead of the base VSFormat's H_LEFT|V_TOP
      // fallback, which leaves visible dead space once the row is sized to match the form-input
      // control height (density seed). Legacy writes that same H_LEFT|V_TOP explicitly, matching
      // every other line below: this runs on every restore (VizModernizeUtil.reseedAfterRestore),
      // not only at creation, so an unconditional write here would silently re-modernize an
      // unmarked legacy title's stored format on every reload.
      def.setAlignmentValue(ctx.modern
         ? (StyleConstants.H_LEFT | StyleConstants.V_CENTER)
         : (StyleConstants.H_LEFT | StyleConstants.V_TOP));
      def.setBordersValue(ctx.modern
         ? VSTitleChromeDefaults.titleRuleBorders() : new Insets(0, 0, 0, 0));
      // form-input titles sit on the page, so they keep the object border colour
      Color rule = VSObjectChromeDefaults.objectBorderColor(ctx);
      def.setBorderColorsValue(ctx.modern ? new BorderColors(rule, rule, rule, rule) : null);
      def.setForegroundValue(ctx.modern ? VSTitleChromeDefaults.titleForegroundValue(ctx) : null);
      // getForeground() falls back to the fg field when fgval yields nothing, so the legacy branch
      // has to null both or a runtime foreground survives the clear
      def.setForeground(null);
      // defined on the modern branch so the object background cannot copy down through
      // getFormat(TITLEPATH, false); left undefined on the legacy branch, as a gate-off creation has it
      def.setBackgroundValue(null, ctx.modern);
   }

   /**
    * Check if the dynamic value of the format should be processed.
    */
   @Override
   protected boolean isProcessFormat(TableDataPath path) {
      // the cell format is normally processed on a per cell level, but needs
      // to be processed for design-time update
      return true;
   }

   /**
    * Get the text label corresponding to the selected object.
    */
   @Override
   public String getSelectedLabel() {
      return findLabel(getSelectedObject(), new BitSet(1));
   }

   /**
    * Get the text labels corresponding to the selected objects.
    */
   @Override
   public String[] getSelectedLabels() {
      Object[] objs = getSelectedObjects();
      BitSet indexs = new BitSet(objs.length);

      if(objs != null) {
         String[] labels = new String[objs.length];

         for(int i = 0; i < labels.length; i++) {
            labels[i] = findLabel(objs[i], indexs);
         }

         return labels;
      }

      return new String[0];
   }

   /**
    * Find the label for the object.
    */
   private String findLabel(Object obj, BitSet indexs) {
      if(labels == null || values == null) {
         return null;
      }

      // exact match first so that items with the same text but different values (e.g.
      // timestamps differing only by the milliseconds) keep their own label (Bug #83267)
      for(int i = 0; i < values.length; i++) {
         if(Tool.equals(values[i], obj) && !indexs.get(i)) {
            indexs.set(i);
            return labels[i];
         }
      }

      for(int i = 0; i < values.length; i++) {
         if(isSelectedObjectEqual(values[i], obj) && !indexs.get(i)) {
            indexs.set(i);
            return labels[i];
         }
      }

      return null;
   }

   /**
    * Get the selected object of this assembly, to be overriden by
    * single input assemblies.
    */
   @Override
   public Object getSelectedObject() {
      return null;
   }

   /**
    * Get the selected objects of this assembly, to be overriden by
    * composite input assemblies.
    */
   @Override
   public Object[] getSelectedObjects() {
      Object obj = getSelectedObject();
      return (obj == null) ? new Object[0] : new Object[] {obj};
   }

   /**
    * Set the selected objects.
    */
   @Override
   public int setSelectedObjects(Object[] val) {
      return setSelectedObject((val.length == 0) ? null : val[0]);
   }

   /**
    * Check if it is form.
    */
   public boolean isForm() {
      return form;
   }

   /**
    * Set if it is form
    */
   public void setForm(boolean form) {
      this.form = form;
   }

   /**
    * Clear the selected objects.
    */
   public abstract void clearSelectedObjects();

   /**
    * Validate the selected object.
    */
   public abstract void validate();

   /**
    * Find the index of the value that matches the selected object. An exact match is preferred
    * over the text match so that values that have the same text but are not equal (e.g.
    * timestamps that differ only by the milliseconds) are not collapsed into the first one.
    *
    * @param selected the selected object.
    * @param values   the candidate values.
    * @param convert  converts a candidate value before the comparison, null for none.
    *
    * @return the index of the matching value, or -1 if none matches.
    */
   protected int findSelectedIndex(Object selected, Object[] values,
                                   java.util.function.UnaryOperator<Object> convert)
   {
      // a large number is compared exactly first. Tool.equals compares a Double and a
      // BigDecimal as doubles, so a Double 2^53 would take the first item that only rounds to
      // it (9007199254740991.5) instead of the item 9007199254740992 (bug #85402)
      for(int i = 0; i < values.length; i++) {
         if(isSameLargeNumber(selected, convert == null ? values[i] : convert.apply(values[i]))) {
            return i;
         }
      }

      for(int i = 0; i < values.length; i++) {
         if(selected != null && Tool.equals(selected, convert == null ? values[i] :
            convert.apply(values[i])))
         {
            return i;
         }
      }

      for(int i = 0; i < values.length; i++) {
         if(isSelectedObjectEqual(selected, convert == null ? values[i] :
            convert.apply(values[i])))
         {
            return i;
         }
      }

      return -1;
   }

   /**
    * Check if two numbers with 16 or more integer digits have exactly the same value.
    */
   private static boolean isSameLargeNumber(Object obj, Object obj2) {
      BigDecimal dec = toLargeDecimal(obj);
      BigDecimal dec2 = dec == null ? null : toLargeDecimal(obj2);
      return dec2 != null && dec.compareTo(dec2) == 0;
   }

   private static BigDecimal toLargeDecimal(Object obj) {
      BigDecimal dec = null;

      if(obj instanceof BigDecimal) {
         dec = (BigDecimal) obj;
      }
      else if(obj instanceof BigInteger) {
         dec = new BigDecimal((BigInteger) obj);
      }
      else if(obj instanceof Long) {
         dec = BigDecimal.valueOf((Long) obj);
      }
      else if((obj instanceof Double || obj instanceof Float) &&
         Double.isFinite(((Number) obj).doubleValue()))
      {
         dec = new BigDecimal(((Number) obj).doubleValue());
      }

      // fewer than 16 integer digits is always exact as a double
      return dec == null || dec.precision() - dec.scale() < 16 ? null : dec;
   }

   /**
    * Check if the selected object is the default value. A timestamp with milliseconds only
    * matches a default value that carries the same milliseconds.
    */
   protected boolean isDefaultValueEqual(Object selected, String defaultValue) {
      if(selected instanceof java.sql.Timestamp && defaultValue != null &&
         ((java.sql.Timestamp) selected).getTime() % 1000 != 0)
      {
         return Tool.equals(selected, getInputData(Tool.TIME_INSTANT, defaultValue));
      }

      return isSelectedObjectEqual(selected, defaultValue);
   }

   /**
    * Get a typed value from the string sent by the client. A time instant string with
    * milliseconds ("yyyy-MM-dd HH:mm:ss.SSS") keeps the milliseconds, which the default time
    * instant parsing drops. Everything else is handled by {@link Tool#getData(String, Object)}.
    */
   public static Object getInputData(String type, Object val) {
      if(Tool.TIME_INSTANT.equals(type) && val instanceof String &&
         TIMESTAMP_MILLIS_PATTERN.matcher((String) val).matches())
      {
         try {
            return new java.sql.Timestamp(
               Tool.createGregorianDateFormat("yyyy-MM-dd HH:mm:ss.SSS").parse((String) val)
                  .getTime());
         }
         catch(java.text.ParseException ignore) {
            // fall back to the default parsing
         }
      }

      // bug #82378: a whole number a double cannot tell from its neighbour stays exact
      Object big = getBigDoubleData(type, val);
      return big != null ? big : Tool.getData(type, val);
   }

   /**
    * Get the exact value of a number that a Double would merge with its neighbour, for a double
    * typed list: a whole number whose magnitude is at least 2^53 (so that the items 2^53 and
    * 2^53 + 1 are not rounded to the same Double), or a fraction with 16 or more integer digits
    * that a double does not hold, e.g. 9007199254740991.5 (bug #85402).
    *
    * @return the exact BigDecimal, or null if the regular conversion applies.
    */
   public static Object getBigDoubleData(String type, Object val) {
      if(!XSchema.DOUBLE.equals(type) || val == null) {
         return null;
      }

      BigDecimal dec = null;

      try {
         if(val instanceof String) {
            String str = ((String) val).trim();
            Object parsed = str.isEmpty() ? null : Condition.parseDoubleValue(str);
            dec = parsed instanceof BigDecimal ? (BigDecimal) parsed : null;
         }
         else if(val instanceof BigDecimal) {
            dec = (BigDecimal) val;
         }
         else if(val instanceof BigInteger) {
            dec = new BigDecimal((BigInteger) val);
         }
         else if(val instanceof Long) {
            dec = BigDecimal.valueOf((Long) val);
         }
      }
      catch(NumberFormatException ex) {
         return null;
      }

      if(dec == null) {
         return null;
      }

      boolean exact = dec.stripTrailingZeros().scale() > 0 ?
         SelectionSet.isExactLargeIntegral(dec) : dec.abs().compareTo(UNSAFE_LIMIT) >= 0;

      return exact ? dec : null;
   }

   protected boolean isSelectedObjectEqual(Object selectedObject, Object value) {
      if(Tool.equals(selectedObject, value)) {
         return true;
      }

      // both shouldn't be null at this point so if one is then return false
      if(selectedObject == null || value == null) {
         return false;
      }

      String selStr = selectedObject.getClass().isArray() ? Tool.arrayToString(selectedObject) :
         Tool.toString(selectedObject);
      String valStr = value.getClass().isArray() ? Tool.arrayToString(value) :
         Tool.toString(value);
      return Tool.equals(selStr, valStr);
   }

   private static final BigDecimal UNSAFE_LIMIT = new BigDecimal("9007199254740992");

   // input data
   private int stype;
   private boolean sortByValue = false;
   private DynamicValue2 sortTypeValue =
      new DynamicValue2(XConstants.SORT_ASC + "", XSchema.INTEGER);
   private DynamicValue2 edataDownValue =
      new DynamicValue2("false", XSchema.BOOLEAN);
   private DynamicValue2 selectFirstItem = new DynamicValue2("false", XSchema.BOOLEAN);
   private ListData data;
   private ListBindingInfo binding;
   private boolean form = false;
   private int cellHeight = AssetUtil.defh;
   private boolean userCellHeight = false;
   // runtime
   private ListData rdata;
   private String defaultValue;
   private Object[] values;
   private String[] labels;
   private VSCompositeFormat[] formats;
   // what VSFormat's own constructor seeds a foreground with, so restoring it is what reproduces a
   // gate-off creation - the value is not absent there, it is black
   private static final String BLACK_VALUE = "0";
   private static final Logger LOG =
      LoggerFactory.getLogger(ListInputVSAssemblyInfo.class);

   /**
    * Set on the writing thread while a runtime sheet state snapshot is serialized, so that
    * {@link #writeContents(PrintWriter)} omits the runtime values/labels/formats, which can hold
    * every distinct value of a bound column. Saving the asset never sets it.
    */
   private static final ThreadLocal<Boolean> SKIP_RUNTIME_LIST =
      ThreadLocal.withInitial(() -> Boolean.FALSE);

   /**
    * Run a state serialization with the runtime item list of list inputs omitted. The flag is
    * restored afterwards, also when the action throws.
    */
   public static <T> T skipRuntimeList(Supplier<T> action) {
      final boolean old = SKIP_RUNTIME_LIST.get();
      SKIP_RUNTIME_LIST.set(Boolean.TRUE);

      try {
         return action.get();
      }
      finally {
         if(old) {
            SKIP_RUNTIME_LIST.set(Boolean.TRUE);
         }
         else {
            SKIP_RUNTIME_LIST.remove();
         }
      }
   }
}
