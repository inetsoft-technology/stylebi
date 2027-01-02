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
package inetsoft.uql.asset.sync;

import inetsoft.report.CellBinding;
import inetsoft.report.TableCellBinding;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.util.Tool;
import org.apache.commons.lang3.StringUtils;
import org.w3c.dom.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * AssetLMDependencyTransformer is a class to rename dependenies for ws/vs binding logic model
 *
 * @version 13.2
 * @author InetSoft Technology Corp
 */
public class AssetLMDependencyTransformer extends AssetDependencyTransformer {
   /**
    * Create a transformer to rename dependenies for the asset(ws/vs) binding model.
    */
   public AssetLMDependencyTransformer(AssetEntry asset) {
      super(asset);
   }

   protected void renameAssetEntry(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      Element pathNode = Tool.getChildNodeByTagName(elem, "path");

      if(info.isSource()) {
         replaceAssetAttr(pathNode, oname, nname);
         Element descriptionNode = Tool.getChildNodeByTagName(elem, "description");
         replaceAssetAttr(descriptionNode, oname, nname);
         Element propertiesNode = Tool.getChildNodeByTagName(elem, "properties");
         NodeList list = Tool.getChildNodesByTagName(propertiesNode, "property");

         for(int i = 0; i < list.getLength(); i++){
            Element prop = (Element) list.item(i);
            Element keyElem = Tool.getChildNodeByTagName(prop, "key");

            if(keyElem == null) {
               keyElem = Tool.getChildNodeByTagName(prop, "name");
            }

            String keyVal = Tool.getValue(keyElem);

            if(Tool.equals("source", keyVal)) {
               Element valElem = Tool.getChildNodeByTagName(prop, "value");
               replaceCDATANode(valElem, nname);
            }
            else if(Tool.equals("entry.paths", keyVal)) {
               Element valElem = Tool.getChildNodeByTagName(prop, "value");
               replaceAssetAttr(valElem, oname, nname);
            }
         }
      }
      else if(info.isDataSource()) {
         Element descriptionNode = Tool.getChildNodeByTagName(elem, "description");
         Element propertyNode = Tool.getChildNodeByTagName(elem, "properties");

         replaceDataSource(pathNode, oname, nname);
         replaceDataSource(descriptionNode, oname, nname);
         replacePropertyNode1(propertyNode, "entry.paths", oname, nname, false);
         replacePropertyNode1(propertyNode, "prefix", oname, nname, true);
      }
      else if(info.isDataSourceFolder()) {
         Element descriptionNode = Tool.getChildNodeByTagName(elem, "description");
         Element propertyNode = Tool.getChildNodeByTagName(elem, "properties");
         replaceDataSource(pathNode, oname, nname);
         replaceDataSource(descriptionNode, oname, nname);
         replacePropertyNode1(propertyNode, "entry.paths", oname, nname, false);
         replacePropertyNode1(propertyNode, "prefix", oname, nname, true);
      }
      else if(info.getType() == (RenameInfo.LOGIC_MODEL | RenameInfo.FOLDER)) {
         renameLMFolder(elem, oname, nname);
      }
   }

