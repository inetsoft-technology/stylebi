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
package inetsoft.report.composition.graph;

import inetsoft.graph.*;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.HRef;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.internal.ICoordinate;
import inetsoft.report.*;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.web.composer.model.vs.HyperlinkModel;
import inetsoft.web.viewsheet.model.PreviewTableCellModel;
import inetsoft.web.viewsheet.model.table.BaseTableCellModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A logical model drill path with the legacy report link type (0) can't be opened, so a chart,
 * table, text or preview cell neither lists it nor marks its value as linked. Web and dashboard
 * drill paths are listed as before. The chart path reaches ConfigurationContext.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegacyReportDrillLinkTest {
   private static final int REPORT_LINK = 0;
   private static final String CATEGORY = "Category";
   private static final String TOTAL = "Sum(Total)";

   @Test
   void axisLabelMenuListsOnlyOpenablePaths() {
      VSDataSet data = dataSet(reportPath(), dashboardPath(), webPath());
      Map<String, Object> param = new HashMap<>();
      param.put(CATEGORY, "Business");

      Hyperlink.Ref[] refs = GraphUtil.getDrillLinks(CATEGORY, param, data, false);

      assertEquals(List.of("Dashboard", "Web"), names(refs));
   }

   @Test
   void axisLabelMenuIsEmptyWhenOnlyReportPaths() {
      VSDataSet data = dataSet(reportPath());
      Map<String, Object> param = new HashMap<>();
      param.put(CATEGORY, "Business");

      Hyperlink.Ref[] refs = GraphUtil.getDrillLinks(CATEGORY, param, data, false);

      assertEquals(List.of(), names(refs));
   }

   @Test
   void dataPointMenuListsOnlyOpenablePaths() {
      VSDataSet data = dataSet(reportPath(), dashboardPath(), webPath());

      assertEquals(List.of("Dashboard", "Web"), names(data.getDrillHyperlinks(0, 0)));
   }

   @Test
   void axisLabelsAreNotUnderlinedWhenOnlyReportPaths() {
      List<VLabel> labels = bottomAxisLabelsAfterProcessHyperlink(reportPath());

      assertFalse(labels.isEmpty());
      labels.forEach((label) -> assertFalse(isUnderlined(label), label.getText()));
   }

   @Test
   void axisLabelsAreUnderlinedWhenADashboardPathRemains() {
      List<VLabel> labels = bottomAxisLabelsAfterProcessHyperlink(reportPath(), dashboardPath());

      assertFalse(labels.isEmpty());
      labels.forEach((label) -> assertTrue(isUnderlined(label), label.getText()));
   }

   @Test
   void tableCellListsOnlyOpenablePaths() {
      DefaultTableLens table = table(reportPath(), dashboardPath(), webPath());
      VSTableLens lens = new VSTableLens(table);

      assertEquals(List.of("Dashboard", "Web"), names(lens.getCellHyperlink(table, 1, 0)));
   }

   @Test
   void textListsOnlyOpenablePaths() {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setXDrillInfo(drill(reportPath(), dashboardPath(), webPath()));
      info.setValue("Business");

      assertEquals(List.of("Dashboard", "Web"), names(info.getHyperlinks()));
   }

   @Test
   void previewCellListsOnlyOpenablePaths() {
      DefaultTableLens table = table(reportPath(), dashboardPath(), webPath());

      PreviewTableCellModel cell = BaseTableCellModel.createPreviewCell(table, 1, 0, false, null);
      HyperlinkModel[] links = cell.getHyperlinks();
      List<String> names = new ArrayList<>();

      for(HyperlinkModel link : links == null ? new HyperlinkModel[0] : links) {
         names.add(link.getName());
      }

      assertEquals(List.of("Dashboard", "Web"), names);
   }

   // the preview table underlines a cell whose hyperlinks aren't null, even an empty array
   @Test
   void previewCellHasNoLinkWhenOnlyReportPaths() {
      DefaultTableLens table = table(reportPath());

      PreviewTableCellModel cell = BaseTableCellModel.createPreviewCell(table, 1, 0, false, null);

      assertNull(cell.getHyperlinks());
   }

   private static DrillPath reportPath() {
      return path("Report", "Examples/Inventory Detail", REPORT_LINK);
   }

   private static DrillPath dashboardPath() {
      return path("Dashboard", "1^128^__NULL__^Examples/Sales Summary^host-org",
                  DrillPath.VIEWSHEET_LINK);
   }

   private static DrillPath webPath() {
      return path("Web", "http://www.example.com/search", DrillPath.WEB_LINK);
   }

   private static DrillPath path(String name, String link, int type) {
      DrillPath path = new DrillPath(name);
      path.setLinkType(type);
      path.setLink(link);
      path.setParameterField("categ", StyleConstants.COLUMN);
      return path;
   }

   private static XDrillInfo drill(DrillPath... paths) {
      XDrillInfo drill = new XDrillInfo();

      for(DrillPath path : paths) {
         drill.addDrillPath(path);
      }

      return drill;
   }

   // the drill info is on the Category column, as a logical model attribute puts it
   private static DefaultTableLens table(DrillPath... paths) {
      DefaultTableLens table = new DefaultTableLens(new Object[][] {
         { CATEGORY, TOTAL },
         { "Business", 30.0 },
         { "Games", 20.0 },
         { "Hardware", 10.0 },
      });
      table.setHeaderRowCount(1);
      XMetaInfo meta = new XMetaInfo();
      meta.setXDrillInfo(drill(paths));
      table.setXMetaInfo(1, 0, meta);
      return table;
   }

   private static VSDataSet dataSet(DrillPath... paths) {
      return new VSDataSet(table(paths), new VSDataRef[] { category(), total() });
   }

   private static VSChartDimensionRef category() {
      return new VSChartDimensionRef(new BaseField(CATEGORY));
   }

   private static VSChartAggregateRef total() {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField("Total"));
      ref.setFormula(AggregateFormula.SUM);
      return ref;
   }

   private static List<VLabel> bottomAxisLabelsAfterProcessHyperlink(DrillPath... paths) {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      info.addXField(category());
      info.addYField(total());
      info.updateChartType(false);

      VSDataSet data = dataSet(paths);
      EGraph egraph = GraphGenerator.getGenerator(
         info, new ChartDescriptor(), null, null, data, new VariableTable(),
         XSourceInfo.NONE, null).createEGraph();
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, 400, 300);

      GraphUtil.processHyperlink(info, vgraph, data);

      Coordinate coord = vgraph.getCoordinate();
      List<VLabel> labels = new ArrayList<>();

      for(Axis axis : coord.getAxesAt(ICoordinate.BOTTOM_AXIS)) {
         if(Arrays.asList(axis.getScale().getFields()).contains(CATEGORY)) {
            labels.addAll(Arrays.asList(axis.getLabels()));
         }
      }

      return labels;
   }

   private static boolean isUnderlined(VLabel label) {
      Font font = label.getFont();
      return font != null && (font.getStyle() & StyleFont.UNDERLINE) != 0;
   }

   private static List<String> names(HRef[] refs) {
      return refs == null ? List.of() : names(Arrays.asList(refs));
   }

   private static List<String> names(List<? extends HRef> refs) {
      List<String> names = new ArrayList<>();

      for(HRef ref : refs) {
         names.add(ref == null ? null : ref.getName());
      }

      return names;
   }
}
