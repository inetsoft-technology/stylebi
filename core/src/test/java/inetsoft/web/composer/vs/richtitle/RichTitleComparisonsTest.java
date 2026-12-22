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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.graph.calc.PercentCalc;
import inetsoft.report.composition.graph.calc.RunningTotalCalc;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the dialog's comparison menu gets for charts updated by the real pipeline.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleComparisonsTest {
   @BeforeEach
   void setUp() throws Exception {
      fixture.setUp();
      List<Object[]> rows = new ArrayList<>();

      for(int month = 0; month < 36; month++) {
         LocalDate day = LocalDate.of(2023, 1, 15).plusMonths(month);
         rows.add(new Object[] { java.sql.Date.valueOf(day), 100 + month, 2 * month, "n" + month });
      }

      sheet = fixture.openRuntime(
         new String[] { "Date", "Sales", "Cost", "Note" },
         new String[] { XSchema.DATE, XSchema.INTEGER, XSchema.INTEGER, XSchema.STRING }, rows);
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   @ParameterizedTest
   @ValueSource(ints = { DateComparisonInfo.VALUE, DateComparisonInfo.CHANGE,
                         DateComparisonInfo.PERCENT, DateComparisonInfo.CHANGE_VALUE,
                         DateComparisonInfo.PERCENT_VALUE })
   void anAppliedComparisonOffersTheMeasureAsAuthored(int option) throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      DateComparisonInfo dc = years();
      dc.setComparisonOption(option);
      info(chart).setDateComparisonInfo(dc);

      RichTitleComparisonModel model = model(chart);

      assertTrue(model.isAvailable());
      assertNull(model.getReason());
      assertEquals("=this.dateComparison.label()", model.getLabelValue());
      assertEquals(1, model.getMeasures().size(), "no measure date comparison made");
      RichTitleComparisonMeasure measure = model.getMeasures().get(0);
      assertEquals("Sum(Sales)", measure.getName());
      assertEquals("Sum(Sales)", measure.getLabel());
      assertEquals("=this.dateComparison.change('Sum(Sales)')", measure.getChangeValue());
      assertEquals("=this.dateComparison.percentChange('Sum(Sales)')", measure.getPercentValue());
      assertEquals("+20.62", formatted(measure.getChangeFormat(), 20.622009569377994));
      assertEquals("+1,210", formatted(measure.getChangeFormat(), 1210));
      assertEquals("+102.0%", formatted(measure.getPercentFormat(), 1.02));
   }

   @Test
   void theAnswerHasTheAgreedNames() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      info(chart).setDateComparisonInfo(years());

      JsonNode json = new ObjectMapper().valueToTree(model(chart));

      assertEquals(List.of("available", "reason", "labelValue", "measures"), names(json));
      assertTrue(json.get("reason").isNull());
      JsonNode measure = json.get("measures").get(0);
      assertEquals(List.of("name", "label", "changeValue", "percentValue", "changeFormat",
                           "percentFormat"), names(measure));
      assertEquals("DecimalFormat", measure.get("changeFormat").get("format").asText());
      assertEquals("#,##0.##", measure.get("changeFormat").get("formatSpec").asText());
      assertEquals("DecimalFormat", measure.get("percentFormat").get("format").asText());
      assertEquals("#,##0.0%", measure.get("percentFormat").get("formatSpec").asText());
   }

   @Test
   void aChartWithoutAComparisonSaysNone() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      assertUnavailable("none", chart);
   }

   @Test
   void aSwitchedOffComparisonSaysNone() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      info(chart).setDateComparisonInfo(years());
      info(chart).setDateComparisonEnabled(false);
      assertUnavailable("none", chart);
   }

   @Test
   void anInvalidComparisonSaysSo() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      DateComparisonInfo dc = years();
      ((StandardPeriods) dc.getPeriods()).setDateLevelValue(XConstants.MONTH_DATE_GROUP + "");
      dc.getInterval().setLevelValue(DateComparisonInfo.YEAR_TO_DATE + "");
      info(chart).setDateComparisonInfo(dc);
      assertUnavailable("invalid", chart);
   }

   @Test
   void aChartWithoutADateSaysNotApplied() throws Exception {
      ChartVSAssembly chart = chart("Chart1", false, sum("Sales"));
      info(chart).setDateComparisonInfo(years());
      assertUnavailable("notApplied", chart);
   }

   @Test
   void aSharedComparisonIsReadFromItsSource() throws Exception {
      ChartVSAssembly source = chart("Source", true, sum("Sales"));
      info(source).setDateComparisonInfo(years());
      ChartVSAssembly chart = chart("Chart1", true, sum("Cost"));
      info(chart).setComparisonShareFrom("Source");

      RichTitleComparisonModel model = model(chart);

      assertTrue(model.isAvailable());
      assertEquals("Sum(Cost)", model.getMeasures().get(0).getName(), "the chart's own measure");
   }

   @Test
   void aMissingSharedSourceSaysInvalid() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      info(chart).setComparisonShareFrom("Gone");
      // not updated since: an update drops the link
      assertEquals("invalid", RichTitleComparisons.unavailable(info(chart)));
   }

   @Test
   void aSharedSourceWithoutAComparisonSaysNone() throws Exception {
      chart("Source", true, sum("Sales"));
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      info(chart).setComparisonShareFrom("Source");
      assertUnavailable("none", chart);
   }

   @Test
   void severalMeasuresKeepTheirOrder() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"), sum("Cost"),
                                    aggregate("Sales", AggregateFormula.AVG),
                                    aggregate("Note", AggregateFormula.COUNT_DISTINCT));
      info(chart).setDateComparisonInfo(years());

      assertEquals(List.of("Sum(Sales)", "Sum(Cost)", "Average(Sales)", "DistinctCount(Note)"),
                   measureNames(chart));
   }

   @Test
   void aMeasureBoundToAnInputKeepsItsName() throws Exception {
      input("Pick", "Sales");
      input("Agg", "Average");
      VSChartAggregateRef picked = sum("$(Pick)");
      userFormat(picked.getTextFormat(), XConstants.CURRENCY_FORMAT, null);
      VSChartAggregateRef aggregate = sum("Cost");
      aggregate.setFormulaValue("$(Agg)");
      VSChartAggregateRef expression = sum(
         "=if(Pick.selectedObject == 'Sales') {\r\n   'Cost'\r\n}\r\nelse {\r\n   'Sales'\r\n}");
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"), picked, aggregate, expression);
      info(chart).setDateComparisonInfo(years());

      List<RichTitleComparisonMeasure> measures = model(chart).getMeasures();

      assertEquals(List.of("Sum(Sales)", "Sum($(Pick))", "$(Agg)(Cost)",
                           "Sum(=if(Pick.selectedObject == 'Sales') { '\u2026)"),
                   measures.stream().map(RichTitleComparisonMeasure::getLabel).toList());
      assertEquals("=this.dateComparison.change('Sum($(Pick))')",
                   measures.get(1).getChangeValue());
      assertEquals("=this.dateComparison.percentChange('$(Agg)(Cost)')",
                   measures.get(2).getPercentValue());
      assertEquals("CurrencyFormat", measures.get(1).getChangeFormat().getFormat());
      assertEquals(
         "Sum(=if(Pick.selectedObject == 'Sales') {\n   'Cost'\n}\nelse {\n   'Sales'\n})",
         measures.get(3).getName());
      assertEquals(4, measures.stream().map(RichTitleComparisonMeasure::getName).distinct()
         .count());
   }

   private void input(String name, String value) {
      RadioButtonVSAssembly radio = new RadioButtonVSAssembly(sheet.vs(), name);
      sheet.vs().addAssembly(radio);
      radio.setSelectedObject(value);
   }

   @Test
   void aChartWithoutAMeasureStillOffersTheLabel() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true);
      info(chart).setDateComparisonInfo(years());

      RichTitleComparisonModel model = model(chart);

      assertEquals("=this.dateComparison.label()", model.getLabelValue());
      assertTrue(model.getMeasures().isEmpty());
   }

   @Test
   void valuesThatHaveNoChangeAreLeftOut() throws Exception {
      VSChartAggregateRef discrete = sum("Cost");
      discrete.setDiscrete(true);
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"),
                                    aggregate("Note", AggregateFormula.MAX), discrete);
      info(chart).setDateComparisonInfo(years());

      assertEquals(List.of("Sum(Sales)"), measureNames(chart));
   }

   @Test
   void aChartOfDetailRowsHasNoMeasureToCompare() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, aggregate("Sales", AggregateFormula.NONE));
      info(chart).setDateComparisonInfo(years());

      assertTrue(measureNames(chart).isEmpty());
   }

   @Test
   void aCubeHasNoMeasureToCompare() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"));
      model(chart);
      info(chart).setSourceInfo(
         new SourceInfo(SourceInfo.ASSET, null, Assembly.CUBE_VS + "source/cube"));

      assertTrue(RichTitleComparisons.model(info(chart)).getMeasures().isEmpty());
   }

   @Test
   void aCalculatedMeasureIsListedOnceByItsAggregate() throws Exception {
      VSChartAggregateRef running = sum("Sales");
      running.setCalculator(new RunningTotalCalc());
      VSChartAggregateRef percent = sum("Cost");
      percent.setCalculator(new PercentCalc());
      userFormat(percent.getAxisDescriptor().getAxisLabelTextFormat(), XConstants.PERCENT_FORMAT,
                 null);
      ChartVSAssembly chart = chart("Chart1", true, running, sum("Sales"), percent);
      info(chart).setDateComparisonInfo(years());

      List<RichTitleComparisonMeasure> measures = model(chart).getMeasures();

      assertEquals(2, measures.size());
      assertEquals("Sum(Sales)", measures.get(0).getName(), "the plain one stands for both");
      assertEquals("Sum(Cost)", measures.get(1).getLabel());
      assertEquals(percent.getFullName(), measures.get(1).getName());
      assertEquals("DecimalFormat", measures.get(1).getChangeFormat().getFormat(),
                   "its format is not the aggregate's");
      assertEquals("#,##0.##", measures.get(1).getChangeFormat().getFormatSpec());
   }

   @Test
   void theChangeTakesTheAxisFormat() throws Exception {
      VSChartAggregateRef sales = sum("Sales");
      userFormat(sales.getAxisDescriptor().getAxisLabelTextFormat(), XConstants.CURRENCY_FORMAT,
                 null);
      userFormat(sales.getTextFormat(), XConstants.DECIMAL_FORMAT, "0");
      VSChartAggregateRef cost = sum("Cost");
      userFormat(cost.getTextFormat(), XConstants.DECIMAL_FORMAT, "#,##0.0K");
      ChartVSAssembly chart = chart("Chart1", true, sales, cost);
      info(chart).getVSChartInfo().setSeparatedGraph(true);
      info(chart).setDateComparisonInfo(years());

      List<RichTitleComparisonMeasure> measures = model(chart).getMeasures();

      assertEquals("CurrencyFormat", measures.get(0).getChangeFormat().getFormat());
      assertEquals("DecimalFormat", measures.get(1).getChangeFormat().getFormat());
      assertEquals("#,##0.0K", measures.get(1).getChangeFormat().getFormatSpec());
   }

   @Test
   void theColumnsOwnAxisFormatComesFirst() throws Exception {
      VSChartAggregateRef sales = sum("Sales");
      AxisDescriptor axis = sales.getAxisDescriptor();
      userFormat(axis.getAxisLabelTextFormat(), XConstants.CURRENCY_FORMAT, null);
      CompositeTextFormat own = new CompositeTextFormat();
      userFormat(own, XConstants.DECIMAL_FORMAT, "#,##0.00");
      axis.setColumnLabelTextFormat("Sum(Sales)", own);
      ChartVSAssembly chart = chart("Chart1", true, sales);
      info(chart).getVSChartInfo().setSeparatedGraph(true);
      info(chart).setDateComparisonInfo(years());

      assertEquals("#,##0.00",
                   model(chart).getMeasures().get(0).getChangeFormat().getFormatSpec());
   }

   @Test
   void measuresOnOneScaleShareItsFormat() throws Exception {
      ChartVSAssembly chart = chart("Chart1", true, sum("Sales"), sum("Cost"));
      VSChartInfo cinfo = info(chart).getVSChartInfo();
      cinfo.setSeparatedGraph(false);
      userFormat(cinfo.getAxisDescriptor().getAxisLabelTextFormat(), XConstants.CURRENCY_FORMAT,
                 null);
      info(chart).setDateComparisonInfo(years());

      for(RichTitleComparisonMeasure measure : model(chart).getMeasures()) {
         assertEquals("CurrencyFormat", measure.getChangeFormat().getFormat());
      }
   }

   private void assertUnavailable(String reason, ChartVSAssembly chart) throws Exception {
      RichTitleComparisonModel model = model(chart);
      assertFalse(model.isAvailable());
      assertEquals(reason, model.getReason());
   }

   // what the menu gets after the chart is updated as the composer does
   private RichTitleComparisonModel model(ChartVSAssembly chart) throws Exception {
      sheet.box().updateAssembly(chart.getName());
      return RichTitleComparisons.model(info(chart));
   }

   private List<String> measureNames(ChartVSAssembly chart) throws Exception {
      return model(chart).getMeasures().stream().map(RichTitleComparisonMeasure::getName).toList();
   }

   private static List<String> names(JsonNode node) {
      List<String> names = new ArrayList<>();
      node.fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static String formatted(inetsoft.web.adhoc.model.FormatInfoModel format, double value) {
      return "+" + TableFormat.getFormat(format.getFormat(), format.getFormatSpec(), Locale.US)
         .format(value);
   }

   private static void userFormat(CompositeTextFormat text, String format, String spec) {
      text.getUserDefinedFormat().setFormat(new XFormatInfo(format, spec));
   }

   private static ChartVSAssemblyInfo info(ChartVSAssembly chart) {
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   // the last two years by month
   private static DateComparisonInfo years() {
      StandardPeriods periods = new StandardPeriods();
      periods.setPreCountValue("1");
      periods.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
      periods.setToDayAsEndDay(false);
      periods.setEndDateValue("2025-12-31");
      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setLevelValue(DateComparisonInfo.ALL + "");
      interval.setGranularityValue(DateComparisonInfo.MONTH + "");
      DateComparisonInfo dc = new DateComparisonInfo();
      dc.setDateComparisonPeriods(periods);
      dc.setDateComparisonInterval(interval);
      dc.setComparisonOption(DateComparisonInfo.VALUE);
      return dc;
   }

   private ChartVSAssembly chart(String name, boolean dated, VSChartAggregateRef... measures) {
      ChartVSAssembly chart = new ChartVSAssembly(sheet.vs(), name);
      chart.setSourceInfo((SourceInfo) sheet.source().clone());
      VSChartInfo cinfo = chart.getVSChartInfo();
      String column = dated ? "Date" : "Note";
      ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
      ref.setDataType(dated ? XSchema.DATE : XSchema.STRING);
      VSChartDimensionRef dim = new VSChartDimensionRef(ref);
      dim.setGroupColumnValue(column);

      if(dated) {
         dim.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
         dim.setTimeSeries(true);
      }

      cinfo.addXField(dim);

      for(VSChartAggregateRef measure : measures) {
         cinfo.addYField(measure);
      }

      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      info(chart).setDateComparisonEnabled(true);
      sheet.vs().addAssembly(chart);
      return chart;
   }

   private static VSChartAggregateRef sum(String column) {
      return aggregate(column, AggregateFormula.SUM);
   }

   private static VSChartAggregateRef aggregate(String column, AggregateFormula formula) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(column);
      ref.setFormulaValue(formula.getFormulaName());
      return ref;
   }

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private DcInMemoryViewsheetFixture.RuntimeSheet sheet;
}
