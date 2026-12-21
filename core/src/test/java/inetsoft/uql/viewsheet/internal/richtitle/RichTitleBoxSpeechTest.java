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
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleBoxSpeechTest {
   @Test
   void aMatchedBoxSaysItsRuleAfterItsCell() {
      assertEquals("99.3% SLA, Warning, Service uptime",
                   RichTitleSpeech.sentence(title(true, false), new VSCompositeFormat()));
   }

   @Test
   void noMatchSaysNothingMore() {
      assertEquals("99.3% SLA, Service uptime",
                   RichTitleSpeech.sentence(title(false, false), new VSCompositeFormat()));
   }

   @Test
   void aBadgeSayingTheSameWordIsNotRepeated() {
      RichTitle t = title(true, false);
      BadgeRun badge = badge("Warning");
      t.getCells().get(0).getRuns().add(badge);
      String text = RichTitleSpeech.sentence(t, new VSCompositeFormat());
      assertTrue(text.contains("Warning"), text);
      assertEquals(text.indexOf("Warning"), text.lastIndexOf("Warning"), text);
   }

   @Test
   void aDifferentBadgeWordIsStillSaid() {
      RichTitle t = title(true, false);
      BadgeRun badge = badge("Worse");
      badge.setPolarity(Polarity.HIGHER_WORSE);
      t.getCells().get(0).getRuns().add(badge);
      String text = RichTitleSpeech.sentence(t, new VSCompositeFormat());
      assertTrue(text.contains("Worse"), text);
      assertTrue(text.contains("Warning"), text);
   }

   @Test
   void theRuleNameIsTranslated() {
      RunTranslator tr = Map.of("Rule.r9.Warning", "Avertissement")::get;
      String text = RichTitleSpeech.sentence(title(true, false), new VSCompositeFormat(), tr);
      assertTrue(text.contains("Avertissement"), text);
      assertFalse(text.contains("Warning"), text);
   }

   @Test
   void altTextStillWins() {
      RichTitle t = title(true, false);
      t.setAltTextValue("Uptime card");
      assertEquals("Uptime card", RichTitleSpeech.sentence(t, new VSCompositeFormat()));
   }

   @Test
   void aCellWithNothingToSayAddsNoWord() {
      RichTitle t = title(true, false);
      TextRun hidden = new TextRun("h", "gone");
      hidden.setDriver("=driver");
      hidden.setHideWhenEmpty(true);
      TitleCell cell = new TitleCell(1, 0);
      cell.getRuns().add(hidden);
      cell.setBox(box("r8", "Warning"));
      t.getCells().add(cell);
      t.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      String text = RichTitleSpeech.sentence(t, new VSCompositeFormat());
      assertEquals(text.indexOf("Warning"), text.lastIndexOf("Warning"), text);
   }

   @Test
   void theOneLineTextLeavesTheRuleOut() {
      RichTitle t = title(true, false);
      assertFalse(RichTitleText.flatten(t, new VSCompositeFormat()).contains("Warning"));
      assertFalse(String.valueOf(RichTitleText.plainValue(t, new VSCompositeFormat()))
                     .contains("Warning"));
   }

   @Test
   void everyBoxRuleGetsALocalizationRow() {
      RichTitle t = title(true, false);
      assertTrue(RichTitleLocalization.rows(t).contains(new RichTitleLocalization.Row(
         "Rule.r9.Warning", "Title box rule: Warning", "Warning")));
      assertTrue(RichTitleLocalization.children(t).contains("Rule.r9.Warning"));

      RichTitle plain = title(false, true);
      assertTrue(RichTitleLocalization.rows(plain).stream()
                    .noneMatch(row -> row.child().startsWith("Rule.")));
   }

   @Test
   void aBadgeRuleRowIsLabelledApartFromTheBoxRuleRow() {
      RichTitle t = title(true, false);
      BadgeRun badge = badge("Warning");
      badge.setPolarity(Polarity.HIGHER_WORSE);
      t.getCells().get(0).getRuns().add(badge);
      var rows = RichTitleLocalization.rows(t);
      var boxRow = rows.stream().filter(r -> r.child().equals("Rule.r9.Warning")).findFirst().get();
      var badgeRow = rows.stream()
         .filter(r -> r.child().startsWith("Rule.") && !r.child().equals("Rule.r9.Warning"))
         .findFirst().get();
      assertEquals("Title box rule: Warning", boxRow.label());
      assertEquals("Title rule: Warning", badgeRow.label());
      assertEquals("Warning", badgeRow.seed());
   }

   @Test
   void aBoxWithoutAnIdUsesThePlainName() {
      CellBox box = box(null, "Warning");
      RunTranslator tr = Map.of("Rule.null.Warning", "X")::get;
      assertEquals("Warning", RichTitleLocalization.boxRuleWord(box, "Warning", tr));
      assertNull(RichTitleLocalization.ruleChild((String) null, "Warning"));
   }

   private static BadgeRun badge(String match) {
      BadgeRun badge = new BadgeRun("g", "12%");
      badge.setShowStateWord(true);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_WORSE));
      badge.getHighlightGroup().addHighlight(match,
         RichTitleRuleFixtures.rule(match, XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0));
      badge.setMatchName(match);
      return badge;
   }

   private static CellBox box(String id, String match) {
      CellBox box = new CellBox();
      box.setId(id);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Warning", RichTitleRuleFixtures.rule(
         "Warning", XSchema.DOUBLE, XCondition.LESS_THAN, 99.5));
      box.setHighlightGroup(group);
      box.setMatchName(match);
      return box;
   }

   private static RichTitle title(boolean matched, boolean noRules) {
      RichTitle t = new RichTitle();
      t.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      t.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      t.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell first = new TitleCell(0, 0);
      TextRun value = new TextRun("a", "99.3%");
      TextRun label = new TextRun("b", "SLA");
      label.setBreakBefore(true);
      first.getRuns().add(value);
      first.getRuns().add(label);
      CellBox box = box("r9", matched ? "Warning" : null);

      if(noRules) {
         box.setHighlightGroup(null);
      }

      first.setBox(box);
      TitleCell second = new TitleCell(0, 1);
      second.getRuns().add(new TextRun("c", "Service uptime"));
      t.getCells().add(first);
      t.getCells().add(second);
      return t;
   }
}
