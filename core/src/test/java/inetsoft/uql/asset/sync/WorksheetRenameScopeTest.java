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

import inetsoft.report.*;
import inetsoft.report.internal.binding.AssetNamedGroupInfo;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A dashboard depends on its base worksheet, and on every worksheet that its scripts read or that
 * an embedded dashboard is based on. The names of tables and columns are only unique within a
 * worksheet, so a rename in one of the others must not change the bindings of the dashboard.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WorksheetRenameScopeTest extends RenameTestSupport {
   @Test
   void tableOfAWorksheetReadByAScript() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry entry = dashboard(base, "t = Sales[1]['amount']; " + query(other), null);

      renameInWorksheet(other, "Sales", "Revenue");

      assertStates(allStates("", "", "Sales", "amount"), entry, ALICE);
      assertEquals("t = Sales[1]['amount']; " + query(other).replace(":Sales", ":Revenue"),
                   load(entry).getViewsheetInfo().getOnInit());

      // the dashboard still follows its own worksheet
      renameInWorksheet(base, "Sales", "Orders", "Orders.amount", "total");

      assertStates(allStates("", "", "Orders", "total"), entry, ALICE);
      assertTrue(load(entry).getViewsheetInfo().getOnInit().contains(":Revenue')"));
   }

   @Test
   void columnOfAWorksheetReadByAScript() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry entry = dashboard(base, query(other) + "; q[1]['amount']", null);

      renameInWorksheet(other, "Sales.amount", "money");

      assertStates(allStates("", "", "Sales", "amount"), entry, ALICE);
      assertEquals(query(other) + "; q[1]['money']", load(entry).getViewsheetInfo().getOnInit());

      renameInWorksheet(base, "Sales", "Orders", "Orders.amount", "total");
      assertStates(allStates("", "", "Orders", "total"), entry, ALICE);
   }

   @Test
   void onLoadReadsAnotherWorksheet() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry entry = dashboard(
         base, null, query(other) + "; q[1]['amount']; Sales[1]['amount']; Chart1.data[1]['amount']");

      renameInWorksheet(other, "Sales", "Revenue", "Revenue.amount", "money");

      assertStates(allStates("", "", "Sales", "amount"), entry, ALICE);
      assertEquals(query(other).replace(":Sales", ":Revenue") +
                      "; q[1]['money']; Sales[1]['amount']; Chart1.data[1]['amount']",
                   load(entry).getViewsheetInfo().getOnLoad());
   }

   @Test
   void freehandScriptReadsBothWorksheets() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      String script = "worksheet['Sales'][1]['amount']; Sales[1]['amount']; data['amount']; " +
         query(other) + "; q[1]['amount']";
      ((VSAssembly) vs.getAssembly("Calc")).getVSAssemblyInfo().setScript(script);
      AssetEntry entry = viewsheet("vs", vs);
      // a query in the script of an assembly is not in the index
      depend(other, entry);
      addBookmark(entry, ALICE);

      renameInWorksheet(other, "Sales", "Revenue", "Revenue.amount", "money");

      String expected = script.replace(":Sales'", ":Revenue'").replace("q[1]['amount']",
                                                                        "q[1]['money']");

      for(Viewsheet sheet : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals(expected,
                      ((VSAssembly) sheet.getAssembly("Calc")).getVSAssemblyInfo().getScript());
      }

      assertStates(allStates("", "", "Sales", "amount"), entry, ALICE);
   }

   @Test
   void modelBaseWithTheNameOfTheTable() throws Exception {
      AssetEntry other = worksheet("other", "Model");
      Viewsheet vs = addAll(new Viewsheet(model("F/ds", "Model")), "", table("Model"),
                            "Cust:amount");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      transform(entry, tableRename(other, "Model", "Revenue"));

      assertStates(allStates("", "", "Model", "Cust:amount"), entry, ALICE);
   }

   @Test
   void privateAndGlobalWorksheetOfOnePath() throws Exception {
      AssetEntry global = worksheet("same", "Sales");
      AssetEntry own = privateEntry(AssetEntry.Type.WORKSHEET, global.getPath());
      repository.setSheet(own, loadSheet(global), null, true);
      AssetEntry entry = privateEntry(AssetEntry.Type.VIEWSHEET, "vs_" + global.getPath());
      Viewsheet vs = addAll(new Viewsheet(own), "", table("Sales"), "amount");
      String script = "runQuery('ws:global:" + own.getPath() + ":Sales'); " +
         "runQuery('ws:alice:" + own.getPath() + ":Sales')";
      vs.getViewsheetInfo().setOnInit(script);
      repository.setSheet(entry, vs, null, true);

      transform(entry, tableRename(global, "Sales", "Revenue"));

      assertEquals(inDashboard(allStates("", "", "Sales", "amount")), describe(load(entry)));
      script = script.replaceFirst(":Sales'", ":Revenue'");
      assertEquals(script, load(entry).getViewsheetInfo().getOnInit());

      transform(entry, tableRename(own, "Sales", "Orders"));

      assertEquals(inDashboard(allStates("", "", "Orders", "amount")), describe(load(entry)));
      assertEquals(script.replace(":Sales'", ":Orders'"),
                   load(entry).getViewsheetInfo().getOnInit());
   }

   /**
    * A host has the calculated fields of an embedded dashboard in its own document. An imported
    * host depends on the worksheet of the embedded dashboard too.
    */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void embeddedDashboardOnAnotherWorksheet(boolean embedded) throws Exception {
      AssetEntry base = worksheet("base", "Sales", "Other"), other = worksheet("other", "Sales");
      Viewsheet inner = addAll(new Viewsheet(other), "I", table("Sales"), "amount");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      vs.getViewsheetInfo().setOnInit("Sales[1]['amount']");
      embed(vs, "VS1", viewsheet("inner", inner));
      AssetEntry entry = viewsheet("host", vs);
      assertEquals(List.of("Sales", "Sales"), getCalcTables(entry));

      transform(entry, tableRename(embedded ? other : base, "Sales", "Revenue"));

      String table = embedded ? "Sales" : "Revenue";
      assertEquals(table + " field['amount']*2", describe(load(entry)).get("CF"));
      assertEquals(table + " Sum(amount)", describe(load(entry)).get("Chart"));
      assertEquals(table + "[1]['amount']", load(entry).getViewsheetInfo().getOnInit());
      assertEquals(List.of("Revenue", "Sales"), getCalcTables(entry).stream().sorted().toList());
      assertEquals(embedded ? "Revenue" : "Sales", getEmbeddedCalcTable(entry));
   }

   @Test
   void hostAndEmbeddedDashboardOnTheWorksheet() throws Exception {
      AssetEntry base = worksheet("base", "Sales");
      Viewsheet inner = addAll(new Viewsheet(base), "I", table("Sales"), "amount");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      embed(vs, "VS1", viewsheet("inner", inner));
      AssetEntry entry = viewsheet("host", vs);

      transform(entry, tableRename(base, "Sales", "Revenue"));

      assertEquals("Revenue Sum(amount)", describe(load(entry)).get("Chart"));
      assertEquals(List.of("Revenue", "Revenue"), getCalcTables(entry));
   }

   /**
    * Names that a rename must not take for the renamed table.
    */
   @Test
   void otherTableNameInAQuery() throws Exception {
      AssetEntry base = worksheet("base", "Sales", "Sales2");
      String script = "runQuery('ws:global:" + base.getPath() + ":Sales2'); " +
         "runQuery('ws:global:" + base.getPath() + ":Sales')";
      AssetEntry entry = dashboard(base, script, script);

      renameInWorksheet(base, "Sales", "Revenue");

      Viewsheet vs = load(entry);
      assertEquals(script.replace(":Sales'", ":Revenue'"), vs.getViewsheetInfo().getOnInit());
      assertEquals(script.replace(":Sales'", ":Revenue'"), vs.getViewsheetInfo().getOnLoad());
   }

   @Test
   void tableNamedAsAColumn() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "amount");
      AssetEntry entry = dashboard(base, "runQuery('ws:global:" + other.getPath() + ":amount')",
                                   null);

      renameInWorksheet(other, "amount", "money");

      assertStates(allStates("", "", "Sales", "amount"), entry, ALICE);
      assertEquals("runQuery('ws:global:" + other.getPath() + ":money')",
                   load(entry).getViewsheetInfo().getOnInit());
   }

   /**
    * The other scripts of a dashboard are renamed as before, with the text of a query only for
    * the renamed worksheet.
    */
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
      q=runQuery('W:Sales');x=q[1]['amount']        | q=runQuery('W:Revenue');x=q[1]['money']
      q=runQuery('W:Sales');x=q[1].amount           | q=runQuery('W:Revenue');x=q[1].amount
      x=runQuery('W:Sales')[1]['amount']            | x=runQuery('W:Revenue')[1]['money']
      q=runQuery('W:Sales');r=q[1];x=r['amount']    | q=runQuery('W:Revenue');r=q[1];x=r['money']
      a=runQuery('W:Sales', [['p',1]]);b=1          | a=runQuery('W:Revenue', [['p',1]]);b=1
      a=runQuery( 'W:Sales' );b=1                   | a=runQuery( 'W:Revenue' );b=1
      a=runQuery('X:Sales');b=1                     | a=runQuery('X:Sales');b=1
      Sales.visible=true                            | Sales.visible=true
      """)
   void scriptsOfTheDashboard(String script, String expected) throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry third = worksheet("third", "Sales");
      String w = "ws:global:" + other.getPath() + ":", x = "ws:global:" + third.getPath() + ":";
      AssetEntry entry = dashboard(base, script.replace("W:", w).replace("X:", x), null);

      transform(entry, tableRename(other, "Sales", "Revenue"),
                columnRename(other, "Revenue", "amount", "money"));

      assertEquals(expected.replace("W:", w).replace("X:", x),
                   load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void componentReadsTheQueryOfOnInit() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      vs.getViewsheetInfo().setOnInit(query(other));
      ((VSAssembly) vs.getAssembly("Chart")).getVSAssemblyInfo().setScript("title=q[1]['amount']");
      AssetEntry entry = viewsheet("vs", vs);

      transform(entry, columnRename(other, "Sales", "amount", "money"));

      assertEquals("title=q[1]['money']", ((VSAssembly) load(entry).getAssembly("Chart"))
         .getVSAssemblyInfo().getScript());
   }

   @Test
   void baseWorksheet() throws Exception {
      AssetEntry base = worksheet("base", "Sales");
      AssetEntry entry = dashboard(base, query(base) + "; Sales[1]['amount']; q[1]['amount']", null);

      renameInWorksheet(base, "Sales", "Revenue", "Revenue.amount", "money");

      assertStates(allStates("", "", "Revenue", "money"), entry, ALICE);
      assertEquals(query(base).replace(":Sales", ":Revenue") +
                      "; Revenue[1]['money']; q[1]['money']",
                   load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void swappedTables() throws Exception {
      AssetEntry base = worksheet("base", "Sales", "Other"), other = worksheet("other", "Sales", "Other");
      String script = "runQuery('ws:global:" + other.getPath() + ":Sales'); " +
         "runQuery('ws:global:" + base.getPath() + ":Sales')";
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      addAll(vs, "2", table("Other"), "qty");
      vs.getViewsheetInfo().setOnLoad(script);
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      Map<String, String> states = allStates("", "", "Sales", "amount");
      states.putAll(allStates("", "2", "Other", "qty"));

      renameInWorksheet(other, "Sales", "tmp", "Other", "Sales", "tmp", "Other");

      assertStates(states, entry, ALICE);
      script = script.replaceFirst(":Sales'", ":Other'");
      assertEquals(script, load(entry).getViewsheetInfo().getOnLoad());

      renameInWorksheet(base, "Sales", "tmp", "Other", "Sales", "tmp", "Other");

      states = allStates("", "", "Other", "amount");
      states.putAll(allStates("", "2", "Sales", "qty"));
      assertStates(states, entry, ALICE);
      assertEquals(script.replace(":Sales'", ":Other'"), load(entry).getViewsheetInfo().getOnLoad());
   }

   @Test
   void dashboardWithoutABase() throws Exception {
      AssetEntry other = worksheet("other", "Sales");
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setOnInit(query(other) + ";x=q[1]['amount']");
      AssetEntry entry = viewsheet("vs", vs);

      transform(entry, tableRename(other, "Sales", "Revenue"),
                columnRename(other, "Revenue", "amount", "money"));

      assertEquals(query(other).replace(":Sales", ":Revenue") + ";x=q[1]['money']",
                   load(entry).getViewsheetInfo().getOnInit());
   }

   /**
    * The worksheet was renamed too. The dashboard and the rename may each have the old or the
    * new name of it, and only one of them is stored.
    */
   @ParameterizedTest
   @CsvSource({ "true,true", "true,false", "false,true", "false,false" })
   void tableOfARenamedWorksheet(boolean oldName, boolean sourceFirst) throws Exception {
      AssetEntry oentry = worksheet("old", "Sales");
      AssetEntry nentry = worksheet("new", "Sales");
      AssetEntry entry = viewsheet(
         "vs", addAll(new Viewsheet(oentry), "", table("Sales"), "amount"));
      repository.getStorage(oentry).remove(oentry.toIdentifier());
      RenameInfo source = new RenameInfo(oentry.toIdentifier(), nentry.toIdentifier(),
                                         RenameInfo.ASSET | RenameInfo.SOURCE);
      RenameInfo table = tableRename(oldName ? oentry : nentry, "Sales", "Revenue");
      RenameInfo column =
         columnRename(oldName ? oentry : nentry, "Revenue", "amount", "money");

      if(sourceFirst) {
         transform(entry, source);
         transform(entry, table, column);
      }
      else {
         transform(entry, table, column);
         transform(entry, source);
      }

      assertEquals(inDashboard(allStates("", "", "Revenue", "money")), describe(load(entry)));
      assertEquals(nentry.getPath(), load(entry).getBaseEntry().getPath());
   }

   /**
    * An old version wrote the user of a private worksheet without the organization.
    */
   @Test
   void oldEntryOfAPrivateBase() throws Exception {
      AssetEntry base = privateEntry(AssetEntry.Type.WORKSHEET, "base_scope_" + id);
      repository.setSheet(base, loadSheet(worksheet("copy", "Sales")), null, true);
      AssetEntry entry = privateEntry(AssetEntry.Type.VIEWSHEET, "vs_scope_" + id);
      repository.setSheet(
         entry, addAll(new Viewsheet(base), "", table("Sales"), "amount"), null, true);
      IndexedStorage storage = repository.getStorage(entry);
      Document doc = storage.getDocument(entry.toIdentifier(), ORG);
      Element asset = (Element) DependencyTransformer.getChildNodes(
         doc.getDocumentElement(), "./worksheetEntry/assetEntry").item(0);
      asset.removeAttribute("organizationID");
      Element organization = Tool.getChildNodeByTagName(asset, "organizationID");

      if(organization != null) {
         asset.removeChild(organization);
      }

      XMLTool.replaceValue(Tool.getChildNodeByTagName(asset, "user"), "alice");
      storage.putDocument(entry.toIdentifier(), doc, Viewsheet.class.getName(), ORG);

      transform(entry, tableRename(base, "Sales", "Revenue"));

      assertEquals(inDashboard(allStates("", "", "Revenue", "amount")), describe(load(entry)));
   }

   /**
    * A cell may use a named group of any worksheet.
    */
   @Test
   void namedGroupOfAnotherWorksheet() throws Exception {
      AssetEntry base = worksheet("base", "Regions"), other = worksheet("other", "Sales");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Regions"), "amount");
      DefaultNamedGroupAssembly group =
         new DefaultNamedGroupAssembly(new Worksheet(), "Regions");
      group.setNamedGroupInfo(new NamedGroupInfo());
      TableCellBinding cell = (TableCellBinding) ((CalcTableVSAssembly) vs.getAssembly("Calc"))
         .getTableLayout().getCellBinding(1, 0);
      cell.getOrderInfo(true).setNamedGroupInfo(new AssetNamedGroupInfo(other, group));
      AssetEntry entry = viewsheet("vs", vs);

      transform(entry, tableRename(other, "Regions", "Areas"));

      cell = (TableCellBinding) ((CalcTableVSAssembly) load(entry).getAssembly("Calc"))
         .getTableLayout().getCellBinding(1, 0);
      assertEquals("Areas", ((AssetNamedGroupInfo) cell.getOrderInfo(false).getNamedGroupInfo())
         .getName());
      assertEquals(inDashboard(allStates("", "", "Regions", "amount")), describe(load(entry)));
   }

   private AssetEntry dashboard(AssetEntry base, String onInit, String onLoad) throws Exception {
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      vs.getViewsheetInfo().setOnInit(onInit);
      vs.getViewsheetInfo().setOnLoad(onLoad);
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      return entry;
   }

   private static String query(AssetEntry ws) {
      return "q = runQuery('ws:global:" + ws.getPath() + ":Sales')";
   }

   private static AssetEntry privateEntry(AssetEntry.Type type, String path) {
      return new AssetEntry(AssetRepository.USER_SCOPE, type, path, ALICE, ORG);
   }

   private List<String> getCalcTables(AssetEntry entry) throws Exception {
      return getValues(entry, "//allcalc/tname");
   }

   private String getEmbeddedCalcTable(AssetEntry entry) throws Exception {
      return getValues(entry, "./assemblies/oneAssembly/assembly//allcalc/tname").get(0);
   }

   private List<String> getValues(AssetEntry entry, String path) throws Exception {
      List<String> values = new ArrayList<>();
      NodeList list = DependencyTransformer.getChildNodes(
         repository.getStorage(entry).getDocument(entry.toIdentifier(), ORG).getDocumentElement(),
         path);

      for(int i = 0; i < list.getLength(); i++) {
         values.add(Tool.getValue(list.item(i)));
      }

      return values;
   }
}
