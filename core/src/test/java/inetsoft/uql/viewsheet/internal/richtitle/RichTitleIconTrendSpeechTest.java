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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An icon says nothing, a trend its first and last value, and neither is in the flattened text.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleIconTrendSpeechTest {
   private static final XFormatInfo PLAIN = new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0");

   @Test
   void anIconIsSilentWhereverItStands() {
      for(String name : new String[] { "mail", "rocket", "" }) {
         IconRun icon = new IconRun("i", name);
         assertNull(say(points(), icon), "alone");
         assertNull(RichTitleText.flatten(title(icon), format(null)));

         for(int at = 0; at <= 2; at++) {
            List<TitleRun> runs = new ArrayList<>(
               List.of(new TextRun("a", "Revenue "), new TextRun("b", "$42")));
            runs.add(at, icon);
            TitleRun[] all = runs.toArray(new TitleRun[0]);
            assertEquals("Revenue $42", say(points(), all), "at " + at);
            assertEquals("Revenue $42", RichTitleText.flatten(title(all), format(null)));
            assertEquals(List.of("Revenue $42"), RichTitleText.flattenRows(
               title(all), format(null), RunTranslator.NONE));
         }
      }
   }

   // drawn apart from its neighbours, so an author types no space
   @Test
   void aDrawnRunSetsTheNextWordOff() {
      TextRun before = new TextRun("a", "Revenue");
      TextRun after = new TextRun("b", "$42");
      IconRun icon = new IconRun("i", "mail");
      assertEquals("Revenue $42", say(points(), before, icon, after));
      assertEquals("Revenue $42", flat(before, icon, after));
      assertEquals("Revenue trend from 1 to 2 $42", say(points(1d, 2d), before, trend(), after));
      assertEquals("Revenue $42", flat(before, trend(), after));
      assertEquals("Revenue $42", flat(before, icon, trend(), icon, after), "one space");

      assertEquals("Revenue", say(points(), before, icon), "none at an end");
      assertEquals("Revenue", flat(icon, before, trend()));
   }

   @Test
   void aRunThatDrawsNothingSetsNothingOff() {
      TextRun before = new TextRun("a", "Revenue");
      TextRun after = new TextRun("b", "$42");
      IconRun unknown = new IconRun("i", "rocket");
      assertEquals("Revenue$42", say(points(), before, unknown, after));
      assertEquals("Revenue$42", flat(before, unknown, after));
      assertEquals("Revenue$42", say(points(5d), before, trend(), after));
      IconRun hidden = new IconRun("i", "mail");
      hidden.applyScript(TitleProperty.VISIBLE, false);
      assertEquals("Revenue$42", say(points(), before, hidden, after));
      assertEquals("Revenue$42", flat(before, hidden, after));
   }

   @Test
   void aTrendSaysItsFirstAndLastValue() {
      assertEquals("trend from 10 to 30", say(points(10d, 20d, 30d), trend()));
      assertEquals("trend from 10 to 30", say(points(10d, 20d, 30d, null), trend()));
      assertEquals("trend from 10 to 30", say(points(null, 10d, 30d, Double.NaN), trend()));
      assertEquals("trend from 10 to 30", say(points(10d, null, 30d), trend()));
      assertEquals("trend from 7 to 7", say(points(7d, 7d), trend()));
      assertEquals("trend from -5 to 1,200", say(points(-5d, 1200d), trend()));
      assertEquals("Revenue trend from 10 to 30 up", say(
         points(10d, 30d), new TextRun("a", "Revenue"), trend(), new TextRun("b", "up")));
   }

   @Test
   void aTrendThatDrawsNothingSaysNothing() {
      TextRun text = new TextRun("a", "Revenue");

      for(TrendPoints points : Arrays.asList(TrendPoints.NONE, null, points(5d),
                                             points(null, 5d, null)))
      {
         assertNull(say(points, trend()));
         assertEquals("Revenue", say(points, text, trend()));
      }

      assertEquals("Revenue", RichTitleSpeech.sentence(title(text, trend()), format(null)),
                   "the points are the host's to give");
      TrendRun hidden = trend();
      hidden.applyScript(TitleProperty.VISIBLE, false);
      assertEquals("Revenue", say(points(1d, 2d), text, hidden));
   }

   @Test
   void aTrendIsNotInTheFlattenedText() {
      TitleRun[] runs = { new TextRun("a", "Revenue "), trend(), new TextRun("b", "$42") };
      assertEquals("Revenue $42", RichTitleText.flatten(title(runs), format(null)));
      assertNull(RichTitleText.flatten(title(trend()), format(null)));
   }

   @Test
   void theNumbersTakeThePointsFormatElseTheTitles() {
      XFormatInfo thousands = new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0.0K");
      List<Double> values = List.of(41200d, 50000d);
      assertEquals("trend from $41.2 thousand to $50.0 thousand", say(
         new TrendPoints(values, thousands), trend()));
      assertEquals("trend from $41.2 thousand to $50.0 thousand", RichTitleSpeech.sentence(
         title(trend()), format(thousands), RunTranslator.NONE, KeyEntries.NONE,
         new TrendPoints(values, null)));
      assertEquals("trend from 41,200 to 50,000", RichTitleSpeech.sentence(
         title(trend()), format(thousands), RunTranslator.NONE, KeyEntries.NONE,
         new TrendPoints(values, PLAIN)), "the points' own first");
   }

   @Test
   void withoutAFormatTheNumbersReadAsATextRuns() {
      TextRun text = new TextRun("a", "=v");
      text.getValue().setRValue(41200.5);
      String shown = say(points(), text);
      assertEquals("trend from " + shown + " to " + shown, say(
         new TrendPoints(List.of(41200.5, 41200.5), null), trend()));
   }

   @Test
   void theAuthorsSentenceStandsAlone() {
      RichTitle title = title(trend());
      title.setAltTextValue("Revenue is up");
      assertEquals("Revenue is up", RichTitleSpeech.sentence(
         title, format(null), RunTranslator.NONE, KeyEntries.NONE, points(1d, 2d)));
   }

   private static String say(TrendPoints points, TitleRun... runs) {
      return RichTitleSpeech.sentence(title(runs), format(null), RunTranslator.NONE,
                                      KeyEntries.NONE, points);
   }

   private static String flat(TitleRun... runs) {
      return RichTitleText.flatten(title(runs), format(null));
   }

   private static TrendPoints points(Double... values) {
      return new TrendPoints(Arrays.asList(values), PLAIN);
   }

   private static TrendRun trend() {
      return new TrendRun("t", TrendRun.Type.LINE);
   }

   private static VSCompositeFormat format(XFormatInfo info) {
      VSCompositeFormat format = new VSCompositeFormat();

      if(info != null) {
         format.getUserDefinedFormat().setFormat(info.getFormat());
         format.getUserDefinedFormat().setFormatExtent(info.getFormatSpec());
      }

      return format;
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(runs));
      title.getCells().add(cell);
      return title;
   }
}
