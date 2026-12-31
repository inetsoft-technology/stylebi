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

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.NodeList;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A rename in a worksheet and the scripts that are stored twice: those of a freehand table and
 * of a selection in a container. The copy in the state is the one that is loaded, and it kept the
 * old names. The scripts are run before and after the rename, on the dashboard and on a bookmark.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  LibManagerTestConfiguration.class, RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FreehandScriptRenameTest extends RenameTestSupport {
   static final String TABLE = "Sales>Revenue";
   static final String SPACE = "Sales>Sales 2027";
   static final String COLUMN = "Sales.amount>money";

   static Arguments[] renamed() {
      return new Arguments[] {
         Arguments.of(TABLE, "r = runQuery('W:Sales').length", "r = runQuery('W:Revenue').length"),
         Arguments.of(TABLE, "r = runQuery(\"W:Sales\").length + runQuery('W:Sales').length",
                      "r = runQuery(\"W:Revenue\").length + runQuery('W:Revenue').length"),
         Arguments.of(TABLE, "r = runQuery('W:Sales2').length + '/' + runQuery('W:Sales').length",
                      "r = runQuery('W:Sales2').length + '/' + runQuery('W:Revenue').length"),
         Arguments.of(TABLE, "r = worksheet['Sales'].length", "r = worksheet['Revenue'].length"),
         Arguments.of(TABLE, "r = viewsheet['Sales'].length", "r = viewsheet['Revenue'].length"),
         Arguments.of(TABLE, "r = Sales.length", "r = Revenue.length"),
         Arguments.of(TABLE, "function f(x) { return x.length; } r = f(Sales)",
                      "function f(x) { return x.length; } r = f(Revenue)"),
         Arguments.of(TABLE, "var t = true ? Sales : null; r = t.length",
                      "var t = true ? Revenue : null; r = t.length"),
         Arguments.of(TABLE, "var Sales = 1; r = worksheet['Sales'].length + Sales",
                      "var Sales = 1; r = worksheet['Revenue'].length + Sales"),
         Arguments.of(SPACE, "r = Sales.length + runQuery('W:Sales').length",
                      "r = viewsheet['Sales 2027'].length + runQuery('W:Sales 2027').length"),
         Arguments.of("Sales>it's $1", "r = Sales.length + runQuery('W:Sales').length",
                      "r = viewsheet['it\\'s $1'].length + runQuery('W:it\\'s $1').length"),
         Arguments.of(COLUMN, "r = Sales[1]['amount']", "r = Sales[1]['money']"),
         Arguments.of(COLUMN, "var q = Sales; r = q[1]['amount'] + Sales[1].amount",
                      "var q = Sales; r = q[1]['money'] + Sales[1].money"),
         Arguments.of(COLUMN, "r = runQuery('W:Sales')[1]['amount']",
                      "r = runQuery('W:Sales')[1]['money']"),
         Arguments.of(COLUMN, "q = runQuery('W:Sales'); r = q[1]['amount']",
                      "q = runQuery('W:Sales'); r = q[1]['money']"),
         Arguments.of(COLUMN, "var q = runQuery('W:Sales'); var s = 0; for(var i = 1; " +
                         "i < q.length; i++) { s += q[i]['amount']; } r = s",
                      "var q = runQuery('W:Sales'); var s = 0; for(var i = 1; " +
                         "i < q.length; i++) { s += q[i]['money']; } r = s"),
         Arguments.of(COLUMN, "var q = runQuery('W:Sales');\nvar p = runQuery('W:Other');\n" +
                         "r = q[1]['amount'] + '/' + p[2]['amount']",
                      "var q = runQuery('W:Sales');\nvar p = runQuery('W:Other');\n" +
                         "r = q[1]['money'] + '/' + p[2]['amount']"),
         Arguments.of(COLUMN, "var q = runQuery('W:Sales'); r = q[1]['amount'] + ({amount: 4}).amount",
                      "var q = runQuery('W:Sales'); r = q[1]['money'] + ({amount: 4}).amount"),
         Arguments.of(COLUMN, "// don't touch Sales[1]['amount']\nr = Sales[1]['amount'] + 'Sales.amount'",
                      "// don't touch Sales[1]['amount']\nr = Sales[1]['money'] + 'Sales.amount'"),
         Arguments.of(COLUMN, "var q; if(!q) { q = runQuery('W:Sales'); } r = q[1]['amount']",
                      "var q; if(!q) { q = runQuery('W:Sales'); } r = q[1]['money']"),
         Arguments.of("Sales>Revenue>Revenue.amount>money",
                      "var q = runQuery('W:Sales'); r = q[1]['amount'] + Sales[1]['amount']",
                      "var q = runQuery('W:Revenue'); r = q[1]['money'] + Revenue[1]['money']"),
         Arguments.of("Sales>tmp>Other>Sales>tmp>Other",
                      "r = runQuery('W:Sales').length + '/' + worksheet['Sales'].length + Other.length",
                      "r = runQuery('W:Other').length + '/' + worksheet['Other'].length + Sales.length"),
      };
   }

   /**
    * The references that must follow. The result stays, on a table bound to the renamed or to
    * another table.
    */
   @ParameterizedTest
   @MethodSource("renamed")
   void scriptFollows(String names, String script, String expected) throws Exception {
      for(String bound : new String[] { "Sales", "Other" }) {
         checkScript(bound, names, script, expected, null);
      }
   }

   static String[] kept() {
      return new String[] {
         // column renames
         COLUMN + "|Sales|r = parameter.amount",
         COLUMN + "|Sales|var q = runQuery('W:Other'); r = q[1]['amount']",
         COLUMN + "|Sales|r = worksheet['Other'][1]['amount']",
         COLUMN + "|Sales|var amount = 5; r = amount.toFixed(1)",
         COLUMN + "|Other|r = data[1][0]",
         COLUMN + "|Sales|Sales = runQuery('W:Other'); r = Sales[1]['amount']",
         COLUMN + "|Sales|var a = 1, Sales = runQuery('W:Other'); r = Sales[1]['amount']",
         COLUMN + "|Sales|function f(Sales) { return Sales[1]['amount']; } r = f(runQuery('W:Other'))",
         COLUMN + "|Sales|var q = runQuery('W:Sales'); function f(q) { return q[1]['amount']; } " +
            "r = f(runQuery('W:Other'))",
         COLUMN + "|Sales|var q = runQuery('W:Other'); r = `${q[1]['amount']} amount`",
         // table renames
         TABLE + "|Sales|r = parameter.Sales",
         TABLE + "|Sales|var Sales = [1, 2]; r = Sales.length",
         TABLE + "|Sales|var o = {Sales: 5}; r = o['Sales']",
         TABLE + "|Sales|r = /Sales/.test('Sales') + ' Sales'",
         SPACE + "|Sales|var Sales = runQuery('W:Other'); r = Sales.length",
         SPACE + "|Sales|Sales = runQuery('W:Other'); r = Sales.length",
         SPACE + "|Sales|function f(Sales) { return Sales.length; } r = f([1, 2])",
         SPACE + "|Sales|var o = {Sales: 5}; r = o.Sales",
         SPACE + "|Sales|var a = 1,\n    Sales = [1, 2, 3];\nr = Sales.length",
         SPACE + "|Sales|const f = Sales => Sales.length; r = f([1])",
         COLUMN + "|Sales|var Sales = runQuery('W:Other'); r = viewsheet['Sales'][1]['amount']",
         "Other>data 2|Sales|r = data.length > 0",
      };
   }

   /**
    * A script that works and doesn't read the renamed name is not changed.
    */
   @ParameterizedTest
   @MethodSource("kept")
   void scriptIsKept(String test) throws Exception {
      String[] parts = test.split("\\|", 3);
      checkScript(parts[1], parts[0], parts[2], parts[2], null);
   }

   @Test
   void tableNamedLikeAScriptProperty() throws Exception {
      for(String name : new String[] { "data", "parameter", "value" }) {
         String script = name.equals("parameter") ? "r = parameter.Sales" : "r = data[1][0]";
         checkScript("Other", name + ">Revenue", script, script, null);
      }
   }

   /**
    * The dashboard has something else of the table's name.
    */
   @ParameterizedTest
   @ValueSource(strings = { "gauge", "selection", "embedded", "onInit" })
   void nameTakenInTheDashboard(String kind) throws Exception {
      String script = kind.equals("onInit") ? "r = Sales[1]['amount']" :
         "r = typeof Sales + (viewsheet['Sales'].visible != null) + (Sales.visible != null)";
      checkScript("Other", kind.equals("onInit") ? COLUMN : TABLE, script, script, vs -> {
         switch(kind) {
         case "gauge" -> vs.addAssembly(new GaugeVSAssembly(vs, "Sales"));
         case "selection" -> {
            addContainer(vs, "Box2", "Other", "qty");
            vs.addAssembly(new SelectionListVSAssembly(vs, "Sales"));
            ((CurrentSelectionVSAssembly) vs.getAssembly("Box2"))
               .setAssemblies(new String[] { "Sales" });
         }
         case "embedded" -> {
            Viewsheet inner = new Viewsheet(worksheet("inner", "Sales"));
            inner.addAssembly(new GaugeVSAssembly(inner, "Gauge1"));
            embed(vs, "Sales", viewsheet("inner", inner));
         }
         default -> vs.getViewsheetInfo().setOnInit(
            "Sales = runQuery('ws:global:" + vs.getBaseEntry().getPath() + ":Other')");
         }
      });
   }

   /**
    * A variable of onInit that the script sets again only under a condition.
    */
   @ParameterizedTest
   @ValueSource(strings = {
      "if(parameter.month) { src = runQuery('W:Sales'); }\nr = src[1]['amount']",
      "if(!src)\n   src = runQuery('W:Sales');\nr = src[1]['amount']",
      "function f() { var src = runQuery('W:Sales'); }\nr = src[1]['amount']"
   })
   void variableSetInOnInit(String script) throws Exception {
      checkScript("Sales", COLUMN, script, script, vs -> vs.getViewsheetInfo().setOnInit(
         "src = runQuery('ws:global:" + vs.getBaseEntry().getPath() + ":Other')"));
   }

   /**
    * The script of another assembly sets a variable with the name of the table.
    */
   @Test
   void nameTakenByTheScriptOfAnotherAssembly() throws Exception {
      checkScript("Other", COLUMN, "r = Sales[1]['amount']", "r = Sales[1]['amount']", vs -> {
         GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "Gauge1");
         gauge.getVSAssemblyInfo().setScript(
            "Sales = runQuery('ws:global:" + vs.getBaseEntry().getPath() + ":Other')");
         vs.addAssembly(gauge);
      });
   }

   /**
    * The new name is a variable of the script, which the viewsheet returns before the table.
    */
   @Test
   void newNameIsAVariable() throws Exception {
      checkScript("Sales", TABLE, "var Revenue = [7]; r = Sales.length + Revenue[0]",
                  "var Revenue = [7]; r = worksheet['Revenue'].length + Revenue[0]", null);
   }

   @Test
   void selectionInAContainer() throws Exception {
      AssetEntry ws = tables("Sales", "Other");
      AssetEntry entry = dashboard(ws, "Sales", "r = runQuery('W:Sales').length;", null);
      String before = run(load(entry), entry, "Box1_list");
      assertEquals("4.0", before);

      renameInWorksheet(ws, "Sales", "Revenue");

      for(Viewsheet vs : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals("parameter.r = runQuery('W:Revenue').length;", script(vs, ws, "Box1_list"));
         assertEquals(before, run(vs, entry, "Box1_list"));
      }
   }

   @Test
   void functionInASelectionOfAContainer() throws Exception {
      AssetEntry ws = tables("Sales");
      AssetEntry entry = dashboard(ws, "Sales", "r = 1; if(false) { fnOld(1); }", null);

      transform(entry, new RenameInfo("fnOld", "fnNew", RenameInfo.SCRIPT_FUNCTION));

      for(Viewsheet vs : List.of(load(entry), restore(entry, ALICE))) {
         for(String name : new String[] { "Box1_list", "Calc1" }) {
            assertEquals("parameter.r = 1; if(false) { fnNew(1); }", script(vs, ws, name));
         }
      }
   }

   @Test
   void onLoad() throws Exception {
      AssetEntry ws = tables("Sales", "Other");
      AssetEntry entry = dashboard(ws, "Sales", "r = 1", vs -> vs.getViewsheetInfo().setOnLoad(
         "r = runQuery('ws:global:" + ws.getPath() + ":Sales'); r[1]['amount']; " +
            "Chart1.data[1]['amount']; Sales.length"));

      renameInWorksheet(ws, "Sales", "Revenue", "Revenue.amount", "money");

      assertEquals("r = runQuery('W:Revenue'); r[1]['money']; Chart1.data[1]['amount']; " +
                      "Revenue.length",
                   clean(load(entry).getViewsheetInfo().getOnLoad(), ws));
   }

   /**
    * The same transform may run again, for example after the server stopped.
    */
   @Test
   void secondTransformChangesNothing() throws Exception {
      AssetEntry ws = tables("Sales", "Other");
      AssetEntry entry = dashboard(
         ws, "Sales", "r = runQuery('W:Sales')[1]['amount'] + Sales[1]['amount'];", null);
      RenameInfo[] infos = { tableRename(ws, "Sales", "Revenue"),
                             columnRename(ws, "Revenue", "amount", "money") };
      transform(entry, infos);
      String xml = getXml(entry);
      String bookmark = getBookmarkXml(entry, ALICE);
      assertTrue(bookmark.contains("Revenue[1]['money']"));

      transform(entry, infos);

      assertEquals(xml, getXml(entry));
      assertEquals(bookmark, getBookmarkXml(entry, ALICE));
   }

   /**
    * A bookmark may have another script than the dashboard.
    */
   @Test
   void otherScriptInABookmark() throws Exception {
      AssetEntry ws = tables("Sales", "Other");
      AssetEntry entry = dashboard(ws, "Sales", "r = Sales.length", null);
      Viewsheet vs = load(entry);
      ((VSAssembly) vs.getAssembly("Calc1")).getVSAssemblyInfo().setScript("parameter.r = 0");
      repository.setSheet(entry, vs, null, true);

      renameInWorksheet(ws, "Sales", "Revenue");

      assertEquals("parameter.r = 0", script(load(entry), ws, "Calc1"));
      assertEquals("parameter.r = Revenue.length", script(restore(entry, ALICE), ws, "Calc1"));
   }

   /**
    * A script finds these names before a table of the worksheet, so a table of the name is left
    * alone. A new property of an assembly must be added to the list.
    */
   @Test
   void scopeNames() throws Exception {
      AssetEntry ws = tables("Sales");
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "Calc1", table("Sales"), "qty", "Sum");
      vs.addAssembly(new SelectionListVSAssembly(vs, "List1"));
      vs.addAssembly(new SelectionTreeVSAssembly(vs, "Tree1"));
      vs.addAssembly(new TimeSliderVSAssembly(vs, "Slider1"));
      vs.addAssembly(new CalendarVSAssembly(vs, "Calendar1"));
      vs.addAssembly(new CurrentSelectionVSAssembly(vs, "Box1"));
      AssetEntry entry = viewsheet("vs", vs);
      ViewsheetSandbox box = new ViewsheetSandbox(load(entry), Viewsheet.SHEET_RUNTIME_MODE,
                                                  new XPrincipal(ALICE), entry);
      Set<String> names = new TreeSet<>();

      for(String name : new String[] { "Calc1", "List1", "Tree1", "Slider1", "Calendar1", "Box1",
                                       ViewsheetScope.VIEWSHEET_SCRIPTABLE })
      {
         for(Object key : box.getScope().getVSAScriptable(name).getMemberKeys()) {
            names.add(String.valueOf(key));
         }
      }

      for(Object key : box.getScope().getMemberKeys()) {
         names.add(String.valueOf(key));
      }

      names.removeAll(ScriptTableRenamer.SCOPE_NAMES);
      names.removeIf(name -> vs.getAssembly(name) != null || name.contains("."));
      assertEquals(Set.of(), names);
   }

   private interface Setup {
      void apply(Viewsheet vs) throws Exception;
   }

   private void checkScript(String bound, String renames, String script, String expected,
                            Setup setup) throws Exception
   {
      id++;
      String[] names = renames.split(">");
      Set<String> tables = new LinkedHashSet<>(List.of("Sales", "Other", "Sales2"));
      tables.add(names[0].split("\\.")[0]);
      AssetEntry ws = tables(tables.toArray(new String[0]));
      AssetEntry entry = dashboard(ws, bound, script, setup);
      String before = run(load(entry), entry, "Calc1");
      assertFalse(before.startsWith("ERROR") || before.equals("null"), before);

      renameInWorksheet(ws, names);

      for(Viewsheet vs : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals(getScript(expected), script(vs, ws, "Calc1"));
         assertEquals(before, run(vs, entry, "Calc1"));
      }

      assertEquals(1, getScripts(entry, "Calc1").size(), "the copies differ");
      assertNoTemporaryName(getXml(entry));
      assertNoTemporaryName(getBookmarkXml(entry, ALICE));
   }

   // tables with their own number of rows and values
   private AssetEntry tables(String... names) throws Exception {
      Worksheet ws = new Worksheet();

      for(int i = 0; i < names.length; i++) {
         EmbeddedTableAssembly assembly = new EmbeddedTableAssembly(ws, names[i]);
         Object[][] data = new Object[4 + i][];
         data[0] = new Object[] { "region", "amount", "qty" };

         for(int j = 1; j < data.length; j++) {
            data[j] = new Object[] { "R" + j, 100 * i + j, j };
         }

         assembly.setEmbeddedData(new XEmbeddedTable(
            new String[] { XSchema.STRING, XSchema.INTEGER, XSchema.INTEGER }, data));
         ws.addAssembly(assembly);
      }

      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, "ws");
      repository.setSheet(entry, ws, null, true);
      return entry;
   }

   private AssetEntry dashboard(AssetEntry ws, String bound, String script, Setup setup)
      throws Exception
   {
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "Chart1", table(bound), "qty");
      addCalcTable(vs, "Calc1", table(bound), "qty", "Sum");
      addContainer(vs, "Box1", bound, "qty");

      if(setup != null) {
         setup.apply(vs);
      }

      String text = getScript(script).replace("W:", "ws:global:" + ws.getPath() + ":");
      ((VSAssembly) vs.getAssembly("Calc1")).getVSAssemblyInfo().setScript(text);
      ((VSAssembly) vs.getAssembly("Box1_list")).getVSAssemblyInfo().setScript(text);
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      return entry;
   }

   // the result goes to a parameter
   private static String getScript(String script) {
      return script.replaceFirst("(^|[;\\n}] ?)r = ", "$1parameter.r = ");
   }

   private static String clean(String script, AssetEntry ws) {
      return script == null ? null : script.replace("ws:global:" + ws.getPath() + ":", "W:");
   }

   private static String script(Viewsheet vs, AssetEntry ws, String name) {
      return clean(((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getScript(), ws);
   }

   private Set<String> getScripts(AssetEntry entry, String name) throws Exception {
      Set<String> scripts = new HashSet<>();
      NodeList list = DependencyTransformer.getChildNodes(
         repository.getStorage(entry).getDocument(entry.toIdentifier(), ORG).getDocumentElement(),
         "//assemblyInfo[name='" + name + "']/script");
      assertEquals(2, list.getLength());

      for(int i = 0; i < list.getLength(); i++) {
         scripts.add(Tool.getValue(list.item(i)));
      }

      return scripts;
   }

   private static String run(Viewsheet vs, AssetEntry entry, String name) {
      try {
         XPrincipal user = new XPrincipal(ALICE);
         user.setProperty("curr_org_id", ORG);
         ViewsheetSandbox box =
            new ViewsheetSandbox(vs, Viewsheet.SHEET_RUNTIME_MODE, user, entry);
         box.getVariableTable().put("amount", "PARAM");
         box.getVariableTable().put("Sales", "PARAM");

         if(vs.getViewsheetInfo().getOnInit() != null) {
            box.processOnInit();
         }

         box.executeScript((VSAssembly) vs.getAssembly(name));
         return String.valueOf(box.getVariableTable().get("r"));
      }
      catch(Exception ex) {
         return "ERROR " + ex.getMessage();
      }
   }
}
