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
package inetsoft.report.composition;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbolEdits;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Undo and redo bring a rich title, its series colour, the hidden colour legend and its text
 * IDs back together.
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
class ChartRichTitleCheckpointTest {
   @BeforeEach
   void setUp() {
      service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      ChartVSAssemblyInfo info = info(CHART);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor().setVisible(true);
   }

   @Test
   void undoRestoresTitleSeriesLegendAndKeys() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      checkpoint(rvs);
      String measure = info(CHART).getVSChartInfo().getYField(0).getFullName();
      SeriesKey series = SeriesKey.measure(measure);
      RichTitleDraft first = draft(series, "a");
      keys(rvs).setLocalID(KEY_A, "ta");
      apply(CHART, first, true);
      checkpoint(rvs);
      assertEquals("ta", keys(rvs).getLocalID(KEY_A), "premise: the first state keeps its key");

      apply(CHART, draft(null, "b"), false);
      colorLegend(info(CHART)).setVisible(true);
      checkpoint(rvs);
      assertNull(keys(rvs).getLocalID(KEY_A), "premise: the apply pruned the key");
      assertTrue(colorLegend(info(CHART)).isVisible(), "premise: the legend is shown again");

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      ChartVSAssemblyInfo info = info(CHART);
      assertEquals(RichTitleDrafts.toRichTitle(first), info.getRichTitle());
      assertEquals(RunColor.series(series), info.getRichTitle().getRuns().get(0).getForeground());
      assertFalse(colorLegend(info).isVisible());
      assertEquals("ta", keys(rvs).getLocalID(KEY_A));

      assertTrue(rvs.redo(new ChangedAssemblyList()));
      info = info(CHART);
      assertEquals("b", info.getRichTitle().getRuns().get(0).getId());
      assertNull(info.getRichTitle().getRuns().get(0).getForeground());
      assertTrue(colorLegend(info).isVisible());
      assertNull(keys(rvs).getLocalID(KEY_A));
   }

   @Test
   void undoAfterRenameAndApplyRestoresEachStep() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      keys(rvs).setLocalID(KEY_A, "ta");
      checkpoint(rvs);

      assertTrue(rvs.getViewsheet().renameAssembly(CHART, "Chart2"));
      checkpoint(rvs);
      assertEquals("ta", keys(rvs).getLocalID("Chart2^_^Run.a"));

      apply("Chart2", draft(null, "b"), false);
      checkpoint(rvs);
      assertNull(keys(rvs).getLocalID("Chart2^_^Run.a"), "premise: the apply pruned the key");

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals("ta", keys(rvs).getLocalID("Chart2^_^Run.a"));

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals("ta", keys(rvs).getLocalID(KEY_A));
      assertNull(keys(rvs).getLocalID("Chart2^_^Run.a"));
   }

   @Test
   void undoRestoresTheLegendSymbolSize() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      int old = colorLegend(info(CHART)).getSymbolSize();
      assertNotEquals(20, old, "premise: the size changes");
      checkpoint(rvs);

      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(java.util.List.of());
      edits.setSymbolSize(20);
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(keyDraft());
      event.setLegendSymbols(edits);
      service.changeRichTitle(composer.getRuntimeId(), event, null, mock(CommandDispatcher.class));
      checkpoint(rvs);
      assertEquals(20, colorLegend(info(CHART)).getSymbolSize(), "premise: the apply wrote it");

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals(old, colorLegend(info(CHART)).getSymbolSize());

      assertTrue(rvs.redo(new ChangedAssemblyList()));
      assertEquals(20, colorLegend(info(CHART)).getSymbolSize());
   }

   @Test
   void undoRestoresTheLegendShape() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      java.util.List<inetsoft.web.composer.vs.richtitle.RichTitleLegendRef> refs =
         inetsoft.report.composition.graph.ChartKeyLegends.of(
            rvs.getViewsheetSandbox().orElseThrow().getVGraphPair(CHART, true, info(CHART).getMaxSize())
               .getEGraph()).stream()
            .map(s -> inetsoft.web.composer.vs.richtitle.RichTitleLegendRef.of(s.ref())).toList();
      assertFalse(refs.isEmpty(), "premise: the chart has a legend");
      assertFalse(colorLegend(info(CHART)).isSymbolDot(), "premise: the shape changes");
      checkpoint(rvs);

      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(refs);
      edits.setSymbolDot(true);
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(keyDraft());
      event.setLegendSymbols(edits);
      service.changeRichTitle(composer.getRuntimeId(), event, null, mock(CommandDispatcher.class));
      checkpoint(rvs);
      assertTrue(colorLegend(info(CHART)).isSymbolDot(), "premise: the apply wrote it");

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertFalse(colorLegend(info(CHART)).isSymbolDot());

      assertTrue(rvs.redo(new ChangedAssemblyList()));
      assertTrue(colorLegend(info(CHART)).isSymbolDot());
   }

   private static RichTitleDraft keyDraft() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("a", "Text a"));
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      return RichTitleDrafts.fromRichTitle(title);
   }

   private static RichTitleDraft draft(SeriesKey series, String id) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun(id, "Text " + id);

      if(series != null) {
         run.setForeground(RunColor.series(series));
      }

      cell.getRuns().add(run);
      title.getCells().add(cell);
      return RichTitleDrafts.fromRichTitle(title);
   }

   private void apply(String name, RichTitleDraft draft, boolean hideColorLegend)
      throws Exception
   {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(name);
      event.setDraft(draft);
      event.setHideColorLegend(hideColorLegend);
      service.changeRichTitle(composer.getRuntimeId(), event, null,
                              mock(CommandDispatcher.class));
   }

   private static void checkpoint(RuntimeViewsheet rvs) {
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
   }

   private static ViewsheetInfo keys(RuntimeViewsheet rvs) {
      return rvs.getViewsheet().getViewsheetInfo();
   }

   private static inetsoft.uql.viewsheet.graph.LegendDescriptor colorLegend(
      ChartVSAssemblyInfo info)
   {
      return info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor();
   }

   private ChartVSAssemblyInfo info(String name) {
      Viewsheet vs = composer.getRuntimeViewsheet().getViewsheet();
      return (ChartVSAssemblyInfo) ((ChartVSAssembly) vs.getAssembly(name)).getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   private ComposerObjectService service;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String KEY_A = "Chart1^_^Run.a";
}
