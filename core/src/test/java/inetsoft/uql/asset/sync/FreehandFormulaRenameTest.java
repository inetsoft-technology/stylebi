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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.*;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #86284: a formula cell of a freehand table reads columns from data['key'], and a rename of
 * a worksheet column must reach the key, in the dashboard and in its bookmarks, so that the cell
 * keeps its value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FreehandFormulaRenameTest extends RenameTestSupport {
   @Autowired
   private ViewsheetService viewsheetService;
   private Principal oldPrincipal;
   private Principal principal;

   // the formula cells, and their text after renaming amount and after renaming region
   private static final String[][] FORMULAS = {
      { "sum(data['amount'])", "sum(data['money'])", "sum(data['amount'])" },
      { "sum(data['amount@region:E'])", "sum(data['money@region:E'])",
        "sum(data['amount@area:E'])" },
      { "sum(data[\"amount\"])", "sum(data[\"money\"])", "sum(data[\"amount\"])" },
      { "sum(data.amount)", "sum(data.money)", "sum(data.amount)" },
      { "sum(data['amount?region == \"E\"'])", "sum(data['money?region == \"E\"'])",
        "sum(data['amount?area == \"E\"'])" },
      { "sum(data['amount?rowValue[\"region\"] == \"E\"'])",
        "sum(data['money?rowValue[\"region\"] == \"E\"'])",
        "sum(data['amount?rowValue[\"area\"] == \"E\"'])" },
      { "sum(data['amount@=rowValue[\"region\"]:E'])",
        "sum(data['money@=rowValue[\"region\"]:E'])",
        "sum(data['amount@=rowValue[\"area\"]:E'])" },
      { "sum(data['=amount*2'])", "sum(data['=money*2'])", "sum(data['=amount*2'])" },
      { "sum(data['amount@region:$region'])", "sum(data['money@region:$region'])",
        "sum(data['amount@area:$area'])" },
      { "sum(data['amount@region:0'])", "sum(data['money@region:0'])",
        "sum(data['amount@area:0'])" },
      { "$region", "$region", "$area" },
      { "$Sum_amount_", "$Sum_money_", "$Sum_amount_" },
      // not a column
      { "'amount:' + sum(data['qty'])", "'amount:' + sum(data['qty'])",
        "'amount:' + sum(data['qty'])" },
   };

   @BeforeEach
   void setUpPrincipal() {
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(new IdentityID(XPrincipal.SYSTEM, ORG), null, false);
      ThreadContext.setPrincipal(principal);
   }

   @AfterEach
   void restorePrincipal() {
      ThreadContext.setPrincipal(oldPrincipal);
   }

   @Test
   void columnRenamed() throws Exception {
      assertRename("T.amount", "money", 1);
   }

   @Test
   void groupColumnRenamed() throws Exception {
      assertRename("T.region", "area", 2);
   }

   private void assertRename(String column, String nname, int expected) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = viewsheet("vs", createViewsheet(ws, 0));
      addBookmark(entry, ALICE);
      List<String> values = getValues(entry);
      String east = values.stream().filter(row -> row.startsWith("E|")).findFirst().orElseThrow();
      assertEquals("E|18.0|18.0|8.0|18.0|18.0|8.0|8.0|8.0|36.0|8.0|8.0|E|18.0|amount:14|",
                   east);

      renameInWorksheet(ws, column, nname);

      assertFormulas(entry, expected);
      assertEquals(values, getValues(entry));
   }

   // the columns that take each other's names in one save
   @Test
   void swap() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = createViewsheet(ws, 0);
      setFormula(vs, 0, "sum(data['amount']) + '/' + sum(data['qty?amount > 5'])");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      List<String> values = getValues(entry);

      renameInWorksheet(ws, "T.amount", "qty", "T.qty", "amount");

      for(Viewsheet nvs : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals("sum(data['qty']) + '/' + sum(data['amount?qty > 5'])",
                      getFormula(nvs, 0));
      }

      assertNoTemporaryName(getXml(entry));
      assertNoTemporaryName(getBookmarkXml(entry, ALICE));
      assertEquals(values, getValues(entry));
   }

   // a script reads another worksheet that has the same table and columns
   @Test
   void unrelatedWorksheet() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry other = worksheet("other", "T");
      Viewsheet vs = createViewsheet(ws, 0);
      vs.getViewsheetInfo().setOnInit("runQuery('ws:global:" + other.getPath() + ":T')");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      transform(entry, columnRename(other, "T", "amount", "money"),
                columnRename(other, "T", "region", "area"));

      assertFormulas(entry, 0);
   }

   // a calculated field of the old name is read instead of the column
   @Test
   void calcFieldOfThatName() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = createViewsheet(ws, 0);
      addCalcField(vs, "T", "amount", "1");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      transform(entry, columnRename(ws, "T", "amount", "money"));

      for(Viewsheet nvs : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals("sum(data['amount'])", getFormula(nvs, 0));
      }
   }

   // a text cell is not a script
   @Test
   void textCell() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = createViewsheet(ws, 0);
      getLayout(vs).setCellBinding(1, 2, new TableCellBinding(CellBinding.BIND_TEXT,
                                                              "data['amount']"));
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T.amount", "money");

      for(Viewsheet nvs : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals("data['amount']", getLayout(nvs).getCellBinding(1, 2).getValue());
      }
   }

   // a model attribute is Entity:attribute in the key, and Entity^_^attribute in a group name
   @Test
   void modelAttribute() throws Exception {
      String formula = "sum(data['Cust:amount@Cust^_^region:$Cust_region'])";

      assertEquals(List.of("Cust:region", "sum(data['Cust:money@Cust^_^region:$Cust_region'])"),
                   renameModel(formula, new RenameInfo(
                      "Cust.amount", "Cust.money", RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN,
                      "Model", "Cust")));
      assertEquals(List.of("Cust:area", "sum(data['Cust:amount@Cust^_^area:$Cust_area'])"),
                   renameModel(formula, new RenameInfo(
                      "Cust.region", "Cust.area", RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN,
                      "Model", "Cust")));
   }

   @Test
   void modelEntity() throws Exception {
      String formula = "sum(data['Cust:amount@Cust^_^region:$Cust_region']) + " +
         "sum(data['BigCust:amount']) + 'Cust:'";

      assertEquals(List.of("Client:region",
                           "sum(data['Client:amount@Client^_^region:$Client_region']) + " +
                              "sum(data['BigCust:amount']) + 'Cust:'"),
                   renameModel(formula, new RenameInfo(
                      "Cust", "Client", RenameInfo.LOGIC_MODEL | RenameInfo.TABLE,
                      "Model", "Client")));
   }

   /**
    * Rename in the layout of a freehand table on a model with a group cell of Cust:region, and
    * get the value of the group cell and the formula.
    */
   private static List<String> renameModel(String formula, RenameInfo info) throws Exception {
      Viewsheet vs = new Viewsheet();
      addCalcTable(vs, "X", new SourceInfo(SourceInfo.MODEL, null, "Model"), "Cust:amount",
                   "Sum");
      TableLayout layout = getLayout(vs);
      layout.setCellBinding(1, 0, TableCellBinding.getGroupBinding("Cust:region"));
      layout.setCellBinding(1, 1, new TableCellBinding(CellBinding.BIND_FORMULA, formula));
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      writer.print("<r>");
      layout.writeXML(writer);
      writer.print("</r>");
      writer.flush();
      Element root = Tool.parseXML(new StringReader(xml.toString())).getDocumentElement();
      new AssetLMDependencyTransformer(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "vs", null, ORG))
         .renameCellBindings(root, info);
      NodeList cells = root.getElementsByTagName("cellBinding");
      List<String> values = new ArrayList<>();

      for(int i = 0; i < cells.getLength(); i++) {
         values.add(Tool.getChildValueByTagName((Element) cells.item(i), "value"));
      }

      return values;
   }

   /**
    * A freehand table X with the regions in (1, 0), Sum(amount) in (1, 1) and the formulas
    * from (1, 2).
    */
   private static Viewsheet createViewsheet(AssetEntry ws, int version) {
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "X", table("T"), "amount", "Sum");
      TableLayout layout = getLayout(vs);
      layout.setColCount(2 + FORMULAS.length);

      for(int i = 0; i < FORMULAS.length; i++) {
         setFormula(vs, i, FORMULAS[i][version]);
      }

      return vs;
   }

   private static void setFormula(Viewsheet vs, int index, String formula) {
      getLayout(vs).setCellBinding(1, 2 + index,
                                   new TableCellBinding(CellBinding.BIND_FORMULA, formula));
   }

   private static String getFormula(Viewsheet vs, int index) {
      return getLayout(vs).getCellBinding(1, 2 + index).getValue();
   }

   private static TableLayout getLayout(Viewsheet vs) {
      return ((CalcTableVSAssembly) vs.getAssembly("X")).getTableLayout();
   }

   private void assertFormulas(AssetEntry entry, int version) throws Exception {
      List<String> expected = Arrays.stream(FORMULAS).map(formulas -> formulas[version]).toList();

      for(Viewsheet vs : List.of(load(entry), restore(entry, ALICE))) {
         List<String> formulas = new ArrayList<>();

         for(int i = 0; i < FORMULAS.length; i++) {
            formulas.add(getFormula(vs, i));
         }

         assertEquals(expected, formulas);
      }
   }

   private List<String> getValues(AssetEntry entry) throws Exception {
      repository.clearCache(entry);
      String vsId = viewsheetService.openViewsheet(entry, principal, false);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
         TableLens lens = (TableLens) box.getData("X");
         lens.moreRows(Integer.MAX_VALUE);
         List<String> rows = new ArrayList<>();

         for(int r = 0; r < lens.getRowCount(); r++) {
            StringBuilder row = new StringBuilder();

            for(int c = 0; c < lens.getColCount(); c++) {
               row.append(lens.getObject(r, c)).append('|');
            }

            rows.add(row.toString());
         }

         return rows;
      }
      finally {
         viewsheetService.closeViewsheet(vsId, principal);
      }
   }
}
