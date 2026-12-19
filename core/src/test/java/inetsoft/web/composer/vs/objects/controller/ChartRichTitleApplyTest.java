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
package inetsoft.web.composer.vs.objects.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.ChartKeyLegends;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.test.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.LegendDescriptor;
import inetsoft.uql.viewsheet.graph.LegendsDescriptor;
import inetsoft.uql.viewsheet.graph.VSAestheticRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.MessageException;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendRef;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbolEdits;
import inetsoft.web.graph.model.LegendContainer;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Applying the rich title dialog to a chart of a composer sheet, through the real refresh.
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
class ChartRichTitleApplyTest {
   @BeforeEach
   void setUp() {
      service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
   }

   @Test
   void anAppliedDraftDrawsItsExpressions() throws Exception {
      VSChartModel model =
         apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), false);

      assertNotNull(model.getRichTitle(), "premise: the chart draws a rich title");
      assertEquals("$4.82M", model.getRichTitle().getCells().get(2).getLines().get(0)
                      .getRuns().get(0).getText());
   }

   @Test
   void aSingleExpressionConvertedToPlainDrawsItsValue() throws Exception {
      info().setRichTitle(
         RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("='Total ' + (40 + 2)")));

      VSChartModel model = apply(null, true);

      assertNull(info().getRichTitle());
      assertEquals("='Total ' + (40 + 2)", info().getTitleValue());
      assertEquals("Total 42", model.getTitle());
   }

   @Test
   void aDraftConvertedToPlainFlattensItsEvaluatedText() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Old")));

      apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), true);

      assertNull(info().getRichTitle());
      assertEquals("Revenue · Q3 2026 · $4.82M  +12.4%  vs Q2 · Target $4.50M",
                   info().getTitleValue());
   }

   @Test
   void anAppliedVariableRuleDrawsItsColour() throws Exception {
      RichTitleDraft draft = ruledDraft(variable("limit"));
      box().getVariableTable().put("limit", 9);

      assertNotEquals(RED, firstRunColor(apply(draft, false)), "premise: no match, no red");

      box().getVariableTable().put("limit", 3);

      assertEquals(RED, firstRunColor(apply(draft, false)));
   }

   @Test
   void anAppliedExpressionRuleDrawsItsColour() throws Exception {
      assertEquals(RED, firstRunColor(apply(ruledDraft(expression("1+1")), false)));
      assertNotEquals(RED, firstRunColor(apply(ruledDraft(expression("5+1")), false)),
                      "the threshold is evaluated");
   }

   @Test
   void hideColorLegendHidesOnlyTheColourLegend() throws Exception {
      ChartVSAssemblyInfo info = info();
      ChartDescriptor rt = (ChartDescriptor) info.getChartDescriptor().clone();
      info.setRTChartDescriptor(rt);
      LegendsDescriptor design = info.getChartDescriptor().getLegendsDescriptor();
      LegendsDescriptor runtime = rt.getLegendsDescriptor();
      design.getColorLegendDescriptor().setVisible(true);
      runtime.getColorLegendDescriptor().setVisible(true);
      boolean shapeBefore = design.getShapeLegendDescriptor().isVisible();
      boolean shapeUserBefore = design.getShapeLegendDescriptor().isUserVisible();

      apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), false, true);

      ChartVSAssemblyInfo after = info();
      LegendsDescriptor designAfter = after.getChartDescriptor().getLegendsDescriptor();
      assertFalse(designAfter.getColorLegendDescriptor().isVisible());
      assertTrue(designAfter.getColorLegendDescriptor().isUserVisible());

      // the instance the service stamped, whatever the refresh keeps afterwards
      assertFalse(runtime.getColorLegendDescriptor().isVisible());
      assertTrue(runtime.getColorLegendDescriptor().isUserVisible());

      assertEquals(shapeBefore, designAfter.getShapeLegendDescriptor().isVisible());
      assertEquals(shapeUserBefore, designAfter.getShapeLegendDescriptor().isUserVisible());
   }

   @Test
   void hideColorLegendRebuildsThePlotWithoutTheColourLegend() throws Exception {
      VSChartInfo cinfo = info().getVSChartInfo();
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef((DataRef) cinfo.getYField(0).clone());
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      cinfo.setSizeField(size);
      showColorLegend();
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      // the same title before and after, so its height keeps the plot's size
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      List<String> before = legendTypes(areas());
      assertTrue(before.contains(ChartArea.COLOR_LEGEND), "premise: a colour legend: " + before);
      assertTrue(before.contains(ChartArea.SIZE_LEGEND), "premise: a size legend: " + before);
      VGraphPair plot = box().getVGraphPair(CHART, true, info().getMaxSize());

      apply(draft, false, true);
      List<String> after = legendTypes(areas());

      assertNotSame(plot, box().getVGraphPair(CHART, true, info().getMaxSize()),
                    "the plot is rebuilt");
      assertFalse(after.contains(ChartArea.COLOR_LEGEND), "the colour legend is gone: " + after);
      assertTrue(after.contains(ChartArea.SIZE_LEGEND), "the size legend stays: " + after);
   }

   @Test
   void applyClearsTheCachedGraph() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      // the same title before and after, so its height keeps the plot's size
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      areas();
      VGraphPair plot = box().getVGraphPair(CHART, true, info().getMaxSize());

      apply(draft, false, false);

      assertNotSame(plot, box().getVGraphPair(CHART, true, info().getMaxSize()),
                    "the plot is rebuilt with the applied title");
   }

   @Test
   void afterOkANewlyFailingRunFailsThePlot() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Sales")));
      assertFalse(areas().invalid(), "premise: the plot is drawn and its data cached");

      apply(RichTitleDrafts.fromPlain("=noSuchThing.value"), false);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      // the draw the composer requests after the refresh, as Refresh fails it
      MessageException ex =
         assertThrows(MessageException.class, () -> requestAreas(dispatcher));
      assertTrue(ex.getMessage().contains("noSuchThing"), ex.getMessage());
      assertTrue(reply(dispatcher).invalid(), "the plot shows its failure");
   }

   @Test
   void afterOkAFixedRunDrawsThePlot() throws Exception {
      info().setRichTitle(
         RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("=noSuchThing.value")));
      box().resetDataMap(CHART);
      CommandDispatcher failing = mock(CommandDispatcher.class);
      assertThrows(MessageException.class, () -> requestAreas(failing),
                   "premise: the plot fails");

      apply(RichTitleDrafts.fromPlain("Sales"), false);

      assertFalse(areas().invalid(), "the plot draws right after OK");
   }

   @Test
   void anOkThatFailsNothingKeepsTheCachedData() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      areas();
      Object data = box().getData(CHART, false, DataMap.NORMAL);
      assertNotNull(data, "premise: the chart's data is cached");

      apply(draft, false);

      assertSame(data, box().getData(CHART, false, DataMap.NORMAL));
   }

   @Test
   void convertingToPlainClearsTheCachedGraph() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Sales")));
      areas();
      VGraphPair plot = box().getVGraphPair(CHART, true, info().getMaxSize());

      apply(null, true);

      assertNotSame(plot, box().getVGraphPair(CHART, true, info().getMaxSize()),
                    "the plot is rebuilt with the plain title");
   }

   @Test
   void withoutTheFlagTheColourLegendStays() throws Exception {
      showColorLegend();
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      areas();

      apply(draft, false, false);
      List<String> after = legendTypes(areas());

      assertTrue(after.contains(ChartArea.COLOR_LEGEND), "the colour legend stays: " + after);
   }

   @Test
   void withoutTheFlagTheLegendIsUntouched() throws Exception {
      LegendDescriptor color =
         info().getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor();
      color.setVisible(true);

      apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), false, false);

      color = info().getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor();
      assertTrue(color.isVisible());
      assertFalse(color.isUserVisible());
   }

   @Test
   void toPlainNeverHidesTheLegend() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Old")));
      LegendDescriptor color =
         info().getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor();
      color.setVisible(true);

      apply(null, true, true);

      color = info().getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor();
      assertTrue(color.isVisible());
      assertFalse(color.isUserVisible());
   }

   @Test
   void applyPrunesExactlyTheGoneKeys() throws Exception {
      ViewsheetInfo vinfo = composer.getRuntimeViewsheet().getViewsheet().getViewsheetInfo();
      vinfo.setLocalID("Chart1^_^Run.a", "ta");
      vinfo.setLocalID("Chart1^_^Run.b", "tb");
      vinfo.setLocalID("Chart1^_^Title", "tt");
      vinfo.setLocalID("Chart10^_^Run.b", "other");

      apply(literalDraft("a"), false);

      assertEquals("ta", vinfo.getLocalID("Chart1^_^Run.a"));
      assertNull(vinfo.getLocalID("Chart1^_^Run.b"));
      assertEquals("tt", vinfo.getLocalID("Chart1^_^Title"));
      assertEquals("other", vinfo.getLocalID("Chart10^_^Run.b"));
   }

   @Test
   void convertToPlainRemovesRunKeysAndKeepsTitle() throws Exception {
      ViewsheetInfo vinfo = composer.getRuntimeViewsheet().getViewsheet().getViewsheetInfo();
      info().setRichTitle(RichTitleDrafts.toRichTitle(literalDraft("a", "b")));
      vinfo.setLocalID("Chart1^_^Run.a", "ta");
      vinfo.setLocalID("Chart1^_^Run.b", "tb");
      vinfo.setLocalID("Chart1^_^Title", "tt");

      apply(null, true);

      assertNull(vinfo.getLocalID("Chart1^_^Run.a"));
      assertNull(vinfo.getLocalID("Chart1^_^Run.b"));
      assertEquals("tt", vinfo.getLocalID("Chart1^_^Title"));
   }

   @Test
   void renamingAnAssemblyRewritesTheRichTitleExpressions() throws Exception {
      Viewsheet vs = composer.getRuntimeViewsheet().getViewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.setTextValue("42");
      vs.addAssembly(text);
      TextRun run = new TextRun("r1", "='v=' + Text1.value");
      run.setDriver("=Text1.value");
      run.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
      info().setRichTitle(title);

      assertTrue(vs.renameAssembly("Text1", "Revenue"));

      TextRun after = (TextRun) info().getRichTitle().getRuns().get(0);
      assertEquals("='v=' + Revenue.value", after.getValue().getDValue());
      assertEquals("=Revenue.value", after.getDriver().getDValue());

      VSChartModel model =
         apply(RichTitleDrafts.fromRichTitle(info().getRichTitle()), false);
      assertNotNull(model.getRichTitle(), "premise: the chart draws a rich title");
      assertEquals("v=42", model.getRichTitle().getCells().get(0).getLines().get(0)
                      .getRuns().get(0).getText());
   }

   @Test
   void renamingTheChartMovesItsTextKeys() throws Exception {
      ViewsheetInfo vinfo = composer.getRuntimeViewsheet().getViewsheet().getViewsheetInfo();
      info().setRichTitle(RichTitleDrafts.toRichTitle(literalDraft("a")));
      vinfo.setLocalID("Chart1^_^Title", "tt");
      vinfo.setLocalID("Chart1^_^Run.a", "ta");

      assertTrue(composer.getRuntimeViewsheet().getViewsheet().renameAssembly(CHART, "Chart2"));

      assertEquals("tt", vinfo.getLocalID("Chart2^_^Title"));
      assertEquals("ta", vinfo.getLocalID("Chart2^_^Run.a"));
      assertNull(vinfo.getLocalID("Chart1^_^Title"));
      assertNull(vinfo.getLocalID("Chart1^_^Run.a"));
      ChartVSAssembly chart = (ChartVSAssembly)
         composer.getRuntimeViewsheet().getViewsheet().getAssembly("Chart2");
      assertNotNull(((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).getRichTitle());
   }

   @Test
   void legendEditsReachTheColourLegend() throws Exception {
      showColorLegend();
      ChartVSAssemblyInfo before = info();
      ChartDescriptor rt = before.getRTChartDescriptor();

      apply(keyDraft(), false, false, symbolSize(20));

      assertEquals(20, colorLegend(info().getChartDescriptor()).getSymbolSize());
      assertEquals(20, colorLegend(rt).getSymbolSize());
   }

   @Test
   void okWithoutLegendEditsWritesNoLegend() throws Exception {
      showColorLegend();
      java.io.StringWriter xml = new java.io.StringWriter();
      info().getChartDescriptor().getLegendsDescriptor().writeXML(new java.io.PrintWriter(xml));

      apply(keyDraft(), false, false, null);

      java.io.StringWriter after = new java.io.StringWriter();
      info().getChartDescriptor().getLegendsDescriptor().writeXML(new java.io.PrintWriter(after));
      assertEquals(xml.toString(), after.toString());
   }

   @Test
   void editsAreIgnoredWithoutALegendRun() throws Exception {
      int size = colorLegend(info().getChartDescriptor()).getSymbolSize();

      apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), false, false,
            symbolSize(size == 20 ? 30 : 20));

      assertEquals(size, colorLegend(info().getChartDescriptor()).getSymbolSize());
   }

   @Test
   void toPlainIgnoresLegendEdits() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(keyDraft()));
      int size = colorLegend(info().getChartDescriptor()).getSymbolSize();

      apply(null, true, false, symbolSize(size == 20 ? 30 : 20));

      assertEquals(size, colorLegend(info().getChartDescriptor()).getSymbolSize());
   }

   @Test
   void anUnmarkedChartIgnoresLegendEdits() throws Exception {
      info().setVizMark(null);
      int size = colorLegend(info().getChartDescriptor()).getSymbolSize();

      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(keyDraft());
      event.setLegendSymbols(symbolSize(size == 20 ? 30 : 20));
      service.changeRichTitle(composer.getRuntimeId(), event, null, mock(CommandDispatcher.class));

      assertNull(info().getRichTitle(), "premise: nothing was applied");
      assertEquals(size, colorLegend(info().getChartDescriptor()).getSymbolSize());
   }

   @Test
   void theReplotDrawsTheNewSize() throws Exception {
      showColorLegend();
      RichTitleDraft draft = keyDraft();
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      areas();
      VGraphPair plot = box().getVGraphPair(CHART, true, info().getMaxSize());

      apply(draft, false, false, symbolSize(20));

      VGraphPair rebuilt = box().getVGraphPair(CHART, true, info().getMaxSize());
      assertNotSame(plot, rebuilt, "the plot is rebuilt");
      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(rebuilt.getEGraph());
      assertFalse(sources.isEmpty(), "premise: the key has a legend");
      assertTrue(sources.stream().allMatch(s -> s.frame().getLegendSpec().getSymbolSize() == 20),
                 "every key legend draws size 20");
   }

   @Test
   void legendShapeEditsAreWritten() throws Exception {
      showColorLegend();
      RichTitleDraft draft = keyDraft();
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      areas();
      List<RichTitleLegendRef> refs = ChartKeyLegends
         .of(box().getVGraphPair(CHART, true, info().getMaxSize()).getEGraph()).stream()
         .map(s -> RichTitleLegendRef.of(s.ref())).toList();
      assertFalse(refs.isEmpty(), "premise: the key has a legend");
      ChartDescriptor rt = info().getRTChartDescriptor();
      assertFalse(colorLegend(info().getChartDescriptor()).isSymbolDot(), "premise");
      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(refs);
      edits.setSymbolDot(true);

      apply(draft, false, false, edits);

      assertTrue(colorLegend(info().getChartDescriptor()).isSymbolDot());
      assertTrue(colorLegend(rt).isSymbolDot());
   }

   @Test
   void aHiddenLegendStaysHidden() throws Exception {
      showColorLegend();
      RichTitleDraft draft = keyDraft();
      info().setRichTitle(RichTitleDrafts.toRichTitle(draft));
      apply(draft, false, true, symbolSize(20));

      LegendDescriptor after =
         info().getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor();
      assertFalse(after.isVisible());
      assertTrue(after.isUserVisible());
      assertFalse(after.isMaxModeVisible());
      assertEquals(20, after.getSymbolSize());
      assertFalse(legendTypes(areas()).contains(ChartArea.COLOR_LEGEND));
   }

   private static LegendDescriptor colorLegend(ChartDescriptor desc) {
      return desc.getLegendsDescriptor().getColorLegendDescriptor();
   }

   private static RichTitleLegendSymbolEdits symbolSize(int size) {
      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(List.of());
      edits.setSymbolSize(size);
      return edits;
   }

   // a text and a key on one line
   private static RichTitleDraft keyDraft() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("t", "Sales"));
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      return RichTitleDrafts.fromRichTitle(title);
   }

   private static RichTitleDraft literalDraft(String... ids) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(String id : ids) {
         cell.getRuns().add(new TextRun(id, "Text " + id));
      }

      title.getCells().add(cell);
      return RichTitleDrafts.fromRichTitle(title);
   }

   // a title "Sales" driven by 5, red when Driver > the threshold, as the browser sends it
   private static RichTitleDraft ruledDraft(ObjectNode threshold) throws IOException {
      ObjectNode rule;

      try(InputStream in = ChartRichTitleApplyTest.class.getResourceAsStream(SEEDED_PAIR)) {
         rule = (ObjectNode) MAPPER.readTree(in).get(0);
      }

      rule.put("name", "Hot");
      rule.put("foreground", RED);
      rule.putNull("background");
      ((ObjectNode) rule.get("conditions").get(0))
         .set("values", MAPPER.createArrayNode().add(threshold));
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("Sales"));
      ObjectNode run = (ObjectNode) tree.get("cells").get(0).get("runs").get(0);
      run.put("driver", "5");
      run.set("highlights", MAPPER.createArrayNode().add(rule));
      return MAPPER.treeToValue(tree, RichTitleDraft.class);
   }

   private static ObjectNode variable(String name) {
      return MAPPER.createObjectNode().put("value", "$(" + name + ")").put("type", "VARIABLE");
   }

   private static ObjectNode expression(String script) {
      ObjectNode value = MAPPER.createObjectNode().put("expression", script).put("type", 0);
      ObjectNode node = MAPPER.createObjectNode().put("type", "EXPRESSION");
      node.set("value", value);
      return node;
   }

   private static String firstRunColor(VSChartModel model) {
      assertNotNull(model.getRichTitle(), "premise: the chart draws a rich title");
      return model.getRichTitle().getCells().get(0).getLines().get(0).getRuns().get(0)
         .getColor();
   }

   private ViewsheetSandbox box() {
      return composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   // the colour legend shown in the design and runtime descriptors
   private void showColorLegend() {
      ChartVSAssemblyInfo info = info();
      ChartDescriptor rt = (ChartDescriptor) info.getChartDescriptor().clone();
      info.setRTChartDescriptor(rt);
      info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor().setVisible(true);
      rt.getLegendsDescriptor().getColorLegendDescriptor().setVisible(true);
   }

   // the reply of a chart-areas request
   private SetChartAreasCommand areas() throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      requestAreas(dispatcher);
      SetChartAreasCommand reply = reply(dispatcher);
      assertTrue(reply.completed(), "premise: the reply sends a plotted chart");
      return reply;
   }

   // the chart-areas request the composer sends to draw the chart
   private void requestAreas(CommandDispatcher dispatcher) throws Exception {
      VSChartEvent event = new VSChartEvent();
      event.setChartName(CHART);

      new VSChartAreasService(viewsheetService)
         .refreshChartAreasModel(composer.getRuntimeId(), event, dispatcher, null);
   }

   private static SetChartAreasCommand reply(CommandDispatcher dispatcher) {
      ArgumentCaptor<SetChartAreasCommand> reply =
         ArgumentCaptor.forClass(SetChartAreasCommand.class);
      verify(dispatcher).sendCommand(eq(CHART), reply.capture());
      return reply.getValue();
   }

   private static List<String> legendTypes(SetChartAreasCommand reply) {
      return reply.legends().stream().map(LegendContainer::getAestheticType).toList();
   }

   // the chart model of the refresh the event sent
   private VSChartModel apply(RichTitleDraft draft, boolean toPlain) throws Exception {
      return apply(draft, toPlain, false);
   }

   private VSChartModel apply(RichTitleDraft draft, boolean toPlain, boolean hideColorLegend)
      throws Exception
   {
      return apply(draft, toPlain, hideColorLegend, null);
   }

   private VSChartModel apply(RichTitleDraft draft, boolean toPlain, boolean hideColorLegend,
                              RichTitleLegendSymbolEdits edits)
      throws Exception
   {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(draft);
      event.setToPlain(toPlain);
      event.setHideColorLegend(hideColorLegend);
      event.setLegendSymbols(edits);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      service.changeRichTitle(composer.getRuntimeId(), event, null, dispatcher);

      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(commands.capture());
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(VSChartModel.class::isInstance)
         .map(VSChartModel.class::cast)
         .reduce((a, b) -> b)
         .orElseThrow(() -> new AssertionError("no chart refresh was sent"));
   }

   private ChartVSAssemblyInfo info() {
      ChartVSAssembly chart =
         (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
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
   private static final String RED = "#ff0000";
   private static final String SEEDED_PAIR = "/inetsoft/web/composer/vs/richtitle/seeded-pair.json";
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
