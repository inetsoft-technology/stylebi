/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.util;

/*
 * Bug #85509: renaming a user saved every viewsheet, bookmark and folder of the organization. Only
 * the assets that refer to the renamed user may be saved, and the dependencies are only updated for
 * an asset whose key changes.
 *
 * The migration tasks swallow their errors, so every test asserts on the stored content.
 */

import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.sree.security.User;
import inetsoft.sree.security.Group;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.util.Identity;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class BlobIndexedStorageUserRenameScopeTest {
   @Autowired
   private IndexedStorage indexedStorage;

   @Autowired
   private DependencyHandler dependencyHandler;

   private Set<String> initialKeys;

   @BeforeEach
   void setUp() {
      initialKeys = new HashSet<>(indexedStorage.getKeys(null, ORG));
      reset(dependencyHandler);
   }

   @AfterEach
   void tearDown() throws Exception {
      for(String key : indexedStorage.getKeys(null, ORG)) {
         if(!initialKeys.contains(key)) {
            indexedStorage.remove(key);
         }
      }

      indexedStorage.removeStorage(COPY_ORG);
   }

   @Test
   void userRename_savesNothingThatDoesNotReferToTheUser() throws Exception {
      seedViewsheet(globalSheet("plain"), sheet());
      seedViewsheet(privateSheet("private", "alice"), sheet());

      Viewsheet webLink = sheet();
      addText(webLink, "Text1", new Hyperlink("http://www.inetsoft.com"));
      String webLinkKey = seedViewsheet(globalSheet("webLink"), webLink);
      // the link reference of the real serializer has no bookmark user
      assertEquals(1, root(webLinkKey).getElementsByTagName("HyperlinkDef").getLength());

      Viewsheet sheetLink = sheet();
      addText(sheetLink, "Text1", viewsheetLink(globalSheet("plain"), null));
      seedViewsheet(globalSheet("sheetLink"), sheetLink);

      Viewsheet outer = sheet();
      Viewsheet embedded = sheet();
      embedded.getInfo().setName("Viewsheet1");
      embedded.setEntry(globalSheet("plain"));
      outer.addAssembly(embedded);
      String outerKey = seedViewsheet(globalSheet("outer"), outer);
      assertTrue(root(outerKey).getElementsByTagName("viewsheetEntry").getLength() > 0);

      // a link to, and a worksheet of, another organization
      AssetEntry foreignSheet = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "foreign", null, "other-org");
      AssetEntry foreignWorksheet = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "foreignWs", null, "other-org");
      Viewsheet foreign = new Viewsheet(foreignWorksheet);
      addText(foreign, "Text1", viewsheetLink(foreignSheet, null));
      seedViewsheet(globalSheet("foreignReferences"), foreign);

      // a reference that carries the bookmark id of a global viewsheet
      AssetEntry worksheet = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "ws", null, ORG);
      seedViewsheet(globalSheet("bound"), new Viewsheet(worksheet));
      AssetEntry marked = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "folder/marked", null, ORG);
      marked.setProperty("__bookmark_id__", VSUtil.createBookmarkIdentifier(marked));
      seedViewsheet(globalSheet("markedReference"), new Viewsheet(marked));

      seedBookmark(globalSheet("plain"), "bob", "bob~;~" + ORG);
      seedBookmark(privateSheet("private", "alice"), "bob", null);
      seedFolder("favorites", "dave");
      seedTask("bob", "T1", new User(new IdentityID("bob", ORG)));

      // a positive control, to show that the tasks did run
      Viewsheet created = sheet();
      created.setCreatedBy("nobody");
      String controlKey = seedViewsheet(globalSheet("control"), created);

      Map<String, String> before = snapshot();
      before.remove(controlKey);
      rename("nobody", "nobody2");

      Map<String, String> after = snapshot();
      assertEquals("nobody2", root(controlKey).getAttribute("createdBy"));
      after.remove(controlKey);
      assertEquals(before, after, "no other asset may be saved, moved or added");
      verify(dependencyHandler, never()).renameDependencies(any(), any());
   }

   @Test
   void userRename_updatesCreatedByAndModifiedByWithoutTouchingDependencies() throws Exception {
      Viewsheet created = sheet();
      created.setCreatedBy("carol");
      created.setLastModifiedBy("dave");
      String createdKey = seedViewsheet(globalSheet("created"), created);

      Viewsheet modified = sheet();
      modified.setCreatedBy("dave");
      modified.setLastModifiedBy("carol");
      String modifiedKey = seedViewsheet(globalSheet("modified"), modified);

      rename("carol", "carol2");

      assertEquals("carol2", root(createdKey).getAttribute("createdBy"));
      assertEquals("dave", root(createdKey).getAttribute("modifiedBy"));
      assertEquals("dave", root(modifiedKey).getAttribute("createdBy"));
      assertEquals("carol2", root(modifiedKey).getAttribute("modifiedBy"));
      verify(dependencyHandler, never()).renameDependencies(any(), any());
   }

   @Test
   void userRename_rewritesTheViewsheetsThatUseThePrivateAssetsOfTheUser() throws Exception {
      String bound = seedViewsheet(
         globalSheet("bound"), new Viewsheet(privateWorksheet("ws", "carol")));
      String other = seedViewsheet(
         globalSheet("otherBound"), new Viewsheet(privateWorksheet("ws", "dave")));
      String otherBefore = state(other);

      Viewsheet outer = sheet();
      Viewsheet embedded = sheet();
      embedded.getInfo().setName("Viewsheet1");
      embedded.setEntry(privateSheet("inner", "carol"));
      outer.addAssembly(embedded);
      String outerKey = seedViewsheet(globalSheet("outer"), outer);
      assertTrue(users(bound).contains("carol~;~" + ORG), users(bound).toString());
      assertTrue(users(outerKey).contains("carol~;~" + ORG), users(outerKey).toString());

      rename("carol", "carol2");

      for(String key : List.of(bound, outerKey)) {
         assertFalse(users(key).contains("carol~;~" + ORG), users(key).toString());
         assertTrue(users(key).contains("carol2~;~" + ORG), users(key).toString());
      }

      assertEquals(otherBefore, state(other));
      verify(dependencyHandler, never()).renameDependencies(any(), any());
   }

   @Test
   void userRename_movesTheOwnedViewsheetAndUpdatesItsDependencies() throws Exception {
      String key = seedViewsheet(privateSheet("mine", "carol"), sheet());

      rename("carol", "carol2");

      String newKey = privateSheet("mine", "carol2").toIdentifier(true);
      assertFalse(indexedStorage.contains(key, ORG));
      assertTrue(indexedStorage.contains(newKey, ORG));

      ArgumentCaptor<AssetEntry> oldEntry = ArgumentCaptor.forClass(AssetEntry.class);
      ArgumentCaptor<AssetEntry> newEntry = ArgumentCaptor.forClass(AssetEntry.class);
      verify(dependencyHandler).renameDependencies(oldEntry.capture(), newEntry.capture());
      assertEquals(key, oldEntry.getValue().toIdentifier(true));
      assertEquals(newKey, newEntry.getValue().toIdentifier(true));
   }

   @Test
   void userRename_updatesTheBookmarkUserOfHyperlinks() throws Exception {
      AssetEntry target = globalSheet("target");
      Viewsheet vs = sheet();
      addText(vs, "Text1", viewsheetLink(target, "carol"));
      addText(vs, "Text2", viewsheetLink(target, "dave"));

      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      TableHyperlinkAttr attr = new TableHyperlinkAttr();
      attr.setHyperlink(new TableDataPath(-1, TableDataPath.DETAIL, "string",
                                          new String[] { "state" }),
                        viewsheetLink(target, "carol"));
      ((TableVSAssemblyInfo) table.getInfo()).setHyperlinkAttr(attr);
      vs.addAssembly(table);

      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      VSChartDimensionRef dimension = new VSChartDimensionRef();
      dimension.setGroupColumnValue("state");
      dimension.setHyperlink(viewsheetLink(target, "carol"));
      chart.getVSChartInfo().addXField(dimension);
      vs.addAssembly(chart);
      String key = seedViewsheet(globalSheet("links"), vs);

      List<String> before = bookmarkUsers(key);
      // the text, table and chart links, a link reference has no bookmark user
      assertEquals(3, Collections.frequency(before, "carol~;~" + ORG), before.toString());

      rename("carol", "carol2");

      List<String> expected = new ArrayList<>(before);
      expected.replaceAll(u -> u.equals("carol~;~" + ORG) ? "carol2~;~" + ORG : u);
      assertEquals(expected, bookmarkUsers(key));
      verify(dependencyHandler, never()).renameDependencies(any(), any());
   }

   @Test
   void userRename_updatesTheDefaultBookmarkUser() throws Exception {
      String matching = seedBookmark(globalSheet("a"), "bob", "carol~;~" + ORG);
      String other = seedBookmark(globalSheet("b"), "bob", "dave~;~" + ORG);
      String otherBefore = state(other);

      rename("carol", "carol2");

      assertEquals("carol2~;~" + ORG, root(matching).getAttribute("defaultBookmarkUser"));
      assertEquals(otherBefore, state(other));
      verify(dependencyHandler, never()).renameDependencies(any(), any());
   }

   @Test
   void unrelatedRename_keepsBookmarkKeys() throws Exception {
      String onPrivate = seedBookmark(privateSheet("f/a", "alice"), "bob", null);
      String onGlobal = seedBookmark(globalSheet("f/g"), "bob", null);
      Map<String, String> before = snapshot();

      rename("nobody", "nobody2");

      assertEquals(before, snapshot());
      assertTrue(indexedStorage.contains(onPrivate, ORG));
      assertTrue(indexedStorage.contains(onGlobal, ORG));
   }

   @Test
   void viewsheetOwnerRename_renamesOnlyTheSheetOwnerInTheBookmarkKey() throws Exception {
      String onPrivate = seedBookmark(privateSheet("f/a", "alice"), "bob", null);
      String onGlobal = seedBookmark(globalSheet("f/g"), "bob", null);

      rename("alice", "alice2");

      String moved = bookmarkKey(privateSheet("f/a", "alice2"), "bob");
      assertTrue(indexedStorage.contains(moved, ORG), indexedStorage.getKeys(null, ORG).toString());
      assertFalse(indexedStorage.contains(onPrivate, ORG));
      assertTrue(indexedStorage.contains(onGlobal, ORG));
   }

   @Test
   void bookmarkOwnerRename_renamesOnlyTheBookmarkOwnerInTheKey() throws Exception {
      String onPrivate = seedBookmark(privateSheet("f/a", "alice"), "bob", null);
      String onGlobal = seedBookmark(globalSheet("f/g"), "bob", null);
      String own = seedBookmark(privateSheet("f/b", "bob"), "bob", null);

      rename("bob", "bob2");

      for(String key : List.of(onPrivate, onGlobal, own)) {
         assertFalse(indexedStorage.contains(key, ORG), key);
      }

      for(String key : List.of(bookmarkKey(privateSheet("f/a", "alice"), "bob2"),
                               bookmarkKey(globalSheet("f/g"), "bob2"),
                               bookmarkKey(privateSheet("f/b", "bob2"), "bob2")))
      {
         assertTrue(indexedStorage.contains(key, ORG), indexedStorage.getKeys(null, ORG).toString());
      }
   }

   @Test
   void userRename_savesOnlyTheFoldersWithAFavoriteOfTheUser() throws Exception {
      String first = seedFolder("first", "carol", "dave");
      String last = seedFolder("last", "dave", "carol");
      String other = seedFolder("other", "dave");
      String otherBefore = state(other);

      rename("carol", "carol2");

      assertEquals(Set.of("carol2~;~" + ORG, "dave~;~" + ORG), favorites(first));
      assertEquals(Set.of("carol2~;~" + ORG, "dave~;~" + ORG), favorites(last));
      assertEquals(otherBefore, state(other));
   }

   @Test
   void groupRename_savesOnlyTheTasksThatReferToTheGroup() throws Exception {
      String groupTask = seedTask("bob", "T1", new Group(new IdentityID("sales", ORG)));
      String userTask = seedTask("bob", "T2", new User(new IdentityID("bob", ORG)));
      String userBefore = state(userTask);

      indexedStorage.migrateStorageData(new IdentityID("sales", ORG),
                                        new IdentityID("sales2", ORG), Identity.GROUP);

      assertEquals("sales2~;~" + ORG, root(groupTask).getAttribute("idname"));
      assertEquals(userBefore, state(userTask));
   }

   @Test
   void organizationCopy_stillSavesEveryAsset() throws Exception {
      Viewsheet webLink = sheet();
      addText(webLink, "Text1", new Hyperlink("http://www.inetsoft.com"));
      List<String> keys = new ArrayList<>();
      keys.add(seedViewsheet(globalSheet("webLink"), webLink));
      keys.add(seedViewsheet(privateSheet("private", "alice"), sheet()));
      AssetEntry marked = globalSheet("marked");
      marked.setProperty("__bookmark_id__", VSUtil.createBookmarkIdentifier(marked));
      keys.add(seedViewsheet(globalSheet("markedReference"), new Viewsheet(marked)));
      keys.add(seedBookmark(globalSheet("webLink"), "bob", "bob~;~" + ORG));
      keys.add(seedFolder("favorites", "dave"));

      indexedStorage.copyStorageData(new Organization(ORG), new Organization(COPY_ORG), false);

      for(String key : keys) {
         String copy = AssetEntry.createAssetEntry(key)
            .cloneAssetEntry(new Organization(COPY_ORG)).toIdentifier(true);
         assertTrue(indexedStorage.contains(copy, COPY_ORG),
                    copy + " " + indexedStorage.getKeys(null, COPY_ORG));
      }

      AssetEntry copy = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "markedReference", null, COPY_ORG);
      Document document = indexedStorage.getDocument(copy.toIdentifier(true), COPY_ORG);
      String xml = document.getDocumentElement().getTextContent();
      assertTrue(xml.contains("__NULL____"), xml);
      assertFalse(xml.contains("__NULL__~;~"), xml);
   }

   private void rename(String from, String to) throws Exception {
      // make a save visible in the modified time
      Thread.sleep(20);

      try(MockedStatic<DependencyStorageService> service =
             Mockito.mockStatic(DependencyStorageService.class))
      {
         service.when(DependencyStorageService::getInstance)
            .thenReturn(mock(DependencyStorageService.class));
         indexedStorage.migrateStorageData(
            new IdentityID(from, ORG), new IdentityID(to, ORG), Identity.USER);
      }
   }

   private static AssetEntry globalSheet(String path) {
      return new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null, ORG);
   }

   private static AssetEntry privateSheet(String path, String user) {
      return new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET, path,
                            new IdentityID(user, ORG), ORG);
   }

   private static Viewsheet sheet() {
      return new Viewsheet();
   }

   private static AssetEntry privateWorksheet(String path, String user) {
      return new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.WORKSHEET, path,
                            new IdentityID(user, ORG), ORG);
   }

   /** The owners of the assets referred to by a stored document. */
   private List<String> users(String key) {
      List<String> users = new ArrayList<>();
      NodeList nodes = root(key).getElementsByTagName("user");

      for(int i = 0; i < nodes.getLength(); i++) {
         users.add(Tool.getValue((Element) nodes.item(i)));
      }

      return users;
   }

   private String seedViewsheet(AssetEntry entry, Viewsheet viewsheet) throws Exception {
      String key = entry.toIdentifier(true);
      indexedStorage.putXMLSerializable(key, viewsheet);
      assertTrue(indexedStorage.contains(key, ORG), key);
      return key;
   }

   private static void addText(Viewsheet vs, String name, Hyperlink link) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      ((TextVSAssemblyInfo) text.getInfo()).setHyperlinkValue(link);
      // the runtime link, the link reference saved next to the link is derived from it
      ((TextVSAssemblyInfo) text.getInfo()).setHyperlink(link);
      vs.addAssembly(text);
   }

   private static Hyperlink viewsheetLink(AssetEntry target, String bookmarkUser) {
      Hyperlink link = new Hyperlink(target.toIdentifier(), Hyperlink.VIEWSHEET_LINK);

      if(bookmarkUser != null) {
         link.setBookmarkName("b1");
         link.setBookmarkUser(bookmarkUser + "~;~" + ORG);
      }

      return link;
   }

   private static String bookmarkKey(AssetEntry sheet, String user) {
      return new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET_BOOKMARK,
                            VSUtil.createBookmarkIdentifier(sheet), new IdentityID(user, ORG), ORG)
         .toIdentifier(true);
   }

   private String seedBookmark(AssetEntry sheet, String user, String defaultUser) throws Exception {
      String key = bookmarkKey(sheet, user);
      String attr = defaultUser == null ? "" : " defaultBookmarkUser=\"" + defaultUser + "\"";
      Document document = Tool.parseXML(new StringReader("<bookmarks" + attr + "/>"));
      indexedStorage.putDocument(key, document, VSBookmark.class.getName(), ORG);
      return key;
   }

   private String seedFolder(String path, String... users) throws Exception {
      String key = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, path, null, ORG).toIdentifier();
      AssetEntry child = globalSheet(path + "/child");

      for(String user : users) {
         child.addFavoritesUser(user + "~;~" + ORG);
      }

      AssetFolder folder = new AssetFolder();
      folder.addEntry(child);
      indexedStorage.putXMLSerializable(key, folder);
      return key;
   }

   private Set<String> favorites(String key) throws Exception {
      AssetFolder folder = (AssetFolder) indexedStorage.getXMLSerializable(key, null, ORG);
      return new HashSet<>(folder.getEntries()[0].getFavoritesUsers());
   }

   private String seedTask(String owner, String name, Identity executeAs) throws Exception {
      IdentityID ownerID = new IdentityID(owner, ORG);
      String taskId = ownerID.convertToKey() + ":" + name;
      ScheduleTask task = new ScheduleTask(taskId);
      task.setOwner(ownerID);
      task.setIdentity(executeAs);
      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheet(globalSheet("plain").toIdentifier(true));
      action.setEmails("other(User)");
      task.addAction(action);

      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      task.writeXML(writer);
      writer.flush();
      Document document = Tool.parseXML(new StringReader(buffer.toString()));
      String key = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK,
                                  "/" + taskId, ownerID, ORG).toIdentifier();
      indexedStorage.putDocument(key, document, ScheduleTask.class.getName(), ORG);
      return key;
   }

   /** The stored content and modified time of every asset of the organization. */
   private Map<String, String> snapshot() {
      Map<String, String> result = new TreeMap<>();

      for(String key : indexedStorage.getKeys(null, ORG)) {
         result.put(key, state(key));
      }

      return result;
   }

   private String state(String key) {
      return indexedStorage.getDigest(key, ORG) + "@" + indexedStorage.lastModified(key, ORG);
   }

   private Element root(String key) {
      Document document = indexedStorage.getDocument(key, ORG);
      assertNotNull(document, key);
      return document.getDocumentElement();
   }

   private List<String> bookmarkUsers(String key) {
      List<String> users = new ArrayList<>();
      NodeList nodes = root(key).getElementsByTagName("*");

      for(int i = 0; i < nodes.getLength(); i++) {
         Element element = (Element) nodes.item(i);

         if(element.hasAttribute("BookmarkUser")) {
            users.add(element.getAttribute("BookmarkUser"));
         }
      }

      return users;
   }

   private static final String ORG = "host-org";
   private static final String COPY_ORG = "rename_scope_copy_org";
}
