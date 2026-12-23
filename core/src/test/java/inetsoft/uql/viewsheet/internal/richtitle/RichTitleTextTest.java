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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleTextTest {
   @Test
   void textRunsJoinAsWrittenAndCellsWithASeparator() throws Exception {
      RichTitle title = RichTitleFixtures.pattern("A");
      ((TextRun) title.getRuns().get(2)).getValue().setRValue("$4.82M");

      assertEquals("Revenue \u00b7 Q3 2026 \u00b7 $4.82M  +12.4%  vs Q2 \u00b7 Target $4.50M",
                   RichTitleText.flatten(title, new VSCompositeFormat()));
   }

   @Test
   void linesInACellJoinWithASpace() throws Exception {
      String text = RichTitleText.flatten(RichTitleFixtures.pattern("C"), new VSCompositeFormat());
      assertTrue(text.startsWith("98.2% SLA \u00b7 Service uptime"), text);
   }

   @Test
   void nullShowsTheNullText() {
      TextRun run = new TextRun("r1", "=script");
      assertEquals("\u2014", RichTitleText.runText(run, new VSCompositeFormat()));

      run.setNullText("n/a");
      assertEquals("n/a", RichTitleText.runText(run, new VSCompositeFormat()));
   }

   @Test
   void aRunFormatWins() {
      TextRun run = new TextRun("r1", "=script");
      run.getValue().setRValue(4820.46);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0"));

      assertEquals("4,820.5", RichTitleText.runText(run, titleFormat("0.00")));
   }

   @Test
   void theTitleFormatsFormatIsTheDefault() {
      TextRun run = new TextRun("r1", "=script");
      run.getValue().setRValue(3);

      assertEquals("3.00", RichTitleText.runText(run, titleFormat("0.00")));
   }

   @Test
   void nonStringValuesAreFormatted() {
      TextRun run = new TextRun("r1", "=script");
      run.getValue().setRValue(new Object[] { 3, 4 });
      assertEquals("3", RichTitleText.runText(run, new VSCompositeFormat()));

      run.getValue().setRValue(Integer.valueOf(7));
      assertEquals("7", RichTitleText.runText(run, new VSCompositeFormat()));
   }

   @Test
   void compactTextOnlyForAValueRun() {
      TextRun run = new TextRun("r1", "=script");
      run.getValue().setRValue(4823117);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0"));
      VSCompositeFormat format = new VSCompositeFormat();

      assertNull(RichTitleText.compactText(run, format));

      run.setValueRun(true);
      assertEquals("$4.82M", RichTitleText.compactText(run, format));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', nullValues = "null", value = {
      "0.124    | DecimalFormat | #,##0.0% | +12.4%",
      "-0.124   | DecimalFormat | #,##0.0% | -12.4%",
      "0        | DecimalFormat | #,##0.0% | 0.0%",
      "-0.0     | DecimalFormat | #,##0.0% | 0.0%",
      "0.0004   | DecimalFormat | #,##0.0% | 0.0%",
      "-0.0004  | DecimalFormat | #,##0.0% | 0.0%",
      "0.0004   | DecimalFormat | #,##0%   | 0%",
      "-0.0004  | DecimalFormat | #,##0%   | 0%",
      "1234.5   | DecimalFormat | $#,##0.00 | +$1,234.50",
      "-1234.5  | DecimalFormat | $#,##0.00;($#,##0.00) | ($1,234.50)",
      "-0.001   | DecimalFormat | $#,##0.00;($#,##0.00) | $0.00",
      "0.124    | PercentFormat | null     | +12%",
      "-0.0004  | PercentFormat | null     | 0%",
      "12.5     | CurrencyFormat | null    | +$12.50",
      "4823117  | DecimalFormat | #,##0.0M | +4.8M",
      "5        | DecimalFormat | +#,##0;-#,##0 | +5",
      "12       | null          | null     | +12",
      "-12      | null          | null     | -12",
      "0        | null          | null     | 0",
      "0.5      | null          | null     | +0.5" })
   void aSignedNumberShowsItsSign(double value, String format, String spec, String expected) {
      for(TextRun run : new TextRun[] { new TextRun("r1", "=script"),
                                        new BadgeRun("r2", "=script") })
      {
         run.getValue().setRValue(value);
         run.setFormat(format == null ? null : new XFormatInfo(format, spec));
         String unsigned = RichTitleText.runText(run, new VSCompositeFormat());
         run.setSigned(true);
         assertEquals(expected, RichTitleText.runText(run, new VSCompositeFormat()));
         run.setSigned(false);
         assertEquals(unsigned, RichTitleText.runText(run, new VSCompositeFormat()));
      }
   }

   @Test
   void onlyNumbersGetASign() {
      TextRun run = new TextRun("r1", "=script");
      run.setSigned(true);
      assertEquals("\u2014", RichTitleText.runText(run, new VSCompositeFormat()));

      run.getValue().setRValue("5 items");
      assertEquals("5 items", RichTitleText.runText(run, new VSCompositeFormat()));

      run.getValue().setRValue(Integer.valueOf(0));
      assertEquals("0", RichTitleText.runText(run, new VSCompositeFormat()));

      run.getValue().setRValue(5);
      run.setFormat(new XFormatInfo(XConstants.MESSAGE_FORMAT, "{0} more"));
      assertEquals("5 more", RichTitleText.runText(run, new VSCompositeFormat()));
      assertEquals("5", RichTitleText.runText(new TextRun("r2", "5") {{ setSigned(true); }},
                                              new VSCompositeFormat()));
   }

   @Test
   void theCompactTextHasTheSignToo() {
      TextRun run = new TextRun("r1", "=script");
      run.setValueRun(true);
      run.setSigned(true);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0"));
      run.getValue().setRValue(4823117);
      assertEquals("+$4.82M", RichTitleText.compactText(run, new VSCompositeFormat()));
      run.getValue().setRValue(-4823117);
      assertEquals("-$4.82M", RichTitleText.compactText(run, new VSCompositeFormat()));
      run.getValue().setRValue(12);
      assertNull(RichTitleText.compactText(run, new VSCompositeFormat()));
   }

   @Test
   void theOneLineTextReadsAValueRunInFull() {
      TextRun run = new TextRun("r1", "=script");
      run.getValue().setRValue(4823117);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0"));
      run.setValueRun(true);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);

      assertEquals("$4,823,117", RichTitleText.cellText(cell, new VSCompositeFormat()));
   }

   @Test
   void hiddenWhenNarrowCellsAreIncluded() throws Exception {
      String text = RichTitleText.flatten(RichTitleFixtures.pattern("B"), new VSCompositeFormat());
      assertTrue(text.contains("Updated 9:40 AM"), text);
   }

   @Test
   void anEmptyTitleFlattensToNull() {
      assertNull(RichTitleText.flatten(new RichTitle(), new VSCompositeFormat()));

      RichTitle title = grid(2, 1);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", ""));
      title.getCells().add(cell);
      assertNull(RichTitleText.flatten(title, new VSCompositeFormat()));

      TitleCell second = new TitleCell(0, 1);
      second.getRuns().add(new TextRun("r2", "x"));
      title.getCells().add(second);
      assertEquals("x", RichTitleText.flatten(title, new VSCompositeFormat()));
   }

   @Test
   void cellsOutsideTheGridAreLeftOut() {
      RichTitle title = grid(2, 1);
      String[][] cells = { { "0", "0", "kept" }, { "0", "1", "too" }, { "1", "0", "row out" },
                           { "0", "2", "column out" }, { "-1", "0", "above" },
                           { "0", "-1", "left" } };

      for(String[] spec : cells) {
         TitleCell cell = new TitleCell(Integer.parseInt(spec[0]), Integer.parseInt(spec[1]));
         cell.getRuns().add(new TextRun(title.nextRunId(), spec[2]));
         title.getCells().add(cell);
      }

      assertEquals("kept · too", RichTitleText.flatten(title, new VSCompositeFormat()));
   }

   @Test
   void aSingleRunGivesItsValueUnchanged() {
      RichTitle title = grid(1, 1);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("title", "=revenue"));
      title.getCells().add(cell);

      assertEquals("=revenue", RichTitleText.plainValue(title, new VSCompositeFormat()));
   }

   @Test
   void severalRunsGiveTheFlattenedText() {
      RichTitle title = grid(2, 1);
      String[] texts = { "Revenue", "Q3" };

      for(int i = 0; i < 2; i++) {
         TitleCell cell = new TitleCell(0, i);
         cell.getRuns().add(new TextRun(title.nextRunId(), texts[i]));
         title.getCells().add(cell);
      }

      assertEquals(RichTitleText.flatten(title, null), RichTitleText.plainValue(title, null));
      assertEquals("Revenue · Q3", RichTitleText.plainValue(title, null));
   }

   @Test
   void symbolsReadAsWordsSetOffBySpaces() {
      SymbolRun symbol = new SymbolRun("s", SymbolShape.AUTO);
      symbol.setDriver("=driver");
      symbol.getDriver().setRValue(0.031);

      assertEquals("North 12,480 up 3.1%",
                   oneCell(new TextRun("a", "North 12,480"), symbol, new TextRun("b", "3.1%")));
   }

   @Test
   void noDoubledSpaces() {
      assertEquals("North 12,480 up 3.1%",
                   oneCell(new TextRun("a", "North 12,480 "),
                           new SymbolRun("s", SymbolShape.UP), new TextRun("b", " 3.1%")));
   }

   @Test
   void aBadgeGivesItsWordThenItsText() {
      BadgeRun badge = new BadgeRun("g", "12.4%");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("=driver");
      badge.getDriver().setRValue(0.124);

      assertEquals("$4.82M up 12.4% vs Q2",
                   oneCell(new TextRun("a", "$4.82M"), badge, new TextRun("b", "vs Q2")));
   }

   @Test
   void aBadgeWithNoTextAddsNoStraySpace() {
      TextRun nextLine = new TextRun("b", "B");
      nextLine.setBreakBefore(true);

      assertEquals("A up B", oneCell(new TextRun("a", "A"), emptyUpBadge(), nextLine));
      assertEquals("A up B", oneCell(new TextRun("a", "A"), emptyUpBadge(),
                                     new TextRun("b", " B")));
      assertEquals("A up B", oneCell(new TextRun("a", "A"), emptyUpBadge(),
                                     new TextRun("b", "B")));
   }

   @Test
   void aFlatSymbolSaysNoChange() {
      assertEquals("A no change B",
                   oneCell(new TextRun("a", "A"), new SymbolRun("s", SymbolShape.FLAT),
                           new TextRun("b", "B")));
   }

   @Test
   void aDotSaysNothingButSetsOff() {
      assertEquals("A B",
                   oneCell(new TextRun("a", "A"), new SymbolRun("s", SymbolShape.DOT),
                           new TextRun("b", "B")));
   }

   @Test
   void theFlattenedGalleryHasNoTriangles() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         String text = RichTitleText.flatten(RichTitleFixtures.pattern("gallery-s3.xml", name),
                                             new VSCompositeFormat());
         assertFalse(text.contains("▲") || text.contains("▼"), text);
      }

      RichTitle b = RichTitleFixtures.pattern("gallery-s3.xml", "B");
      TitleCell cell = b.getCells().stream()
         .filter(c -> c.getRow() == 1 && c.getCol() == 0).findFirst().orElseThrow();
      assertEquals("North 12,480 up 3.1%   South 9,115 down 1.2%   West 20,307 no change 0.0%",
                   RichTitleText.cellText(cell, new VSCompositeFormat()));
   }

   @Test
   void aSingleBadgeIsFlattened() {
      BadgeRun badge = new BadgeRun("g", "OK");
      badge.setLeading(SymbolShape.UP);
      RichTitle title = grid(1, 1);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(badge);
      title.getCells().add(cell);

      assertEquals("up OK", RichTitleText.plainValue(title, new VSCompositeFormat()));
   }

   @Test
   void setOffSpacesAreOnlyBetweenVisibleText() {
      SymbolRun dot = new SymbolRun("d", SymbolShape.DOT);
      assertEquals("B", oneCell(dot, new TextRun("b", "B")));

      SymbolRun lineDot = new SymbolRun("d", SymbolShape.DOT);
      TextRun broken = new TextRun("b", "B");
      lineDot.setBreakBefore(true);
      assertEquals("A B", oneCell(new TextRun("a", "A"), lineDot, broken));

      assertEquals("A up B",
                   oneCell(new TextRun("a", "A"), new SymbolRun("s", SymbolShape.UP),
                           new TextRun("e", ""), new TextRun("b", "B")));
      assertEquals("A", oneCell(new TextRun("a", "A"), new SymbolRun("d", SymbolShape.DOT)));
      assertEquals("A up down B",
                   oneCell(new TextRun("a", "A"), new SymbolRun("s", SymbolShape.UP),
                           new SymbolRun("t", SymbolShape.DOWN), new TextRun("b", "B")));

      SymbolRun up = new SymbolRun("s", SymbolShape.UP);
      up.setBreakBefore(true);
      assertEquals("A up", oneCell(new TextRun("a", "A"), up));
      assertEquals("A OK B",
                   oneCell(new TextRun("a", "A"), new BadgeRun("g", "OK"), new TextRun("b", "B")));
   }

   @Test
   void theStateWordIsSpokenAfterTheBadgeText() {
      assertEquals("$4.82M up 12.4% Worse vs Q2",
                   oneCell(new TextRun("a", "$4.82M"), stateBadge(true, "Worse"),
                           new TextRun("b", "vs Q2")));
   }

   @Test
   void noMatchNoWord() {
      assertEquals("$4.82M up 12.4% vs Q2",
                   oneCell(new TextRun("a", "$4.82M"), stateBadge(true, null),
                           new TextRun("b", "vs Q2")));
      assertEquals("$4.82M up 12.4% vs Q2",
                   oneCell(new TextRun("a", "$4.82M"), stateBadge(false, "Worse"),
                           new TextRun("b", "vs Q2")));
   }

   @Test
   void aHiddenRunIsLeftOut() {
      TextRun hidden = new TextRun("b", "vs Q2");
      hidden.setDriver("=driver");
      hidden.setHideWhenEmpty(true);
      assertTrue(hidden.isHidden());

      assertEquals("Revenue Q3", oneCell(new TextRun("a", "Revenue "), hidden,
                                         new TextRun("c", "Q3")));
   }

   @Test
   void aFlaggedJoinInsertsOneSpace() {
      assertEquals("Weekly Active Base Text",
                   oneCell(new TextRun("a", "Weekly Active Base"), spaced("b", "Text")));
      assertEquals("Weekly Active BaseText",
                   oneCell(new TextRun("a", "Weekly Active Base"), new TextRun("b", "Text")));
      assertEquals("Weekly Active Base Text",
                   oneCell(new TextRun("a", "Weekly Active Base "), spaced("b", "Text")));
      assertEquals("Weekly Active Base Text",
                   oneCell(new TextRun("a", "Weekly Active Base"), spaced("b", " Text")));

      TextRun hidden = spaced("h", "gone");
      hidden.setDriver("=driver");
      hidden.setHideWhenEmpty(true);
      assertTrue(hidden.isHidden());
      assertEquals("Weekly Active Base Text",
                   oneCell(new TextRun("a", "Weekly Active Base"), hidden, spaced("b", "Text")));

      TextRun below = spaced("b", "Text");
      below.setBreakBefore(true);
      assertEquals("Weekly Active Base Text",
                   oneCell(new TextRun("a", "Weekly Active Base"), below));
      assertEquals("Text", oneCell(spaced("b", "Text")));
      assertEquals("A OK B",
                   oneCell(new TextRun("a", "A"), new BadgeRun("g", "OK"), spaced("b", "B")));
   }

   private static TextRun spaced(String id, String value) {
      TextRun run = new TextRun(id, value);
      run.setSpaceBefore(true);
      return run;
   }

   private static BadgeRun stateBadge(boolean showWord, String match) {
      BadgeRun badge = new BadgeRun("g", "12.4%");
      badge.setLeading(SymbolShape.UP);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_WORSE));
      badge.setMatchName(match);
      badge.setShowStateWord(showWord);
      return badge;
   }

   @Test
   void flattenLeavesTheKeyOut() {
      VSCompositeFormat format = new VSCompositeFormat();
      RichTitle plain = grid(2, 1);
      addCell(plain, 0, 0, new TextRun("a", "Revenue Mix"));
      addCell(plain, 0, 1, new TextRun("b", "Q3"));
      RichTitle keyed = grid(3, 1);
      addCell(keyed, 0, 0, new TextRun("a", "Revenue Mix"));
      addCell(keyed, 0, 1, new KeyRun("k"));
      addCell(keyed, 0, 2, new TextRun("b", "Q3"));

      assertEquals(RichTitleText.flatten(plain, format), RichTitleText.flatten(keyed, format));
      assertEquals(RichTitleText.plainValue(plain, format),
                   RichTitleText.plainValue(keyed, format));
      TitleCell withInfo = new TitleCell(0, 0);
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      withInfo.getRuns().addAll(java.util.List.of(
         new TextRun("a", "Revenue"), new KeyRun("k"), info));
      assertEquals("Revenue", RichTitleText.infoLabel(withInfo, info, format));
      TitleCell mixed = new TitleCell(0, 0);
      mixed.getRuns().addAll(java.util.List.of(new TextRun("a", "Revenue"), new KeyRun("k")));
      assertEquals("Revenue", RichTitleText.cellText(mixed, format));
   }

   private static void addCell(RichTitle title, int row, int col, TitleRun run) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().add(run);
      title.getCells().add(cell);
   }

   private static BadgeRun emptyUpBadge() {
      BadgeRun badge = new BadgeRun("g", "");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("=driver");
      badge.getDriver().setRValue(0.124);
      return badge;
   }

   private static String oneCell(TitleRun... runs) {
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(java.util.Arrays.asList(runs));
      return RichTitleText.cellText(cell, new VSCompositeFormat());
   }

   private static RichTitle grid(int columns, int rows) {
      RichTitle title = new RichTitle();

      for(int c = 0; c < columns; c++) {
         title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      }

      for(int r = 0; r < rows; r++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      return title;
   }

   private static VSCompositeFormat titleFormat(String pattern) {
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setFormatValue(XConstants.DECIMAL_FORMAT);
      format.getUserDefinedFormat().setFormatExtentValue(pattern);
      return format;
   }

   private static SymbolRun info(String tooltip) {
      SymbolRun run = new SymbolRun("i" + tooltip, SymbolShape.INFO);
      run.setTooltipValue(tooltip);
      return run;
   }

   @Test
   void anInfoLabelStopsAtThePreviousInfoEvenAHiddenOne() {
      TitleCell cell = new TitleCell(0, 0);
      TextRun gone = new TextRun("g", "gone");
      gone.setDriver("=driver");
      gone.setHideWhenEmpty(true);
      TitleRun first = info("one");
      SymbolRun hiddenInfo = new SymbolRun("h", SymbolShape.INFO);
      TitleRun last = info("two");
      TextRun second = new TextRun("s", "B");
      cell.getRuns().addAll(java.util.List.of(
         new TextRun("a", "Revenue "), gone, new SymbolRun("u", SymbolShape.UP),
         new TextRun("b", " Q3"), first, new TextRun("c", "A"), hiddenInfo, second, last));
      assertEquals("Revenue up Q3", RichTitleText.infoLabel(cell, first, null));
      assertEquals("B", RichTitleText.infoLabel(cell, last, null));
   }

   @Test
   void anInfoLabelJoinsLinesWithASpaceAndIsNullWhenBlank() {
      TitleCell cell = new TitleCell(0, 0);
      TextRun x = new TextRun("x", "Net");
      TextRun y = new TextRun("y", "retention");
      y.setBreakBefore(true);
      TitleRun at = info("tip");
      cell.getRuns().addAll(java.util.List.of(x, y, at));
      assertEquals("Net retention", RichTitleText.infoLabel(cell, at, null));
      TitleCell start = new TitleCell(0, 0);
      TitleRun lone = info("tip");
      start.getRuns().add(lone);
      assertNull(RichTitleText.infoLabel(start, lone, null));
   }

   @Test
   void flattenTranslatesLiteralRunsOnly() {
      TextRun title = new TextRun("title", "Revenue");
      TextRun script = new TextRun("r2", "=1+1");
      script.getValue().setRValue(2);
      TextRun tail = new TextRun("r3", " vs Q2");
      RichTitle rt = grid(1, 1);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(java.util.List.of(title, script, tail));
      rt.getCells().add(cell);
      RunTranslator tr = java.util.Map.of("Title", "Umsatz", "Run.r2", "X",
                                          "Run.r3", " ggü. Q2")::get;

      assertEquals("Umsatz2 ggü. Q2", RichTitleText.flatten(rt, new VSCompositeFormat(), tr));
      assertEquals("Revenue2 vs Q2",
                   RichTitleText.flatten(rt, new VSCompositeFormat(), RunTranslator.NONE));
      assertEquals("Revenue2 vs Q2", RichTitleText.flatten(rt, new VSCompositeFormat(), null));
      assertEquals("Revenue2 vs Q2", RichTitleText.flatten(rt, new VSCompositeFormat()));

      RichTitle one = grid(1, 1);
      TitleCell only = new TitleCell(0, 0);
      only.getRuns().add(new TextRun("title", "Revenue"));
      one.getCells().add(only);
      assertEquals("Revenue", RichTitleText.plainValue(one, new VSCompositeFormat()));
   }

   @Test
   void aWrittenRunShowsTheWrite() {
      TextRun run = new TextRun("title", "Revenue");
      run.getValue().setRValue("Mine");
      RunTranslator tr = java.util.Map.of("Title", "Umsatz")::get;

      assertEquals("Mine", RichTitleText.runText(run, new VSCompositeFormat(), tr));
   }

   @Test
   void nullRunsAndStateWords() {
      TextRun none = new TextRun("n", "=x");
      RunTranslator tr = java.util.Map.of("NullText.n", "k. A.",
                                          "Rule.g.Behind plan", "Hinten",
                                          "Rule.g.Better", "Besser")::get;
      assertEquals("k. A.", RichTitleText.runText(none, new VSCompositeFormat(), tr));

      BadgeRun badge = new BadgeRun("g", "12.4%");
      badge.setLeading(SymbolShape.UP);
      badge.setShowStateWord(true);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      badge.getHighlightGroup().addHighlight("Behind plan", named("Behind plan"));
      badge.setMatchName("Behind plan");
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(badge);
      assertEquals("up 12.4% Hinten", RichTitleText.cellText(
         cell.getRuns(), new VSCompositeFormat(), false, tr));

      badge.setMatchName("Better");
      String better = inetsoft.util.Catalog.getCatalog().getString("Better");
      String shown = RichTitleText.cellText(cell.getRuns(), new VSCompositeFormat(), false, tr);
      assertEquals("up 12.4% " + better, shown);
      assertFalse(shown.contains("Besser"), shown);
   }

   @Test
   void aTitleRowIsOneLine() {
      RichTitle title = grid(3, 4);
      addCell(title, 0, 1, new TextRun("r2", "23 subscriptions"));
      addCell(title, 0, 0, new TextRun("r1", "At-Risk\r\nSubscriptions"));
      title.getCells().get(1).setRowSpan(2);
      TextRun second = new TextRun("r4", "value");
      second.setBreakBefore(true);
      addCell(title, 1, 1, new TextRun("r3", "Monthly"));
      title.getCells().get(2).getRuns().add(second);
      addCell(title, 1, 2, emptyUpBadge());
      // a row of a bar only, and one of a hidden run only
      addCell(title, 2, 0, new ProgressRun("r5", "=62", "=100"));
      TextRun hidden = new TextRun("r6", "secret");
      hidden.setDriver("=driver");
      hidden.setHideWhenEmpty(true);
      addCell(title, 3, 0, hidden);
      // outside the grid
      addCell(title, 9, 0, new TextRun("r7", "lost"));

      assertEquals(List.of("At-Risk Subscriptions \u00b7 23 subscriptions",
                           "Monthly value \u00b7 up"),
                   RichTitleText.flattenRows(title, new VSCompositeFormat(), null));
   }

   @Test
   void aRowReadsAsInTheOneLineTitle() throws Exception {
      for(String pattern : new String[] { "A", "C" }) {
         RichTitle title = RichTitleFixtures.pattern(pattern);
         assertEquals(RichTitleText.flatten(title, new VSCompositeFormat()),
                      String.join(RichTitleText.CELL_SEPARATOR,
                                  RichTitleText.flattenRows(title, new VSCompositeFormat(), null)));
      }
   }

   @Test
   void aRowIsTranslatedAndAnEmptyTitleHasNone() {
      RichTitle title = grid(1, 2);
      assertEquals(List.of(), RichTitleText.flattenRows(title, new VSCompositeFormat(), null));
      addCell(title, 0, 0, new TextRun("title", "Revenue"));
      addCell(title, 1, 0, new TextRun("r2", " \n "));

      assertEquals(List.of("Umsatz"), RichTitleText.flattenRows(
         title, new VSCompositeFormat(), java.util.Map.of("Title", "Umsatz")::get));
   }

   private static RunHighlight named(String name) {
      RunHighlight rule = new RunHighlight();
      rule.setName(name);
      return rule;
   }
}
