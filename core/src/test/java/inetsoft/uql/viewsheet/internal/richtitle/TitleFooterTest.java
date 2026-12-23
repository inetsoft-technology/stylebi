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

import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.util.TimeZone;

import static inetsoft.uql.viewsheet.internal.richtitle.FooterFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What a footer draws and how tall it is, with a measurer of fixed sizes: a character is half
 * its font size wide, a line four pixels taller than its font.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TitleFooterTest {
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final DataTime TIME = DataTime.of(1_766_414_400_000L);

   @Test
   void theLookIsTheTitlesSmallerPlainAndMuted() {
      VSCompositeFormat title = titleFormat(new Font("Dialog", Font.BOLD | Font.ITALIC, 16));
      title.getUserDefinedFormat().setForeground(Color.RED);
      title.getUserDefinedFormat().setFormat(XConstants.DECIMAL_FORMAT);
      title.getUserDefinedFormat().setFormatExtent("#,##0.00");

      VSCompositeFormat light = TitleFooter.format(title, false);

      assertEquals("Dialog", light.getFont().getName());
      assertEquals(Font.PLAIN, light.getFont().getStyle());
      assertEquals(14, light.getFont().getSize());
      assertEquals(new Color(0x646464), light.getForeground());
      assertEquals(new Color(0xA8A5AD), TitleFooter.format(title, true).getForeground());
      assertNull(light.getFormat());
      assertNull(light.getFormatExtent());
      assertEquals(XConstants.DECIMAL_FORMAT, title.getFormat(), "the title keeps its own");
      assertEquals(Color.RED, title.getForeground());
   }

   @Test
   void theDesignFormatOfTheTitleIsLeftOutToo() {
      VSCompositeFormat title = titleFormat(new Font("Dialog", Font.BOLD, 12));
      title.getUserDefinedFormat().setFormatValue(XConstants.PERCENT_FORMAT);
      title.getUserDefinedFormat().setFormatExtentValue("#%");

      assertNull(TitleFooter.format(title, false).getFormat());
      assertNull(TitleFooter.format(title, false).getFormatExtent());
      assertEquals("12", drawn(layout(texts("12"), title, 200, 100, TIME)));
   }

   @Test
   void theFontIsAtLeastNineAndScalesWithThePrint() {
      VSCompositeFormat small = titleFormat(new Font("Dialog", Font.BOLD, 8));
      assertEquals(9, TitleFooter.format(small, false).getFont().getSize());

      VSCompositeFormat title = titleFormat(new Font("Dialog", Font.BOLD, 12));
      title.setRScaleFont(2);
      assertEquals(20, TitleFooter.format(title, false).getFont().getSize(), "2 x 10");
      assertEquals(9, TitleFooter.format(null, false).getFont().getSize(), "no title format");
   }

   @Test
   void aRowSitsAtBothEndsAndTheHeightIsItsLines() {
      ResolvedRichTitle footer = layout(twoRows(), 400, 100, TIME);

      // font 10: lines of 14, with 4 between them
      assertEquals(32, footer.getLaneHeight());
      assertEquals(0, footer.getOffsetY());
      ResolvedCell end = footer.getCells().get(1);
      ResolvedLine line = end.getLines().get(0);
      assertEquals(400, end.getX() + line.getX() + line.getWidth(), "ends at the right");
      assertEquals(0, footer.getCells().get(0).getX() + footer.getCells().get(0).getLines().get(0)
         .getX(), "starts at the left");
      assertEquals("1-2h is the largest bucket|Source: sessions\n" +
                   "Forecast if nothing changes.|" + shown(TIME), drawn(footer));
   }

   @Test
   void theBandIncludesItsGapAndDropsTheFooterWhole() {
      assertNotNull(layout(twoRows(), 400, 36, TIME), "32 and a gap of 4");
      assertNull(layout(twoRows(), 400, 35, TIME));
      assertNull(layout(twoRows(), 400, 17, TIME), "one row would fit, but not both");
      assertNull(layout(twoRows(), 400, -20, TIME));
      assertNull(layout(twoRows(), 0, 100, TIME));
      assertNull(layout(null, 400, 100, TIME));
   }

   @Test
   void nothingToShowIsNoFooter() {
      assertNull(layout(empty(0), 400, 100, TIME));
      assertNull(layout(empty(2), 400, 100, TIME));
      RichTitle hidden = texts("=x");
      hidden.getRuns().get(0).setHideWhenEmpty(true);
      hidden.getRuns().forEach(run -> ((TextRun) run).getValue().setRValue(null));
      // an unevaluated expression has no value
      assertNull(layout(hidden, 400, 100, TIME));
   }

   @Test
   void anEmptyRowTakesNoHeight() {
      RichTitle footer = empty(2);
      add(footer, 0, 1, new TextRun("r1", "Source: sessions"));

      ResolvedRichTitle resolved = layout(footer, 400, 100, TIME);

      assertEquals(14, resolved.getLaneHeight());
      ResolvedCell cell = resolved.getCells().get(0);
      assertEquals(400, cell.getX() + cell.getLines().get(0).getX() +
                   cell.getLines().get(0).getWidth());
   }

   @Test
   void theTimeIsShownWithItsZone() {
      TimeZone zone = TimeZone.getDefault();
      ResolvedRichTitle footer = layout(updated(), 600, 100, TIME);
      String text = drawn(footer);

      assertEquals("Source: Billing|Updated " + shown(TIME), text);
      assertTrue(text.matches("(?s).*Updated \\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d \\S+"), text);
      assertTrue(text.endsWith(zone.getDisplayName(
         zone.inDaylightTime(new java.util.Date(TIME.millis())), TimeZone.SHORT)), text);
   }

   @Test
   void anAuthorsFormatIsUsedAsTyped() {
      RichTitle footer = updated();
      ((TextRun) footer.getRun("r2")).setFormat(
         new XFormatInfo(XConstants.TIMEINSTANT_FORMAT, "yyyy"));
      assertEquals("Source: Billing|Updated 2025", drawn(layout(footer, 600, 100, TIME)));

      ((TextRun) footer.getRun("r2")).setFormat(
         new XFormatInfo(XConstants.TIMEINSTANT_FORMAT, "bad pattern {{"));
      assertDoesNotThrow(() -> layout(footer, 600, 100, TIME));
   }

   @Test
   void noTimeShowsTheMissingTextAndAPendingOneNothing() {
      assertEquals("Source: Billing|Updated \u2014",
                   drawn(layout(updated(), 600, 100, DataTime.NONE)));
      assertEquals("Source: Billing|Updated \u00a0",
                   drawn(layout(updated(), 600, 100, DataTime.PENDING)));
      RichTitle footer = updated();
      ((TextRun) footer.getRun("r2")).setNullText("n/a");
      footer.getRun("r2").setHideWhenEmpty(true);
      assertEquals("Source: Billing|Updated n/a", drawn(layout(footer, 600, 100, DataTime.NONE)));
   }

   @Test
   void anUnknownSourceShowsTheMissingText() {
      RichTitle footer = updated();
      ((TextRun) footer.getRun("r2")).setSource("lastSeen");
      assertEquals("Source: Billing|Updated \u2014", drawn(layout(footer, 600, 100, TIME)));
   }

   // a time of any length, at any width, takes the height reserved before it was known
   @Test
   void theTimeNeverChangesTheHeight() {
      RichTitle longest = updated();
      ((TextRun) longest.getRun("r2")).setFormat(new XFormatInfo(
         XConstants.TIMEINSTANT_FORMAT, "EEEE, d MMMM yyyy 'at' HH:mm:ss.SSS zzzz"));
      RichTitle wraps = updated();
      wraps.getCells().forEach(cell -> cell.setMaxLines(2));
      ((TextRun) wraps.getRun("r1")).setValue("Source: subscriptions, events and sessions");
      RichTitle narrow = twoRows();
      narrow.getCells().forEach(cell -> cell.setHideWhenNarrow(true));
      RichTitle noText = updated();
      ((TextRun) noText.getRun("r2")).setNullText("");
      RichTitle alone = empty(1);
      add(alone, 0, 1, time("r2"));
      ((TextRun) alone.getRun("r2")).setNullText("");

      for(RichTitle footer : new RichTitle[] { updated(), longest, wraps, narrow, noText, alone }) {
         for(int width = 40; width <= 800; width += 5) {
            int height = layout(footer, width, 1000, DataTime.PENDING).getLaneHeight();
            assertEquals(height, layout(footer, width, 1000, TIME).getLaneHeight(), "" + width);
            assertEquals(height, layout(footer, width, 1000, DataTime.NONE).getLaneHeight(),
                         "" + width);
            assertTrue(layout(footer, width, 1000, TIME).getContentHeight() <= height,
                       "nothing is cut at " + width);
         }
      }
   }

   @Test
   void onlyOneRowWithoutATimeMayWrap() {
      RichTitle one = texts("Source: subscriptions, events and sessions");
      one.getCell(0, 0).setMaxLines(2);
      assertEquals(28, layout(one, 150, 1000, TIME).getLaneHeight(), "two lines");
      assertEquals(14, layout(one, 600, 1000, TIME).getLaneHeight(), "it fits on one");

      RichTitle two = twoRows();
      two.getCells().forEach(cell -> cell.setMaxLines(2));
      assertEquals(32, layout(two, 150, 1000, TIME).getLaneHeight(), "a line a row");
   }

   @Test
   void neverMoreThanTwoLines() {
      RichTitle many = empty(5);

      for(int i = 0; i < 5; i++) {
         add(many, i, 0, new TextRun("r" + i, "Row " + i));
      }

      assertEquals("Row 0\nRow 1", drawn(layout(many, 400, 1000, TIME)));

      RichTitle breaks = texts("a", "b", "c");
      breaks.getRuns().forEach(run -> run.setBreakBefore(true));
      assertEquals("abc", drawn(layout(breaks, 400, 1000, TIME)));
      assertEquals(14, layout(breaks, 400, 1000, TIME).getLaneHeight());
   }

   @Test
   void whatAFooterDoesNotShowIsLeftOutButKept() {
      RichTitle footer = texts("Source");
      add(footer, 0, 0, new BadgeRun("r2", "Late"));
      add(footer, 0, 0, new SymbolRun("r3", SymbolShape.INFO));
      add(footer, 0, 0, new KeyRun("r4"));
      add(footer, 0, 0, new ProgressRun("r5", "1", "2"));
      add(footer, 0, 0, new SymbolRun("r6", SymbolShape.UP));
      CellBox box = new CellBox();
      box.setBackground(RunColor.tone(Tone.GOOD));
      footer.getCell(0, 0).setBox(box);
      footer.getRun("r1").setForeground(RunColor.series(SeriesKey.measure("Sum(Sales)")));
      RichTitle stored = footer.clone();

      ResolvedCell cell = layout(footer, 600, 100, TIME).getCells().get(0);

      assertEquals(2, cell.getLines().get(0).getRuns().size(), "the text and the arrow");
      assertEquals(SymbolShape.UP, cell.getLines().get(0).getRuns().get(1).getShape());
      assertNull(cell.getBackgroundColor());
      assertEquals(2, TitleFooter.runtime(footer, TIME).getRuns().size());
      assertEquals(Tone.MUTED.ink(false), cell.getLines().get(0).getRuns().get(0).getAwtColor());
      assertEquals(stored, footer);
      assertEquals(write(stored), write(footer));
   }

   @Test
   void aRunKeepsItsOwnLook() {
      RichTitle footer = texts("Source", "Late");
      footer.getRun("r2").setFont(new Font("Dialog", Font.BOLD, 20));
      footer.getRun("r2").setForeground(RunColor.fixed(Color.BLUE));

      ResolvedRichTitle resolved = layout(footer, 600, 100, TIME);

      assertEquals(24, resolved.getLaneHeight(), "the largest font");
      assertEquals(Color.BLUE, resolved.getCells().get(0).getLines().get(0).getRuns().get(1)
         .getAwtColor());
   }

   @Test
   void aLongTextIsCutWithinTheWidth() {
      for(String text : new String[] { "word ".repeat(60).trim(), "w".repeat(100) }) {
         for(int lines = 1; lines <= 2; lines++) {
            RichTitle footer = texts(text);
            footer.getCell(0, 0).setMaxLines(lines);

            ResolvedRichTitle resolved = layout(footer, 200, 100, TIME);
            ResolvedCell cell = resolved.getCells().get(0);

            assertTrue(cell.getLines().size() <= lines);
            assertTrue(drawn(resolved).endsWith("\u2026"), drawn(resolved));
            cell.getLines().forEach(line -> assertTrue(line.getWidth() <= 200));
         }
      }
   }

   @Test
   void theSentenceIsTheTextWithTheTime() {
      assertEquals("Source: Billing, Updated " + shown(TIME), spoken(updated(), TIME));
      assertEquals("Source: Billing, Updated", spoken(updated(), DataTime.PENDING));
      assertNull(spoken(empty(1), TIME));
      RichTitle alone = empty(1);
      add(alone, 0, 0, time("r1"));
      assertNull(spoken(alone, DataTime.PENDING));
      RichTitle alt = updated();
      alt.setAltTextValue("Billing data");
      assertEquals("Billing data", spoken(alt, TIME));
   }

   @Test
   void translationsAreReadThroughTheTranslator() {
      RunTranslator tr = child -> "Run.r1".equals(child) ? "Quelle" :
         "NullText.r2".equals(child) ? "unbekannt" : null;
      ResolvedRichTitle footer = TitleFooter.layout(
         updated(), format(), 600, 100, false, DataTime.NONE, tr, M, new ResolvedTitleCache());
      assertEquals("Quelle|Updated unbekannt", drawn(footer));
   }

   private static String shown(DataTime time) {
      return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm ").format(
         ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(time.millis()),
                                 ZoneId.systemDefault())) +
         TimeZone.getDefault().getDisplayName(
            TimeZone.getDefault().inDaylightTime(new java.util.Date(time.millis())),
            TimeZone.SHORT);
   }

   private static String spoken(RichTitle footer, DataTime time) {
      return TitleFooter.spoken(footer, format(), time, null);
   }

   private static ResolvedRichTitle layout(RichTitle footer, int width, int band, DataTime time) {
      return layout(footer, format(), width, band, time);
   }

   private static ResolvedRichTitle layout(RichTitle footer, VSCompositeFormat format, int width,
                                           int band, DataTime time)
   {
      return TitleFooter.layout(footer, format, width, band, false, time, null, M,
                                new ResolvedTitleCache());
   }

   // a title of 12 pixels, so the footer's font is 10
   private static VSCompositeFormat format() {
      return titleFormat(new Font("Dialog", Font.BOLD, 12));
   }

   private static VSCompositeFormat titleFormat(Font font) {
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setFont(new StyleFont(font));
      return format;
   }
}
