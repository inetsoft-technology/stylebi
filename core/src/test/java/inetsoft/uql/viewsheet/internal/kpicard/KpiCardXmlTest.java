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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What a card's settings look like in a saved dashboard, and what a damaged one reads as.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardXmlTest {
   @Test
   void aNewCardHasTheDefaultsAndWritesNone() throws Exception {
      String xml = write(new KpiCard());
      assertEquals("<kpiCard></kpiCard>", xml.replaceAll("\\s", ""));
      assertDefaults(new KpiCard());
      assertDefaults(read(xml));
      assertEquals(new KpiCard(), read(xml));
   }

   private static void assertDefaults(KpiCard card) {
      assertEquals(Mode.CALCULATE, card.getMode());
      assertEquals(Layout.TREND_BESIDE, card.getLayout());
      assertNull(card.getLabel());
      assertNull(card.getUnit());
      assertNull(card.getDateField());
      assertNull(card.getPreviousColumn());
      assertNull(card.getTargetColumn());
      assertEquals(Comparison.NONE, card.getComparison());
      assertEquals(Period.MONTH, card.getComparisonUnit());
      assertEquals(13, card.getCount());
      assertEquals(ThisPeriod.FOLLOW, card.getThisPeriod());
      assertNull(card.getDate());
      assertTrue(card.isLikeWithLike());
      assertEquals(ChangeDisplay.PERCENT, card.getChangeDisplay());
      assertEquals(Polarity.HIGHER_BETTER, card.getPolarity());
      assertNull(card.getCompareLabel());
      assertNull(card.getTarget());
      assertEquals(TargetDisplay.PROGRESS, card.getTargetDisplay());
      assertNull(card.getTargetPolarity());
      assertEquals(Trend.NONE, card.getTrend());
      assertNull(card.getTrendUnit());
      assertEquals(12, card.getTrendPoints());
      assertTrue(card.isTrendEndDot());
      assertNull(card.getTrendTable());
      assertNull(card.getTrendDateField());
      assertNull(card.getTrendMeasure());
      assertEquals("Sum", card.getTrendAggregate());
      assertNull(card.getAccent());
      assertEquals(Set.of(), card.getStripes());
      assertEquals(4, card.getStripeWidth());
      assertFalse(card.isTinted());
      assertNull(card.getIcon());
      assertFalse(card.isIconCircle());
      assertTrue(card.getDataValues().isEmpty());
   }

   // one setting off its default, and the text it is saved as
   static Stream<Arguments> settings() {
      return Stream.of(
         one("mode", c -> c.setMode(Mode.ROW), KpiCard::getMode, "mode=\"row\""),
         one("trendBelow", c -> c.setLayout(Layout.TREND_BELOW), KpiCard::getLayout,
             "layout=\"trendBelow\""),
         one("changeBeside", c -> c.setLayout(Layout.CHANGE_BESIDE), KpiCard::getLayout,
             "layout=\"changeBeside\""),
         one("centred", c -> c.setLayout(Layout.CENTRED), KpiCard::getLayout,
             "layout=\"centred\""),
         one("label", c -> c.setLabel("=1 < 2"), KpiCard::getLabel,
             "<label><![CDATA[=1 < 2]]></label>"),
         one("unit", c -> c.setUnit(" km "), KpiCard::getUnit, "<unit><![CDATA[ km ]]></unit>"),
         one("long unit", c -> c.setUnit("ü]]>".repeat(50)), KpiCard::getUnit, "<unit>"),
         one("date field", c -> c.setDateField("a 'b' \"c\" <d> 売上"), KpiCard::getDateField,
             "<dateField><![CDATA[a 'b' \"c\" <d> 売上]]></dateField>"),
         one("previous", c -> c.setPreviousColumn("p"), KpiCard::getPreviousColumn,
             "<previousColumn>"),
         one("target column", c -> c.setTargetColumn("t"), KpiCard::getTargetColumn,
             "<targetColumn>"),
         one("previous period", c -> c.setComparison(Comparison.PREVIOUS_PERIOD),
             KpiCard::getComparison, "type=\"previousPeriod\""),
         one("last n", c -> c.setComparison(Comparison.LAST_N), KpiCard::getComparison,
             "type=\"lastN\""),
         one("last year", c -> c.setComparison(Comparison.LAST_YEAR), KpiCard::getComparison,
             "type=\"lastYear\""),
         one("day", c -> c.setComparisonUnit(Period.DAY), KpiCard::getComparisonUnit,
             "unit=\"day\""),
         one("week", c -> c.setComparisonUnit(Period.WEEK), KpiCard::getComparisonUnit,
             "unit=\"week\""),
         one("quarter", c -> c.setComparisonUnit(Period.QUARTER), KpiCard::getComparisonUnit,
             "unit=\"quarter\""),
         one("year", c -> c.setComparisonUnit(Period.YEAR), KpiCard::getComparisonUnit,
             "unit=\"year\""),
         one("count 1", c -> c.setCount(1), KpiCard::getCount, "count=\"1\""),
         one("count 999", c -> c.setCount(999), KpiCard::getCount, "count=\"999\""),
         one("today", c -> c.setThisPeriod(ThisPeriod.TODAY), KpiCard::getThisPeriod,
             "period=\"today\""),
         one("set date without a date", c -> c.setThisPeriod(ThisPeriod.DATE),
             KpiCard::getThisPeriod, "period=\"date\""),
         one("date", c -> c.setDateValue("2026-12-30"), KpiCard::getDateValue,
             "<date><![CDATA[2026-12-30]]></date>"),
         one("like with like", c -> c.setLikeWithLike(false), KpiCard::isLikeWithLike,
             "likeWithLike=\"false\""),
         one("difference", c -> c.setChangeDisplay(ChangeDisplay.DIFFERENCE),
             KpiCard::getChangeDisplay, "show=\"difference\""),
         one("both", c -> c.setChangeDisplay(ChangeDisplay.BOTH), KpiCard::getChangeDisplay,
             "show=\"both\""),
         one("polarity", c -> c.setPolarity(Polarity.HIGHER_WORSE), KpiCard::getPolarity,
             "better=\"higherWorse\""),
         one("compare label", c -> c.setCompareLabel("$(p)"), KpiCard::getCompareLabel,
             "<label><![CDATA[$(p)]]></label>"),
         one("negative target", c -> c.setTargetValue("-5"), KpiCard::getTargetValue,
             "<value><![CDATA[-5]]></value>"),
         one("zero target", c -> c.setTargetValue("0"), KpiCard::getTargetValue, "<target>"),
         one("target shown", c -> c.setTargetDisplay(TargetDisplay.DIFFERENCE),
             KpiCard::getTargetDisplay, "<target show=\"difference\">"),
         // same as the default of the change, but the author's own
         one("target polarity", c -> c.setTargetPolarity(Polarity.HIGHER_BETTER),
             KpiCard::getTargetPolarity, "<target better=\"higherBetter\">"),
         one("line", c -> c.setTrend(Trend.LINE), KpiCard::getTrend, "<trend type=\"line\">"),
         one("area", c -> c.setTrend(Trend.AREA), KpiCard::getTrend, "<trend type=\"area\">"),
         one("bars", c -> c.setTrend(Trend.BARS), KpiCard::getTrend, "<trend type=\"bars\">"),
         one("trend unit", c -> c.setTrendUnit(Period.MONTH), KpiCard::getTrendUnit,
             "<trend unit=\"month\">"),
         one("2 points", c -> c.setTrendPoints(2), KpiCard::getTrendPoints, "points=\"2\""),
         one("366 points", c -> c.setTrendPoints(366), KpiCard::getTrendPoints,
             "points=\"366\""),
         one("end dot", c -> c.setTrendEndDot(false), KpiCard::isTrendEndDot,
             "endDot=\"false\""),
         one("trend table", c -> c.setTrendTable("t"), KpiCard::getTrendTable, "<table>"),
         one("trend date", c -> c.setTrendDateField("t"), KpiCard::getTrendDateField,
             "<dateField>"),
         one("trend measure", c -> c.setTrendMeasure("t"), KpiCard::getTrendMeasure,
             "<measure>"),
         one("trend aggregate", c -> c.setTrendAggregate("Max"), KpiCard::getTrendAggregate,
             "<aggregate>"),
         one("white", c -> c.setAccent(Color.WHITE), KpiCard::getAccent, "accent=\"#ffffff\""),
         one("black", c -> c.setAccent(Color.BLACK), KpiCard::getAccent, "accent=\"#000000\""),
         one("stripes", c -> c.setStripes(List.of(Side.values())), KpiCard::getStripes,
             "stripes=\"top,left,bottom,right\""),
         one("1 px", c -> c.setStripeWidth(1), KpiCard::getStripeWidth, "stripeWidth=\"1\""),
         one("12 px", c -> c.setStripeWidth(12), KpiCard::getStripeWidth, "stripeWidth=\"12\""),
         one("tinted", c -> c.setTinted(true), KpiCard::isTinted, "tinted=\"true\""),
         one("icon", c -> c.setIcon("a \"b\" <c>"), KpiCard::getIcon, "icon=\""),
         one("circle", c -> c.setIconCircle(true), KpiCard::isIconCircle,
             "iconCircle=\"true\""));
   }

   private static Arguments one(String name, Consumer<KpiCard> set, Function<KpiCard, ?> get,
                                String xml)
   {
      return Arguments.of(name, set, get, xml);
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("settings")
   void aSettingSurvivesASave(String name, Consumer<KpiCard> set, Function<KpiCard, ?> get,
                              String expected) throws Exception
   {
      KpiCard card = new KpiCard();
      set.accept(card);
      assertNotEquals(get.apply(new KpiCard()), get.apply(card), "off its default");
      assertNotEquals(new KpiCard(), card);
      String xml = write(card);
      assertTrue(xml.contains(expected), xml);
      KpiCard loaded = read(xml);
      assertEquals(get.apply(card), get.apply(loaded));
      assertEquals(card, loaded);
      assertEquals(card.hashCode(), loaded.hashCode());
      assertEquals(xml, write(loaded));
   }

   @Test
   void allStripeCombinationsSurviveASave() throws Exception {
      for(int bits = 0; bits < 16; bits++) {
         EnumSet<Side> sides = EnumSet.noneOf(Side.class);

         for(Side side : Side.values()) {
            if((bits & 1 << side.ordinal()) != 0) {
               sides.add(side);
            }
         }

         KpiCard card = new KpiCard();
         card.setStripes(sides);
         assertEquals(sides, read(write(card)).getStripes());
      }
   }

   @Test
   void aFullCardSurvivesASave() throws Exception {
      KpiCard card = full();
      String xml = write(card);
      KpiCard loaded = read(xml);
      assertEquals(card, loaded, xml);
      assertEquals(xml, write(loaded));
      assertEquals(" km]]> & <b>", loaded.getUnit());
      assertEquals("no-such-icon", loaded.getIcon());
      assertEquals(EnumSet.of(Side.TOP, Side.RIGHT), loaded.getStripes());

      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      xml = write(info);
      TextVSAssemblyInfo copy = readInfo(xml);
      assertEquals(card, copy.getKpiCard());
      assertEquals(info.getRichTitle(), copy.getRichTitle());
      // the first load of a bare text completes its format
      xml = write(copy);
      assertEquals(xml, write(readInfo(xml)));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "mode='foo'", "mode=''", "mode='ROW'", "layout='foo'", "accent='#zzz'", "accent=''",
      "accent='#+12345'", "accent='#12345678'", "stripes=''", "stripes='middle'",
      "stripeWidth='x'", "stripeWidth='4.5'", "stripeWidth=''", "tinted='yes'",
      "iconCircle='1'", "unknown='1'" })
   void aMalformedAttributeReadsAsTheDefault(String attribute) throws Exception {
      KpiCard card = read("<kpiCard " + attribute + "><label>Kept</label></kpiCard>");
      assertEquals("Kept", card.getLabel());
      card.setLabel(null);
      assertDefaults(card);
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "<comparison type='foo'/>", "<comparison unit='hour'/>", "<comparison count='x'/>",
      "<comparison count='1.5'/>", "<comparison period='foo'/>",
      "<comparison likeWithLike='yes'/>", "<comparison likeWithLike=''/>",
      "<comparison show='foo'/>", "<comparison better='sideways'/>",
      "<comparison><date/><label/></comparison>", "<target show='foo'/>",
      "<target better='sideways'/>", "<target><value/></target>", "<trend type='foo'/>",
      "<trend unit='hour'/>", "<trend points='x'/>", "<trend endDot='no'/>",
      "<trend><aggregate/></trend>", "<unit/>", "<icon>star</icon>", "<unknown a='1'><b/></unknown>"
   })
   void aMalformedElementReadsAsTheDefault(String element) throws Exception {
      KpiCard card = read("<kpiCard>" + element + "<label>Kept</label></kpiCard>");
      assertEquals("Kept", card.getLabel());
      card.setLabel(null);
      assertDefaults(card);
   }

   @ParameterizedTest
   @CsvSource({ "0,1", "-3,1", "13,12", "500,12", "99999999999999,12", "-99999999999999,1" })
   void aStripeWidthOutOfRangeIsTheNearestEnd(String stored, int expected) throws Exception {
      assertEquals(expected, read("<kpiCard stripeWidth='" + stored + "'/>").getStripeWidth());
   }

   @ParameterizedTest
   @CsvSource({ "0,1,2", "-1,1,2", "1,1,2", "1000,999,366" })
   void aCountOutOfRangeIsTheNearestEnd(String stored, int count, int points) throws Exception {
      KpiCard card = read("<kpiCard><comparison count='" + stored + "'/><trend points='" +
                             stored + "'/></kpiCard>");
      assertEquals(count, card.getCount());
      assertEquals(points, card.getTrendPoints());
   }

   @Test
   void unknownPartsLeaveTheRest() throws Exception {
      KpiCard card = read(
         "<kpiCard foo='1' mode='row' stripes='left,middle, top'><what/><trend type='line'/></kpiCard>");
      assertEquals(Mode.ROW, card.getMode());
      assertEquals(EnumSet.of(Side.TOP, Side.LEFT), card.getStripes());
      assertEquals(Trend.LINE, card.getTrend());
   }

   @Test
   void theLastPeriodsAreDaysWeeksOrMonths() throws Exception {
      for(Period unit : Period.values()) {
         KpiCard card = new KpiCard();
         card.setComparison(Comparison.LAST_N);
         card.setComparisonUnit(unit);
         Period expected =
            unit == Period.QUARTER || unit == Period.YEAR ? Period.MONTH : unit;
         assertEquals(expected, card.getComparisonUnit());
         KpiCard loaded = read(write(card));
         assertEquals(expected, loaded.getComparisonUnit());
         assertEquals(card, loaded);
      }

      assertEquals(Period.MONTH, read(
         "<kpiCard><comparison type='lastN' unit='year'/></kpiCard>").getComparisonUnit());
   }

   @Test
   void aNormalTextWritesAndReadsNoCard() throws Exception {
      String xml = write(new TextVSAssemblyInfo());
      assertFalse(xml.contains("kpiCard"), xml);
      assertFalse(xml.contains("richTitle"), xml);
      TextVSAssemblyInfo info = readInfo(xml);
      assertFalse(info.isCard());
      assertNull(info.getKpiCard());
      assertNull(info.getRichTitle());
   }

   @Test
   void halfAFileIsACardOnlyWithItsSettings() throws Exception {
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      String settings = write(card);
      String title = write(info.getRichTitle());
      String xml = write(info);
      assertTrue(xml.contains(settings) && xml.contains(title), xml);

      TextVSAssemblyInfo loaded = readInfo(xml.replace(title, ""));
      assertEquals(card, loaded.getKpiCard());
      assertEquals(KpiCardLayouts.build(card), loaded.getRichTitle(), "built from the settings");

      loaded = readInfo(xml.replace(settings, ""));
      assertFalse(loaded.isCard());
      assertNull(loaded.getRichTitle());
      assertFalse(write(loaded).contains("richTitle"));

      loaded = readInfo(xml.replace(settings, "").replace(title, title + settings));
      assertEquals(card, loaded.getKpiCard(), "in the other order");
      assertEquals(info.getRichTitle(), loaded.getRichTitle());

      loaded = readInfo(xml.replace(title, title + settings + title));
      assertEquals(card, loaded.getKpiCard(), "both twice");
      assertEquals(info.getRichTitle(), loaded.getRichTitle());
   }

   @Test
   void anEditedTitleIsKept() throws Exception {
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      info.getRichTitle().getCells().get(0).getRuns().add(new TextRun("r1", "mine"));
      TextVSAssemblyInfo loaded = readInfo(write(info));
      assertEquals(info.getRichTitle(), loaded.getRichTitle());
      assertTrue(KpiCardLayouts.isEdited(loaded.getRichTitle(), loaded.getKpiCard()));
   }
}
