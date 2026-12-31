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
package inetsoft.sree.schedule;

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.util.*;
import inetsoft.util.dep.XAsset;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.*;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A schedule task must follow a rename of the asset it references, through the real rename
 * pipeline: the task is saved with {@link ScheduleTaskMap#put}, renamed with
 * {@link DependencyTransformer#transformAsset} or end to end through the real
 * {@link LocalDependencyHandler} lookup and {@link DependencyTransformer#renameDep}, and
 * reloaded from storage.
 * <ul>
 *    <li>Bug #77851: an apostrophe in the old viewsheet id (name, folder, owner) or in the owner
 *    of a backed-up asset was put into an XPath string literal, the XPath failed silently and
 *    the rename was not followed.</li>
 *    <li>Bug #77847: a backup asset path with control characters, stored encoded, must be
 *    matched and rewritten (storage and import asset-file branches), and tasks stored by the old
 *    writer must still be matched. Backup asset paths with control characters must also survive
 *    a save, reload, listing and the copy every run makes.</li>
 *    <li>Bug #77893: the inner loop over an action's query entries read the entry at the action
 *    index, so for any batch action after the task's first action a column rename was skipped
 *    and a worksheet rename threw a NullPointerException that skipped saving the task.</li>
 * </ul>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  TaskAssetDependencyTransformerRenameTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow") // over 10 s: the Spring context with the real dependency storage, many rows
class TaskAssetDependencyTransformerRenameTest {
   private static final String ORG = "tadrorg";
   private static final String WS = "ws1";
   private static final String WS_RENAMED = "ws1renamed";

   @Autowired
   ScheduleManager scheduleManager;

   @TempDir
   Path tempDir;

   @BeforeEach
   void setUp() {
      SRPrincipal principal = new SRPrincipal(new IdentityID("admin", ORG), new IdentityID[0],
                                              new String[0], ORG,
                                              Tool.getSecureRandom().nextLong());
      principal.setIgnoreLogin(true);
      ThreadContext.setContextPrincipal(principal);
   }

   @AfterEach
   void tearDown() {
      scheduleManager.getOrgTaskMap(ORG).clear();
      ThreadContext.setContextPrincipal(null);
   }

   // ---------------------------------------------------------------------------------------
   // Bug #77851: apostrophes in the old id or owner, plus ordinary controls
   // ---------------------------------------------------------------------------------------

   static Stream<Arguments> renames() {
      String[][] cases = {
         // controls, followed before the fix and must stay so
         { "vs1", "vs2" },
         { "F1/vs1", "F1/vs2" },
         { "vs1", "F1/vs1" },
         { "F1/vs1", "F2/vs1" },
         { "F1/my vs", "F1/my vs2" },
         { "F1/a&b", "F1/a&b2" },
         { "F1/a\"b", "F1/a\"b2" },
         { "F1/é中", "F1/é中2" },
         { "U:plain|F1/vs1", "U:plain|F1/vs2" },
         { "U:tom&jerry|F1/vs1", "U:tom&jerry|F1/vs2" },
         // apostrophes
         { "a'b", "a'b2" },
         { "F1/a'b", "F1/a'b2" },
         { "F'1/vs1", "F'1/vs2" },
         { "it's", "its" },
         { "F1/vs1", "F'1/vs1" },
         { "U:o'brien|F1/vs1", "U:o'brien|F1/vs2" },
      };
      List<Arguments> args = new ArrayList<>();

      for(Mode mode : Mode.values()) {
         for(String[] c : cases) {
            args.add(Arguments.of(mode, c[0], c[1]));
         }
      }

      return args.stream();
   }

   @ParameterizedTest(name = "{0}: {1} -> {2}")
   @MethodSource("renames")
   void viewsheetActionFollowsRename(Mode mode, String oldCase, String newCase) throws Exception {
      String oldId = vsId(oldCase);
      String newId = vsId(newCase);
      ScheduleTask task = task("vs", vsAction(oldId));
      String key = store(task);

      rename(mode, key, task, oldId, newId);

      assertEquals(newId, rawActionAttr(key, "viewsheet"));
      ScheduleTask loaded = reload(key);
      assertNotNull(loaded);
      assertEquals(newId, ((ViewsheetAction) loaded.getAction(0)).getViewsheet());
   }

   @ParameterizedTest(name = "{0}: {1} -> {2}")
   @MethodSource("renames")
   void backupActionFollowsRename(Mode mode, String oldCase, String newCase) throws Exception {
      String oldId = vsId(oldCase);
      String newId = vsId(newCase);
      ScheduleTask task = task("bk", backup(asset("VIEWSHEET", path(oldCase), user(oldCase))));
      String key = store(task);

      rename(mode, key, task, oldId, newId);

      // the rewritten attributes are exactly what the writer stores for the new asset
      Element xasset = rawXAssets(key).get(0);
      assertEquals(Tool.byteEncode2(path(newCase)), xasset.getAttribute("path"));
      assertEquals(user(newCase) == null ? "" : user(newCase).convertToKey(),
                   xasset.getAttribute("user"));
      assertEquals(path(newCase), reloadedAssetPath(key, 0));
   }

   @Test
   void ordinaryRenameWritesTheSameBytesAsBefore() throws Exception {
      ScheduleTask task = task("gold", backup(asset("VIEWSHEET", "F1/a'b", null)));
      String key = store(task);
      assertEquals("F1~_2f_~a~_27_~b", rawXAssets(key).get(0).getAttribute("path"));

      rename(Mode.TRANSFORM, key, task, vsId("F1/a'b"), vsId("F2/c&d e"));

      assertEquals("F2~_2f_~c~_26_~d e", rawXAssets(key).get(0).getAttribute("path"));
   }

   // ---------------------------------------------------------------------------------------
   // Guard rows: the Java-side match must not rewrite references to other assets
   // ---------------------------------------------------------------------------------------

   @Test
   void userRenameDoesNotTouchGlobalAssetAndViceVersa() throws Exception {
      IdentityID bob = new IdentityID("bob", ORG);
      ScheduleTask global = task("g", backup(asset("VIEWSHEET", "F1/u1", null)));
      String gkey = store(global);
      ScheduleTask user = task("u", backup(asset("VIEWSHEET", "F1/u1", bob)));
      String ukey = store(user);

      rename(Mode.TRANSFORM, gkey, global, vsId("U:bob|F1/u1"), vsId("U:bob|F1/u2"));
      rename(Mode.TRANSFORM, ukey, user, vsId("F1/u1"), vsId("F1/u2"));

      assertEquals("F1~_2f_~u1", rawXAssets(gkey).get(0).getAttribute("path"));
      assertEquals("", rawXAssets(gkey).get(0).getAttribute("user"));
      assertEquals("F1~_2f_~u1", rawXAssets(ukey).get(0).getAttribute("path"));
      assertEquals(bob.convertToKey(), rawXAssets(ukey).get(0).getAttribute("user"));
   }

   @Test
   void onlyTheMatchingScopeIsRewrittenWhenOneTaskHasBoth() throws Exception {
      IdentityID bob = new IdentityID("bob", ORG);
      ScheduleTask task = task("two", backup(asset("VIEWSHEET", "F1/s1", null),
                                             asset("VIEWSHEET", "F1/s1", bob)));
      String key = store(task);

      rename(Mode.TRANSFORM, key, task, vsId("F1/s1"), vsId("F1/s2"));

      List<Element> assets = rawXAssets(key);
      assertEquals("F1~_2f_~s2", assets.get(0).getAttribute("path"));
      assertEquals("", assets.get(0).getAttribute("user"));
      assertEquals("F1~_2f_~s1", assets.get(1).getAttribute("path"));
      assertEquals(bob.convertToKey(), assets.get(1).getAttribute("user"));
   }

   @Test
   void otherAssetTypeWithTheSamePathIsNotRewritten() throws Exception {
      ScheduleTask task = task("ws", backup(asset("WORKSHEET", "F1/t1", null)));
      String key = store(task);

      rename(Mode.TRANSFORM, key, task, vsId("F1/t1"), vsId("F1/t2"));

      assertEquals("F1~_2f_~t1", rawXAssets(key).get(0).getAttribute("path"));
   }

   @Test
   void viewsheetIdIsComparedRawWithoutDecoding() throws Exception {
      String storedId = vsId("x~_27_~y");
      ScheduleTask task = task("raw", vsAction(storedId));
      String key = store(task);

      rename(Mode.TRANSFORM, key, task, vsId("x'y"), vsId("z"));

      assertEquals(storedId, rawActionAttr(key, "viewsheet"));
   }

   @Test
   void missingUserAttributeIsFollowedByAGlobalRename() throws Exception {
      ScheduleTask task = task("nouser", backup(asset("VIEWSHEET", "F1/m1", null)));
      String key = store(task);
      patchXAsset(key, e -> e.removeAttribute("user"));

      rename(Mode.TRANSFORM, key, task, vsId("F1/m1"), vsId("F1/m2"));

      assertEquals("F1/m2", reloadedAssetPath(key, 0));
   }

   @Test
   void missingUserAttributeIsNotFollowedByAUserRename() throws Exception {
      ScheduleTask task = task("nouser2", backup(asset("VIEWSHEET", "F1/m1", null)));
      String key = store(task);
      patchXAsset(key, e -> e.removeAttribute("user"));

      rename(Mode.TRANSFORM, key, task, vsId("U:bob|F1/m1"), vsId("U:bob|F1/m2"));

      assertEquals("F1~_2f_~m1", rawXAssets(key).get(0).getAttribute("path"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "null", "~;~" })
   void globalUserMarkersAreFollowedByAGlobalRename(String marker) throws Exception {
      ScheduleTask task = task("marker", backup(asset("VIEWSHEET", "F1/m1", null)));
      String key = store(task);
      patchXAsset(key, e -> e.setAttribute("user", marker));
      // the reader treats the marker as a global asset
      ScheduleTask loaded = reload(key);
      assertNull(((IndividualAssetBackupAction) loaded.getAction(0)).getAssets().get(0).getUser());

      rename(Mode.TRANSFORM, key, task, vsId("F1/m1"), vsId("F1/m2"));

      assertEquals("F1/m2", reloadedAssetPath(key, 0));
   }

   // ---------------------------------------------------------------------------------------
   // Bug #77847: control characters in backup asset paths, legacy stored forms
   // ---------------------------------------------------------------------------------------

   static Stream<Arguments> controlCharRenames() {
      return Stream.of(
         Arguments.of("my\u001Fvs", "renamed"),
         Arguments.of("F1/ws\u0001x", "F1/ws2"),
         Arguments.of("myvs", "new\u001Fname"),
         Arguments.of("tab\tvs", "tab\tvs2"));
   }

   @ParameterizedTest(name = "storage: {0} -> {1}")
   @MethodSource("controlCharRenames")
   void controlCharRenameIsFollowedInStorage(String oldPath, String newPath) throws Exception {
      ScheduleTask task = task("c0", backup(asset("VIEWSHEET", oldPath, null)));
      String key = store(task);
      assertEquals(oldPath, reloadedAssetPath(key, 0), "the task must load before the rename");

      rename(Mode.TRANSFORM, key, task, vsId(oldPath), vsId(newPath));

      assertEquals(newPath, reloadedAssetPath(key, 0));
   }

   @ParameterizedTest(name = "dependency lookup: {0} -> {1} -> back")
   @MethodSource("controlCharRenames")
   void controlCharRenameIsFollowedThroughDependencyLookupBothWays(String oldPath, String newPath)
      throws Exception
   {
      ScheduleTask task = task("c0h", backup(asset("VIEWSHEET", oldPath, null)));
      String key = store(task);

      rename(Mode.HANDLER, key, task, vsId(oldPath), vsId(newPath));
      assertEquals(newPath, reloadedAssetPath(key, 0));

      rename(Mode.HANDLER, key, reload(key), vsId(newPath), vsId(oldPath));
      assertEquals(oldPath, reloadedAssetPath(key, 0));
   }

   @ParameterizedTest(name = "asset file: {0} -> {1}")
   @MethodSource("controlCharRenames")
   void controlCharRenameIsFollowedInAssetFile(String oldPath, String newPath) throws Exception {
      ScheduleTask task = task("c0f", backup(asset("VIEWSHEET", oldPath, null)));
      File file = writeAssetFile(task);

      transformFile(task, file, vsId(oldPath), vsId(newPath));

      assertTrue(file.length() > 0, "the import file must not be truncated");
      assertEquals(newPath, fileAssetPath(file));
   }

   @Test
   void legacyRawDeletePathIsStillFollowed() throws Exception {
      ScheduleTask task = task("del", backup(asset("VIEWSHEET", "delvs", null)));
      String key = store(task);
      // what the old writer stored for "del\u007Fvs": DEL is legal XML and was written raw
      patchXAsset(key, e -> e.setAttribute("path", "del\u007Fvs"));
      assertEquals("del\u007Fvs", reloadedAssetPath(key, 0));

      rename(Mode.TRANSFORM, key, task, vsId("del\u007Fvs"), vsId("renamed"));

      assertEquals("renamed", rawXAssets(key).get(0).getAttribute("path"));
   }

   @Test
   void legacyRawDeletePathIsStillFollowedInAssetFile() throws Exception {
      ScheduleTask task = task("delf", backup(asset("VIEWSHEET", "delvs", null)));
      File file = writeAssetFile(task);
      String xml = Files.readString(file.toPath(), StandardCharsets.UTF_8)
         .replace("path=\"delvs\"", "path=\"del\u007Fvs\"");
      Files.writeString(file.toPath(), xml, StandardCharsets.UTF_8);

      transformFile(task, file, vsId("del\u007Fvs"), vsId("renamed"));

      assertEquals("renamed", fileAssetPath(file));
   }

   @Test
   void legacyEncodedFolderPathIsFollowedInAssetFile() throws Exception {
      ScheduleTask task = task("legf", backup(asset("VIEWSHEET", "f1/myvs", null)));
      File file = writeAssetFile(task);
      assertTrue(Files.readString(file.toPath(), StandardCharsets.UTF_8)
                    .contains("path=\"f1~_2f_~myvs\""));

      transformFile(task, file, vsId("f1/myvs"), vsId("f2/renamed"));

      assertTrue(Files.readString(file.toPath(), StandardCharsets.UTF_8)
                    .contains("path=\"f2~_2f_~renamed\""));
      assertEquals("f2/renamed", fileAssetPath(file));
   }

   @Test
   void otherEncodingOfTheRenamedPathIsFollowed() throws Exception {
      ScheduleTask task = task("arm3", backup(asset("VIEWSHEET", "xy", null)));
      String key = store(task);
      // no writer produces this form, but the reader resolves it to the asset "xAy"
      patchXAsset(key, e -> e.setAttribute("path", "x~_41_~y"));
      assertEquals("xAy", reloadedAssetPath(key, 0));

      rename(Mode.TRANSFORM, key, task, vsId("xAy"), vsId("z"));

      assertEquals("z", reloadedAssetPath(key, 0));
   }

   // ---------------------------------------------------------------------------------------
   // Bug #77847: backup asset path storage (save, reload, list, copy)
   // ---------------------------------------------------------------------------------------

   static Stream<Arguments> controlCharAssetPaths() {
      return Stream.of(
         Arguments.of("VIEWSHEET", "my\u001Fvs"),
         Arguments.of("WORKSHEET", "folder/ws\u0001x"),
         Arguments.of("VIEWSHEET", "tab\tvs"),
         Arguments.of("VIEWSHEET", "del\u007Fvs"),
         Arguments.of("VIEWSHEET", "cr\rlf\nvs"));
   }

   @ParameterizedTest
   @MethodSource("controlCharAssetPaths")
   void backupAssetPath_controlChars_surviveStorageAndCopy(String type, String path)
      throws Exception
   {
      ScheduleTask task = task("bk77847", backup(asset(type, path, null)));

      // every run copies the task through the action XML first
      assertEquals(path, assetPath(ScheduleTask.copyScheduleTask(task)));

      String key = store(task);
      String stored = rawXAssets(key).get(0).getAttribute("path");
      assertTrue(stored.chars().noneMatch(Character::isISOControl),
                 "stored path must not hold raw control characters: " + stored);

      ScheduleTask loaded = reload(key);
      assertNotNull(loaded, "task skipped on reload");
      assertEquals(path, assetPath(loaded));
      assertTrue(scheduleManager.getScheduleTasks(ORG).stream()
                    .anyMatch(t -> task.getTaskId().equals(t.getTaskId())), "task not listed");
      assertEquals(path, assetPath(ScheduleTask.copyScheduleTask(loaded)));
   }

   @Test
   void backupAssetPath_literalEncodedText_stableAcrossResaves() throws Exception {
      String key = store(task("bk77847lit", backup(asset("VIEWSHEET", "a~_1f_~b", null))));

      // the reader decodes the literal text (pre-existing), the task must stay readable
      for(int cycle = 1; cycle <= 3; cycle++) {
         ScheduleTask loaded = reload(key);
         assertNotNull(loaded, "load " + cycle);
         assertEquals("a\u001Fb", assetPath(loaded), "load " + cycle);
         assertEquals("a~_1f_~b", rawXAssets(key).get(0).getAttribute("path"), "stored " + cycle);
         scheduleManager.getOrgTaskMap(ORG).put(key, loaded);
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "plain/vs", "folder/my vs é", "a'b", "x&y<z>\"q",
                            "中文/报表", "a~b_c", "x\u0085y",
                            "[a]=%?#,\\+`(){}|", "ds^__^folder^lm", "admin~;~org:task 1" })
   void backupAssetPath_ordinaryPath_writtenAsBefore(String path) {
      IndividualAssetBackupAction action = backup(asset("VIEWSHEET", path, null));
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         action.writeXML(writer);
      }

      // the line the writer produced before the fix
      assertTrue(buffer.toString().contains("<XAsset type=\"VIEWSHEET\" path=\"" +
                                               Tool.byteEncode2(path) + "\" user=\"\">"),
                 buffer.toString());
   }

   // ---------------------------------------------------------------------------------------
   // Bug #77893: every batch action follows a rename, not only the task's first action.
   // Column rename of the primary table: every batch action's query parameter follows
   // ---------------------------------------------------------------------------------------

   @ParameterizedTest(name = "{0} batch action(s)")
   @ValueSource(ints = { 1, 2, 3 })
   void columnRenameFollowedByEveryBatchAction(int count) {
      String key = store(batchTask("col", batchActions(count)));

      renameColumn(key);

      assertEquals(Collections.nCopies(count, "col2"), parameters(key));
   }

   @Test
   void columnRenameFollowedByBatchActionAfterViewsheetAction() {
      String key = store(batchTask("colvs", viewsheetThenBatch()));

      renameColumn(key);

      assertEquals(List.of("col2"), parameters(key));
   }

   // ---------------------------------------------------------------------------------------
   // worksheet rename: every batch action's query entry follows and the task is saved
   // ---------------------------------------------------------------------------------------

   @ParameterizedTest(name = "{0} batch action(s)")
   @ValueSource(ints = { 1, 2, 3 })
   void worksheetRenameFollowedByEveryBatchAction(int count) {
      String key = store(batchTask("ws", batchActions(count)));

      renameWorksheet(key, false);

      assertEquals(Collections.nCopies(count, WS_RENAMED), queryPaths(key));
   }

   // the primary table is a bound table, so the rename info carries its old and new path
   @Test
   void worksheetRenameWithPrimaryTablePathFollowedByEveryBatchAction() {
      String key = store(batchTask("wsp", batchActions(2)));

      renameWorksheet(key, true);

      assertEquals(List.of(WS_RENAMED, WS_RENAMED), queryPaths(key));
   }

   @Test
   void worksheetRenameFollowedByBatchActionAfterViewsheetAction() {
      String key = store(batchTask("wsvs", viewsheetThenBatch()));

      renameWorksheet(key, false);

      assertEquals(List.of(WS_RENAMED), queryPaths(key));
   }

   // ---------------------------------------------------------------------------------------
   // guard: a batch action on another worksheet is left alone
   // ---------------------------------------------------------------------------------------

   @Test
   void batchActionOnOtherWorksheetIsNotRenamed() {
      BatchAction other = batch();
      other.setQueryEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                         AssetEntry.Type.WORKSHEET, "other", null, ORG));
      String key = store(batchTask("other", List.of(batch(), other)));

      renameColumn(key);
      renameWorksheet(key, false);

      assertEquals(List.of("col2", "col"), parameters(key));
      assertEquals(List.of(WS_RENAMED, "other"), queryPaths(key));
   }

   // a parameter of a table on a logical model is named by the entity, which the worksheet
   // passes on when the entity is renamed. The table keeps its name, also if it is that of the
   // entity, so a query on the table keeps its path
   @ParameterizedTest(name = "query on the table: {0}")
   @ValueSource(booleans = { false, true })
   void modelEntityRenameFollowedByBatchAction(boolean tableQuery) throws Exception {
      Worksheet ws = new Worksheet();
      BoundTableAssembly table = new BoundTableAssembly(ws, "Cust");
      table.setSourceInfo(new SourceInfo(SourceInfo.MODEL, "ds", "Model"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef("Cust", "amount")));
      table.setColumnSelection(columns, false);
      ws.addAssembly(table);
      AssetEntry wsEntry = AssetEntry.createAssetEntry(batchWsId(WS));
      AssetUtil.getAssetRepository(false).setSheet(wsEntry, ws, null, true);
      BatchAction action = batch();
      action.getQueryParameters().put("pK", "Cust.amount");
      String path = tableQuery ? WS + "/Cust" : WS;

      if(tableQuery) {
         action.setQueryEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.TABLE,
                                             path, null, ORG));
      }

      ScheduleTask task = batchTask("entity", List.of(action));
      String key = store(task);
      DependencyHandler handler = new LocalDependencyHandler((XRepository) null);
      handler.updateTaskDependencies(task, true);

      try {
         RenameInfo info = new RenameInfo("Cust", "Client",
                                          RenameInfo.LOGIC_MODEL | RenameInfo.TABLE,
                                          "Model", "Client");
         info.setPrefix("ds");
         info.setOldEntity("Cust");
         RenameDependencyInfo dinfo = new RenameDependencyInfo();
         dinfo.addRenameInfo(wsEntry, info);
         DependencyTransformer.renameDep(dinfo, false);
      }
      finally {
         handler.updateTaskDependencies(task, false);
      }

      assertEquals(List.of("Client.amount"), parameters(key));
      assertEquals(List.of(path), queryPaths(key));
   }

   // Bug #77893 helpers

   private static String batchWsId(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, path, null,
                            ORG).toIdentifier();
   }

   // as DependencyTransformer.addAssemblyRenameInfo builds it for a renamed column
   private static void renameColumn(String key) {
      RenameInfo info = new RenameInfo("col", "col2", RenameInfo.ASSET | RenameInfo.COLUMN,
                                       batchWsId(WS), "T", null);
      info.setPrimaryTable(true);
      transform(key, info);
   }

   // as AbstractAssetEngine.renameSheet builds it for a renamed worksheet
   private static void renameWorksheet(String key, boolean tablePath) {
      RenameInfo info = new RenameInfo(batchWsId(WS), batchWsId(WS_RENAMED),
                                       RenameInfo.ASSET | RenameInfo.SOURCE);

      if(tablePath) {
         info.setOldPath(WS + "/T");
         info.setNewPath(WS_RENAMED + "/T");
      }

      transform(key, info);
   }

   private static void transform(String key, RenameInfo info) {
      AssetEntry taskEntry = AssetEntry.createAssetEntry(key);
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      dinfo.addRenameInfo(taskEntry, info);
      DependencyTransformer.transformAsset(taskEntry, dinfo);
   }

   private static List<ScheduleAction> batchActions(int count) {
      List<ScheduleAction> actions = new ArrayList<>();

      for(int i = 0; i < count; i++) {
         actions.add(batch());
      }

      return actions;
   }

   private static List<ScheduleAction> viewsheetThenBatch() {
      ViewsheetAction vs = new ViewsheetAction();
      vs.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                     "vs1", null, ORG).toIdentifier());
      vs.setEmails("a@b.com");
      return List.of(vs, batch());
   }

   private static BatchAction batch() {
      BatchAction action = new BatchAction();
      action.setTaskId(new IdentityID("admin", ORG).convertToKey() + ":target");
      action.setQueryEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                          AssetEntry.Type.WORKSHEET, WS, null, ORG));
      Map<String, Object> params = new LinkedHashMap<>();
      params.put("pK", "col");
      action.setQueryParameters(params);
      return action;
   }

   private static ScheduleTask batchTask(String name, List<ScheduleAction> actions) {
      ScheduleTask task = new ScheduleTask(name + "_" + (++taskCount));
      task.setOwner(new IdentityID("admin", ORG));
      task.addCondition(TimeCondition.at(1, 0, 0));
      actions.forEach(task::addAction);
      return task;
   }

   private List<BatchAction> reloadBatchActions(String key) {
      ScheduleTaskMap map = scheduleManager.getOrgTaskMap(ORG);
      map.clearCache();
      ScheduleTask task = map.get(key);
      assertNotNull(task, "the task must load");
      List<BatchAction> result = new ArrayList<>();

      for(int i = 0; i < task.getActionCount(); i++) {
         if(task.getAction(i) instanceof BatchAction batch) {
            result.add(batch);
         }
      }

      return result;
   }

   private List<Object> parameters(String key) {
      List<Object> result = new ArrayList<>();
      reloadBatchActions(key).forEach(a -> result.add(a.getQueryParameters().get("pK")));
      return result;
   }

   private List<String> queryPaths(String key) {
      List<String> result = new ArrayList<>();
      reloadBatchActions(key).forEach(a -> result.add(a.getQueryEntry().getPath()));
      return result;
   }

   // ---------------------------------------------------------------------------------------
   // helpers
   // ---------------------------------------------------------------------------------------

   enum Mode { TRANSFORM, HANDLER }

   private static IdentityID user(String c) {
      return c.startsWith("U:") ? new IdentityID(c.substring(2, c.indexOf('|')), ORG) : null;
   }

   private static String path(String c) {
      return c.startsWith("U:") ? c.substring(c.indexOf('|') + 1) : c;
   }

   private static String vsId(String c) {
      IdentityID user = user(c);
      int scope = user == null ? AssetRepository.GLOBAL_SCOPE : AssetRepository.USER_SCOPE;
      return new AssetEntry(scope, AssetEntry.Type.VIEWSHEET, path(c), user, ORG).toIdentifier();
   }

   private void rename(Mode mode, String taskKey, ScheduleTask task, String oldId, String newId) {
      if(mode == Mode.HANDLER) {
         DependencyHandler handler = new LocalDependencyHandler((XRepository) null);
         handler.updateTaskDependencies(task, true);

         try {
            RenameDependencyInfo dinfo = handler.getRenameDependencyInfo(
               AssetEntry.createAssetEntry(oldId), AssetEntry.createAssetEntry(newId));
            assertNotNull(dinfo, "the dependency lookup must find the task");
            DependencyTransformer.renameDep(dinfo);
         }
         finally {
            handler.updateTaskDependencies(task, false);
         }

         return;
      }

      AssetEntry taskEntry = AssetEntry.createAssetEntry(taskKey);
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      dinfo.addRenameInfo(taskEntry, new RenameInfo(oldId, newId, RenameInfo.VIEWSHEET));
      DependencyTransformer.transformAsset(taskEntry, dinfo);
   }

   private void transformFile(ScheduleTask task, File file, String oldId, String newId) {
      AssetEntry taskEntry = AssetEntry.createAssetEntry(taskKey(task));
      TaskAssetDependencyTransformer transformer = new TaskAssetDependencyTransformer(taskEntry);
      transformer.setAssetFile(file);
      transformer.process(List.of(new RenameInfo(oldId, newId, RenameInfo.VIEWSHEET)));
   }

   private File writeAssetFile(ScheduleTask task) throws IOException {
      File file = Files.createTempFile(tempDir, "task", ".xml").toFile();

      try(PrintWriter writer = new PrintWriter(new OutputStreamWriter(
         new FileOutputStream(file), StandardCharsets.UTF_8)))
      {
         writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
         task.writeXML(writer);
      }

      return file;
   }

   private static String fileAssetPath(File file) throws Exception {
      try(InputStream in = new FileInputStream(file)) {
         Document doc = Tool.parseXML(in, "UTF-8", false, false);
         ScheduleTask task = new ScheduleTask();
         task.parseXML(doc.getDocumentElement());
         return ((IndividualAssetBackupAction) task.getAction(0)).getAssets().get(0).getPath();
      }
   }

   private static ViewsheetAction vsAction(String id) {
      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheet(id);
      action.setEmails("a@b.com");
      return action;
   }

   private static XAsset asset(String type, String path, IdentityID user) {
      return SUtil.getXAsset(type, path, user);
   }

   private static IndividualAssetBackupAction backup(XAsset... assets) {
      IndividualAssetBackupAction action = new IndividualAssetBackupAction();
      action.setAssets(Arrays.asList(assets));
      action.setPaths("backup/x.zip");
      return action;
   }

   private static int taskCount = 0;

   private static ScheduleTask task(String name, ScheduleAction action) {
      ScheduleTask task = new ScheduleTask(name + "_" + (++taskCount));
      task.setOwner(new IdentityID("admin", ORG));
      task.addCondition(TimeCondition.at(1, 0, 0));
      task.addAction(action);
      return task;
   }

   private static String taskKey(ScheduleTask task) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK,
                            "/" + task.getTaskId(), null, ORG).toIdentifier();
   }

   private String store(ScheduleTask task) {
      String key = taskKey(task);
      scheduleManager.getOrgTaskMap(ORG).put(key, task);
      return key;
   }

   private ScheduleTask reload(String key) {
      ScheduleTaskMap map = scheduleManager.getOrgTaskMap(ORG);
      map.clearCache();
      return map.get(key);
   }

   private String reloadedAssetPath(String key, int index) {
      ScheduleTask loaded = reload(key);
      assertNotNull(loaded, "the task must load");
      return ((IndividualAssetBackupAction) loaded.getAction(0)).getAssets().get(index).getPath();
   }

   private static String assetPath(ScheduleTask task) {
      assertTrue(task.getActionCount() > 0, "actions dropped on parse");
      return ((IndividualAssetBackupAction) task.getAction(0)).getAssets().get(0).getPath();
   }

   private static Document rawDocument(String key) throws Exception {
      return IndexedStorage.getIndexedStorage().getDocument(key, ORG);
   }

   private static String rawActionAttr(String key, String attr) throws Exception {
      Element action = (Element)
         rawDocument(key).getDocumentElement().getElementsByTagName("Action").item(0);
      return action.getAttribute(attr);
   }

   private static List<Element> rawXAssets(String key) throws Exception {
      return xassets(rawDocument(key));
   }

   private static List<Element> xassets(Document doc) {
      org.w3c.dom.NodeList nodes = doc.getDocumentElement().getElementsByTagName("XAsset");
      List<Element> result = new ArrayList<>();

      for(int i = 0; i < nodes.getLength(); i++) {
         result.add((Element) nodes.item(i));
      }

      return result;
   }

   private void patchXAsset(String key, java.util.function.Consumer<Element> patch)
      throws Exception
   {
      IndexedStorage storage = IndexedStorage.getIndexedStorage();
      Document doc = storage.getDocument(key, ORG);
      patch.accept(xassets(doc).get(0));
      storage.putDocument(key, doc, ScheduleTask.class.getName(), ORG);
      scheduleManager.getOrgTaskMap(ORG).clearCache();
   }

   @Configuration
   static class Beans {
      // the constructor is package private; the real service backs LocalDependencyHandler
      @Bean
      public DependencyStorageService dependencyStorageService(KeyValueStorageManager storage)
         throws Exception
      {
         Constructor<DependencyStorageService> ctor =
            DependencyStorageService.class.getDeclaredConstructor(KeyValueStorageManager.class);
         ctor.setAccessible(true);
         return ctor.newInstance(storage);
      }
   }
}
