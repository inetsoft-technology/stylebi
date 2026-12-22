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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleSpeechTest {

   @Test
   void theD10Sentence() {
      RichTitle title = grid(4, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      add(title, 0, 1, valueRun(4820000));
      BadgeRun badge = new BadgeRun("g", "12.4%");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("=driver");
      badge.getDriver().setRValue(0.124);
      badge.setPolarity(Polarity.HIGHER_BETTER);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      badge.setMatchName("Better");
      add(title, 0, 2, badge, new TextRun("b", " vs Q2"));
      add(title, 0, 3, new TextRun("t", "target "), valueRun(4500000));

      assertEquals("Revenue, $4.82 million, up 12.4% Better vs Q2, target $4.50 million",
                   RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void aDotIsSilentAndAnInfoSymbolIsLeftOut() {
      assertEquals("Net revenue retention 112%",
                   one(new TextRun("a", "Net revenue retention"),
                       new SymbolRun("d", SymbolShape.DOT), new SymbolRun("i", SymbolShape.INFO),
                       new TextRun("b", " 112%")));
      assertEquals("Net revenue retention 112%",
                   one(new TextRun("a", "Net revenue retention"),
                       new SymbolRun("i", SymbolShape.INFO), new TextRun("b", " 112%")));
   }

   @Test
   void aVisibleInfoSymbolSetsOffTheNextWord() {
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("Trailing 12 months");
      assertFalse(info.isHidden(), "premise: a tooltip shows the symbol");
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Net revenue retention"), info, new TextRun("b", "112%"));

      assertEquals("Net revenue retention 112%",
                   RichTitleSpeech.sentence(title, new VSCompositeFormat()));
      assertEquals("Net revenue retention 112%",
                   RichTitleText.flatten(title, new VSCompositeFormat()),
                   "the one-line text is unchanged");
   }

   @Test
   void theSentenceCollapsesRunsOfSpaces() {
      assertEquals("3.1% South", one(new TextRun("a", "  3.1%   "), new TextRun("b", " South ")));

      RichTitle title = grid(2, 1);
      add(title, 0, 0, new TextRun("a", "Revenue  \t up"));
      add(title, 0, 1, new TextRun("b", "Q3\n 2026"));
      assertEquals("Revenue up, Q3 2026", RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void theSentenceHasTheSpace() {
      TextRun text = new TextRun("b", "Text");
      text.setSpaceBefore(true);
      assertEquals("Weekly Active Base Text", one(new TextRun("a", "Weekly Active Base"), text));
   }

   @Test
   void theAuthorsAltTextKeepsItsSpaces() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      title.setAltTextValue("Revenue  is   up");
      assertEquals("Revenue  is   up", RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void aShownStateWordIsSpokenOnce() {
      String text = one(new TextRun("a", "Revenue"), stateBadge(true, "Worse"),
                        new TextRun("b", " vs Q2"));
      assertEquals("Revenue up 12.4% Worse vs Q2", text);
      assertEquals(text.indexOf("Worse"), text.lastIndexOf("Worse"));
   }

   @Test
   void noMatchSaysNothing() {
      assertEquals("Revenue up 12.4% vs Q2",
                   one(new TextRun("a", "Revenue"), stateBadge(false, null),
                       new TextRun("b", " vs Q2")));
   }

   @Test
   void aValueRunIsSpokenInFull() {
      TextRun run = new TextRun("r", "=script");
      run.getValue().setRValue(4823117);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0"));
      run.setValueRun(true);
      assertEquals("$4,823,117", one(run));
   }

   @Test
   void theArrowWordReplacesThePlusSign() {
      BadgeRun badge = new BadgeRun("g", "=script");
      badge.setLeading(SymbolShape.AUTO);
      badge.setSigned(true);
      badge.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0%"));
      badge.getValue().setRValue(0.124);
      assertEquals("up 12.4%", one(badge));

      badge.getValue().setRValue(0.0004);
      assertEquals("up 0.0%", one(badge));
      badge.getValue().setRValue(-0.0004);
      assertEquals("down 0.0%", one(badge));

      badge.getValue().setRValue(0.124);
      badge.setLeading(SymbolShape.DOT);
      assertEquals("+12.4%", one(badge));
      badge.setLeading(null);
      assertEquals("+12.4%", one(badge));

      TextRun text = new TextRun("t", "=script");
      text.setSigned(true);
      text.getValue().setRValue(5);
      assertEquals("+5", one(text));
   }

   @Test
   void typedLettersStayAsWritten() {
      assertEquals("4.82M", one(new TextRun("a", "4.82M")));
   }

   @Test
   void altTextReplacesTheSentence() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      title.setAltTextValue("  Revenue is up  ");
      assertEquals("Revenue is up", RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void aBlankAltTextKeepsTheGeneratedSentence() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      title.setAltTextValue("   ");
      assertEquals("Revenue", RichTitleSpeech.sentence(title, new VSCompositeFormat()));
   }

   @Test
   void hiddenRunsAreLeftOutAndAVisibleAbsentSeriesRunIsSpoken() {
      TextRun hidden = new TextRun("h", "gone");
      hidden.setDriver("=driver");
      hidden.setHideWhenEmpty(true);
      TextRun absent = new TextRun("s", "East");
      absent.setSeriesPresent(Boolean.FALSE);
      assertEquals("Revenue East", one(new TextRun("a", "Revenue "), hidden, absent));
   }

   @Test
   void nothingSpokenGivesNull() {
      assertNull(RichTitleSpeech.sentence(new RichTitle(), new VSCompositeFormat()));
   }

   @Test
   void theOneLineTextIsUnchanged() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "$4.82M"), stateBadge(true, "Worse"),
          new TextRun("b", "vs Q2"));
      assertEquals("$4.82M up 12.4% Worse vs Q2",
                   RichTitleText.flatten(title, new VSCompositeFormat()));
   }

   @Test
   void otherUnitLettersSpeakTheirWords() {
      TextRun thousand = new TextRun("k", "=script");
      thousand.getValue().setRValue(4200);
      thousand.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0.0k"));
      assertEquals("$4.2 thousand", one(thousand));

      TextRun billion = new TextRun("b", "=script");
      billion.getValue().setRValue(2500000000L);
      billion.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0.0B"));
      assertEquals("$2.5 billion", one(billion));
   }

   @Test
   void keyReadsAsLegend() {
      assertEquals("Revenue Mix, Legend: A, B, C", keyed(keys(3, "A", "B", "C")));
   }

   @Test
   void keyPastTheCapSaysHowManyMore() {
      String[] labels = new String[30];

      for(int i = 0; i < labels.length; i++) {
         labels[i] = "S" + i;
      }

      String text = keyed(keys(34, labels));
      assertTrue(text.endsWith(", and 4 more"), text);
      assertTrue(text.contains("S29"), text);
   }

   @Test
   void emptyKeyIsSilent() {
      String text = keyed(KeyEntries.NONE);
      assertEquals("Revenue Mix", text);
      assertFalse(text.contains("Legend"), text);
   }

   @Test
   void altTextWins() {
      RichTitle title = keyTitle();
      title.setAltTextValue("Mix by region");
      assertEquals("Mix by region", RichTitleSpeech.sentence(
         title, new VSCompositeFormat(), RunTranslator.NONE, keys(2, "A", "B")));
   }

   @Test
   void twoKeysReadTwice() {
      RichTitle title = grid(2, 1);
      add(title, 0, 0, new KeyRun("k1"));
      add(title, 0, 1, new KeyRun("k2"));
      String text = RichTitleSpeech.sentence(
         title, new VSCompositeFormat(), RunTranslator.NONE, keys(2, "A", "B"));
      assertEquals("Legend: A, B, Legend: A, B", text);
   }

   @Test
   void theSentenceWithoutKeysIsUnchanged() {
      assertEquals("Revenue Mix", RichTitleSpeech.sentence(keyTitle(), new VSCompositeFormat()));
   }

   private static RichTitle keyTitle() {
      RichTitle title = grid(2, 1);
      add(title, 0, 0, new TextRun("a", "Revenue Mix"));
      add(title, 0, 1, new KeyRun("k"));
      return title;
   }

   private static String keyed(KeyEntries keys) {
      return RichTitleSpeech.sentence(keyTitle(), new VSCompositeFormat(), RunTranslator.NONE,
                                      keys);
   }

   private static KeyEntries keys(int total, String... labels) {
      List<KeyEntry> list = new ArrayList<>();

      for(String label : labels) {
         list.add(new KeyEntry(label, null));
      }

      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return list;
         }

         @Override
         public int total() {
            return total;
         }

         @Override
         public int entryGap() {
            return 12;
         }
      };
   }

   private static TextRun valueRun(Object value) {
      TextRun run = new TextRun("v", "=script");
      run.getValue().setRValue(value);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0.00M"));
      run.setValueRun(true);
      return run;
   }

   private static BadgeRun stateBadge(boolean showWord, String match) {
      BadgeRun badge = new BadgeRun("g", "12.4%");
      badge.setLeading(SymbolShape.UP);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_WORSE));
      badge.setPolarity(Polarity.HIGHER_WORSE);
      badge.setMatchName(match);
      badge.setShowStateWord(showWord);
      return badge;
   }

   private static String one(TitleRun... runs) {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, runs);
      return RichTitleSpeech.sentence(title, new VSCompositeFormat());
   }

   private static void add(RichTitle title, int row, int col, TitleRun... runs) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().addAll(java.util.Arrays.asList(runs));
      title.getCells().add(cell);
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

   @Test
   void sentenceTranslates() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      title.setAltTextValue("Overview");
      RunTranslator tr = java.util.Map.of("SpokenSentence", "Satz", "Run.a", "Umsatz")::get;
      assertEquals("Satz", RichTitleSpeech.sentence(title, new VSCompositeFormat(), tr));
      assertEquals("Overview",
                   RichTitleSpeech.sentence(title, new VSCompositeFormat(), RunTranslator.NONE));

      title.setAltTextValue("=s");
      title.getAltText().setRValue("=s");
      assertEquals("=s", RichTitleSpeech.sentence(title, new VSCompositeFormat(), tr));

      RichTitle generated = grid(2, 1);
      add(generated, 0, 0, new TextRun("a", "Revenue"));
      BadgeRun badge = stateBadge(true, "Behind plan");
      badge.getHighlightGroup().addHighlight("Behind plan", named("Behind plan"));
      add(generated, 0, 1, badge);
      RunTranslator words = java.util.Map.of("Run.a", "Umsatz",
                                             "Rule.g.Behind plan", "Hinten")::get;
      assertEquals("Umsatz, up 12.4% Hinten",
                   RichTitleSpeech.sentence(generated, new VSCompositeFormat(), words));

      TextRun value = new TextRun("v", "4.8M");
      value.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0.00M"));
      value.setValueRun(true);
      RichTitle translated = grid(1, 1);
      add(translated, 0, 0, value);
      assertEquals("up 12.4% Behind plan", RichTitleSpeech.badgeText(
         badge, new VSCompositeFormat(), null));
      assertEquals("4,8M", RichTitleSpeech.sentence(
         translated, new VSCompositeFormat(), java.util.Map.of("Run.v", "4,8M")::get));
   }

   private static RunHighlight named(String name) {
      RunHighlight rule = new RunHighlight();
      rule.setName(name);
      return rule;
   }
}
