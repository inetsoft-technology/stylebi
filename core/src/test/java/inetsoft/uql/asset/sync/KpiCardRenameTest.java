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
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Renames that a KPI card's settings, pieces and script follow, in the stored dashboard and in an
 * open one. In them {@code card} and {@code field} mean the card's own objects.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  AssetWSDependencyTransformerRichTitleTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardRenameTest {
   private static final String WS = "ws:global:WS1";

   @TempDir
   Path tempDir;

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aTableRenameReachesEveryPlaceOfTheCard(boolean marked) throws Exception {
      Viewsheet vs = new Viewsheet();
      KpiCard card = card("Zqx");
      card.setTargetValue("=Zqx['Goal']");
      card.setDateValue("=Zqx['Day']");
      card.setLabel("=Zqx.length + ' rows'");
      card.setUnit("=Zqx['Unit']");
      card.setCompareLabel("=runQuery('" + WS + ":Zqx')");
      add(vs, "Text1", "Zqx", card, "Zqx['Total']", marked);

      Document doc = transform(vs, tableRename("Zqx", "Wvu"));

      assertFalse(xml(card(doc)).contains("Zqx"), xml(card(doc)));
      assertFalse(xml(title(doc)).contains("Zqx"), xml(title(doc)));
      TextVSAssemblyInfo info = load(doc, "Text1");
      assertEquals("Wvu", info.getKpiCard().getTrendTable());
      assertEquals("Wvu", info.getScalarBindingInfo().getTableName());
      assertEquals("=Wvu['Goal']", info.getKpiCard().getTargetValue());
      assertEquals("=Wvu['Day']", info.getKpiCard().getDateValue());
      assertEquals("=Wvu.length + ' rows'", info.getKpiCard().getLabel());
      assertEquals("=Wvu['Unit']", info.getKpiCard().getUnit());
      assertEquals("=runQuery('" + WS + ":Wvu')", info.getKpiCard().getCompareLabel());
      assertExpressions(info, "Wvu['Total']");
      assertTrue(info.getScript().contains("Wvu['Total']"), info.getScript());

      String before = Files.readString(file);
      transform(file, tableRename("Zqx", "Wvu"));
      assertEquals(before, Files.readString(file), "a second time changes nothing");
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aColumnRenameReachesTheSettingsOfItsTable(boolean marked) throws Exception {
      Viewsheet vs = new Viewsheet();

      for(String table : new String[] { "T", "U" }) {
         KpiCard card = card("U");
         card.setDateField("Zqx");
         card.setPreviousColumn("Zqx");
         card.setTargetColumn("Zqx");
         card.setTrendDateField("Zqx");
         card.setTrendMeasure("Zqx");
         TextVSAssembly text =
            add(vs, "Text" + table, table, card, "field['Zqx'] + data['Zqx']", marked);
         text.getScalarBindingInfo().setColumnValue("Zqx");
      }

      Document doc = transform(vs, columnRename("Zqx", "Wvu"));

      TextVSAssemblyInfo own = load(doc, "TextT");
      assertEquals("Wvu", own.getScalarBindingInfo().getColumnValue());
      assertEquals("Wvu", own.getKpiCard().getDateField());
      assertEquals("Wvu", own.getKpiCard().getPreviousColumn());
      assertEquals("Wvu", own.getKpiCard().getTargetColumn());
      assertEquals("Zqx", own.getKpiCard().getTrendDateField(), "the trend reads another table");
      assertEquals("Zqx", own.getKpiCard().getTrendMeasure());
      assertExpressions(own, "field['Wvu'] + data['Wvu']");
      assertTrue(own.getScript().contains("field['Wvu'] + data['Wvu']"), own.getScript());

      TextVSAssemblyInfo other = load(doc, "TextU");
      assertEquals("Zqx", other.getScalarBindingInfo().getColumnValue());
      assertEquals("Zqx", other.getKpiCard().getDateField());
      assertEquals("Zqx", other.getKpiCard().getTargetColumn());
      // the row is the card's own, a bare name is renamed as in every title
      assertExpressions(other, "field['Zqx'] + data['Wvu']");
      assertTrue(other.getScript().contains("field['Zqx'] + data['Wvu']"), other.getScript());
   }

   @Test
   void aColumnRenameReachesTheTrendOfItsTable() throws Exception {
      Viewsheet vs = new Viewsheet();
      KpiCard card = card("T");
      card.setDateField("Zqx");
      card.setTrendDateField("Zqx");
      card.setTrendMeasure("Zqx");
      add(vs, "Text1", "U", card, "1", true);

      KpiCard loaded = load(transform(vs, columnRename("Zqx", "Wvu")), "Text1").getKpiCard();

      assertEquals("Wvu", loaded.getTrendDateField());
      assertEquals("Wvu", loaded.getTrendMeasure());
      assertEquals("Zqx", loaded.getDateField(), "the value reads another table");
   }

   @ParameterizedTest
   @ValueSource(strings = { "value", "target", "period", "left", "label", "card", "field",
                            "trend", "mode" })
   void aColumnNamedAsASettingOrAValueRenamesReferencesOnly(String column) throws Exception {
      Viewsheet vs = new Viewsheet();
      KpiCard card = card("T");
      card.setLayout(KpiCard.Layout.TREND_BELOW);
      card.setStripes(List.of(KpiCard.Side.LEFT));
      card.setDateField(column);
      card.setTargetValue("=card." + column + " + field['" + column + "']");
      String script = "card." + column + " + this.card['" + column + "'] + field['" + column +
         "'] + data['" + column + "']";
      add(vs, "Text1", "T", card, script, true);
      String before = xml(vs);

      Document doc = transform(vs, columnRename(column, "Wvu"));

      TextVSAssemblyInfo info = load(doc, "Text1");
      String expected = "card." + column + " + this.card['" + column +
         "'] + field['Wvu'] + data['Wvu']";
      assertEquals("Wvu", info.getKpiCard().getDateField());
      assertEquals("=card." + column + " + field['Wvu']", info.getKpiCard().getTargetValue());
      assertEquals("=card.value", value(info).getDValue());
      assertExpressions(info, expected);
      assertTrue(info.getScript().contains(expected), info.getScript());

      // nothing else of the settings and the pieces
      KpiCard settings = info.getKpiCard();
      settings.setDateField(column);
      settings.setTargetValue(card.getTargetValue());
      TextVSAssemblyInfo original = (TextVSAssemblyInfo) ((TextVSAssembly)
         vs.getAssembly("Text1")).getVSAssemblyInfo();
      assertEquals(original.getKpiCard(), settings);
      assertEquals(ids(original.getRichTitle()), ids(info.getRichTitle()));
      assertEquals(before, xml(vs), "premise: the open sheet isn't touched");
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
      "field['Zqx']                    | Wvu     | field['Wvu']",
      "field[\"Zqx\"]                  | Wvu     | field[\"Wvu\"]",
      "field[ 'Zqx' ] / 2              | Wvu     | field[ 'Wvu' ] / 2",
      "this.field['Zqx']               | Wvu     | this.field['Wvu']",
      "field.Zqx                       | Wvu     | field.Wvu",
      "field.Zqx * 2                   | New Col | field['New Col'] * 2",
      "field?.['Zqx']                  | Wvu     | field?.['Wvu']",
      "field['Zqx']                    | it's    | field['it\\'s']",
      "field[\"Zqx\"]                  | it's    | field[\"it's\"]",
      "field['Zqx'] + field['Zqxy']    | Wvu     | field['Wvu'] + field['Zqxy']",
      "'field.Zqx' // field.Zqx        | Wvu     | 'field.Zqx' // field.Zqx",
      "myfield['Zqx']                  | Wvu     | myfield['Wvu']",
   })
   void aFieldReadFollowsItsColumn(String script, String name, String expected) throws Exception {
      Viewsheet vs = new Viewsheet();
      add(vs, "Text1", "T", card("U"), script, true);
      assertExpressions(load(transform(vs, columnRename("Zqx", name)), "Text1"), expected);
   }

   @Test
   void aNameWithAQuoteFollowsAsTheBuilderWroteIt() throws Exception {
      String quoted = KpiCardNames.fieldValue("it's \"5\\6\"").substring(1);
      Viewsheet vs = new Viewsheet();
      add(vs, "Text1", "T", card("U"), quoted, true);
      assertExpressions(load(transform(vs, columnRename("it's \"5\\6\"", "Wvu")), "Text1"),
                        "field['Wvu']");
   }

   @Test
   void aTableNamedAsAColumnOfTheRowLeavesTheRow() throws Exception {
      Viewsheet vs = new Viewsheet();
      add(vs, "Text1", "T", card("U"), "field['Zqx'] + Zqx['a'] + card.Zqx", true);
      assertExpressions(load(transform(vs, tableRename("Zqx", "Wvu")), "Text1"),
                        "field['Zqx'] + Wvu['a'] + card.Zqx");
   }

   @Test
   void aTableCalledCardLeavesTheCardsOwnValues() throws Exception {
      Viewsheet vs = new Viewsheet();
      KpiCard card = card("card");
      add(vs, "Text1", "card", card, "card.value + 1", true);

      TextVSAssemblyInfo info = load(transform(vs, tableRename("card", "Wvu")), "Text1");

      assertEquals("Wvu", info.getScalarBindingInfo().getTableName());
      assertEquals("Wvu", info.getKpiCard().getTrendTable());
      assertExpressions(info, "card.value + 1");
   }

   @Test
   void aPlainTextKeepsItsText() throws Exception {
      Viewsheet vs = new Viewsheet();
      KpiCard card = card("T");
      card.setLabel("Total T for $(Zqx)");
      card.setUnit(" Zqx");
      add(vs, "Text1", "T", card, "1", true);

      KpiCard loaded = load(transform(vs, columnRename("Zqx", "Wvu"), tableRename("T", "T2")),
                            "Text1").getKpiCard();

      assertEquals("Total T for $(Zqx)", loaded.getLabel());
      assertEquals(" Zqx", loaded.getUnit());
   }

   // a dashboard on a logical model, whose columns are entity:attribute
   @Test
   void aModelsColumnAndEntityAreFollowed() throws Exception {
      Viewsheet vs = new Viewsheet();
      KpiCard card = card("M");
      card.setDateField("Order:Date");
      card.setTargetColumn("Order:Goal");
      card.setTrendMeasure("Order:Date");
      add(vs, "Text1", "M", card, "1", true);
      Element assembly = (Element) document(vs).getElementsByTagName("oneAssembly").item(0);
      assembly = Tool.getChildNodeByTagName(assembly, "assembly");
      RenameInfo column = new RenameInfo(
         "Order.Date", "Order.Shipped", RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN, "M");
      column.setTable("Order");
      AssetLMDependencyTransformer transformer = new AssetLMDependencyTransformer(null);

      transformer.renameVSColumns(assembly, column);

      assertEquals("Order:Shipped", text(assembly, "./assemblyInfo/kpiCard/dateField"));
      assertEquals("Order:Goal", text(assembly, "./assemblyInfo/kpiCard/targetColumn"));
      assertEquals("Order:Shipped", text(assembly, "./assemblyInfo/kpiCard/trend/measure"));

      transformer.renameVSColumns(assembly, new RenameInfo(
         "Order", "Sale", RenameInfo.LOGIC_MODEL | RenameInfo.TABLE, "M"));

      assertEquals("Sale:Shipped", text(assembly, "./assemblyInfo/kpiCard/dateField"));
      assertEquals("Sale:Goal", text(assembly, "./assemblyInfo/kpiCard/targetColumn"));
      assertEquals("Sale:Shipped", text(assembly, "./assemblyInfo/kpiCard/trend/measure"));
   }

   @Test
   void aCubeOnlyTheTrendReadsIsADependencyAsABoundOneIs() throws Exception {
      String cube = Assembly.CUBE_VS + "Sales/Orders";
      Viewsheet bound = new Viewsheet();
      add(bound, "Text1", cube, card("T"), "1", true);
      Viewsheet trend = new Viewsheet();
      add(trend, "Text1", "T", card(cube), "1", true);

      Set<AssetObject> expected = dependencies(bound);
      assertEquals(1, expected.size(), "premise");
      assertEquals(expected, dependencies(trend));
   }

   private Set<AssetObject> dependencies(Viewsheet vs) throws Exception {
      Set<AssetObject> set = new HashSet<>();
      document(vs);
      Document doc = UpdateDependencyHandler.getXmlDocByFile(file.toFile());

      // the data source isn't registered here
      try(MockedStatic<DependencyHandler> handler =
             mockStatic(DependencyHandler.class, CALLS_REAL_METHODS))
      {
         handler.when(() -> DependencyHandler.getCubeSourceKey(any())).thenReturn(
            new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, "Sales", null)
               .toIdentifier());
         ReflectionTestUtils.invokeMethod(UpdateDependencyHandler.class, "addVSAssemblyDependencies",
                                          doc.getDocumentElement(), null, set);
      }

      return set;
   }

   @Test
   void anOpenDashboardsCardFollowsAnInput() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, "Goal"));
      KpiCard card = card("U");
      card.setTargetValue("$(Goal)");
      card.setDateValue("=Goal.value");
      card.setLabel("$(Goal)");
      TextVSAssembly text = add(vs, "Text1", "T", card, "Goal.value + card.value", true);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();

      assertTrue(vs.renameAssembly("Goal", "Quota"));

      assertEquals("$(Quota)", info.getKpiCard().getTargetValue());
      assertEquals("=Quota.value", info.getKpiCard().getDateValue());
      assertEquals("$(Quota)", info.getKpiCard().getLabel());
      assertExpressions(info, "Quota.value + card.value");
      assertTrue(info.getScript().contains("Quota.value + card.value"), info.getScript());
   }

   @ParameterizedTest
   @ValueSource(strings = { "card", "field" })
   void anObjectCalledAsACardsOwnObjectRenamesNothingInTheCard(String name) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, name));
      KpiCard card = card("U");
      card.setTargetValue("$(" + name + ")");
      card.setDateValue("=" + name + ".value");
      TextVSAssembly text = add(vs, "Text1", "T", card, name + ".value", true);
      TextVSAssembly plain = new TextVSAssembly(vs, "Text2");
      plain.setTextValue("=" + name + ".value");
      vs.addAssembly(plain);

      assertTrue(vs.renameAssembly(name, "Quota"));

      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      assertEquals("$(Quota)", info.getKpiCard().getTargetValue(), "an input's value");
      assertEquals("=" + name + ".value", info.getKpiCard().getDateValue());
      assertExpressions(info, name + ".value");
      assertTrue(info.getScript().contains(name + ".value"), info.getScript());
      assertEquals("=Quota.value", plain.getTextValue(), "a normal text follows");
   }

   @Test
   void theCardItselfIsFollowedByOthers() throws Exception {
      Viewsheet vs = new Viewsheet();
      add(vs, "Text1", "T", card("U"), "1", true);
      TextVSAssembly other = new TextVSAssembly(vs, "Text2");
      other.setTextValue("=Text1.value + Text1.card.value");
      vs.addAssembly(other);

      assertTrue(vs.renameAssembly("Text1", "Mrr"));

      assertEquals("=Mrr.value + Mrr.card.value", other.getTextValue());
   }

   // the driver, a rule's threshold, a tooltip and the spoken text of the value
   private static void assertExpressions(TextVSAssemblyInfo info, String script) {
      TextRun run = (TextRun) info.getRichTitle().getRun(KpiCardNames.VALUE_RUN);
      assertEquals("=" + script, run.getDriver().getDValue());
      assertEquals("=" + script, info.getRichTitle().getAltTextValue());
      ExpressionValue threshold = (ExpressionValue) ((inetsoft.uql.Condition)
         run.getHighlightGroup().getHighlight("Hot").getConditionGroup().getConditionItem(0)
            .getXCondition()).getValue(0);
      assertEquals(script, threshold.getExpression());
   }

   private static DynamicValue value(TextVSAssemblyInfo info) {
      return ((TextRun) info.getRichTitle().getRun(KpiCardNames.VALUE_RUN)).getValue();
   }

   private static List<String> ids(RichTitle title) {
      return title.getRuns().stream().map(TitleRun::getId).toList();
   }

   private static KpiCard card(String trendTable) {
      KpiCard card = new KpiCard();
      card.setMode(KpiCard.Mode.ROW);
      card.setTrend(KpiCard.Trend.LINE);
      card.setTrendTable(trendTable);
      return card;
   }

   private static TextVSAssembly add(Viewsheet vs, String name, String table, KpiCard card,
                                     String script, boolean marked)
   {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName(table);
      binding.setColumnValue("Total");
      text.setScalarBindingInfo(binding);
      info.setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      info.setKpiCard(card);
      RichTitle title = KpiCardLayouts.build(card);
      TextRun run = (TextRun) title.getRun(KpiCardNames.VALUE_RUN);
      run.setDriver("=" + script);
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression(script);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold));
      run.setHighlightGroup(group);
      title.setAltTextValue("=" + script);
      info.setRichTitle(title);
      info.setScript("var a = " + script + ";");
      info.setScriptEnabled(true);
      vs.addAssembly(text);
      return text;
   }

   private static RenameInfo tableRename(String oname, String nname) {
      return new RenameInfo(oname, nname, RenameInfo.ASSET | RenameInfo.TABLE, wsId(), oname);
   }

   private static RenameInfo columnRename(String oname, String nname) {
      return new RenameInfo(oname, nname, RenameInfo.ASSET | RenameInfo.COLUMN, wsId(), "T");
   }

   private static String wsId() {
      return AssetEntry.createAssetEntry(WS).toIdentifier();
   }

   private static Element card(Document doc) {
      return (Element) doc.getElementsByTagName("kpiCard").item(0);
   }

   private static Element title(Document doc) {
      return (Element) doc.getElementsByTagName("richTitle").item(0);
   }

   private static String xml(Node node) throws Exception {
      StringWriter xml = new StringWriter();
      javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(
         new javax.xml.transform.dom.DOMSource(node),
         new javax.xml.transform.stream.StreamResult(xml));
      return xml.toString();
   }

   private static String xml(Viewsheet vs) {
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      vs.getAssembly("Text1").writeXML(writer);
      writer.flush();
      return xml.toString();
   }

   private static String text(Element root, String path) throws Exception {
      Node node = (Node) javax.xml.xpath.XPathFactory.newInstance().newXPath()
         .evaluate(path, root, javax.xml.xpath.XPathConstants.NODE);
      assertNotNull(node, path);
      return Tool.getValue(node);
   }

   // the text as the sheet opens it again
   private static TextVSAssemblyInfo load(Document doc, String name) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.parseXML(Tool.getChildNodeByTagName(doc.getDocumentElement(), "assembly"));
      return (TextVSAssemblyInfo) ((TextVSAssembly) vs.getAssembly(name)).getVSAssemblyInfo();
   }

   private Document document(Viewsheet vs) throws Exception {
      file = Files.createTempFile(tempDir, "vs", ".xml");

      try(PrintWriter writer = new PrintWriter(Files.newBufferedWriter(file))) {
         writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
         writer.println("<root>");
         vs.writeXML(writer);
         writer.println("</root>");
      }

      return parse();
   }

   private Document parse() throws Exception {
      return Tool.parseXML(new StringReader(Files.readString(file, StandardCharsets.UTF_8)));
   }

   private Document transform(Viewsheet vs, RenameInfo... rinfos) throws Exception {
      document(vs);
      return transform(file, rinfos);
   }

   private Document transform(Path file, RenameInfo... rinfos) throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "card", null);

      for(RenameInfo rinfo : rinfos) {
         RenameDependencyInfo dinfo = new RenameDependencyInfo();
         dinfo.addRenameInfo(entry, rinfo);
         dinfo.setAssetFile(entry, file.toFile());
         DependencyTransformer.transformAsset(entry, dinfo);
      }

      return parse();
   }

   private Path file;
}
