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
package inetsoft.report.composition.execution;

import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;

import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the line beside a card's target shows as the card gets narrower. A character is 6 pixels.
 */
@Tag("core")
class KpiCardTargetLineTest extends KpiCardFixture {
   @AfterEach
   void resetLocale() {
      ThreadContext.setLocale(null);
   }

   @Test
   void aPercentageGivesWayInSteps() throws Exception {
      TextVSAssemblyInfo info = card(TargetDisplay.PROGRESS, "$#,##0");
      assertEquals(List.of("82% of target $640,000", "82% of target $640K", "82% of target",
                           "82%\u2026", ""), shown(info));
      assertEquals("82% of target $640,000", line(info, 22 * 6));
      assertEquals("82% of target $640K", line(info, 22 * 6 - 1));
      assertEquals("82% of target", line(info, 19 * 6 - 1));
      assertEquals("82%\u2026", line(info, 13 * 6 - 1));
      assertEquals("", line(info, 4 * 6 - 1));

      assertFalse(resolve(info, 22 * 6).isShortened());
      assertTrue(resolve(info, 22 * 6 - 1).isShortened());
      assertTrue(info.getSpokenTitle().endsWith("82% of target $640,000"), info.getSpokenTitle());
      assertTrue(info.getText().endsWith("82% of target $640,000"), info.getText());
   }

   @Test
   void aDifferenceGivesWayInSteps() throws Exception {
      TextVSAssemblyInfo info = card(TargetDisplay.DIFFERENCE, "$#,##0");
      List<String> shown = shown(info);
      assertEquals(List.of("vs target $640,000", "vs target $640K", "vs target"),
                   shown.subList(0, 3));

      // then as other labels are cut
      for(String text : shown.subList(3, shown.size())) {
         assertTrue(text.isEmpty() || text.endsWith("\u2026") &&
            "vs target".startsWith(text.substring(0, text.length() - 1)), text);
      }
   }

   @Test
   void theShortFormIsInTheViewersLocale() throws Exception {
      ThreadContext.setLocale(Locale.GERMANY);
      TextVSAssemblyInfo info = card(TargetDisplay.PROGRESS, "#,##0.00 \u20ac");
      assertEquals(List.of("82\u00a0% of target 640.000,00 \u20ac", "82\u00a0% of target 640K \u20ac",
                           "82\u00a0% of target", "82\u00a0%\u2026", ""), shown(info));
   }

   @Test
   void aTargetWithoutAShortFormGoesAtOnce() throws Exception {
      // the format scales the number itself
      TextVSAssemblyInfo info = card(TargetDisplay.PROGRESS, "#,##0%");
      assertEquals(List.of("82% of target 64,000,000%", "82% of target", "82%\u2026", ""),
                   shown(info));
   }

   @Test
   void anotherTextIsCutAnywhere() throws Exception {
      TextVSAssemblyInfo info = card(TargetDisplay.PROGRESS, "$#,##0");
      TextRun label = (TextRun) info.getRichTitle().getRun("targetLabel");
      label.setFormat(new XFormatInfo("MessageFormat", "Goal: {0}"));
      assertTrue(shown(info).contains("Goal: 82% of target $6\u2026"), shown(info).toString());

      label.setFormat(null);
      info.getRichTitle().overrideRun("targetLabel", TitleProperty.VALUE, "goal $640,000");
      assertTrue(shown(info).contains("goal $6\u2026"), shown(info).toString());

      info.getRichTitle().overrideRun("targetLabel", TitleProperty.VALUE,
                                      info.getCardValue("targetLabel"));
      assertEquals(5, shown(info).size(), "the card's own text by script");
   }

   /** A line that may take two never ends inside a number. */
   @Test
   void twoLines() throws Exception {
      for(String pattern : new String[] { "$#,##0", "#,##0 USD" }) {
         TextVSAssemblyInfo info = card(TargetDisplay.PROGRESS, pattern);
         String number = pattern.startsWith("$") ? "$640,000" : "640,000 USD";
         info.getRichTitle().getCells().forEach(cell -> cell.setMaxLines(2));
         assertEquals("82% of target|" + number, line(info, 13 * 6));

         for(int width = 0; width < 200; width++) {
            for(String text : line(info, width).split("\\|")) {
               String rest = text.replace(number, "").replace("$640K", "").replace("640K USD", "")
                  .replace("82%", "");
               assertTrue(rest.chars().noneMatch(Character::isDigit), text + " at " + width);
               assertFalse(rest.contains("USD"), text + " at " + width);
            }
         }
      }
   }

   private TextVSAssemblyInfo card(TargetDisplay display, String pattern) throws Exception {
      sheet();
      KpiCard settings = new KpiCard();
      settings.setTargetValue("640000");
      settings.setTargetDisplay(display);
      TextVSAssembly card = card("Card", "orders", settings);
      VSFormat format = info(card).getFormat().getUserDefinedFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue(pattern);
      open();
      read(card);
      box.executeView("Card", true);
      assertNotNull(info(card).getCardValue("targetLabel"), "premise");
      return info(card);
   }

   // the different texts of the line, from a wide card to one without room
   private static List<String> shown(TextVSAssemblyInfo info) {
      Set<String> texts = new LinkedHashSet<>();

      for(int width = 300; width >= 0; width--) {
         texts.add(line(info, width));
      }

      return List.copyOf(texts);
   }

   // the label's lines, joined with a bar
   private static String line(TextVSAssemblyInfo info, int width) {
      Object ink = info.getDrawnRichTitle(false).getRun("targetLabel").getForeground()
         .resolve(RunColor.Role.INK, false);
      return resolve(info, width).getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream())
         .filter(run -> run.getKind() == null && run.getAwtColor().equals(ink))
         .map(ResolvedRun::getText).collect(Collectors.joining("|"));
   }

   private static ResolvedRichTitle resolve(TextVSAssemblyInfo info, int width) {
      RichTitle title = info.getDrawnRichTitle(false);
      return RichTitleResolver.resolve(
         title, RichTitleResolver.content(title, info.getRichTitleFormat(), false,
                                          SeriesColors.NONE, false, info.getRunTranslator()),
         null, width, 0, 0, false, 0, true, new FakeTextMeasurer());
   }
}
