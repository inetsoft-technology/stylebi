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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.uql.viewsheet.internal.kpicard.KpiPeriods.Label;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Period;
import inetsoft.uql.viewsheet.internal.richtitle.ShortTexts;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.*;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The card's own texts, from the five catalog files.
 */
@Tag("core")
class KpiCardTextsTest {
   @Test
   void labelsOfUnits() throws Exception {
      Catalog en = catalog(CORE, Locale.US);
      assertEquals("vs previous day", label(en, Label.UNIT, Period.DAY));
      assertEquals("vs previous week", label(en, Label.UNIT, Period.WEEK));
      assertEquals("vs previous month", label(en, Label.UNIT, Period.MONTH));
      assertEquals("vs previous quarter", label(en, Label.UNIT, Period.QUARTER));
      assertEquals("vs previous year", label(en, Label.UNIT, Period.YEAR));
      assertEquals("vs previous period", label(en, Label.RANGE, Period.MONTH));
      assertEquals("vs same day last year", label(en, Label.YEAR_UNIT, Period.DAY));
      assertEquals("vs same week last year", label(en, Label.YEAR_UNIT, Period.WEEK));
      assertEquals("vs same month last year", label(en, Label.YEAR_UNIT, Period.MONTH));
      assertEquals("vs same quarter last year", label(en, Label.YEAR_UNIT, Period.QUARTER));
      assertEquals("vs previous year", label(en, Label.YEAR_UNIT, Period.YEAR));
      assertEquals("vs same period last year", label(en, Label.YEAR_RANGE, Period.MONTH));
      assertNull(KpiCardTexts.compareLabel(en, null, Period.MONTH, 1));
   }

   @Test
   void labelsOfCounts() throws Exception {
      Catalog en = catalog(EN, Locale.US);
      assertEquals("vs previous 7 days", KpiCardTexts.compareLabel(en, Label.COUNT, Period.DAY, 7));
      assertEquals("vs previous 13 weeks", KpiCardTexts.compareLabel(en, Label.COUNT, Period.WEEK, 13));
      assertEquals("vs previous 3 months", KpiCardTexts.compareLabel(en, Label.COUNT, Period.MONTH, 3));
      assertEquals("vs previous day", KpiCardTexts.compareLabel(en, Label.COUNT, Period.DAY, 1));
      assertEquals("vs previous week", KpiCardTexts.compareLabel(en, Label.COUNT, Period.WEEK, 1));
      assertEquals("vs previous month", KpiCardTexts.compareLabel(en, Label.COUNT, Period.MONTH, 1));
   }

   @Test
   void labelsInOtherLanguages() throws Exception {
      Catalog fr = catalog(FR, Locale.FRANCE);
      assertEquals("par rapport aux 13 semaines pr\u00e9c\u00e9dentes",
                   KpiCardTexts.compareLabel(fr, Label.COUNT, Period.WEEK, 13));
      // read without parameters: one apostrophe
      assertEquals("par rapport \u00e0 l'ann\u00e9e pr\u00e9c\u00e9dente", label(fr, Label.UNIT, Period.YEAR));
      assertEquals("\u524d\u306e13\u9031\u9593\u3068\u306e\u6bd4\u8f03",
                   KpiCardTexts.compareLabel(catalog(JA, Locale.JAPAN), Label.COUNT, Period.WEEK, 13));
      assertEquals("\u4e0e\u524d 13 \u5468\u76f8\u6bd4",
                   KpiCardTexts.compareLabel(catalog(ZH, Locale.CHINA), Label.COUNT, Period.WEEK, 13));
   }

   @Test
   void everyLabelIsInEveryLanguage() throws Exception {
      Map<String, Catalog> others = Map.of(
         EN, catalog(EN, Locale.US), FR, catalog(FR, Locale.FRANCE), JA, catalog(JA, Locale.JAPAN),
         ZH, catalog(ZH, Locale.CHINA));
      Catalog core = catalog(CORE, Locale.US);

      for(Label label : Label.values()) {
         for(Period unit : Period.values()) {
            if(label == Label.COUNT && (unit == Period.QUARTER || unit == Period.YEAR)) {
               continue;
            }

            String text = KpiCardTexts.compareLabel(core, label, unit, 999);
            assertFalse(text.contains("{") || text.contains("kpiCard"), text);

            for(Map.Entry<String, Catalog> entry : others.entrySet()) {
               String other = KpiCardTexts.compareLabel(entry.getValue(), label, unit, 999);
               assertFalse(other.contains("{") || other.contains("''") || other.contains("kpiCard"),
                           other);
               assertEquals(label == Label.COUNT, other.contains("999"), other);
               assertEquals(entry.getKey().equals(EN), other.equals(text), other);
            }
         }
      }
   }