   @Override
   protected void renameWSSource(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isSource()) {
         Element pnode = Tool.getChildNodeByTagName(elem, "prefix");
         String opre = Tool.getValue(pnode);

         if(!Tool.equals(opre, info.getPrefix())) {
            return;
         }

         Element snode = Tool.getChildNodeByTagName(elem, "source");

         if(Tool.equals(oname, Tool.getValue(snode))) {
            replaceCDATANode(snode, nname);
         }
      }
      else if(info.isDataSource() || info.isDataSourceFolder()) {
         Element pnode = Tool.getChildNodeByTagName(elem, "prefix");
         String opre = Tool.getValue(pnode);

         // The prefix is a full data source path, match exactly.
         if(opre != null && opre.equals(oname)) {
            replaceCDATANode(pnode, nname);
         }
      }
      else if(info.getType() == (RenameInfo.LOGIC_MODEL | RenameInfo.FOLDER)) {
         renameLMFolder(elem, oname, nname);
      }
   }

   /**
    * Transform expression.
    * @param spliter  the spliter in entity and attribute.
    *                 ".": default, ws
    *                 ":": vs
    */
   @Override
   protected void renameExpressionRef(Element elem, RenameInfo info, String spliter) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         if(":".equals(spliter)) {
            oname = Tool.replace(oname, ".", ":");
            nname = Tool.replace(nname, ".", ":");
         }

         super.transformExpression(elem,
            new RenameInfo(oname, nname, info.getType(), info.getSource()));
      }
      else if(info.isEntity()) {
         oname = oname + spliter;
         nname = nname + spliter;

         super.transformExpression(elem,
            new RenameInfo(oname, nname, info.getType(), info.getSource()));
      }
   }

   @Override
   protected void renameVSColumn(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         String oname1 = replaceLast(oname, ".", ":");
         String nname1 = replaceLast(nname, ".", ":");

         super.renameVSColumn(elem, new RenameInfo(oname1, nname1, info.getType(),
            info.getSource()));
      }
      else if(info.isEntity()) {
         renamVSColumnEntity(elem, info);
      }
   }

   private String replaceLast(String str, String target, String replacement) {
      if(str == null) {
         return null;
      }

      int index = str.lastIndexOf(target);

      if(index < 0) {
         return str;
      }

      return str.substring(0, index) + str.substring(index).replace(target, replacement);
   }

   private void renamVSColumnEntity(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if("inetsoft.uql.erm.ExpressionRef".equals(Tool.getAttribute(elem, "class"))) {
         renameExpressionRef(elem, info, ":");
         return;
      }

      String oattr = Tool.getAttribute(elem, "attribute");

      if(oattr != null && oattr.startsWith(oname + ":")) {
         elem.setAttribute("attribute", oattr.replace(oname, nname));
      }

      String oname0 = oname + ":";
      String nname0 = nname + ":";
      // the child attribute of AliasDataRef, DateRangeRef and NumericRangeRef
      Element attrRef = Tool.getChildNodeByTagName(elem, "attribute");
      String attrVal = Tool.getValue(attrRef);

      if(attrVal != null && attrVal.startsWith(oname0)) {
         replaceCDATANode(attrRef, nname0 + attrVal.substring(oname0.length()));
      }

      Element view = Tool.getChildNodeByTagName(elem, "view");
      String val = Tool.getValue(view);

      if(val != null && val.startsWith(oname + ":")) {
         replaceCDATANode(view, val.replace(oname, nname));
      }

      Element refVal = Tool.getChildNodeByTagName(elem, "refValue");

      if(refVal != null) {
         String refValue = Tool.getValue(refVal);

         // fix VSAggregate
         if(refValue != null && refValue.startsWith(oname0)) {
            replaceChildValue(elem, "refValue", oname0, nname0, false);
            replaceChildValue(elem, "refRValue", oname0, nname0, false);
            replaceChildValue(elem, "view", oname0, nname0, false);
            replaceChildValue(elem, "fullName", oname0, nname0, false);
            replaceChildValue(elem, "oriFullName", oname0, nname0, false);
         }
      }

      Element secondaryVal = Tool.getChildNodeByTagName(elem, "secondaryValue");

      if(secondaryVal != null) {
         String secondValue = Tool.getValue(secondaryVal);

         // fix VSAggregate secondaryColumn
         if(secondValue != null && secondValue.startsWith(oname0)) {
            replaceChildValue(elem, "secondaryValue", oname0, nname0, false);
            replaceChildValue(elem, "secondaryRValue", oname0, nname0, false);
            replaceChildValue(elem, "fullName", oname0, nname0, false);
            replaceChildValue(elem, "oriFullName", oname0, nname0, false);
         }
      }

      Element groupVal = Tool.getChildNodeByTagName(elem, "groupValue");

      if(groupVal != null) {
         String groupValue = Tool.getValue(groupVal);

         // fix VSDimensionRef
         if(groupValue != null && groupValue.startsWith(oname0)) {
            replaceChildValue(elem, "groupValue", oname0, nname0, false);
            replaceChildValue(elem, "groupRValue", oname0, nname0, false);
            replaceChildValue(elem, "view", oname0, nname0, false);
         }
      }

      Element rankColVal = Tool.getChildNodeByTagName(elem, "rankingColValue");

      if(rankColVal != null) {
         String rankColValue = Tool.getValue(rankColVal);

         // fix VSDimensionRef
         if(rankColValue != null && rankColValue.indexOf(oname0) != -1) {
            replaceChildValue(elem, "rankingColValue", oname0, nname0, false);
            replaceChildValue(elem, "rankingColRValue", oname0, nname0, false);
         }
      }

      // fix sort by value, either Entity:attr or wrapped in an aggregate such as
      // Sum(Entity:attr). The attribute renames of a split save are written against the new
      // entity, so they only find this value if the entity rename moved it first.
      renameEntityInValue(elem, "sortByColValue", oname0, nname0);
      renameEntityInValue(elem, "sortByColRValue", oname0, nname0);
   }

   /**
    * Replaces the entity prefix of every Entity:attr in a child value, where the prefix starts
    * the value or follows an opening parenthesis or the ", " argument separator, so that another
    * entity whose name ends with the old one is left alone. An entity name may contain a space
    * (Order Details), so a space alone does not start a name.
    */
   private void renameEntityInValue(Element elem, String key, String oname0, String nname0) {
      Element child = Tool.getChildNodeByTagName(elem, key);
      String val = Tool.getValue(child);

      if(val == null || !val.contains(oname0)) {
         return;
      }

      StringBuilder buf = new StringBuilder();
      int start = 0;
      int idx;

      while((idx = val.indexOf(oname0, start)) >= 0) {
         char prev = idx == 0 ? 0 : val.charAt(idx - 1);
         // VSAggregateRef.getFullName() writes "(" or ", " before an argument
         boolean named = idx == 0 || prev == '(' ||
            prev == ' ' && idx >= 2 && val.charAt(idx - 2) == ',';
         buf.append(val, start, idx);
         buf.append(named ? nname0 : oname0);
         start = idx + oname0.length();
      }

      buf.append(val.substring(start));
      String nval = buf.toString();

      if(!nval.equals(val)) {
         replaceCDATANode(child, nval);
      }
   }

   /**
    * An entity rename also changes the default names of the freehand cells bound to the entity
    * (Cust:region is named Cust_region), so the group references of the other cells follow the
    * cells of their layout. The attribute renames of a split save are written against the new
    * entity, so they only find these references if the entity rename moved them first.
    */
   @Override
   protected void renameCellBindings(Element doc, RenameInfo info) {
      if(!info.isEntity()) {
         super.renameCellBindings(doc, info);
         return;
      }

      NodeList list = getChildNodes(doc, ".//cellBinding");
      List<String> onames = new ArrayList<>();

      for(int i = 0; i < list.getLength(); i++) {
         onames.add(getRuntimeCellName((Element) list.item(i)));
      }

      super.renameCellBindings(doc, info);

      // the runtime names of the cells of each layout, before and after the rename
      Map<Node, Map<String, Set<String>>> cellNames = new HashMap<>();
      Map<Node, Set<String>> keptNames = new HashMap<>();

      for(int i = 0; i < list.getLength(); i++) {
         Element binding = (Element) list.item(i);
         Node layout = getTableLayout(binding);
         String oname = onames.get(i);
         String nname = getRuntimeCellName(binding);

         if(oname != null && nname != null && !oname.equals(nname)) {
            cellNames.computeIfAbsent(layout, k -> new HashMap<>())
               .computeIfAbsent(oname, k -> new HashSet<>()).add(nname);
         }
         else if(nname != null) {
            keptNames.computeIfAbsent(layout, k -> new HashSet<>()).add(nname);
         }
      }

      for(int i = 0; i < list.getLength(); i++) {
         Element binding = (Element) list.item(i);
         Node layout = getTableLayout(binding);
         Map<String, Set<String>> names = cellNames.getOrDefault(layout, Map.of());
         Set<String> kept = keptNames.getOrDefault(layout, Set.of());

         for(String key : new String[] { "mergeRowGrp", "mergeColGrp", "rowGroup", "colGroup" }) {
            Element child = Tool.getChildNodeByTagName(binding, key);
            String val = Tool.getValue(child);
            Set<String> nnames = val == null ? null : names.get(val);

            // a name that is still the name of another cell, or that changed to two names,
            // is kept
            if(nnames != null && nnames.size() == 1 && !kept.contains(val)) {
               replaceCDATANode(child, nnames.iterator().next());
            }
         }
      }
   }

   /**
    * Get the layout of a freehand table that a cell belongs to.
    */
   private static Node getTableLayout(Element binding) {
      Node node = binding.getParentNode();

      while(node != null && !"tableLayout".equals(node.getNodeName())) {
         node = node.getParentNode();
      }

      return node == null ? binding.getOwnerDocument() : node;
   }

   /**
    * Get the name that the other cells use for a cell, see TableCellBinding.getRuntimeCellName().
    */
   private static String getRuntimeCellName(Element binding) {
      try {
         TableCellBinding cell = new TableCellBinding();
         cell.parseXML(binding);
         return cell.getRuntimeCellName();
      }
      catch(Exception e) {
         return null;
      }
   }

   @Override
   protected void renameCellBinding(Element binding, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         String oname1 = oname.replace(".", ":");
         String nname1 = nname.replace(".", ":");

         super.renameCellBinding(binding, new RenameInfo(oname1, nname1, info.getType(),
            info.getSource(), info.getTable()));
      }
      else if(info.isEntity() &&
         ("" + CellBinding.BIND_COLUMN).equals(Tool.getAttribute(binding, "type")))
      {
         renameCellValue(binding, info, name -> name.startsWith(oname + ":") ?
            nname + name.substring(oname.length()) : name);
      }
      else if(info.isEntity()) {
         Element valueNode = Tool.getChildNodeByTagName(binding, "value");
         String val = Tool.getValue(valueNode);

         // a formula reads the attributes as Entity:attribute from data[...] keys
         if(isFormulaCell(binding)) {
            renameCellFormula(binding, name -> name.startsWith(oname + ":") ?
               nname + name.substring(oname.length()) : name);
         }
         else if(val != null && val.startsWith(oname + ":")) {
            replaceCDATANode(valueNode, val.replace(oname + ":", nname + ":"));
         }

         Element formulaNode = Tool.getChildNodeByTagName(binding, "formula");
         String fval = Tool.getValue(formulaNode);

         // include formula value, not start with column name
         if(fval != null && fval.indexOf(oname + ":") != -1) {
            replaceCDATANode(formulaNode, fval.replace(oname + ":", nname + ":"));
         }
      }
   }

   @Override
   protected void renameTablePath(Element apath, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         String oname1 = oname.replace(".", ":");
         String nname1 = nname.replace(".", ":");

         super.renameTablePath(apath, new RenameInfo(oname1, nname1, info.getType(),
            info.getSource(), info.getTable()));
      }
      else if(info.isEntity()) {
         renameTablePath(apath, info, getColumnRename(info));
      }
   }

   @Override
   protected UnaryOperator<String> getColumnRename(RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(oname == null || nname == null) {
         return UnaryOperator.identity();
      }

      if(info.isEntity()) {
         return name -> name.startsWith(oname + ":") ?
            nname + name.substring(oname.length()) : name;
      }

      // a viewsheet has Entity:attribute for Entity.attribute
      return super.getColumnRename(new RenameInfo(replaceLast(oname, ".", ":"),
                                                  replaceLast(nname, ".", ":"), info.getType()));
   }

   @Override
   protected void renameVSTable(Element table, RenameInfo info) {
      renameVSColumns(table, info);
   }

   @Override
   protected void renameVSBinding(Element binding, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         // a binding names a model column entity:attribute, and an attribute may contain dots
         String entity = info.getTable();
         String oentity = info.getOldEntity() == null ? entity : info.getOldEntity();

         super.renameVSBinding(binding, new RenameInfo(toBindingName(oname, oentity),
            toBindingName(nname, entity), info.getType(), info.getSource()));
      }
      else if(info.isSource()) {
         super.renameVSBinding(binding, info);
      }
      else if(info.isEntity()) {
         Element col = Tool.getChildNodeByTagName(binding, "columnValue");
         String cval = Tool.getValue(col);

         if(cval != null && cval.startsWith(oname + ":")) {
            replaceCDATANode(col, cval.replace(oname, nname));
         }

         Element view = Tool.getChildNodeByTagName(binding, "view");
         String val = Tool.getValue(view);

         if(val != null && val.startsWith(oname + ":")) {
            replaceCDATANode(view, val.replace(oname, nname));
         }

         Element col2 = Tool.getChildNodeByTagName(binding, "column2Value");
         String val2 = Tool.getValue(col2);

         if(val2 != null && val2.startsWith(oname + ":")) {
            replaceCDATANode(col2, val2.replace(oname, nname));
         }
      }
   }

   // convert entity.attribute to entity:attribute
   private static String toBindingName(String name, String entity) {
      if(name == null || entity == null || !name.startsWith(entity + ".")) {
         return name;
      }

      return entity + ":" + name.substring(entity.length() + 1);
   }

   @Override
   protected void renameWSTable(Element table, RenameInfo info,
                                List<RenameInfo> causeRenameInfos, NodeList assemblies)
   {
      renameWSColumns(table, info, causeRenameInfos, assemblies, null);
   }

   @Override
   protected boolean renameWSColumn(Element elem, RenameInfo info) {
      boolean columnRenamed = false;
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         String entity = info.getTable();
         String oentity = info.getOldEntity();
         oentity = oentity == null ? entity : oentity;
         String oattribute = oname.substring(oentity.length() + 1);
         String nattribute = nname.substring(entity.length() + 1);

         if(Tool.equals(Tool.getAttribute(elem, "entity"), oentity) &&
            Tool.equals(Tool.getAttribute(elem, "attribute"), oattribute))
         {
            elem.setAttribute("attribute", nattribute);
            elem.setAttribute("entity", entity);
            columnRenamed = true;
         }

         Element view = Tool.getChildNodeByTagName(elem, "view");
         String val = Tool.getValue(view);

         if(val != null && Tool.equals(val, oname)) {
            replaceCDATANode(view, nname);
         }
      }
      else if(info.isTable()) {
         if(Tool.equals(Tool.getAttribute(elem, "entity"), oname)) {
            elem.setAttribute("entity", nname);
            columnRenamed = true;
         }

         Element view = Tool.getChildNodeByTagName(elem, "view");
         String val = Tool.getValue(view);

         if(val != null && val.contains(oname)) {
            replaceCDATANode(view, val.replace(oname, nname));
         }
      }

      return columnRenamed;
   }

   @Override
   protected void renameDependExpressionRef(NodeList assemblies, RenameInfo info,
                                            String assemblyName)
   {
      if(assemblies.getLength() < 1 || StringUtils.isEmpty(assemblyName) || !info.isColumn()) {
         return;
      }

      String oattribute = getWSColumnName(info, true);
      String nattribute = getWSColumnName(info, false);

      RenameInfo nInfo = new RenameInfo(assemblyName + SPLIT + oattribute,
         assemblyName + SPLIT + nattribute, RenameInfo.COLUMN);
      // ws expression can only using col. e.g. field['Total']
      RenameInfo nInfoOnlyColumnName = new RenameInfo(oattribute, nattribute, RenameInfo.COLUMN);

      for(int i = 0; i < assemblies.getLength(); i++) {
         Element assembly = (Element) assemblies.item(i);
         doRenameDependExpressionRef(assembly, assemblyName, nInfo, nInfoOnlyColumnName);
      }
   }

   /**
    * rename expression if matched.
    * e.g.
    * 1. field['Annual Summary.Total']
    * 2. field['Total']
    */
   private void doRenameDependExpressionRef(Element assembly, String entity,
                                            RenameInfo info, RenameInfo infoOnlyColumnName)
   {
      NodeList exps = getChildNodes(
         assembly, ".//dataRef[@class='inetsoft.uql.erm.ExpressionRef']");
      // compare the entity in Java, a name with an apostrophe breaks an XPath string literal
      NodeList refs = getChildNodes(assembly, ".//ColumnSelection//dataRef/dataRef[@entity]");
      List<Element> cols = new ArrayList<>();

      for(int i = 0; i < refs.getLength(); i++) {
         Element ref = (Element) refs.item(i);

         if(Tool.equals(ref.getAttribute("entity"), entity)) {
            cols.add(ref);
         }
      }

      for(int i = 0; i < exps.getLength(); i++) {
         Element exp = (Element) exps.item(i);
         renameExpressionRef(exp, info, SPLIT);

         if(matchOnlyColumnExp(cols, info)) {
            renameExpressionRef(exp, infoOnlyColumnName, SPLIT);
         }
      }
   }

   private boolean matchOnlyColumnExp(List<Element> cols, RenameInfo info) {
      String oattribute = getWSColumnName(info, true);
      String nattribute = getWSColumnName(info, false);
      String attribute;

      for(Element col : cols) {
         attribute = Tool.getAttribute(col, "attribute");

         // maybe has renamed.
         if(Objects.equals(attribute, oattribute) || Objects.equals(attribute, nattribute)) {
            return true;
         }
      }

      return false;
   }

   @Override
   protected String getWSColumnName(RenameInfo info, boolean old) {
      String columnName = old ? info.getOldName() : info.getNewName();

      if(StringUtils.isEmpty(columnName)) {
         return columnName;
      }

      if(info.isLogicalModel()) {
         String entity = old ? info.getOldEntity() : info.getTable();
         entity = entity == null && old ? info.getTable() : entity;

         if(entity != null) {
            return columnName.substring(entity.length() + 1);
         }
      }

      int index = columnName.indexOf(".");

      if(index < 0) {
         return columnName;
      }

      return columnName.substring(index + 1);
   }

   @Override
   protected void renameSelectionMeasureValue(Element assembly, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         String oname1 = oname.replace(".", ":");
         String nname1 = nname.replace(".", ":");

         super.renameSelectionMeasureValue(assembly,
            new RenameInfo(oname1, nname1, info.getType(), info.getSource()));
      }
      else if(info.isEntity()) {
         NodeList measures = getChildNodes(assembly, "./assemblyInfo/measure");

         for(int i = 0; i < measures.getLength(); i++) {
            Element measure = (Element) measures.item(i);
            String cval = Tool.getValue(measure);

            if(cval != null && cval.startsWith(oname + ":")) {
               replaceCDATANode(measure, cval.replace(oname, nname));
            }
         }

         NodeList measureValues = getChildNodes(assembly, "./assemblyInfo/measureValue");

         for(int i = 0; i < measureValues.getLength(); i++) {
            Element measureValue = (Element) measureValues.item(i);
            String cval = Tool.getValue(measureValue);

            if(cval != null && cval.startsWith(oname + ":")) {
               replaceCDATANode(measureValue, cval.replace(oname, nname));
            }
         }
      }
   }

   @Override
   protected boolean isSameWSSource(Element elem, RenameInfo info) {
      // For rename column and entity, should check source is the same or not. Others no need.
      if(!info.isColumn() && !info.isEntity()) {
         return true;
      }

      if("inetsoft.uql.asset.DefaultVariableAssembly".equals(elem.getAttribute("class"))) {
         NodeList tlist = getChildNodes(elem, "./variable/tableAssembly");

         if(tlist.getLength() == 0) {
            return false;
         }

         Element telem = (Element) tlist.item(0);
         String tableAssembly = Tool.getValue(telem);

         if(StringUtils.isEmpty(tableAssembly)) {
            return false;
         }

         Node parent = elem.getParentNode().getParentNode();
         NodeList tableInfoList = getChildNodes((Element) parent, "./oneAssembly/assembly/assemblyInfo");

         for(int i = 0; i < tableInfoList.getLength(); i++) {
            Element tableInfo = (Element) tableInfoList.item(0);
            Element nameElem = Tool.getChildNodeByTagName(tableInfo, "name");

            if(Tool.equals(tableAssembly, Tool.getValue(nameElem))) {
               NodeList list = getChildNodes((Element) tableInfo, "./source/sourceInfo");

               for(int j = 0; j < list.getLength(); j++) {
                  Element sourceElem = (Element) list.item(0);

                  if(isSameSource0(sourceElem, info)) {
                     return true;
                  }
               }
            }
         }

         return false;
      }

      NodeList list = getChildNodes(elem, "./assemblyInfo/source/sourceInfo | ./attachedAssembly/source/sourceInfo");

      if(list != null && list.getLength() > 0) {
         Element sourceElem = (Element) list.item(0);

         if(isSameSource0(sourceElem, info)) {
            return true;
         }
      }

      NodeList list1 = getChildNodes(elem, ".//mirrorAssembly");

      if(list1 != null && list1.getLength() > 0) {
         Element mirror = (Element)list1.item(0);
         String src = Tool.getAttribute(mirror, "source");

         if(Tool.equals(src, info.getSource())) {
            return true;
         }
      }

      return false;
   }

   private boolean isSameSource0(Element sourceElem, RenameInfo info) {
      Element preElem = Tool.getChildNodeByTagName(sourceElem, "prefix");
      Element srcElem = Tool.getChildNodeByTagName(sourceElem, "source");

      if(Tool.equals(Tool.getValue(preElem), info.getPrefix()) &&
         Tool.equals(Tool.getValue(srcElem), info.getSource()))
      {
         return true;
      }

      return false;
   }

   protected boolean isSameSource(Element elem, RenameInfo info) {
      // For rename column and entity, should check source is the same or not. Others no need.
      if(!info.isColumn() && !info.isEntity()) {
         return true;
      }

      NodeList list = getChildNodes(elem, "./bindingAttr/filter[@class='SourceAttr']");

      if(list == null || list.getLength() == 0) {
         return false;
      }

      Element sourceElem = (Element) list.item(0);
      String source = Tool.getAttribute(sourceElem, "source");
      String prefix = Tool.getAttribute(sourceElem, "prefix");

      return Tool.equals(source, info.getSource()) && Tool.equals(prefix, info.getPrefix());
   }

   /**
    * Normalize folder name representation. Root folder can be represented as
    * null, "/" or "" - this method normalizes all to null.
    */
   private String normalizeFolder(String folder) {
      if(folder == null || "/".equals(folder) || "".equals(folder)) {
         return null;
      }

      return folder;
   }

   private void renameLMFolder(Element elem, String oname, String nname) {
      // Normalize root folder representation: null, "/" and "" all represent root
      oname = normalizeFolder(oname);
      nname = normalizeFolder(nname);

      Element pathNode = Tool.getChildNodeByTagName(elem, "path");
      Element descriptionNode = Tool.getChildNodeByTagName(elem, "description");
      Element entryPathPropNode = null;
      NodeList propNodeList = getChildNodes(elem, "./properties/property");
      String prefix = null;
      String source = null;

      for(int i = 0; i < propNodeList.getLength(); i++){
         Element prop = (Element) propNodeList.item(i);
         Element keyElem = Tool.getChildNodeByTagName(prop, "key");
         Element valueElem = Tool.getChildNodeByTagName(prop, "value");
         String key = Tool.getValue(keyElem);
         String value = Tool.getValue(valueElem);

         if("prefix".equals(key)) {
            prefix = value;
         }
         else if("source".equals(key)) {
            source = value;
         }
         else if("entry.paths".equals(key)) {
            entryPathPropNode = valueElem;
         }
         else if("folder".equals(key) && value != null) {
            renameFolderProperty(valueElem, value, oname, nname);
         }
         else if("folder_description".equals(key) && value != null) {
            renameFolderProperty(valueElem, value, oname, nname);
         }
         else if("__query_folder__".equals(key) && value != null) {
            renameFolderProperty(valueElem, value, oname, nname);
         }
      }

      doRenameLMFolder(pathNode, prefix, source, oname, nname, "/", false);
      doRenameLMFolder(descriptionNode, prefix, source, oname, nname, "/", true);
      doRenameLMFolder(entryPathPropNode, prefix, source, oname, nname, "^_^", false);
   }

   /**
    * Rename folder property value, handling moves to/from root folder.
    * @param valueElem the element containing the folder value
    * @param value the current value
    * @param oname old folder name (null if moving from root)
    * @param nname new folder name (null if moving to root)
    */
   private void renameFolderProperty(Element valueElem, String value, String oname, String nname) {
      if(oname != null && nname != null) {
         // Folder to folder: simple replacement
         replaceCDATANode(valueElem, value.replace(oname, nname));
      }
      else if(oname != null && nname == null) {
         // Folder to root: remove the old folder name from the value
         String newValue = value.replace(oname + "/", "");
         newValue = newValue.replace("/" + oname, "");
         newValue = newValue.replace(oname, "");
         replaceCDATANode(valueElem, newValue);
      }
      else if(oname == null && nname != null) {
         // Root to folder: root is represented as "/" or "" in property values
         if("/".equals(value) || "".equals(value)) {
            replaceCDATANode(valueElem, nname);
         }
      }
      // Both null: no change needed
   }

   private void doRenameLMFolder(Element node, String prefix, String suffix, String oname,
                                 String nname, String separator, boolean description)
   {
      if(node != null && Tool.getValue(node) != null && prefix != null && suffix != null) {
         String path = Tool.getValue(node);
         String oldPath;
         String newPath;

         if(oname != null && nname != null) {
            // Folder to folder
            oldPath = prefix + separator + oname + separator + suffix;
            newPath = prefix + separator + nname + separator + suffix;
         }
         else if(oname != null && nname == null) {
            // Folder to root: remove folder from path
            oldPath = prefix + separator + oname + separator + suffix;
            newPath = prefix + separator + suffix;
         }
         else if(oname == null && nname != null) {
            // Root to folder: add folder to path
            oldPath = prefix + separator + suffix;
            newPath = prefix + separator + nname + separator + suffix;
         }
         else {
            // Both null: no change
            return;
         }

         if(description) {
            oldPath = "Data Source/" + oldPath;
            newPath = "Data Source/" + newPath;
         }

         if(path.equals(oldPath)) {
            replaceCDATANode(node, newPath);
         }
      }
   }

   public static final String SPLIT = ".";
}