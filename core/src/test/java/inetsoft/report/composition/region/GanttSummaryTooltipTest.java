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
package inetsoft.report.composition.region;

import inetsoft.analytic.composition.event.ChartVSSelectionUtil;
import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.GraphVO;
import inetsoft.graph.visual.VOText;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.graph.model.ChartModel;
import inetsoft.web.graph.model.ChartRegion;
import inetsoft.web.graph.model.RegionMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tooltip of a Gantt summary bar reads "Summary of N tasks", the group's names, the span,
 * the baseline span and the progress, and a summary region selects by the group's own dimension
 * values, as it has no task row of its own.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttSummaryTooltipTest {
   // batik is not on the core test classpath, and text painting asks it about the graphics
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void summaryTooltipHasCountSpanAndProgress() {
      // A001 rolls up TC1 (Jan 9 - Jan 19, 100%) and TC2 (Jan 22 - Jan 29, 50%)
      Plot expanded = plot(2);
      String start = value(tip(expanded, expanded.bar("A001", "TC1")), START_LABEL);
      String end = value(tip(expanded, expanded.bar("A001", "TC2")), END_LABEL);
      String bstart = value(tip(expanded, expanded.bar("A001", "TC1")), "Baseline")
         .split(" to ")[0];
      String bend = value(tip(expanded, expanded.bar("A001", "TC2")), "Baseline")
         .split(" to ")[1];
      assertFalse(start.isEmpty(), "premise: the bar tooltip prints the Start");

      Plot plot = plot(1);
      String tip = tip(plot, plot.bar("A001", null));
      List<String> lines = lines(tip);

      assertEquals("Summary of 2 tasks", lines.get(0), tip);
      assertEquals("Site 01", value(tip, "Site"), tip);
      assertEquals("A001", value(tip, "Area"), tip);
      assertEquals(start + " - " + end, value(tip, START_LABEL + " - " + END_LABEL), tip);
      assertEquals(bstart + " to " + bend, value(tip, "Baseline"), tip);
      // (100% * 10 days + 50% * 7 days) / 17 days
      assertEquals("79.4%", value(tip, "Progress"), tip);
      assertFalse(tip.contains("TC"), "no child's name: " + tip);
   }

   @Test
   void summaryTooltipOmitsProgressWhenNull() {
      // A047's one task has no Progress (its other row is a milestone only)
      Plot plot = plot(1);
      String tip = tip(plot, plot.bar("A047", null));

      assertEquals("Summary of 1 task", lines(tip).get(0), tip);
      assertEquals("A047", value(tip, "Area"), tip);
      assertNull(value(tip, "Progress"), tip);
      assertFalse(tip.contains("Progress"), tip);
   }

   @Test
   void summaryTooltipOmitsBaselineWhenAbsent() {
      // A012's task has a Progress of 20% and no baseline
      Plot plot = plot(1);
      String tip = tip(plot, plot.bar("A012", null));

      assertEquals("A012", value(tip, "Area"), tip);
      assertEquals("20%", value(tip, "Progress"), tip);
      assertFalse(tip.contains("Baseline"), tip);
   }

   @Test
   void aNormalBarTooltipIsUnchanged() {
      Plot plot = plot(2);
      Bar bar = plot.bar("A001", "TC1");
      String tip = tip(plot, bar);

      assertFalse(((IntervalGeometry) bar.vo.getGeometry()).isSummary(), "premise: a task bar");
      assertFalse(tip.contains("Summary of"), tip);
      assertEquals("TC1", value(tip, "TC"), tip);
      assertEquals("A001", value(tip, "Area"), tip);
      assertNotNull(value(tip, START_LABEL), tip);
      assertNotNull(value(tip, END_LABEL), tip);
      assertNull(value(tip, START_LABEL + " - " + END_LABEL), tip);
      assertEquals("100%", value(tip, "Progress"), tip);
   }

   @Test
   void aSummaryRegionSelectsByGroupValues() {
      Plot plot = plot(1);
      Regions regions = regions(plot);
      int idx = regions.firstSummary();
      ChartRegion region = regions.regions.get(idx);
      String tip = regions.strings.get(region.tipIdx());

      assertTrue(region.rowIdx() < 0, "premise: a summary bar has no task row");
      assertNotNull(region.parentVals(), "the region carries the group's values");

      // as the client joins an axis label with its parent values
      List<String> vals = regions.values(region.parentVals());
      StringBuilder selected = new StringBuilder();

      for(int i = 0; i < vals.size(); i += 2) {
         selected.append(i == 0 ? "" : "^AND^").append(vals.get(i)).append("^VALUE:")
            .append(vals.get(i + 1));
      }

      VSSelection selection = ChartVSSelectionUtil.getVSSelection(
         selected.toString(), plot.lens, null, plot.data, false, plot.info, false, null,
         false, false, false);

      assertEquals(1, selection.getPointCount(), selected.toString());
      VSPoint point = selection.getPoint(0);
      Map<String, String> names = new HashMap<>();

      for(int i = 0; i < point.getValueCount(); i++) {
         VSFieldValue value = point.getValue(i);
         names.put(value.getFieldName(), value.getFieldValue().getValue());
      }

      assertEquals(Set.of("Site", "Area"), names.keySet(), "only the group dims: " + point);
      // the group the bar's own tooltip names
      assertEquals(value(tip, "Site"), names.get("Site"), tip);
      assertEquals(value(tip, "Area"), names.get("Area"), tip);
      assertTrue(GROUPS.contains(List.of(names.get("Site"), names.get("Area"))), names.toString());
   }

   @Test
   void collapsedRegionsBuildWithoutATaskRow() {
      for(int level = 0; level <= 1; level++) {
         Plot plot = plot(level);
         Regions regions = regions(plot);
         int summaries = 0;

         for(int i = 0; i < regions.areas.length; i++) {
            if(!(regions.areas[i] instanceof InteractiveArea area) || !isSummary(area)) {
               continue;
            }

            ChartRegion region = regions.regions.get(i);
            String tip = regions.strings.get(region.tipIdx());

            assertTrue(region.rowIdx() < 0, "no task row at level " + level);
            assertTrue(lines(tip).get(0).startsWith("Summary of "), "level " + level + ": " + tip);
            assertNull(region.hyperlinks(), "a summary has no task to link to");
            assertNotNull(region.parentVals(), "level " + level);
            summaries++;
         }

         // the bars, and the count label of each
         assertEquals(level == 0 ? 4 : 10, summaries, "level " + level);
      }
   }

   @Test
   void eachSummaryBarHasItsOwnRow() {
      for(int level = 0; level <= 1; level++) {
         Plot plot = plot(level);
         Regions regions = regions(plot);
         // the row of each bar, by its group (Site, Area at level 1)
         Map<Integer, List<String>> bars = new HashMap<>();
         List<String> labelGroups = new ArrayList<>();

         for(int i = 0; i < regions.areas.length; i++) {
            if(!(regions.areas[i] instanceof InteractiveArea area) || !isSummary(area)) {
               continue;
            }

            ChartRegion region = regions.regions.get(i);
            String tip = regions.strings.get(region.tipIdx());
            List<String> vals = regions.values(region.parentVals());
            List<String> group = level == 0 ? List.of(vals.get(1))
               : List.of(vals.get(1), vals.get(3));
            // the tooltip and the group values name the same group
            assertEquals(value(tip, "Site"), vals.get(1), tip);

            if(level == 1) {
               assertEquals(value(tip, "Area"), vals.get(3), tip);
            }

            if(area.getVisualizable() instanceof VOText) {
               labelGroups.add(region.rowIdx() + " " + group);
               continue;
            }

            int row = ((ElementVO) area.getVisualizable()).getRowIndex();
            assertTrue(row < 0, "no task row: " + row);
            assertEquals(row, region.rowIdx(), "the region has the bar's row");
            assertNull(bars.put(row, group), "level " + level + ": row " + row +
                       " is shared by " + group + " and " + bars.get(row));
         }

         assertEquals(level == 0 ? 2 : 5, bars.size(), "a row per summary bar, level " + level);

         // each count label has its own bar's row
         for(String label : labelGroups) {
            int row = Integer.parseInt(label.substring(0, label.indexOf(' ')));
            assertEquals(String.valueOf(bars.get(row)), label.substring(label.indexOf(' ') + 1),
                         "label " + label + " pairs with its bar, level " + level);
         }
      }
   }

   @Test
   void aOneTaskSummaryTooltipIsSingular() {
      Plot plot = plot(1);

      assertEquals("Summary of 1 task", lines(tip(plot, plot.bar("A047", null))).get(0));
      assertEquals("Summary of 2 tasks", lines(tip(plot, plot.bar("A001", null))).get(0));
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final VSChartAggregateRef START_REF = agg("Start", "Min");
   private static final VSChartAggregateRef END_REF = agg("End", "Max");
   private static final VSChartAggregateRef MILESTONE_REF = agg("Due", "Max");
   private static final VSChartAggregateRef PROGRESS_REF = agg("Progress", "Sum");
   private static final VSChartAggregateRef BASELINE_START_REF = agg("BStart", "Min");
   private static final VSChartAggregateRef BASELINE_END_REF = agg("BEnd", "Max");
   private static final String START_LABEL = "Min(Start)";
   private static final String END_LABEL = "Max(End)";
   private static final String COLON = ChartToolTip.COLON;
   // the Site and Area of each group
   private static final Set<List<String>> GROUPS = Set.of(
      List.of("Site 01", "A001"), List.of("Site 01", "A012"), List.of("Site 01", "A047"),
      List.of("Site 02", "A024"), List.of("Site 02", "A064"));

   /**
    * Site > Area > TC, as GanttSummaryChartTest: 7 task rows over 5 areas and 2 sites, plus a
    * milestone-only row (A047 TC2).
    */
   private static Object[][] rows() {
      return new Object[][] {
         { "Site 01", "A001", "TC1", day(0, 9), day(0, 19), day(0, 9), 1.0, day(0, 8), day(0, 18) },
         { "Site 01", "A001", "TC2", day(0, 22), day(0, 29), day(0, 29), 0.5, day(0, 20), day(0, 30) },
         { "Site 01", "A012", "TC1", day(0, 14), day(0, 23), null, 0.2, null, null },
         { "Site 01", "A047", "TC1", day(1, 9), day(1, 21), null, null, null, null },
         { "Site 01", "A047", "TC2", day(1, 13), day(1, 13), day(1, 13), null, null, null },
         { "Site 02", "A024", "TC1", day(0, 4), day(0, 12), null, 0.0, null, null },
         { "Site 02", "A024", "TC2", day(0, 16), day(0, 22), null, 0.0, null, null },
         { "Site 02", "A064", "TC1", day(0, 30), day(1, 10), day(1, 5), 0.3, null, null },
      };
   }

   private record Plot(VSChartInfo info, VSDataSet lens, DataSet data, VGraph vgraph,
                       EGraph egraph)
   {
      // the bar of an area, and of a task of it when tc is not null
      Bar bar(String area, String tc) {
         Bar bar = find(vgraph, area, tc);
         assertNotNull(bar, "no bar for " + area + " " + tc);
         return bar;
      }

      private static Bar find(VGraph vgraph, String area, String tc) {
         DataSet data = vgraph.getCoordinate().getDataSet();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof GraphVO gvo) {
               Bar bar = find(gvo.getVGraph(), area, tc);

               if(bar != null) {
                  return bar;
               }
            }
            else if(vgraph.getVisual(i) instanceof BarVO vo &&
               vo.getGeometry() instanceof IntervalGeometry &&
               area.equals(data.getData("Area", vo.getSubRowIndex())) &&
               (tc == null || tc.equals(data.getData("TC", vo.getSubRowIndex()))))
            {
               return new Bar(vo, vgraph);
            }
         }

         return null;
      }
   }

   /**
    * A drawn bar and the graph (the facet cell) it is drawn in.
    */
   private record Bar(ElementVO vo, VGraph graph) {
   }

   private static Plot plot(int level) {
      VSChartDimensionRef site = dim("Site");
      VSChartDimensionRef area = dim("Area");
      VSChartDimensionRef tc = dim("TC");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(site);
      gantt.addYField(area);
      gantt.addYField(tc);
      gantt.setRTYFields(new ChartRef[] { site, area, tc });
      gantt.setStartField(START_REF);
      gantt.setEndField(END_REF);
      gantt.setMilestoneField(MILESTONE_REF);
      gantt.setProgressField(PROGRESS_REF);
      gantt.setBaselineStartField(BASELINE_START_REF);
      gantt.setBaselineEndField(BASELINE_END_REF);
      gantt.setRTStartField(START_REF);
      gantt.setRTEndField(END_REF);
      gantt.setRTMilestoneField(MILESTONE_REF);
      gantt.setRTProgressField(PROGRESS_REF);
      gantt.setRTBaselineStartField(BASELINE_START_REF);
      gantt.setRTBaselineEndField(BASELINE_END_REF);

      VSDataRef[] refs = { site, area, tc, START_REF, END_REF, MILESTONE_REF, PROGRESS_REF,
                           BASELINE_START_REF, BASELINE_END_REF };
      Object[][] body = rows();
      DefaultTableLens table = new DefaultTableLens(body.length + 1, refs.length);

      for(int c = 0; c < refs.length; c++) {
         table.setObject(0, c, GraphUtil.getName(refs[c]));
      }

      for(int r = 0; r < body.length; r++) {
         for(int c = 0; c < refs.length; c++) {
            table.setObject(r + 1, c, body[r][c]);
         }
      }

      table.setHeaderRowCount(1);
      VSDataSet lens = new VSDataSet(table, refs);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setGanttDeepestLevel(level);

      Dimension size = new Dimension(880, 640);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, lens, new VariableTable(),
                                                       null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      return new Plot(gantt, lens, gen.getData(), vgraph, graph);
   }

   // the tooltip of a bar, read as the plot area reads it from the bar's facet cell
   private static String tip(Plot plot, Bar bar) {
      IndexedSet<String> palette = new IndexedSet<>();
      PlotArea area = new PlotArea(plot.vgraph, plot.vgraph, plot.egraph,
                                   new Rectangle2D.Double(0, 0, 880, 640),
                                   new AffineTransform(), palette, plot.info, false, "chart");
      return area.getToolTip(bar.vo, -1, bar.graph, false, null).getTooltip(palette);
   }

   // the value of the line labeled name, or null if there is none
   private static String value(String tip, String name) {
      for(String line : lines(tip)) {
         if(line.startsWith(name + COLON)) {
            return line.substring(name.length() + COLON.length());
         }
      }

      return null;
   }

   // the lines of a card (a div per line) or of a plain tooltip
   private static List<String> lines(String tip) {
      List<String> lines = new ArrayList<>();

      for(String line : tip.split("</div>|" + ChartToolTip.ENTER)) {
         line = line.replaceAll("<[^>]*>", "").trim();

         if(!line.isEmpty()) {
            lines.add(line);
         }
      }

      return lines;
   }

   private record Regions(DefaultArea[] areas, List<ChartRegion> regions, List<String> strings) {
      int firstSummary() {
         for(int i = 0; i < areas.length; i++) {
            if(areas[i] instanceof VisualObjectArea area && isSummary(area)) {
               return i;
            }
         }

         return fail("no summary bar");
      }

      List<String> values(List<Integer> idxs) {
         return idxs.stream().map(strings::get).toList();
      }
   }

   // a summary bar, or the count label of one
   private static boolean isSummary(InteractiveArea area) {
      Object vo = area.getVisualizable();

      if(vo instanceof VOText text) {
         return text.getGraphElement() instanceof IntervalElement elem && elem.isSummary();
      }

      return vo instanceof ElementVO evo && evo.getGeometry() instanceof IntervalGeometry g &&
         g.isSummary();
   }

   // the plot regions the client gets, with the string dictionary they index
   private static Regions regions(Plot plot) {
      ChartArea chartArea = new ChartArea(plot.vgraph, plot.egraph, plot.data, null, plot.info,
                                          true);
      PlotArea plotArea = chartArea.getPlotArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      ArrayList<String> strings = new ArrayList<>();
      ArrayList<RegionMeta> metas = new ArrayList<>();
      Mockito.when(model.getStringDictionary()).thenReturn(strings);
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(metas);
      GraphBuilder builder = new GraphBuilder(null, plot.info, chartArea, new ChartDescriptor(),
                                              model);
      List<ChartRegion> regions = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                                   plotArea);
      DefaultArea[] areas = plotArea.getAllAreas();

      assertEquals(areas.length, regions.size(), "premise: a region per area");
      return new Regions(areas, regions, strings);
   }

   private static Date day(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month, day);
      return cal.getTime();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
