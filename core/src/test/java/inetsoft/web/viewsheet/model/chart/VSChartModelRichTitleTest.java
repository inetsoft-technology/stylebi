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
package inetsoft.web.viewsheet.model.chart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedCell;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedLine;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleResolver;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleCell;
import inetsoft.uql.viewsheet.internal.richtitle.TitleColumn;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRow;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.report.internal.Common;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Feature #83691: the chart model carries the resolved rich title for the browser.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartModelRichTitleTest {
   @Test
   void noRichTitleMeansNoKey() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, false);
      JsonNode json = new ObjectMapper().valueToTree(model(assembly));

      assertFalse(json.has("richTitle"));
   }

   @Test
   void aMarkedChartSendsItsResolvedTitle() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      JsonNode json = new ObjectMapper().valueToTree(model(assembly));
      JsonNode run = json.get("richTitle").get("cells").get(0).get("lines").get(0)
         .get("runs").get(0);

      assertEquals("Revenue", run.get("text").asText());
      assertFalse(run.get("cssFont").asText().isEmpty());
      assertTrue(run.get("color").asText().matches("#[0-9a-f]{6}"));
      assertFalse(run.has("awtFont"));
      assertFalse(run.has("awtColor"));
   }

   @Test
   void anUnmarkedChartSendsOnlyItsOneLineText() throws Exception {
      ChartVSAssembly assembly = assembly(null, true, true);
      VSChartModel model = model(assembly);
      JsonNode json = new ObjectMapper().valueToTree(model);

      assertFalse(json.has("richTitle"));
      assertNull(model.getRichTitle());
      assertEquals(((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo()).getTitle(),
                   model.getTitle());
      assertFalse(model.getTitle().isEmpty());
   }

   @Test
   void aHiddenTitleSendsNoRichTitle() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, false, true);
      VSChartModel model = model(assembly);

      assertNull(model.getRichTitle());
      assertFalse(new ObjectMapper().valueToTree(model).has("richTitle"));
   }

   @Test
   void theModelCarriesTheSpokenSentence() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      String sentence = info.getSpokenTitle();
      assertNotNull(sentence, "premise: the title says something");
      assertFalse(sentence.isEmpty(), "premise: the title says something");

      VSChartModel model = model(assembly);

      assertEquals(sentence, model.getRichTitleSpoken());
      assertEquals(sentence, new ObjectMapper().valueToTree(model).get("richTitleSpoken").asText());

      info.getRichTitle().setAltTextValue("Revenue is up");
      info.setMaxSize(new Dimension(1049, 262));
      VSChartModel max = createModel(assembly);

      assertTrue(max.isMaxMode(), "premise: max mode");
      assertEquals("Revenue is up", max.getRichTitleSpoken());
   }

   @Test
   void aPlainChartModelWritesNoSpokenSentence() throws Exception {
      VSChartModel plain = model(assembly(VizMark.MODERN_LIGHT, true, false));
      VSChartModel unmarked = model(assembly(null, true, true));
      VSChartModel hidden = model(assembly(VizMark.MODERN_LIGHT, false, true));

      for(VSChartModel model : new VSChartModel[] { plain, unmarked, hidden }) {
         assertNull(model.getRichTitleSpoken());
         assertFalse(new ObjectMapper().valueToTree(model).has("richTitleSpoken"));
      }
   }

   @Test
   void theTitleFormatHeightIsTheLaneHeight() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      VSChartModel model = model(assembly);

      assertEquals(info.resolveRichTitle().getLaneHeight(),
                   model.getTitleFormat().getHeight(), 0);
      assertEquals(info.resolveRichTitle().getLaneHeight(),
                   model.getRichTitle().getLaneHeight());
   }

   @Test
   void theTitleIsLaidOutAtTheLayoutSizesLane() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setLayoutSize(new Dimension(320, 240));
      // 3 px left, 2 px right
      VSCompositeFormat fmt = new VSCompositeFormat();
      info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, fmt);
      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.NO_BORDER, StyleConstants.THICK_LINE, StyleConstants.NO_BORDER,
         StyleConstants.MEDIUM_LINE));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));

      VSChartModel model = model(assembly);

      assertEquals(320, model.getObjectFormat().getWidth(), 0, "precondition: the drawn size");
      assertEquals("3px solid #000000", model.getTitleFormat().getBorder().getLeft(),
                   "precondition: the browser draws the left border 3 px wide");
      assertEquals("2px solid #000000", model.getTitleFormat().getBorder().getRight(),
                   "precondition: the browser draws the right border 2 px wide");
      // the object less the chart padding, the title padding and the title border
      assertEquals(320 - 20 - 16 - 5, model.getRichTitle().getWidth());
   }

   @Test
   void theTitleIsLaidOutAtTheMaxSizesLane() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setMaxSize(new Dimension(1049, 262));

      VSChartModel model = createModel(assembly);

      assertEquals(1049, model.getObjectFormat().getWidth(), 0, "precondition: the drawn size");
      assertEquals(1049 - 20 - 16, model.getRichTitle().getWidth());
   }

   @Test
   void aChartAtItsPixelSizeKeepsThePixelLane() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);

      VSChartModel model = createModel(assembly);

      assertEquals(info.resolveRichTitle().getWidth(), model.getRichTitle().getWidth());
      assertEquals(600 - 20 - 16, model.getRichTitle().getWidth());
   }

   @Test
   void theBandIsTheLaneHeightAtTheDrawnWidth() throws Exception {
      ChartVSAssembly assembly = wrapping(600);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setLayoutSize(new Dimension(320, 240));

      VSChartModel model = model(assembly);

      assertEquals(320, model.getObjectFormat().getWidth(), 0, "precondition: the drawn size");
      assertEquals(model.getRichTitle().getLaneHeight(), model.getTitleFormat().getHeight(), 0);
      assertNotEquals(info.getTitleHeight(), model.getTitleFormat().getHeight(), 0,
                      "the band is not the height at the stored pixel width");
   }

   @Test
   void thePlotIsSizedWithTheSameBand() throws Exception {
      ChartVSAssembly assembly = wrapping(600);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setLayoutSize(new Dimension(320, 240));
      VSChartModel model = model(assembly);
      Insets borders = info.getFormat() == null ? null : info.getFormat().getBorders();
      float lines = borders == null ? 0 : Common.getLineWidth(borders.top) +
         Common.getLineWidth(borders.bottom);

      Dimension plot = VSUtil.getContentSize(assembly, null);

      assertEquals((int) (240 - lines - model.getRichTitle().getLaneHeight()), plot.height);
      assertEquals((int) (240 - lines - model.getTitleFormat().getHeight()), plot.height);
   }

   @Test
   void maxModeResizesTheBand() throws Exception {
      ChartVSAssembly assembly = wrapping(300);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      int atPixelSize = info.getTitleHeight();
      info.setMaxSize(new Dimension(1049, 262));

      VSChartModel model = createModel(assembly);

      assertEquals(1049, model.getObjectFormat().getWidth(), 0, "precondition: the drawn size");
      assertEquals(model.getRichTitle().getLaneHeight(), model.getTitleFormat().getHeight(), 0);
      assertTrue(model.getTitleFormat().getHeight() < atPixelSize,
                 "the title no longer wraps in max mode");
      assertEquals(300, model.getTitleFormat().getWidth(), 0, "the width is kept");

      Insets borders = info.getFormat() == null ? null : info.getFormat().getBorders();
      float lines = borders == null ? 0 : Common.getLineWidth(borders.top) +
         Common.getLineWidth(borders.bottom);
      Dimension plot = VSUtil.getContentSize(assembly, info.getMaxSize());
      assertEquals((int) (262 - lines - model.getTitleFormat().getHeight()), plot.height);
   }

   @Test
   void maxModeKeepsEveryRowBesideTheWayBackClearOfTheLead() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setMaxSize(new Dimension(1049, 262));
      info.setMaxModeLead(150);
      int lane = 1049 - 20 - 16;

      VSChartModel model = createModel(assembly);
      ResolvedRichTitle title = model.getRichTitle();

      assertEquals(lane, title.getWidth());
      assertEquals(150, title.getLead());
      assertEquals(150, new ObjectMapper().valueToTree(model).get("richTitle").get("lead").asInt());
      assertTrue(info.getRichTitleInsets().top + cell(title, 1, 1).getY() <
                 RichTitleResolver.LEAD_HEIGHT, "premise: row 2 starts above the way back's bottom");

      for(ResolvedCell cell : title.getCells()) {
         assertTrue(right(cell) <= lane - 150, "every row ends before the lead");
      }

      assertEquals(lane - 150, right(cell(title, 0, 1)), "Q3 2026 ends where the lead starts");
      assertEquals(lane - 150, right(cell(title, 1, 1)), "so does Target $4.50M");
   }

   @Test
   void maxModeKeepsTheWholeWidthForARowBelowTheWayBack() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setMaxSize(new Dimension(1049, 262));
      info.setMaxModeLead(150);
      int lane = 1049 - 20 - 16;
      int row2 = cell(createModel(assembly).getRichTitle(), 1, 1).getY();

      // the title's top padding puts row 2's top at the way back's bottom
      info.setTitlePadding(new Insets(RichTitleResolver.LEAD_HEIGHT - row2, 8, 4, 8),
                           CompositeValue.Type.CSS);
      ResolvedRichTitle below = createModel(assembly).getRichTitle();

      assertEquals(lane, below.getWidth(), "premise: the same lane");
      assertEquals(lane - 150, right(cell(below, 0, 1)), "row 1 keeps the lead");
      assertEquals(lane, right(cell(below, 1, 1)), "Target $4.50M keeps the lane's end");

      // a pixel higher, row 2 keeps the lead too
      info.setTitlePadding(new Insets(RichTitleResolver.LEAD_HEIGHT - row2 - 1, 8, 4, 8),
                           CompositeValue.Type.CSS);
      assertEquals(lane - 150, right(cell(createModel(assembly).getRichTitle(), 1, 1)));
   }

   @Test
   void aTopRowWrappedBesideTheLeadGrowsTheBandAndThePlotFollows() throws Exception {
      ChartVSAssembly assembly = wrapping(300);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setMaxSize(new Dimension(1049, 262));
      double flat = createModel(assembly).getTitleFormat().getHeight();
      info.setMaxModeLead(info.getRichTitleLaneWidth(1049) - 200);

      VSChartModel model = createModel(assembly);

      assertTrue(model.getTitleFormat().getHeight() > flat, "the top row wraps beside the lead");
      assertEquals(model.getRichTitle().getLaneHeight(), model.getTitleFormat().getHeight(), 0);
      assertEquals(info.getMaxModeTitleHeight(), model.getTitleFormat().getHeight(), 0);

      Insets borders = info.getFormat() == null ? null : info.getFormat().getBorders();
      float lines = borders == null ? 0 : Common.getLineWidth(borders.top) +
         Common.getLineWidth(borders.bottom);
      Dimension plot = VSUtil.getContentSize(assembly, info.getMaxSize());
      assertEquals((int) (262 - lines - model.getTitleFormat().getHeight()), plot.height);
   }

   @Test
   void theLeadStaysOutOfEveryOtherPath() throws Exception {
      ChartVSAssembly assembly = wrapping(300);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      Dimension max = new Dimension(1049, 262);
      info.setMaxSize(max);
      int stored = info.getTitleHeight();
      int atWidth = info.getTitleHeight(1049);
      int export = info.getExportTitleHeight();
      int exportAtMax = info.getTitleHeight(1049, true);
      Dimension plot = VSUtil.getContentSize(assembly, null);
      Dimension exportPlot = VSUtil.getContentSize(assembly, max, true);
      Dimension other = VSUtil.getContentSize(assembly, new Dimension(1049, 400));
      String pixelModel = json(model(assembly));

      info.setMaxModeLead(info.getRichTitleLaneWidth(1049) - 200);

      assertNotEquals(atWidth, info.getMaxModeTitleHeight(), "premise: the lead wraps row 1");
      assertEquals(stored, info.getTitleHeight());
      assertEquals(atWidth, info.getTitleHeight(1049));
      assertEquals(export, info.getExportTitleHeight());
      assertEquals(exportAtMax, info.getTitleHeight(1049, true));
      assertEquals(plot, VSUtil.getContentSize(assembly, null));
      assertEquals(exportPlot, VSUtil.getContentSize(assembly, max, true));
      assertEquals(other, VSUtil.getContentSize(assembly, new Dimension(1049, 400)));
      assertEquals(pixelModel, json(model(assembly)), "the chart drawn at its own size");
   }

   @Test
   void outOfMaxModeTheLeadIsIgnored() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      String before = json(createModel(assembly));

      info.setMaxModeLead(150);

      assertEquals(0, info.getMaxModeLead());
      assertEquals(before, json(createModel(assembly)));
      assertFalse(new ObjectMapper().valueToTree(createModel(assembly)).get("richTitle")
                     .has("lead"));

      info.setMaxSize(new Dimension(1049, 262));
      info.setMaxModeLead(0);
      assertFalse(new ObjectMapper().valueToTree(createModel(assembly)).get("richTitle")
                     .has("lead"), "an enlarged chart with no lead writes none");
   }

   @Test
   void withoutARichTitleTheLeadChangesNothing() throws Exception {
      for(ChartVSAssembly assembly : new ChartVSAssembly[] {
         assembly(VizMark.MODERN_LIGHT, true, false), assembly(null, true, true) })
      {
         ChartVSAssemblyInfo info = sized(assembly);
         info.setMaxSize(new Dimension(1049, 262));
         String before = json(createModel(assembly));
         Dimension plot = VSUtil.getContentSize(assembly, info.getMaxSize());

         info.setMaxModeLead(150);

         assertNull(createModel(assembly).getRichTitle());
         assertEquals(info.getTitleHeight(), info.getMaxModeTitleHeight());
         assertEquals(before, json(createModel(assembly)));
         assertEquals(plot, VSUtil.getContentSize(assembly, info.getMaxSize()));
      }
   }

   @Test
   void theLeadTravelsWithTheMaxSize() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setMaxSize(new Dimension(1049, 262));
      info.setMaxModeLead(150);

      ChartVSAssemblyInfo copy = new ChartVSAssemblyInfo();
      copy.parseXML(xml(info));
      assertEquals(new Dimension(1049, 262), copy.getMaxSize());
      assertEquals(150, copy.getMaxModeLead());
      assertEquals(150, ((ChartVSAssemblyInfo) info.clone()).getMaxModeLead());

      info.setMaxSize(null);
      assertFalse(writeXml(info).contains("maxModeLead"), "no max size, no lead");
   }

   private static String writeXml(ChartVSAssemblyInfo info) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      info.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static Element xml(ChartVSAssemblyInfo info) throws Exception {
      return Tool.parseXML(new StringReader(writeXml(info))).getDocumentElement();
   }

   private static String json(VSChartModel model) throws Exception {
      return new ObjectMapper().writeValueAsString(model.getRichTitle()) + "|" +
         model.getTitleFormat().getHeight();
   }

   private static ResolvedCell cell(ResolvedRichTitle title, int row, int col) {
      return title.getCells().stream().filter(c -> c.getRow() == row && c.getCol() == col)
         .findFirst().orElseThrow();
   }

   // the right edge of the cell's widest drawn line, in the content box
   private static int right(ResolvedCell cell) {
      int right = 0;

      for(ResolvedLine line : cell.getLines()) {
         if(!line.getRuns().isEmpty()) {
            right = Math.max(right, cell.getX() + line.getX() + line.getWidth());
         }
      }

      return right;
   }

   private static ChartVSAssembly wrapping(int pixelWidth) throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setPixelSize(new Dimension(pixelWidth, 300));
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      TextRun run = new TextRun("r1", "Revenue by region and quarter for the current fiscal year");
      cell.getRuns().add(run);
      title.getCells().add(cell);
      info.setRichTitle(title);
      return assembly;
   }

   private static ChartVSAssemblyInfo sized(ChartVSAssembly assembly) {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setPixelSize(new Dimension(600, 300));
      info.setPadding(new Insets(0, 10, 0, 10));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      return info;
   }

   private static VSChartModel createModel(ChartVSAssembly assembly) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(box.getViewsheet()).thenReturn(assembly.getViewsheet());
      return new VSChartModel.VSChartModelFactory().createModel(assembly, rvs);
   }

   private static VSChartModel model(ChartVSAssembly assembly) {
      return new VSChartModel(assembly, mock(RuntimeViewsheet.class));
   }

   private static ChartVSAssembly assembly(VizMark mark, boolean titleVisible, boolean rich)
      throws Exception
   {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.setTitleVisible(titleVisible);

      if(rich) {
         RichTitle title = RichTitleFixtures.pattern("A");

         for(var run : title.getRuns()) {
            if("r3".equals(run.getId())) {
               ((TextRun) run).getValue().setRValue("$4.82M");
            }
         }

         info.setRichTitle(title);
      }

      return assembly;
   }
}
