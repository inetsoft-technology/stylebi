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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.test.dc.DcShape;
import inetsoft.uql.XConstants;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.InputStream;
import java.nio.file.*;
import java.text.MessageFormat;
import java.util.*;

import static inetsoft.uql.viewsheet.internal.DateComparisonPairTest.custom;
import static inetsoft.uql.viewsheet.internal.DateComparisonPairTest.date;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The text that names the period compared with, for every kind of setting.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonLabelTest {
   /** {@code today} is the day of reading; empty means years after the End Date. */
   @ParameterizedTest(name = "{0} end={1} today={2} td={3} inc={4}: {5}")
   @CsvSource(delimiter = ';', textBlock = """
      # shape;         end;        today;      td;  inc; label
      # whole periods
      Y-all-gM;        2021-08-17; ;           off; on;  vs 2020
      Y-all-gM;        2021-08-17; 2021-08-17; off; on;  vs 2020
      Y-all-gM;        2021-08-17; ;           on;  on;  vs 2020 to date
      Y-all-gM;        2021-08-17; ;           off; off; vs 2019
      Q-all-gM;        2021-08-17; ;           off; on;  vs Q2
      Q-all-gM;        2021-08-17; ;           on;  on;  vs Q2 to date
      Q-all-gM;        2021-08-17; ;           off; off; vs Q1
      Q-all-gM;        2021-02-10; ;           off; on;  vs Q4 2020
      Q-all-gM;        2021-02-10; ;           on;  on;  vs Q4 2020 to date
      Q-all-gM;        2021-05-10; ;           off; off; vs Q4 2020
      Q-all-gW;        2021-07-02; ;           off; on;  vs Q1
      Q-all-gM;        2021-07-02; ;           off; on;  vs Q2
      M-all-gD;        2021-08-17; ;           off; on;  vs Jul
      M-all-gD;        2021-08-17; ;           on;  on;  vs Jul to date
      M-all-gD;        2021-08-17; ;           off; off; vs Jun
      M-all-gD;        2021-01-20; ;           off; on;  vs Dec 2020
      M-all-gD;        2021-01-20; ;           off; off; vs Nov
      M-all-gD;        2021-02-20; ;           off; off; vs Dec 2020
      W-all-gD;        2021-08-17; 2021-08-17; off; on;  vs last week
      W-all-gD;        2021-08-17; 2021-08-17; on;  on;  vs last week to date
      W-all-gD;        2021-08-17; 2021-08-17; off; off; vs week of Aug 1
      W-all-gD;        2021-08-17; ;           off; on;  vs week of Aug 8
      W-all-gD;        2021-08-17; ;           on;  on;  vs week of Aug 8 to date
      W-all-gD;        2021-01-04; ;           off; on;  vs week of Dec 27, 2020
      W-all-gD;        2021-01-04; 2021-01-05; off; on;  vs last week
      D-all-gD;        2021-08-17; 2021-08-17; off; on;  vs yesterday
      D-all-gD;        2021-08-17; 2021-08-17; on;  on;  vs yesterday
      D-all-gD;        2021-08-17; 2021-08-17; off; off; vs Aug 15
      D-all-gD;        2021-08-17; 2021-08-18; off; on;  vs Aug 16
      D-all-gD;        2021-08-17; ;           on;  on;  vs Aug 16
      D-all-gD;        2021-01-01; ;           off; on;  vs Dec 31, 2020
      # the interval is the period
      Y-ytd-gM-cY;     2021-08-17; ;           off; on;  vs 2020 to date
      Q-qtd-gM-cQ;     2021-08-17; ;           off; on;  vs Q2 to date
      Q-qtd-gM-cQ;     2021-02-10; ;           off; on;  vs Q4 2020 to date
      M-mtd-gD-cM;     2021-08-17; ;           on;  on;  vs Jul to date
      W-wtd-gD-cW;     2021-08-17; 2021-08-17; off; on;  vs last week to date
      W-wtd-gD-cW;     2021-08-17; ;           off; on;  vs week of Aug 8 to date
      # one interval in each period
      Y-qtd-gM-cY;     2021-08-17; 2021-08-17; off; on;  vs same quarter last year to date
      Y-mtd-gD-cY;     2021-08-17; 2021-08-17; off; on;  vs same month last year to date
      Y-wtd-gD-cY;     2021-08-17; 2021-08-17; off; on;  vs same week last year to date
      Y-sameQ-gM-cY;   2021-08-17; 2021-08-17; off; on;  vs same quarter last year
      Y-sameM-gD-cY;   2021-08-17; 2021-08-17; off; on;  vs same month last year
      Y-sameM-gD-cY;   2021-08-17; 2021-08-17; on;  on;  vs same month last year to date
      Y-sameW-gD-cY;   2021-08-17; 2021-08-17; off; on;  vs same week last year
      Y-sameD-gD-cY;   2021-08-17; 2021-08-17; off; on;  vs same day last year
      Y-sameD-gD-cY;   2021-08-17; 2021-08-17; on;  on;  vs same day last year
      Y-sameM-gD-cY;   2021-08-17; 2021-08-17; off; off; vs same month of 2019
      Y-sameM-gD-cY;   2021-08-17; ;           off; on;  vs same month of 2020
      Y-qtd-gM-cY;     2021-08-17; ;           off; on;  vs same quarter of 2020 to date
      Y-mtd-gD-cY;     2021-08-17; ;           off; on;  vs same month of 2020 to date
      Y-sameD-gD-cY;   2021-08-17; ;           off; on;  vs same day of 2020
      Q-mtd-gD-cQ;     2021-08-17; 2021-08-17; off; on;  vs same month last quarter to date
      Q-wtd-gD-cQ;     2021-08-17; 2021-08-17; off; on;  vs same week last quarter to date
      Q-sameM-gD-cQ;   2021-03-31; 2021-03-31; off; on;  vs same month last quarter
      Q-sameW-gD-cQ;   2021-03-31; 2021-03-31; off; on;  vs same week last quarter
      Q-sameD-gD-cQ;   2021-03-31; 2021-03-31; off; on;  vs same day last quarter
      Q-sameM-gD-cQ;   2021-03-31; ;           off; on;  vs same month of Q4 2020
      Q-sameW-gD-cQ;   2021-08-17; ;           off; on;  vs same week of Q2
      Q-sameM-gW-cQ;   2021-07-02; 2021-07-02; off; on;  vs same month of Q1
      M-wtd-gD-cM;     2021-08-17; 2021-08-17; off; on;  vs same week last month to date
      M-sameW-gD-cM;   2021-08-17; 2021-08-17; off; on;  vs same week last month
      M-sameD-gD-cM;   2021-08-17; 2021-08-17; off; on;  vs same day last month
      M-sameD-gD-cM;   2021-01-20; ;           off; on;  vs same day of Dec 2020
      W-sameD-gD-cW;   2021-08-17; 2021-08-17; off; on;  vs same day last week
      W-sameD-gD-cW;   2021-08-17; ;           off; on;  vs same day in the week of Aug 8
      # several intervals in each period
      Y-sameM-gM-cQ;   2021-08-17; 2021-08-17; off; on;  vs 2020
      Y-sameM-gM-cQ;   2021-08-17; 2021-08-17; on;  on;  vs 2020
      Y-qtd-gM-cQ;     2021-08-17; 2021-08-17; off; on;  vs 2020
      Y-sameD-gD-cW;   2021-08-17; 2021-08-17; off; on;  vs 2020
      Q-mtd-gD-cM;     2021-08-17; ;           off; on;  vs Q2
      Q-sameW-gD-cM;   2021-02-10; ;           off; on;  vs Q4 2020
      M-wtd-gD-cW;     2021-08-17; ;           off; on;  vs Jul
      M-sameD-gD-cW;   2021-01-20; ;           off; on;  vs Dec 2020
      """)
   void namesThePeriodComparedWith(String shape, String end, String today, String toDate,
                                   String inclusive, String label)
   {
      DateComparisonInfo dc = DcShape.byId(shape).toInfo(
         end, "on".equals(toDate), "on".equals(inclusive), DateComparisonInfo.VALUE, 2, true);
      Date now = today == null ? LATER : date(today);

      assertEquals(label, label(dc, now));
   }

   @Test
   void weeksStartOnTheConfiguredDay() {
      DateComparisonInfo dc = DcShape.byId("W-all-gD")
         .toInfo("2021-08-15", false, true, DateComparisonInfo.VALUE, 2, true);

      assertEquals("vs week of Aug 8", WeekStartUtil.withWeekStart("sunday", () -> label(dc, LATER)));
      assertEquals("vs week of Aug 2", WeekStartUtil.withWeekStart("monday", () -> label(dc, LATER)));
      // Monday Aug 16 begins a new week only where weeks start on Monday
      Date monday = date("2021-08-16");
      assertEquals("vs last week", WeekStartUtil.withWeekStart("sunday", () -> label(dc, monday)));
      assertEquals("vs week of Aug 2", WeekStartUtil.withWeekStart("monday", () -> label(dc, monday)));
   }

   @Test
   void customRangesShowTheEarlierRangesDates() {
      assertEquals("vs Aug 1, 2020 \u2013 Aug 17, 2020", label(custom(new String[][] {
         { "2020-08-01", "2020-08-17" }, { "2021-08-01", "2021-08-17" } }), LATER));
      assertEquals("vs Dec 27, 2020 \u2013 Jan 4, 2021", label(custom(new String[][] {
         { "2021-06-01", "2021-07-31" }, { "2020-12-27", "2021-01-04" },
         { "2020-01-01", "2020-01-31" } }), LATER));
      assertEquals("vs Aug 17, 2020", label(custom(new String[][] {
         { "2020-08-17", "2020-08-17" }, { "2021-08-17", "2021-08-17" } }), LATER));
      assertNull(label(custom(new String[][] { { "2021-08-01", "2021-08-17" } }), LATER));
   }

   /** An interval with a context finer than its period isn't applied, so it isn't named. */
   @Test
   void anIntervalThatIsNotAppliedIsNotNamed() {
      DcShape shape = new DcShape(XConstants.WEEK_DATE_GROUP, DateComparisonInfo.WEEK_TO_DATE,
                                  DateComparisonInfo.DAY, XConstants.YEAR_DATE_GROUP);
      DateComparisonInfo dc = shape.toInfo("2021-08-17", false, true, DateComparisonInfo.VALUE, 2,
                                           true);

      assertEquals("vs week of Aug 8", label(dc, LATER));
   }

   @Test
   void theCountAndTheOptionDoNotChangeTheLabel() {
      for(int preCount : new int[] { 1, 2, 3, 5 }) {
         for(int option : new int[] { DateComparisonInfo.VALUE, DateComparisonInfo.PERCENT_VALUE }) {
            assertEquals("vs Q2", label(DcShape.byId("Q-all-gM").toInfo(
               "2021-08-17", false, true, option, preCount, true), LATER));
         }
      }
   }

   /** Every setting of the dialog gives a finished text in every language. */
   @Test
   void everyShapeHasALabelInEveryLanguage() throws Exception {
      Map<Locale, Catalog> catalogs = new LinkedHashMap<>();
      catalogs.put(Locale.US, catalog("en_US"));
      catalogs.put(Locale.FRANCE, catalog("fr_FR"));
      catalogs.put(Locale.JAPAN, catalog("ja_JP"));
      catalogs.put(Locale.CHINA, catalog("zh_CN"));
      int checked = 0;

      for(DcShape shape : DcShape.all()) {
         for(Date now : new Date[] { LATER, date("2021-01-20") }) {
            for(boolean toDate : new boolean[] { false, true }) {
               DateComparisonInfo dc = shape.isCustom() ? custom(new String[][] {
                  { "2020-08-01", "2020-08-17" }, { "2021-08-01", "2021-08-17" } }) :
                  shape.toInfo("2021-01-20", toDate, true, DateComparisonInfo.VALUE, 2, true);

               for(Map.Entry<Locale, Catalog> entry : catalogs.entrySet()) {
                  String label =
                     DateComparisonLabel.getLabel(dc, entry.getValue(), entry.getKey(), now);
                  assertTrue(label != null && !label.contains("null") && !label.contains("{") &&
                             !label.contains("<") && !label.contains("date.comparison"),
                             () -> shape + " " + entry.getKey() + ": " + label);
                  checked++;
               }
            }
         }
      }

      assertEquals(111 * 4 * 4, checked);
   }

   @Test
   void theWholePhraseIsTranslated() throws Exception {
      Catalog fr = catalog("fr_FR");
      Catalog ja = catalog("ja_JP");
      Catalog zh = catalog("zh_CN");
      Date today = date("2021-01-20");

      assertEquals("vs T4 2020", label("Q-all-gM", fr, Locale.FRANCE, today));
      assertEquals("vs d\u00e9c. 2020", label("M-all-gD", fr, Locale.FRANCE, today));
      assertEquals("vs m\u00eame mois l'an dernier",
                   label("Y-sameM-gD-cY", fr, Locale.FRANCE, today));
      assertEquals("vs semaine du 27 d\u00e9c. 2020", DateComparisonLabel.getLabel(
         info("W-all-gD", "2021-01-04"), fr, Locale.FRANCE, LATER));
      assertEquals("\u5bf9\u6bd4 2020\u5e748\u67081\u65e5 \u2013 2020\u5e748\u670817\u65e5",
                   DateComparisonLabel.getLabel(custom(new String[][] {
                      { "2020-08-01", "2020-08-17" }, { "2021-08-01", "2021-08-17" } }),
                      zh, Locale.CHINA, LATER));
      assertEquals("vs hier", label("D-all-gD", fr, Locale.FRANCE, today));
      assertEquals("2020\u5e74\u7b2c4\u56db\u534a\u671f\u3068\u306e\u6bd4\u8f03",
                   label("Q-all-gM", ja, Locale.JAPAN, today));
      assertEquals("2020\u5e7412\u6708\u3068\u306e\u6bd4\u8f03",
                   label("M-all-gD", ja, Locale.JAPAN, today));
      assertEquals("\u6628\u5e74\u306e\u540c\u6708\u3068\u306e\u6bd4\u8f03",
                   label("Y-sameM-gD-cY", ja, Locale.JAPAN, today));
      assertEquals("\u5bf9\u6bd4 2020\u5e74\u7b2c4\u5b63\u5ea6",
                   label("Q-all-gM", zh, Locale.CHINA, today));
      assertEquals("\u5bf9\u6bd4\u4e0a\u5468", label("W-all-gD", zh, Locale.CHINA, today));
   }

   /** The chart's axes and the dialog count Gregorian years in every locale. */
   @Test
   void yearsAreGregorian() {
      Locale old = Locale.getDefault(Locale.Category.FORMAT);
      Locale[] locales = { Locale.of("th", "TH"), Locale.of("th", "TH", "TH"),
                           Locale.of("ja", "JP", "JP"), Locale.JAPAN };

      try {
         for(Locale locale : locales) {
            Locale.setDefault(Locale.Category.FORMAT, locale);

            for(DateComparisonInfo dc : new DateComparisonInfo[] {
               info("Y-all-gM"), info("Q-all-gM"), info("M-all-gD"), info("W-all-gD", "2021-01-04"),
               custom(new String[][] { { "2020-08-01", "2020-08-17" },
                                       { "2021-08-01", "2021-08-17" } }) })
            {
               String label = DateComparisonLabel.getLabel(dc, Catalog.getCatalog(), locale, LATER);
               assertTrue(label.contains("2020"), () -> locale + ": " + label);
            }
         }
      }
      finally {
         Locale.setDefault(Locale.Category.FORMAT, old);
      }
   }

   /** A customer's own catalog can hold anything, and an older one lacks the patterns. */
   @ParameterizedTest
   @NullSource
   @ValueSource(strings = { "", " ", "foo", "'", "]y", "{0}", "HH:mm", "zzz", "MMM d, y z", "y#",
                            "date.comparison.versus.pattern.month", "MMMMMMMMM" })
   void aPatternThatDoesNotWorkFallsBack(String pattern) throws Exception {
      Catalog shipped = catalog("en_US");
      Catalog catalog = mock(Catalog.class);
      when(catalog.getString(anyString(), any(Object[].class))).thenAnswer(call -> {
         String key = call.getArgument(0);
         return !key.contains(".pattern.") ? shipped.getString(
            key, Arrays.copyOfRange(call.getArguments(), 1, call.getArguments().length)) :
            pattern != null && pattern.startsWith("date.") ? key : pattern;
      });
      Date now = date("2021-01-20");

      assertEquals("vs 2020", label("Y-all-gM", catalog, Locale.US, now));
      assertEquals("vs Dec 2020", label("M-all-gD", catalog, Locale.US, now));
      assertEquals("vs Dec 2020", label("M-all-gD", catalog, null, now));
      assertEquals("vs Jul", DateComparisonLabel.getLabel(info("M-all-gD", "2021-08-17"), catalog,
                                                          Locale.US, LATER));
      assertEquals("vs week of Aug 8", DateComparisonLabel.getLabel(
         info("W-all-gD", "2021-08-17"), catalog, Locale.US, LATER));
      assertEquals("vs week of Dec 27, 2020", DateComparisonLabel.getLabel(
         info("W-all-gD", "2021-01-04"), catalog, Locale.US, LATER));
   }

   private static DateComparisonInfo info(String shape) {
      return info(shape, "2021-01-20");
   }

   private static DateComparisonInfo info(String shape, String end) {
      return DcShape.byId(shape).toInfo(end, false, true, DateComparisonInfo.VALUE, 2, true);
   }

   private static String label(String shape, Catalog catalog, Locale locale, Date now) {
      return DateComparisonLabel.getLabel(info(shape), catalog, locale, now);
   }

   private static String label(DateComparisonInfo dc, Date now) {
      return DateComparisonLabel.getLabel(dc, Catalog.getCatalog(), Locale.US, now);
   }

   /** A catalog that reads one of the shipped translations, which aren't on the class path. */
   static Catalog catalog(String locale) throws Exception {
      Path path = Path.of(System.getProperty("basedir")).resolve(
         "../community-examples/localize/srinter_" + locale + ".properties");
      PropertyResourceBundle bundle;

      try(InputStream input = Files.newInputStream(path)) {
         bundle = new PropertyResourceBundle(input);
      }

      Catalog catalog = mock(Catalog.class);
      when(catalog.getString(anyString(), any(Object[].class))).thenAnswer(call -> {
         Object[] params = Arrays.copyOfRange(call.getArguments(), 1, call.getArguments().length);
         String text = bundle.getString(call.getArgument(0));
         return params.length == 0 ? text : MessageFormat.format(text, params);
      });

      return catalog;
   }

   private static final Date LATER = date("2026-12-22");
}
