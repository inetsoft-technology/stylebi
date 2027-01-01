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

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;

import java.io.*;
import java.util.*;

/**
 * Applies renames to the stored bookmarks of a viewsheet, for all users.
 * <p>
 * A bookmark holds the state of the assemblies, not the viewsheet document, so it keeps source
 * names in other places: <code>state_table</code> of a chart or crosstab (prefix + "." + source),
 * the whole info of a freehand table, the selections of a selection container and the tables of
 * the calculated fields. The state is only applied to an assembly if these names match.
 * <p>
 * Names are only replaced on an exact match. A table or model name is only unique within its
 * worksheet or data source, so it is only replaced in the state of a viewsheet whose base is the
 * renamed worksheet or model. An embedded viewsheet is checked against its own base.
 */
class VSBookmarkRenamer {
   /**
    * @param transformer the transformer of the viewsheet, for the kind of renames to apply.
    * @param asset       the viewsheet.
    * @param vs          the viewsheet document, with the renames already applied.
    */
   VSBookmarkRenamer(AssetDependencyTransformer transformer, AssetEntry asset, Element vs) {
      this.transformer = transformer;
      this.asset = asset;
      this.vs = vs;
   }

   /**
    * Apply the renames to every bookmark of the viewsheet. A bookmark that can't be read keeps
    * its content, and the others are still renamed.
    */
   void rename(List<RenameInfo> infos) {
      List<RenameInfo> renames = infos.stream().filter(VSBookmarkRenamer::isInBookmark).toList();

      if(renames.isEmpty()) {
         return;
      }

      AssetRepository repository = AssetUtil.getAssetRepository(false);
      List<IdentityID> users;

      try {
         users = repository.getBookmarkUsers(asset);
      }
      catch(Exception e) {
         LOG.warn("Failed to list the bookmarks of {}, they are not renamed", asset, e);
         DependencyTransformer.assetFailed();
         return;
      }

      if(users == null || users.isEmpty()) {
         return;
      }

      renames.stream().filter(info -> info.isWorksheet() && info.isTable())
         .forEach(info -> tableRenames.put(info.getOldName(), info.getNewName()));
      SheetSources sources = new SheetSources(vs, false);

      for(IdentityID user : users) {
         renameUserBookmarks(repository, user, renames, sources);
      }
   }

