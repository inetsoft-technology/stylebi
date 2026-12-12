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
package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.element.GraphElement;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.wiz.model.ApplyWarning;
import inetsoft.web.wiz.model.ChartColorsRequest;
import inetsoft.web.wiz.model.CreateViewsheetResult;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83880: set_chart_colors (WizAutoBindingService.setChartColors) on a chart whose colour slot is a
 * dimension was silently ignored once the chart had rendered. Three independent mechanisms overrode the
 * frame the service installs; each case below renders FIRST, calls the real service, then renders again
 * and asserts the rendered colours (the real EGraph colour frame), so it fails on a service that only
 * mutates the design frame.
 *
 *  M1 Viewsheet.sharedFrames caches the first render's frame and swaps it back in.
 *  M2 the first render writes every assigned colour into the design frame's static map, which getColor
 *     prefers over a colour list.
 *  M3 viewsheet-level pins (Viewsheet.dimensionColors) are re-imposed over the frame while useGlobal.
 *
 * Only the collaborators that are not under test are mocked: WizVsService.fetchAssemblyData renders the
 * target chart (as the real one does), duplicatePrimaryAssembly clones it, persistViewsheet captures the
 * viewsheet. The data has the two values NAMED and UNNAMED in column "type".
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("slow")
@Tag("integration")
class WizAutoBindingServiceSetChartColorsRenderTest {
   private static final Color RED = new Color(255, 0, 0);
   private static final Color GREEN = new Color(0, 255, 0);
   private static final Color BLUE = new Color(0, 0, 255);
   private static final Color CYAN = new Color(0, 255, 255);
   private static final String COLUMN = "type";

