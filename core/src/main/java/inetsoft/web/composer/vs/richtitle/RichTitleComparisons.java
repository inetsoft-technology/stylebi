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

import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.uql.*;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.adhoc.model.FormatInfoModel;

import java.util.*;

/**
 * Reads what a chart's date comparison offers its rich title.
 */
final class RichTitleComparisons {
   private RichTitleComparisons() {
   }

   static RichTitleComparisonModel model(ChartVSAssemblyInfo info) {
      String reason = unavailable(info);
      RichTitleComparisonModel model = new RichTitleComparisonModel();
      model.setAvailable(reason == null);
      model.setReason(reason);
      model.setLabelValue(DateComparisonExpressions.labelValue());
      model.setMeasures(measures(info));
      return model;
   }

   /**
    * @return why date comparison doesn't work on the chart, or null if it does.
    */
   static String unavailable(ChartVSAssemblyInfo info) {
      Viewsheet vs = info.getViewsheet();
      DateComparisonInfo dc = DateComparisonUtil.getDesignDateComparison(info, vs);

      if(dc == null) {
         String source = info.getComparisonShareFrom();
         return info.isDateComparisonEnabled() && !Tool.isEmptyString(source) &&
            vs.getAssembly(source) == null ?
            RichTitleComparisonModel.INVALID : RichTitleComparisonModel.NONE;
      }

      if(dc.invalid()) {
         return RichTitleComparisonModel.INVALID;
      }

      return DateComparisonUtil.appliedDateComparison(info) ? null :
         RichTitleComparisonModel.NOT_APPLIED;
   }

   /**
    * @return the axis measures as authored, one for each aggregate of a column.
    */
   private static List<RichTitleComparisonMeasure> measures(ChartVSAssemblyInfo info) {
      VSChartInfo cinfo = info.getVSChartInfo();
      SourceInfo source = info.getSourceInfo();

      if(cinfo == null || source != null && VSUtil.isCubeSource(source.getSource())) {
         return new ArrayList<>();
      }

      Map<String, VSChartAggregateRef> refs = new LinkedHashMap<>();

      for(ChartRef[] fields : new ChartRef[][] { cinfo.getXFields(), cinfo.getYFields() }) {
         for(ChartRef field : fields) {
            if(field instanceof VSChartAggregateRef ref && isUsable(ref)) {
               String dynamic = SeriesNames.dynamicName(ref);
               // the badge ignores a measure's own calculation, so the plain one stands for both
               refs.merge(dynamic == null ? ref.getFullName(false) : dynamic, ref,
                          (first, next) -> isCalculated(first) && !isCalculated(next) ?
                             next : first);
            }
         }
      }

      List<RichTitleComparisonMeasure> measures = new ArrayList<>();
      refs.values().forEach(ref -> measures.add(measure(cinfo, ref)));
      return measures;
   }

   private static RichTitleComparisonMeasure measure(VSChartInfo cinfo,
                                                     VSChartAggregateRef ref)
   {
      String name = SeriesNames.comparedName(ref);
      RichTitleComparisonMeasure measure = new RichTitleComparisonMeasure();
      measure.setName(name);
      measure.setLabel(label(ref));
      measure.setChangeValue(DateComparisonExpressions.changeValue(name));
      measure.setPercentValue(DateComparisonExpressions.percentChangeValue(name));
      XFormatInfo own = numberFormat(cinfo, ref);
      measure.setChangeFormat(draftFormat(
         own == null ? new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.##") : own));
      // PercentFormat takes no pattern
      measure.setPercentFormat(
         draftFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0%")));
      return measure;
   }

   private static String label(VSChartAggregateRef ref) {
      String name = SeriesNames.dynamicName(ref, RichTitleComparisons::shorten);

      if(name == null) {
         return ref.toView(false);
      }

      String formula = ref.getFormulaValue();
      return name.startsWith(formula + "(") ?
         Catalog.getCatalog().getString(formula) + name.substring(formula.length()) : name;
   }

   // an expression can be a whole script
   private static String shorten(String text) {
      String line = text.strip().replaceAll("\\s+", " ");
      return line.length() > MAX_PART ? line.substring(0, MAX_PART - 1) + "\u2026" : line;
   }

   // an aggregated number, as a period has one value of it
   private static boolean isUsable(VSChartAggregateRef ref) {
      if(ref.isDiscrete() || (ref.getRefType() & DataRef.CUBE) != 0 ||
         Tool.isEmptyString(ref.getFullName(false)))
      {
         return false;
      }

      if(VSUtil.isAggregateCalc(ref.getDataRef())) {
         return true;
      }

      AggregateFormula formula = ref.getFormula();

      return ref.isAggregateEnabled() && formula != null &&
         !AggregateFormula.NONE.equals(formula) &&
         // a formula such as Max keeps the column's type
         (formula.getDataType() != null || ref.getDataRef() == null ||
            XSchema.isNumericType(ref.getOriginalDataType()));
   }

   private static boolean isCalculated(VSChartAggregateRef ref) {
      return ref.getCalculator() != null && !SeriesNames.isDateComparison(ref.getCalculator()) ||
         ref.getPercentageOption() != XConstants.PERCENTAGE_NONE;
   }

   /**
    * @return the number format the author gave the measure's axis labels, else its text.
    */
   private static XFormatInfo numberFormat(VSChartInfo cinfo, VSChartAggregateRef ref) {
      if(isCalculated(ref)) {
         return null;
      }

      AxisDescriptor axis = GraphUtil.getAxisDescriptor(cinfo, ref);
      CompositeTextFormat own = axis == null || !cinfo.isSeparatedGraph() ? null :
         axis.getColumnLabelTextFormat(ref.getFullName());
      XFormatInfo format = authored(own);

      if(format == null && axis != null) {
         format = authored(axis.getAxisLabelTextFormat());
      }

      return format == null ? authored(ref.getTextFormat()) : format;
   }

   // not the default format, which date comparison sets too
   private static XFormatInfo authored(CompositeTextFormat text) {
      XFormatInfo format = text == null ? null : text.getUserDefinedFormat().getFormat();
      return format == null || format.isEmpty() || DATE_FORMATS.contains(format.getFormat()) ?
         null : format;
   }

   private static FormatInfoModel draftFormat(XFormatInfo format) {
      FormatInfoModel model = new FormatInfoModel();
      model.setFormat(format.getFormat());
      model.setFormatSpec(format.getFormatSpec());
      return model;
   }

   private static final int MAX_PART = 40;
   private static final Set<String> DATE_FORMATS = Set.of(
      XConstants.DATE_FORMAT, XConstants.TIME_FORMAT, XConstants.TIMEINSTANT_FORMAT);
}
