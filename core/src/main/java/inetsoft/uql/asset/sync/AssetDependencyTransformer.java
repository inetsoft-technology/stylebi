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

import inetsoft.mv.MVDef;
import inetsoft.mv.MVManager;
import inetsoft.report.CellBinding;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableLayout;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.store.port.TransformerUtil;
import inetsoft.uql.XQueryWrapper;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.ScriptRefQuoting;
import inetsoft.uql.erm.XLogicalModel;
import inetsoft.uql.erm.XPartition;
import inetsoft.uql.erm.vpm.VirtualPrivateModel;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.xmla.Domain;
import inetsoft.util.*;
import inetsoft.web.RecycleUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;

import java.io.File;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AssetDependencyTransformer is a class to rename dependenies for vs/ws binding query/lm/ws:
 *    AssetQueryDependencyTransformer(vs/ws binding query)
 *    AssetLMDependencyTransformer(vs/ws binding logic model)
 *    AssetWSDependencyTransformer(vs/ws binding ws)
 *    AssetTabularDependencyTransformer(ws binding tabular)
 *
 * @version 13.2
 * @author InetSoft Technology Corp
 */
public class AssetDependencyTransformer extends DependencyTransformer {
   /**
    * Create a transformer to rename dependenies for the asset(ws/vs).
    */
   public AssetDependencyTransformer(AssetEntry asset) {
      this.asset = asset;
   }

   /**
    * Rename the dependencies of an asset.
    *
    * @param renameBookmarks <tt>true</tt> to rename in the bookmarks of a stored viewsheet too.
    */
   public static List<RenameDependencyInfo> renameDep(AssetEntry asset, File assetFile,
                                                      List<RenameInfo> infos,
                                                      boolean renameBookmarks)
   {
      return renameDep(asset, assetFile, infos, renameBookmarks, false);
   }

   /**
    * Rename in the bookmarks of a stored viewsheet only, its document is not changed.
    */
   static void renameBookmarks(AssetEntry viewsheet, List<RenameInfo> infos) {
      renameDep(viewsheet, null, infos, true, true);
   }

