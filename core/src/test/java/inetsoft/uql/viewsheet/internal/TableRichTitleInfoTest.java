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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Insets;
import java.io.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The rich title of a table's info: its lane, its heights, its values and its XML.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class TableRichTitleInfoTest {
   @AfterEach
   void resetDensity() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theLaneIsInsideThePaddingAndTheTitleBar(RichTitleTable kind) {
      TableDataVSAssemblyInfo info = info(kind);
      info.setPadding(new Insets(5, 7, 11, 13));
      info.setTitlePadding(new Insets(1, 2, 3, 4), CompositeValue.Type.USER);
      Insets bar = info.getRichTitleInsets();

      assertTrue(bar.left >= 2 && bar.right >= 4, bar.toString());
      assertEquals(300 - 20 - bar.left - bar.right, info.getRichTitleLaneWidth(300));

      info.setRichTitle(lines(2));
      assertEquals(info.getRichTitleLaneWidth(400), info.resolveRichTitle().getWidth());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aShownRichTitleSetsTheHeight(RichTitleTable kind) {
      TableDataVSAssemblyInfo info = info(kind);
      int plain = info.getTitleHeight();
      info.setRichTitle(lines(3));

      int lane = info.resolveRichTitle().getLaneHeight();
      assertTrue(lane > plain, lane + " " + plain);
      assertEquals(lane, info.getTitleHeight());
      assertEquals(lane, info.getTitleHeight(400));
      assertEquals(info.getPixelSize(), new Dimension(400, 300), "the table keeps its size");

      info.setTitleVisibleValue(false);
      assertEquals(plain, info.getTitleHeight(), "a hidden title keeps the plain height");
      assertEquals(plain, info.getTitleHeight(400));
      assertEquals(plain, info.getDrawnTitleHeight(400, 300));

      info.setTitleVisibleValue(true);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(70);
      assertEquals(70, info.getTitleHeight());
      assertEquals(70, info.getTitleHeight(400, true));
      assertEquals(70, info.resolveRichTitle().getLaneHeight());

      info.setUserTitleHeight(false);
      info.setVizMark(null);
      assertEquals(info.getTitleHeightValue(), info.getTitleHeight(), "a classic table");
   }

   @Test
   void theHeightFollowsTheWidthItIsDrawnAt() {
      TableDataVSAssemblyInfo info = info(RichTitleTable.TABLE);
      // the first of three rows wraps
      RichTitle title = lines(3);
      ((TextRun) title.getRun("title")).setValue("At-Risk Subscriptions of every region and segment");
      title.getCells().get(0).setMaxLines(2);
      info.setRichTitle(title);

      assertTrue(info.getTitleHeight(120) > info.getTitleHeight(900),
                 info.getTitleHeight(120) + " " + info.getTitleHeight(900));
      assertEquals(info.getTitleHeight(400), info.getTitleHeight());
   }

   @Test
   void anExportLeavesOutTheInfoSymbols() {
      TableDataVSAssemblyInfo info = info(RichTitleTable.TABLE);
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setTooltipValue("About");
      RichTitle title = lines(1);
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(1, 0);
      cell.getRuns().add(symbol);
      title.getCells().add(cell);
      info.setRichTitle(title);

      assertTrue(info.getTitleHeight(400, true) < info.getTitleHeight(400, false));
   }

   @ParameterizedTest
   @ValueSource(strings = { "compact", "comfortable", "dense" })
   void aLowTitleTakesTheDensitysLane(String density) {
      SreeEnv.setProperty("viewsheet.density", density);
      TableDataVSAssemblyInfo info = info(RichTitleTable.CROSSTAB);
      int plain = info.getTitleHeight();
      info.setRichTitle(lines(1));

      assertTrue(info.getTitleHeight() >= plain, density);
      assertEquals(VSDensityDefaults.titleHeight(info.getRichTitleContext()),
                   info.getRichTitleMinHeight());
   }

   @Test
   void theDrawnTitleEndsInsideTheCard() {
      TableDataVSAssemblyInfo info = info(RichTitleTable.TABLE);
      info.setPadding(new Insets(12, 12, 12, 12));
      int plain = info.getTitleHeight();
      assertEquals(plain, info.getDrawnTitleHeight(400, 10), "a plain title is not cut");
      info.setRichTitle(lines(6));
      int lane = info.getTitleHeight();
      assertTrue(lane > 60, lane + "");

      assertEquals(lane, info.getDrawnTitleHeight(400, 300));
      assertEquals(36, info.getDrawnTitleHeight(400, 60));
      assertEquals(0, info.getDrawnTitleHeight(400, 20));
      assertEquals(lane, info.getTitleHeight(), "only the drawn height is cut");

      info.setUserTitleHeight(true);
      info.setTitleHeightValue(500);
      assertEquals(276, info.getDrawnTitleHeight(400, 300));
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aCloneHasItsOwnFittedTitles(RichTitleTable kind) {
      TableDataVSAssemblyInfo info = info(kind);
      info.setRichTitle(lines(1));
      ResolvedTitleCache cache = info.getRichTitleCache();
      assertSame(cache, info.getRichTitleCache());
      assertSame(info.resolveRichTitle(), info.resolveRichTitle());

      for(boolean shallow : new boolean[] { true, false }) {
         TableDataVSAssemblyInfo copy = info.clone(shallow);
         assertNotSame(cache, copy.getRichTitleCache());
         assertNotSame(info.getRichTitle(), copy.getRichTitle());
         assertEquals(info.getRichTitle(), copy.getRichTitle());
      }
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theTitleBelongsToTheViewValues(RichTitleTable kind) {
      TableDataVSAssemblyInfo info = info(kind);
      info.setTitleValue("=1");
      List<DynamicValue> plain = info.getTitleDynamicValues();
      assertEquals("=1", plain.get(0).getDValue());
      assertTrue(info.getViewDynamicValues(true).containsAll(plain));

      info.setRichTitle(RichTitleTestHost.title(new TextRun("title", "=2")));
      List<DynamicValue> rich = info.getRichTitle().getDynamicValues();
      assertEquals(rich, info.getTitleDynamicValues());
      List<DynamicValue> view = info.getViewDynamicValues(true);
      assertTrue(rich.stream().allMatch(v -> view.stream().anyMatch(w -> w == v)));
      assertTrue(plain.stream().noneMatch(v -> view.stream().anyMatch(w -> w == v)),
                 "the plain title is not run");
      assertTrue(rich.stream().noneMatch(
         v -> info.getDynamicValues().stream().anyMatch(w -> w == v)));
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theTitleIsReadAndWrittenAsItsTitleRun(RichTitleTable kind) {
      TableDataVSAssemblyInfo info = info(kind);
      info.setTitleValue("Plain");
      info.setTitle("Runtime");
      assertEquals("Runtime", info.getTitle());
      assertEquals("Runtime", info.getScriptTitle());

      info.setRichTitle(RichTitleTestHost.title(new TextRun("title", "Sales"),
                                                new TextRun("r2", " now")));
      assertEquals("Sales now", info.getTitle());
      info.setTitle("Written");
      assertEquals("Written now", info.getTitle());
      assertEquals("Written", info.getScriptTitle());
      assertTrue(info.takeTitleWritten());
      assertEquals("Plain", info.getTitleValue());

      info.resetRuntimeValues();
      assertEquals("Sales now", info.getTitle());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theTitleSurvivesXmlCopyAndConversion(RichTitleTable kind) throws Exception {
      Viewsheet vs = new Viewsheet();
      TableDataVSAssembly table = kind.create(vs, "Orders1", source(), columns());
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      String plain = xml(info);
      assertFalse(plain.contains("richTitle"), plain);

      RichTitle title = lines(2);
      info.setRichTitle(title);
      TableDataVSAssemblyInfo read = kind.create(vs, "Orders2", source(), columns())
         .getTableDataVSAssemblyInfo();
      read.parseXML(Tool.parseXML(new StringReader(xml(info))).getDocumentElement());
      assertEquals(title, read.getRichTitle());

      CalcTableVSAssemblyInfo freehand = new CalcTableVSAssemblyInfo();
      freehand.copyInfo(info, false);
      assertEquals(title, freehand.getRichTitle(), "as Convert to Freehand Table copies it");

      info.setRichTitle(null);
      assertEquals(plain, xml(info), "a table without one is stored as before");

      TableDataVSAssemblyInfo changed = info.clone(false);
      changed.setRichTitle(title);
      assertTrue(info.copyViewInfo(changed, true));
      assertEquals(title, info.getRichTitle());
   }

   @Test
   void theDrawnWidthIsNeverStored() {
      TableDataVSAssemblyInfo info = info(RichTitleTable.TABLE);
      info.setRichTitle(lines(1));
      String xml = xml(info);

      info.setDrawnTitleWidth(123);

      assertEquals(xml, xml(info));
      assertEquals(123, info.clone(false).getDrawnTitleWidth());
   }

   // a title of rows with one text each
   private static RichTitle lines(int count) {
      RichTitle title = RichTitleTestHost.title(new TextRun("title", "Sales"));

      for(int i = 1; i < count; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + (i + 1), "Row " + i));
         title.getCells().add(cell);
      }

      return title;
   }

   private static TableDataVSAssemblyInfo info(RichTitleTable kind) {
      TableDataVSAssembly table = kind.create(new Viewsheet(), "Orders1", source(), columns());
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelSize(new Dimension(400, 300));
      info.setVizMark(VizMark.MODERN_LIGHT);
      table.initDefaultFormat();
      return info;
   }

   private static SourceInfo source() {
      return new SourceInfo(SourceInfo.ASSET, null, "T1");
   }

   private static ColumnSelection columns() {
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new inetsoft.uql.asset.ColumnRef(
         new inetsoft.uql.erm.AttributeRef(null, "id")));
      return columns;
   }

   private static String xml(TableDataVSAssemblyInfo info) {
      StringWriter buffer = new StringWriter();
      info.writeXML(new PrintWriter(buffer, true));
      return buffer.toString();
   }
}