   @BeforeEach
   void setUp() throws Exception {
      box = vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      vs = box.getViewsheet();
      vs.clearSharedFrames();
      vs.setDimensionColors(COLUMN, new HashMap<>());
      persisted = null;

      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet(anyString(), any())).thenReturn(vsResource.getRuntimeViewsheet());
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      WizVsService wizVsService = mock(WizVsService.class);
      when(wizVsService.fetchAssemblyData(anyString(), anyString(), any()))
         .thenAnswer(inv -> {
            render((ChartVSAssembly) vs.getAssembly(inv.<String>getArgument(1)));
            return new CreateViewsheetResult();
         });
      when(wizVsService.duplicatePrimaryAssembly(any(), any())).thenAnswer(inv -> {
         ChartVSAssembly source = (ChartVSAssembly) inv.getArgument(1);
         ChartVSAssembly dup = (ChartVSAssembly) source.clone();
         dup.getVSAssemblyInfo().setName(source.getName() + "_copy");
         source.setPrimary(false);
         vs.addAssembly(dup);
         dup.setPrimary(true);
         return dup;
      });
      when(wizVsService.persistViewsheet(any(), anyString(), any())).thenAnswer(inv -> {
         persisted = inv.getArgument(0);
         return inv.getArgument(1);
      });
      service = new WizAutoBindingService(
         viewsheetService, null, null, null, null, wizVsService, securityEngine, null);
   }

   // ---------------------------------------------------------------- the three mechanisms, no pins

   @Test
   void categoryColorsChangeTheRenderedColourOfARenderedChart() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      Color[] before = render(chart);

      service.setChartColors(request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);

      Color[] after = render(chart);
      assertEquals(before[0], after[0], "a value that was not named keeps its colour");
      assertEquals(RED, after[1]);
      assertEquals(RED, design(chart)[1], "the design frame keeps the colour too");
      assertEquals(RED, render(chart)[1], "and it is stable on the next render");
   }

   @Test
   void colorListChangesTheRenderedColoursOfARenderedChart() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      service.setChartColors(
         request("A", null, List.of("#ff0000", "#00ff00", "#0000ff"), null), null);

      Color[] after = render(chart);
      assertEquals(RED, after[0]);
      assertEquals(GREEN, after[1]);
   }

   @Test
   void paletteNameChangesTheRenderedColoursOfARenderedChart() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      Color[] before = render(chart);

      service.setChartColors(request("A", "Pastel", null, null), null);

      Color[] after = render(chart);
      assertNotEquals(before[0], after[0]);
      assertNotEquals(before[1], after[1]);
      assertEquals(new Color(170, 175, 255), after[0]);
      assertEquals(new Color(164, 231, 134), after[1]);
   }

   @Test
   void paletteThenCategoryColorsAppliesTheNamedValueOnTopOfThePalette() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      service.setChartColors(request("A", "Pastel", null, Map.of("UNNAMED", "#ff0000")), null);

      Color[] after = render(chart);
      assertEquals(new Color(170, 175, 255), after[0]);
      assertEquals(RED, after[1]);
   }

   @Test
   void listThenCategoryColorsAppliesTheNamedValueOnTopOfTheList() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      service.setChartColors(request("A", null, List.of("#ff0000", "#00ff00", "#0000ff"),
                                     Map.of("NAMED", "#00ffff")), null);

      Color[] after = render(chart);
      assertEquals(CYAN, after[0]);
      assertEquals(GREEN, after[1], "the other value follows the list");
   }

   @Test
   void categoryColorsMergeIntoEarlierColoursInsteadOfReplacingThem() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      service.setChartColors(request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);
      service.setChartColors(request("A", null, null, Map.of("NAMED", "#0000ff")), null);

      Color[] after = render(chart);
      assertEquals(BLUE, after[0]);
      assertEquals(RED, after[1], "the earlier categoryColors call is kept");
   }

   @Test
   void aLaterPaletteReplacesEarlierPerValueColours() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      service.setChartColors(request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);
      service.setChartColors(request("A", "Pastel", null, null), null);

      assertEquals(new Color(164, 231, 134), render(chart)[1]);
   }

   @Test
   void chartThatNeverRenderedAlsoWorks() throws Exception {
      ChartVSAssembly chart = newChart("A", true);

      service.setChartColors(request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);

      assertEquals(RED, render(chart)[1]);
   }

   @Test
   void sharingFlagsOfAnUnsharedFrameSurviveAPaletteAndAList() throws Exception {
      ChartVSAssembly chart = newChart("A", false);
      render(chart);

      service.setChartColors(request("A", "Pastel", null, null), null);
      assertFalse(frame(chart).isShareColors(), "a palette clone must not flip shareColors back to true");

      service.setChartColors(request("A", null, List.of("#ff0000", "#00ff00"), null), null);
      assertFalse(frame(chart).isShareColors());
      assertEquals(GREEN, render(chart)[1]);
   }

   // ---------------------------------------------------------------- viewsheet-level pins (M3)

   @Test
   void categoryColorsOverrideAPinnedValueByUpdatingThePin() throws Exception {
      pin(Map.of("UNNAMED", BLUE));
      ChartVSAssembly chart = newChart("A", true);
      assertEquals(BLUE, render(chart)[1], "control: the pin is what a rendered chart shows");

      CreateViewsheetResult result = service.setChartColors(
         request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);

      assertEquals(RED, render(chart)[1]);
      assertEquals(RED, vs.getDimensionColors(COLUMN).get("UNNAMED"), "the pin itself was updated");
      assertWarning(result, "categoryColors", "UNNAMED");
   }

   @Test
   void categoryColorsOnAnUnpinnedValueLeaveThePinsAlone() throws Exception {
      pin(Map.of("NAMED", BLUE));
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      service.setChartColors(request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);

      Color[] after = render(chart);
      assertEquals(BLUE, after[0], "the pinned value keeps its pin");
      assertEquals(RED, after[1]);
      assertEquals(Map.of("NAMED", BLUE), vs.getDimensionColors(COLUMN), "no pin was written");
   }

   @Test
   void colorListKeepsAPinnedValueAndSaysSo() throws Exception {
      pin(Map.of("UNNAMED", BLUE));
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      CreateViewsheetResult result = service.setChartColors(
         request("A", null, List.of("#ff0000", "#00ff00", "#0000ff"), null), null);

      Color[] after = render(chart);
      assertEquals(RED, after[0], "the unpinned value follows the list");
      assertEquals(BLUE, after[1], "the pinned value keeps its pin");
      assertWarning(result, "colorList", "UNNAMED");
      assertEquals(Map.of("UNNAMED", BLUE), vs.getDimensionColors(COLUMN), "pins are not rewritten");
   }

   @Test
   void paletteKeepsAPinnedValueAndSaysSo() throws Exception {
      pin(Map.of("UNNAMED", BLUE));
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      CreateViewsheetResult result = service.setChartColors(request("A", "Pastel", null, null), null);

      Color[] after = render(chart);
      assertEquals(new Color(170, 175, 255), after[0]);
      assertEquals(BLUE, after[1]);
      assertWarning(result, "paletteName", "UNNAMED");
   }

   @Test
   void paletteWithCategoryColorsOnAPinnedValueDoesNotWarnAboutThatValue() throws Exception {
      pin(Map.of("UNNAMED", BLUE));
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      CreateViewsheetResult result = service.setChartColors(
         request("A", "Pastel", null, Map.of("UNNAMED", "#ff0000")), null);

      assertEquals(RED, render(chart)[1]);
      assertNoWarning(result, "paletteName");
   }

   // ---------------------------------------------------------------- copy=true

   @Test
   void copyLeavesTheOriginalChartAndItsDesignFrameUntouched() throws Exception {
      ChartVSAssembly original = newChart("A", true);
      Color[] originalBefore = render(original);
      Color[] originalDesignBefore = design(original);

      ChartColorsRequest request = request("A", null, null, Map.of("UNNAMED", "#ff0000"));
      request.setCopy(true);
      CreateViewsheetResult result = service.setChartColors(request, null);

      ChartVSAssembly copy = (ChartVSAssembly) vs.getAssembly(result.getAssemblyName());
      assertNotSame(original, copy);
      assertEquals(RED, render(copy)[1], "the copy has the requested colour");
      assertFalse(frame(copy).isShareColors(), "the copy must not share colours with the original");

      // Whichever chart renders first after the clear becomes the column's shared frame: render the
      // original after the copy, as a reopen or the next fetch would.
      Color[] originalAfter = render(original);
      assertArrayEquals(originalBefore, originalAfter, "the original still renders its old colours");
      assertArrayEquals(originalDesignBefore, design(original), "and its design frame is unchanged");
      assertEquals(RED, render(copy)[1], "the copy stays red when it re-renders");
   }

   @Test
   void copyWithAConflictingPinDoesNotWritePinsAndLeavesTheOriginalOnThePin() throws Exception {
      pin(Map.of("UNNAMED", BLUE));
      ChartVSAssembly original = newChart("A", true);
      assertEquals(BLUE, render(original)[1]);

      ChartColorsRequest request = request("A", null, null, Map.of("UNNAMED", "#ff0000"));
      request.setCopy(true);
      CreateViewsheetResult result = service.setChartColors(request, null);

      ChartVSAssembly copy = (ChartVSAssembly) vs.getAssembly(result.getAssemblyName());
      assertEquals(RED, render(copy)[1], "the copy shows the requested colour");
      assertEquals(Map.of("UNNAMED", BLUE), vs.getDimensionColors(COLUMN), "no viewsheet pin was written");
      assertEquals(BLUE, render(original)[1], "the original still shows the pin");
      assertEquals(BLUE, design(original)[1]);
      assertWarning(result, "categoryColors", "UNNAMED");
   }

   @Test
   void copyWithAPaletteLeavesTheOriginalUntouched() throws Exception {
      ChartVSAssembly original = newChart("A", true);
      Color[] originalBefore = render(original);

      ChartColorsRequest request = request("A", "Pastel", null, null);
      request.setCopy(true);
      CreateViewsheetResult result = service.setChartColors(request, null);

      ChartVSAssembly copy = (ChartVSAssembly) vs.getAssembly(result.getAssemblyName());
      assertEquals(new Color(164, 231, 134), render(copy)[1]);
      assertFalse(frame(copy).isShareColors());
      assertArrayEquals(originalBefore, render(original));
   }

   // ---------------------------------------------------------------- in place, other charts

   @Test
   void inPlaceChangeIsReportedForAnotherChartOnTheSameColumn() throws Exception {
      ChartVSAssembly a = newChart("A", true);
      ChartVSAssembly b = newChart("B", true);
      render(a);
      render(b);

      CreateViewsheetResult result = service.setChartColors(
         request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);

      assertWarning(result, "sharedColors", "B");
      assertEquals(RED, render(a)[1]);
   }

   // ---------------------------------------------------------------- unknown key

   @Test
   void aCategoryKeyThatMatchesNoValueIsReportedNotSilent() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      CreateViewsheetResult result = service.setChartColors(
         request("A", null, null, Map.of("unnamed", "#ff0000", "NAMED", "#0000ff")), null);

      assertWarning(result, "categoryColors", "'unnamed'");
      assertEquals(BLUE, render(chart)[0], "the valid key still applied");
      assertTrue(result.getWarnings().stream().noneMatch(w -> w.getReason().contains("'NAMED' match")),
         "the valid key is not reported");
   }

   @Test
   void validKeysProduceNoUnknownKeyWarning() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      CreateViewsheetResult result = service.setChartColors(
         request("A", null, null, Map.of("UNNAMED", "#ff0000")), null);

      assertNoWarning(result, "categoryColors");
   }

   // ---------------------------------------------------------------- persist and reload

   @Test
   void persistedViewsheetReloadsWithTheNewColours() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      ChartColorsRequest request = request("A", null, null, Map.of("UNNAMED", "#ff0000"));
      request.setViewsheetIdentifier("1^128^__NULL__^EmbeddedVS1");
      service.setChartColors(request, null);

      assertSame(vs, persisted, "the mutated viewsheet is what gets persisted");
      Viewsheet reloaded = roundTrip(persisted);
      ChartVSAssembly reChart = (ChartVSAssembly) reloaded.getAssembly("A");
      CategoricalColorFrame frame =
         (CategoricalColorFrame) reChart.getVSChartInfo().getColorField().getVisualFrame();
      assertEquals(RED, frame.getColor("UNNAMED"));
   }

   @Test
   void persistedPinsReloadWhenAPinWasUpdated() throws Exception {
      pin(Map.of("UNNAMED", BLUE));
      ChartVSAssembly chart = newChart("A", true);
      render(chart);

      ChartColorsRequest request = request("A", null, null, Map.of("UNNAMED", "#ff0000"));
      request.setViewsheetIdentifier("1^128^__NULL__^EmbeddedVS1");
      service.setChartColors(request, null);

      Viewsheet reloaded = roundTrip(persisted);
      assertEquals(RED, reloaded.getDimensionColors(COLUMN).get("UNNAMED"));
   }

   // ---------------------------------------------------------------- controls

   @Test
   void controlNoColourFieldStillTakesStaticColor() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      chart.getVSChartInfo().setColorField(null);
      render(chart);

      service.setChartColors(request("A", null, null, null, "#ff0000"), null);

      VSChartAggregateRef agg = (VSChartAggregateRef) chart.getVSChartInfo().getYFields()[0];
      StaticColorFrame frame = assertInstanceOf(StaticColorFrame.class, agg.getColorFrame());
      assertEquals(RED, frame.getColor());
   }

   @Test
   void controlMeasureOnColourStillTakesAGradient() throws Exception {
      ChartVSAssembly chart = newChart("A", true);
      VSAestheticRef color = new VSAestheticRef();
      VSChartAggregateRef measure = new VSChartAggregateRef();
      measure.setColumnValue("wind");
      measure.setFormulaValue("Sum");
      color.setDataRef(measure);
      color.setVisualFrame(new BluesColorFrame());
      chart.getVSChartInfo().setColorField(color);

      service.setChartColors(request("A", "Reds", null, null), null);

      assertInstanceOf(RedsColorFrame.class, chart.getVSChartInfo().getColorField().getVisualFrame());
   }

   // ---------------------------------------------------------------- helpers

   private ChartVSAssembly newChart(String name, boolean shareColors) {
      SourceInfo source = (SourceInfo) ((TableVSAssembly) vs.getAssembly("TableView1"))
         .getSourceInfo().clone();
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo(source);
      VSChartInfo info = chart.getVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, COLUMN)));
      dim.setGroupColumnValue(COLUMN);
      info.addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      VSChartDimensionRef colorDim = new VSChartDimensionRef();
      colorDim.setGroupColumnValue(COLUMN);
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(colorDim);
      CategoricalColorFrame frame = new CategoricalColorFrame();
      frame.setShareColors(shareColors);
      color.setVisualFrame(frame);
      info.setColorField(color);
      vs.addAssembly(chart);
      chart.setPrimary(true);
      return chart;
   }

   /** Renders the chart from scratch and returns the colours of NAMED and UNNAMED. */
   private Color[] render(ChartVSAssembly chart) throws Exception {
      String name = chart.getAbsoluteName();
      box.clearGraph(name);
      box.resetDataMap(name);
      VGraphPair pair = box.getVGraphPair(name, true, null);
      GraphElement element = pair.getEGraph().getElement(0);
      ColorFrame frame = element.getColorFrame();
      return new Color[] { (Color) frame.getColor("NAMED"), (Color) frame.getColor("UNNAMED") };
   }

   private CategoricalColorFrame frame(ChartVSAssembly chart) {
      return (CategoricalColorFrame) chart.getVSChartInfo().getColorField().getVisualFrame();
   }

   private Color[] design(ChartVSAssembly chart) {
      CategoricalColorFrame frame = frame(chart);
      return new Color[] { (Color) frame.getColor("NAMED"), (Color) frame.getColor("UNNAMED") };
   }

   private void pin(Map<String, Color> pins) {
      vs.setDimensionColors(COLUMN, new HashMap<>(pins));
   }

   private static ChartColorsRequest request(String assembly, String palette, List<String> list,
                                             Map<String, String> categories)
   {
      return request(assembly, palette, list, categories, null);
   }

   private static ChartColorsRequest request(String assembly, String palette, List<String> list,
                                             Map<String, String> categories, String staticColor)
   {
      ChartColorsRequest request = new ChartColorsRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName(assembly);
      request.setPaletteName(palette);
      request.setColorList(list);
      request.setCategoryColors(categories);
      request.setStaticColor(staticColor);
      return request;
   }

   private static void assertWarning(CreateViewsheetResult result, String option, String reasonPart) {
      List<ApplyWarning> warnings = result.getWarnings();
      assertNotNull(warnings, "expected a '" + option + "' warning, got none");
      assertTrue(warnings.stream().anyMatch(
            w -> option.equals(w.getOption()) && w.getReason().contains(reasonPart)),
         "expected a '" + option + "' warning containing " + reasonPart + ", got " + describe(warnings));
   }

   private static void assertNoWarning(CreateViewsheetResult result, String option) {
      List<ApplyWarning> warnings = result.getWarnings();
      assertTrue(warnings == null || warnings.stream().noneMatch(w -> option.equals(w.getOption())),
         "unexpected '" + option + "' warning: " + describe(warnings));
   }

   private static String describe(List<ApplyWarning> warnings) {
      StringBuilder sb = new StringBuilder();

      for(ApplyWarning w : warnings == null ? List.<ApplyWarning>of() : warnings) {
         sb.append('[').append(w.getOption()).append(": ").append(w.getReason()).append("] ");
      }

      return sb.toString();
   }

   private static Viewsheet roundTrip(Viewsheet source) throws Exception {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      source.writeXML(writer);
      writer.flush();
      Document doc = Tool.parseXML(new StringReader(out.toString()));
      Viewsheet reloaded = new Viewsheet();
      reloaded.parseXML(doc.getDocumentElement());
      return reloaded;
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());
   private WizAutoBindingService service;
   private ViewsheetSandbox box;
   private Viewsheet vs;
   private Viewsheet persisted;
}