   private void renameUserBookmarks(AssetRepository repository, IdentityID user,
                                    List<RenameInfo> renames, SheetSources sources)
   {
      String lockKey = VSBookmark.getLockKey(asset.toIdentifier(), user.convertToKey());
      Cluster cluster = Cluster.getInstance();

      try {
         cluster.lockKey(lockKey);

         try {
            XPrincipal principal = new XPrincipal(user);
            VSBookmark bookmarks = repository.getVSBookmark(asset, principal, true);

            if(bookmarks != null && renameBookmarks(bookmarks, user, renames, sources)) {
               repository.setVSBookmark(asset, bookmarks, principal);
            }
         }
         finally {
            cluster.unlockKey(lockKey);
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to rename in the bookmarks of {} on {}", user, asset, e);
         DependencyTransformer.assetFailed();
      }
   }

   /**
    * @return <tt>true</tt> if any of the bookmarks changed.
    */
   private boolean renameBookmarks(VSBookmark bookmarks, IdentityID user,
                                   List<RenameInfo> renames, SheetSources sources)
   {
      boolean changed = false;

      for(String name : bookmarks.getBookmarks()) {
         try {
            changed |= renameBookmark(bookmarks, name, renames, sources);
         }
         catch(Exception e) {
            // a damaged bookmark fails on every try, so the transform is not reported as failed
            LOG.warn("Failed to rename in bookmark {} of {} on {}, it is not changed",
                     name, user, asset, e);
         }
      }

      return changed;
   }

   private boolean renameBookmark(VSBookmark bookmarks, String name, List<RenameInfo> renames,
                                  SheetSources sources)
      throws Exception
   {
      if(!(bookmarks.getBookmarkData(name) instanceof byte[] data)) {
         return false;
      }

      Document doc;

      try(InputStream in = new ByteArrayInputStream(data)) {
         doc = Tool.parseXML(in, "UTF-8", false, false);
      }

      byte[] odata = toBytes(doc);

      for(RenameInfo info : renames) {
         renameState(doc.getDocumentElement(), sources, info);
      }

      byte[] ndata = toBytes(doc);

      if(Arrays.equals(odata, ndata)) {
         return false;
      }

      bookmarks.setBookmarkData(name, ndata);
      return true;
   }

   private static byte[] toBytes(Document doc) throws IOException {
      try(ByteArrayOutputStream out = new ByteArrayOutputStream()) {
         XMLTool.write(doc, out);
         return out.toByteArray();
      }
   }

   private void renameState(Element state, SheetSources sources, RenameInfo info) {
      if(info.isHyperlink() || info.isBookmark()) {
         transformer.renameLink(state, info);
      }
      else if(info.isScriptFunction()) {
         transformer.renameScript(state, info);
      }
      else if(AssetDependencyTransformer.isWorksheetMove(info)) {
         // a script names its worksheet, so the base doesn't matter
         transformer.renameQueryWorksheet(state, info);
      }
      else if(isNamedGroupRename(info)) {
         // the group names its own worksheet
         transformer.renameVSCalcTableCellAssetNamedGroup(state, info);
      }
      else {
         renameSheetState(state, sources, info);

         if(info.isWorksheet() && info.isTable()) {
            transformer.renameOtherScripts(state, info);
         }
      }
   }

   /**
    * Rename a source or column in the state of a viewsheet and of the viewsheets embedded in it.
    */
   private void renameSheetState(Element state, SheetSources sources, RenameInfo info) {
      if(sources == null) {
         return;
      }

      boolean renamed = sources.isRenamedBase(info);
      boolean column = isColumnRename(info);

      for(Element assembly : getChildren(state, "assembly")) {
         String name = Tool.getChildValueByTagName(assembly, "name");

         if("Viewsheet".equals(DependencyTool.getVSAssemblyType(assembly))) {
            renameSheetState(assembly, sources.getEmbedded(name), info);
         }
         else if(renamed && column) {
            renameAssemblyColumns(assembly, sources, name, info);
         }
         else if(renamed) {
            renameAssemblySource(assembly, sources.assemblies.get(name), info);
         }

         // a script may read any worksheet, also if the base is another one
         if(info.isWorksheet() && (info.isTable() || column)) {
            renameScripts(assembly, sources, info, renamed);
         }
      }

      if(renamed) {
         renameCalcFields(state, info);
      }
   }

   /**
    * Rename in the scripts of a freehand table and of the selections of a container.
    */
   private void renameScripts(Element assembly, SheetSources sources, RenameInfo info,
                              boolean renamed)
   {
      List<Element> infos = new ArrayList<>();
      infos.add(getDescendant(assembly, "state_calctable", "assemblyInfo"));
      getContainedAssemblies(assembly)
         .forEach(selection -> infos.add(getDescendant(selection, "assemblyInfo")));

      for(Element assemblyInfo : infos) {
         Element script = getDescendant(assemblyInfo, "script");

         if(script != null) {
            transformer.renameStateScript(script, info, renamed, sources.getScriptNames());
         }
      }
   }

   private void renameAssemblySource(Element assembly, Element vsAssembly, RenameInfo info) {
      Element stateTable = Tool.getChildNodeByTagName(assembly, "state_table");
      Element calcSource = getCalcTableSource(assembly);

      if(stateTable != null) {
         renameStateTable(stateTable, vsAssembly, info);
      }

      if(calcSource != null && isPrefixRename(info)) {
         renameValue(Tool.getChildNodeByTagName(calcSource, "prefix"), info.getOldName(),
                     info.getNewName());
      }
      else if(calcSource != null && isSourcePrefix(calcSource, info)) {
         renameTableName(Tool.getChildNodeByTagName(calcSource, "source"), info);
      }

      for(Element selection : getContainedAssemblies(assembly)) {
         renameSelectionTables(selection, info);
      }
   }

   /**
    * Rename the source of a chart or crosstab state, which is written as prefix + "." + source.
    * Both parts may contain dots, so it is compared with the names it is made of, not split.
    */
   private void renameStateTable(Element stateTable, Element vsAssembly, RenameInfo info) {
      if(isPrefixRename(info)) {
         // a source without a prefix has no data source name to rename
         if(NO_PREFIX.equals(info.getOldName())) {
            return;
         }

         renameValue(stateTable, info.getOldName() + "." + info.getSource(),
                     info.getNewName() + "." + info.getSource());
         // the source of a physical table is not written as in the rename
         String source = getChildValue(getSourceInfo(vsAssembly), "source");
         renameValue(stateTable, info.getOldName() + "." + source,
                     info.getNewName() + "." + source);
         return;
      }

      String value = Tool.getValue(stateTable);

      for(String prefix : getStatePrefixes(vsAssembly, info)) {
         if(value != null && value.startsWith(prefix + ".")) {
            String table = value.substring(prefix.length() + 1);
            renameValue(stateTable, value, prefix + "." + getNewTableName(table, info));
         }
      }
   }

   /**
    * Get the prefixes that the source in a chart or crosstab state may have. The composer binds
    * to a table or model without a prefix, also if the base is a model. The caller has checked
    * that the base is the renamed one.
    */
   private static Set<String> getStatePrefixes(Element vsAssembly, RenameInfo info) {
      String prefix = info.isLogicalModel() && !isCubeRename(info) ?
         info.getPrefix() : getChildValue(getSourceInfo(vsAssembly), "prefix");
      return prefix == null ? Set.of(NO_PREFIX) : new LinkedHashSet<>(List.of(NO_PREFIX, prefix));
   }

   private static Element getSourceInfo(Element vsAssembly) {
      return getDescendant(vsAssembly, "assemblyInfo", "sourceInfo");
   }

   private void renameSelectionTables(Element selection, RenameInfo info) {
      Element selectionInfo = Tool.getChildNodeByTagName(selection, "assemblyInfo");

      if(selectionInfo == null) {
         return;
      }

      renameTableName(Tool.getChildNodeByTagName(selectionInfo, "firstTable"), info);
      renameTableName(Tool.getChildNodeByTagName(selectionInfo, "table"), info);

      for(Element tables : getChildren(selectionInfo, "additionalTables")) {
         for(Element table : getChildren(tables, "table")) {
            renameTableName(table, info);
         }
      }
   }

   private void renameAssemblyColumns(Element assembly, SheetSources sources, String name,
                                      RenameInfo info)
   {
      List<Element> selections = getContainedAssemblies(assembly);

      // the selections of a container may be on different tables
      for(Element selection : selections) {
         transformer.renameVSColumns(selection, info, false, false);
      }

      if(selections.isEmpty() && isRenamedSource(assembly, sources, name, info)) {
         transformer.renameVSColumns(assembly, info, false, true);
      }
   }

   /**
    * Check if the state of an assembly was saved on the source of a renamed column. A state that
    * doesn't name its source is applied to the source the assembly is bound to now.
    */
   private boolean isRenamedSource(Element assembly, SheetSources sources, String name,
                                   RenameInfo info)
   {
      Element stateTable = Tool.getChildNodeByTagName(assembly, "state_table");
      Element calcSource = getCalcTableSource(assembly);

      if(stateTable != null) {
         String value = Tool.getValue(stateTable);
         return getStatePrefixes(sources.assemblies.get(name), info).stream()
            .anyMatch(prefix -> (prefix + "." + getColumnSource(info)).equals(value));
      }

      if(calcSource != null) {
         return isSourcePrefix(calcSource, info) &&
            Tool.equals(getColumnSource(info), getChildValue(calcSource, "source"));
      }

      return sources.isBound(name, info);
   }

   private void renameCalcFields(Element state, RenameInfo info) {
      Element calcs = Tool.getChildNodeByTagName(state, "state_viewsheet_calc");

      for(Element calc : getChildren(calcs, "allcalc")) {
         Element table = Tool.getChildNodeByTagName(calc, "tname");

         if(!isColumnRename(info)) {
            renameTableName(table, info);
         }
         else if(Tool.equals(getColumnSource(info), Tool.getValue(table))) {
            NodeList refs =
               DependencyTransformer.getChildNodes(calc, "./values/value/dataRef/dataRef");

            for(int i = 0; i < refs.getLength(); i++) {
               transformer.renameExpressionRef((Element) refs.item(i), info, ":");
            }
         }
      }
   }

   /**
    * Rename an element that holds a plain table, model or cube name.
    */
   private void renameTableName(Element elem, RenameInfo info) {
      String table = Tool.getValue(elem);

      if(table != null && !isPrefixRename(info)) {
         renameValue(elem, table, getNewTableName(table, info));
      }
   }

   private void renameValue(Element elem, String ovalue, String nvalue) {
      if(elem != null && !ovalue.equals(nvalue) && ovalue.equals(Tool.getValue(elem))) {
         transformer.replaceCDATANode(elem, nvalue);
      }
   }

   private static String getNewTableName(String table, RenameInfo info) {
      String oname = info.getOldName();

      if(table.equals(oname)) {
         return info.getNewName();
      }

      // the rename of a cube source is that of its data source, followed by the cube
      if(isCubeRename(info) && table.startsWith(oname + "/")) {
         return info.getNewName() + table.substring(oname.length());
      }

      return table;
   }

   /**
    * Get the name of the table or model a renamed column or entity belongs to.
    */
   static String getColumnSource(RenameInfo info) {
      return info.isWorksheet() ? info.getTable() : info.getSource();
   }

   /**
    * Check the data source of a model rename. A table of a worksheet has none, and a model is
    * usually bound without it.
    */
   private static boolean isSourcePrefix(Element sourceInfo, RenameInfo info) {
      String prefix = getChildValue(sourceInfo, "prefix");
      return prefix == null || !info.isLogicalModel() || isCubeRename(info) ||
         prefix.equals(info.getPrefix());
   }

   /**
    * Check if a rename changes a name that a bookmark may hold.
    */
   static boolean isInBookmark(RenameInfo info) {
      return info.getOldName() != null && info.getNewName() != null &&
         (info.isHyperlink() || info.isBookmark() || info.isScriptFunction() ||
          isColumnRename(info) || isCubeRename(info) || isPrefixRename(info) ||
          AssetDependencyTransformer.isWorksheetMove(info) ||
          info.isWorksheet() && info.isTable() || info.isLogicalModel() && info.isSource());
   }

   private static boolean isNamedGroupRename(RenameInfo info) {
      return info.isWorksheet() && info.isTable() && info.isAssetNamedGroup();
   }

   private static boolean isColumnRename(RenameInfo info) {
      return info.isColumn() && (info.isWorksheet() || info.isLogicalModel()) || info.isEntity();
   }

   // the names tell, the cube flag has the same value as the named group flag
   private static boolean isCubeRename(RenameInfo info) {
      return info.isCube() && info.getOldName().startsWith(Assembly.CUBE_VS);
   }

   private static boolean isPrefixRename(RenameInfo info) {
      return (info.isDataSource() || info.isDataSourceFolder()) && !isCubeRename(info) &&
         (info.isLogicalModel() || info.isPhysicalTable());
   }

   private static Element getCalcTableSource(Element assembly) {
      return getDescendant(assembly, "state_calctable", "assemblyInfo", "sourceInfo");
   }

   /**
    * Get the selections in the state of a selection container.
    */
   private static List<Element> getContainedAssemblies(Element assembly) {
      List<Element> assemblies = new ArrayList<>();

      for(Element one : getChildren(assembly, "oneAssembly")) {
         assemblies.addAll(getChildren(one, "assembly"));
      }

      return assemblies;
   }

   private static List<Element> getChildren(Element elem, String tag) {
      List<Element> children = new ArrayList<>();

      if(elem != null) {
         NodeList list = Tool.getChildNodesByTagName(elem, tag);

         for(int i = 0; i < list.getLength(); i++) {
            children.add((Element) list.item(i));
         }
      }

      return children;
   }

   private static Element getDescendant(Element elem, String... tags) {
      for(int i = 0; elem != null && i < tags.length; i++) {
         elem = Tool.getChildNodeByTagName(elem, tags[i]);
      }

      return elem;
   }

   private static String getChildValue(Element elem, String tag) {
      return elem == null ? null : Tool.getChildValueByTagName(elem, tag);
   }

   /**
    * The base and the bindings of a viewsheet document, read once for all bookmarks.
    */
   private final class SheetSources {
      /**
       * @param sheet    the viewsheet document, or what a host has of an embedded viewsheet.
       * @param embedded <tt>true</tt> if an embedded viewsheet, whose document may not have the
       *                 renames yet, because it is another dependent of the renamed source.
       */
      SheetSources(Element sheet, boolean embedded) {
         this.sheet = sheet;
         this.embedded = embedded;
         base = readBase(sheet);
         NodeList list = DependencyTransformer.getChildNodes(
            sheet, AssetDependencyTransformer.ASSET_DEPEND_ELEMENTS);

         for(int i = 0; i < list.getLength(); i++) {
            Element assembly = (Element) list.item(i);
            Element info = Tool.getChildNodeByTagName(assembly, "assemblyInfo");

            // the info of an embedded viewsheet is wrapped once more
            if("Viewsheet".equals(DependencyTool.getVSAssemblyType(assembly))) {
               info = Tool.getChildNodeByTagName(info, "assemblyInfo");
            }

            assemblies.put(getChildValue(info, "name"), assembly);
         }
      }

      private AssetEntry readBase(Element sheet) {
         try {
            Element entry = getDescendant(sheet, "worksheetEntry", "assetEntry");
            return entry == null ? null : AssetEntry.createAssetEntry(entry);
         }
         catch(Exception e) {
            LOG.warn("Failed to read the base of {}, its bookmarks may keep old names", asset, e);
            return null;
         }
      }

      /**
       * Get the names that the scripts use for something else than a worksheet table.
       */
      Set<String> getScriptNames() {
         if(scriptNames == null) {
            // both copies of a script must be renamed alike
            scriptNames = embedded ? null : transformer.getScriptNames();

            if(scriptNames == null) {
               scriptNames = transformer.getScriptNames(sheet);
            }
         }

         return scriptNames;
      }

      /**
       * Get the sources of an embedded viewsheet, or null if there is none of that name.
       */
      SheetSources getEmbedded(String name) {
         return embeddedSheets.computeIfAbsent(name, k -> {
            Element assembly = assemblies.get(k);
            return assembly == null ? null : new SheetSources(readEmbedded(assembly), true);
         });
      }

      // a host has the base of an embedded viewsheet, but its assemblies only in its own document
      private Element readEmbedded(Element assembly) {
         try {
            Element node = getDescendant(assembly, "viewsheetEntry", "assetEntry");

            if(node != null) {
               AssetEntry entry = AssetEntry.createAssetEntry(node);
               entry.setOrgID(asset.getOrgID());
               IndexedStorage storage = AssetUtil.getAssetRepository(false).getStorage(entry);
               Document doc;

               synchronized(storage) {
                  doc = storage.getDocument(entry.toIdentifier(true), entry.getOrgID());
               }

               if(doc != null) {
                  return doc.getDocumentElement();
               }
            }
         }
         catch(Exception e) {
            LOG.warn("Failed to read a viewsheet embedded in {}, its state may keep old names",
                     asset, e);
         }

         return assembly;
      }

      /**
       * Check if the names of a rename are those of this viewsheet. A cube or data source name is
       * unique by itself.
       */
      boolean isRenamedBase(RenameInfo info) {
         if(isCubeRename(info) || isPrefixRename(info)) {
            return true;
         }

         if(base == null) {
            return false;
         }

         return info.isWorksheet() ? isRenamedWorksheet(info) : isRenamedModel(info);
      }

      private boolean isRenamedWorksheet(RenameInfo info) {
         AssetEntry ws = AssetEntry.createAssetEntry(info.getSource());
         return ws != null && base.isWorksheet() &&
            AssetDependencyTransformer.isSameEntry(base, ws);
      }

      private boolean isRenamedModel(RenameInfo info) {
         if(!base.isLogicModel() || info.getPrefix() == null ||
            !info.getPrefix().equals(base.getProperty("prefix")))
         {
            return false;
         }

         String model = base.getProperty("source");

         if(!info.isSource()) {
            return model != null && model.equals(info.getSource());
         }

         // a model rename may set this property in an entry of another model, so check the path
         return model != null && base.getPath().endsWith("/" + model) &&
            (model.equals(info.getNewName()) || model.equals(info.getOldName()));
      }

      /**
       * Check if an assembly is bound to the table or model of a renamed column.
       */
      boolean isBound(String name, RenameInfo info) {
         return bound.computeIfAbsent(Arrays.asList(name, getColumnSource(info)),
                                      k -> isBound(assemblies.get(name), info));
      }

      private boolean isBound(Element assembly, RenameInfo info) {
         if(assembly == null) {
            return false;
         }

         // the embedded viewsheets are renamed before the bookmarks of their host
         if(!embedded || transformer.isBookmarksOnly() || !info.isWorksheet() ||
            tableRenames.isEmpty())
         {
            return transformer.isSameVSSource(assembly, info, false);
         }

         // can't tell an old from a new name if a table takes the name of another one
         if(tableRenames.keySet().stream().anyMatch(tableRenames::containsValue)) {
            return false;
         }

         return transformer.isSameVSSource(assembly, info, false) ||
            tableRenames.entrySet().stream()
               .filter(rename -> rename.getValue().equals(info.getTable()))
               .anyMatch(rename -> transformer.isSameVSSource(assembly, new RenameInfo(
                  info.getOldName(), info.getNewName(), info.getType(), info.getSource(),
                  rename.getKey()), false));
      }

      private final Element sheet;
      private final boolean embedded;
      private final AssetEntry base;
      private final Map<String, Element> assemblies = new HashMap<>();
      private final Map<String, SheetSources> embeddedSheets = new HashMap<>();
      private final Map<List<String>, Boolean> bound = new HashMap<>();
      private Set<String> scriptNames;
   }

   private final AssetDependencyTransformer transformer;
   private final AssetEntry asset;
   private final Element vs;
   private final Map<String, String> tableRenames = new HashMap<>();

   // a missing prefix as written in a chart or crosstab state
   private static final String NO_PREFIX = "null";
   private static final Logger LOG = LoggerFactory.getLogger(VSBookmarkRenamer.class);
}
