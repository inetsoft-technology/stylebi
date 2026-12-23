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
package inetsoft.web.viewsheet.controller.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.command.LoadTableDataCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.table.BaseTableModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Insets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * What the browser is sent for a table's title: its model, and the rows of a shrunk table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TableRichTitleModelTest {
   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theModelHoldsTheTitleAtTheTablesWidth(RichTitleTable kind) throws Exception {
      add(kind, title());

      BaseTableModel<?> model = model(viewer());

      int lane = info().resolveRichTitle().getLaneHeight();
      assertEquals(info().getRichTitleLaneWidth(400), model.getRichTitle().getWidth());
      assertEquals(lane, model.getTitleFormat().getHeight());
      assertEquals(400, model.getTitleFormat().getWidth());
      assertEquals(FLAT, model.getTitle());
      assertEquals(info().getSpokenTitle(), model.getRichTitleSpoken());
      assertEquals(300, model.getObjectFormat().getHeight(), "the table keeps its size");
      JsonNode json = json(model);
      assertTrue(json.path("richTitle").path("cells").isArray());
      assertEquals(model.getRichTitleSpoken(), json.path("richTitleSpoken").asText());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aTableWithoutAShownRichTitleHasNoTitleKeys(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setTitleValue("Orders");
      int plain = info().getTitleHeight();
      assertPlain("Orders", plain);

      info().setShrinkValue(true);
      assertPlain("Orders", plain);

      info().setRichTitle(title());
      info().setTitleVisibleValue(false);
      assertPlain(FLAT, plain, true);

      info().setTitleVisibleValue(true);
      info().setVizMark(null);
      assertPlain(FLAT, info().getTitleHeightValue());

      info().setRichTitle(null);
      assertPlain("Orders", info().getTitleHeightValue());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void onlyAModernTableTellsOfItsHiddenRichTitle(RichTitleTable kind) throws Exception {
      add(kind, title());
      assertFalse(json(model(viewer())).has("richTitleHidden"), "a shown one is sent itself");

      info().setTitleVisibleValue(false);
      assertTrue(json(model(viewer())).path("richTitleHidden").asBoolean());

      info().setVizMark(null);
      assertFalse(json(model(viewer())).has("richTitleHidden"), "a classic table");

      info().setVizMark(VizMark.MODERN_DARK);
      info().setRichTitle(null);
      assertFalse(json(model(viewer())).has("richTitleHidden"), "a plain title");
   }

   private void assertPlain(String title, int height) throws Exception {
      assertPlain(title, height, false);
   }

   private void assertPlain(String title, int height, boolean hidden) throws Exception {
      JsonNode command = json(load(viewer()));
      assertFalse(command.has("richTitle"));
      assertFalse(command.has("titleHeight"));
      BaseTableModel<?> model = model(viewer());
      JsonNode json = json(model);
      assertFalse(json.has("richTitle"));
      assertFalse(json.has("richTitleSpoken"));
      assertEquals(hidden, json.has("richTitleHidden"));
      assertEquals(title, model.getTitle());
      assertEquals(height, model.getTitleFormat().getHeight());
      assertEquals(400, model.getTitleFormat().getWidth());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aShrunkTableGetsTheTitleOfItsColumnsWithTheRows(RichTitleTable kind) throws Exception {
      add(kind, title());
      info().setShrinkValue(true);
      narrowColumns();
      assertEquals(info().getRichTitleLaneWidth(400), model(viewer()).getRichTitle().getWidth(),
                   "before the rows are known");

      LoadTableDataCommand command = load(viewer());

      Insets padding = info().getPadding();
      assertTrue(padding.left + padding.right > 0, "premise: the card has an inset");
      int card = (int) Math.floor(Math.min(
         Arrays.stream(command.colWidths()).sum() + padding.left + padding.right, 400));
      assertTrue(card < 400, "premise: the table shrinks");
      assertEquals(info().getRichTitleLaneWidth(card), command.richTitle().getWidth());
      assertEquals(info().getTitleHeight(card), command.titleHeight());
      assertTrue(json(command).path("richTitle").path("cells").isArray());

      // a model sent without rows keeps that width
      BaseTableModel<?> model = model(viewer());
      assertEquals(json(command.richTitle()), json(model.getRichTitle()));
      assertEquals((double) command.titleHeight(), model.getTitleFormat().getHeight());
      assertEquals(400, model.getObjectFormat().getWidth(), "the table keeps its size");
      assertEquals(new Dimension(400, 300), info().getPixelSize());
   }

   @Test
   void onlyAViewersShrunkTableNarrowsTheTitle() throws Exception {
      add(RichTitleTable.TABLE, title());
      info().setShrinkValue(true);
      narrowColumns();
      load(viewer());
      int narrow = model(viewer()).getRichTitle().getWidth();

      RuntimeViewsheet composer = spy(viewer());
      doReturn(false).when(composer).isViewer();
      doReturn(false).when(composer).isPreview();
      assertFalse(json(load(composer)).has("richTitle"));
      assertTrue(model(composer).getRichTitle().getWidth() > narrow);

      doReturn(true).when(composer).isPreview();
      assertEquals(narrow, load(composer).richTitle().getWidth());

      info().setMaxSize(new Dimension(900, 600));
      assertFalse(json(load(viewer())).has("richTitle"));
      BaseTableModel<?> enlarged = model(viewer());
      assertEquals(info().getRichTitleLaneWidth(900), enlarged.getRichTitle().getWidth());
      assertEquals(info().getTitleHeight(900), enlarged.getTitleFormat().getHeight());
      info().setMaxSize(null);

      info().setShrinkValue(false);
      assertFalse(json(load(viewer())).has("richTitle"));
      assertEquals(info().getRichTitleLaneWidth(400), model(viewer()).getRichTitle().getWidth());
   }

   @Test
   void aTitleTallerThanTheTableEndsInsideIt() throws Exception {
      add(RichTitleTable.CROSSTAB, title());
      info().setPixelSize(new Dimension(400, 40));
      Insets padding = info().getPadding();

      BaseTableModel<?> model = model(viewer());

      assertEquals(40 - padding.top - padding.bottom, model.getTitleFormat().getHeight());
      assertEquals(40, model.getObjectFormat().getHeight());
      info().setShrinkValue(true);
      assertEquals(40 - padding.top - padding.bottom, load(viewer()).titleHeight());
   }

   private void narrowColumns() {
      for(int i = 0; i < 3; i++) {
         info().setColumnWidthValue(i, 71 + i);
      }
   }

   private BaseTableModel<?> model(RuntimeViewsheet rvs) {
      return (BaseTableModel<?>) modelFactory.createModel(assembly(), rvs);
   }

   private LoadTableDataCommand load(RuntimeViewsheet rvs) throws Exception {
      List<ViewsheetCommand> sent = new ArrayList<>();
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      doAnswer(call -> sent.add(call.getArgument(1)))
         .when(dispatcher).sendCommand(any(), any(ViewsheetCommand.class));
      BaseTableService.loadTableData(rvs, NAME, 0, 0, 100, "http://localhost/", dispatcher);
      return sent.stream().filter(LoadTableDataCommand.class::isInstance)
         .map(LoadTableDataCommand.class::cast).reduce((a, b) -> b).orElseThrow();
   }

   private static JsonNode json(Object value) {
      return new ObjectMapper().valueToTree(value);
   }

   private static RichTitle title() {
      RichTitle title =
         RichTitleTestHost.title(new TextRun("title", "At-Risk Subscriptions"));

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      TitleCell cell = new TitleCell(1, 0);
      cell.getRuns().add(new TextRun("r2", "Second row"));
      title.getCells().add(cell);
      return title;
   }

   private void add(RichTitleTable kind, RichTitle title) {
      kind.add(chart.chart(), NAME, title);
   }

   private TableDataVSAssembly assembly() {
      return (TableDataVSAssembly) chart.vs().getAssembly(NAME);
   }

   private TableDataVSAssemblyInfo info() {
      return assembly().getTableDataVSAssemblyInfo();
   }

   private RuntimeViewsheet viewer() {
      return chart.rvs();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);

   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   @Autowired
   private VSObjectModelFactoryService modelFactory;
   private static final String NAME = "Orders1";
   private static final String FLAT = "At-Risk Subscriptions \u00b7 Second row";
}
