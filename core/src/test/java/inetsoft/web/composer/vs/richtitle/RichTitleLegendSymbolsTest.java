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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.graph.LegendSpec;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.report.composition.graph.ChartKeyLegends;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleLegendSymbolsTest {
   @Test
   void theChartsColourLegendResolves() {
      ChartVSAssemblyInfo info = colourChart();
      LegendsDescriptor legends = design(info);

      List<LegendDescriptor> found = RichTitleLegendSymbols.descriptors(
         info.getVSChartInfo(), legends, List.of(ref(COLOR, "Region", List.of("Total"), false)));

      assertEquals(1, found.size());
      assertSame(legends.getColorLegendDescriptor(), found.get(0));
   }

   @Test
   void eachMeasuresColourLegendResolves() {
      ChartVSAssemblyInfo info = multiStyle();
      VSChartInfo cinfo = info.getVSChartInfo();
      LegendDescriptor total = ((ChartAggregateRef) cinfo.getAggregateRefs()[0])
         .getColorField().getLegendDescriptor();
      LegendDescriptor profit = ((ChartAggregateRef) cinfo.getAggregateRefs()[1])
         .getColorField().getLegendDescriptor();
      assertNotSame(total, profit, "premise: one descriptor per measure");

      List<LegendDescriptor> found = RichTitleLegendSymbols.descriptors(
         cinfo, design(info), List.of(ref(COLOR, "Tier", List.of("Profit"), false),
                                      ref(COLOR, "Region", List.of("Total"), false)));

      assertEquals(2, found.size());
      assertSame(profit, found.get(0));
      assertSame(total, found.get(1));
   }

   @Test
   void aNetworksNodeColourLegendResolves() {
      ChartVSAssemblyInfo info = network();
      RelationVSChartInfo rinfo = (RelationVSChartInfo) info.getVSChartInfo();

      List<LegendDescriptor> found = RichTitleLegendSymbols.descriptors(
         rinfo, design(info), List.of(ref(COLOR, "Dept", List.of(), true)));

      assertEquals(1, found.size());
      assertSame(rinfo.getNodeColorField().getLegendDescriptor(), found.get(0));
   }

   @Test
   void anUnknownRefIsSkipped() {
      ChartVSAssemblyInfo info = network();

      List<LegendDescriptor> found = RichTitleLegendSymbols.descriptors(
         info.getVSChartInfo(), design(info), List.of(ref(COLOR, "Other", List.of(), true)));

      assertEquals(List.of(), found);
   }

   @Test
   void twoRefsOfOneDescriptorGiveItOnce() {
      ChartVSAssemblyInfo info = colourChart();

      List<LegendDescriptor> found = RichTitleLegendSymbols.descriptors(
         info.getVSChartInfo(), design(info),
         List.of(ref(COLOR, "Region", List.of("Total"), false),
                 ref(COLOR, "Region", List.of("Other"), false)));

      assertEquals(1, found.size());
   }

   @Test
   void theModelShowsTheFirstLegendsStoredSize() {
      ChartVSAssemblyInfo info = colourChart();
      design(info).getColorLegendDescriptor().setSymbolSize(15);

      RichTitleLegendSymbolsModel model = RichTitleLegendSymbols.model(
         info, List.of(source(COLOR, "Region", List.of("Total"))));

      assertEquals(15, model.getSymbolSize());
      assertEquals(List.of(ref(COLOR, "Region", List.of("Total"), false)), model.getLegends());

      ChartVSAssemblyInfo network = network();
      assertNull(RichTitleLegendSymbols.model(
         network, List.of(source(COLOR, "Other", List.of()))));
      assertNull(RichTitleLegendSymbols.model(info, List.of()));
   }

   @Test
   void theFirstLegendIsTheKeysFirst() {
      ChartVSAssemblyInfo info = multiStyle();
      VSChartInfo cinfo = info.getVSChartInfo();
      ((ChartAggregateRef) cinfo.getAggregateRefs()[0]).getColorField().getLegendDescriptor()
         .setSymbolSize(10);
      ((ChartAggregateRef) cinfo.getAggregateRefs()[1]).getColorField().getLegendDescriptor()
         .setSymbolSize(20);

      RichTitleLegendSymbolsModel model = RichTitleLegendSymbols.model(
         info, List.of(source(COLOR, "Region", List.of("Total")),
                       source(COLOR, "Tier", List.of("Profit"))));

      assertEquals(10, model.getSymbolSize());
      assertEquals(2, model.getLegends().size());
   }

   @Test
   void theModelReadsTheStoredValueNotTheRuntimeOne() {
      ChartVSAssemblyInfo info = colourChart();
      design(info).getColorLegendDescriptor().setSymbolSize(12);
      ChartDescriptor runtime = (ChartDescriptor) info.getChartDescriptor().clone();
      runtime.getLegendsDescriptor().getColorLegendDescriptor().setSymbolSize(20);
      info.setRTChartDescriptor(runtime);

      RichTitleLegendSymbolsModel model = RichTitleLegendSymbols.model(
         info, List.of(source(COLOR, "Region", List.of("Total"))));

      assertEquals(12, model.getSymbolSize());
   }

   @Test
   void applyWritesTheColourLegendUnderAMergedShape() {
      ChartVSAssemblyInfo info = mergedColourAndShape();
      LegendsDescriptor legends = design(info);

      RichTitleLegendSymbols.apply(info, edits(15, ref(SHAPE, "Region", List.of("Total"), false)));

      assertEquals(15, legends.getShapeLegendDescriptor().getSymbolSize());
      assertEquals(15, legends.getColorLegendDescriptor().getSymbolSize());
   }

   @Test
   void applyWritesANetworksNodeAndEdgeColourLegends() {
      ChartVSAssemblyInfo info = network();
      RelationVSChartInfo rinfo = (RelationVSChartInfo) info.getVSChartInfo();
      LegendDescriptor node = rinfo.getNodeColorField().getLegendDescriptor();
      LegendDescriptor edge = rinfo.getColorField().getLegendDescriptor();
      assertNotSame(node, edge, "premise: two descriptors");

      RichTitleLegendSymbols.apply(info, edits(15, ref(COLOR, "Dept", List.of(), true)));

      assertEquals(15, node.getSymbolSize());
      assertEquals(15, edge.getSymbolSize());
   }

   @Test
   void applyLeavesOtherLegends() {
      ChartVSAssemblyInfo info = colourChart();
      VSChartInfo cinfo = info.getVSChartInfo();
      cinfo.setSizeField(sized("Total"));
      cinfo.setShapeField(aesthetic("Tier", new CategoricalShapeFrameWrapper()));
      LegendsDescriptor legends = design(info);
      legends.getSizeLegendDescriptor().setSymbolSize(30);
      legends.getShapeLegendDescriptor().setSymbolSize(25);

      RichTitleLegendSymbols.apply(info, edits(15, ref(COLOR, "Region", List.of("Total"), false)));

      assertEquals(15, legends.getColorLegendDescriptor().getSymbolSize());
      assertEquals(30, legends.getSizeLegendDescriptor().getSymbolSize());
      assertEquals(25, legends.getShapeLegendDescriptor().getSymbolSize());
   }

   @Test
   void applyChangesOnlyTheSize() {
      ChartVSAssemblyInfo info = colourChart();
      LegendsDescriptor legends = design(info);
      legends.getColorLegendDescriptor().setVisible(false);
      legends.getColorLegendDescriptor().setUserVisible(false);
      legends.getColorLegendDescriptor().setMaxModeVisible(false);
      LegendsDescriptor before = (LegendsDescriptor) legends.clone();
      assertEquals(xml(before), xml(legends), "premise: a clone writes the same XML");
      LegendDescriptor expected = (LegendDescriptor) legends.getColorLegendDescriptor().clone();
      expected.setSymbolSize(15);

      RichTitleLegendSymbols.apply(info, edits(15, ref(COLOR, "Region", List.of("Total"), false)));

      assertEquals(xml(expected), xml(legends.getColorLegendDescriptor()));
      assertFalse(legends.getColorLegendDescriptor().isVisible());
      assertFalse(legends.getColorLegendDescriptor().isUserVisible());
      assertFalse(legends.getColorLegendDescriptor().isMaxModeVisible());
      before.getColorLegendDescriptor().setSymbolSize(15);
      assertEquals(xml(before), xml(legends));
   }

   @Test
   void previewSpecsCopyOnlyEditedLegends() {
      ChartKeyLegends.Source edited = source(COLOR, "Region", List.of("Total"));
      ChartKeyLegends.Source other = source(COLOR, "Tier", List.of("Profit"));
      int editedBefore = edited.frame().getLegendSpec().getSymbolSize();
      int otherBefore = other.frame().getLegendSpec().getSymbolSize();

      Map<VisualFrame, LegendSpec> specs = RichTitleLegendSymbols.previewSpecs(
         List.of(edited, other), edits(40, ref(COLOR, "Region", List.of("Total"), false)));

      assertEquals(1, specs.size());
      LegendSpec copy = specs.get(edited.frame());
      assertNotNull(copy);
      assertNotSame(edited.frame().getLegendSpec(), copy);
      assertEquals(40, copy.getSymbolSize());
      assertNull(specs.get(other.frame()));
      assertEquals(editedBefore, edited.frame().getLegendSpec().getSymbolSize());
      assertEquals(otherBefore, other.frame().getLegendSpec().getSymbolSize());
      assertTrue(RichTitleLegendSymbols.previewSpecs(List.of(edited), null).isEmpty());
      assertTrue(RichTitleLegendSymbols.previewSpecs(List.of(edited), new RichTitleLegendSymbolEdits())
                    .isEmpty());
   }

   @Test
   void applyWritesTheSizeToEveryLegend() {
      ChartVSAssemblyInfo info = mergedColourAndShape();
      ChartDescriptor runtime = (ChartDescriptor) info.getChartDescriptor().clone();
      info.setRTChartDescriptor(runtime);

      RichTitleLegendSymbols.apply(
         info, edits(20, ref(COLOR, "Region", List.of("Total"), false),
                     ref(SHAPE, "Region", List.of("Total"), false)));

      for(ChartDescriptor desc : List.of(info.getChartDescriptor(), runtime)) {
         assertEquals(20, desc.getLegendsDescriptor().getColorLegendDescriptor().getSymbolSize());
         assertEquals(20, desc.getLegendsDescriptor().getShapeLegendDescriptor().getSymbolSize());
      }
   }

   @Test
   void applyWithoutAValueWritesNothing() {
      ChartVSAssemblyInfo info = mergedColourAndShape();
      info.setRTChartDescriptor((ChartDescriptor) info.getChartDescriptor().clone());
      String before = chartXml(info);

      RichTitleLegendSymbolEdits none = new RichTitleLegendSymbolEdits();
      none.setLegends(List.of(ref(COLOR, "Region", List.of("Total"), false)));
      RichTitleLegendSymbols.apply(info, none);
      RichTitleLegendSymbols.apply(info, null);

      assertEquals(before, chartXml(info));
   }

   @Test
   void dotGoesOnlyToLegendsOfferingIt() {
      ChartVSAssemblyInfo info = colourAndSize();
      LegendsDescriptor legends = design(info);
      ChartDescriptor runtime = (ChartDescriptor) info.getChartDescriptor().clone();
      info.setRTChartDescriptor(runtime);
      String sizeBefore = xml(legends.getSizeLegendDescriptor());

      RichTitleLegendSymbols.apply(
         info, shape(null, true, ref(COLOR, "Region", List.of("Total"), false),
                     ref("Size", "Total", List.of("Total"), false)));

      for(ChartDescriptor desc : List.of(info.getChartDescriptor(), runtime)) {
         assertTrue(desc.getLegendsDescriptor().getColorLegendDescriptor().isSymbolDot());
         assertFalse(desc.getLegendsDescriptor().getSizeLegendDescriptor().isSymbolDot());
      }

      assertEquals(sizeBefore, xml(legends.getSizeLegendDescriptor()));
   }

   @Test
   void roundedGoesToLegendsOfferingShape() {
      ChartVSAssemblyInfo info = colourAndSize();
      LegendsDescriptor legends = design(info);
      legends.getColorLegendDescriptor().setSymbolDot(true);
      legends.getColorLegendDescriptor().setSymbolRoundCorners(false);
      legends.getSizeLegendDescriptor().setSymbolRoundCorners(false);
      ChartDescriptor runtime = (ChartDescriptor) info.getChartDescriptor().clone();
      info.setRTChartDescriptor(runtime);
      LegendsDescriptor rt = runtime.getLegendsDescriptor();

      RichTitleLegendSymbols.apply(
         info, shape(true, false, ref(COLOR, "Region", List.of("Total"), false),
                     ref("Size", "Total", List.of("Total"), false)));

      for(LegendsDescriptor set : List.of(legends, rt)) {
         assertTrue(set.getColorLegendDescriptor().isSymbolRoundCorners());
         assertFalse(set.getColorLegendDescriptor().isSymbolDot());
         assertTrue(set.getSizeLegendDescriptor().isSymbolRoundCorners());
         assertFalse(set.getSizeLegendDescriptor().isSymbolDot());
      }
   }

   @Test
   void squareGoesToLegendsOfferingShape() {
      ChartVSAssemblyInfo info = colourAndSize();
      LegendsDescriptor legends = design(info);
      legends.getColorLegendDescriptor().setSymbolRoundCorners(true);
      legends.getSizeLegendDescriptor().setSymbolRoundCorners(true);
      legends.getColorLegendDescriptor().setSymbolDot(true);
      ChartDescriptor runtime = (ChartDescriptor) info.getChartDescriptor().clone();
      info.setRTChartDescriptor(runtime);

      RichTitleLegendSymbols.apply(
         info, shape(false, false, ref(COLOR, "Region", List.of("Total"), false),
                     ref("Size", "Total", List.of("Total"), false)));

      for(LegendsDescriptor set : List.of(legends, runtime.getLegendsDescriptor())) {
         assertFalse(set.getColorLegendDescriptor().isSymbolRoundCorners());
         assertFalse(set.getColorLegendDescriptor().isSymbolDot());
         assertFalse(set.getSizeLegendDescriptor().isSymbolRoundCorners());
      }
   }

   @Test
   void aMergedColourLegendTakesTheSizeButNotAShapeItsRefDoesNotOffer() {
      ChartVSAssemblyInfo info = mergedColourAndShape();
      info.setVizMark(VizMark.MODERN_LIGHT);
      LegendsDescriptor legends = design(info);
      legends.getColorLegendDescriptor().setSymbolRoundCorners(false);
      legends.getShapeLegendDescriptor().setSymbolRoundCorners(false);
      RichTitleLegendSymbolEdits edits = shape(true, true, ref(SHAPE, "Region", List.of("Total"), false));
      edits.setSymbolSize(20);

      RichTitleLegendSymbols.apply(info, edits);

      assertEquals(20, legends.getColorLegendDescriptor().getSymbolSize());
      assertFalse(legends.getColorLegendDescriptor().isSymbolRoundCorners());
      assertFalse(legends.getColorLegendDescriptor().isSymbolDot());
      assertFalse(legends.getShapeLegendDescriptor().isSymbolRoundCorners());
      assertFalse(legends.getShapeLegendDescriptor().isSymbolDot());
   }

   @Test
   void theModelOffersShapeAndDot() {
      ChartVSAssemblyInfo info = colourAndSize();
      LegendsDescriptor legends = design(info);
      legends.getSizeLegendDescriptor().setSymbolRoundCorners(true);
      legends.getColorLegendDescriptor().setSymbolDot(true);
      List<ChartKeyLegends.Source> sources = List.of(
         source("Size", "Total", List.of("Total")), source(COLOR, "Region", List.of("Total")));

      RichTitleLegendSymbolsModel both = RichTitleLegendSymbols.model(info, sources);
      assertTrue(both.isShapeVisible());
      assertTrue(both.isDotVisible());
      assertTrue(both.isSymbolRoundCorners(), "the first legend offering Shape is the size one");
      assertFalse(both.isSymbolDot());

      RichTitleLegendSymbolsModel size = RichTitleLegendSymbols.model(
         info, List.of(source("Size", "Total", List.of("Total"))));
      assertTrue(size.isShapeVisible());
      assertFalse(size.isDotVisible());

      legends.getColorLegendDescriptor().setSymbolRoundCorners(false);

      RichTitleLegendSymbolsModel colour = RichTitleLegendSymbols.model(
         info, List.of(source(COLOR, "Region", List.of("Total"))));
      assertTrue(colour.isSymbolDot());
      assertFalse(colour.isSymbolRoundCorners());
   }

   @Test
   void aClassicChartOffersNoShape() {
      ChartVSAssemblyInfo info = colourAndSize();
      info.setVizMark(null);
      design(info).getColorLegendDescriptor().setSymbolDot(true);
      List<ChartKeyLegends.Source> sources = List.of(source(COLOR, "Region", List.of("Total")));

      RichTitleLegendSymbolsModel model = RichTitleLegendSymbols.model(info, sources);
      assertFalse(model.isShapeVisible());
      assertFalse(model.isDotVisible());
      assertFalse(model.isSymbolDot());

      info.setRTChartDescriptor((ChartDescriptor) info.getChartDescriptor().clone());
      design(info).getColorLegendDescriptor().setSymbolRoundCorners(false);
      String before = chartXml(info);
      RichTitleLegendSymbols.apply(
         info, shape(true, false, ref(COLOR, "Region", List.of("Total"), false)));
      assertEquals(before, chartXml(info));
   }

   @Test
   void previewSpecsApplyShapeWhereOffered() {
      ChartKeyLegends.Source colour = source(COLOR, "Region", List.of("Total"));
      ChartKeyLegends.Source size = source("Size", "Total", List.of("Total"));
      RichTitleLegendSymbolEdits edits = shape(false, true,
         ref(COLOR, "Region", List.of("Total"), false), ref("Size", "Total", List.of("Total"), false));
      VizContext modern = VizContext.of(VizMark.MODERN_LIGHT);

      Map<VisualFrame, LegendSpec> specs =
         RichTitleLegendSymbols.previewSpecs(List.of(colour, size), edits, modern);

      assertTrue(specs.get(colour.frame()).isSymbolDot());
      assertFalse(specs.get(size.frame()).isSymbolDot());
      assertFalse(colour.frame().getLegendSpec().isSymbolDot());

      Map<VisualFrame, LegendSpec> classic = RichTitleLegendSymbols.previewSpecs(
         List.of(colour), edits, VizContext.of((VizMark) null));
      assertFalse(classic.get(colour.frame()).isSymbolDot());
   }

   @Test
   void previewSpecsRoundWhereOffered() {
      ChartKeyLegends.Source colour = source(COLOR, "Region", List.of("Total"));
      ChartKeyLegends.Source size = source("Size", "Total", List.of("Total"));
      colour.frame().getLegendSpec().setSymbolRoundCorners(false);
      size.frame().getLegendSpec().setSymbolRoundCorners(false);
      RichTitleLegendSymbolEdits edits = shape(true, null,
         ref(COLOR, "Region", List.of("Total"), false), ref("Size", "Total", List.of("Total"), false));

      Map<VisualFrame, LegendSpec> specs = RichTitleLegendSymbols.previewSpecs(
         List.of(colour, size), edits, VizContext.of(VizMark.MODERN_LIGHT));

      assertTrue(specs.get(colour.frame()).isSymbolRoundCorners());
      assertTrue(specs.get(size.frame()).isSymbolRoundCorners());
      assertFalse(colour.frame().getLegendSpec().isSymbolRoundCorners());

      Map<VisualFrame, LegendSpec> classic = RichTitleLegendSymbols.previewSpecs(
         List.of(colour), edits, VizContext.of((VizMark) null));
      assertFalse(classic.get(colour.frame()).isSymbolRoundCorners());
   }

   @Test
   void applyClampsTheSize() {
      ChartVSAssemblyInfo info = colourChart();

      RichTitleLegendSymbols.apply(info, edits(99, ref(COLOR, "Region", List.of("Total"), false)));

      assertEquals(50, design(info).getColorLegendDescriptor().getSymbolSize());
   }

   private static final String COLOR = "Color";
   private static final String SHAPE = "Shape";

   private static LegendsDescriptor design(ChartVSAssemblyInfo info) {
      return info.getChartDescriptor().getLegendsDescriptor();
   }

   private static RichTitleLegendRef ref(String type, String field, List<String> targets,
                                         boolean node)
   {
      return RichTitleLegendRef.of(new ChartKeyLegends.Ref(type, field, targets, node, true));
   }

   private static ChartKeyLegends.Source source(String type, String field, List<String> targets) {
      return new ChartKeyLegends.Source(
         new CategoricalColorFrame(field),
         new ChartKeyLegends.Ref(type, field, targets, "Other".equals(field), true));
   }

   private static RichTitleLegendSymbolEdits edits(int size, RichTitleLegendRef... refs) {
      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(List.of(refs));
      edits.setSymbolSize(size);
      return edits;
   }

   private static RichTitleLegendSymbolEdits shape(Boolean round, Boolean dot,
                                                   RichTitleLegendRef... refs)
   {
      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(List.of(refs));
      edits.setSymbolRoundCorners(round);
      edits.setSymbolDot(dot);
      return edits;
   }

   // a modern chart coloured by Region and sized by Total
   private static ChartVSAssemblyInfo colourAndSize() {
      ChartVSAssemblyInfo info = colourChart();
      info.getVSChartInfo().setSizeField(sized("Total"));
      info.setVizMark(VizMark.MODERN_LIGHT);
      return info;
   }

   private static ChartVSAssemblyInfo info(VSChartInfo cinfo) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(new ChartDescriptor());
      return info;
   }

   private static VSChartInfo plain() {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(GraphTypes.CHART_POINT);
      cinfo.setRTChartType(GraphTypes.CHART_POINT);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(measure("Total"));
      return cinfo;
   }

   private static ChartVSAssemblyInfo colourChart() {
      VSChartInfo cinfo = plain();
      cinfo.setColorField(aesthetic("Region", new CategoricalColorFrameWrapper()));
      return info(cinfo);
   }

   private static ChartVSAssemblyInfo mergedColourAndShape() {
      VSChartInfo cinfo = plain();
      cinfo.setColorField(aesthetic("Region", new CategoricalColorFrameWrapper()));
      cinfo.setShapeField(aesthetic("Region", new CategoricalShapeFrameWrapper()));
      return info(cinfo);
   }

   // Total coloured by Region and Profit coloured by Tier
   private static ChartVSAssemblyInfo multiStyle() {
      VSChartAggregateRef total = measure("Total");
      total.setColorField(aesthetic("Region", new CategoricalColorFrameWrapper()));
      VSChartAggregateRef profit = measure("Profit");
      profit.setColorField(aesthetic("Tier", new CategoricalColorFrameWrapper()));
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(true);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(total);
      cinfo.addYField(profit);
      return info(cinfo);
   }

   // node and edge colour on one field
   private static ChartVSAssemblyInfo network() {
      RelationVSChartInfo rinfo = new RelationVSChartInfo();
      rinfo.setNodeColorField(aesthetic("Dept", new CategoricalColorFrameWrapper()));
      rinfo.setColorField(aesthetic("Dept", new CategoricalColorFrameWrapper()));
      return info(rinfo);
   }

   private static VSAestheticRef aesthetic(String field, VisualFrameWrapper wrapper) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setALLDataRef(new VSChartDimensionRef(new BaseField(field)));
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   private static VSAestheticRef sized(String field) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setALLDataRef(measure(field));
      ref.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      return ref;
   }

   private static VSChartAggregateRef measure(String field) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(field));
      return ref;
   }

   private static String xml(LegendsDescriptor legends) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      legends.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static String xml(LegendDescriptor legend) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      legend.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static String chartXml(ChartVSAssemblyInfo info) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      info.getVSChartInfo().writeXML(writer);
      info.getChartDescriptor().writeXML(writer);
      info.getRTChartDescriptor().writeXML(writer);
      writer.flush();
      return out.toString();
   }
}
