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

import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonExpressions;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import java.io.*;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Worksheet table and column renames rewrite the {@code =} expressions stored in a chart's or a
 * table's rich title, and a column rename moves the series keys of a chart bound to that column's
 * table.
 * Runs real {@link Viewsheet#writeXML} and the real {@link DependencyTransformer#transformAsset}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  AssetWSDependencyTransformerRichTitleTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssetWSDependencyTransformerRichTitleTest {
   private static final String WS = "ws:global:WS1";

   @TempDir
   Path tempDir;

   @Test
   void aTableRenameRewritesExpressionsOnce() throws Exception {
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", title(
         "=runQuery('" + WS + ":T')", "=T['Sales']", "=T.length + 1", "=runQuery('" + WS + ":T')",
         "=T['Sales']"));
      Document doc = transform(vs, new RenameInfo("T", "T2", RenameInfo.ASSET | RenameInfo.TABLE,
                                                  wsId(), "T"));

      Element rich = richTitles(doc).get(0);
      assertEquals("=runQuery('" + WS + ":T2')", text(rich, "./cell/text/value"));
      assertEquals("=T2['Sales']", text(rich, "./cell/text/driver"));
      assertEquals("=T2.length + 1", text(rich, "./cell/badge/leadingDriver"));
      assertEquals("=runQuery('" + WS + ":T2')", text(rich, "./cell/symbol/tooltip"));
      assertEquals("=T2['Sales']", text(rich, "./altText"));

      assertEquals("Total T", text(rich, "./cell/badge/value"));
      assertEquals("$(T)", text(rich, "./cell/text[2]/value"));
      assertEquals("T title", text(doc.getDocumentElement(), ".//titleValue"));
   }

   @Test
   void aTableRenameRewritesTheBoxDriver() throws Exception {
      Viewsheet vs = new Viewsheet();
      RichTitle title = series("=1");
      CellBox box = new CellBox();
      box.setId("r9");
      box.setDriver("=T['Sales']");
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE,
                                                          XCondition.GREATER_THAN, 0.0));
      box.setHighlightGroup(group);
      title.getCells().get(0).setBox(box);
      addChart(vs, "Chart1", "T", title);
      Document doc = transform(vs, new RenameInfo("T", "T2", RenameInfo.ASSET | RenameInfo.TABLE,
                                                  wsId(), "T"));

      assertEquals("=T2['Sales']", text(richTitles(doc).get(0), "./cell/box/driver"));
   }

   @Test
   void aColumnRenameRewritesExpressionsOfEveryChart() throws Exception {
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", series("=data['Sales']"));
      addChart(vs, "Chart2", "U", series("=data['Sales']"));
      Document doc = transform(vs, columnRename("Sales", "Revenue"));
      List<Element> titles = richTitles(doc);

      for(Element rich : titles) {
         assertEquals("=data['Revenue']", text(rich, "./cell/text/driver"));
         assertEquals("=data['Revenue']", text(rich, "./altText"));
      }

      assertEquals("series:m=Sum%28Revenue%29", fgOf(titles.get(0), 0));
      assertEquals("series:m=Sum%28Sales%29", fgOf(titles.get(1), 0));
   }

   @Test
   void aColumnRenameMovesTheComparedMeasureOfItsOwnSource() throws Exception {
      String call = "=this.dateComparison.change('Sum(Sales)')";
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", title(
         call, "=Chart1.dateComparison.percentChange(\"Sum(Sales)\")",
         "=Chart2.dateComparison.change('Sum(Sales)')", "='Sum(Sales)'", call));
      addChart(vs, "Chart2", "U", title(call, call, call, call, call));
      List<Element> titles = richTitles(transform(vs, columnRename("Sales", "Revenue")));
      Element own = titles.get(0);

      assertEquals("=this.dateComparison.change('Sum(Revenue)')", text(own, "./cell/text/value"));
      assertEquals("=Chart1.dateComparison.percentChange(\"Sum(Revenue)\")",
                   text(own, "./cell/text/driver"));
      assertEquals("=Chart2.dateComparison.change('Sum(Sales)')",
                   text(own, "./cell/badge/leadingDriver"));
      assertEquals("='Sum(Sales)'", text(own, "./cell/symbol/tooltip"));
      assertEquals("=this.dateComparison.change('Sum(Revenue)')", text(own, "./altText"));
      assertEquals(call, text(titles.get(1), "./cell/text/value"));
   }

   @Test
   void aTableRenameIsFollowedByAFooterOnce() throws Exception {
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", null);
      footer(vs, "Chart1", title("=T['Sales']", "=runQuery('" + WS + ":T')", "=T.length",
                                 "=T['Sales']", "=T.length"));
      Element footer = footers(transform(vs, new RenameInfo(
         "T", "T2", RenameInfo.ASSET | RenameInfo.TABLE, wsId(), "T"))).get(0);

      assertEquals("=T2['Sales']", text(footer, "./cell/text/value"));
      assertEquals("=runQuery('" + WS + ":T2')", text(footer, "./cell/text/driver"));
      assertEquals("=T2.length", text(footer, "./altText"));
      assertEquals("$(T)", text(footer, "./cell/text[2]/value"));
      assertEquals("Total T", text(footer, "./cell/badge/value"));
   }

   @Test
   void aColumnRenameIsFollowedByAFooter() throws Exception {
      String call = "=this.dateComparison.change('Sum(Sales)')";
      Viewsheet vs = new Viewsheet();

      for(String name : new String[] { "Chart1", "Chart2" }) {
         addChart(vs, name, "Chart1".equals(name) ? "T" : "U", null);
         footer(vs, name, title(call, "=data['Sales']", "=1", "=1",
                                "=Chart1.dateComparison.change('Sum(Sales)')"));
         // a rule on a column of the same name as its driver
         RunHighlightGroup group = new RunHighlightGroup();
         group.addHighlight("Hot", RichTitleRuleFixtures.rule(
            "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0));
         ((ChartVSAssembly) vs.getAssembly(name)).getChartInfo().getFooter().getRuns().get(0)
            .setHighlightGroup(group);
      }

      List<Element> footers = footers(transform(vs, columnRename("Sales", "Revenue"),
                                                columnRename("Driver", "Pilot")));

      assertEquals("=this.dateComparison.change('Sum(Revenue)')",
                   text(footers.get(0), "./cell/text/value"));
      assertEquals("=data['Revenue']", text(footers.get(0), "./cell/text/driver"));
      assertEquals("=Chart1.dateComparison.change('Sum(Revenue)')",
                   text(footers.get(0), "./altText"));
      assertEquals(call, text(footers.get(1), "./cell/text/value"), "another source");

      RichTitle loaded = new RichTitle();
      loaded.parseXML(footers.get(0));
      assertEquals(RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0)
                      .getConditionGroup().getConditionItem(0).getAttribute().getName(),
                   loaded.getRuns().get(0).getHighlightGroup().getHighlight("Hot")
                      .getConditionGroup().getConditionItem(0).getAttribute().getName(),
                   "a rule tests its run, not a column");
   }

   private static void footer(Viewsheet vs, String chart, RichTitle footer) {
      ((ChartVSAssembly) vs.getAssembly(chart)).getChartInfo().setFooter(footer);
   }

   private static List<Element> footers(Document doc) {
      NodeList list = doc.getElementsByTagName("chartFooter");
      List<Element> footers = new ArrayList<>();

      for(int i = 0; i < list.getLength(); i++) {
         footers.add((Element) list.item(i));
      }

      return footers;
   }

   // a freehand stores its info in its state too, which is the one that is read
   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aColumnRenameIsFollowedByEveryTable(RichTitleTable kind) throws Exception {
      Viewsheet vs = new Viewsheet();
      addTable(vs, kind, "Table1", "T", rich());
      // reads its own source's column of the same name
      addTable(vs, kind, "Table2", "U", rich());
      Document doc = transform(vs, columnRename("Sales", "Revenue"));

      assertEquals(kind == RichTitleTable.FREEHAND ? 4 : 2, richTitles(doc).size(), "premise");

      for(Element rich : richTitles(doc)) {
         assertRenamed(rich, "=T['Revenue']", "=data['Revenue']");
      }

      for(String name : new String[] { "Table1", "Table2" }) {
         assertRenamed(loadedTitle(doc, name), "=T['Revenue']", "=data['Revenue']");
      }
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aTableRenameIsFollowedByEveryTable(RichTitleTable kind) throws Exception {
      Viewsheet vs = new Viewsheet();
      addTable(vs, kind, "Table1", "T", rich());
      Document doc = transform(vs, new RenameInfo("T", "T2", RenameInfo.ASSET | RenameInfo.TABLE,
                                                  wsId(), "T"));

      for(Element rich : richTitles(doc)) {
         assertRenamed(rich, "=T2['Sales']", "=data['Sales']");
      }

      assertRenamed(loadedTitle(doc, "Table1"), "=T2['Sales']", "=data['Sales']");
   }

   // a bookmark of a freehand has its state only
   @Test
   void aRenameIsFollowedInAFreehandsBookmark() throws Exception {
      Viewsheet vs = new Viewsheet();
      addTable(vs, RichTitleTable.FREEHAND, "Table1", "T", rich());
      StringWriter state = new StringWriter();
      PrintWriter writer = new PrintWriter(state);
      ((VSAssembly) vs.getAssembly("Table1")).writeState(writer, true);
      writer.flush();
      Element assembly = Tool.parseXML(new StringReader(state.toString())).getDocumentElement();

      new AssetWSDependencyTransformer(null)
         .renameVSColumns(assembly, columnRename("Sales", "Revenue"), false, true);

      NodeList titles = assembly.getElementsByTagName("richTitle");
      assertEquals(1, titles.getLength(), "premise");
      assertRenamed((Element) titles.item(0), "=T['Revenue']", "=data['Revenue']");
   }

   @Test
   void aFreehandsPlainTitleAndScriptStayInItsStateAsBefore() throws Exception {
      Viewsheet vs = new Viewsheet();
      addTable(vs, RichTitleTable.FREEHAND, "Table1", "T", null);
      TableDataVSAssemblyInfo info =
         ((TableDataVSAssembly) vs.getAssembly("Table1")).getTableDataVSAssemblyInfo();
      info.setTitleValue("=data['Sales']");
      info.setScript("var a = data['Sales'];");
      Document doc = transform(vs, columnRename("Sales", "Revenue"));
      Element state = (Element) doc.getElementsByTagName("state_calctable").item(0);

      assertEquals("=data['Sales']", text(state, "./assemblyInfo/titleInfo/titleValue"));
      assertEquals("var a = data['Sales'];", text(state, "./assemblyInfo/script"));
   }

   private static RichTitle rich() {
      return title("=T['Sales']", "=data['Sales']", "=1", "Tip", "=data['Sales']");
   }

   private static void assertRenamed(Element rich, String value, String driver) throws Exception {
      assertEquals(value, text(rich, "./cell/text/value"));
      assertEquals(driver, text(rich, "./cell/text/driver"));
      assertEquals(driver, text(rich, "./altText"));
   }

   // the title the table shows when the sheet is opened again, written once more
   private static Element loadedTitle(Document doc, String name) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.parseXML((Element) Tool.getChildNodeByTagName(doc.getDocumentElement(), "assembly"));
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      ((TableDataVSAssembly) vs.getAssembly(name)).getTableDataVSAssemblyInfo().getRichTitle()
         .writeXML(writer);
      writer.flush();
      return Tool.parseXML(new StringReader(xml.toString())).getDocumentElement();
   }

   @ParameterizedTest
   @ValueSource(strings = { "label", "change", "percentChange" })
   void aColumnNamedAsAFunctionLeavesTheCallsAlone(String column) throws Exception {
      String call = "this.dateComparison." + column + "()";
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", series(
         "=" + call + " + data['" + column + "'] + '' + " + column + ".length"));
      Document doc = transform(vs, columnRename(column, "Revenue"));

      assertEquals("=" + call + " + data['Revenue'] + '' + Revenue.length",
                   text(richTitles(doc).get(0), "./altText"));
   }

   // the binding's expression isn't changed by the rename either
   @Test
   void aColumnRenameLeavesTheExpressionOfAMeasure() throws Exception {
      String call = DateComparisonExpressions.changeValue(
         "Sum(=Sales > data['Sales'] ? 'a' : \"b\")");
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", series(call + " + Sales.length"));
      Document doc = transform(vs, columnRename("Sales", "Revenue"));

      assertEquals(call + " + Revenue.length", text(richTitles(doc).get(0), "./altText"));
   }

   @Test
   void aColumnRenameMovesSeriesKeysOfItsOwnSource() throws Exception {
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", series("=1"));
      Document doc = transform(vs, columnRename("Sales", "Revenue"),
                               columnRename("OrderDate", "ShipDate"));
      Element rich = richTitles(doc).get(0);

      assertEquals(SeriesKey.measure("Sum(Revenue)"), key(rich, 0));
      assertEquals(SeriesKey.value("Sum(Revenue)", "Region", "East"), key(rich, 1));
      assertEquals(SeriesKey.value("Year(ShipDate)", "2024"), key(rich, 2));
   }

   @Test
   void aColumnNamedDriverLeavesRunRulesAlone() throws Exception {
      Viewsheet vs = new Viewsheet();
      RichTitle title = series("=1");
      TextRun run = (TextRun) title.getRuns().get(0);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE,
                                                          XCondition.GREATER_THAN, 0.0));
      run.setHighlightGroup(group);
      addChart(vs, "Chart1", "T", title);
      Document doc = transform(vs, columnRename("Driver", "Driver2"));

      Element rich = richTitles(doc).get(0);
      RichTitle parsed = new RichTitle();
      parsed.parseXML(rich);
      RunHighlight rule =
         (RunHighlight) parsed.getRuns().get(0).getHighlightGroup().getHighlight("Hot");
      assertNotNull(rule);
      assertEquals(RunHighlightGroup.DRIVER,
                   rule.getConditionGroup().getConditionItem(0).getAttribute().getName());
      assertSame(rule, RichTitleMatch.firstMatch(parsed.getRuns().get(0).getHighlightGroup(),
                                                 5.0, new VariableTable(), null));
      assertNull(RichTitleMatch.firstMatch(parsed.getRuns().get(0).getHighlightGroup(), -5.0,
                                           new VariableTable(), null));
   }

   // a title of one cell: text run, badge run and symbol run, with expressions
   private static RichTitle title(String value, String driver, String leading, String tooltip,
                                  String alt)
   {
      RichTitle title = base();
      TitleCell cell = title.getCells().get(0);
      TextRun text = new TextRun("r1", value);
      text.setDriver(driver);
      BadgeRun badge = new BadgeRun("r2", "Total T");
      badge.setLeadingDriver(leading);
      SymbolRun symbol = new SymbolRun("r3", null);
      symbol.setDriver(driver);
      symbol.setTooltipValue(tooltip);
      cell.getRuns().add(text);
      cell.getRuns().add(badge);
      cell.getRuns().add(symbol);
      cell.getRuns().add(new TextRun("r4", "$(T)"));
      title.setAltTextValue(alt);
      return title;
   }

   // a title with three series-coloured text runs and the given driver expression
   private static RichTitle series(String driver) {
      RichTitle title = base();
      TitleCell cell = title.getCells().get(0);
      SeriesKey[] keys = { SeriesKey.measure("Sum(Sales)"),
                           SeriesKey.value("Sum(Sales)", "Region", "East"),
                           SeriesKey.value("Year(OrderDate)", "2024") };

      for(int i = 0; i < keys.length; i++) {
         TextRun run = new TextRun("r" + (i + 1), "word");
         run.setForeground(RunColor.series(keys[i]));

         if(i == 0) {
            run.setDriver(driver);
         }

         cell.getRuns().add(run);
      }

      title.setAltTextValue(driver);
      return title;
   }

   private static RichTitle base() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(new TitleCell(0, 0));
      return title;
   }

   private static void addChart(Viewsheet vs, String name, String table, RichTitle title) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, table));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setTitleValue("T title");
      info.setRichTitle(title);
      vs.addAssembly(chart);
   }

   private static void addTable(Viewsheet vs, RichTitleTable kind, String name, String table,
                                RichTitle title)
   {
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef(null, "Region")));
      columns.addAttribute(new ColumnRef(new AttributeRef(null, "Sales")));
      TableDataVSAssembly assembly =
         kind.create(vs, name, new SourceInfo(SourceInfo.ASSET, null, table), columns);
      assembly.getTableDataVSAssemblyInfo().setRichTitle(title);
      vs.addAssembly(assembly);
   }

   private static String wsId() {
      return AssetEntry.createAssetEntry(WS).toIdentifier();
   }

   private static RenameInfo columnRename(String oldName, String newName) {
      return new RenameInfo(oldName, newName, RenameInfo.ASSET | RenameInfo.COLUMN, wsId(), "T");
   }

   private static List<Element> richTitles(Document doc) {
      NodeList list = doc.getElementsByTagName("richTitle");
      List<Element> titles = new ArrayList<>();

      for(int i = 0; i < list.getLength(); i++) {
         titles.add((Element) list.item(i));
      }

      return titles;
   }

   private static String text(Element root, String path) throws Exception {
      Node node = (Node) javax.xml.xpath.XPathFactory.newInstance().newXPath()
         .evaluate(path, root,
                   javax.xml.xpath.XPathConstants.NODE);
      assertNotNull(node, path);
      return Tool.getValue(node);
   }

   private static String fgOf(Element rich, int index) {
      NodeList list = rich.getElementsByTagName("text");
      return ((Element) list.item(index)).getAttribute("fg");
   }

   private static SeriesKey key(Element rich, int index) {
      String fg = fgOf(rich, index);
      assertTrue(fg.startsWith("series:"), fg);
      return SeriesKey.parse(fg.substring("series:".length()));
   }

   private Document transform(Viewsheet vs, RenameInfo... rinfos) throws Exception {
      File file = Files.createTempFile(tempDir, "vs", ".xml").toFile();

      try(PrintWriter writer = new PrintWriter(new OutputStreamWriter(
         new FileOutputStream(file), StandardCharsets.UTF_8)))
      {
         writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
         writer.println("<root>");
         vs.writeXML(writer);
         writer.println("</root>");
      }

      return transform(file, rinfos);
   }

   private Document transform(File file, RenameInfo... rinfos) throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.VIEWSHEET, "vs83691", null);
      for(RenameInfo rinfo : rinfos) {
         RenameDependencyInfo dinfo = new RenameDependencyInfo();
         dinfo.addRenameInfo(entry, rinfo);
         dinfo.setAssetFile(entry, file);
         DependencyTransformer.transformAsset(entry, dinfo);
      }

      try(InputStream in = new FileInputStream(file)) {
         return Tool.parseXML(in, "UTF-8", false, false);
      }
   }

   @Configuration
   static class Beans {
      // the constructor is package private; the transformer reads the dependency storage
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
