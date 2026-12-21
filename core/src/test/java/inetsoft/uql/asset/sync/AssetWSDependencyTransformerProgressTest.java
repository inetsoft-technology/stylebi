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

import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import java.awt.Color;
import java.io.*;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Worksheet table and column renames rewrite the {@code =} expressions of a progress run in a
 * chart's rich title as they rewrite a text run's. Runs real {@link Viewsheet#writeXML} and the
 * real {@link DependencyTransformer#transformAsset}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  AssetWSDependencyTransformerProgressTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssetWSDependencyTransformerProgressTest {
   private static final String WS = "ws:global:WS1";

   @TempDir
   Path tempDir;

   @Test
   void aTableRenameRewritesValueTargetAndDriver() throws Exception {
      Viewsheet vs = new Viewsheet();
      String query = "=runQuery('" + WS + ":T').length";
      addChart(vs, "Chart1", "T", title("=T['Sales']", query, "=T.length + 1"));
      Document doc = transform(vs, new RenameInfo("T", "T2", RenameInfo.ASSET | RenameInfo.TABLE,
                                                  wsId(), "T"));

      Element rich = richTitles(doc).get(0);
      assertEquals("=T2['Sales']", text(rich, "./cell/progress/value"));
      assertEquals("=runQuery('" + WS + ":T2').length", text(rich, "./cell/progress/target"));
      assertEquals("=T2.length + 1", text(rich, "./cell/progress/driver"));
      // the same expressions in a text run, for parity
      assertEquals(text(rich, "./cell/text[1]/value"), text(rich, "./cell/progress/value"));
      assertEquals(text(rich, "./cell/text[2]/value"), text(rich, "./cell/progress/target"));
      assertEquals(text(rich, "./cell/text[1]/driver"), text(rich, "./cell/progress/driver"));
   }

   @Test
   void aColumnRenameRewritesValueTargetAndDriver() throws Exception {
      Viewsheet vs = new Viewsheet();
      addChart(vs, "Chart1", "T", title("=data['Sales']", "=data['Sales'] * 2",
                                        "=data['Sales'] - 1"));
      Document doc = transform(vs, columnRename("Sales", "Revenue"));

      Element rich = richTitles(doc).get(0);
      assertEquals("=data['Revenue']", text(rich, "./cell/progress/value"));
      assertEquals("=data['Revenue'] * 2", text(rich, "./cell/progress/target"));
      assertEquals("=data['Revenue'] - 1", text(rich, "./cell/progress/driver"));
      assertEquals(text(rich, "./cell/text[2]/value"), text(rich, "./cell/progress/target"));
   }

   @Test
   void literalsVariablesAndAttributesAreLeftAlone() throws Exception {
      Viewsheet vs = new Viewsheet();
      RichTitle title = title("72", "$(T)", null);
      ProgressRun bar = bar(title);
      bar.setBarWidth(120);
      bar.setBarHeight(12);
      bar.setForeground(RunColor.fixed(new Color(0xAA3300)));
      bar.setTrack(RunColor.tone(Tone.NEUTRAL));
      bar.setNullText("No T yet");
      bar.setHideWhenEmpty(true);
      addChart(vs, "Chart1", "T", title);
      Document doc = transform(vs, new RenameInfo("T", "T2", RenameInfo.ASSET | RenameInfo.TABLE,
                                                  wsId(), "T"),
                               columnRename("Sales", "Revenue"));

      Element rich = richTitles(doc).get(0);
      Element progress = (Element) rich.getElementsByTagName("progress").item(0);
      assertEquals("72", text(rich, "./cell/progress/value"));
      assertEquals("$(T)", text(rich, "./cell/progress/target"));
      assertEquals("120", progress.getAttribute("barWidth"));
      assertEquals("12", progress.getAttribute("barHeight"));
      assertEquals("#aa3300", progress.getAttribute("fg"));
      assertEquals("tone:neutral", progress.getAttribute("track"));
      assertEquals("No T yet", progress.getAttribute("nullText"));

      RichTitle parsed = new RichTitle();
      parsed.parseXML(rich);
      assertEquals(bar, parsed.getRuns().get(0));
   }

   @Test
   void aColumnNamedDriverLeavesTheBarsRulesAlone() throws Exception {
      Viewsheet vs = new Viewsheet();
      RichTitle title = title("72", "100", null);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE,
                                                          XCondition.GREATER_THAN, 0.5));
      bar(title).setHighlightGroup(group);
      addChart(vs, "Chart1", "T", title);
      Document doc = transform(vs, columnRename("Driver", "Driver2"));

      RichTitle parsed = new RichTitle();
      parsed.parseXML(richTitles(doc).get(0));
      ProgressRun stored = (ProgressRun) parsed.getRuns().get(0);
      RunHighlight rule = (RunHighlight) stored.getHighlightGroup().getHighlight("Hot");
      assertEquals(RunHighlightGroup.DRIVER,
                   rule.getConditionGroup().getConditionItem(0).getAttribute().getName());
      RichTitleMatch.match(parsed, null, null);
      assertEquals("Hot", stored.getMatchName(), "the ratio 0.72 still matches");
   }

   // a bar, then text runs with the bar's value and target, the first with the bar's driver
   private static RichTitle title(String value, String target, String driver) {
      RichTitle title = base();
      TitleCell cell = title.getCells().get(0);
      ProgressRun bar = new ProgressRun("r1", value, target);
      bar.setDriver(driver);
      TextRun first = new TextRun("r2", value);
      first.setDriver(driver);
      cell.getRuns().add(bar);
      cell.getRuns().add(first);
      cell.getRuns().add(new TextRun("r3", target));
      return title;
   }

   private static ProgressRun bar(RichTitle title) {
      return (ProgressRun) title.getRuns().get(0);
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
         .evaluate(path, root, javax.xml.xpath.XPathConstants.NODE);
      assertNotNull(node, path);
      return Tool.getValue(node);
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

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.VIEWSHEET, "vs84496", null);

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