   private static List<RenameDependencyInfo> renameDep(AssetEntry asset, File assetFile,
                                                       List<RenameInfo> infos,
                                                       boolean renameBookmarks,
                                                       boolean bookmarksOnly)
   {
      if(infos == null || infos.size() == 0) {
         return null;
      }

      // For report and ws, it can binding different sources, and when rename its data source name
      // it will get different types rename infos in one asset, such as one ws binding query
      // and model from datasource orders, rename orders, the asset will have two infos:
      // one is query infos, the other is model infos, we should create two transfrms for it.
      // So split the rinfos by info types.
      HashMap<String, List<RenameInfo>> infoMap = new HashMap<>();

      for(int i = 0; i < infos.size(); i++) {
         RenameInfo rinfo = infos.get(i);

         if(rinfo instanceof ChangeTableOptionInfo) {
            List<RenameInfo> list = infoMap.computeIfAbsent("tableOption", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isQuery()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("query", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isLogicalModel()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("model", k -> new ArrayList<>());
            list.add(rinfo);

            if(rinfo.isCube()) {
               RenameInfo info = createCubeModelRenameInfo(rinfo);
               list = infoMap.computeIfAbsent("cube", k -> new ArrayList<>());
               list.add(info);
            }
         }
         else if(rinfo.isWorksheet() || rinfo.isAutoDrill()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("ws", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isTabularSource()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("rest", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isPhysicalTable()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("physical", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isSqlTable()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("sql", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isHyperlink() || rinfo.isBookmark()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("hyperlink", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isEmbedViewsheet()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("embedvs", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isCube()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("cube", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isPartition()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("partition", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isDataSource()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("datasource", k -> new ArrayList<>());
            list.add(rinfo);
         }
         else if(rinfo.isScriptFunction()) {
            List<RenameInfo> list = infoMap.computeIfAbsent("script", k -> new ArrayList<>());
            list.add(rinfo);
         }
      }

      Iterator<String> keys = infoMap.keySet().iterator();
      List<RenameDependencyInfo> causeDepInfos = new ArrayList<>();

      while(keys.hasNext()) {
         String name = keys.next();
         List<RenameInfo> rinfos = infoMap.get(name);
         DependencyTransformer dependencyTransformer = null;

         if("tableOption".equals(name)) {
            dependencyTransformer = new DataDependencyTransformer(asset);
         }
         else if("model".equals(name)) {
            dependencyTransformer = new AssetLMDependencyTransformer(asset);
         }
         else if("rest".equals(name)) {
            dependencyTransformer = new AssetTabularDependencyTransformer(asset);
         }
         else if("ws".equals(name)) {
            dependencyTransformer = new AssetWSDependencyTransformer(asset);
         }
         else if("physical".equals(name)) {
            dependencyTransformer = new AssetPhyTableDependencyTransformer(asset);
         }
         else if("sql".equals(name)) {
            dependencyTransformer = new AssetSQLTableDependencyTransformer(asset);
         }
         else if("hyperlink".equals(name)) {
            dependencyTransformer = new AssetHyperlinkDependencyTransformer(asset);
         }
         else if("embedvs".equals(name)) {
            dependencyTransformer = new AssetEmbedDependencyTransformer(asset);
         }
         else if("script".equals(name)) {
            dependencyTransformer = new AssetScriptDependencyTransformer(asset);
         }
         else if("cube".equals(name)) {
            dependencyTransformer = new AssetCubeDependencyTransformer(asset);
         }
         else if("partition".equals(name) && asset.isLogicModel()) {
            //dependencyTransformer = new LogicalModelPartitionDependencyTransformer(asset);
         }
         else if("datasource".equals(name) && asset.isQuery()) {
            dependencyTransformer = new QueryDatasourceDependencyTransformer(asset);
         }

         if(bookmarksOnly && !(dependencyTransformer instanceof AssetDependencyTransformer)) {
            continue;
         }

         if(dependencyTransformer != null) {
            dependencyTransformer.setAssetFile(assetFile);

            if(dependencyTransformer instanceof AssetDependencyTransformer assetTransformer) {
               assetTransformer.renameBookmarks = renameBookmarks;
               assetTransformer.bookmarksOnly = bookmarksOnly;
            }

            causeDepInfos.add(dependencyTransformer.process(rinfos));
         }
      }

      return causeDepInfos;
   }

   /**
    * will cause new RenameInfos if rename the columns of worksheet table.
    * @param infos
    * @return
    */
   @Override
   public RenameDependencyInfo process(List<RenameInfo> infos) {
      return renameAssetRepository(infos);
   }

   private RenameDependencyInfo renameAssetRepository(List<RenameInfo> infos) {
      try {
         AssetRepository repository = AssetUtil.getAssetRepository(false);
         IndexedStorage storage = repository.getStorage(asset);

         return renameAsset(storage, infos);
      }
      catch(Exception e) {
         LOG.warn("Failed to rename dependency assets: ", e);
         documentFailed(asset);
      }

      return null;
   }

   private RenameDependencyInfo renameAsset(IndexedStorage storage, List<RenameInfo> infos)
      throws Exception
   {
      RenameDependencyInfo causeInfos = null;
      String identifier = asset.toIdentifier();
      Document doc;

      if(getAssetFile() != null) {
         doc = getAssetFileDoc();
      }
      else {
         synchronized(storage) {
            doc = storage.getDocument(identifier, asset.getOrgID());
         }
      }

      if(doc != null) {
         Element root;

         if(getAssetFile() != null && asset.isViewsheet()) {
            root = getChildNode(doc.getDocumentElement(), "./assembly");
         }
         else {
            root = doc.getDocumentElement();
         }

         if(asset.isViewsheet()) {
            infos = orderTableRenames(infos);
         }

         renames = infos;
         infos = splitColumnRenames(splitModelRenames(infos));

         if(bookmarksOnly) {
            new VSBookmarkRenamer(this, asset, root).rename(infos);
            return null;
         }

         if(asset.isViewsheet() || asset.isWorksheet()) {
            causeInfos = renameSheets(root, infos, asset.isViewsheet());
         }
         else {
            causeInfos = renameAutoDrills(root, infos);
         }

         if(getAssetFile() != null) {
            TransformerUtil.save(getAssetFile().getAbsolutePath(), doc);
         }
         else {
            saveAssets(storage, identifier, doc);

            if(asset.isViewsheet() && renameBookmarks) {
               new VSBookmarkRenamer(this, asset, root).rename(infos);
            }
         }
      }

      if(asset.isQuery() || asset.isLogicModel()) {
         AssetDataCache.getCache().clearCache();
         XSessionManager.getSessionManager().clearCache();
      }

      return causeInfos;
   }

   /**
    * Order the renames so that they can be applied one after another. The table renames of a
    * worksheet go first, because its column renames name the new table. If a table takes the old
    * name of another one, the tables go through temporary names to keep them apart. A rename
    * caused by a model entity is left out, no table was renamed.
    */
   static List<RenameInfo> orderTableRenames(List<RenameInfo> infos) {
      return putTableRenamesFirst(
         infos.stream().filter(info -> !info.isCausedByEntity()).toList());
   }

   /**
    * Order the renames of a schedule task, whose query is found by the name of its table. Only
    * done if a table or column takes the old name of another one. The renames caused by a model
    * entity are kept, they rename the query parameters.
    */
   static List<RenameInfo> orderTaskRenames(List<RenameInfo> infos) {
      List<RenameInfo> tables = infos.stream().filter(RenameInfo::isWorksheetTable).toList();
      return isChained(tables) || splitColumnRenames(infos) != infos ?
         splitColumnRenames(putTableRenamesFirst(infos)) : infos;
   }

   private static List<RenameInfo> putTableRenamesFirst(List<RenameInfo> infos) {
      List<RenameInfo> tables = new ArrayList<>();
      List<RenameInfo> others = new ArrayList<>();

      for(RenameInfo info : infos) {
         if(info.isWorksheetTable()) {
            tables.add(info);
         }
         else {
            others.add(info);
         }
      }

      List<RenameInfo> ordered = new ArrayList<>();

      if(isChained(tables)) {
         List<RenameInfo> finals = new ArrayList<>();

         for(RenameInfo info : tables) {
            String temp = "__rename_temp_" + finals.size() + "__";
            ordered.add(new RenameInfo(info.getOldName(), temp, info.getType(), info.getSource()));
            finals.add(new RenameInfo(temp, info.getNewName(), info.getType(), info.getSource()));
         }

         ordered.addAll(finals);
      }
      else {
         ordered.addAll(tables);
      }

      ordered.addAll(others);
      return ordered;
   }

   /**
    * Split the column renames of a worksheet if a column takes the old name of another one, so
    * that they can be applied one after another. All columns get a temporary name first, and
    * the new name after that. The columns of all tables are compared, because a script may name
    * a column without its table. The renames caused by another one are left as they are.
    *
    * @return the same list if there is nothing to split.
    */
   static List<RenameInfo> splitColumnRenames(List<RenameInfo> infos) {
      List<RenameInfo> columns = infos.stream()
         .filter(AssetDependencyTransformer::isWorksheetColumn).toList();
      String letters = isChained(columns) ? getUnusedLetters(columns) : null;

      if(letters == null) {
         return infos;
      }

      List<RenameInfo> split = new ArrayList<>();
      List<RenameInfo> finals = new ArrayList<>();
      int last = 0;

      for(RenameInfo info : infos) {
         if(!isWorksheetColumn(info)) {
            split.add(info);
            continue;
         }

         String temp = getTemporaryName(letters, finals.size());
         split.add(info.copyWithNames(info.getOldName(), temp));
         finals.add(info.copyWithNames(temp, info.getNewName()));
         last = split.size();
      }

      // a later rename may change the table that the columns are found by
      split.addAll(last, finals);
      return split;
   }

   private static boolean isWorksheetColumn(RenameInfo info) {
      return info.isWorksheet() && info.isColumn() && info.getParentRenameInfo() == null &&
         info.getOldName() != null && info.getNewName() != null;
   }

   /**
    * Split the entity and attribute renames of a logical model if a name takes the old name of
    * another one in the same save (amount to qty and qty to qty_old, or a swap), so that they
    * can be applied one after another. The entities are renamed first, through temporary names
    * if they are chained. The attributes are renamed after that, with the new entity on both
    * sides, so that a later entity rename can't take them again, and through temporary names if
    * they are chained. The renames of the list are not changed, they are shared by all
    * dependents.
    *
    * @return the same list if there is nothing to split.
    */
   static List<RenameInfo> splitModelRenames(List<RenameInfo> infos) {
      List<RenameInfo> entities = infos.stream()
         .filter(AssetDependencyTransformer::isModelEntity).toList();
      List<RenameInfo> attributes = infos.stream()
         .filter(AssetDependencyTransformer::isModelAttribute)
         .map(AssetDependencyTransformer::inNewEntity).toList();

      if(!isChained(entities) && !isChained(attributes)) {
         return infos;
      }

      List<RenameInfo> split = new ArrayList<>();
      boolean added = false;

      for(RenameInfo info : infos) {
         if(!isModelEntity(info) && !isModelAttribute(info)) {
            split.add(info);
         }
         else if(!added) {
            addModelRenames(split, entities, true);
            addModelRenames(split, attributes, false);
            added = true;
         }
      }

      return split;
   }

   /**
    * Add the renames of entities or attributes, through temporary names if they are chained.
    */
   private static void addModelRenames(List<RenameInfo> split, List<RenameInfo> renames,
                                       boolean entities)
   {
      String letters = isChained(renames) ? getUnusedLetters(renames) : null;

      if(letters == null) {
         split.addAll(renames);
         return;
      }

      List<RenameInfo> finals = new ArrayList<>();

      for(RenameInfo info : renames) {
         String temp = getTemporaryName(letters, finals.size());
         RenameInfo first;
         RenameInfo last;

         if(entities) {
            first = info.copyWithNames(info.getOldName(), temp);
            first.setTable(temp);
            last = info.copyWithNames(temp, info.getNewName());
            last.setOldEntity(temp);
         }
         else {
            // the attribute of the temporary name is in the new entity too
            temp = info.getTable() + "." + temp;
            first = info.copyWithNames(info.getOldName(), temp);
            last = info.copyWithNames(temp, info.getNewName());
         }

         split.add(first);
         finals.add(last);
      }

      split.addAll(finals);
   }

   /**
    * Get the rename of an attribute in its new entity, as it is found after the entity renames.
    * The entity is the same part of both names that the model transformer reads.
    */
   private static RenameInfo inNewEntity(RenameInfo info) {
      String entity = info.getTable();
      String oentity = info.getOldEntity() == null ? entity : info.getOldEntity();

      if(entity.equals(oentity)) {
         return info;
      }

      RenameInfo copy = info.copyWithNames(
         entity + info.getOldName().substring(oentity.length()), info.getNewName());
      copy.setOldEntity(entity);
      return copy;
   }

   private static boolean isModelEntity(RenameInfo info) {
      return info.isLogicalModel() && info.isEntity() && info.getOldName() != null &&
         info.getNewName() != null && !info.getOldName().equals(info.getNewName());
   }

   private static boolean isModelAttribute(RenameInfo info) {
      String entity = info.getTable();
      String oentity = info.getOldEntity() == null ? entity : info.getOldEntity();
      return info.isLogicalModel() && info.isColumn() && !info.isEntity() && entity != null &&
         info.getOldName() != null && info.getOldName().startsWith(oentity + ".") &&
         info.getNewName() != null && info.getNewName().startsWith(entity + ".");
   }

   /**
    * Check if a new name, or the column in a new name like Sum(column), is also an old name.
    */
   private static boolean isChained(List<RenameInfo> infos) {
      Set<String> onames = new HashSet<>();
      infos.forEach(info -> onames.add(info.getOldName()));
      return infos.stream().map(RenameInfo::getNewName).anyMatch(
         name -> onames.contains(name) || onames.contains(getAggregatedColumn(name)));
   }

   /**
    * Get letters for temporary names that no renamed column uses. They are letters of the Yi
    * script, because only a letter can be renamed everywhere in a script.
    *
    * @return the letters, or null if there are none left.
    */
   private static String getUnusedLetters(List<RenameInfo> columns) {
      for(char first = TEMP_FIRST; first + TEMP_LETTERS <= TEMP_LAST; first += TEMP_LETTERS) {
         StringBuilder letters = new StringBuilder();

         for(int i = 0; i < TEMP_LETTERS; i++) {
            letters.append((char) (first + i));
         }

         String used = letters.toString();

         if(columns.stream().allMatch(info -> StringUtils.containsNone(info.getOldName(), used) &&
            StringUtils.containsNone(info.getNewName(), used)))
         {
            return used;
         }
      }

      return null;
   }

   private static String getTemporaryName(String letters, int index) {
      StringBuilder name = new StringBuilder();

      for(int i = 0; i < TEMP_LENGTH; i++) {
         name.append(letters.charAt(index % letters.length()));
         index /= letters.length();
      }

      return name.toString();
   }

   /**
    * Get the column of a name like Sum(column), or null if it is not such a name.
    */
   public static String getAggregatedColumn(String name) {
      int left = name == null ? -1 : name.indexOf('(');
      return left > 0 && name.endsWith(")") &&
         AggregateFormula.getFormula(name.substring(0, left)) != null ?
         name.substring(left + 1, name.length() - 1) : null;
   }

   /**
    * Check if only the bookmarks are renamed, after all assets of the task.
    */
   boolean isBookmarksOnly() {
      return bookmarksOnly;
   }

   protected RenameDependencyInfo renameAutoDrills(Element doc, List<RenameInfo> rinfos) {
      return null;
   }

   protected boolean renameAutoDrill(Element doc, RenameInfo rinfo) {
      return false;
   }

   /**
    * Save assets.
    * @param storage
    * @param identifier  the asset identifier.
    * @param doc         the document after transformation.
    */
   private void saveAssets(IndexedStorage storage, String identifier, Document doc) {
      synchronized(storage) {
         storage.putDocument(identifier, doc, getAssetClassName(), asset.getOrgID());
      }
   }

   /**
    * @return asset sheet class name.
    */
   private String getAssetClassName() {
      if(asset.isWorksheet()) {
         return Worksheet.class.getName();
      }

      if(asset.isViewsheet()) {
         return Viewsheet.class.getName();
      }

      if(asset.isQuery()) {
         return XQueryWrapper.class.getName();
      }

      if(asset.isLogicModel()) {
         return XLogicalModel.class.getName();
      }

      if(asset.isPartition() || asset.getType().isExtendedPartition()) {
         return XPartition.class.getName();
      }

      if(asset.isDomain()) {
         return Domain.class.getName();
      }

      if(asset.isVPM()) {
         return VirtualPrivateModel.class.getName();
      }

      return null;
   }

   private RenameDependencyInfo renameSheets(Element doc, List<RenameInfo> infos, boolean isVS) {
      List<RenameInfo> causeRenameInfos  = new ArrayList<>();
      infos.stream()
         .forEach(info -> causeRenameInfos.addAll(renameSheet(doc, info, isVS)));

      return createRenameDependency(getIdentifier(), causeRenameInfos);
   }

   private String getIdentifier() {
      return asset.toIdentifier();
   }

   private List<RenameInfo> renameSheet(Element doc, RenameInfo info, boolean isVS) {
      if(isVS && info.isWorksheet() && (info.isTable() || info.isColumn())) {
         boolean renamed = isRenamedLevel(doc, info);
         renameLevel(doc, info, renamed);
         renameScripts(doc, info, renamed);
         renameOtherScripts(doc, info);

         return new ArrayList<>();
      }

      // rename depedency for vs
      if(isVS) {
         renameMV(info);

         // rename wentry/calc source for query/lm/ws
         // rename sourceinfo/selectiontable/bindinginfo for query/lm
         if(info.isSource() || info.isDataSource() || info.isDataSourceFolder()) {
            renameVSSource(doc, info);

            if(isWorksheetMove(info)) {
               renameQueryWorksheet(doc, info);
            }

            return new ArrayList<>();
         }
         else if(info.isFolder()) {
            renameWSEntrys(doc, info);

            return new ArrayList<>();
         }
         else if(info.isTable() && !info.isEntity()) {
            renameVSTable(doc, info);

            return new ArrayList<>();
         }
         else if(info.isHyperlink() || info.isBookmark()) {
            renameLink(doc, info);

            return new ArrayList<>();
         }
         else if(info.isEmbedViewsheet()) {
            renameEmbedVS(doc, info);

            return new ArrayList<>();
         }
         else if(info.isScriptFunction()) {
            renameScript(doc, info);

            return new ArrayList<>();
         }
      }
      // rename depedency for ws
      else {
         // rename sourceinfo for query/lm.
         // rename mirrorAssembly for ws.
         if(info.isSource() || info.isDataSource() || info.isDataSourceFolder() || info.isTableOption() || info.isAsset()) {
            renameWSSources(doc, info);

            if(info.isSqlTable()) {
               renameSQLSources(doc, info);
               renameTabularTableSources(doc, info);
            }

            if(info.isAsset()) {
               renameAutoDrill(doc, info);
            }

            return new ArrayList<>();
         }
         else if(info.isFolder()) {
            renameWSEntrys(doc, info);
            // fix source property
            renameWSSources(doc, info);

            return new ArrayList<>();
         }
         //rename auto drill
         else if(info.isAutoDrill() || info.isViewsheet()) {
            renameAutoDrill(doc, info);

            return new ArrayList<>();
         }
         else if(info.isScriptFunction()) {
            renameScript(doc, info);

            return new ArrayList<>();
         }
      }

      // rename by assembly/dateref only for column/entity.
      // other
      List<RenameInfo> causeRenameInfos = new ArrayList<>();
      renameSheet(doc, info, isVS, causeRenameInfos);

      if(causeRenameInfos.size() != 0) {
         causeRenameInfos.stream().forEach(rinfo -> rinfo.setParentRenameInfo(info));
      }

      return causeRenameInfos;
   }

   /**
    * Rename a table or column of a worksheet in a viewsheet, and in the viewsheets embedded in it.
    * Each of them has its own base, and only the bindings on the renamed worksheet are changed.
    */
   private void renameLevel(Element level, RenameInfo info, boolean renamed) {
      if(renamed && info.isTable()) {
         renameVSTable(level, info);
      }
      else if(renamed) {
         renameSheet(level, info, true, new ArrayList<>());
      }
      else if(info.isTable()) {
         // the group names its own worksheet
         renameVSCalcTableCellAssetNamedGroup(level, info);
      }

      NodeList assemblies = getChildNodes(level, ASSET_DEPEND_ELEMENTS);

      for(int i = 0; i < assemblies.getLength(); i++) {
         Element assembly = (Element) assemblies.item(i);

         if("Viewsheet".equals(DependencyTool.getVSAssemblyType(assembly))) {
            renameLevel(assembly, info, isRenamedLevel(assembly, info));
         }
      }
   }

   /**
    * Rename a worksheet table or column in the scripts of a viewsheet, once for the document.
    *
    * @param renamed <tt>true</tt> if the viewsheet is based on the renamed worksheet.
    */
   protected void renameScripts(Element doc, RenameInfo info, boolean renamed) {
   }

   /**
    * Rename a worksheet table in the <code>runQuery</code> calls of the scripts that
    * {@link #renameScripts} leaves out: onClick, calculated fields, formula cells and dynamic
    * values.
    */
   protected void renameOtherScripts(Element doc, RenameInfo info) {
   }

   /**
    * Check if a rename moves a worksheet to a name that its scripts must follow. A worksheet in
    * the recycle bin is deleted, and a new one may take its name.
    */
   static boolean isWorksheetMove(RenameInfo info) {
      if(!info.isWorksheet() || !info.isSource() || info.getOldName() == null ||
         info.getNewName() == null)
      {
         return false;
      }

      AssetEntry entry = AssetEntry.createAssetEntry(info.getNewName());
      return entry != null && entry.isWorksheet() &&
         !RecycleUtils.isInRecycleBin(entry.getPath());
   }

   /**
    * Point the <code>runQuery</code> calls of all scripts at the new name of a worksheet.
    */
   void renameQueryWorksheet(Element doc, RenameInfo info) {
      AssetEntry oentry = AssetEntry.createAssetEntry(info.getOldName());
      AssetEntry nentry = AssetEntry.createAssetEntry(info.getNewName());

      if(oentry == null || nentry == null) {
         return;
      }

      for(ViewsheetScripts.Script script : ViewsheetScripts.getScripts(doc)) {
         String text = script.getText();

         if(!text.contains("ws:")) {
            continue;
         }

         String ntext = ScriptTableRenamer.replaceLiterals(
            text, query -> getMovedQuery(query, oentry, nentry));

         if(!ntext.equals(text)) {
            script.setText(ntext);
         }
      }
   }

   /**
    * Get the <code>runQuery</code> argument for the new name of a worksheet, or null if the
    * argument doesn't name the worksheet or the new name can't be written in one.
    */
   private static String getMovedQuery(String query, AssetEntry oentry, AssetEntry nentry) {
      AssetEntry entry = ViewsheetScripts.getWorksheet(query, oentry.getOrgID());

      if(entry == null || !isSameEntry(entry, oentry)) {
         return null;
      }

      // ws:scope:path or ws:scope:path:table, a part with a colon is quoted
      String[] parts = Tool.splitWithDelim(query, ":", (char) 0);

      if(parts.length < 3) {
         return null;
      }

      String scope = parts[1];

      if(entry.getScope() != nentry.getScope() ||
         !Tool.equals(getUserName(entry), getUserName(nentry)))
      {
         scope = nentry.getScope() == AssetRepository.GLOBAL_SCOPE ?
            "global" : nentry.getUser().getName();
      }

      String path = parts[2];
      String quote = path.startsWith("\"") ? "\"" : path.startsWith("'") ? "'" : "";
      String table = parts.length > 3 ? query.substring(
         parts[0].length() + parts[1].length() + parts[2].length() + 2) : "";

      // quote the new name only if it is not read back without it
      for(String q : new String[] { quote, "", "'", "\"" }) {
         String nquery = parts[0] + ":" + scope + ":" + q + nentry.getPath() + q + table;
         AssetEntry result = ViewsheetScripts.getWorksheet(nquery, nentry.getOrgID());

         if(result != null && isSameEntry(result, nentry) &&
            Tool.equals(result.getProperty("table.name"), entry.getProperty("table.name")))
         {
            return nquery;
         }
      }

      return null;
   }

   /**
    * Rename a worksheet table or column in a script that is stored in the state of an assembly.
    *
    * @param names the names the viewsheet uses for something else.
    */
   protected void renameStateScript(Element script, RenameInfo info, boolean renamed,
                                    Set<String> names)
   {
   }

   /**
    * Get the names that the scripts of a viewsheet use for something else than a worksheet table.
    */
   protected Set<String> getScriptNames(Element sheet) {
      return Set.of();
   }

   /**
    * Get the names in the viewsheet of this transformer before the renames, or null if no scripts
    * were renamed.
    */
   protected Set<String> getScriptNames() {
      return null;
   }

   private void renameMV(RenameInfo info) {
      if(!info.isSource() && !info.isFolder()) {
         return;
      }

      MVManager manager = MVManager.getManager();
      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      List<MVDef> defs = manager.list(new String[]{ orgId });

      for(MVDef def : defs) {
         if((info.isSource() || info.isFolder()) && Tool.equals(def.getWsId(), info.oname)) {
            def.setChanged(true);
            def.setWsId(info.nname);
            def.getMetaData().setWsId(info.nname);
            manager.add(def);
         }
      }
   }

   protected void renameLink(Element relem, RenameInfo rinfo) {
   }

   protected void renameEmbedVS(Element relem, RenameInfo rinfo) {
   }

   private void renameSheet(Element doc, RenameInfo info, boolean isVS,
                            List<RenameInfo> causeRenameInfos)
   {
      NodeList assemblies = getChildNodes(doc, ASSET_DEPEND_ELEMENTS);

      Map<String, Set<Element>> wsMirrorAssemblyMap = new HashMap<>();

      for(int i = 0; i < assemblies.getLength(); i++) {
         Element assembly = (Element) assemblies.item(i);

         if(assembly == null) {
            continue;
         }

         String assmblyType = getVSAssemblyType(assembly);

         if("Viewsheet".equals(assmblyType) || isVS) {
            continue;
         }

         NodeList mirrors = getChildNodes(assembly, ".//mirrorAssembly");

         for(int j = 0; mirrors != null && j < mirrors.getLength(); j++) {
            Element mirror = (Element) mirrors.item(j);

            if(mirror == null) {
               continue;
            }

            String mirrorTargetName = getString(mirror, "./mirror");

            if(StringUtils.isEmpty(mirrorTargetName)) {
               continue;
            }

            wsMirrorAssemblyMap.compute(mirrorTargetName, (key, oldValue) -> {
               if(oldValue == null) {
                  oldValue = new HashSet<>();
               }

               oldValue.add(assembly);

               return oldValue;
            });
         }
      }

      for(int i = 0; i < assemblies.getLength(); i++) {
         Element assembly = (Element) assemblies.item(i);
         String assmblyType = DependencyTool.getVSAssemblyType(assembly);

         // For Embed Viewsheet
         if("Viewsheet".equals(assmblyType)) {
            // renameLevel() visits it for a worksheet
            if(!info.isWorksheet()) {
               renameSheet(assembly, info, true, causeRenameInfos);
            }
         }
         // For viewsheet binding query/lm/ws
         else if(isVS) {
            renameViewsheetAssembly(assembly, info);
         }
         // For worksheet binding query/lm/ws
         else {
            renameWorksheetAssembly(assembly, info, causeRenameInfos, assemblies,
               wsMirrorAssemblyMap);
         }
      }

      if(isVS) {
         renameVSCalcRefs(doc, info);
         renameVSAllAggrs(doc, info);
      }
   }

   /**
    * Transform vs calcfields expression. There is one allcalc element per table or model, and
    * only the one of the renamed column's or entity's own table or model is changed.
    */
   protected void renameVSCalcRefs(Element doc, RenameInfo info) {
      NodeList blocks = getChildNodes(doc, "./allcalc");

      for(int i = 0; i < blocks.getLength(); i++) {
         Element block = (Element) blocks.item(i);
         Element table = getChildNode(block, "./tname");

         if(table != null &&
            !Tool.equals(VSBookmarkRenamer.getColumnSource(info), Tool.getValue(table)))
         {
            continue;
         }

         NodeList expRefs = getChildNodes(block, "./values/value/dataRef/dataRef");

         for(int j = 0; j < expRefs.getLength(); j++) {
            renameExpressionRef((Element) expRefs.item(j), info, ":");
         }
      }
   }

   /**
    * Transform datarefs of all aggregates.
    */
   protected void renameVSAllAggrs(Element doc, RenameInfo info) {
      NodeList blocks = getChildNodes(doc, "./allaggr");

      for(int i = 0; i < blocks.getLength(); i++) {
         renameViewsheetAssembly((Element) blocks.item(i), info, true);
      }
   }

   // rename sourceinfo for query/lm.
   // rename mirrorAssembly for ws. to be override by ws
   protected void renameWSSources(Element doc, RenameInfo info) {
      if(info.isQuery() || info.isLogicalModel() || info.isPhysicalTable() ||
         info.isTabularSource() || info.isSqlTable() || info.isDataSource() && info.isCube())
      {
         StringBuilder builder = new StringBuilder();
         builder.append("//assemblies/oneAssembly/assembly/assemblyInfo/source/sourceInfo |");
         builder.append("//assemblies/oneAssembly/assembly/attachedAssembly/source/sourceInfo");

         NodeList list = getChildNodes(doc, builder.toString());

         for(int i = 0; i < list.getLength(); i++) {
            Element elem = (Element) list.item(i);
            renameWSSource(elem, info);
         }
      }
   }

   protected void renameSQLSources(Element doc, RenameInfo info) {
   }

   protected void renameTabularTableSources(Element doc, RenameInfo info) {
   }

   protected void replaceAssetAttr(Element elem, String oname, String nname) {
      String attr = Tool.getValue(elem);

      if(attr != null) {
         replaceCDATANode(elem, attr.replace(oname, nname));
      }
   }

   protected void renameCalcSource(Element doc, RenameInfo info) {
      // Only support calc for ws table and query/lm source.
      renameNodeValue(doc, info, "./allcalc/tname");
   }

   protected void renameAggrSource(Element doc, RenameInfo info) {
      renameNodeValue(doc, info, "./allaggr/tname");
   }

   private void renameNodeValue(Element doc, RenameInfo info, String path) {
      NodeList list = getChildNodes(doc, path);

      for(int i = 0; list != null && i < list.getLength(); i++) {
         Element tname = (Element) list.item(i);
         String val = Tool.getValue(tname);

         if(Tool.equals(val, info.getOldName())) {
            replaceCDATANode(tname, info.getNewName());
         }
      }
   }

   private void renameViewsheetAssembly(Element assembly, RenameInfo info) {
      renameViewsheetAssembly(assembly, info, false);
   }

   private void renameViewsheetAssembly(Element assembly, RenameInfo info, boolean isAllAggs) {
      // when info is table, Only go here when changing entity
      if(info.isTable()) {
         renameVSTable(assembly, info);
      }
      else if(info.isColumn()) {
         renameVSColumns(assembly, info, isAllAggs);
      }
   }

   private void renameWorksheetAssembly(Element assembly, RenameInfo info,
                                        List<RenameInfo> causeRenameInfos, NodeList assemblies)
   {
      renameWorksheetAssembly(assembly, info, causeRenameInfos, assemblies, null);
   }

   private void renameWorksheetAssembly(Element assembly, RenameInfo info,
                                        List<RenameInfo> causeRenameInfos,
                                        NodeList assemblies,
                                        Map<String, Set<Element>> wsMirrorAssemblyMap)
   {
      if(info.isTable()) {
         renameWSTable(assembly, info, causeRenameInfos, assemblies);
      }
      else if(info.isColumn()) {
         renameWSColumns(assembly, info, causeRenameInfos, assemblies, wsMirrorAssemblyMap);
      }
   }

   // To be oerride by children. Different source will override different values.
   // logicmodel, change source info and worksheet entry.
   // ws, only change worksheet entry.
   // query, change source info and worksheet entry.
   // the worksheet entry's ralation structure is different for lm/query and ws. So split them.
   protected void renameVSSource(Element doc, RenameInfo info) {
      if(!isSameVSSource0(doc, info)) {
         return;
      }

      // rename wentry for query/lm/ws
      // rename calcsource/sourceinfo/bindinginfo/seletiontable for query/lm
      renameWSEntrys(doc, info);
      renameCalcSource(doc, info);
      renameSourceInfos(doc, info);
      renameVSBindingInfos(doc, info);
   }

   protected void renameAssetEntry(Element elem, RenameInfo info) {
   }

   protected void renameWSSource(Element doc, RenameInfo info) {
   }

   // To be oerride by children. Different source will override different values.
   // logicmodel, its source will not save table name, but model name. So do nothing.
   // ws, its source name is table name, so change it to new.
   // query, there is no type to change table name, only change two type: source and column.
   protected void renameVSTable(Element table, RenameInfo info) {
   }

   protected void renameScript(Element doc, RenameInfo info) {
   }

   // only a worksheet has named groups
   protected void renameVSCalcTableCellAssetNamedGroup(Element doc, RenameInfo info) {
   }

   // query, do nothing. LM and ws, fix its table name and entity name.
   protected void renameWSTable(Element table, RenameInfo info,
                                List<RenameInfo> causeRenameInfos, NodeList assemblies)
   {
   }

   // fix column names.
   protected void renameWSColumns(Element assembly, RenameInfo info,
                                  List<RenameInfo> causeRenameInfos,
                                  NodeList assemblies,
                                  Map<String, Set<Element>> wsMirrorAssemblyMap)
   {
      renameWSColumns(assembly, info, causeRenameInfos, assemblies, wsMirrorAssemblyMap, false);
   }

   // fix column names.
   private void renameWSColumns(Element assembly, RenameInfo info,
                                List<RenameInfo> causeRenameInfos, NodeList assemblies,
                                Map<String, Set<Element>> wsMirrorAssemblyMap, boolean mirrorTable)
   {
      if(!isSameWSSource(assembly, info) && !mirrorTable) {
         return;
      }

      NodeList list = Tool.getChildNodesByTagName(assembly, "dataRef", true);
      boolean hasAlias = false;
      boolean renameSuccess = false;

      for(int j = 0; j < list.getLength(); j++){
         Element ref = (Element) list.item(j);

         if("inetsoft.uql.erm.ExpressionRef".equals(Tool.getAttribute(ref, "class"))) {
            renameExpressionRef(ref, info, ".");
         }
         else if(renameWSColumn(ref, info)) {
            renameSuccess = true;
            NodeList alias = getChildNodes(ref, "./alias");

            if(alias != null && alias.getLength() > 0 &&
               !StringUtils.isEmpty(Tool.getValue(alias.item(0))))
            {
               hasAlias = true;
            }
         }
      }

      if(!renameSuccess || hasAlias) {
         return;
      }

      String assemblyName = getAssemblyName(assembly);

      if(!StringUtils.isEmpty(assemblyName)) {
         RenameInfo rinfo = null;

         if(info.isColumn()) {
            rinfo = new RenameInfo(getWSColumnName(info, true),
               getWSColumnName(info, false), RenameInfo.ASSET | RenameInfo.COLUMN,
               getIdentifier(), assemblyName);
         }
         else if(info.isTable()) {
            rinfo = new RenameInfo(info.getOldName(),
               info.getNewName(), RenameInfo.ASSET | RenameInfo.TABLE,
               getIdentifier(), assemblyName);
         }

         causeRenameInfos.add(rinfo);
      }

      // Fix jointable on current table in current worksheet. Then fix its dependences by
      // causeRerenameInfo.Only process when no alias.
      renameJoinTables(assemblyName, info, causeRenameInfos, assemblies);

      // fix other table's expression column using this column
      renameDependExpressionRef(assemblies, info, assemblyName);

      renameVariableColumns(assemblyName, info, causeRenameInfos, assemblies);

      if(!StringUtils.isEmpty(assemblyName) && info.isColumn()) {
         String oldName = info.getOldName();
         String newName = info.getNewName();

         if(oldName == null || !oldName.contains(".") || newName == null ||
            !newName.contains("."))
         {
            return;
         }

         if(wsMirrorAssemblyMap != null && !StringUtils.isEmpty(assemblyName) &&
            wsMirrorAssemblyMap.get(assemblyName) != null)
         {
            String mirrorColumnOldName = assemblyName + oldName.substring(oldName.indexOf("."));
            String mirrorColumnNewName = assemblyName + newName.substring(newName.indexOf("."));
            RenameInfo mirrorRenameInfo = new RenameInfo(mirrorColumnOldName, mirrorColumnNewName,
               RenameInfo.ASSET | RenameInfo.COLUMN, getIdentifier(), assemblyName);
            Set<Element> mirrorAssemblies = wsMirrorAssemblyMap.get(assemblyName);

            for(Element mirrorAssembly : mirrorAssemblies) {
               renameWSColumns(mirrorAssembly, mirrorRenameInfo, causeRenameInfos, assemblies,
                  wsMirrorAssemblyMap, true);
            }
         }
      }
   }

   private void renameVariableColumns(String assemblyName, RenameInfo info,
                                      List<RenameInfo> causeRenameInfos, NodeList assemblies)
   {
      if(assemblies == null) {
         return;
      }

      for(int i = 0; i < assemblies.getLength(); i++) {
         Element assembly = (Element) assemblies.item(i);
         String name = getAssemblyName(assembly);

         if(Tool.equals(assemblyName, name)) {
            continue;
         }

         String className = assembly.getAttribute("class");

         if(className.indexOf("DefaultVariableAssembly") == -1) {
            continue;
         }

         renameVariableColumn(assembly, assemblyName, info, causeRenameInfos);
      }
   }

   private void renameVariableColumn(Element assembly, String assemblyName, RenameInfo info,
                                      List<RenameInfo> causeRenameInfos)
   {
      Element variable = Tool.getChildNodeByTagName(assembly, "variable");
      Element table = Tool.getChildNodeByTagName(variable, "tableAssembly");
      String tname = Tool.getValue(table);

      if(!Tool.equals(assemblyName, tname)) {
         return;
      }

      NodeList list = getChildNodes(variable, ".//dataRef");
      String oname = info.getOldName();
      String nname = info.getNewName();

      for(int i = 0; i < list.getLength(); i++){
         Element ref = (Element) list.item(i);

         renameWSColumn(ref, info);
      }
   }

   /**
    * fix other table's expression column using this column
    * @param assemblies all assemblies in ws
    * @param info rename info
    * @param assemblyName current rename assembly
    */
   protected void renameDependExpressionRef(NodeList assemblies, RenameInfo info,
                                            String assemblyName)
   {
      // no op
   }

   private void renameJoinTables(String assemblyName, RenameInfo info,
                                 List<RenameInfo> causeRenameInfos, NodeList assemblies)
   {
      if(assemblies == null) {
         return;
      }

      for(int i = 0; i < assemblies.getLength(); i++) {
         Element assembly = (Element) assemblies.item(i);
         String name = getAssemblyName(assembly);

         if(Tool.equals(assemblyName, name)) {
            continue;
         }

         String className = assembly.getAttribute("class");

         if(className.indexOf("RelationalJoinTableAssembly") == -1) {
            continue;
         }

         renameJoinTable(assemblyName, assembly, info, causeRenameInfos);
         renameOperators(assembly, info);
      }
   }

   private void renameJoinTable(String assemblyName, Element assembly, RenameInfo info,
                                List<RenameInfo> causeRenameInfos)
   {
      NodeList list = Tool.getChildNodesByTagName(assembly, "dataRef", true);
      boolean renameSuccess = false;
      boolean hasAlias = false;
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(oname.contains(".")) {
         oname = oname.substring(oname.lastIndexOf('.') + 1);
      }

      if(nname.contains(".")) {
         nname = nname.substring(nname.lastIndexOf('.') + 1);
      }

      RenameInfo ninfo = new RenameInfo(oname, nname, info.getType());

      for(int j = 0; j < list.getLength(); j++){
         Element ref = (Element) list.item(j);

         if(renameJoinTableColumn(assemblyName, ref, ninfo) && !hasSqlAlias(ref)) {
            renameSuccess = true;
            NodeList alias = getChildNodes(ref, "./alias");

            if(alias != null && alias.getLength() > 0 &&
               !StringUtils.isEmpty(Tool.getValue(alias.item(0))))
            {
               hasAlias = true;
            }
         }
      }

      if(!renameSuccess || hasAlias) {
         return;
      }

      String joinName = getAssemblyName(assembly);

      if(!StringUtils.isEmpty(assemblyName)) {
         causeRenameInfos.add(new RenameInfo(getWSColumnName(ninfo, true),
            getWSColumnName(ninfo, false), RenameInfo.ASSET | RenameInfo.COLUMN,
            getIdentifier(), joinName));
      }
   }

   private void renameOperators(Element assembly, RenameInfo info) {
      NodeList list = getChildNodes(assembly,  "./assemblyInfo/operators/pairOperator" +
              "/tableAssemblyOperator/operator");

      if(list.getLength() == 0) {
         return;
      }

      for(int j = 0; j < list.getLength(); j++) {
         Element ref = (Element) list.item(j);
         Element leftColumn = getChildNode(ref, "./leftColumn/dataRef/dataRef");

         if(leftColumn != null) {
            renameLeftRightColumn(leftColumn, info);
         }

         Element rightColumn = getChildNode(ref, "./rightColumn/dataRef/dataRef");

         if(rightColumn != null) {
            renameLeftRightColumn(rightColumn, info);
         }
      }
   }

   private void renameLeftRightColumn(Element node, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      String oentity = null;

      if(oname.contains(".")) {
         oentity = oname.substring(0, oname.lastIndexOf('.'));
         oname = oname.substring(oname.lastIndexOf('.') + 1);
      }

      if(nname.contains(".")) {
         nname = nname.substring(nname.lastIndexOf('.') + 1);
      }

      String ottr = Tool.getAttribute(node, "attribute");
      String oen = Tool.getAttribute(node, "entity");

      if(Tool.equals(oentity, oen) && Tool.equals(ottr, oname)) {
         node.setAttribute("attribute", nname);

         replaceChildValue(node, "view", oname, nname, false);
      }
   }

   /**
    * Bug #44952. When sql alias exists in the column, rename info should not be passed
    * to join table, because join table uses sqlAlias.
    *
    * <dataRef class="inetsoft.uql.asset.DateRangeRef" ...>
    *    <dataRef class="inetsoft.uql.erm.AttributeRef"
    *       entity="Order Details" attribute="Date2222222222">
    *    ...
    *    </dataRef>
    *    <attribute>
    *       <![CDATA[ Year ]]>
    *    </attribute>
    * </dataRef>
    */
   private boolean hasSqlAlias(Element ref) {
      Node parentNode = ref.getParentNode();
      NodeList sqlAlias = null;

      if(parentNode != null) {
         sqlAlias = Tool.getChildNodesByTagName(parentNode, "attribute");
      }

      return sqlAlias != null && sqlAlias.getLength() == 1;
   }

   private boolean renameJoinTableColumn(String assemblyName, Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      String oattr = Tool.getAttribute(elem, "attribute");
      String oentity = Tool.getAttribute(elem, "entity");

      if(Tool.equals(assemblyName, oentity) && Tool.equals(oname, oattr)) {
         replaceAttribute(elem, "attribute", oname, nname, true);
         replaceChildValue(elem, "view", oname, nname, false);

         return true;
      }

      return false;
   }

   private String getAssemblyName(Element assembly) {
      NodeList assemblyNameEle = getChildNodes(assembly, "./assemblyInfo/name");
      String assemblyName = null;

      if(assemblyNameEle != null && assemblyNameEle.getLength() == 1) {
         assemblyName = Tool.getValue(assemblyNameEle.item(0));
      }

      return assemblyName;
   }

   protected boolean renameWSColumn(Element elem, RenameInfo info) {
      return false;
   }

   protected void renameVSColumns(Element assembly, RenameInfo info) {
      renameVSColumns(assembly, info, false);
   }

   protected void renameVSColumns(Element assembly, RenameInfo info, boolean isAllAggs) {
      renameVSColumns(assembly, info, isAllAggs, false);
   }

   /**
    * @param isBookMark <tt>true</tt> for a bookmark state whose source is checked already.
    */
   protected void renameVSColumns(Element assembly, RenameInfo info, boolean isAllAggs,
                                  boolean isBookMark)
   {
      if(!isSameVSSource(assembly, info, isAllAggs) && !isBookMark) {
         return;
      }

      // the names of the freehand cells before the cell bindings are renamed
      Map<Element, List<String>> cellNames = getLinkedCellNames(assembly);

      renameDataRefs(assembly, info);
      renameBindingInfos(assembly, info);
      renameCellBindings(assembly, info);
      renameHyperlinkFields(assembly, info, cellNames);
      renameTablePaths(assembly, info);
      renameSelectionMeasureValue(assembly, info);
      renameVSFieldValue(assembly, info);
      renameSelectionColumnValue(assembly, info);
      renameChoiceQueryValue(assembly, info);
   }

   /**
    * Rename the fields that the hyperlink parameters take their values from. The values of the
    * constant parameters (ParameterField2) are not names and are kept.
    *
    * @param cellNames the cell names of the freehand tables before the rename, by assembly info.
    */
   protected void renameHyperlinkFields(Element assembly, RenameInfo info,
                                        Map<Element, List<String>> cellNames)
   {
      NodeList list = getChildNodes(assembly, ".//Hyperlink/ParameterField");

      if(list.getLength() == 0) {
         return;
      }

      UnaryOperator<String> rename = getColumnRename(info);
      Map<Element, Map<String, String>> cellRenames = new HashMap<>();
      cellNames.forEach((assemblyInfo, names) ->
         cellRenames.put(assemblyInfo, getCellRenames(assemblyInfo, names)));

      for(int i = 0; i < list.getLength(); i++) {
         Element param = (Element) list.item(i);
         String field = Tool.getAttribute(param, "Field");

         if(field == null) {
            continue;
         }

         Map<String, String> cells = getCellRenamesOf(param, cellRenames);
         // a field of a freehand table is the name of a cell, not of a column
         String nfield = cells != null ?
            cells.getOrDefault(field, field) : renameFullName(param, info, field, rename);

         if(!nfield.equals(field)) {
            if(field.equals(Tool.getAttribute(param, "Label"))) {
               param.setAttribute("Label", nfield);
            }

            param.setAttribute("Field", nfield);
         }
      }
   }

   private static Map<String, String> getCellRenamesOf(Node node,
                                                       Map<Element, Map<String, String>> renames)
   {
      while(node != null) {
         Map<String, String> cells = renames.get(node);

         if(cells != null) {
            return cells;
         }

         node = node.getParentNode();
      }

      return null;
   }

   /**
    * Get the runtime names of the cells of the freehand tables which have hyperlink parameters.
    */
   private Map<Element, List<String>> getLinkedCellNames(Element assembly) {
      NodeList list = getChildNodes(assembly, ".//assemblyInfo[tableLayout]");
      Map<Element, List<String>> names = new LinkedHashMap<>();

      for(int i = 0; i < list.getLength(); i++) {
         Element assemblyInfo = (Element) list.item(i);

         if(getChildNodes(assemblyInfo, ".//Hyperlink/ParameterField").getLength() > 0) {
            TableLayout layout = parseTableLayout(assemblyInfo);

            // without the names of the cells no field of the table can be renamed
            names.put(assemblyInfo, layout == null ? List.of() : getCellNames(layout));
         }
      }

      return names;
   }

   /**
    * Get the cell names which were changed by the renames of the cell bindings. A name given to
    * a cell by the user is not changed, even if it is the name of the renamed column.
    */
   private Map<String, String> getCellRenames(Element assemblyInfo, List<String> onames) {
      if(onames.isEmpty()) {
         return Map.of();
      }

      TableLayout layout = parseTableLayout(assemblyInfo);
      List<String> nnames = layout == null ? onames : getCellNames(layout);
      Map<String, String> renames = new HashMap<>();
      Set<String> found = new HashSet<>();

      for(int i = 0; i < Math.min(onames.size(), nnames.size()); i++) {
         String oname = onames.get(i);

         // the first cell of a name is the one that is read
         if(oname != null && nnames.get(i) != null && found.add(oname)) {
            renames.put(oname, nnames.get(i));
         }
      }

      // a header text is read before a cell of the same name
      for(int c = 0; layout != null && layout.getRowCount() > 0 && c < layout.getColCount(); c++) {
         CellBinding binding = layout.getCellBinding(0, c);

         if(binding != null && binding.getType() == CellBinding.BIND_TEXT) {
            renames.remove(binding.getValue());
         }
      }

      return renames;
   }

   private static List<String> getCellNames(TableLayout layout) {
      List<String> names = new ArrayList<>();

      for(int r = 0; r < layout.getRowCount(); r++) {
         for(int c = 0; c < layout.getColCount(); c++) {
            TableCellBinding binding = (TableCellBinding) layout.getCellBinding(r, c);
            names.add(binding == null ? null : layout.getRuntimeCellName(binding));
         }
      }

      return names;
   }

   private TableLayout parseTableLayout(Element assemblyInfo) {
      try {
         TableLayout layout = new TableLayout();
         layout.parseXML(Tool.getChildNodeByTagName(assemblyInfo, "tableLayout"));
         return layout;
      }
      catch(Exception e) {
         LOG.warn("Failed to read a freehand table layout of {}, its hyperlink parameters " +
                     "are not renamed", asset, e);
         return null;
      }
   }

   /**
    * Get the function that gives a column its new name, or the same name if it is not renamed.
    */
   protected UnaryOperator<String> getColumnRename(RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      return oname == null || nname == null ?
         UnaryOperator.identity() : name -> name.equals(oname) ? nname : name;
   }

   /**
    * Rename the column in a name like column, Sum(column), Year(column), DataGroup(column), the
    * name of a measure with a calculator like "Running Sum: Sum(column)", or of a measure used
    * twice like Sum(column).1. A real column or a calculated field with the whole name is not
    * taken for a wrapped column.
    */
   private String renameFullName(Element elem, RenameInfo info, String name,
                                 UnaryOperator<String> rename)
   {
      String nname = rename.apply(name);

      if(!nname.equals(name)) {
         return nname;
      }

      nname = renameWrappedColumn(name, rename);
      return nname.equals(name) || !isAggregateOfRenamed(elem, info, name) ? name : nname;
   }

   private static String renameWrappedColumn(String name, UnaryOperator<String> rename) {
      Matcher duplicate = DUPLICATE_NAME.matcher(name);

      if(duplicate.matches()) {
         String base = duplicate.group(1);
         String nbase = renameWrappedColumn(base, rename);
         return nbase.equals(base) ? name : nbase + duplicate.group(2);
      }

      if(CALCULATOR_NAME.matcher(name).lookingAt()) {
         return renameCalculatedColumn(name, rename);
      }

      int left = name.indexOf('(');

      if(left <= 0 || !name.endsWith(")")) {
         return name;
      }

      String function = name.substring(0, left);
      String args = name.substring(left + 1, name.length() - 1);
      AggregateFormula formula = AggregateFormula.getFormula(function);
      String nargs = args;

      if(formula == null) {
         boolean grouped = DATE_GROUP_NAMES.contains(function) ||
            !NamedRangeRef.getBaseName(name).equals(name);
         nargs = grouped ? rename.apply(args) : args;
      }
      else if(formula.isTwoColumns() && args.contains(", ")) {
         // a column name may have a comma, so try every place
         for(int i = args.indexOf(", "); i >= 0 && nargs.equals(args); i = args.indexOf(", ", i + 1))
         {
            String first = args.substring(0, i);
            String second = args.substring(i + 2);
            nargs = rename.apply(first) + ", " + rename.apply(second);
         }
      }
      else if(formula.hasN() && args.matches("(?s).*, \\d+")) {
         int comma = args.lastIndexOf(", ");
         nargs = rename.apply(args.substring(0, comma)) + args.substring(comma);
      }
      else {
         nargs = rename.apply(args);
      }

      return nargs.equals(args) ? name : function + "(" + nargs + ")";
   }

   /**
    * Rename the measure after the prefix of a calculator. The prefix is kept as it is, also a
    * dimension in it, because the calculator keeps its own dimension name in a rename.
    */
   private static String renameCalculatedColumn(String name, UnaryOperator<String> rename) {
      // the dimension in the prefix may have a colon too, so try every place
      for(int i = name.indexOf(": "); i >= 0; i = name.indexOf(": ", i + 1)) {
         String measure = name.substring(i + 2);
         String nmeasure = rename.apply(measure);

         if(nmeasure.equals(measure)) {
            nmeasure = renameWrappedColumn(measure, rename);
         }

         if(!nmeasure.equals(measure)) {
            return name.substring(0, i + 2) + nmeasure;
         }
      }

      return name;
   }

   private void renameSelectionColumnValue(Element assembly, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      String assemblyClass = Tool.getAttribute(assembly, "class");

      if("inetsoft.uql.viewsheet.SliderVSAssembly".equals(assemblyClass) ||
         "inetsoft.uql.viewsheet.SpinnerVSAssembly".equals(assemblyClass) ||
         "inetsoft.uql.viewsheet.RadioButtonVSAssembly".equals(assemblyClass) ||
         "inetsoft.uql.viewsheet.ComboBoxVSAssembly".equals(assemblyClass) ||
         "inetsoft.uql.viewsheet.CheckBoxVSAssembly".equals(assemblyClass) ||
         "inetsoft.uql.viewsheet.TextInputVSAssembly".equals(assemblyClass))
      {
         Element columnValue = getChildNode(assembly, "./assemblyInfo/columnValue");
         String value = Tool.getValue(columnValue);

         if(Tool.equals(value, oname)) {
            replaceCDATANode(columnValue, nname);
         }
      }

      if("inetsoft.uql.viewsheet.SelectionTreeVSAssembly".equals(assemblyClass)) {
         NodeList list = getChildNodes(assembly,
            "./assemblyInfo/parentID | ./assemblyInfo/parentValue | ./assemblyInfo/id | ./assemblyInfo/childValue |" +
               " ./assemblyInfo/label | ./assemblyInfo/labelValue | ./assemblyInfo/measure | " +
               "./assemblyInfo/measureValue");
         String oentityPrefix = null;
         String nentityPrefix = null;

         if(info.isEntity()) {
            oentityPrefix = info.getOldName() + ":";
            nentityPrefix = info.getNewName() + ":";
         }

         if(info.isLogicalModel() && info.isColumn() && !Tool.isEmptyString(info.getTable())) {
            String table = info.getTable();
            String oldPrefix = table + ".";
            String newPrefix = table + ":";

            if(oname.startsWith(oldPrefix)) {
               oname = newPrefix + oname.substring(oldPrefix.length());
            }

            if(nname.startsWith(oldPrefix)) {
               nname = newPrefix + nname.substring(oldPrefix.length());
            }
         }

         for(int i = 0; i < list.getLength(); i++) {
            Element elem = (Element) list.item(i);
            String value = Tool.getValue(elem);

            if(info.isEntity() && value != null && value.startsWith(oentityPrefix)) {
               replaceCDATANode(elem, value.replace(oentityPrefix, nentityPrefix));
            }
            else {
               if(Tool.equals(Tool.getValue(elem), oname)) {
                  replaceCDATANode(elem, nname);
               }
            }
         }
      }
   }

   private void renameVSFieldValue(Element assembly, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      NodeList fields = getChildNodes(assembly, ".//VSFieldValue[@fieldName]");

      for(int i = 0; i < fields.getLength(); i++) {
         Element fieldValue = (Element) fields.item(i);
         replaceAttribute(fieldValue, "fieldName", oname, nname, true);
      }
   }

   private void renameChoiceQueryValue(Element assembly, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      NodeList fields = getChildNodes(assembly, "./assemblyInfo/conditions/condition/condition_data");

      for(int i = 0; i < fields.getLength(); i++) {
         Element fieldValue = (Element) fields.item(i);

         if(fieldValue != null &&
            Tool.getAttribute(fieldValue, "fieldname") != null &&
            Tool.getAttribute(fieldValue,"fieldname").contains("]:[" + oname))
         {
            replaceAttribute(fieldValue, "fieldname", oname, nname, false);
         }
      }
   }

   protected void renameSelectionMeasureValue(Element assembly, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      NodeList measures = getChildNodes(assembly, "./assemblyInfo/measure");

      for(int i = 0; i < measures.getLength(); i++) {
         Element measure = (Element)measures.item(i);
         String cval = Tool.getValue(measure);

         if(Tool.equals(cval, oname)) {
            replaceCDATANode(measure, nname);
         }
      }

      NodeList measureValues = getChildNodes(assembly, "./assemblyInfo/measureValue");

      for(int i = 0; i < measureValues.getLength(); i++) {
         Element measureValue = (Element)measureValues.item(i);
         String cval = Tool.getValue(measureValue);

         if(Tool.equals(cval, oname)) {
            replaceCDATANode(measureValue, nname);
         }
      }
   }

   // check for column and entity.
   boolean isSameVSSource(Element elem, RenameInfo info, boolean isAllAggs) {
      // For rename column and entity, should check source is the same or not. Others no need.
      if(!info.isColumn() && !info.isEntity()) {
         return true;
      }

      String assmblyType = getVSAssemblyType(elem);
      String source = info.isWorksheet() ?  info.getTable() : info.getSource();

      if("ChartVSAssembly".equals(assmblyType) || "CrosstabVSAssembly".equals(assmblyType) ||
         "CalcTableVSAssembly".equals(assmblyType) || "TableVSAssembly".equals(assmblyType) ||
         "EmbeddedTableVSAssembly".equals(assmblyType))
      {
         return Tool.equals(source, getString(elem, "./assemblyInfo/sourceInfo/source/text()"));
      }
      else if("GaugeVSAssembly".equals(assmblyType) || "ImageVSAssembly".equals(assmblyType)
         || "TextVSAssembly".equals(assmblyType) || "CylinderVSAssembly".equals(assmblyType) ||
         "ThermometerVSAssembly".equals(assmblyType) ||
         "SlidingScaleVSAssembly".equals(assmblyType))
      {
         return Tool.equals(source, getString(elem, "./assemblyInfo/bindingInfo/table/text()"));
      }
      else if("SelectionListVSAssembly".equals(assmblyType) || "SliderVSAssembly".equals(assmblyType) ||
         "CalendarVSAssembly".equals(assmblyType) || "SelectionTreeVSAssembly".equals(assmblyType) ||
         "TimeSliderVSAssembly".equals(assmblyType) || "CurrentSelectionVSAssembly".equals(assmblyType) ||
         "SpinnerVSAssembly".equals(assmblyType) || "RadioButtonVSAssembly".equals(assmblyType) ||
         "ComboBoxVSAssembly".equals(assmblyType) || "CheckBoxVSAssembly".equals(assmblyType) ||
         "TextInputVSAssembly".equals(assmblyType))
      {
         return Tool.equals(source, getString(elem, "./assemblyInfo/firstTable/text()")) ||
            Tool.equals(source, getString(elem, "./assemblyInfo/table/text()")) ||
            Tool.equals(source, getString(elem, "./assemblyInfo/bindingInfo/table/text()")) ||
            Tool.equals(source, getString(elem, "./assemblyInfo/additionalTables/table/text()"));
      }
      else if(isAllAggs) {
         return Tool.equals(source, getString(elem, "./tname/text()"));
      }

      return false;
   }

   // Check for data source and source. Only check for query and model, for ws, it will have
   // identity as oname and nname, so it can compare rightly.
   // For query and model, if set the same rename info to one source, it will change wrong:
   // such as:    query1    send two rename info(query1 -> query11), it will change to query111.
   // add to this check to avoid this.
   protected boolean isSameVSSource0(Element doc, RenameInfo info) {
      if(!info.isSource() && !info.isDataSource() || info.isWorksheet() ||
         info.isCube() && info.isLogicalModel())
      {
         return true;
      }

      String source = null;

      if(info.isSource()) {
         source = info.getOldName();
      }
      else if(info.isDataSource()) {
         source = info.getSource();
      }

      NodeList list = getChildNodes(doc, "./worksheetEntry/assetEntry | ./assemblies/oneAssembly/assembly/worksheetEntry/assetEntry");

      for(int i = 0; i < list.getLength(); i++) {
         if(list.item(i) instanceof Element) {
            Element elem = (Element) list.item(i);

            Element pathNode = Tool.getChildNodeByTagName(elem, "path");
            String path = Tool.getValue(pathNode);
            String[] paths = path.split("/");
            final List<String> allTableTypes = new ArrayList<>(Arrays.asList(
               "EXTERNAL TABLE", "TABLE", "VIEW", "SYNONYM", "ALIAS",
               "MATERIALIZED VIEW", "BASE TABLE", "PARTITIONED TABLE"));
            String type = null;
            int tableIdx = -1;

            for(String tableType : allTableTypes) {
               tableIdx = path.indexOf("/" + tableType + "/");

               if(tableIdx >= 0) {
                  type = tableType;
                  break;
               }
            }

            String databaseTable = null;

            if(tableIdx >= 0) {
               databaseTable = path.substring(tableIdx + type.length() + 2).replace("/", ".");
            }

            if(databaseTable != null && Tool.equals(source, databaseTable) || paths.length > 0 &&
               Tool.equals(source, paths[paths.length - 1]))
            {
               return true;
            }
         }
      }

      return false;
   }

   private String getVSAssemblyType(Element elem) {
      if(elem == null) {
         return null;
      }

      String className = elem.getAttribute("class");

      if(className == null) {
         return null;
      }

      int lastIndex = className.lastIndexOf('.');

      if(lastIndex < 0 || lastIndex >= className.length() - 1) {
         return className;
      }
      else {
         return className.substring(lastIndex + 1, className.length());
      }
   }

   protected boolean isSameWSSource(Element elem, RenameInfo info) {
      return DependencyTool.isSameWorkSheetSource(elem, info);
   }

   /**
    * Transform expression.
    */
   protected void renameExpressionRef(Element elem, RenameInfo info, String spliter) {
   }

   /**
    * Transform expression.
    */
   protected void transformExpression(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(oname == null || nname == null) {
         return;
      }

      String content = Tool.getValue(elem);

      if(content == null) {
         return;
      }

      boolean entity = info.isEntity();
      boolean changed = false;

      // for expression:
      // vs: field['formula([Customer:Address], ...)']
      String field = "[" + oname + (entity ? "" : "]");
      String nfield = "[" + nname + (entity ? "" : "]");

      if(content.indexOf(field) != -1) {
         content = Tool.replaceAll(content, field, nfield);
         changed = true;
      }

      // for expression:
      // vs: field['Customer:Region']
      // ws: field['Order.Discount']
      // A script expression gets the quote that keeps it valid JS, field["Customer's Total"].
      // A SQL expression keeps field['...'], the only form the SQL push-down reads (Bug #86280).
      boolean script = !entity && isScriptExpression(elem);
      field = "field['" + oname + (entity ? "" : "']");
      nfield = script ? "field" + ScriptRefQuoting.bracket(nname, '\'') :
         "field['" + nname + (entity ? "" : "']");

      if(content.indexOf(field) != -1) {
         content = Tool.replaceAll(content, field, nfield);
         changed = true;
      }

      // the formula editor writes field["Customer's Total"] for a name with a single quote
      field = "field[\"" + oname + (entity ? "" : "\"]");
      nfield = entity ? "field[\"" + nname : "field" + ScriptRefQuoting.bracket(nname, '"');

      if(!oname.equals(nname) && content.indexOf(field) != -1) {
         content = Tool.replaceAll(content, field, nfield);
         changed = true;
      }

      if(changed) {
         replaceCDATANode(elem, content);
      }
   }

   /**
    * Check if an expression element is a script expression, i.e. the column or calculated field
    * that holds it has the sql option off. The option is written only when it is off.
    */
   private static boolean isScriptExpression(Element elem) {
      Node parent = elem.getParentNode();

      return parent instanceof Element && "dataRef".equals(((Element) parent).getTagName()) &&
         "false".equals(((Element) parent).getAttribute("sql"));
   }

   // To be override by logic model, query and ws, only change attribute and view data.
   protected void renameVSColumn(Element elem, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(Tool.equals(oname, Tool.getAttribute(elem, "attribute"))) {
         replaceAttribute(elem, "attribute", oname, nname, true);
      }

      Element attrRef = Tool.getChildNodeByTagName(elem, "attribute");

      if(attrRef != null) {
         replaceChildValue(elem, "attribute", oname, nname, true);
      }

      Element refVal = Tool.getChildNodeByTagName(elem, "refValue");

      if(refVal != null) {
         // fix VSAggregate
         if(Tool.equals(oname, Tool.getValue(refVal))) {
            replaceChildValue(elem, "refValue", oname, nname, true);
            replaceChildValue(elem, "refRValue", oname, nname, true);
            replaceChildValue(elem, "fullName", oname, nname, false);
            replaceChildValue(elem, "oriFullName", oname, nname, false);
            replaceChildValue(elem, "view", oname, nname, false);
         }
      }

      Element secondaryVal = Tool.getChildNodeByTagName(elem, "secondaryValue");

      if(secondaryVal != null) {
         // fix VSAggregate secondaryColumn
         if(Tool.equals(oname, Tool.getValue(secondaryVal))) {
            replaceChildValue(elem, "secondaryValue", oname, nname, true);
            replaceChildValue(elem, "secondaryRValue", oname, nname, true);
            replaceChildValue(elem, "fullName", oname, nname, false);
            replaceChildValue(elem, "oriFullName", oname, nname, false);
         }
      }

      Element viewElem = Tool.getChildNodeByTagName(elem, "view");

      if(viewElem != null) {
         if(Tool.equals(oname, Tool.getValue(viewElem))) {
            replaceChildValue(elem, "view", oname, nname, false);
         }
      }

      Element groupVal = Tool.getChildNodeByTagName(elem, "groupValue");

      if(groupVal != null) {
         // fix VSDimensionRef
         if(Tool.equals(oname, Tool.getValue(groupVal))) {
            replaceChildValue(elem, "groupValue", oname, nname, true);
            replaceChildValue(elem, "groupRValue", oname, nname, true);
            replaceChildValue(elem, "view", oname, nname, false);
         }
      }

      Element rankVal = Tool.getChildNodeByTagName(elem, "rankingColValue");

      if(rankVal != null) {
         String rank = Tool.getValue(rankVal);

         // fix ranking. The wrapped names go in their own locals so that the sort-by block
         // below still matches against the original column name.
         if(Tool.equals(oname, rank)) {
            replaceChildValue(elem, "rankingColValue", oname, nname, true);
            replaceChildValue(elem, "rankingColRValue", oname, nname, true);
         }
         else if(rank != null && rank.indexOf("(" + oname + ")") != -1) {
            String ro = "(" + oname + ")";
            String rn = "(" + nname + ")";
            replaceChildValue(elem, "rankingColValue", ro, rn, false);
            replaceChildValue(elem, "rankingColRValue", ro, rn, false);
         }
         else if(rank != null && rank.indexOf("(" + oname + ",") != -1) {
            String ro = "(" + oname + ",";
            String rn = "(" + nname + ",";
            replaceChildValue(elem, "rankingColValue", ro, rn, false);
            replaceChildValue(elem, "rankingColRValue", ro, rn, false);
         }
         else if(rank != null && rank.indexOf(", " + oname + ")") != -1) {
            String ro = ", " + oname + ")";
            String rn = ", " + nname + ")";
            replaceChildValue(elem, "rankingColValue", ro, rn, false);
            replaceChildValue(elem, "rankingColRValue", ro, rn, false);
         }
      }

      Element sortVal = Tool.getChildNodeByTagName(elem, "sortByColValue");

      if(sortVal != null) {
         String sort = Tool.getValue(sortVal);

         // fix sort
         if(Tool.equals(oname, sort)) {
            replaceChildValue(elem, "sortByColValue", oname, nname, true);
            replaceChildValue(elem, "sortByColRValue", oname, nname, true);
         }
         else if(sort != null && sort.indexOf("(" + oname + ")") != -1) {
            replaceChildValue(elem, "sortByColValue", oname, nname, false);
            replaceChildValue(elem, "sortByColRValue", oname, nname, false);
         }
      }
   }

   // To be override by logic model, query and ws, only change column value and view data.
   protected void renameVSBinding(Element binding, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      // an empty column2Value would otherwise match a missing old name
      if(oname == null || nname == null) {
         return;
      }

      // for query and model, change source name, for ws, change table name.
      if(info.isSource() || info.isTable()) {
         replaceChildValue(binding, "table", oname, nname, true);
      }
      else if(info.isColumn()) {
         Element col = Tool.getChildNodeByTagName(binding, "columnValue");
         String cval = Tool.getValue(col);

         if(Tool.equals(cval, oname)) {
            replaceCDATANode(col, nname);
            replaceChildValue(binding, "view", oname, nname, true);
         }

         Element col2 = Tool.getChildNodeByTagName(binding, "column2Value");
         String val2 = Tool.getValue(col2);

         if(Tool.equals(val2, oname)) {
            replaceCDATANode(col2, nname);
         }
      }
   }

   protected void renameWSEntrys(Element doc, RenameInfo info) {
      NodeList list = getChildNodes(doc, "//worksheetEntry/assetEntry | //assemblies/oneAssembly/assembly/worksheetEntry/assetEntry");

      for(int i = 0; i < list.getLength(); i++) {
         renameAssetEntry((Element) list.item(i), info);
      }
   }

   protected String getVSSourcePath() {
      return "./assemblyInfo/sourceInfo/source |" +
            "./state_calctable/assemblyInfo/sourceInfo/source |" +
            "./assemblyInfo/firstTable |" +
            "./oneAssembly/assembly/assemblyInfo/firstTable | " +
            "./assemblyInfo/bindingInfo/table | " +
            "./state_table |" +
            "./allcalc/tname |" +
            "./assemblies/oneAssembly/assembly/assemblyInfo/sourceInfo/source |" +
            "./assemblies/oneAssembly/assembly/state_calctable/assemblyInfo/sourceInfo/source |" +
            "./assemblies/oneAssembly/assembly/assemblyInfo/firstTable |" +
            "./assemblies/oneAssembly/assembly/oneAssembly/assembly/assemblyInfo/firstTable | " +
            "./assemblies/oneAssembly/assembly/assemblyInfo/bindingInfo/table | " +
            "./assemblies/oneAssembly/assembly/state_table";
   }

   protected void renameSourceInfos(Element doc, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(info.isSource() || info.isWorksheet() && info.isTable()) {
         NodeList list = getChildNodes(doc, "./assemblies/oneAssembly/assembly");
         NodeList list2 = getChildNodes(doc, "./allcalc/tname");

         for(int i = 0; i < list.getLength(); i++) {
            Element assembly = (Element) list.item(i);

            // renameLevel() visits it for a worksheet
            if(info.isWorksheet() && info.isTable() &&
               "Viewsheet".equals(DependencyTool.getVSAssemblyType(assembly)))
            {
               continue;
            }

            NodeList slist = getChildNodes(assembly, getVSSourcePath());

            for(int j = 0; j < slist.getLength(); j++) {
               Element sinfo = (Element) slist.item(j);

               if(Tool.equals(oname, Tool.getValue(sinfo))) {
                  replaceCDATANode(sinfo, nname);
               }
            }
         }

         for(int i = 0; i < list2.getLength(); i++) {
            Element sinfo = (Element) list2.item(i);

            if(Tool.equals(oname, Tool.getValue(sinfo))) {
               replaceCDATANode(sinfo, nname);
            }
         }

         return;
      }

      NodeList list = getChildNodes(doc,
         "./assemblies/oneAssembly/assembly/assemblyInfo/sourceInfo");

      for(int i = 0; i < list.getLength(); i++) {
         Element sinfo = (Element) list.item(i);

         // The prefix is a full data source path, match exactly.
         if(info.isDataSource() || info.isDataSourceFolder()) {
            replaceChildValue(sinfo, "prefix", oname, nname, true);
         }
      }
   }

   protected void renameSelectionTables(Element doc, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();
      NodeList list = getChildNodes(doc,
         "./assemblies/oneAssembly/assembly/assemblyInfo/firstTable |" +
            " ./assemblies/oneAssembly/assembly/assemblyInfo/table");

      for(int i = 0; i < list.getLength(); i++) {
         Element table = (Element) list.item(i);

         // for query and model, change source name, for ws, change table name.
         if(info.isSource() || info.isTable()) {
            if(Tool.equals(oname, Tool.getValue(table))) {
               replaceCDATANode(table, nname);
            }
         }
      }
   }

   protected void renameDataRefs(Element doc, RenameInfo info) {
      NodeList list = getChildNodes(doc, ".//dataRef");
      String oname = info.getOldName();
      String nname = info.getNewName();

      for(int i = 0; i < list.getLength(); i++){
         Element ref = (Element) list.item(i);

         if("inetsoft.uql.erm.ExpressionRef".equals(Tool.getAttribute(ref, "class"))) {
            renameExpressionRef(ref, info, ":");

            if(Tool.equals(oname, Tool.getAttribute(ref, "name"))) {
               replaceAttribute(ref, "name", oname, nname, true);
            }
         }
         else {
            renameVSColumn(ref, info);
         }
      }
   }

   // rename binding infos for source/table
   protected void renameVSBindingInfos(Element doc, RenameInfo info) {
      NodeList list = getChildNodes(doc, "./assemblies/oneAssembly/assembly/assemblyInfo/bindingInfo");

      for(int i = 0; i < list.getLength(); i++) {
         Element binding = (Element) list.item(i);
         renameVSBinding(binding, info);
      }
   }

   // rename binding info for columns
   protected void renameBindingInfos(Element doc, RenameInfo info) {
      NodeList list = getChildNodes(doc, "./assemblyInfo/bindingInfo");

      for(int i = 0; i < list.getLength(); i++) {
         Element binding = (Element) list.item(i);
         renameVSBinding(binding, info);
      }
   }

   protected void renameCellBindings(Element doc, RenameInfo info) {
      NodeList list = getChildNodes(doc, ".//cellBinding");
      // only a formula can refer to a cell by name
      boolean named = false;

      for(int i = 0; i < list.getLength() && !named; i++) {
         Element binding = (Element) list.item(i);
         String value = Tool.getChildValueByTagName(binding, "value");
         named = isFormulaCell(binding) &&
            value != null && value.indexOf('$') >= 0;
      }

      if(!named) {
         for(int i = 0; i < list.getLength(); i++) {
            renameCellBinding((Element) list.item(i), info);
         }

         return;
      }

      // the runtime names of the cells of each layout, before and after the rename
      Map<Node, Map<String, Set<String>>> cellNames = new HashMap<>();
      Map<Node, Set<String>> keptNames = new HashMap<>();

      for(int i = 0; i < list.getLength(); i++) {
         Element binding = (Element) list.item(i);
         Node layout = getTableLayout(binding);
         String oname = getRuntimeCellName(binding);
         renameCellBinding(binding, info);
         String nname = getRuntimeCellName(binding);

         if(oname != null && nname != null && !oname.equals(nname)) {
            cellNames.computeIfAbsent(layout, k -> new HashMap<>())
               .computeIfAbsent(oname, k -> new HashSet<>()).add(nname);
         }
         else if(nname != null) {
            keptNames.computeIfAbsent(layout, k -> new HashSet<>()).add(nname);
         }
      }

      if(cellNames.isEmpty()) {
         return;
      }

      for(int i = 0; i < list.getLength(); i++) {
         Element binding = (Element) list.item(i);

         if(isFormulaCell(binding)) {
            Node layout = getTableLayout(binding);
            renameCellNames(binding, cellNames.getOrDefault(layout, Map.of()),
                            keptNames.getOrDefault(layout, Set.of()));
         }
      }
   }

   /**
    * Rename the $name references of a formula cell to the cells whose default names changed.
    * A name that is still the name of another cell, or that changed to two names, is kept.
    */
   private void renameCellNames(Element binding, Map<String, Set<String>> names,
                                Set<String> kept)
   {
      Map<String, String> cells = new HashMap<>();

      names.forEach((oname, nnames) -> {
         if(nnames.size() == 1 && !kept.contains(oname)) {
            cells.put(oname, nnames.iterator().next());
         }
      });

      Element valueNode = Tool.getChildNodeByTagName(binding, "value");
      String value = Tool.getValue(valueNode);
      String nvalue = CellFormulaRenamer.renameCells(value, cells);

      if(value != null && !value.equals(nvalue)) {
         replaceCDATANode(valueNode, nvalue);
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
    * Get the name that a script uses for a cell, see TableCellBinding.getRuntimeCellName().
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

   // override by logic model and ws:
   // model should change oname's . to :
   // ws should check source table name.
   protected void renameCellBinding(Element binding, RenameInfo info) {
      String oname = info.getOldName();
      String nname = info.getNewName();

      if(isFormulaCell(binding)) {
         Element level = getSheetLevel(binding);

         // a calculated field of the old name is read instead of the column
         if(level == null ||
            !isCalcField(level, VSBookmarkRenamer.getColumnSource(info), oname))
         {
            renameCellFormula(binding, name -> name.equals(oname) ? nname : name);
         }

         return;
      }

      if(!("" + CellBinding.BIND_COLUMN).equals(Tool.getAttribute(binding, "type"))) {
         return;
      }

      renameCellValue(binding, info, name -> name.equals(oname) ? nname : name);

      // For freehand table, its cell name can be used default cell name, it will create according
      // to column name, so rename column will re-create new default cell name, then bindings such
      // as mergeRowGroup/mergeColGroup/rowGroup/colGroup will not transform for it is not the same
      // as column name but the same as default cell name of changed column.
      // The default name will replace some character to "_", so using default name to transform
      String odname = getDefaultCellName(oname);
      String ndname = getDefaultCellName(nname);
      replaceChildValue(binding, "mergeRowGrp", odname, ndname, true);
      replaceChildValue(binding, "mergeColGrp", odname, ndname, true);
      replaceChildValue(binding, "rowGroup", odname, ndname, true);
      replaceChildValue(binding, "colGroup", odname, ndname, true);
   }

   @Override
   protected void renameTablePath(Element apath, RenameInfo info) {
      renameTablePath(apath, info, getColumnRename(info));
   }

   /**
    * Rename in a table data path, which may have names like Sum(column) or Year(column).
    */
   protected void renameTablePath(Element apath, RenameInfo info, UnaryOperator<String> rename) {
      String value = Tool.getValue(apath);

      if(value != null) {
         String nvalue = renameFullName(apath, info, value, rename);

         if(!nvalue.equals(value)) {
            replaceCDATANode(apath, nvalue);
         }
      }
   }

   /**
    * Rename the columns in the value and formula of a cell bound to a column. A table converted
    * from a crosstab has the aggregate in the value too, like Sum(column). A real column of that
    * name is read first at runtime, so it is not taken for an aggregate.
    *
    * @param rename gets the new name of a column, or the same name if it is not renamed.
    */
   protected void renameCellValue(Element binding, RenameInfo info, UnaryOperator<String> rename) {
      Element valueNode = Tool.getChildNodeByTagName(binding, "value");
      String value = Tool.getValue(valueNode);

      if(value != null) {
         String column = getAggregatedColumn(value);
         String nvalue = rename.apply(value);

         if(nvalue.equals(value) && column != null && !rename.apply(column).equals(column) &&
            isAggregateOfRenamed(binding, info, value))
         {
            nvalue = value.substring(0, value.indexOf('(') + 1) + rename.apply(column) + ")";
         }

         if(!nvalue.equals(value)) {
            replaceCDATANode(valueNode, nvalue);
         }
      }

      Element formulaNode = Tool.getChildNodeByTagName(binding, "formula");
      String formula = Tool.getValue(formulaNode);

      if(formula != null) {
         String nformula = renameSecondColumn(formula, rename);

         if(!nformula.equals(formula)) {
            replaceCDATANode(formulaNode, nformula);
         }
      }
   }

   /**
    * Rename the second column in the formula of a cell, like Correlation(column).
    *
    * @param rename gets the new name of a column, or the same name if it is not renamed.
    *
    * @return the new formula, or the same formula if the column is not renamed.
    */
   public static String renameSecondColumn(String formula, UnaryOperator<String> rename) {
      int left = formula.indexOf('(');
      int right = formula.lastIndexOf(')');

      if(left > 0 && right > left) {
         AggregateFormula aggregate = AggregateFormula.getFormula(formula.substring(0, left));

         if(aggregate != null && aggregate.isTwoColumns()) {
            String column = formula.substring(left + 1, right);
            String ncolumn = rename.apply(column);

            if(!ncolumn.equals(column)) {
               return formula.substring(0, left + 1) + ncolumn + formula.substring(right);
            }
         }
      }

      return formula;
   }

   /**
    * Rename the columns that the formula of a formula cell reads from the data of its table.
    *
    * @param rename gets the new name of a column, or the same name if it is not renamed.
    */
   protected void renameCellFormula(Element binding, UnaryOperator<String> rename) {
      Element valueNode = Tool.getChildNodeByTagName(binding, "value");
      String value = Tool.getValue(valueNode);
      String nvalue = CellFormulaRenamer.renameColumns(value, rename);

      if(value != null && !value.equals(nvalue)) {
         replaceCDATANode(valueNode, nvalue);
      }
   }

   /**
    * Check if a cell value like Sum(column) is an aggregate of a column of the renamed source,
    * and not a column or calculated field of that name.
    */
   private boolean isAggregateOfRenamed(Element binding, RenameInfo info, String value) {
      Element level = getSheetLevel(binding);

      return (level == null || (!info.isWorksheet() || isRenamedLevel(level, info)) &&
         !isCalcField(level, VSBookmarkRenamer.getColumnSource(info), value)) &&
         !isSourceColumn(info, value);
   }

   /**
    * Check if the renamed table had a column of a name before the renames.
    */
   protected boolean isSourceColumn(RenameInfo info, String name) {
      return false;
   }

   /**
    * Check if a cell binding is a formula.
    */
   protected static boolean isFormulaCell(Element binding) {
      return ("" + CellBinding.BIND_FORMULA).equals(Tool.getAttribute(binding, "type"));
   }

   private static boolean isCalcField(Element level, String table, String name) {
      // a bookmark has the fields one level deeper
      Element state = Tool.getChildNodeByTagName(level, "state_viewsheet_calc");
      NodeList calcs = Tool.getChildNodesByTagName(state == null ? level : state, "allcalc");

      for(int i = 0; i < calcs.getLength(); i++) {
         Element calc = (Element) calcs.item(i);

         if(Tool.equals(table, Tool.getChildValueByTagName(calc, "tname"))) {
            NodeList refs = getChildNodes(calc, "./values/value/dataRef/dataRef");

            for(int j = 0; j < refs.getLength(); j++) {
               if(name.equals(Tool.getAttribute((Element) refs.item(j), "name"))) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /**
    * Get the viewsheet, or the viewsheet embedded in it, that an element belongs to.
    */
   static Element getSheetLevel(Element elem) {
      Node node = elem;

      while(node instanceof Element parent) {
         if("Viewsheet".equals(DependencyTool.getVSAssemblyType(parent))) {
            return parent;
         }

         node = node.getParentNode();
      }

      return null;
   }

   /**
    * Check if the rename of a worksheet table or column applies to a viewsheet, or to a viewsheet
    * embedded in it. The names are only unique within the worksheet, so its own base must be the
    * renamed one. If that can't be told, the rename applies.
    *
    * @param level the element of the viewsheet, see {@link #getSheetLevel}.
    */
   boolean isRenamedLevel(Element level, RenameInfo info) {
      Element node = Tool.getChildNodeByTagName(level, "worksheetEntry");
      node = node == null ? null : Tool.getChildNodeByTagName(node, "assetEntry");

      if(node == null) {
         return true;
      }

      try {
         AssetEntry base = AssetEntry.createAssetEntry(node);
         AssetEntry ws = AssetEntry.createAssetEntry(info.getSource());

         if(ws == null || base.isWorksheet() && isSameEntry(base, ws) || !isStored(ws)) {
            return true;
         }

         // the worksheet itself was renamed too, and this is still its old name
         base.setOrgID(asset.getOrgID());
         return base.isWorksheet() && !isStored(base);
      }
      catch(Exception e) {
         LOG.debug("Failed to read a base worksheet of {}", asset, e);
         return true;
      }
   }

   private static boolean isStored(AssetEntry entry) throws Exception {
      return AssetUtil.getAssetRepository(false).getStorage(entry)
         .contains(entry.toIdentifier(true), entry.getOrgID());
   }

   /**
    * Check if two entries are the same sheet of an organization. An old entry has no organization
    * in its user.
    */
   static boolean isSameEntry(AssetEntry entry1, AssetEntry entry2) {
      return entry1.getScope() == entry2.getScope() &&
         Tool.equals(entry1.getPath(), entry2.getPath()) &&
         Tool.equals(getUserName(entry1), getUserName(entry2));
   }

   private static String getUserName(AssetEntry entry) {
      return entry.getUser() == null ? null : entry.getUser().getName();
   }

   private String getDefaultCellName(String name) {
      name = name.replaceAll("\\.", "_");
      name = name.replaceAll(" ", "_");
      name = name.replaceAll(":", "_");

      return name;
   }

   protected String getWSColumnName(RenameInfo info, boolean old) {
      return null;
   }

   private static RenameInfo createCubeModelRenameInfo(RenameInfo rinfo) {
      String oname = null;
      String nname = null;

      if(rinfo.isSource()) {
         ArrayList<String> list = new ArrayList<>();
         list.add(Assembly.CUBE_VS);
         list.add(rinfo.getPrefix());
         list.add("/");
         list.add(rinfo.getOldName());
         oname = mergeString(list);

         list.set(3, rinfo.getNewName());
         nname = mergeString(list);
      }
      else if(rinfo.isDataSource() || rinfo.isDataSourceFolder()) {
         ArrayList<String> list = new ArrayList<>();
         list.add(Assembly.CUBE_VS);
         list.add(rinfo.getOldName());
         list.add("/");
         list.add(rinfo.getSource());
         oname = mergeString(list);

         list.set(1, rinfo.getNewName());
         nname = mergeString(list);
      }

      return new RenameInfo(oname, nname, rinfo.getType());
   }

   private static String mergeString(ArrayList<String> list) {
      if(list == null || list.isEmpty()) {
         return "";
      }

      StringBuilder builder = new StringBuilder();
      list.stream().forEach(str -> builder.append(str));
      return builder.toString();
   }

   protected AssetEntry asset;
   // the renames in their order, before chained columns are split
   protected List<RenameInfo> renames = List.of();
   private boolean renameBookmarks = true;
   private boolean bookmarksOnly = false;
   public static final String ASSET_DEPEND_ELEMENTS = "./assemblies/oneAssembly/assembly |" +
      " ./assemblies/oneAssembly/assembly/oneAssembly/assembly";

   // the functions in the names of date groups, see DateRangeRef.getRangeValue()
   private static final Set<String> DATE_GROUP_NAMES = Set.of(
      "Year", "Quarter", "Month", "Week", "Day", "Hour", "Minute", "Second", "QuarterOfYear",
      "MonthOfYear", "WeekOfYear", "DayOfMonth", "DayOfWeek", "HourOfDay", "MinuteOfHour",
      "SecondOfMinute", "None", "DayOfYear", "DayOfQuarter", "WeekOfMonth", "WeekOfQuarter",
      "MonthOfQuarter", "MonthOfQuarterOfWeek", "MonthOfWeek", "MonthOfWeekN", "QuarterOfWeek",
      "QuarterOfWeekN", "YearOfWeek");
   // how the prefixes of the calculators start, see AbstractCalc.getPrefix0()
   private static final Pattern CALCULATOR_NAME = Pattern.compile(
      "(?:% of |(?:% )?Change from |Compound Growth|Moving |Running |Value of )");
   // a name like Sum(column).1 of a measure which is used more than once
   private static final Pattern DUPLICATE_NAME =
      Pattern.compile("(.*\\))(\\.\\d+)", Pattern.DOTALL);
   // the letters for the temporary names of columns
   private static final char TEMP_FIRST = '\uA000';
   private static final char TEMP_LAST = '\uA48C';
   private static final int TEMP_LETTERS = 32;
   private static final int TEMP_LENGTH = 6;
   private static final Logger LOG = LoggerFactory.getLogger(AssetDependencyTransformer.class);
}
