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

import inetsoft.report.Hyperlink;
import inetsoft.report.internal.Util;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.util.XNamedGroupInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonExpressions;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.RunColor;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesKey;
import inetsoft.uql.viewsheet.internal.richtitle.TitleFooter;
import inetsoft.util.Tool;
import inetsoft.util.XMLTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;


/**
 * AssetWSDependencyTransformer is a class to rename dependenies for ws/vs binding worksheet
 *
 * @version 13.2
 * @author InetSoft Technology Corp
 */
public class AssetWSDependencyTransformer extends AssetHyperlinkDependencyTransformer {
   /**
    * Create a transformer to rename dependenies for the asset(ws/vs) binding worksheet.
    */
   public AssetWSDependencyTransformer(AssetEntry asset) {
      super(asset);
   }

   protected void renameAssetEntry(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      Element pathNode = Tool.getChildNodeByTagName(elem, "path");
      Element userNode = Tool.getChildNodeByTagName(elem, "user");
      String scope = elem.getAttribute("scope");

      if(info.isSource()) {
         String val = Tool.getValue(pathNode);
         String user = Tool.getValue(userNode);
         AssetEntry oentry = AssetEntry.createAssetEntry(oname);
         AssetEntry nentry = AssetEntry.createAssetEntry(nname);

         if(oentry == null || nentry == null) {
            return;
         }

         String opath = oentry.getPath();
         String npath = nentry.getPath();
         String oldUser = oentry.getUser() == null ? null : oentry.getUser().convertToKey();

         //if importing from older version, raw user does not contain organization
         if(user != null && !user.contains(IdentityID.KEY_DELIMITER) && oldUser != null && oldUser.contains(IdentityID.KEY_DELIMITER)) {
            oldUser = IdentityID.getIdentityIDFromKey(oldUser).getName();
         }

         if(Tool.equals(val, opath) && Tool.equals(user, oldUser) &&
            Tool.equals(scope, oentry.getScope() + ""))
         {
            replaceChildValue(elem, "path", opath, npath, true);
            replaceChildValue(elem, "description", oentry.getDescription(), nentry.getDescription(),
               false);
            replacePropertyNode0(elem, "localStr", oentry.getName(), nentry.getName(), true);
            replacePropertyNode0(elem, "_description_", oentry.getDescription(),
               nentry.getDescription(), false);
            syncScope(elem, oentry, nentry);
         }
      }
      else if(info.isDataSource()) {
      }
      else if(info.isDataSourceFolder()) {
      }
      else if(info.isFolder()) {
         replaceChildValue(elem, "path", oname, nname, false);
         replaceChildValue(elem, "description", oname, nname, false);
         replacePropertyNode0(elem, "_description_", oname, nname, false);
      }
   }

   private void syncScope(Element elem, AssetEntry oentry, AssetEntry nentry) {
      if(oentry.getScope() == nentry.getScope()) {
         return;
      }

      replaceAttribute(elem, "scope", oentry.getScope() + "",
         nentry.getScope() + "", true);

      if(oentry.getScope() == AssetRepository.GLOBAL_SCOPE) {
         Element node = Tool.getChildNodeByTagName(elem, "user");

         if(node == null) {
            node = elem.getOwnerDocument().createElement("user");
            Node cdata = elem.getOwnerDocument().createCDATASection(nentry.getUser().convertToKey());
            elem.appendChild(node);
            node.appendChild(cdata);
         }
         else {
            replaceCDATANode(node, nentry.getUser().convertToKey());
         }
      }
      else if(oentry.getScope() == AssetRepository.USER_SCOPE) {
         Element node = Tool.getChildNodeByTagName(elem, "user");

         if(node != null) {
            IdentityID user = nentry.getUser();
            replaceCDATANode(node, user != null ? user.convertToKey() : null);
         }
      }
   }

   @Override
   protected void renameVSTable(Element doc, RenameInfo info) {
      renameCalcSource(doc, info);
      renameAggrSource(doc, info);
      renameSourceInfos(doc, info);
      renameSelectionTables(doc, info);
      renameVSBindingInfos(doc, info);
      renameVSCalcTableCellAssetNamedGroup(doc, info);

      if(info.isTable() || info.isColumn()) {
         NodeList titles = getChildNodes(
            doc, ".//assemblyInfo/titleInfo/richTitle | .//assemblyInfo/" + TitleFooter.TAG);

         for(int i = 0; i < titles.getLength(); i++) {
            renameRichTitle((Element) titles.item(i), info, false);
         }

         NodeList cards = getChildNodes(doc, ".//assemblyInfo/" + KpiCard.TAG);

         for(int i = 0; i < cards.getLength(); i++) {
            renameCardScripts((Element) cards.item(i), info, false);
         }
      }
   }

