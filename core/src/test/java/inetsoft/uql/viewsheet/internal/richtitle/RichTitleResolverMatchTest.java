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
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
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

import java.awt.Color;
import java.awt.Font;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverMatchTest {
   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private static ResolvedRichTitle resolve(boolean dark, TitleRun... runs) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(TitleRun run : runs) {
         cell.getRuns().add(run);
      }

      rt.getCells().add(cell);
      return RichTitleResolver.resolve(rt, format(), null, 400, 20, 0, dark,
                                       new FakeTextMeasurer());
   }

   private static ResolvedRun resolveFirst(TitleRun run, boolean dark) {
      return resolve(dark, run).getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private static RunHighlightGroup match(TitleRun run, RunHighlight rule) {
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      run.setHighlightGroup(group);
      run.setMatchName(rule.getName());
      return group;
   }

   private static RunHighlight plain(String name) {
      return RichTitleRuleFixtures.rule(name, XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0);
   }

   private static Color rgb(int value) {
      return new Color(value);
   }

   @Test
   void aTextRuleSetsColourAndFont() {
      TextRun run = new TextRun("r1", "Revenue");
      run.setForeground(RunColor.fixed(rgb(0x123456)));
      RunHighlight rule = plain("Bad");
      rule.setRunForeground(RunColor.tone(Tone.BAD));
      rule.setFont(new StyleFont("Roboto", Font.BOLD, 20));
      match(run, rule);

      ResolvedRun light = resolveFirst(run, false);
      assertEquals(Tone.BAD.ink(false), light.getAwtColor());
      assertEquals(Font.BOLD, light.getAwtFont().getStyle());
      assertEquals(20, light.getAwtFont().getSize());
      assertEquals(Tone.BAD.ink(true), resolveFirst(run, true).getAwtColor());
   }

   @Test
   void aFontOnlyRuleKeepsTheColour() {
      TextRun run = new TextRun("r1", "Revenue");
      run.setForeground(RunColor.fixed(rgb(0x123456)));
      RunHighlight rule = plain("Big");
      rule.setFont(new StyleFont("Roboto", Font.BOLD, 20));
      match(run, rule);

      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(rgb(0x123456), resolved.getAwtColor());
      assertEquals(20, resolved.getAwtFont().getSize());
   }

   @Test
   void aSymbolRuleSetsOnlyColour() {
      SymbolRun run = new SymbolRun("r1", SymbolShape.UP);
      run.setFont(new StyleFont("Roboto", Font.PLAIN, 12));
      RunHighlight rule = plain("Red");
      rule.setRunForeground(RunColor.fixed(rgb(0xFF0000)));
      rule.setRunBackground(RunColor.tone(Tone.GOOD));
      rule.setFont(new StyleFont("Roboto", Font.PLAIN, 30));
      match(run, rule);

      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(rgb(0xFF0000), resolved.getAwtColor());
      assertEquals(12, resolved.getAwtFont().getSize());
   }

   @Test
   void aBadgeRuleBeatsThePickedPill() {
      BadgeRun run = new BadgeRun("r1", "Up");
      run.setBackground(RunColor.tone(Tone.GOOD));
      run.setForeground(RunColor.tone(Tone.GOOD));
      RunHighlight rule = plain("Bad");
      rule.setRunForeground(RunColor.tone(Tone.BAD));
      rule.setRunBackground(RunColor.tone(Tone.BAD));
      match(run, rule);

      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(Tone.BAD.fill(false), resolved.getBadge().getAwtFill());
      assertEquals(Tone.BAD.ink(false), resolved.getAwtColor());
   }

   @Test
   void aBadgeRuleBackgroundToneAloneTakesItsInk() {
      BadgeRun run = new BadgeRun("r1", "Up");
      RunHighlight rule = plain("Warn");
      rule.setRunBackground(RunColor.tone(Tone.WARNING));
      match(run, rule);

      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(Tone.WARNING.fill(false), resolved.getBadge().getAwtFill());
      assertEquals(Tone.WARNING.ink(false), resolved.getAwtColor());
   }

   @Test
   void theLeadingSymbolTakesTheMatchedInk() {
      BadgeRun run = new BadgeRun("r1", "Up");
      run.setLeading(SymbolShape.AUTO);
      run.setDriver("x");
      run.getDriver().setRValue(5);
      RunHighlight rule = plain("Bad");
      rule.setRunForeground(RunColor.tone(Tone.BAD));
      rule.setRunBackground(RunColor.tone(Tone.BAD));
      match(run, rule);

      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(Tone.BAD.ink(false), resolved.getAwtColor());
      assertEquals(Tone.BAD.ink(false), resolved.getBadge().getSymbol().getAwtColor());
      assertEquals(SymbolShape.UP.svgPath(), resolved.getBadge().getSymbol().getPath());
   }

   @Test
   void aLeadingDriverPointsItsOwnWay() {
      BadgeRun run = new BadgeRun("r1", "Up");
      run.setLeading(SymbolShape.AUTO);
      run.setDriver("x");
      run.getDriver().setRValue(5);
      run.setLeadingDriver("y");
      run.getLeadingDriver().setRValue(-1);
      RunHighlight rule = plain("Better");
      rule.setRunForeground(RunColor.tone(Tone.GOOD));
      rule.setRunBackground(RunColor.tone(Tone.GOOD));
      match(run, rule);

      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(SymbolShape.DOWN.svgPath(), resolved.getBadge().getSymbol().getPath());
      assertEquals(Tone.GOOD.ink(false), resolved.getBadge().getSymbol().getAwtColor());
   }

   @Test
   void theStateWordJoinsTheBadgeText() {
      BadgeRun run = new BadgeRun("r1", "8.3%");
      run.setShowStateWord(true);
      assertEquals("8.3%", resolveFirst(run, false).getText());
      match(run, plain("Worse"));
      assertEquals("8.3% Worse", resolveFirst(run, false).getText());

      BadgeRun empty = new BadgeRun("r1", "");
      empty.setShowStateWord(true);
      match(empty, plain("Worse"));
      assertEquals("Worse", resolveFirst(empty, false).getText());
   }

   @Test
   void aHiddenRunHasNoContent() {
      TextRun hidden = new TextRun("r1", "gone");
      hidden.setDriver("$(x)");
      hidden.getDriver().setRValue(null);
      hidden.setHideWhenEmpty(true);
      TextRun shown = new TextRun("r2", "here");

      List<ResolvedRun> runs = resolve(false, hidden, shown).getCells().get(0).getLines()
         .get(0).getRuns();
      assertEquals(1, runs.size());
      assertEquals("here", runs.get(0).getText());
   }

   @Test
   void theLaneNeverGoesBelowTheMinimumWhenEverythingCollapses() {
      TextRun hidden = new TextRun("r1", "gone");
      hidden.setDriver("$(x)");
      hidden.getDriver().setRValue(null);
      hidden.setHideWhenEmpty(true);
      assertEquals(20, resolve(false, hidden).getLaneHeight());
   }

   @Test
   void aRuleToneFollowsTheLook() {
      TextRun run = new TextRun("r1", "Revenue");
      RunHighlight rule = plain("Bad");
      rule.setRunForeground(RunColor.tone(Tone.BAD));
      match(run, rule);
      assertEquals(Tone.BAD.ink(false), resolveFirst(run, false).getAwtColor());
      assertEquals(Tone.BAD.ink(true), resolveFirst(run, true).getAwtColor());
      assertTrue(!Tone.BAD.ink(false).equals(Tone.BAD.ink(true)));
      assertNull(run.getForeground());
   }
}