   @Test
   void targets() throws Exception {
      Catalog en = catalog(CORE, Locale.US);
      Format format = new DecimalFormat("$#,##0", new DecimalFormatSymbols(Locale.US));
      assertEquals("82% of target $50,000", KpiCardTexts.targetPercent(
         en, 50000, 0.824, format, Locale.US));
      assertEquals("vs target $50,000", KpiCardTexts.targetDifference(en, 50000, format));
      assertNull(KpiCardTexts.targetPercent(en, 0, null, format, Locale.US));
      assertNull(KpiCardTexts.targetPercent(en, null, null, format, Locale.US));
      assertNull(KpiCardTexts.targetDifference(en, null, format));

      Catalog fr = catalog(FR, Locale.FRANCE);
      assertEquals("par rapport \u00e0 l'objectif $50,000", KpiCardTexts.targetDifference(fr, 50000, format));
      assertTrue(KpiCardTexts.targetPercent(fr, 50000, 0.824, format, Locale.FRANCE)
                    .matches("82[\\s\u00a0\u202f]% de l'objectif \\$50,000"));
      assertEquals("\u76ee\u6a19$50,000\u306e82%",
                   KpiCardTexts.targetPercent(
                      catalog(JA, Locale.JAPAN), 50000, 0.824, format, Locale.JAPAN));
      assertEquals("\u76ee\u6807 $50,000 \u7684 82%",
                   KpiCardTexts.targetPercent(
                      catalog(ZH, Locale.CHINA), 50000, 0.824, format, Locale.CHINA));
   }

   /** Each language's own words, with no stray space or preposition where the target was. */
   @Test
   void stepsOfTheTarget() throws Exception {
      Format format = new DecimalFormat("$#,##0", new DecimalFormatSymbols(Locale.US));
      Object[][] cases = {
         { CORE, Locale.US, "82% of target $50K", "82% of target", "vs target $50K", "vs target" },
         { EN, Locale.US, "82% of target $50K", "82% of target", "vs target $50K", "vs target" },
         { FR, Locale.FRANCE, "82_% de l'objectif $50K", "82_% de l'objectif",
           "par rapport \u00e0 l'objectif $50K", "par rapport \u00e0 l'objectif" },
         { JA, Locale.JAPAN, "\u76ee\u6a19$50K\u306e82%", "\u76ee\u6a19\u306e82%",
           "\u76ee\u6a19$50K\u3068\u306e\u6bd4\u8f03", "\u76ee\u6a19\u3068\u306e\u6bd4\u8f03" },
         { ZH, Locale.CHINA, "\u76ee\u6807 $50K \u7684 82%", "\u76ee\u6807\u7684 82%",
           "\u4e0e\u76ee\u6807 $50K \u76f8\u6bd4", "\u4e0e\u76ee\u6807\u76f8\u6bd4" } };

      for(Object[] test : cases) {
         Locale locale = (Locale) test[1];
         Catalog catalog = catalog((String) test[0], locale);
         ShortTexts percent =
            KpiCardTexts.targetPercentTexts(catalog, 50000, 0.824, format, locale);
         String part = NumberFormat.getPercentInstance(locale).format(0.824);
         assertEquals(KpiCardTexts.targetPercent(catalog, 50000, 0.824, format, locale),
                      percent.text());
         assertEquals(List.of(((String) test[2]).replace("82_%", part),
                              ((String) test[3]).replace("82_%", part), part + "\u2026"),
                      percent.steps());
         assertFalse(percent.cut());

         ShortTexts difference = KpiCardTexts.targetDifferenceTexts(catalog, 50000, format);
         assertEquals(KpiCardTexts.targetDifference(catalog, 50000, format), difference.text());
         assertEquals(List.of(test[4], test[5]), difference.steps());
         assertTrue(difference.cut());
      }

      Catalog en = catalog(CORE, Locale.US);
      assertEquals(List.of("vs target"),
                   KpiCardTexts.targetDifferenceTexts(en, 999, format).steps(), "no short form");
      assertNull(KpiCardTexts.targetDifferenceTexts(en, null, format));
      assertNull(KpiCardTexts.targetPercentTexts(en, 0, null, format, Locale.US));
   }