   // rewrites the = expressions of a card's settings and pieces, and the thresholds of its rules
   private void renameCardScripts(Element card, RenameInfo info, boolean own) {
      Element root = (Element) card.getParentNode();
      renameCardScripts(root, CARD_SCRIPTS, true, info, own);
      renameCardScripts(root, CARD_THRESHOLDS, false, info, own);
   }

   private void renameCardScripts(Element root, String path, boolean formula, RenameInfo info,
                                  boolean own)
   {
      NodeList nodes = getChildNodes(root, path);

      for(int i = 0; i < nodes.getLength(); i++) {
         Element node = (Element) nodes.item(i);
         String text = Tool.getValue(node);

         if(text == null || formula && !text.startsWith("=")) {
            continue;
         }

         String script = formula ? text.substring(1) : text;
         String nscript = renameCardScript(script, info, own);

         if(nscript != null && !nscript.equals(script)) {
            replaceCDATANode(node, formula ? "=" + nscript : nscript);
         }
      }
   }

   /**
    * Renames in an expression of a card, where card and field are the card's own objects.
    * @param own true if the renamed column is one of the card's row.
    */
   private static String renameCardScript(String script, RenameInfo info, boolean own) {
      return KpiCardNames.keepNames(script, text -> CardFieldRenamer.rename(
         text, own ? info.getOldName() : null, info.getNewName(),
         text0 -> Util.renameScriptRefDepended(info.getOldName(), info.getNewName(), text0)));
   }

   // rewrites the = expressions of a rich title or a footer, and its series keys and compared
   // measures when asked
   private void renameRichTitle(Element richTitle, RenameInfo info, boolean series) {
      Element chart = (Element) richTitle.getParentNode();

      // a footer is a child of the chart, a title of the chart's title info
      if(!TitleFooter.TAG.equals(richTitle.getTagName())) {
         chart = (Element) chart.getParentNode();
      }

      String name = Tool.getChildValueByTagName(chart, "name");

      for(String path : RICH_TITLE_SCRIPTS) {
         NodeList nodes = getChildNodes(richTitle, path);

         for(int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            String text = Tool.getValue(node);

            if(text == null || !text.startsWith("=")) {
               continue;
            }

            String script = text.substring(1);
            // a function of the object may have the name of a column
            String nscript = DateComparisonExpressions.keepCalls(
               script, text0 -> Util.renameScriptRefDepended(
                  info.getOldName(), info.getNewName(), text0));
            nscript = nscript == null ? script : nscript;

            if(series) {
               nscript = DateComparisonExpressions.renameColumn(
                  nscript, name, info.getOldName(), info.getNewName());
            }

            if(nscript != null && !nscript.equals(script)) {
               replaceCDATANode(node, "=" + nscript);
            }
         }
      }

      if(series) {
         NodeList nodes = getChildNodes(richTitle, ".//*[@fg]");

         for(int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            RunColor color = RunColor.parse(Tool.getAttribute(node, "fg"));
            SeriesKey key = color == null ? null : color.getSeries();
            SeriesKey nkey = key == null ? null :
               key.renameColumn(info.getOldName(), info.getNewName());

            if(nkey != null && nkey != key) {
               node.setAttribute("fg", RunColor.series(nkey).toAttribute());
            }
         }
      }
   }

   @Override
   protected void renameVSCalcTableCellAssetNamedGroup(Element doc, RenameInfo info) {
      if(!isSameWSSource(doc, info)) {
         return;
      }

      NodeList childNodes = getChildNodes(doc, ".//layoutRegion/region/cell/cellBinding");

      if(childNodes == null) {
         return;
      }

      for(int i = 0; i < childNodes.getLength(); i++) {
         Element item = (Element) childNodes.item(i);

         if(item == null) {
            continue;
         }

         Element namedGroupEle = getChildNode(item, "./groupSort/namedgroups");

         if(namedGroupEle == null) {
            continue;
         }

         String type = Tool.getAttribute(namedGroupEle, "type");

         if(!(XNamedGroupInfo.ASSET_NAMEDGROUP_INFO_REF + "").equals(type)) {
            continue;
         }

         String source = Tool.getAttribute(namedGroupEle, "source");

         if(!Tool.equals(source, info.getSource())) {
            continue;
         }

         Element childNode = getChildNode(namedGroupEle, "name");

         if(Tool.equals(Tool.getValue(childNode), info.getOldName())) {
            replaceCDATANode(childNode, info.getNewName());
         }
      }
   }

