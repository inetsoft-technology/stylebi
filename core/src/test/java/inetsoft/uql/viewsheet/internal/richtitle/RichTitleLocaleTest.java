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

import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.composition.execution.RichTitleTestHost.CardInfo;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.text.SimpleDateFormat;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Numbers and dates are written in the host's locale wherever a title is drawn or read, and in
 * the server's when the host names none.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleLocaleTest {
   private static final Date DATE = new Date(1_766_414_400_000L);
   private static final String DAY = "EEEE d MMMM yyyy";
   private Locale server;

   @BeforeEach
   void keepLocale() {
      server = Locale.getDefault();
   }

   @AfterEach
   void restoreLocale() {
      Locale.setDefault(server);
   }

   @Test
   void theHostsLocaleIsUsedWhateverTheServers() {
      for(Locale own : List.of(Locale.US, Locale.GERMANY)) {
         for(Locale host : List.of(Locale.US, Locale.GERMANY)) {
            Locale.setDefault(own);
            assertTitle(host, host);
         }

         Locale.setDefault(own);
         assertTitle(null, own);
      }
   }

   private static void assertTitle(Locale host, Locale expected) {
      boolean german = Locale.GERMANY.equals(expected);
      String value = german ? "41.200,5" : "41,200.5";
      String change = german ? "+1.234,5" : "+1,234.5";
      String badge = german ? "-9.876,5" : "-9,876.5";
      String day = new SimpleDateFormat(DAY, expected).format(DATE);
      CardInfo card = card(host);

      assertEquals(value + change + badge + day, drawn(card.resolveRichTitle(1000)));
      ResolvedRun info = runs(card.resolveRichTitle(1000)).stream()
         .filter(run -> run.getLabel() != null).findFirst().orElseThrow();
      assertEquals(value + change, info.getLabel(), "what the info symbol is about");
      assertEquals(german ? "41,2K" : "41.2K", runs(card.resolveRichTitle(10)).get(0).getText());

      String flat = value + change + " " + badge + " " + day;
      assertEquals(List.of(flat), card.getRichTitleLines());
      assertEquals(flat, card.getScriptTitle());
      String trend = german ? "trend from 10,5 to 1.200,0" : "trend from 10.5 to 1,200.0";
      assertEquals(flat + " " + trend, card.getSpokenTitle());
      assertEquals(flat + " " + trend, card.getScriptSpokenTitle());
   }

   // a value, a signed change, an info symbol, a badge, a date and a trend
   private static CardInfo card(Locale locale) {
      TextRun value = number("v", 41200.5);
      value.setValueRun(true);
      TextRun change = number("c", 1234.5);
      change.setSigned(true);
      BadgeRun badge = new BadgeRun("b", "=b");
      badge.getValue().setRValue(-9876.5);
      badge.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0"));
      TextRun date = new TextRun("d", "=d");
      date.getValue().setRValue(DATE);
      date.setFormat(new XFormatInfo(XConstants.DATE_FORMAT, DAY));
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("About");
      CardInfo card = new CardInfo(RichTitleTestHost.title(
         value, change, info, badge, date, new TrendRun("t", TrendRun.Type.LINE)));
      card.locale = locale;
      card.points = new TrendPoints(
         List.of(10.5, 1200d), new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0"));
      return card;
   }

   @Test
   void aUnitWordAndATitleRunFollowTheLocale() {
      TextRun title = number("title", 41200);
      title.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0K"));
      CardInfo card = new CardInfo(RichTitleTestHost.title(title));
      card.locale = Locale.GERMANY;
      assertEquals("41,2 thousand", card.getSpokenTitle());
      assertEquals("41,2K", card.getScriptTitle());
   }

   @Test
   void theTitlesFormatIsReadInTheLocaleToo() {
      TextRun value = number("v", 41200.5);
      value.setFormat(null);
      value.setValueRun(true);
      CardInfo card = new CardInfo(RichTitleTestHost.title(
         value, new TrendRun("t", TrendRun.Type.LINE)));
      card.points = new TrendPoints(List.of(1d, 2d), null);
      VSCompositeFormat format = card.getRichTitleFormat().clone();
      format.getUserDefinedFormat().setFormat(XConstants.DECIMAL_FORMAT);
      format.getUserDefinedFormat().setFormatExtent("#,##0.0");
      card.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, format);
      card.locale = Locale.GERMANY;
      assertEquals("41.200,5", card.getScriptTitle());
      assertEquals("41.200,5 trend from 1,0 to 2,0", card.getSpokenTitle());
      assertEquals("41,2K", drawn(card.resolveRichTitle(20)));
   }

   @Test
   void aNumberLeftWithoutItsIconKeepsTheLocale() {
      TextRun value = number("v", 41200.5);
      value.setValueRun(true);
      BadgeRun badge = new BadgeRun("b", "=b");
      badge.getValue().setRValue(-9876.5);
      badge.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0"));

      for(TitleRun run : List.of(value, badge)) {
         CardInfo card = new CardInfo(RichTitleTestHost.title(new IconRun("i", "mail"), run));
         card.locale = Locale.GERMANY;
         card.wholeValues = true;
         List<String> alone = new ArrayList<>();

         for(int width = 200; width > 0; width--) {
            List<ResolvedRun> runs = runs(card.resolveRichTitle(width));

            if(runs.size() == 1 && !alone.contains(runs.get(0).getText())) {
               alone.add(runs.get(0).getText());
            }
         }

         if(run == value) {
            assertEquals(List.of("41,2K", RichTitleLayout.ELLIPSIS), alone.stream()
               .filter(text -> !text.equals("41.200,5")).toList());
         }
         else {
            assertEquals("-9.876,5", alone.get(0));
            assertTrue(alone.stream().skip(1).allMatch(
               text -> "-9.876,5".startsWith(text.replace(RichTitleLayout.ELLIPSIS, ""))));
         }
      }
   }

   @Test
   void aNumberWithoutAFormatIsThePlainOne() {
      TextRun value = new TextRun("v", "=v");
      value.getValue().setRValue(41200.5);
      value.setValueRun(true);
      CardInfo card = new CardInfo(RichTitleTestHost.title(value));
      String plain = card.getSpokenTitle();
      assertEquals("41200.5", plain);
      card.locale = Locale.GERMANY;
      assertEquals(plain, card.getSpokenTitle());
      assertEquals("41.2K", drawn(card.resolveRichTitle(20)));
   }

   @Test
   void twoViewersOfOneTitleGetTheirOwnLayouts() {
      CardInfo card = card(Locale.US);
      ResolvedRichTitle american = card.resolveRichTitle(1000);
      card.locale = Locale.GERMANY;
      ResolvedRichTitle german = card.resolveRichTitle(1000);
      assertTrue(drawn(german).startsWith("41.200,5"));
      card.locale = Locale.US;
      assertSame(american, card.resolveRichTitle(1000), "both are kept");
   }

   @Test
   void aTranslatorKeepsItsTextsInALocale() {
      RunTranslator texts = Map.of("Run.a", "Umsatz")::get;
      assertNull(texts.getLocale());
      assertSame(texts, texts.in(null));
      RunTranslator german = texts.in(Locale.GERMANY);
      assertEquals(Locale.GERMANY, german.getLocale());
      assertEquals("Umsatz", german.translate("Run.a"));
      assertNull(german.translate("Run.b"));
      assertSame(german, german.in(null));

      // for a host that reads a run's format itself
      assertEquals("1,5", RichTitleText.runFormat(number("a", 0), null, german).format(1.5));
      Locale.setDefault(Locale.US);
      assertEquals("1.5", RichTitleText.runFormat(number("a", 0), null).format(1.5));
      assertEquals("1.5", RichTitleText.runFormat(number("a", 0), null, null).format(1.5));
   }

   private static TextRun number(String id, double value) {
      TextRun run = new TextRun(id, "=" + id);
      run.getValue().setRValue(value);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0"));
      return run;
   }

   private static List<ResolvedRun> runs(ResolvedRichTitle title) {
      return title.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream()).toList();
   }

   private static String drawn(ResolvedRichTitle title) {
      return String.join("", runs(title).stream().map(ResolvedRun::getText).toList());
   }
}
