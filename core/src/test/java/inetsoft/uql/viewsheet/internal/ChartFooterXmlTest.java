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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How a chart stores, copies, compares, resets and renames its footer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFooterXmlTest {
   private static final String FOOTER = """
      <chartFooter>
      <column width="fill" align="start"/>
      <column width="auto" align="end"/>
      <row height="0" vAlign="baseline"/>
      <row height="0" vAlign="baseline"/>
      <cell row="0" col="0">
      <text id="r1">
      <value><![CDATA[="Rate = " + Text3.value]]></value></text>
      </cell>
      <cell row="0" col="1">
      <text id="r2">
      <value><![CDATA[Updated ]]></value></text>
      <text id="r3" source="lastUpdated">
      <value><![CDATA[]]></value><XFormatInfo><format><![CDATA[TimeInstantFormat]]></format><formatSpec><![CDATA[yyyy-MM-dd HH:mm z]]></formatSpec></XFormatInfo></text>
      </cell>
      <cell row="1" col="0">
      <text id="r4">
      <value><![CDATA[Source: Billing]]></value></text>
      </cell>
      </chartFooter>
      """;

   @Test
   void aStoredFooterIsWrittenBackAsItWas() throws Exception {
      ChartVSAssembly chart = chart();
      info(chart).setFooter(FooterFixtures.parse(FOOTER));
      String xml = write(chart);

      assertEquals(squeeze(FOOTER), squeeze(footerOf(xml)));
      assertTrue(xml.indexOf("</titleInfo>") < xml.indexOf("<chartFooter"), "after the title");

      ChartVSAssembly loaded = parse(xml);

      assertEquals(info(chart).getFooter(), info(loaded).getFooter());
      assertEquals(footerOf(xml), footerOf(write(loaded)));
      TextRun time = (TextRun) info(loaded).getFooter().getRun("r3");
      assertTrue(time.isLastUpdated());
      assertFalse(((TextRun) info(loaded).getFooter().getRun("r2")).isLastUpdated());
   }

   @Test
   void aChartWithoutAFooterWritesNoneOfIt() throws Exception {
      ChartVSAssembly chart = chart();
      String xml = write(chart);

      assertFalse(xml.contains("chartFooter"));
      assertFalse(xml.contains("source="), xml);
      assertNull(info(parse(xml)).getFooter());

      info(chart).setFooter(FooterFixtures.twoRows());
      assertNotEquals(xml, write(chart), "premise: a footer is written");
      info(chart).setFooter(null);
      assertEquals(xml, write(chart));
   }

   @Test
   void loadingAChartWithoutAFooterClearsAnEarlierOne() throws Exception {
      ChartVSAssembly chart = chart();
      String plain = write(chart);
      info(chart).setFooter(FooterFixtures.twoRows());
      chart.parseXML(Tool.parseXML(new StringReader(plain)).getDocumentElement());

      assertNull(info(chart).getFooter());
   }

   @Test
   void anUnknownSourceIsKept() throws Exception {
      String xml = FOOTER.replace("lastUpdated", "lastSeen");
      RichTitle footer = FooterFixtures.parse(xml);
      TextRun run = (TextRun) footer.getRun("r3");

      assertFalse(run.isLastUpdated());
      assertEquals(squeeze(xml), squeeze(FooterFixtures.write(footer)));
      assertNotEquals(FooterFixtures.parse(FOOTER), footer);
      assertNotEquals(FooterFixtures.parse(FOOTER).hashCode(), footer.hashCode());
   }

   @Test
   void aDamagedFooterLoadsWhatItCan() throws Exception {
      String xml = FOOTER.replace("<text id=\"r4\">", "<sparkle id=\"q\"/><text id=\"r4\" glow=\"1\">")
         .replace("vAlign=\"baseline\"/>\n<cell", "vAlign=\"no\"/>\n<row/><row/><row/><cell");
      RichTitle footer = FooterFixtures.parse(xml);

      assertEquals(4, footer.getRuns().size());
      assertEquals(5, footer.getRows().size(), "premise");
      assertNotNull(TitleFooter.layout(footer, null, 400, 1000, false, DataTime.NONE, null,
                                       TextMeasurer.common(), new ResolvedTitleCache()));
   }

   @Test
   void aTimeRunInATitleHasNoValue() {
      RichTitle title = FooterFixtures.updated();

      assertTrue(RichTitleText.flatten(title, null).endsWith("Updated \u2014"));
      assertTrue(title.getRun("r2").getDynamicValues().isEmpty(), "nothing to run");
   }

   @Test
   void aCloneHasItsOwnFooterAndTheTime() {
      ChartVSAssemblyInfo info = info(chart());
      info.setFooter(FooterFixtures.updated());
      info.setDataTime(DataTime.of(5));
      ChartVSAssemblyInfo copy = (ChartVSAssemblyInfo) info.clone();

      assertEquals(info.getFooter(), copy.getFooter());
      assertNotSame(info.getFooter(), copy.getFooter());
      assertEquals(DataTime.of(5), copy.getDataTime());
      ((TextRun) copy.getFooter().getRun("r1")).setValue("changed");
      assertEquals(FooterFixtures.updated(), info.getFooter());
   }

   @Test
   void copyInfoTakesAChangedFooter() {
      ChartVSAssemblyInfo info = info(chart());
      info.copyInfo((ChartVSAssemblyInfo) info.clone());
      ChartVSAssemblyInfo other = (ChartVSAssemblyInfo) info.clone();
      assertEquals(VSAssembly.NONE_CHANGED, info.copyInfo(other), "premise: nothing changed");

      other.setFooter(FooterFixtures.updated());
      assertEquals(VSAssembly.VIEW_CHANGED, info.copyInfo(other) & VSAssembly.VIEW_CHANGED);
      assertEquals(FooterFixtures.updated(), info.getFooter());

      other = (ChartVSAssemblyInfo) info.clone();
      other.setFooter(null);
      info.copyInfo(other);
      assertNull(info.getFooter(), "a removed footer too");
   }

   @Test
   void theFooterSurvivesEveryTitle() {
      ChartVSAssemblyInfo info = info(chart());
      info.setFooter(FooterFixtures.updated());
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));
      info.setTitle("written");
      info.setRichTitle(null);
      info.setTitleValue("plain");
      info.setTitleVisibleValue(false);

      assertEquals(FooterFixtures.updated(), info.getFooter());
   }

   @Test
   void itsValuesAreTheChartsAndReset() throws Exception {
      ChartVSAssemblyInfo info = info(chart());
      int before = info.getDynamicValues().size();
      info.setFooter(FooterFixtures.parse(FOOTER));

      List<DynamicValue> values = info.getFooterDynamicValues();

      assertEquals(3, values.size(), "the time has none");
      assertEquals(before + 3, info.getDynamicValues().size());
      assertTrue(info.getDynamicValues().stream().anyMatch(v -> v == values.get(0)));
      assertTrue(info.getTitleDynamicValues().stream().noneMatch(v -> v == values.get(0)));

      values.get(0).setRValue("Rate = 5");
      info.resetRuntimeValues();
      assertNull(values.get(0).getRValue());
   }

   @Test
   void aRenamedAssemblyIsFollowed() throws Exception {
      ChartVSAssembly chart = chart();
      info(chart).setFooter(FooterFixtures.parse(FOOTER));
      TextRun compared = new TextRun("r5", "=this.dateComparison.change('Text3')");
      FooterFixtures.add(info(chart).getFooter(), 1, 0, compared);

      chart.renameDepended("Text3", "Rate");

      assertEquals("=\"Rate = \" + Rate.value",
                   ((TextRun) info(chart).getFooter().getRun("r1")).getValue().getDValue());
      assertEquals("=this.dateComparison.change('Text3')", compared.getValue().getDValue());
      assertEquals("Source: Billing",
                   ((TextRun) info(chart).getFooter().getRun("r4")).getValue().getDValue());
   }

   @Test
   void aRenamedColumnIsFollowedInTheComparedMeasures() throws Exception {
      ChartVSAssembly chart = chart();
      info(chart).setFooter(FooterFixtures.texts("=this.dateComparison.change('Sum(Sales)')"));

      chart.renameBindingCol("Sales", "Revenue");

      assertEquals("=this.dateComparison.change('Sum(Revenue)')",
                   ((TextRun) info(chart).getFooter().getRun("r1")).getValue().getDValue());
   }

   @Test
   void aRenamedInputIsFollowedInTheMeasureBoundToIt() {
      ChartVSAssembly chart = chart();
      VSChartAggregateRef measure = new VSChartAggregateRef();
      measure.setColumnValue("$(Radio1)");
      measure.setFormulaValue("Sum");
      chart.getVSChartInfo().addYField(measure);
      String before = measured(chart);
      info(chart).setFooter(FooterFixtures.texts("=this.dateComparison.change('" + before + "')"));

      chart.renameDepended("Radio1", "Radio2");

      assertNotEquals(before, measured(chart), "premise: the measure follows its input");
      assertEquals("=this.dateComparison.change('" + measured(chart) + "')",
                   ((TextRun) info(chart).getFooter().getRun("r1")).getValue().getDValue());
   }

   private static String measured(ChartVSAssembly chart) {
      return SeriesNames.dynamicName(
         SeriesNames.designAggregates(chart.getVSChartInfo()).get(0));
   }

   @Test
   void aBookmarkLeavesTheFooterOfTheDesign() throws Exception {
      ChartVSAssembly chart = chart();
      info(chart).setFooter(FooterFixtures.texts("then"));
      StringWriter text = new StringWriter();
      PrintWriter writer = new PrintWriter(text);
      chart.writeState(writer, true);
      writer.flush();
      assertFalse(text.toString().contains("chartFooter"));

      info(chart).setFooter(FooterFixtures.texts("now"));
      chart.parseState(Tool.parseXML(new StringReader(text.toString())).getDocumentElement());

      assertEquals(FooterFixtures.texts("now"), info(chart).getFooter());
   }

   private static ChartVSAssembly chart() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      return chart;
   }

   private static ChartVSAssemblyInfo info(ChartVSAssembly chart) {
      return chart.getChartInfo();
   }

   private static String write(ChartVSAssembly chart) {
      StringWriter text = new StringWriter();
      PrintWriter writer = new PrintWriter(text);
      chart.writeXML(writer);
      writer.flush();
      return text.toString();
   }

   private static ChartVSAssembly parse(String xml) throws Exception {
      ChartVSAssembly chart = chart();
      chart.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return chart;
   }

   private static String footerOf(String xml) {
      return xml.substring(xml.indexOf("<chartFooter"), xml.indexOf("</chartFooter>") + 14);
   }

   private static String squeeze(String xml) {
      return xml.replaceAll(">\\s+<", "><").strip();
   }
}