   protected void renameVSColumns(Element assembly, RenameInfo info, boolean isAllAggs,
                                  boolean isBookMark)
   {
      super.renameVSColumns(assembly, info, isAllAggs, isBookMark);

      if(info.isTable() || info.isColumn()) {
         // a freehand table is read from the info in its state
         NodeList titles = getChildNodes(assembly, "./assemblyInfo/titleInfo/richTitle |" +
            "./state_calctable/assemblyInfo/titleInfo/richTitle | ./assemblyInfo/" +
            TitleFooter.TAG);
         boolean series = info.isColumn() &&
            DependencyTool.isSameVSSource(assembly, info, isAllAggs);

         for(int i = 0; i < titles.getLength(); i++) {
            renameRichTitle((Element) titles.item(i), info, series);
         }

         Element card = getChildNode(assembly, "./assemblyInfo/" + KpiCard.TAG);

         if(card != null) {
            renameCardScripts(card, info, series);
         }
      }
   }

   @Override
   protected void renameWSSources(Element doc, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      NodeList list = getChildNodes(doc, "//assemblies/oneAssembly/mirrorAssembly |" +
         "//assemblies/oneAssembly/assembly/assemblyInfo/mirrorAssembly/mirrorAssembly");

      for(int i = 0; i < list.getLength(); i++) {
         Element mirror = (Element) list.item(i);

         if(info.isSource()) {
            if(Tool.equals(oname, Tool.getAttribute(mirror, "source"))) {
               replaceAttribute(mirror, "source", oname, nname, true);
               replaceAttribute(mirror, "description", oname, nname, true);
               replaceChildValue(mirror, "assetDependency", oname, nname, true);
            }
         }
         else if(info.isFolder()) {
            replaceAttribute(mirror, "description", oname, nname, false);
            replaceAttribute(mirror, "source", oname, nname, false);
            replaceChildValue(mirror, "assetDependency", oname, nname, false);
         }
      }
   }

   @Override
   protected void renameWSSource(Element doc, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      NodeList list = getChildNodes(doc, ".//mirrorAssembly");

      for(int i = 0; i < list.getLength(); i++) {
         Element mirror = (Element) list.item(i);

         if(info.isSource()) {
            replaceAttribute(mirror, "source", oname, nname, true);
            replaceChildValue(mirror, "assetDependency", oname, nname, true);
         }
         else if(info.isFolder()) {
            replaceAttribute(mirror, "description", oname, nname, false);
            replaceAttribute(mirror, "source", oname, nname, false);
            replaceChildValue(mirror, "assetDependency", oname, nname, false);
         }
      }
   }

   @Override
   protected boolean isSourceColumn(RenameInfo info, String name) {
      List<RenameInfo> columns = renames.stream()
         .filter(rename -> rename.isColumn() &&
            Tool.equals(rename.getSource(), info.getSource()) &&
            Tool.equals(rename.getTable(), info.getTable()))
         .toList();

      // the stored worksheet has the new names already
      if(columns.stream().anyMatch(rename -> name.equals(rename.getOldName()))) {
         return true;
      }

      if(columns.stream().anyMatch(rename -> name.equals(rename.getNewName()))) {
         return false;
      }

      return tableColumns.computeIfAbsent(Arrays.asList(info.getSource(), info.getTable()),
                                          key -> getTableColumns(info))
         .getAttribute(name) != null;
   }

   private static ColumnSelection getTableColumns(RenameInfo info) {
      try {
         AssetEntry entry = AssetEntry.createAssetEntry(info.getSource());

         if(entry != null && info.getTable() != null &&
            AssetUtil.getAssetRepository(false).getSheet(
               entry, null, false, AssetContent.ALL) instanceof Worksheet ws &&
            ws.getAssembly(info.getTable()) instanceof TableAssembly table)
         {
            return table.getColumnSelection(true);
         }
      }
      catch(Exception e) {
         LOG.debug("Failed to read the columns of {} in {}", info.getTable(), info.getSource(), e);
      }

      return new ColumnSelection();
   }

