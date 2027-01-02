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

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.SingletonRunnableTask;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The runQuery calls in the scripts of a dashboard follow a rename or move of the worksheet they
 * name, and a rename of its tables.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class,
                                  RunQueryRenameTest.Handler.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RunQueryRenameTest extends RenameTestSupport {
   @Test
   void worksheetRenameReachesEveryScript() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry entry = dashboard(base, other);
      AssetEntry renamed = entry(AssetEntry.Type.WORKSHEET, "renamed");

      move(other, renamed);

      assertScripts(load(entry), renamed.getPath(), "Sales");
      assertScripts(restore(entry, ALICE), renamed.getPath(), "Sales");
      assertEquals(List.of(entry), DependencyTool.getDependencies(renamed.toIdentifier()));
   }

   @Test
   void tableRenameReachesEveryScript() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry entry = dashboard(base, other);

      renameInWorksheet(other, "Sales", "Revenue");

      assertScripts(load(entry), other.getPath(), "Revenue");
      assertScripts(restore(entry, ALICE), other.getPath(), "Revenue");
      // the bindings of the base are not renamed
      assertEquals("Sales Sum(amount)", describe(load(entry)).get("Chart"));
      assertEquals("Sales Max(amount)", describe(restore(entry, ALICE)).get("Chart"));
   }

   @Test
   void gaugeScriptAloneIsInTheIndex() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      setScript(vs, "Chart", "x = " + query(other.getPath(), "Sales"));
      AssetEntry entry = viewsheet("vs", vs);

      renameInWorksheet(other, "Sales", "Revenue");

      assertEquals("x = " + query(other.getPath(), "Revenue"), getScript(load(entry), "Chart"));

      // removed from the index together with the script
      Viewsheet old = load(entry);
      Viewsheet nvs = load(entry);
      setScript(nvs, "Chart", null);
      new LocalDependencyHandler(null).updateSheetDependencies(nvs, old, entry);
      assertEquals(List.of(), DependencyTool.getDependencies(other.toIdentifier()));
   }

   @Test
   void worksheetFolderRename() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.FOLDER, "folder");
      repository.addFolder(folder, null);
      AssetEntry ws = new AssetEntry(folder.getScope(), AssetEntry.Type.WORKSHEET,
                                     folder.getPath() + "/w", null, ORG);
      repository.setSheet(ws, loadSheet(worksheet("copy", "Sales")), null, true);
      AssetEntry entry = onInit(ws.getPath());
      AssetEntry nfolder = entry(AssetEntry.Type.FOLDER, "nfolder");

      repository.changeFolder(folder, nfolder, null, true);
      awaitRenames();

      assertEquals(query(nfolder.getPath() + "/w", "Sales"),
                   load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void nameWithAnApostropheOrColon() throws Exception {
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = onInit(ws.getPath());
      AssetEntry apostrophe = entry(AssetEntry.Type.WORKSHEET, "O'Brien");

      move(ws, apostrophe);

      String script = load(entry).getViewsheetInfo().getOnInit();
      assertEquals("runQuery('ws:global:\"" + escape(apostrophe.getPath()) + "\":Sales')",
                   script);

      AssetEntry plain = entry(AssetEntry.Type.WORKSHEET, "plain");
      move(apostrophe, plain);
      assertEquals(query(plain.getPath(), "Sales").replace(plain.getPath(),
                                                            "\"" + plain.getPath() + "\""),
                   load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void ownColumnsKeepTheirNames() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      AssetEntry third = worksheet("third", "Sales");
      String own = "var amount = 5; x = data['amount']; y = field['amount']";
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      // onInit reads another worksheet than the renamed one
      vs.getViewsheetInfo().setOnInit("p = " + query(third.getPath(), "Sales"));
      setScript(vs, "Chart", "var q = " + query(other.getPath(), "Sales") + "; " + own +
         "; z = q[1]['amount']");
      AssetEntry entry = viewsheet("vs", vs);

      renameInWorksheet(other, "Sales.amount", "money");

      assertEquals("var q = " + query(other.getPath(), "Sales") + "; " + own +
                      "; z = q[1]['money']", getScript(load(entry), "Chart"));
   }

   @Test
   void worksheetInTheRecycleBinKeepsItsName() throws Exception {
      repository.addFolder(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                          "Recycle Bin", null, ORG), null);
      AssetEntry ws = worksheet("ws", "Sales");
      AssetEntry entry = onInit(ws.getPath());
      AssetEntry bin = new AssetEntry(ws.getScope(), ws.getType(),
                                      "Recycle Bin/" + ws.getName(), null, ORG);

      move(ws, bin);

      assertEquals(query(ws.getPath(), "Sales"), load(entry).getViewsheetInfo().getOnInit());

      // restore
      move(bin, ws);
      assertEquals(query(ws.getPath(), "Sales"), load(entry).getViewsheetInfo().getOnInit());

      // delete and create a new one of the same name
      move(ws, bin);
      worksheet("ws", "Sales");
      assertEquals(query(ws.getPath(), "Sales"), load(entry).getViewsheetInfo().getOnInit());
   }

   private AssetEntry onInit(String path) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setOnInit(query(path, "Sales"));
      return viewsheet("vs", vs);
   }

   /**
    * A dashboard that reads a worksheet in each kind of script.
    */
   private AssetEntry dashboard(AssetEntry base, AssetEntry other) throws Exception {
      String query = query(other.getPath(), "Sales");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      vs.getViewsheetInfo().setOnInit("a = " + query);
      vs.getViewsheetInfo().setOnLoad("b = " + query);
      setScript(vs, "Chart", "c = " + query);
      setScript(vs, "Calc", "d = " + query);
      setScript(vs, "Box_list", "e = " + query);
      addCalcField(vs, "Sales", "Query", query + ".length");
      addCalcTable(vs, "Formula", table("Sales"), "region", "Sum");
      getCell(vs, "Formula").setType(inetsoft.report.CellBinding.BIND_FORMULA);
      getCell(vs, "Formula").setValue(query + ".length");
      TextVSAssembly text = new TextVSAssembly(vs, "Text");
      text.setTextValue("=" + query + ".length");
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setOnClick("f = " + query);
      vs.addAssembly(text);
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart");
      chart.setPreConditionList(condition(query));
      TextHighlight highlight = new TextHighlight();
      highlight.setName("h");
      highlight.setConditionGroup(condition(query));
      HighlightGroup highlights = new HighlightGroup();
      highlights.addHighlight("h", highlight);
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setHighlightGroup(highlights);
      AssetEntry entry = viewsheet("vs", vs);
      addBookmark(entry, ALICE);
      return entry;
   }

   private static void assertScripts(Viewsheet vs, String path, String table) {
      String query = query(path, table);
      assertEquals("a = " + query, vs.getViewsheetInfo().getOnInit());
      assertEquals("b = " + query, vs.getViewsheetInfo().getOnLoad());
      assertEquals("c = " + query, getScript(vs, "Chart"));
      assertEquals("d = " + query, getScript(vs, "Calc"));
      assertEquals("e = " + query, getScript(vs, "Box_list"));
      assertEquals(query + ".length", java.util.Arrays.stream(vs.getCalcFields("Sales"))
         .filter(calc -> "Query".equals(calc.getName()))
         .map(calc -> ((inetsoft.uql.erm.ExpressionRef) calc.getDataRef()).getExpression())
         .findFirst().orElse(null));
      assertEquals(query + ".length", getCell(vs, "Formula").getValue());
      TextVSAssembly text = (TextVSAssembly) vs.getAssembly("Text");
      assertEquals("=" + query + ".length", text.getTextValue());
      assertEquals("f = " + query, ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).getOnClick());
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart");
      assertEquals(query, getExpression(chart.getPreConditionList()));
      HighlightGroup highlights =
         ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).getHighlightGroup();
      assertEquals(query,
                   getExpression(highlights.getHighlight("h").getConditionGroup()));
   }

   private static ConditionList condition(String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      AssetCondition condition = new AssetCondition();
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(
         new ColumnRef(new AttributeRef(null, "region")), condition, 0));
      return list;
   }

   private static String getExpression(ConditionListWrapper conditions) {
      XCondition condition = conditions.getConditionList().getConditionItem(0).getXCondition();
      return ((ExpressionValue) ((Condition) condition).getValue(0)).getExpression();
   }

   @Test
   void conditionAloneIsInTheIndex() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      Viewsheet vs = addAll(new Viewsheet(base), "", table("Sales"), "amount");
      ((ChartVSAssembly) vs.getAssembly("Chart"))
         .setPreConditionList(condition(query(other.getPath(), "Sales")));
      AssetEntry entry = viewsheet("vs", vs);

      renameInWorksheet(other, "Sales", "Revenue");

      assertEquals(query(other.getPath(), "Revenue"), getExpression(
         ((ChartVSAssembly) load(entry).getAssembly("Chart")).getPreConditionList()));
   }

   @Test
   void privateWorksheetAndChangeOfScope() throws Exception {
      AssetEntry own = new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.WORKSHEET,
                                      "own_runQuery", ALICE, ORG);
      repository.setSheet(own, loadSheet(worksheet("copy", "Sales")), null, true);
      String script = "runQuery('ws:alice:own_runQuery:Sales')";
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setOnInit(script);
      AssetEntry entry = new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "vs_runQuery", ALICE, ORG);
      store(entry, vs);
      AssetEntry global = entry(AssetEntry.Type.WORKSHEET, "global");

      transform(entry, move(own.toIdentifier(), global.toIdentifier()));

      assertEquals("runQuery('ws:global:" + global.getPath() + ":Sales')",
                   load(entry).getViewsheetInfo().getOnInit());

      transform(entry, move(global.toIdentifier(), own.toIdentifier()));

      assertEquals(script, load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void expressionsThatAreJavaScript() throws Exception {
      String xml = "<a>" +
         "<expressionValue><type>Javascript</type><expression>js</expression></expressionValue>" +
         "<expressionValue><type>SQL</type><expression>sql</expression></expressionValue>" +
         "<valuenode isExpression=\"true\">variable</valuenode>" +
         "<valuenode isExpression=\"false\">text</valuenode>" +
         "<cellBinding type=\"2\"><value>column</value><expression>cell</expression></cellBinding>" +
         "</a>";
      Element root = Tool.parseXML(
         new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();

      assertEquals(List.of("js", "variable", "cell"), ViewsheetScripts.getScripts(root).stream()
         .map(ViewsheetScripts.Script::getText)
         .toList());
   }

   private static RenameInfo move(String from, String to) {
      return new RenameInfo(from, to, RenameInfo.ASSET | RenameInfo.SOURCE);
   }

   private static void setScript(Viewsheet vs, String name, String script) {
      ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().setScript(script);
   }

   private static String getScript(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getScript();
   }

   private static String query(String path, String table) {
      return "runQuery('ws:global:" + path + ":" + table + "')";
   }

   private static String escape(String text) {
      return text.replace("'", "\\'");
   }

   /**
    * Rename or move a worksheet as the repository does, and wait for the dependents.
    */
   private void move(AssetEntry from, AssetEntry to) throws Exception {
      repository.changeSheet(from, to, null, true);
      awaitRenames();
   }

   private static void awaitRenames() throws Exception {
      // a rename is queued by a task of this service, which runs its tasks in order, so the queue
      // may still be empty until a task submitted now has run
      Cluster.getInstance().submit(DependencyStorageService.QUEUE_STORE, new Barrier())
         .get(1, TimeUnit.MINUTES);
      RenameTransformHandler.getTransformHandler().waitUntilRenameFinished();
   }

   private static final class Barrier implements SingletonRunnableTask {
      @Override
      public void run() {
      }
   }

   @Configuration
   static class Handler {
      @Bean
      public RenameTransformHandler renameTransformHandler(DependencyStorageService storage) {
         return new RenameTransformHandler(Cluster.getInstance(), storage);
      }
   }
}
