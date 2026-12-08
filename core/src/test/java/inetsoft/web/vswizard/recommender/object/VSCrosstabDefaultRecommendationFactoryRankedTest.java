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
package inetsoft.web.vswizard.recommender.object;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.uql.viewsheet.VSCrosstabInfo;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import inetsoft.web.vswizard.model.VSWizardData;
import inetsoft.web.vswizard.model.recommender.VSCrosstabRecommendation;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import inetsoft.web.vswizard.recommender.ChartRecommenderUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A crosstab top-N on a row header ranks within the outer row headers, so a ranked dimension
 * must be on the rows inside the other dimensions to rank per group (e.g. top 3 products per
 * category) instead of across the whole crosstab.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSCrosstabDefaultRecommendationFactoryRankedTest {
   @Test
   void rankedDimensionGoesInsideGroupOnRows() {
      List<VSDimensionRef> rows = new ArrayList<>();
      List<VSDimensionRef> cols = new ArrayList<>();

      VSCrosstabDefaultRecommendationFactory.addNoHierarchyCol(
         rows, cols, List.of(dimension("PRODUCT"), dimension("CATEGORY")),
         new ArrayList<>(), new VSTemporaryInfo(), true, entries(true));

      assertEquals(List.of("CATEGORY", "PRODUCT"), names(rows));
      assertEquals(List.of(), names(cols));
   }

   @Test
   void unrankedDimensionsKeepRowColumnSplit() {
      List<VSDimensionRef> rows = new ArrayList<>();
      List<VSDimensionRef> cols = new ArrayList<>();

      VSCrosstabDefaultRecommendationFactory.addNoHierarchyCol(
         rows, cols, List.of(dimension("CATEGORY"), dimension("PRODUCT")),
         new ArrayList<>(), new VSTemporaryInfo(), true, entries(false));

      assertEquals(List.of("PRODUCT"), names(rows), "lower cardinality first, on rows");
      assertEquals(List.of("CATEGORY"), names(cols));
   }

   @Test
   void rankedDimensionGoesInsideDateOnRows() {
      List<VSDimensionRef> rows = new ArrayList<>();
      List<VSDimensionRef> cols = new ArrayList<>();
      VSChartDimensionRef date = dimension("ORDER_DATE");
      date.setDataType(XSchema.DATE);

      VSCrosstabDefaultRecommendationFactory.addNoHierarchyCol(
         rows, cols, List.of(dimension("PRODUCT"), date),
         new ArrayList<>(), new VSTemporaryInfo(), true, entries(true));

      assertEquals(List.of("ORDER_DATE", "PRODUCT"), names(rows));
      assertEquals(List.of(), names(cols));
   }

   @Test
   void unrankedDateDimensionLayoutUnchanged() {
      List<VSDimensionRef> rows = new ArrayList<>();
      List<VSDimensionRef> cols = new ArrayList<>();
      VSChartDimensionRef date = dimension("ORDER_DATE");
      date.setDataType(XSchema.DATE);

      VSCrosstabDefaultRecommendationFactory.addNoHierarchyCol(
         rows, cols, List.of(dimension("PRODUCT"), date),
         new ArrayList<>(), new VSTemporaryInfo(), true, entries(false));

      assertEquals(List.of("ORDER_DATE"), names(rows));
      assertEquals(List.of("PRODUCT"), names(cols));
   }

   @Test
   void secondRankedDimensionRanksWithinFirst() {
      List<VSDimensionRef> rows = new ArrayList<>();
      List<VSDimensionRef> cols = new ArrayList<>();
      List<AssetEntry> entries = entries(true);
      // CATEGORY ranked too: top 5 of 8 categories, then top 3 products within each
      entries.get(0).setProperty("topN", "5");
      entries.get(0).setProperty(ChartRecommenderUtil.UNCAPPED_CARDINALITY, "8");
      entries.get(0).setProperty("cardinality", "5");

      VSCrosstabDefaultRecommendationFactory.addNoHierarchyCol(
         rows, cols, List.of(dimension("CATEGORY"), dimension("PRODUCT")),
         new ArrayList<>(), new VSTemporaryInfo(), true, entries);

      assertEquals(List.of("PRODUCT", "CATEGORY"), names(rows),
         "both ranked: same axis, ordered by capped cardinality like a chart");
      assertEquals(List.of(), names(cols));
   }

   @Test
   void noOpRankingKeepsRowColumnSplit() {
      List<VSDimensionRef> rows = new ArrayList<>();
      List<VSDimensionRef> cols = new ArrayList<>();
      List<AssetEntry> entries = entries(false);
      // top 10 of 3 products cuts nothing
      entries.get(1).setProperty("topN", "10");

      VSCrosstabDefaultRecommendationFactory.addNoHierarchyCol(
         rows, cols, List.of(dimension("CATEGORY"), dimension("PRODUCT")),
         new ArrayList<>(), new VSTemporaryInfo(), true, entries);

      assertEquals(List.of("PRODUCT"), names(rows));
      assertEquals(List.of("CATEGORY"), names(cols));
   }

   /**
    * Through the public recommend() entry; only the temp chart (normally built from the
    * runtime viewsheet by VSWizardBindingHandler) is stubbed.
    */
   @Test
   void recommendPlacesRankedDimensionInsideGroup() throws Exception {
      VSCrosstabInfo info = recommend(entries(true));

      assertEquals(List.of("CATEGORY", "PRODUCT"), headerNames(info.getDesignRowHeaders()));
      assertEquals(List.of(), headerNames(info.getDesignColHeaders()));
   }

   @Test
   void recommendWithoutRankingUnchanged() throws Exception {
      VSCrosstabInfo info = recommend(entries(false));

      assertEquals(List.of("PRODUCT"), headerNames(info.getDesignRowHeaders()));
      assertEquals(List.of("CATEGORY"), headerNames(info.getDesignColHeaders()));
   }

   private static VSCrosstabInfo recommend(List<AssetEntry> dims) throws Exception {
      VSChartInfo temp = new VSChartInfo();
      temp.addXField(dimension("PRODUCT"));
      temp.addXField(dimension("CATEGORY"));
      VSChartAggregateRef sales = new VSChartAggregateRef();
      sales.setColumnValue("SALES");
      sales.setFormulaValue("Sum");
      temp.addYField(sales);

      List<AssetEntry> selected = new ArrayList<>(dims.subList(0, 2));
      AssetEntry measure = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN,
                                          "ws/T/SALES", null);
      measure.setProperty("attribute", "SALES");
      measure.setProperty("dtype", XSchema.DOUBLE);
      measure.setProperty("refType", "0");
      measure.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.MEASURES));
      selected.add(measure);

      VSTemporaryInfo tempInfo = new VSTemporaryInfo();
      tempInfo.setAutoOrder(true);
      VSWizardData data = new VSWizardData(selected.toArray(new AssetEntry[0]), tempInfo);
      VSWizardBindingHandler handler = mock(VSWizardBindingHandler.class);
      when(handler.getTempChart(data)).thenReturn(temp);

      VSCrosstabRecommendation rec =
         new VSCrosstabDefaultRecommendationFactory(null, handler).recommend(data, null);
      return rec.getCrosstabInfo();
   }

   private static List<String> headerNames(DataRef[] refs) {
      return Arrays.stream(refs)
         .map(r -> ((VSDimensionRef) r).getGroupColumnValue())
         .collect(Collectors.toList());
   }

   private static List<AssetEntry> entries(boolean ranked) {
      AssetEntry category = entry("CATEGORY", 8);
      AssetEntry product = entry("PRODUCT", 3);
      AssetEntry date = entry("ORDER_DATE", 0);
      date.setProperty("dtype", XSchema.DATE);

      if(ranked) {
         // a top-3 ranking of 50 products, cardinality already capped to N
         product.setProperty("topN", "3");
         product.setProperty(ChartRecommenderUtil.UNCAPPED_CARDINALITY, "50");
      }

      return List.of(category, product, date);
   }

   private static AssetEntry entry(String name, int cardinality) {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN,
                                        "ws/T/" + name, null);
      entry.setProperty("attribute", name);
      entry.setProperty("dtype", XSchema.STRING);
      entry.setProperty("refType", String.valueOf(DataRef.DIMENSION));
      entry.setProperty("cardinality", String.valueOf(cardinality));
      return entry;
   }

   private static VSChartDimensionRef dimension(String field) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue(field);
      // the runtime ref a wizard binding carries; names and equality derive from it
      dim.setDataRef(new AttributeRef(field));
      dim.setDataType(XSchema.STRING);
      return dim;
   }

   private static List<String> names(List<VSDimensionRef> refs) {
      return refs.stream().map(VSDimensionRef::getGroupColumnValue).collect(Collectors.toList());
   }
}
