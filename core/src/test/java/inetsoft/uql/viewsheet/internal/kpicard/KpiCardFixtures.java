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

import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.Polarity;
import inetsoft.util.Tool;
import inetsoft.util.XMLSerializable;
import org.w3c.dom.Element;

import java.awt.*;
import java.io.*;
import java.util.Arrays;
import java.util.List;

final class KpiCardFixtures {
   private KpiCardFixtures() {
   }

   /**
    * Settings that are all off their default.
    */
   static KpiCard full() {
      KpiCard card = new KpiCard();
      card.setMode(Mode.ROW);
      card.setLayout(Layout.CENTRED);
      card.setLabel("$(p)");
      card.setUnit(" km]]> & <b>");
      card.setDateField("a 'b' \"c\" <d> 売上");
      card.setPreviousColumn("Prev");
      card.setTargetColumn("Goal");
      card.setComparison(Comparison.LAST_N);
      card.setComparisonUnit(Period.WEEK);
      card.setCount(999);
      card.setThisPeriod(ThisPeriod.DATE);
      card.setDateValue("=new Date()");
      card.setLikeWithLike(false);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setPolarity(Polarity.HIGHER_WORSE);
      card.setCompareLabel("vs plan");
      card.setTargetValue("$(goal)");
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);
      card.setTargetPolarity(Polarity.HIGHER_BETTER);
      card.setTrend(Trend.BARS);
      card.setTrendUnit(Period.QUARTER);
      card.setTrendPoints(366);
      card.setTrendEndDot(false);
      card.setTrendTable("Query1");
      card.setTrendDateField("Day");
      card.setTrendMeasure("Amount");
      card.setTrendAggregate("Average");
      card.setAccent(Color.BLACK);
      card.setStripes(List.of(Side.RIGHT, Side.TOP));
      card.setStripeWidth(12);
      card.setTinted(true);
      card.setIcon("no-such-icon");
      card.setIconCircle(true);
      return card;
   }

   /**
    * A marked text that is a card of the settings.
    */
   static TextVSAssemblyInfo info(KpiCard card, VizMark mark) {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setVizMark(mark);
      info.setPixelSize(new Dimension(220, 100));
      info.setPadding(new Insets(12, 12, 12, 12));
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      return info;
   }

   /**
    * A calculated card with a label, a unit, a comparison and a target.
    */
   static KpiCard compared(Layout layout) {
      KpiCard card = new KpiCard();
      card.setLayout(layout);
      card.setLabel("New MRR");
      card.setUnit("h");
      card.setComparison(Comparison.PREVIOUS_PERIOD);
      card.setTargetValue("50000");
      return card;
   }

   /**
    * The compared card with an icon and a trend.
    */
   static KpiCard pictured(Layout layout) {
      KpiCard card = compared(layout);
      card.setIcon("star");
      card.setTrend(Trend.AREA);
      return card;
   }

   /**
    * Gives the card values and its pieces what their expressions read from them.
    */
   static void run(TextVSAssemblyInfo info, KpiCardData data) {
      info.setCardData(data);

      for(DynamicValue value : info.getRichTitle().getDynamicValues()) {
         String text = value.getDValue();

         if(text != null && text.startsWith("=card.percentChange == null")) {
            value.setRValue(data.percentChange() == null ? null : data.change());
         }
         else if(text != null && text.startsWith("=card.")) {
            value.setRValue(data.get(text.substring(6)));
         }
      }
   }

   static KpiCardData.Builder data() {
      return KpiCardData.builder().value(41200).previous(38800).change(2400)
         .percentChange(0.0619).target(50000).targetChange(-8800).targetPercent(0.824)
         .compareLabel("vs previous month").targetLabel("82% of 50,000")
         .trend(Arrays.asList(30100d, 33500d, null, 38800d, 41200d));
   }

   static String write(XMLSerializable object) {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         object.writeXML(writer);
      }

      return buffer.toString();
   }

   static Element element(String xml) throws Exception {
      return Tool.parseXML(new StringReader(xml)).getDocumentElement();
   }

   static KpiCard read(String xml) throws Exception {
      KpiCard card = new KpiCard();
      card.parseXML(element(xml));
      return card;
   }

   static TextVSAssemblyInfo readInfo(String xml) throws Exception {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.parseXML(element(xml));
      return info;
   }
}