   @Override
   protected boolean renameWSColumn(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      String attr = Tool.getAttribute(elem, "attribute");

      if(Tool.equals(oname, attr)) {
         replaceAttribute(elem, "attribute", oname, nname, true);
         replaceChildValue(elem, "view", oname, nname, false);

         return true;
      }

      return false;
   }

   @Override
   protected void renameExpressionRef(Element elem, RenameInfo info, String spliter) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isColumn()) {
         super.transformExpression(elem,
                 new RenameInfo(oname, nname, info.getType(), info.getSource()));
      }
   }

   @Override
   protected boolean renameAutoDrill(Element doc, RenameInfo rinfo) {
      boolean autoDrillChanged = false;
      NodeList list = getChildNodes(doc, ".//XDrillInfo/drillPath");

      for(int i = 0; i < list.getLength(); i++) {
         Element elem = (Element) list.item(i);

         String oname = rinfo.getOldName();
         String nname = rinfo.getNewName();

         if(rinfo.isViewsheet() && (Hyperlink.VIEWSHEET_LINK + "")
            .equals(Tool.getAttribute(elem, "linkType")))
         {
            autoDrillChanged |= replaceAttribute(elem, "link", oname, nname, true);
         }

         if(rinfo.isWorksheet() && !rinfo.isTable()) {
            AssetEntry oentry = AssetEntry.createAssetEntry(oname);
            AssetEntry nentry = AssetEntry.createAssetEntry(nname);
            NodeList assets = getChildNodes(elem, "./subquery/worksheetEntry/assetEntry");

            for(int j = 0; j < assets.getLength(); j++) {
               Element assetElem = (Element) assets.item(j);
               Element path = Tool.getChildNodeByTagName(assetElem, "path");
               Element user = Tool.getChildNodeByTagName(assetElem, "user");
               String pathVal = Tool.getValue(path);

               if(!rinfo.isColumn() && Tool.equals(pathVal, oentry.getPath())) {
                  XMLTool.replaceValue(path, nentry.getPath());
                  assetElem.setAttribute("scope", String.valueOf(nentry.getScope()));

                  if(nentry.getUser() != null) {
                     String userKey = nentry.getUser().convertToKey();

                     if(user != null) {
                        XMLTool.replaceValue(user, userKey);
                     }
                     else {
                        Document document = assetElem.getOwnerDocument();
                        Element userElem = document.createElement("user");
                        XMLTool.addCDATAValue(userElem, userKey);
                        assetElem.appendChild(userElem);
                     }
                  }
                  else if(user != null) {
                     assetElem.removeChild(user);
                  }

                  autoDrillChanged = true;
               }
            }
         }

         NodeList fieldNodes = getChildNodes(elem, "./parameterField");

         if(fieldNodes == null || fieldNodes.getLength() == 0 && !rinfo .isColumn()) {
            return autoDrillChanged;
         }

         for(int j = 0; j < fieldNodes.getLength(); j++) {
            Element fieldNode = (Element) fieldNodes.item(j);
            String field = Tool.getAttribute(fieldNode, "field");

            if(Tool.equals(oname, field)) {
               autoDrillChanged |= replaceAttribute(fieldNode, "field", oname, nname, true);
            }
         }
      }

      return autoDrillChanged;
   }

   /**
    * The owner of a script decides how it is renamed, so that all copies of it stay the same. The
    * script of a freehand table and of a selection in a container is stored twice, and onLoad was
    * never renamed. Only the certain references in them are changed.
    */
   @Override
   protected void renameScripts(Element doc, RenameInfo info, boolean renamed) {
      NodeList inits = getChildNodes(doc, INIT_SCRIPT);
      NodeList loads = getChildNodes(doc, LOAD_SCRIPT);
      NodeList scripts = getChildNodes(doc, ASSEMBLY_SCRIPTS);
      NodeList states = getChildNodes(doc, STATE_SCRIPTS);

      if(scriptNames == null) {
         scriptNames = getScriptNames(doc);
      }

      Set<String> contained = getValues(doc, CONTAINED_NAMES);
      // the result of a query may be read in another script than it is assigned in
      boolean query = Stream.of(inits, loads, scripts, states).anyMatch(this::containsQuery);
      // the loose rename may hit a column of the base with the same name, so a dashboard that
      // reads the worksheet only in other scripts than onInit and onLoad gets the strict one
      boolean loose = query && (readsWorksheet(inits, info) || readsWorksheet(loads, info));

      for(int i = 0; i < inits.getLength(); i++) {
         renameScript((Element) inits.item(i), info, renamed, loose);
      }

      for(int i = 0; i < loads.getLength(); i++) {
         renameStateScript((Element) loads.item(i), info, renamed, scriptNames);
      }

      for(int i = 0; i < states.getLength(); i++) {
         renameStateScript((Element) states.item(i), info, renamed, scriptNames);
      }

      for(int i = 0; i < scripts.getLength(); i++) {
         Element script = (Element) scripts.item(i);
         Element assemblyInfo = (Element) script.getParentNode();
         Element assembly = (Element) assemblyInfo.getParentNode();

         if("CalcTableVSAssembly".equals(DependencyTool.getVSAssemblyType(assembly)) ||
            contained.contains(Tool.getChildValueByTagName(assemblyInfo, "name")))
         {
            renameStateScript(script, info, renamed, scriptNames);
         }
         else {
            renameScript(script, info, renamed, loose);
         }
      }
   }

   @Override
   protected void renameOtherScripts(Element doc, RenameInfo info) {
      if(!info.isTable() || info.isAssetNamedGroup()) {
         return;
      }

      for(ViewsheetScripts.Script script : ViewsheetScripts.getScripts(doc)) {
         if(script.isComponentScript()) {
            continue;
         }

         String text = script.getText();
         // only runQuery, a bare name in an expression or a cell may be something else
         String ntext = ScriptTableRenamer.renameTable(
            text, getTable(info, info.getOldName(), false, Set.of()), info.getNewName());

         if(!ntext.equals(text)) {
            script.setText(ntext);
         }
      }
   }

   private static boolean readsWorksheet(NodeList scripts, RenameInfo info) {
      AssetEntry worksheet = info.isColumn() ?
         AssetEntry.createAssetEntry(info.getSource()) : null;

      for(int i = 0; worksheet != null && i < scripts.getLength(); i++) {
         String script = Tool.getValue(scripts.item(i));

         if(script != null && ScriptTableRenamer.getLiterals(script).stream()
            .map(literal -> ViewsheetScripts.getWorksheet(literal, worksheet.getOrgID()))
            .anyMatch(entry -> entry != null && isSameEntry(entry, worksheet)))
         {
            return true;
         }
      }

      return false;
   }

   private boolean containsQuery(NodeList scripts) {
      for(int i = 0; i < scripts.getLength(); i++) {
         String script = Tool.getValue(scripts.item(i));

         if(script != null && script.contains("runQuery")) {
            return true;
         }
      }

      return false;
   }

   /**
    * Rename in a script that is stored once.
    */
   private void renameScript(Element elem, RenameInfo info, boolean renamed, boolean loose) {
      String script = Tool.getValue(elem);
      String nscript = script;

      if(renamed || info.isColumn() && loose) {
         // a card's script reads its own fields, and card and field keep their names
         nscript = isCardScript(elem) ?
            renameCardScript(script, info, isCardColumn(elem, info)) :
            Util.renameScriptRefDepended(info.getOldName(), info.getNewName(), script);
      }
      else if(info.isColumn()) {
         nscript = ScriptTableRenamer.renameColumn(
            script, getTable(info, info.getTable(), false, Set.of()), info.getOldName(),
            info.getNewName());
      }

      if(info.isTable()) {
         nscript = ScriptTableRenamer.renameTable(
            nscript, getTable(info, info.getOldName(), false, Set.of()), info.getNewName());
      }

      replaceScript(elem, script, nscript);
   }

   @Override
   protected void renameStateScript(Element elem, RenameInfo info, boolean renamed,
                                    Set<String> names)
   {
      // a script can't refer to a named group
      if(info.isAssetNamedGroup()) {
         return;
      }

      String script = Tool.getValue(elem);
      String nscript = info.isTable() ?
         ScriptTableRenamer.renameTable(
            script, getTable(info, info.getOldName(), renamed, names), info.getNewName()) :
         ScriptTableRenamer.renameColumn(
            script, getTable(info, info.getTable(), renamed, names), info.getOldName(),
            info.getNewName());

      replaceScript(elem, script, nscript);
   }

   private boolean isCardScript(Element script) {
      return Tool.getChildNodeByTagName(script.getParentNode(), KpiCard.TAG) != null;
   }

   private boolean isCardColumn(Element script, RenameInfo info) {
      return info.isColumn() && DependencyTool.isSameVSSource(
         (Element) script.getParentNode().getParentNode(), info, false);
   }

   private void replaceScript(Element elem, String script, String nscript) {
      if(nscript != null && !nscript.equals(script)) {
         replaceCDATANode(elem, nscript);
      }
   }

   private static ScriptTableRenamer.Table getTable(RenameInfo info, String name, boolean base,
                                                    Set<String> names)
   {
      return new ScriptTableRenamer.Table(name, base, names, query -> getQueryTable(query, info));
   }

   /**
    * Get the table that the argument of a runQuery call names in the worksheet of a rename.
    */
   private static String getQueryTable(String query, RenameInfo info) {
      try {
         AssetEntry entry = AssetEntry.createAssetEntry(query);
         AssetEntry worksheet = AssetEntry.createAssetEntry(info.getSource());
         return entry != null && worksheet != null && entry.isWorksheet() &&
            isSameEntry(entry, worksheet) ? entry.getProperty("table.name") : null;
      }
      catch(Exception ignore) {
         // not a worksheet
         return null;
      }
   }

   /**
    * Get the names that the scripts of a viewsheet use for something else than a worksheet table:
    * its assemblies, and what the scripts assign.
    */
   @Override
   protected Set<String> getScriptNames(Element sheet) {
      Set<String> names = getValues(sheet, ASSEMBLY_NAMES);

      for(String script : getValues(sheet, SCRIPTS)) {
         names.addAll(ScriptTableRenamer.getAssignedNames(script));
      }

      return names;
   }

   @Override
   protected Set<String> getScriptNames() {
      return scriptNames;
   }

   private static Set<String> getValues(Element elem, String path) {
      Set<String> values = new HashSet<>();
      NodeList list = getChildNodes(elem, path);

      for(int i = 0; i < list.getLength(); i++) {
         String value = Tool.getValue(list.item(i));

         if(value != null) {
            values.add(value);
         }
      }

      return values;
   }

   // read before the first rename, which may change a name in onInit
   private Set<String> scriptNames;

   private static final String INIT_SCRIPT = "./viewsheetInfo/viewsheetInfo/initScript";
   private static final String LOAD_SCRIPT = "./viewsheetInfo/viewsheetInfo/loadScript";
   private static final String ASSEMBLY_SCRIPTS =
      "./assemblies/oneAssembly/assembly/assemblyInfo/script";
   private static final String SCRIPTS =
      INIT_SCRIPT + " | " + LOAD_SCRIPT + " | " + ASSEMBLY_SCRIPTS;
   private static final String STATE_SCRIPTS =
      "./assemblies/oneAssembly/assembly/state_calctable/assemblyInfo/script | " +
      "./assemblies/oneAssembly/assembly/oneAssembly/assembly/assemblyInfo/script";
   private static final String CONTAINED_NAMES =
      "./assemblies/oneAssembly/assembly/oneAssembly/assembly/assemblyInfo/name";
   // the info of an embedded viewsheet is wrapped once more
   private static final String ASSEMBLY_NAMES = CONTAINED_NAMES + " | " +
      "./assemblies/oneAssembly/assembly/assemblyInfo/name | " +
      "./assemblies/oneAssembly/assembly/assemblyInfo/assemblyInfo/name";

   // the columns of the renamed tables, by worksheet and table
   private final Map<List<String>, ColumnSelection> tableColumns = new HashMap<>();
   private static final Logger LOG = LoggerFactory.getLogger(AssetWSDependencyTransformer.class);
   private static final String[] RICH_TITLE_SCRIPTS = {
      "./cell/*/value", "./cell/*/driver", "./cell/*/leadingDriver", "./cell/*/tooltip",
      "./cell/*/target", "./altText" };
   private static final String CARD_SCRIPTS =
      "./kpiCard/label | ./kpiCard/unit | ./kpiCard/comparison/label | " +
      "./kpiCard/comparison/date | ./kpiCard/target/value | " +
      Arrays.stream(RICH_TITLE_SCRIPTS).map(path -> "./richTitle" + path.substring(1))
         .collect(Collectors.joining(" | "));
   private static final String CARD_THRESHOLDS =
      "./richTitle//condition_data[@expression='true']/expressionValue/expression";
}
