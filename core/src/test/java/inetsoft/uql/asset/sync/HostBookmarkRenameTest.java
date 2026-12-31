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
package inetsoft.uql.asset.sync;

import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #86187: a bookmark of a dashboard that embeds a renamed one holds the state of the embedded
 * assemblies, and the rename must reach it although the host does not use the renamed worksheet.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class HostBookmarkRenameTest extends RenameTestSupport {
   @TempDir
   Path tempDir;

   // both worksheets have a table of that name, and only the embedded dashboard uses the renamed
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void renamesEmbeddedState(boolean threaded) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", worksheet("ws2", "Sales"), embedded);
      AssetEntry top = host("c", null, host);
      AssetEntry own = store(new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
                                            "own" + id, ALICE, ORG), createHost(null, embedded));
      addBookmark(host, ALICE);
      addBookmark(host, BOB);
      addBookmark(top, ALICE);
      addBookmark(own, ALICE);

      assertTrue(DependencyTransformer.renameDep(
         createRenames(ws, "Sales", "Revenue", "Revenue.amount", "money"), threaded));

      Map<String, String> expected = states("", "Sales", "amount");
      expected.putAll(states("VS1.", "Revenue", "money"));
      assertBookmark(expected, host, ALICE);
      assertBookmark(expected, host, BOB);
      assertBookmark(states("VS1.", "Revenue", "money"), own, ALICE);
      Map<String, String> nested = states("VS1.", "Sales", "amount");
      nested.putAll(states("VS1.VS1.", "Revenue", "money"));
      assertBookmark(nested, top, ALICE);
   }

   // a host of two renamed dashboards gets their renames once
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void swappedTablesWithChainedColumns(boolean threaded) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales", "Other");
      AssetEntry first = viewsheet("a1", dashboard(ws, "Sales"));
      AssetEntry second = viewsheet("a2", dashboard(ws, "Other"));
      AssetEntry host = host("b", worksheet("ws2", "Sales"), first, second);
      addBookmark(host, ALICE);

      assertTrue(DependencyTransformer.renameDep(task(List.of(
         tableRename(ws, "Sales", "Other"), tableRename(ws, "Other", "Sales"),
         columnRename(ws, "Other", "amount", "qty"), columnRename(ws, "Other", "qty", "n")),
         first, second), threaded));

      Map<String, String> expected = states("", "Sales", "amount");
      expected.putAll(states("VS1.", "Other", "qty"));
      expected.putAll(states("VS2.", "Sales", "amount"));
      assertBookmark(expected, host, ALICE);
   }

   // a plain table does not name its source in a bookmark, and its table becomes Sales
   @ParameterizedTest
   @CsvSource({ "false, money, qty", "true, money, qty", "false, qty, amount", "true, qty, amount",
                "false, qty, qty_old", "true, qty, qty_old" })
   void swappedTablesWithPlainTable(boolean threaded, String amount, String qty) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales", "Other");
      Viewsheet vs = new Viewsheet(ws);
      TableVSAssembly table = new TableVSAssembly(vs, "Table");
      table.setSourceInfo(table("Other"));
      ColumnSelection columns = new ColumnSelection();
      List.of("region", "amount", "qty").forEach(
         name -> columns.addAttribute(new ColumnRef(new AttributeRef(null, name))));
      table.setColumnSelection(columns);
      vs.addAssembly(table);
      AssetEntry embedded = viewsheet("a", vs);
      AssetEntry host = host("b", null, embedded);
      AssetEntry top = host("c", null, host);
      addBookmark(host, ALICE);
      addBookmark(top, ALICE);

      assertTrue(DependencyTransformer.renameDep(
         createRenames(ws, "Sales", "temp", "Other", "Sales", "temp", "Other",
                       "Sales.amount", amount, "Sales.qty", qty), threaded));

      List<String> expected = List.of("region", amount, qty);
      assertEquals(expected, getColumns(load(embedded), "Table"));
      Viewsheet state = (Viewsheet) restore(host, ALICE).getAssembly("VS1");
      assertEquals(expected, getColumns(state, "VS1.Table"));
      state = (Viewsheet) ((Viewsheet) restore(top, ALICE).getAssembly("VS1"))
         .getAssembly("VS1.VS1");
      assertEquals(expected, getColumns(state, "VS1.VS1.Table"));
      assertNoTemporaryName(getBookmarkXml(host, ALICE));
      assertNoTemporaryName(getBookmarkXml(top, ALICE));
   }

   // a host in the task gets the renames of the embedded dashboard with its own
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void swappedTablesWithHostInTask(boolean sameWorksheet) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales", "Other");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", sameWorksheet ? ws : worksheet("ws2", "Sales"), embedded);
      addBookmark(host, ALICE);

      assertTrue(DependencyTransformer.renameDep(task(List.of(
         tableRename(ws, "Sales", "Other"), tableRename(ws, "Other", "Sales")),
         embedded, host), false));

      Map<String, String> states = describe(restore(host, ALICE));
      states("VS1.", "Other", "amount").forEach(
         (name, state) -> assertEquals(state, states.get(name), name));
      assertNoTemporaryName(getBookmarkXml(host, ALICE));
   }

   // the embedded dashboard depends on the model through its worksheet
   @Test
   void renamedThroughWorksheet() throws Exception {
      Worksheet sheet = new Worksheet();
      BoundTableAssembly table = new BoundTableAssembly(sheet, "Sales");
      table.setSourceInfo(new SourceInfo(SourceInfo.MODEL, "F/ds", "Model"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef("Cust", "region")));
      columns.addAttribute(new ColumnRef(new AttributeRef("Cust", "amount")));
      table.setColumnSelection(columns, false);
      sheet.addAssembly(table);
      AssetEntry ws = entry(AssetEntry.Type.WORKSHEET, "ws1");
      repository.setSheet(ws, sheet, null, true);
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", worksheet("ws2", "Sales"), embedded);
      addBookmark(host, ALICE);
      RenameInfo info = new RenameInfo("Cust.amount", "Cust.money", RenameInfo.LOGIC_MODEL |
                                       RenameInfo.COLUMN, "Model", "Cust");
      info.setPrefix("F/ds");
      info.setOldEntity("Cust");

      transform(ws, info);

      Map<String, String> expected = states("", "Sales", "amount");
      expected.putAll(states("VS1.", "Sales", "money"));
      assertBookmark(expected, host, ALICE);
   }

   // the server stopped after the embedded dashboard, and the task is replayed
   @Test
   void replayedTask() throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", null, embedded);
      addBookmark(host, ALICE);
      List<RenameInfo> infos = List.of(tableRename(ws, "Sales", "Revenue"));
      AssetDependencyTransformer.renameDep(embedded, null, infos, true);

      for(int i = 0; i < 2; i++) {
         assertTrue(DependencyTransformer.renameDep(task(infos, embedded), true));
         assertBookmark(states("VS1.", "Revenue", "amount"), host, ALICE);
      }
   }

   @Test
   void hostDocumentIsNotChanged() throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", worksheet("ws2", "Sales"), embedded);
      addBookmark(host, ALICE);
      String xml = getXml(host);

      renameInWorksheet(ws, "Sales", "Revenue", "Revenue.amount", "money");

      assertEquals(xml, getXml(host));
   }

   // the state must go on matching the names that the embedded dashboard still has
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void failedEmbeddedDashboard(boolean threaded) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", null, embedded);
      addBookmark(host, ALICE);
      String bookmark = getBookmarkXml(host, ALICE);
      AssetRepository spy = spy(repository);
      doThrow(new IllegalStateException("test")).doCallRealMethod().when(spy)
         .getStorage(embedded);

      assertFalse(renameWith(spy, task(List.of(tableRename(ws, "Sales", "Revenue")), embedded),
                             threaded));

      assertEquals(bookmark, getBookmarkXml(host, ALICE));
   }

   // the bookmark is right again once the failed dashboard is renamed too
   @Test
   void failedDashboardBesideRenamedOne() throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry failed = viewsheet("a1", dashboard(ws, "Sales"));
      AssetEntry renamed = viewsheet("a2", dashboard(ws, "Sales"));
      AssetEntry host = host("b", null, failed, renamed);
      addBookmark(host, ALICE);
      AssetRepository spy = spy(repository);
      doThrow(new IllegalStateException("test")).doCallRealMethod().when(spy).getStorage(failed);
      RenameDependencyInfo dinfo = task(List.of(
         tableRename(ws, "Sales", "Revenue"), columnRename(ws, "Revenue", "amount", "money")),
         failed, renamed);

      assertFalse(renameWith(spy, dinfo, false));
      assertTrue(DependencyTransformer.renameDep(dinfo, false));

      Map<String, String> expected = states("VS1.", "Revenue", "money");
      expected.putAll(states("VS2.", "Revenue", "money"));
      assertBookmark(expected, host, ALICE);
   }

   @Test
   void unreadableDependenciesAreReported() throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      DependencyStorageService service = mock(DependencyStorageService.class);
      when(service.getWithOrg(any(), any())).thenThrow(new IllegalStateException("test"));

      try(MockedStatic<DependencyStorageService> mocked =
             mockStatic(DependencyStorageService.class))
      {
         mocked.when(DependencyStorageService::getInstance).thenReturn(service);
         assertFalse(DependencyTransformer.renameDep(
            task(List.of(tableRename(ws, "Sales", "Revenue")), embedded), false));
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void failedHostIsReported(boolean threaded) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", null, embedded);
      addBookmark(host, ALICE);
      AssetRepository spy = spy(repository);
      doThrow(new IllegalStateException("test")).when(spy).getBookmarkUsers(host);

      assertFalse(renameWith(spy, task(List.of(tableRename(ws, "Sales", "Revenue")), embedded),
                             threaded));
   }

   // a rename that is not stored, or is in an import file, has no hosts yet
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void notStoredRename(boolean file) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry embedded = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry host = host("b", null, embedded);
      addBookmark(host, ALICE);
      String bookmark = getBookmarkXml(host, ALICE);
      RenameDependencyInfo dinfo = task(List.of(tableRename(ws, "Sales", "Revenue")), embedded);

      if(file) {
         Path path = tempDir.resolve("asset.xml");
         Files.writeString(path, "<r>" + getXml(embedded).replaceFirst("<\\?xml.*?\\?>", "") +
            "</r>");
         dinfo.setAssetFile(embedded, path.toFile());
         assertTrue(DependencyTransformer.renameDep(dinfo, false));
         assertTrue(Files.readString(path).contains("Revenue"));
      }
      else {
         dinfo.setUpdateStorage(false);
         assertTrue(DependencyTransformer.renameDep(dinfo, false));
      }

      assertEquals(bookmark, getBookmarkXml(host, ALICE));
   }

   private static boolean renameWith(AssetRepository repository, RenameDependencyInfo dinfo,
                                     boolean threaded)
   {
      AssetRepository old = AssetUtil.getAssetRepository(false);
      AssetUtil.setAssetRepository(false, repository);

      try {
         return DependencyTransformer.renameDep(dinfo, threaded);
      }
      finally {
         AssetUtil.setAssetRepository(false, old);
      }
   }

   private static List<String> getColumns(Viewsheet vs, String name) {
      ColumnSelection columns = ((TableVSAssembly) vs.getAssembly(name)).getColumnSelection();
      return IntStream.range(0, columns.getAttributeCount())
         .mapToObj(i -> columns.getAttribute(i).getAttribute()).toList();
   }

   // without a calculated field, whose copy in a host is not renamed
   private static Viewsheet dashboard(AssetEntry ws, String table) {
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "Chart", table(table), "amount");
      addCrosstab(vs, "Crosstab", table(table), "amount");
      addCalcTable(vs, "Calc", table(table), "Sum(amount)", "Sum");
      addContainer(vs, "Box", table, "amount");
      return vs;
   }

   private static Map<String, String> states(String prefix, String table, String measure) {
      Map<String, String> states = new TreeMap<>();
      states.put(prefix + "Chart", table + " Max(" + measure + ")");
      states.put(prefix + "Crosstab", table + " Max(" + measure + ")");
      states.put(prefix + "Calc", table + " Sum(" + measure + ")/Sum");
      states.put(prefix + "Box_list", table + " " + measure);
      return states;
   }

   /**
    * Store a dashboard that embeds others as VS1, VS2 and so on.
    *
    * @param ws the worksheet of its own assemblies on the table Sales, or null for none.
    */
   private AssetEntry host(String name, AssetEntry ws, AssetEntry... embedded) throws Exception {
      return viewsheet(name, createHost(ws, embedded));
   }

   private Viewsheet createHost(AssetEntry ws, AssetEntry... embedded) throws Exception {
      Viewsheet vs = ws == null ? new Viewsheet() : dashboard(ws, "Sales");

      for(int i = 0; i < embedded.length; i++) {
         embed(vs, "VS" + (i + 1), embedded[i]);
      }

      return vs;
   }

   private void assertBookmark(Map<String, String> expected, AssetEntry entry, IdentityID user)
      throws Exception
   {
      assertEquals(expected, describe(restore(entry, user)));
      assertNoTemporaryName(getBookmarkXml(entry, user));
   }
}
