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
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleLocalizationTest {
   @Test
   void childrenOfEachKind() {
      assertEquals("Run.r3", RichTitleLocalization.runChild(new TextRun("r3", "x")));
      assertEquals("Title", RichTitleLocalization.runChild(new TextRun("title", "x")));
      assertEquals("NullText.r3", RichTitleLocalization.nullTextChild(new TextRun("r3", "x")));
      assertEquals("Info.i1",
                   RichTitleLocalization.infoChild(new SymbolRun("i1", SymbolShape.INFO)));
      assertEquals("Rule.g.Behind plan",
                   RichTitleLocalization.ruleChild(new BadgeRun("g", "x"), "Behind plan"));
      assertNull(RichTitleLocalization.ruleChild(new BadgeRun("g", "x"), "a^_^b"));
      assertNull(RichTitleLocalization.ruleChild(new BadgeRun("g", "x"), null));

      assertTrue(RichTitleLocalization.isRunChild("Run.a"));
      assertTrue(RichTitleLocalization.isRunChild("NullText.a"));
      assertTrue(RichTitleLocalization.isRunChild("Rule.a.b"));
      assertTrue(RichTitleLocalization.isRunChild("Info.a"));
      assertTrue(RichTitleLocalization.isRunChild("SpokenSentence"));
      assertFalse(RichTitleLocalization.isRunChild("Title"));
      assertFalse(RichTitleLocalization.isRunChild("X Axis Title"));
   }

   @Test
   void literalness() {
      assertTrue(RichTitleLocalization.isLiteral("Revenue"));
      assertFalse(RichTitleLocalization.isLiteral("=a"));
      assertFalse(RichTitleLocalization.isLiteral("$(v)"));
      assertFalse(RichTitleLocalization.isLiteral("Revenue in $(Year)"));
      assertFalse(RichTitleLocalization.isLiteral(null));
      assertTrue(RichTitleLocalization.isSeededRuleName("Better"));
      assertTrue(RichTitleLocalization.isSeededRuleName("Worse"));
      assertFalse(RichTitleLocalization.isSeededRuleName("better"));
   }

   @Test
   void translatedTextOnlyWhileUnwritten() {
      RunTranslator tr = translator("Run.r3", "Umsatz");
      TextRun run = new TextRun("r3", "Revenue");
      assertEquals("Umsatz", RichTitleLocalization.translatedText(run, tr));
      assertNull(RichTitleLocalization.translatedText(run, RunTranslator.NONE));

      run.getValue().setRValue("Other");
      assertNull(RichTitleLocalization.translatedText(run, tr));

      TextRun script = new TextRun("r3", "=a");
      script.getValue().setRValue("=a");
      assertNull(RichTitleLocalization.translatedText(script, tr));
   }

   @Test
   void nullTooltipAndSentence() {
      TextRun run = new TextRun("r3", "x");
      assertEquals(TextRun.DEFAULT_NULL_TEXT,
                   RichTitleLocalization.nullText(run, RunTranslator.NONE));
      assertEquals("kein", RichTitleLocalization.nullText(run, translator("NullText.r3", "kein")));
      run.setNullText("n/a");
      assertEquals("n/a", RichTitleLocalization.nullText(run, RunTranslator.NONE));

      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("Total");
      assertEquals("Gesamt", RichTitleLocalization.tooltipText(info, translator("Info.i", "Gesamt")));
      assertEquals("Total", RichTitleLocalization.tooltipText(info, RunTranslator.NONE));
      info.setTooltipValue("=tip");
      info.getTooltip().setRValue("=tip");
      assertEquals("=tip", RichTitleLocalization.tooltipText(info, translator("Info.i", "Gesamt")));
      assertNull(RichTitleLocalization.tooltipText(new SymbolRun("j", SymbolShape.INFO),
                                                   translator("Info.j", "x")));

      RichTitle title = new RichTitle();
      title.setAltTextValue("Sales overview");
      RunTranslator sentence = translator("SpokenSentence", "Verkaufsuebersicht");
      assertEquals("Verkaufsuebersicht", RichTitleLocalization.altText(title, sentence));
      assertEquals("Sales overview", RichTitleLocalization.altText(title, RunTranslator.NONE));
      title.setAltTextValue("=s");
      title.getAltText().setRValue("=s");
      assertEquals("=s", RichTitleLocalization.altText(title, sentence));
      assertNull(RichTitleLocalization.altText(new RichTitle(), sentence));
   }

   @Test
   void ruleWords() {
      BadgeRun badge = new BadgeRun("g", "x");
      RunTranslator tr = translator("Rule.g.Behind plan", "Hinter Plan");
      assertEquals(Catalog.getCatalog().getString("Better"),
                   RichTitleLocalization.ruleWord(badge, "Better", tr));
      assertEquals(Catalog.getCatalog().getString("Worse"),
                   RichTitleLocalization.ruleWord(badge, "Worse", tr));
      assertEquals("Hinter Plan", RichTitleLocalization.ruleWord(badge, "Behind plan", tr));
      assertEquals("Behind plan",
                   RichTitleLocalization.ruleWord(badge, "Behind plan", RunTranslator.NONE));
      assertNull(RichTitleLocalization.ruleWord(badge, null, tr));
      assertEquals("", RichTitleLocalization.ruleWord(badge, "", tr));

      badge.setHighlightGroup(group("Better", "Behind plan"));
      badge.setShowStateWord(true);
      badge.setMatchName("Behind plan");
      assertEquals("Hinter Plan", RichTitleLocalization.stateWord(badge, tr));
      badge.setMatchName(null);
      assertNull(RichTitleLocalization.stateWord(badge, tr));
   }

   @Test
   void rowsOfEachKind() {
      RichTitle title = grid(3, 2);
      add(title, 0, 0, new TextRun("a", "  vs\n Q2 "), new TextRun("e", "=x"),
          new TextRun("v", "$(v)"), new TextRun("f", "Revenue in $(Year)"),
          new TextRun("k", "   "));
      BadgeRun shown = new BadgeRun("g", "=g");
      shown.setShowStateWord(true);
      shown.setHighlightGroup(group("Better", "Behind plan"));
      BadgeRun off = new BadgeRun("z", "=z");
      off.setHighlightGroup(group("Custom"));
      add(title, 0, 1, shown, off, new BadgeRun("o", "On track"));
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("Total,  all regions");
      SymbolRun scripted = new SymbolRun("j", SymbolShape.INFO);
      scripted.setTooltipValue("=tip");
      add(title, 0, 2, new TextRun("n", "Net revenue"), info, scripted);
      TextRun nulls = new TextRun("b", "=b");
      nulls.setNullText("n/a");
      add(title, 1, 0, nulls);
      TextRun main = new TextRun("title", "Revenue");
      main.setNullText("none");
      add(title, 1, 1, main);
      add(title, 5, 5, new TextRun("out", "Outside"));
      title.setAltTextValue("Sales overview");

      assertEquals(List.of(
         new RichTitleLocalization.Row("Run.a", "Title: vs Q2", "vs Q2"),
         new RichTitleLocalization.Row("Rule.g.Behind plan", "Title rule: Behind plan",
                                       "Behind plan"),
         new RichTitleLocalization.Row("Run.o", "Title: On track", "On track"),
         new RichTitleLocalization.Row("Run.n", "Title: Net revenue", "Net revenue"),
         new RichTitleLocalization.Row("Info.i", "Title info: Net revenue",
                                       "Total, all regions"),
         new RichTitleLocalization.Row("NullText.b", "Title no-data text: n/a", "n/a"),
         new RichTitleLocalization.Row("NullText.title", "Title no-data text: none", "none"),
         new RichTitleLocalization.Row("SpokenSentence", "Title screen reader text",
                                       "Sales overview")),
                   RichTitleLocalization.rows(title));
      assertEquals(new LinkedHashSet<>(List.of("Run.a", "Rule.g.Behind plan", "Run.o", "Run.n", "Info.i",
                                               "NullText.b", "NullText.title", "SpokenSentence")),
                   RichTitleLocalization.children(title));
      assertTrue(RichTitleLocalization.children(null).isEmpty());
   }

   @Test
   void anInfoWithoutPrecedingTextUsesTheCatalogLabel() {
      RichTitle title = grid(1, 1);
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("Total");
      add(title, 0, 0, info);
      List<RichTitleLocalization.Row> rows = RichTitleLocalization.rows(title);
      assertEquals(1, rows.size());
      assertEquals("Title info: " + Catalog.getCatalog().getString("Info"),
                   rows.get(0).label());
   }

   @Test
   void anInfoLabelSeparatesTheRunsBeforeIt() {
      RichTitle title = grid(1, 1);
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("Total");
      add(title, 0, 0, new TextRun("a", "Net"), new TextRun("b", "revenue"), info);
      List<RichTitleLocalization.Row> rows = RichTitleLocalization.rows(title);
      assertEquals("Title info: Net revenue", rows.get(rows.size() - 1).label());
   }

   @Test
   void ruleNamesWithDotsAndSeparators() {
      RichTitle title = grid(1, 1);
      BadgeRun badge = new BadgeRun("g", "=g");
      badge.setShowStateWord(true);
      badge.setHighlightGroup(group("On track. Q3", "a^_^b", "Far  behind\nplan"));
      add(title, 0, 0, badge);

      List<RichTitleLocalization.Row> rows = RichTitleLocalization.rows(title);
      assertEquals(2, rows.size());
      assertEquals("Rule.g.On track. Q3", rows.get(0).child());
      assertEquals("Rule.g.Far  behind\nplan", rows.get(1).child());
      assertEquals("Title rule: Far behind plan", rows.get(1).label());
      assertEquals("Far behind plan", rows.get(1).seed());
      assertEquals("a^_^b", RichTitleLocalization.ruleWord(badge, "a^_^b",
                                                           translator("Rule.g.a^_^b", "x")));
   }

   @Test
   void pruneTouchesOnlyItsOwnChart() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      Viewsheet vs = new Viewsheet();
      ViewsheetInfo info = vs.getViewsheetInfo();

      for(String key : List.of("Chart1^_^Run.old", "Chart1^_^Title", "Chart1^_^X Axis Title",
                               "Chart10^_^Run.old", "Chart1^_^Run.a"))
      {
         info.setLocalID(key, "id");
      }

      RichTitleLocalization.prune(vs, "Chart1", title);
      assertEquals(Set.of("Chart1^_^Title", "Chart1^_^X Axis Title", "Chart10^_^Run.old",
                          "Chart1^_^Run.a"),
                   new HashSet<>(Arrays.asList(info.getLocalComponents())));

      RichTitleLocalization.prune(vs, "Chart1", null);
      assertEquals(Set.of("Chart1^_^Title", "Chart1^_^X Axis Title", "Chart10^_^Run.old"),
                   new HashSet<>(Arrays.asList(info.getLocalComponents())));

      RichTitleLocalization.prune(null, "Chart1", null);
   }

   @Test
   void theTitlesAndTheFootersTextIdsAreApart() {
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Revenue"));
      Viewsheet vs = new Viewsheet();
      ViewsheetInfo info = vs.getViewsheetInfo();

      for(String key : List.of("Chart1^_^Run.a", "Chart1^_^Run.b", "Chart1^_^Footer.Run.a",
                               "Chart1^_^Footer.Run.b", "Chart10^_^Footer.Run.b",
                               "Chart1^_^X Axis Title"))
      {
         info.setLocalID(key, "id");
      }

      RichTitleLocalization.pruneFooter(vs, "Chart1", title);
      assertEquals(Set.of("Chart1^_^Run.a", "Chart1^_^Run.b", "Chart1^_^Footer.Run.a",
                          "Chart10^_^Footer.Run.b", "Chart1^_^X Axis Title"),
                   new HashSet<>(Arrays.asList(info.getLocalComponents())));

      RichTitleLocalization.prune(vs, "Chart1", null);
      assertEquals(Set.of("Chart1^_^Footer.Run.a", "Chart10^_^Footer.Run.b",
                          "Chart1^_^X Axis Title"),
                   new HashSet<>(Arrays.asList(info.getLocalComponents())));

      RichTitleLocalization.pruneFooter(vs, "Chart1", null);
      assertEquals(Set.of("Chart10^_^Footer.Run.b", "Chart1^_^X Axis Title"),
                   new HashSet<>(Arrays.asList(info.getLocalComponents())));
      RichTitleLocalization.pruneFooter(null, "Chart1", null);
      assertTrue(RichTitleLocalization.footerRows(null).isEmpty());
   }

   @Test
   void theFootersTranslatorAsksForTheFootersChildren() {
      List<String> asked = new ArrayList<>();

      try(var mocked = org.mockito.Mockito.mockStatic(
         inetsoft.uql.viewsheet.internal.VSUtil.class, org.mockito.Mockito.CALLS_REAL_METHODS))
      {
         mocked.when(() -> inetsoft.uql.viewsheet.internal.VSUtil.getLocalMap(
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
            .thenReturn(new HashMap<String, String>() {
               @Override
               public String get(Object key) {
                  asked.add((String) key);
                  return null;
               }

               @Override
               public boolean isEmpty() {
                  return false;
               }
            });
         RichTitleLocalization.footerTranslator(new Viewsheet(), "Chart1").translate("Run.a");
      }

      assertEquals(List.of("Footer.Run.a"), asked);
      assertSame(RunTranslator.NONE, RichTitleLocalization.footerTranslator(null, "Chart1"));
   }

   @Test
   void translatorReadsOnlyItsOwnChart() {
      assertSame(RunTranslator.NONE, RichTitleLocalization.translator(null, "Chart1"));
      Viewsheet vs = new Viewsheet();
      assertSame(RunTranslator.NONE, RichTitleLocalization.translator(vs, null));
      assertSame(RunTranslator.NONE, RichTitleLocalization.translator(vs, "Chart1"));

      vs.getViewsheetInfo().setLocalID("Chart10^_^Run.a", "no.such.id");
      assertSame(RunTranslator.NONE, RichTitleLocalization.translator(vs, "Chart1"));

      vs.getViewsheetInfo().setLocalID("Chart1^_^Run.a", "no.such.id");
      RunTranslator tr = RichTitleLocalization.translator(vs, "Chart1");
      assertNotSame(RunTranslator.NONE, tr);
      assertNull(tr.translate("Run.a"));
      assertNull(tr.translate("Run.b"));
   }

   @Test
   void getRunFindsById() {
      RichTitle title = grid(1, 1);
      TextRun main = new TextRun("title", "Revenue");
      add(title, 0, 0, new TextRun("a", "x"), main);
      assertSame(main, title.getRun("title"));
      assertNull(title.getRun("zz"));
   }

   private static RunTranslator translator(String child, String text) {
      return c -> child.equals(c) ? text : null;
   }

   private static RunHighlightGroup group(String... names) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(String name : names) {
         RunHighlight rule = new RunHighlight();
         rule.setName(name);
         group.addHighlight(name, rule);
      }

      return group;
   }

   private static void add(RichTitle title, int row, int col, TitleRun... runs) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().addAll(Arrays.asList(runs));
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
}
