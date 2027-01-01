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
import inetsoft.graph.data.*;
import inetsoft.report.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.graph.calc.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.report.lens.AttributeTableLens;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.Calculator;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #86283: a hyperlink parameter takes its value from a field by name, so the name must follow
 * a rename of the column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class HyperlinkFieldRenameTest extends RenameTestSupport {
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

   @Test
   void chartTableAndOutputsKeepValues() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "Chart", table("T"), "amount");
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart");
      ((VSChartDimensionRef) chart.getVSChartInfo().getXField(0))
         .setHyperlink(link("region", "Sum(amount)"));
      ((VSChartAggregateRef) chart.getVSChartInfo().getYField(0))
         .setHyperlink(link("region", "Sum(amount)"));

      TableVSAssembly table = new TableVSAssembly(vs, "Table");
      table.setSourceInfo(table("T"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef(null, "region")));
      columns.addAttribute(new ColumnRef(new AttributeRef(null, "amount")));
      table.setColumnSelection(columns);
      TableHyperlinkAttr attr = new TableHyperlinkAttr();
      attr.setHyperlink(new TableDataPath(-1, TableDataPath.DETAIL, "string",
                                          new String[] { "region" }),
                        link("region", "amount"));
      ((TableDataVSAssemblyInfo) table.getVSAssemblyInfo()).setHyperlinkAttr(attr);
      vs.addAssembly(table);

      GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "Gauge");
      gauge.setScalarBindingInfo(scalar("amount"));
      gauge.getVSAssemblyInfo().setHyperlinkValue(link("amount"));
      vs.addAssembly(gauge);
      TextVSAssembly text = new TextVSAssembly(vs, "Text");
      text.setScalarBindingInfo(scalar("amount"));
      text.getVSAssemblyInfo().setHyperlinkValue(link("amount"));
      vs.addAssembly(text);

      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      Map<String, String> before = runtime(entry);
      assertEquals("p0=E p1=8.0 const=region", before.get("Chart 0"), before::toString);
      assertEquals("p0=E p1=1 const=region", before.get("Table[1,0]"), before::toString);
      assertEquals("p0=18.0 const=region", before.get("Gauge"), before::toString);
      assertEquals("p0=18.0 const=region", before.get("Text"), before::toString);

      renameInWorksheet(ws, "T.region", "area", "T.amount", "money");

      assertEquals(before, runtime(entry));

      for(Viewsheet renamed : List.of(load(entry), restore(entry, ALICE))) {
         chart = (ChartVSAssembly) renamed.getAssembly("Chart");
         assertFields(((VSChartDimensionRef) chart.getVSChartInfo().getXField(0)).getHyperlink(),
                      "area", "Sum(money)");
         assertFields(((VSChartAggregateRef) chart.getVSChartInfo().getYField(0)).getHyperlink(),
                      "area", "Sum(money)");
         assertFields(((OutputVSAssemblyInfo) renamed.getAssembly("Gauge").getVSAssemblyInfo())
                         .getHyperlinkValue(), "money");
      }
   }

   // the formats and links of a crosstab are found by paths like Sum(amount) and Year(day)
   @Test
   void crosstabKeepsLinksAndFormats() throws Exception {
      for(boolean dated : new boolean[] { false, true }) {
         String column = dated ? "day" : "region";
         String row = dated ? "Year(day)" : "region";
         AssetEntry ws = dated ? dayWorksheet("dated") : worksheet("plain", "T");
         Viewsheet vs = new Viewsheet(ws);
         CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab");
         crosstab.setSourceInfo(table("T"));
         VSCrosstabInfo info = new VSCrosstabInfo();
         VSDimensionRef dimension = new VSDimensionRef();
         dimension.setGroupColumnValue(column);

         if(dated) {
            dimension.setDataType(XSchema.DATE);
            dimension.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
         }

         VSAggregateRef sum = new VSAggregateRef();
         sum.setColumnValue("amount");
         sum.setFormulaValue("Sum");
         info.setDesignRowHeaders(new DataRef[] { dimension });
         info.setDesignAggregates(new DataRef[] { sum });
         crosstab.setVSCrosstabInfo(info);
         vs.addAssembly(crosstab);
         AssetEntry entry = viewsheet(dated ? "dated" : "plain", vs);

         vs = load(entry);
         crosstab = (CrosstabVSAssembly) vs.getAssembly("Crosstab");
         TableHyperlinkAttr attr = new TableHyperlinkAttr();

         for(int c = 0; c < 2; c++) {
            TableDataPath path = cellPath(entry, "Crosstab", 1, c);
            VSCompositeFormat format = new VSCompositeFormat();
            format.getUserDefinedFormat().setBackgroundValue("#ff0000");
            crosstab.getFormatInfo().setFormat(path, format);
            attr.setHyperlink(path, link(row, "Sum(amount)"));
         }

         ((TableDataVSAssemblyInfo) crosstab.getVSAssemblyInfo()).setHyperlinkAttr(attr);
         store(entry, vs);
         Map<String, String> before = runtime(entry);
         assertNotNull(before.get("Crosstab[1,0]"), before::toString);
         assertNotNull(before.get("Crosstab[1,1]"), before::toString);
         assertFalse(before.get("Crosstab[1,1]").contains("=null"), before::toString);
         assertTrue(before.get("Crosstab[1,0] bg").contains("r=255"), before::toString);
         assertTrue(before.get("Crosstab[1,1] bg").contains("r=255"), before::toString);

         renameInWorksheet(ws, "T." + column, "renamed", "T.amount", "money");

         // a header cell has no value of the measure, so it passes the name of the field
         before.replaceAll((cell, value) -> value.replace("Sum(amount)", "Sum(money)"));
         assertEquals(before, runtime(entry), row);
      }
   }

   // the name of a measure with a calculator has a prefix, which may have a dimension in it
   @Test
   void calculatedMeasuresKeepValues() throws Exception {
      for(int kind = 0; kind < 3; kind++) {
         AssetEntry ws = worksheet("calc" + kind, "T");
         Viewsheet vs = new Viewsheet(ws);
         addChart(vs, "Chart", table("T"), "amount");
         ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart");
         VSChartAggregateRef y = (VSChartAggregateRef) chart.getVSChartInfo().getYField(0);
         y.setCalculator(calculator(kind));
         String name = y.getFullName();
         y.setHyperlink(link("region", name));
         ((VSChartDimensionRef) chart.getVSChartInfo().getXField(0))
            .setHyperlink(link("region", name));
         addCrosstab(vs, "Crosstab", table("T"), "amount");
         CrosstabVSAssembly crosstab = (CrosstabVSAssembly) vs.getAssembly("Crosstab");
         ((VSAggregateRef) crosstab.getVSCrosstabInfo().getDesignAggregates()[0])
            .setCalculator(calculator(kind));
         AssetEntry entry = viewsheet("calc" + kind, vs);
         // the header of the measure in the crosstab
         String[] path = cellPath(entry, "Crosstab", 1, 1).getPath();
         String header = path[path.length - 1];
         assertTrue(header.contains(": Sum(amount)"), header);
         linkCell(entry, "Crosstab", 1, 1, link("region", header, "Sum(amount)"));
         Map<String, String> before = runtime(entry);
         assertResolved(before, "Chart 0");
         assertTrue(before.get("Chart 0").contains(" p1="), before::toString);
         assertNotNull(before.get("Crosstab[1,1]"), before::toString);
         assertNotNull(before.get("Crosstab[2,1]"), before::toString);

         renameInWorksheet(ws, "T.amount", "money");

         // a cell of a calculated measure has no value of it, so it passes the name of the field
         before.replaceAll((cell, value) -> cell.startsWith("Crosstab") ?
            value.replace("(amount)", "(money)") : value);
         assertEquals(before, runtime(entry), name);
         String renamed = name.replace("(amount)", "(money)");
         assertFields(getChartLink(entry), "region", renamed);
         chart = (ChartVSAssembly) load(entry).getAssembly("Chart");
         assertFields(((VSChartDimensionRef) chart.getVSChartInfo().getXField(0)).getHyperlink(),
                      "region", renamed);
      }
   }

   // the second use of a measure has a number after its name
   @Test
   void duplicatedMeasureKeepsValues() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      Viewsheet vs = new Viewsheet(ws);
      addCrosstab(vs, "Crosstab", table("T"), "amount");
      CrosstabVSAssembly crosstab = (CrosstabVSAssembly) vs.getAssembly("Crosstab");
      VSCrosstabInfo info = crosstab.getVSCrosstabInfo();
      DataRef sum = info.getDesignAggregates()[0];
      info.setDesignAggregates(new DataRef[] { sum, (DataRef) sum.clone() });
      AssetEntry entry = viewsheet("vs", vs);
      // the measures are in rows
      String[] path = cellPath(entry, "Crosstab", 2, 1).getPath();
      assertEquals("Sum(amount).1", path[path.length - 1]);
      linkCell(entry, "Crosstab", 2, 1, link("region", "Sum(amount).1"));
      Map<String, String> before = runtime(entry);
      assertNotNull(before.get("Crosstab[2,1]"), before::toString);

      renameInWorksheet(ws, "T.amount", "money");

      // the name of the second measure is not resolved to a value, before and after the rename
      before.replaceAll((cell, value) -> value.replace("Sum(amount)", "Sum(money)"));
      assertEquals(before, runtime(entry));
   }

   private static Calculator calculator(int kind) {
      if(kind == 0) {
         RunningTotalCalc running = new RunningTotalCalc();
         running.setAggregate("Sum");
         return running;
      }

      if(kind == 1) {
         PercentCalc percent = new PercentCalc();
         percent.setColumnName("region");
         return percent;
      }

      return new ChangeCalc();
   }

   private void linkCell(AssetEntry entry, String name, int row, int col, Hyperlink link)
      throws Exception
   {
      Viewsheet vs = load(entry);
      TableHyperlinkAttr attr = new TableHyperlinkAttr();
      attr.setHyperlink(cellPath(entry, name, row, col), link);
      ((TableDataVSAssemblyInfo) vs.getAssembly(name).getVSAssemblyInfo()).setHyperlinkAttr(attr);
      store(entry, vs);
   }

   // a parameter which is not resolved passes the name of the field
   private static void assertResolved(Map<String, String> values, String... cells) {
      for(String cell : cells) {
         String value = values.get(cell);
         assertNotNull(value, values::toString);
         assertFalse(value.contains("(amount)") || value.contains("=null"), values::toString);
      }
   }

   // a field of a freehand table is a cell name, which is made from the column if not given
   @Test
   void freehandKeepsValues() throws Exception {
      Object[][] data = { { "region", "amount", "net qty" },
                          { "E", 1, 2 }, { "E", 7, 3 }, { "W", 10, 9 } };
      AssetEntry ws = worksheet("ws", data, "T");
      Viewsheet vs = new Viewsheet(ws);

      for(String name : new String[] { "Def", "Expl" }) {
         addCalcTable(vs, name, table("T"), "amount", "Sum");
         TableLayout layout = ((CalcTableVSAssembly) vs.getAssembly(name)).getTableLayout();
         layout.setColCount(4);
         TableCellBinding qty = TableCellBinding.getGroupBinding("net qty");
         qty.setExpansion(GroupableCellBinding.EXPAND_V);
         layout.setCellBinding(1, 2, qty);
         TableCellBinding region = TableCellBinding.getGroupBinding("region");
         region.setExpansion(GroupableCellBinding.EXPAND_V);
         layout.setCellBinding(1, 3, region);
      }

      TableCellBinding explicit = (TableCellBinding)
         ((CalcTableVSAssembly) vs.getAssembly("Expl")).getTableLayout().getCellBinding(1, 0);
      explicit.setCellName("region");
      AssetEntry entry = viewsheet("vs", vs);

      vs = load(entry);

      for(String name : new String[] { "Def", "Expl" }) {
         TableHyperlinkAttr attr = new TableHyperlinkAttr();

         for(int c = 0; c < 4; c++) {
            attr.setHyperlink(cellPath(entry, name, 1, c),
                              link("region", "net_qty", "region_1", "Sum_amount_"));
         }

         ((TableDataVSAssemblyInfo) vs.getAssembly(name).getVSAssemblyInfo()).setHyperlinkAttr(attr);
      }

      store(entry, vs);
      addBookmark(entry, ALICE);
      Map<String, String> before = runtime(entry);

      // region_1 is only the name of the second default cell of region
      assertTrue(before.get("Def[1,0]").startsWith("p0=E p1="), before::toString);
      assertFalse(before.get("Def[1,3]").contains("=null"), before::toString);
      assertTrue(before.get("Expl[1,0]").startsWith("p0=E p1="), before::toString);

      renameInWorksheet(ws, "T.region", "area", "T.net qty", "gross qty", "T.amount", "money");

      assertEquals(before, runtime(entry));

      for(Viewsheet renamed : List.of(load(entry), restore(entry, ALICE))) {
         assertCellFields(renamed, "Def", "area", "gross_qty", "area_1", "Sum_money_");
         // the name given by the user stays, and the other cell of the column is a first one now
         Hyperlink link = getCellLink(renamed, "Expl");
         assertEquals("region", link.getParameterField("p0"));
         assertEquals("gross_qty", link.getParameterField("p1"));
         assertEquals("Sum_money_", link.getParameterField("p3"));
      }
   }

   // names with parentheses and commas, and every kind of wrapped name
   @Test
   void wrappedNames() throws Exception {
      Object[][] data = { { "region", "amount", "qty", "Sales (USD)", "USD" },
                          { "E", 1, 2, 3, 4 } };
      AssetEntry ws = worksheet("ws", data, "T");
      AssetEntry other = worksheet("other", data, "T");
      String[] fields = {
         "Sales (USD)", "Sum(Sales (USD))", "Correlation(amount, qty)",
         "Correlation(qty, amount)", "NthLargest(amount, 3)", "Year(region)", "Minute(region)",
         "DataGroup(region)", "amount total", "Other(amount)"
      };
      AssetEntry entry = viewsheet("vs", chart(ws, fields));
      AssetEntry unrelated = viewsheet("unrelated", chart(other, fields));

      transform(entry, columnRename(ws, "T", "USD", "EUR"));
      assertFields(getChartLink(entry), fields);

      transform(entry, columnRename(ws, "T", "amount", "money"),
                columnRename(ws, "T", "region", "area"));
      transform(unrelated, columnRename(ws, "T", "amount", "money"));

      assertFields(getChartLink(entry), "Sales (USD)", "Sum(Sales (USD))",
                   "Correlation(money, qty)", "Correlation(qty, money)", "NthLargest(money, 3)",
                   "Year(area)", "Minute(area)", "DataGroup(area)", "amount total",
                   "Other(amount)");
      assertFields(getChartLink(unrelated), fields);
      assertEquals("region", getChartLink(entry).getParameterField("const"));
   }

   @Test
   void modelAttributeAndEntity() throws Exception {
      String model = "Model" + id;
      Viewsheet vs = chart(model("F/ds", model), "Order:region", "Sum(Order:amount)",
                           "Month(Order:region)", "Correlation(Order:amount, Order:region)");
      ((ChartVSAssembly) vs.getAssembly("Chart"))
         .setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, model));
      AssetEntry entry = entry(AssetEntry.Type.VIEWSHEET, "lm");
      repository.setSheet(entry, vs, null, true);

      transform(entry, new RenameInfo("Order.amount", "Order.money",
                                      RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN, model, "Order"));

      assertFields(getChartLink(entry), "Order:region", "Sum(Order:money)",
                   "Month(Order:region)", "Correlation(Order:money, Order:region)");

      transform(entry, new RenameInfo("Order", "Sale",
                                      RenameInfo.LOGIC_MODEL | RenameInfo.TABLE, model, "Sale"));

      assertFields(getChartLink(entry), "Sale:region", "Sum(Sale:money)",
                   "Month(Sale:region)", "Correlation(Sale:money, Sale:region)");
   }

   private static Hyperlink link(String... fields) {
      Hyperlink link = new Hyperlink("http://example.com/");
      link.setLinkType(Hyperlink.WEB_LINK);

      for(int i = 0; i < fields.length; i++) {
         link.setParameterField("p" + i, fields[i]);
         link.setParameterLabel("p" + i, fields[i]);
      }

      link.setParameterField("const", "region");
      link.setParameterType("const", "string");
      return link;
   }

   private static Viewsheet chart(AssetEntry base, String... fields) {
      Viewsheet vs = new Viewsheet(base);
      addChart(vs, "Chart", table("T"), "amount");
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart");
      ((VSChartAggregateRef) chart.getVSChartInfo().getYField(0)).setHyperlink(link(fields));
      return vs;
   }

   private Hyperlink getChartLink(AssetEntry entry) throws Exception {
      ChartVSAssembly chart = (ChartVSAssembly) load(entry).getAssembly("Chart");
      return ((VSChartAggregateRef) chart.getVSChartInfo().getYField(0)).getHyperlink();
   }

   private static void assertFields(Hyperlink link, String... fields) {
      for(int i = 0; i < fields.length; i++) {
         assertEquals(fields[i], link.getParameterField("p" + i));
      }
   }

   private static Hyperlink getCellLink(Viewsheet vs, String name) {
      TableHyperlinkAttr attr =
         ((TableDataVSAssemblyInfo) vs.getAssembly(name).getVSAssemblyInfo()).getHyperlinkAttr();
      return (Hyperlink) attr.getAllHyperlinks().nextElement();
   }

   private static void assertCellFields(Viewsheet vs, String name, String... fields) {
      assertFields(getCellLink(vs, name), fields);
   }

   private static ScalarBindingInfo scalar(String column) {
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("T");
      binding.setColumnValue(column);
      binding.setAggregateValue("Sum");
      return binding;
   }

   private AssetEntry dayWorksheet(String name) throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "T");
      table.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.DATE, XSchema.INTEGER },
         new Object[][] { { "day", "amount" }, { java.sql.Date.valueOf("2020-01-05"), 1 },
                          { java.sql.Date.valueOf("2021-02-05"), 7 } }));
      ws.addAssembly(table);
      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, name);
      repository.setSheet(entry, ws, null, true);
      return entry;
   }

   private TableDataPath cellPath(AssetEntry entry, String name, int r, int c) throws Exception {
      repository.clearCache(entry);
      String vsId = viewsheetService.openViewsheet(entry, principal, false);

      try {
         return viewsheetService.getViewsheet(vsId, principal).getViewsheetSandbox().orElseThrow()
            .getVSTableLens(name, false).getTableDataPath(r, c);
      }
      finally {
         viewsheetService.closeViewsheet(vsId, principal);
      }
   }

   /**
    * Get the values of the parameters of every hyperlink, and the backgrounds of table cells.
    */
   private Map<String, String> runtime(AssetEntry entry) throws Exception {
      Map<String, String> result = new TreeMap<>();
      repository.clearCache(entry);
      String vsId = viewsheetService.openViewsheet(entry, principal, false);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();

         for(Assembly assembly : rvs.getViewsheet().getAssemblies()) {
            String name = assembly.getName();

            if(assembly instanceof TableDataVSAssembly) {
               VSTableLens lens = box.getVSTableLens(name, false);
               TableLens attr =
                  inetsoft.report.internal.Util.getNestedTable(lens, AttributeTableLens.class);

               for(int r = 1; lens.moreRows(r) && r < 3; r++) {
                  for(int c = 0; c < lens.getColCount(); c++) {
                     for(Hyperlink.Ref ref : lens.getCellHyperlink(attr, r, c)) {
                        result.put(name + "[" + r + "," + c + "]", describe(ref));
                     }

                     result.put(name + "[" + r + "," + c + "] bg",
                                String.valueOf(lens.getBackground(r, c)));
                  }
               }
            }
            else if(assembly instanceof ChartVSAssembly) {
               DataSet data = box.getVGraphPair(name).getData();

               for(int c = 0; c < data.getColCount(); c++) {
                  HRef ref = ((AttributeDataSet) data).getHyperlink(c, 0);

                  if(ref != null) {
                     result.put(name + " " + c, describe((Hyperlink.Ref) ref));
                  }
               }
            }
            else if(assembly instanceof OutputVSAssembly output) {
               OutputVSAssemblyInfo info = (OutputVSAssemblyInfo) output.getVSAssemblyInfo();
               info.setValue(box.getData(name));

               for(Hyperlink.Ref ref : info.getHyperlinks()) {
                  result.put(name, describe(ref));
               }
            }
         }
      }
      finally {
         viewsheetService.closeViewsheet(vsId, principal);
      }

      return result;
   }

   private static String describe(Hyperlink.Ref ref) {
      List<String> values = new ArrayList<>();

      for(int i = 0; i < 4; i++) {
         if(ref.getParameterNames() != null &&
            Collections.list(ref.getParameterNames()).contains("p" + i))
         {
            values.add("p" + i + "=" + ref.getParameter("p" + i));
         }
      }

      values.add("const=" + ref.getParameter("const"));
      return String.join(" ", values);
   }
}
