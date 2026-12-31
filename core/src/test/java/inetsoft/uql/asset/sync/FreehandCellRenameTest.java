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
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.ComposerVSTableService;
import inetsoft.web.composer.vs.objects.event.ConvertToFreehandTableEvent;
import inetsoft.web.viewsheet.handler.crosstab.CrosstabDrillHandler;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.StringReader;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #86189: a freehand table converted from a crosstab holds a summary as Sum(amount) in the
 * value of its cell, and a rename of the column must reach it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FreehandCellRenameTest extends RenameTestSupport {
   @Autowired
   private ViewsheetService viewsheetService;
   private Principal oldPrincipal;
   private Principal principal;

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

   // the whole way: convert a crosstab, rename, and compare the values
   @ParameterizedTest
   @CsvSource({ "Sum, ", "Correlation, qty" })
   void convertedCrosstabKeepsValues(String formula, String second) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = viewsheet("vs", crosstab(ws, formula, second));
      convert(entry);
      addBookmark(entry, ALICE);
      // a formula of two columns has the second one, and the value the first one alone
      String value = second == null ? formula + "(%s)" : "%s";
      assertEquals(value.formatted("amount"), getCell(load(entry), "X").getValue());
      List<String> quick = getValues(entry, false);
      List<String> script = getValues(entry, true);
      assertTrue(quick.stream().anyMatch(row -> row.startsWith("E|") && !row.contains("null")),
                 quick::toString);

      renameInWorksheet(ws, "T.amount", "money", "T.qty", "count");

      for(Viewsheet vs : List.of(load(entry), restore(entry, ALICE))) {
         assertEquals(value.formatted("money"), getCell(vs, "X").getValue());
         assertEquals(second == null ? formula : formula + "(count)",
                      getCell(vs, "X").getFormula());
      }

      assertEquals(quick, getValues(entry, false));
      assertEquals(script, getValues(entry, true));
   }

   @ParameterizedTest
   @CsvSource({ "Sum(amount), Sum, Sum(money)", "Sum(amount), Sum<4>, Sum(money)",
                "Sum(amount), Max, Sum(money)", "amount, Sum, money",
                "Sum(total amount), Sum, Sum(total amount)", "Other(amount), Sum, Other(amount)" })
   void columnInValue(String value, String formula, String expected) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = store(ws, value, formula);

      renameInWorksheet(ws, "T.amount", "money");

      assertCell(entry, expected, formula);
   }

   @ParameterizedTest
   @CsvSource({ "1", "2", "3" })
   void anyBindingType(int btype) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "X", table("T"), "Sum(amount)", "Sum");
      getCell(vs, "X").setBType(btype);
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T.amount", "money");

      assertCell(entry, "Sum(money)", "Sum");
   }

   @ParameterizedTest
   @CsvSource({ "Correlation(qty), Correlation(n)", "Correlation(total qty), Correlation(total qty)",
                "Sum, Sum" })
   void secondColumn(String formula, String expected) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = store(ws, "amount", formula);

      renameInWorksheet(ws, "T.qty", "n");

      assertCell(entry, "amount", expected);
   }

   // the name of the aggregate is not a column
   @Test
   void columnNamedAsAggregate() throws Exception {
      AssetEntry ws = worksheet("ws", new Object[][] { { "region", "amount", "Sum" },
                                                       { "E", 1, 2 } }, "T");
      AssetEntry entry = store(ws, "Sum(amount)", "Sum");

      renameInWorksheet(ws, "T.Sum", "Total");

      assertCell(entry, "Sum(amount)", "Sum");
   }

   // a real column is read first at runtime, whatever the case of its aggregate
   @ParameterizedTest
   @CsvSource({ "Sum(amount)", "sum(amount)" })
   void realColumnIsKept(String name) throws Exception {
      AssetEntry ws = worksheet("ws", realColumn(name), "T");
      AssetEntry entry = store(ws, name, "Sum");
      List<String> values = getValues(entry, false);

      renameInWorksheet(ws, "T.amount", "money");

      assertCell(entry, name, "Sum");
      assertEquals(values, getValues(entry, false));
   }

   @Test
   void realColumnRenamed() throws Exception {
      AssetEntry ws = worksheet("ws", realColumn("Sum(amount)"), "T");
      AssetEntry entry = store(ws, "Sum(amount)", "Sum");
      AssetEntry converted = store(ws, "Sum(Sum(amount))", "Sum");
      List<String> values = getValues(entry, false);

      renameInWorksheet(ws, "T.Sum(amount)", "total");

      assertCell(entry, "total", "Sum");
      assertCell(converted, "Sum(total)", "Sum");
      assertEquals(values, getValues(entry, false));
   }

   // the stored worksheet has no column of that name any more
   @Test
   void realColumnAndItsPartRenamed() throws Exception {
      AssetEntry ws = worksheet("ws", realColumn("Sum(amount)"), "T");
      AssetEntry entry = store(ws, "Sum(amount)", "Sum");
      List<String> values = getValues(entry, false);

      renameInWorksheet(ws, "T.amount", "money", "T.Sum(amount)", "total");

      assertCell(entry, "total", "Sum");
      assertEquals(values, getValues(entry, false));
   }

   // the stored worksheet has a column of that name, but had none when the cell was bound
   @Test
   void columnTakesNameOfValue() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = store(ws, "Sum(amount)", "Sum");

      renameInWorksheet(ws, "T.qty", "Sum(amount)", "T.amount", "qty");

      assertCell(entry, "Sum(qty)", "Sum");
   }

   @ParameterizedTest
   @CsvSource({ "T, Sum(amount)", "Other, Sum(money)" })
   void calcFieldOfThatName(String table, String expected) throws Exception {
      AssetEntry ws = worksheet("ws", "T", "Other");
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "X", table("T"), "Sum(amount)", "Max");
      addCalcField(vs, table, "Sum(amount)", "1");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T.amount", "money");

      assertCellValue(expected, load(entry));
      assertCellValue(expected, restore(entry, ALICE));
   }

   @Test
   void otherTableRenamed() throws Exception {
      AssetEntry ws = worksheet("ws", "T", "Other");
      AssetEntry entry = store(ws, "Sum(amount)", "Correlation(qty)");

      renameInWorksheet(ws, "Other.amount", "money", "Other.qty", "n");

      assertCell(entry, "Sum(amount)", "Correlation(qty)");
   }

   // a script reads another worksheet that has the same table and column
   @ParameterizedTest
   @CsvSource({ "false", "true" })
   void unrelatedWorksheet(boolean renameTable) throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry other = worksheet("other", "T");
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "X", table("T"), "Sum(amount)", "Sum");
      vs.getViewsheetInfo().setOnInit("runQuery('ws:global:" + other.getPath() + ":T')");
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      List<RenameInfo> infos = renameTable ?
         List.of(tableRename(other, "T", "New"), columnRename(other, "New", "amount", "money")) :
         List.of(columnRename(other, "T", "amount", "money"));

      transform(entry, infos.toArray(new RenameInfo[0]));

      assertCellValue("Sum(amount)", load(entry));
      assertCellValue("Sum(amount)", restore(entry, ALICE));
   }

   // the base of the embedded dashboard decides for its cells, not the base of the host
   @ParameterizedTest
   @CsvSource({ "true, Sum(amount), Sum(money)", "false, Sum(money), Sum(amount)" })
   void embeddedOnAnotherWorksheet(boolean renameEmbedded, String own, String embedded)
      throws Exception
   {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry other = worksheet("other", "T");
      AssetEntry entry = store(ws, "Sum(amount)", "Sum");
      Viewsheet vs = new Viewsheet(other);
      addCalcTable(vs, "X", table("T"), "Sum(amount)", "Sum");
      embed(vs, "E", entry);
      AssetEntry host = viewsheet("host", vs);
      addBookmark(host, ALICE);

      transform(host, columnRename(renameEmbedded ? ws : other, "T", "amount", "money"));

      // the cells of an embedded dashboard are stored in the bookmark only
      assertCellValue(own, load(host));
      assertCellValue(own, restore(host, ALICE));
      assertEquals(embedded, getCell(restore(host, ALICE), "E.X").getValue());
   }

   // the level check for a dashboard whose base worksheet is gone, or was never recorded
   @Test
   void renamedLevel() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry other = worksheet("other", "T");
      AssetEntry entry = store(ws, "Sum(amount)", "Sum");
      Element level = AssetDependencyTransformer.getSheetLevel(
         (Element) Tool.parseXML(new StringReader(getXml(entry))).getElementsByTagName(
            "cellBinding").item(0));
      AssetDependencyTransformer transformer = new AssetWSDependencyTransformer(entry);

      assertTrue(transformer.isRenamedLevel(level, columnRename(ws, "T", "a", "b")));
      assertFalse(transformer.isRenamedLevel(level, columnRename(other, "T", "a", "b")));
      assertTrue(transformer.isRenamedLevel(
         level, columnRename(entry(AssetEntry.Type.WORKSHEET, "gone"), "T", "a", "b")));
      repository.removeSheet(ws, principal, true);
      assertTrue(transformer.isRenamedLevel(level, columnRename(other, "T", "a", "b")));
      level.removeChild(Tool.getChildNodeByTagName(level, "worksheetEntry"));
      assertTrue(transformer.isRenamedLevel(level, columnRename(other, "T", "a", "b")));
   }

   @ParameterizedTest
   @CsvSource({ "Sum(Cust:amount), Sum, Sum(Cust:money), Sum",
                "Cust:amount, Correlation(Cust:amount), Cust:money, Correlation(Cust:money)",
                "Sum(BigCust:amount), Correlation(BigCust:amount), Sum(BigCust:amount), " +
                   "Correlation(BigCust:amount)" })
   void modelAttribute(String value, String formula, String nvalue, String nformula)
      throws Exception
   {
      RenameInfo info = new RenameInfo("Cust.amount", "Cust.money", RenameInfo.LOGIC_MODEL |
                                       RenameInfo.COLUMN, "Model", "Cust");
      assertEquals(nvalue + "/" + nformula, renameModelCell(info, "2", value, formula));
   }

   @ParameterizedTest
   @CsvSource({ "2, Sum(Cust:amount), Sum, Sum(Client:amount), Sum",
                "2, Cust:amount, Correlation(Cust:qty), Client:amount, Correlation(Client:qty)",
                "2, BigCust:amount, Correlation(BigCust:qty), BigCust:amount, " +
                   "Correlation(BigCust:qty)",
                "1, Cust:region, , Client:region, " })
   void modelEntity(String type, String value, String formula, String nvalue, String nformula)
      throws Exception
   {
      RenameInfo info = new RenameInfo("Cust", "Client", RenameInfo.LOGIC_MODEL |
                                       RenameInfo.TABLE, "Model", "Client");
      assertEquals(nvalue + "/" + nformula, renameModelCell(info, type, value, formula));
   }

   private static String renameModelCell(RenameInfo info, String type, String value,
                                         String formula) throws Exception
   {
      Element root = Tool.parseXML(new StringReader(
         "<r><cellBinding type=\"" + type + "\"><value><![CDATA[" + value + "]]></value>" +
            (formula == null ? "" : "<formula><![CDATA[" + formula + "]]></formula>") +
            "</cellBinding></r>")).getDocumentElement();
      new AssetLMDependencyTransformer(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "vs", null, ORG))
         .renameCellBindings(root, info);
      Element cell = Tool.getChildNodeByTagName(root, "cellBinding");
      return Tool.getChildValueByTagName(cell, "value") + "/" +
         Tool.getChildValueByTagName(cell, "formula");
   }

   private static Object[][] realColumn(String name) {
      return new Object[][] { { "region", "amount", name }, { "E", 1, 1000 }, { "E", 7, 2000 },
                              { "W", 10, 5 } };
   }

   private AssetEntry store(AssetEntry ws, String value, String formula) throws Exception {
      Viewsheet vs = new Viewsheet(ws);
      addCalcTable(vs, "X", table("T"), value, formula);
      AssetEntry entry = viewsheet("vs" + value.length(), vs);
      addBookmark(entry, ALICE);
      return entry;
   }

   private void assertCell(AssetEntry entry, String value, String formula) throws Exception {
      assertStates(Map.of("X", "T " + value + "/" + formula), entry, ALICE);
   }

   private static void assertCellValue(String expected, Viewsheet vs) {
      assertEquals(expected, getCell(vs, "X").getValue());
   }

   private static Viewsheet crosstab(AssetEntry ws, String formula, String second) {
      Viewsheet vs = new Viewsheet(ws);
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "X");
      crosstab.setSourceInfo(table("T"));
      VSDimensionRef dimension =
         new VSDimensionRef(new ColumnRef(new AttributeRef(null, "region")));
      dimension.setGroupColumnValue("region");
      VSAggregateRef aggregate = new VSAggregateRef();
      aggregate.setColumnValue("amount");
      aggregate.setFormulaValue(formula);

      if(second != null) {
         aggregate.setSecondaryColumnValue(second);
      }

      crosstab.getVSCrosstabInfo().setDesignRowHeaders(new DataRef[] { dimension });
      crosstab.getVSCrosstabInfo().setDesignAggregates(new DataRef[] { aggregate });
      vs.addAssembly(crosstab);
      return vs;
   }

   /**
    * Convert the crosstab to a freehand table as the composer does.
    */
   private void convert(AssetEntry entry) throws Exception {
      String vsId = viewsheetService.openViewsheet(entry, principal, false);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
         rvs.getViewsheetSandbox().orElseThrow().getData("X");
         ConvertToFreehandTableEvent event = new ConvertToFreehandTableEvent();
         event.setName("X");
         new ComposerVSTableService(
            mock(CoreLifecycleService.class), mock(VSObjectTreeService.class),
            mock(VSObjectModelFactoryService.class), mock(VSBindingService.class), repository,
            viewsheetService, mock(CrosstabDrillHandler.class), mock(VSAssemblyInfoHandler.class))
            .convertToFreehandTable(vsId, event, principal, "", mock(CommandDispatcher.class));
         repository.setSheet(entry, rvs.getViewsheet().clone(), principal, true);
      }
      finally {
         viewsheetService.closeViewsheet(vsId, principal);
      }
   }

   /**
    * Get the rows of the freehand table.
    *
    * @param script <tt>true</tt> to add a formula cell, so that it can't run as a crosstab.
    */
   private List<String> getValues(AssetEntry entry, boolean script) throws Exception {
      repository.clearCache(entry);
      String vsId = viewsheetService.openViewsheet(entry, principal, false);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();

         if(script) {
            ((CalcTableVSAssembly) rvs.getViewsheet().getAssembly("X")).getTableLayout()
               .setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_FORMULA, "'x'"));
            box.resetDataMap("X");
         }

         TableLens lens = (TableLens) box.getData("X");
         assertNotNull(lens);
         lens.moreRows(Integer.MAX_VALUE);
         List<String> rows = new ArrayList<>();

         // the header may name the column
         for(int r = 1; r < lens.getRowCount(); r++) {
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