   @Test
   void aLineEndsOnlyBetweenTheWords() throws Exception {
      Format format = new DecimalFormat("USD #,##0 net", new DecimalFormatSymbols(Locale.US));
      assertEquals(List.of(3, 6, 13), KpiCardTexts.targetPercentTexts(
         catalog(CORE, Locale.US), 50000, 0.824, format, Locale.US).breaks());
      // the target stands first
      assertEquals(List.of(2, 17, 19), KpiCardTexts.targetPercentTexts(
         catalog(ZH, Locale.CHINA), 50000, 0.824, format, Locale.CHINA).breaks());
      assertEquals(List.of(), KpiCardTexts.targetPercentTexts(
         catalog(JA, Locale.JAPAN), 50000, 0.824, format, Locale.JAPAN).breaks());
   }

   @Test
   void periods() throws Exception {
      Catalog en = catalog(CORE, Locale.US);
      assertEquals("June 2026", period(en, "2026-06-01", "2026-06-30"));
      assertEquals("Q2 2026", period(en, "2026-04-01", "2026-06-30"));
      assertEquals("2026", period(en, "2026-01-01", "2026-12-31"));
      assertEquals("Jun 10, 2026", period(en, "2026-06-10", "2026-06-10"));
      assertEquals("Jun 10, 2026 \u2013 Jun 20, 2026", period(en, "2026-06-10", "2026-06-20"));
      // two months are no unit
      assertEquals("May 1, 2026 \u2013 Jun 30, 2026", period(en, "2026-05-01", "2026-06-30"));
      assertNull(KpiCardTexts.period(en, null));

      assertEquals("juin 2026", period(catalog(FR, Locale.FRANCE), "2026-06-01", "2026-06-30"));
      Catalog ja = catalog(JA, Locale.JAPAN);
      assertEquals("2026\u5e746\u6708", period(ja, "2026-06-01", "2026-06-30"));
      assertEquals("2026/06/10\uff5e2026/06/20", period(ja, "2026-06-10", "2026-06-20"));
      assertEquals("2026\u5e746\u6708", period(catalog(ZH, Locale.CHINA), "2026-06-01", "2026-06-30"));
   }

   @Test
   void theYearIsTheDatas() throws Exception {
      for(Locale locale : new Locale[] { Locale.of("th", "TH"), Locale.of("ja", "JP", "JP") }) {
         Catalog catalog = catalog(CORE, locale);
         assertTrue(period(catalog, "2026-06-01", "2026-06-30").contains("2026"), locale.toString());
         assertTrue(period(catalog, "2026-01-01", "2026-12-31").contains("2026"), locale.toString());
         assertTrue(period(catalog, "2026-06-10", "2026-06-20").contains("2026"), locale.toString());
      }
   }

   private static String label(Catalog catalog, Label label, Period unit) {
      return KpiCardTexts.compareLabel(catalog, label, unit, 0);
   }

   private static String period(Catalog catalog, String first, String last) {
      return KpiCardTexts.period(
         catalog, DateSpan.ofDays(LocalDate.parse(first), LocalDate.parse(last)));
   }

   /** As the catalog formats: only with parameters. */
   private static Catalog catalog(String file, Locale locale) throws Exception {
      PropertyResourceBundle bundle;

      try(InputStream in = Files.newInputStream(resolve(file))) {
         bundle = new PropertyResourceBundle(in);
      }

      Catalog catalog = mock(Catalog.class);
      when(catalog.getLocale()).thenReturn(locale);
      when(catalog.getString(anyString(), any(Object[].class))).thenAnswer(inv -> {
         String text = bundle.getString(inv.getArgument(0));
         Object[] params = Arrays.copyOfRange(inv.getArguments(), 1, inv.getArguments().length);
         return params.length == 0 ? text : new MessageFormat(text, locale).format(params);
      });
      return catalog;
   }

   /** The working folder of the build is below the module. */
   private static Path resolve(String path) {
      for(Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
         if(Files.exists(dir.resolve(path))) {
            return dir.resolve(path);
         }
      }

      return fail("Not found: " + path);
   }

   private static final String CORE = "core/src/main/resources/inetsoft/util/srinter.properties";
   private static final String EN = "community-examples/localize/srinter_en_US.properties";
   private static final String FR = "community-examples/localize/srinter_fr_FR.properties";
   private static final String JA = "community-examples/localize/srinter_ja_JP.properties";
   private static final String ZH = "community-examples/localize/srinter_zh_CN.properties";
}
