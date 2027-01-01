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

import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #86186: if a column takes the old name of another one in the same save (amount to qty and
 * qty to qty_old), the dependents of the worksheet must not end with both on one name.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChainedColumnRenameTest extends RenameTestSupport {
   @TempDir
   Path tempDir;

   @ParameterizedTest
   @CsvSource({ "qty, qty_old", "qty, amount" })
   void chainAndSwap(String amount, String qty) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = viewsheet("vs", dashboard(ws));
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T.amount", amount, "T.qty", qty);

      assertStates(states("T", amount, qty), entry, ALICE);
      assertEquals("var a = data['" + amount + "']; T." + qty + "; T['" + amount + "'];",
                   load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void renamesTwiceInOneList() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = viewsheet("vs", dashboard(ws));
      addBookmark(entry, ALICE);
      RenameInfo amount = columnRename(ws, "T", "amount", "qty");
      RenameInfo qty = columnRename(ws, "T", "qty", "qty_old");

      transform(entry, amount, qty, amount, qty);

      assertStates(states("T", "qty", "qty_old"), entry, ALICE);
   }

   // tables and columns take each other's names in the same save
   @Test
   void swappedTablesWithChainedColumns() throws Exception {
      AssetEntry ws = worksheet("ws", "A", "B");
      Viewsheet vs = addAll(new Viewsheet(ws), "1", table("A"), "amount");
      addAll(vs, "2", table("B"), "qty");
      // a dashboard renames the fields of all tables by the table of the first one, chain or not
      vs.removeCalcField("B", "CF2");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      transform(entry, tableRename(ws, "A", "B"), columnRename(ws, "B", "amount", "qty"),
                columnRename(ws, "B", "qty", "qty_old"), tableRename(ws, "B", "A"),
                columnRename(ws, "A", "qty", "amount"), columnRename(ws, "A", "amount", "x"));

      Map<String, String> expected = allStates("", "1", "B", "qty");
      expected.putAll(allStates("", "2", "A", "amount"));
      expected.remove("CF2");
      assertStates(expected, entry, ALICE);
   }

   // a script names the columns of all tables
   @Test
   void chainOverTwoTablesInScript() throws Exception {
      AssetEntry ws = worksheet("ws", "A", "B");
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "Chart1", table("A"), "amount");
      vs.getViewsheetInfo().setOnInit("A.amount; B.qty;");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "A.amount", "qty", "B.qty", "qty_old");

      assertStates(Map.of("Chart1", "A Max(qty)"), entry, ALICE);
      assertEquals("A.qty; B.qty_old;", load(entry).getViewsheetInfo().getOnInit());
   }

   // converted freehand cells hold the column in Sum(..) and in the formula
   @Test
   void chainInConvertedCells() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "Calc1", table("T"), "Sum(amount)", "Sum");
      addCalcTable(vs, "Calc2", table("T"), "Correlation(amount)", "Correlation(qty)");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T.amount", "qty", "T.qty", "qty_old");

      assertStates(Map.of("Calc1", "T Sum(qty)/Sum",
                          "Calc2", "T Correlation(qty)/Correlation(qty_old)"), entry, ALICE);
   }

   @Test
   void taskParameters() throws Exception {
      AssetEntry ws = worksheet("ws", "T");

      assertEquals(List.of(ws.getPath() + "/T", "qty", "qty_old"),
                   renameTask(ws, "T", columnRename(ws, "T", "amount", "qty"),
                              columnRename(ws, "T", "qty", "qty_old")));
   }

   // a task finds its parameters by the table, so the tables must be renamed first
   @Test
   void taskParametersWithChainedTables() throws Exception {
      AssetEntry ws = worksheet("ws", "T");

      assertEquals(List.of(ws.getPath() + "/Sales", "qty", "qty_old"),
                   renameTask(ws, "New", tableRename(ws, "New", "Sales"),
                              columnRename(ws, "Sales", "amount", "qty"),
                              columnRename(ws, "Sales", "qty", "qty_old"),
                              tableRename(ws, "Sales", "Sales_old"),
                              columnRename(ws, "Sales_old", "x", "y")));
   }

   // the entity's names in a parameter are renamed although no table was
   @Test
   void taskParametersKeepRenameOfEntity() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      RenameInfo entity = tableRename(ws, "Cust", "Client");
      entity.setTable("T");
      entity.setParentRenameInfo(new RenameInfo("Cust", "Client", RenameInfo.LOGIC_MODEL |
                                                RenameInfo.TABLE, "Model", "Client"));

      assertEquals(List.of(ws.getPath() + "/T", "Client.amount", "qty_old"),
                   renameTask(ws, "T", "Cust.amount", entity,
                              columnRename(ws, "T", "amount", "qty"),
                              columnRename(ws, "T", "qty", "qty_old")));
   }

   @ParameterizedTest
   @CsvSource({ "WORKSHEET", "LOGIC_MODEL" })
   void drillParameters(String type) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry drill = "WORKSHEET".equals(type) ? entry(AssetEntry.Type.WORKSHEET, "drill") :
         model("F/ds", "Model");

      assertEquals(List.of("qty", "qty_old"), renameFile(
         drill, "<r><XDrillInfo><drillPath linkType=\"8\"><parameterField name=\"a\" " +
            "field=\"amount\"/><parameterField name=\"b\" field=\"qty\"/></drillPath>" +
            "</XDrillInfo></r>", "field=\"(.*?)\"", columnRename(ws, "T", "amount", "qty"),
         columnRename(ws, "T", "qty", "qty_old")));
   }

   // this order never needed the temporary names
   @Test
   void chainFromTheEnd() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = dashboard(ws);
      addChart(vs, "ChartTotal", table("T"), "qty_total");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      transform(entry, columnRename(ws, "T", "qty", "qty_old"),
                columnRename(ws, "T", "amount", "qty"), columnRename(ws, "T", "qty_total", "sum"));

      Map<String, String> expected = states("T", "qty", "qty_old");
      expected.put("ChartTotal", "T Max(sum)");
      assertStates(expected, entry, ALICE);
   }

   // a column that is not renamed may have a letter of a temporary name
   @Test
   void columnNamedAsLetterOfTemporaryName() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "Chart1", table("T"), "\uA000");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      transform(entry, columnRename(ws, "T", "amount", "qty"),
                columnRename(ws, "T", "qty", "qty_old"));

      assertEquals(Map.of("Chart1", "T Sum(\uA000)"), describe(load(entry)));
      assertEquals(Map.of("Chart1", "T Max(\uA000)"), describe(restore(entry, ALICE)));
   }

   // Bug #86267: the renames of a model are split too, and what the worksheet passes on follows
   @Test
   void modelChainThroughWorksheet() throws Exception {
      Worksheet ws = new Worksheet();
      BoundTableAssembly bound = new BoundTableAssembly(ws, "Q");
      bound.setSourceInfo(new SourceInfo(SourceInfo.MODEL, "F/ds", "Model"));
      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "region", "amount", "qty" }) {
         columns.addAttribute(new ColumnRef(new AttributeRef("Cust", column)));
      }

      bound.setColumnSelection(columns, false);
      ws.addAssembly(bound);
      AssetEntry wsEntry = entry(AssetEntry.Type.WORKSHEET, "ws");
      repository.setSheet(wsEntry, ws, null, true);
      Viewsheet vs = new Viewsheet(wsEntry);
      addChart(vs, "Chart1", table("Q"), "amount");
      addChart(vs, "Chart2", table("Q"), "qty");
      AssetEntry entry = viewsheet("vs", vs);

      transform(wsEntry, attributeRename("amount", "qty"), attributeRename("qty", "qty_old"));

      columns = ((TableAssembly) ((Worksheet) loadSheet(wsEntry)).getAssembly("Q"))
         .getColumnSelection(false);
      assertEquals("qty", columns.getAttribute(1).getAttribute());
      assertEquals("qty_old", columns.getAttribute(2).getAttribute());
      assertEquals(Map.of("Chart1", "Q Sum(qty)", "Chart2", "Q Sum(qty_old)"),
                   describe(load(entry)));
      assertNoTemporaryName(getXml(wsEntry));
      assertNoTemporaryName(getXml(entry));
   }

   @Test
   void noChainReturnsSameList() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      List<RenameInfo> infos = List.of(
         columnRename(ws, "T", "a", "b"), columnRename(ws, "T", "c", "Sum(b)"),
         tableRename(ws, "b", "a"), attributeRename("b", "c"), attributeRename("c", "d"));

      assertSame(infos, AssetDependencyTransformer.splitColumnRenames(infos));
      assertSame(infos, AssetDependencyTransformer.orderTaskRenames(infos));
   }

   // the list is shared by all dependents, and its renames must not change
   @Test
   void temporaryNames() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      RenameInfo table = tableRename(ws, "S", "T");
      List<RenameInfo> infos = List.of(
         table, columnRename(ws, "T", "amount", "\uA001"), columnRename(ws, "T", "\uA001", "x"),
         tableRename(ws, "U", "V"));

      List<RenameInfo> split = AssetDependencyTransformer.splitColumnRenames(infos);

      assertEquals(6, split.size());
      assertSame(table, split.get(0));
      assertSame(infos.get(3), split.get(5));
      String temp1 = split.get(1).getNewName();
      String temp2 = split.get(2).getNewName();
      assertNotEquals(temp1, temp2);
      assertEquals(List.of("amount", "\uA001", temp1, temp2),
                   split.subList(1, 5).stream().map(RenameInfo::getOldName).toList());
      assertEquals(List.of(temp1, temp2, "\uA001", "x"),
                   split.subList(1, 5).stream().map(RenameInfo::getNewName).toList());
      assertTrue((temp1 + temp2).chars().allMatch(Character::isJavaIdentifierStart));
      assertFalse((temp1 + temp2).contains("\uA001"));
      assertEquals("amount", infos.get(1).getOldName());
      assertEquals("\uA001", infos.get(1).getNewName());
   }

   private static Viewsheet dashboard(AssetEntry ws) {
      Viewsheet vs = addAll(new Viewsheet(ws), "1", table("T"), "amount");
      addAll(vs, "2", table("T"), "qty");
      vs.getViewsheetInfo().setOnInit("var a = data['amount']; T.qty; T['amount'];");
      return vs;
   }

   private static Map<String, String> states(String table, String amount, String qty) {
      Map<String, String> states = allStates("", "1", table, amount);
      states.putAll(allStates("", "2", table, qty));
      return states;
   }

   private static RenameInfo attributeRename(String oname, String nname) {
      RenameInfo info = new RenameInfo("Cust." + oname, "Cust." + nname,
                                       RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN, "Model",
                                       "Cust");
      info.setPrefix("F/ds");
      info.setOldEntity("Cust");
      return info;
   }

   private List<String> renameTask(AssetEntry ws, String table, RenameInfo... infos)
      throws Exception
   {
      return renameTask(ws, table, "amount", infos);
   }

   /**
    * @return the table and the two parameters of the task after the renames.
    */
   private List<String> renameTask(AssetEntry ws, String table, String parameter,
                                   RenameInfo... infos)
      throws Exception
   {
      AssetEntry task = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                       AssetEntry.Type.SCHEDULE_TASK, "/task", null, ORG);
      return renameFile(
         task, "<Task><Action><queryEntry><assetEntry scope=\"1\" type=\"" +
            AssetEntry.Type.TABLE.id() + "\"><path><![CDATA[" + ws.getPath() + "/" + table +
            "]]></path></assetEntry></queryEntry><queryParameters><map><entry><key>p1</key>" +
            "<value><![CDATA[" + parameter + "]]></value></entry><entry><key>p2</key>" +
            "<value><![CDATA[qty]]></value></entry></map></queryParameters></Action></Task>",
         "CDATA\\[(.*?)\\]\\]", infos);
   }

   private List<String> renameFile(AssetEntry entry, String xml, String pattern,
                                   RenameInfo... infos)
      throws Exception
   {
      Path file = tempDir.resolve("asset.xml");
      Files.writeString(file, xml);
      RenameDependencyInfo dinfo = task(List.of(infos), entry);
      dinfo.setAssetFile(entry, file.toFile());
      assertTrue(DependencyTransformer.renameDep(dinfo, false));
      String result = Files.readString(file);
      assertNoTemporaryName(result);
      Matcher matcher = Pattern.compile(pattern).matcher(result);
      List<String> values = new ArrayList<>();

      while(matcher.find()) {
         values.add(matcher.group(1));
      }

      return values;
   }
}
