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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.XCondition;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleRuntimeTitleTest {
   @Test
   void anUntouchedTitleIsReturnedAsItIs() {
      RichTitle title = title(new TextRun("r1", "x"));
      assertSame(title, title.runtimeTitle());
      title.beginScript();
      title.endScript();
      assertSame(title, title.runtimeTitle(), "a script that writes nothing");
      title.overrideRun("r1", VALUE, "y");
      assertNotSame(title, title.runtimeTitle());
      title.overrideRun("r1", VALUE, RichTitle.INHERIT);
      assertSame(title, title.runtimeTitle(), "all back to the design");
   }

   @Test
   void theRuntimeTitleHasNoOverridesOfItsOwn() {
      RichTitle title = title(new TextRun("r1", "x"));
      title.overrideRun("r1", VALUE, "y");
      title.overrideRun("r1", NULL_TEXT, "n");
      RichTitle runtime = title.runtimeTitle();
      assertFalse(runtime.hasOverrides());
      assertSame(runtime, runtime.runtimeTitle());
      assertEquals("y", text(runtime.clone(), "r1"), "a clone of it draws the same");
      assertTrue(runtime.clone().getRun("r1").isScripted(NULL_TEXT));
   }

   @Test
   void aScriptedValueIsFormattedAsTheRunIs() {
      TextRun run = new TextRun("r1", "Revenue");
      run.setFormat(new XFormatInfo("DecimalFormat", "$#,##0"));
      RichTitle title = title(run);
      title.overrideRun("r1", VALUE, 1234);
      assertEquals("$1,234", text(title, "r1"));
      title.overrideRun("r1", VALUE, new Object[] { 7, 8 });
      assertEquals("$7", text(title, "r1"), "the first item of an array");
   }

   @Test
   void aScriptedTextIsNeverEvaluated() {
      for(String value : new String[] { "=1+2", "$(region)", "<b>x</b>", "" }) {
         RichTitle title = title(new TextRun("r1", "Revenue"));
         title.overrideRun("r1", VALUE, value);
         assertEquals(value, text(title, "r1"));
      }
   }

   @Test
   void aNullValueIsMissing() {
      TextRun run = new TextRun("r1", "Revenue");
      run.setNullText("n/a");
      RichTitle title = title(run);
      title.overrideRun("r1", VALUE, null);
      assertEquals("n/a", text(title, "r1"), "not the design text");

      run.setHideWhenEmpty(true);
      assertNull(content(title).get("r1"), "hide when missing applies");
   }

   @Test
   void aTranslationNeverReplacesTheScriptsText() {
      SymbolRun info = new SymbolRun("r2", SymbolShape.INFO);
      info.setTooltipValue("About");
      TextRun missing = new TextRun("r3", "=x");
      missing.setNullText("none");
      RichTitle title = title(new TextRun("r1", "Revenue"), info, missing);
      title.setAltTextValue("Sentence");
      RunTranslator all = child -> "translated " + child;
      Map<String, RunContent> before = content(title, all);
      assertEquals("translated Run.r1", before.get("r1").getText(), "premise");
      assertEquals("translated Info.r2", before.get("r2").getTooltip(), "premise");
      assertEquals("translated NullText.r3", before.get("r3").getText(), "premise");
      assertEquals("translated SpokenSentence", RichTitleSpeech.sentence(title, null, all),
                   "premise");

      title.overrideRun("r1", VALUE, "Revenue");
      title.overrideRun("r2", TOOLTIP, "About");
      title.overrideRun("r3", NULL_TEXT, "none");
      title.overrideAltText("Sentence");
      Map<String, RunContent> after = content(title, all);
      assertEquals("Revenue", after.get("r1").getText());
      assertEquals("About", after.get("r2").getTooltip());
      assertEquals("none", after.get("r3").getText());
      assertEquals("Sentence", RichTitleSpeech.sentence(title.runtimeTitle(), null, all));
   }

   @Test
   void aScriptedDriverTurnsTheSymbols() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.AUTO);
      BadgeRun badge = new BadgeRun("r2", "12%");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("0.12");
      RichTitle title = title(symbol, badge);
      assertEquals(SymbolShape.UP, content(title).get("r2").getShape(), "premise");

      title.overrideRun("r1", DRIVER, -0.2);
      title.overrideRun("r2", DRIVER, -0.2);
      assertEquals(SymbolShape.DOWN, content(title).get("r1").getShape());
      assertEquals(SymbolShape.DOWN, content(title).get("r2").getShape());
      assertEquals(-0.2, title.runtimeTitle().getRun("r1").getDriverValue());

      title.overrideRun("r2", DRIVER, null);
      assertNull(title.runtimeTitle().getRun("r2").getDriverValue(), "missing, not the design");
      badge.setHideWhenEmpty(true);
      assertNull(content(title).get("r2"));
   }

   @Test
   void aHiddenRunTakesNoSpaceAndStaysInTheList() {
      TextRun middle = new TextRun("r2", "middle");
      middle.setBreakBefore(true);
      TextRun below = new TextRun("r3", "below");
      RichTitle title = title(new TextRun("r1", "a"), middle, below);
      ResolvedRichTitle before = resolve(title);
      assertEquals(2, before.getCells().get(0).getLines().size(), "premise");

      title.overrideRun("r2", VISIBLE, false);
      RichTitle runtime = title.runtimeTitle();
      assertEquals(List.of("r1", "r2", "r3"),
                   runtime.getRuns().stream().map(TitleRun::getId).toList());
      assertTrue(runtime.getRun("r2").isScriptHidden());
      assertFalse(runtime.getRun("r1").isScriptHidden());
      List<ResolvedLine> lines = resolve(title).getCells().get(0).getLines();
      assertEquals(2, lines.size(), "its line break still applies");
      assertEquals(1, lines.get(1).getRuns().size());
      assertEquals(0, lines.get(1).getRuns().get(0).getX(), "no gap is left");

      title.overrideRun("r3", VISIBLE, false);
      assertTrue(resolve(title).getContentHeight() < before.getContentHeight(),
                 "an empty line goes");
   }

   @Test
   void visibleTrueDoesNotOverrideHideWhenMissing() {
      TextRun run = new TextRun("r1", "=x");
      run.setHideWhenEmpty(true);
      RichTitle title = title(run);
      title.overrideRun("r1", VISIBLE, true);
      assertNull(content(title).get("r1"));

      title.overrideRun("r1", VALUE, 3);
      assertEquals("3", text(title, "r1"));
      title.overrideRun("r1", VISIBLE, false);
      assertNull(content(title).get("r1"));
   }

   @Test
   void anOwnVisibleTrueBeatsAnOutsideFalse() {
      RichTitle title = title(new TextRun("r1", "x"));
      title.overrideRun("r1", VISIBLE, false);
      title.beginScript();
      title.overrideRun("r1", VISIBLE, true);
      title.endScript();
      assertEquals("x", text(title, "r1"));
   }

   @Test
   void everyKindCanBeHidden() {
      RichTitle title = kinds();

      for(TitleRun run : title.getRuns()) {
         assertNotNull(content(title).get(run.getId()), "premise: drawn");
         title.overrideRun(run.getId(), VISIBLE, false);
         assertNull(content(title).get(run.getId()), run.getId());
      }

      assertNull(RichTitleText.flatten(title.runtimeTitle(), null));
      assertEquals(0, resolve(title).getCells().size());
      assertTrue(RichTitleFootnote.notes(title.runtimeTitle(), null, null).isEmpty());
   }

   @Test
   void aHiddenCellDrawsNothingWhateverItsRunsSay() {
      RichTitle title = title(new TextRun("r1", "x"), new TextRun("r2", "y"));
      title.getCell(0, 0).setBox(new CellBox());
      assertEquals(1, resolve(title).getCells().size(), "premise");

      title.overrideCell(0, 0, VISIBLE, false);
      title.overrideRun("r1", VISIBLE, true);
      assertTrue(title.runtimeTitle().getCell(0, 0).isScriptHidden());
      assertTrue(content(title).isEmpty());
      assertEquals(0, resolve(title).getCells().size(), "its box included");

      title.overrideCell(0, 0, VISIBLE, true);
      assertFalse(title.runtimeTitle().getCell(0, 0).isScriptHidden());
      assertEquals(1, resolve(title).getCells().size());
   }

   @Test
   void aColourReachesEveryKind() {
      RichTitle title = kinds();
      Map<String, RunContent> design = content(title);

      for(TitleRun run : title.getRuns()) {
         title.overrideRun(run.getId(), COLOR, RED);
         assertEquals(Color.RED, content(title).get(run.getId()).getColor(), run.getId());
         title.overrideRun(run.getId(), COLOR, null);
         assertEquals(design, content(title), "null goes back to the design");
      }
   }

   @Test
   void aToneOnABadgeSetsInkAndFillAndAHexOnlyTheInk() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setBackground(RunColor.tone(Tone.GOOD));
      badge.setForeground(RunColor.tone(Tone.GOOD));
      RichTitle title = title(badge);

      for(boolean dark : new boolean[] { false, true }) {
         assertBadge(title, dark, RunColor.tone(Tone.BAD), Tone.BAD.ink(dark), Tone.BAD.fill(dark));
         assertBadge(title, dark, RED, Color.RED, Tone.GOOD.fill(dark));
         assertBadge(title, dark, null, Tone.GOOD.ink(dark), Tone.GOOD.fill(dark));
      }
   }

   private static void assertBadge(RichTitle title, boolean dark, RunColor color, Color ink,
                                   Color fill)
   {
      title.overrideRun("r1", COLOR, color);
      RunContent content = RichTitleResolver.content(title.runtimeTitle(), null, dark).get("r1");
      assertEquals(ink, content.getColor());
      assertEquals(fill, content.getFill());
   }

   @Test
   void aMatchedRuleBeatsTheScriptFieldByField() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setDriver("0");
      RunHighlight rule = highRule();
      rule.setRunForeground(RunColor.tone(Tone.WARNING));
      badge.setHighlightGroup(group(rule));
      RichTitle title = title(badge);
      Font scripted = new Font("Dialog", Font.PLAIN, 20);
      title.overrideRun("r1", COLOR, RunColor.tone(Tone.BAD));
      title.overrideRun("r1", FONT, scripted);
      title.overrideRun("r1", DRIVER, 500);
      match(title);
      assertEquals("High", badge.getMatchName(), "matched on the scripted number");

      RunContent content = content(title).get("r1");
      assertEquals(Tone.WARNING.ink(false), content.getColor(), "the rule's own field");
      assertEquals(Tone.BAD.fill(false), content.getFill(), "a field the rule leaves unset");
      assertEquals(scripted, content.getFont());

      rule.setFont(new Font("Dialog", Font.BOLD, 9));
      assertEquals(rule.getFont(), content(title).get("r1").getFont());
   }

   @Test
   void theRulesReadTheScriptedDriverElseTheScriptedValue() {
      TextRun run = new TextRun("r1", "5");
      run.setHighlightGroup(group(highRule()));
      RichTitle title = title(run);
      title.overrideRun("r1", VALUE, 500);
      match(title);
      assertEquals("High", run.getMatchName());

      title.overrideRun("r1", DRIVER, 1);
      match(title);
      assertNull(run.getMatchName());
   }

   @Test
   void aSeriesColourIsSeenByTheTitle() {
      RichTitle title = title(new TextRun("r1", "x"));
      SeriesKey key = SeriesKey.value("Region", "West");
      title.overrideRun("r1", COLOR, RunColor.series(key));
      assertFalse(title.hasSeries());
      RichTitle runtime = title.runtimeTitle();
      assertTrue(runtime.hasSeries());
      SeriesColors colors = series -> key.equals(series) ? Color.ORANGE : null;
      assertEquals(Color.ORANGE, RichTitleResolver.content(
         runtime, null, false, colors, false).get("r1").getColor());
   }

   @Test
   void aScriptedColourDoesNotChangeWhenARunHides() {
      SymbolRun dot = new SymbolRun("r1", SymbolShape.DOT);
      dot.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      dot.setHideWhenEmpty(true);
      dot.setSeriesPresent(true);
      TextRun missing = new TextRun("r2", "=x");
      missing.setHideWhenEmpty(true);
      RichTitle title = title(dot, missing);
      title.overrideRun("r1", COLOR, RED);
      title.overrideRun("r2", COLOR, RunColor.series(SeriesKey.value("Region", "East")));
      assertNotNull(content(title).get("r1"), "a recoloured dot of a present series");
      assertNull(content(title).get("r2"), "a missing value");

      dot.setSeriesPresent(false);
      assertNull(content(title).get("r1"), "still follows its own series");
   }

   @Test
   void fontFormatAndNoDataTextReachTheRun() {
      TextRun run = new TextRun("r1", "=x");
      run.getValue().setRValue(4820000);
      run.setFormat(new XFormatInfo("DecimalFormat", "$#,##0"));
      RichTitle title = title(run);
      Font font = new Font("Dialog", Font.PLAIN, 40);
      title.overrideRun("r1", FONT, font);
      title.overrideRun("r1", FORMAT, new XFormatInfo("DecimalFormat", "0.00"));
      title.overrideRun("r1", NULL_TEXT, "-");
      assertEquals("4820000.00", text(title, "r1"));
      assertEquals(font, content(title).get("r1").getFont());
      title.overrideRun("r1", VALUE, null);
      assertEquals("-", text(title, "r1"));

      title.overrideRun("r1", FORMAT, null);
      title.overrideRun("r1", VALUE, 5);
      assertEquals("$5", text(title, "r1"));
   }

   @Test
   void aShapeAndTooltipReachTheSymbol() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.INFO);
      symbol.setTooltipValue("About");
      RichTitle title = title(new TextRun("r0", "Revenue"), symbol);
      title.overrideRun("r1", TOOLTIP, "New");
      assertEquals("New", content(title).get("r1").getTooltip());
      assertEquals("New", RichTitleFootnote.notes(title.runtimeTitle(), null, null).get(0).text());

      title.overrideRun("r1", TOOLTIP, null);
      assertNull(content(title).get("r1"), "an info symbol with no text hides");

      title.overrideRun("r1", SHAPE, SymbolShape.DOWN);
      assertEquals(SymbolShape.DOWN, content(title).get("r1").getShape());
      assertFalse(title.runtimeTitle().hasInfo());
   }

   @Test
   void aStateWordCanBeSwitchedOn() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setDriver("5");
      badge.setHighlightGroup(Polarity.HIGHER_BETTER.seededRules());
      RichTitle title = title(badge);
      match(title);
      assertEquals("x", text(title, "r1"), "premise");
      title.overrideRun("r1", SHOW_STATE_WORD, true);
      assertEquals("x Better", text(title, "r1"));
   }

   // the conditions are what the dialog's seedPair() posts
   @Test
   void aPairTheDialogSavesIsTheSeededPair() throws Exception {
      for(Polarity polarity : Polarity.values()) {
         RichTitle title = title(new BadgeRun("r1", "x"));
         RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
         boolean better = polarity == Polarity.HIGHER_BETTER;
         String rules = "[" + draftRule(better ? "Better" : "Worse", 4,
                                        better ? "tone:good" : "tone:bad") + "," +
            draftRule(better ? "Worse" : "Better", 3, better ? "tone:bad" : "tone:good") + "]";
         ObjectMapper mapper = new ObjectMapper();
         draft.getCells().get(0).getRuns().get(0).setPolarity(polarity.name());
         draft.getCells().get(0).getRuns().get(0).setHighlights(List.of(
            mapper.readValue(rules, RichTitleDraft.Rule[].class)));
         BadgeRun saved = (BadgeRun) RichTitleDrafts.toRichTitle(draft).getRun("r1");
         assertEquals(polarity, saved.getPolarity());
         assertEquals(2, saved.getHighlightGroup().getRules().size(), "premise: both saved");
         assertEquals(0, ((Condition) saved.getHighlightGroup().getRules().get(0)
            .getConditionGroup().getConditionItem(0).getXCondition()).getValue(0),
                      "premise: an int until the title is reopened");
         assertTrue(polarity.isSeeded(saved.getHighlightGroup()), "as saved");
         assertTrue(polarity.isSeeded(((BadgeRun) parse(xml(title(saved))).getRun("r1"))
                                         .getHighlightGroup()), "after a reopen");
         assertTrue(polarity.isSeeded(RichTitleRuleFixtures.pair(polarity)));
      }

      assertFalse(Polarity.HIGHER_BETTER.isSeeded(Polarity.HIGHER_WORSE.seededRules()));
      assertFalse(Polarity.HIGHER_BETTER.isSeeded(null));
   }

   private static String draftRule(String name, int operation, String tone) {
      String ref = "\"name\":\"Driver\",\"view\":\"Driver\",\"dataType\":\"double\"";
      return "{\"name\":\"" + name + "\",\"conditions\":[{\"jsonType\":\"condition\"," +
         "\"field\":{\"classType\":\"ColumnRef\"," + ref + ",\"dataRefModel\":{\"classType\":" +
         "\"AttributeRef\",\"attribute\":\"Driver\"," + ref + "}},\"operation\":" + operation +
         ",\"values\":[{\"value\":0,\"type\":\"VALUE\"}],\"level\":0,\"equal\":false," +
         "\"negated\":false}],\"foreground\":\"" + tone + "\",\"background\":\"" + tone +
         "\",\"font\":null}";
   }

   @Test
   void aPolaritySwapsTheSeededPair() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setDriver("5");
      badge.setPolarity(Polarity.HIGHER_BETTER);
      badge.setHighlightGroup(Polarity.HIGHER_BETTER.seededRules());
      RichTitle title = title(badge);
      match(title);
      assertEquals(Tone.GOOD.ink(false), content(title).get("r1").getColor(), "premise");
      assertEquals("x Better", sentence(title), "premise");

      title.overrideRun("r1", POLARITY, Polarity.HIGHER_WORSE);
      match(title);
      assertEquals(Tone.BAD.ink(false), content(title).get("r1").getColor());
      assertEquals(Tone.BAD.fill(false), content(title).get("r1").getFill());
      assertEquals("x Worse", sentence(title));
      assertEquals(Polarity.HIGHER_BETTER.seededRules(), badge.getHighlightGroup(),
                   "the design rules stay");

      title.overrideRun("r1", POLARITY, null);
      match(title);
      assertEquals(Tone.GOOD.ink(false), content(title).get("r1").getColor());

      title.overrideRun("r1", POLARITY, RichTitle.NO_POLARITY);
      match(title);
      assertFalse(title.runtimeTitle().hasRules());
      assertNull(((BadgeRun) title.runtimeTitle().getRun("r1")).getPolarity());
      assertEquals(Tone.NEUTRAL.ink(false), content(title).get("r1").getColor());
      assertEquals("x", sentence(title));
   }

   @Test
   void aPolarityGivesABadgeWithoutRulesThePair() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setDriver("-5");
      RichTitle title = title(badge);
      title.overrideRun("r1", POLARITY, Polarity.HIGHER_WORSE);
      match(title);
      assertEquals(Tone.GOOD.ink(false), content(title).get("r1").getColor());
      assertNull(badge.getHighlightGroup());

      title.overrideRun("r1", POLARITY, RichTitle.NO_POLARITY);
      assertFalse(title.runtimeTitle().hasRules());
   }

   @Test
   void aPolarityLeavesEditedRulesAlone() {
      RunHighlightGroup recoloured = Polarity.HIGHER_BETTER.seededRules();
      recoloured.getRules().get(0).setRunForeground(RED);
      RunHighlightGroup threshold = new RunHighlightGroup();
      threshold.addHighlight("Better", pairRule("Better", XCondition.GREATER_THAN, 1, Tone.GOOD));
      threshold.addHighlight("Worse", pairRule("Worse", XCondition.LESS_THAN, 0, Tone.BAD));
      RunHighlightGroup oneLeft = Polarity.HIGHER_BETTER.seededRules();
      oneLeft.removeHighlight("Worse");
      RunHighlightGroup added = Polarity.HIGHER_BETTER.seededRules();
      added.addHighlight("High", highRule());

      List<RunHighlightGroup> groups =
         List.of(recoloured, threshold, oneLeft, added, group(highRule()));

      for(RunHighlightGroup edited : groups) {
         for(Object polarity : new Object[] { Polarity.HIGHER_WORSE, RichTitle.NO_POLARITY }) {
            BadgeRun badge = new BadgeRun("r1", "x");
            badge.setPolarity(Polarity.HIGHER_BETTER);
            badge.setHighlightGroup(edited);
            RichTitle title = title(badge);
            title.overrideRun("r1", POLARITY, polarity);
            BadgeRun runtime = (BadgeRun) title.runtimeTitle().getRun("r1");
            assertEquals(edited, runtime.getHighlightGroup());
            assertEquals(polarity == RichTitle.NO_POLARITY ? null : polarity,
                         runtime.getPolarity(), "only the wording follows");
         }
      }
   }

   private static RunHighlight pairRule(String name, int operation, int value, Tone tone) {
      RunHighlight rule = RichTitleRuleFixtures.rule(name, XSchema.DOUBLE, operation, value);
      rule.setRunForeground(RunColor.tone(tone));
      rule.setRunBackground(RunColor.tone(tone));
      return rule;
   }

   @Test
   void aBackgroundOnACellWithNoBoxDrawsTheDefaultBox() {
      RichTitle title = title(new TextRun("r1", "x"));
      ResolvedCell plain = resolve(title).getCells().get(0);
      title.overrideCell(0, 0, BACKGROUND, RED);
      CellBox box = title.runtimeTitle().getCell(0, 0).getBox();
      assertEquals(new Insets(3, 8, 3, 8), box.getPadding());
      ResolvedCell cell = resolve(title).getCells().get(0);
      assertEquals(Color.RED, cell.getBackgroundColor());
      assertEquals(plain.getHeight() + 6, cell.getHeight());

      title.overrideCell(0, 0, BACKGROUND, null);
      assertSame(title, title.runtimeTitle(), "no box again");
   }

   @Test
   void aBackgroundKeepsTheRestOfTheBox() {
      RichTitle title = title(new TextRun("r1", "x"));
      CellBox box = new CellBox();
      box.setPadding(new Insets(1, 2, 3, 4));
      box.setRadius(9);
      box.setFill(true);
      box.setForeground(RunColor.tone(Tone.GOOD));
      title.getCell(0, 0).setBox(box);
      title.overrideCell(0, 0, BACKGROUND, RED);
      CellBox expected = box.clone();
      expected.setBackground(RED);
      assertEquals(expected, title.runtimeTitle().getCell(0, 0).getBox());
      assertNull(box.getBackground(), "the design box is untouched");
   }

   @Test
   void aForegroundAloneMovesNothing() {
      TextRun own = new TextRun("r2", "y");
      own.setForeground(RunColor.fixed(Color.BLUE));
      RichTitle title = title(new TextRun("r1", "x"), own);
      ResolvedCell before = resolve(title).getCells().get(0);
      title.overrideCell(0, 0, FOREGROUND, RED);
      ResolvedCell after = resolve(title).getCells().get(0);
      assertEquals(Color.RED, content(title).get("r1").getColor());
      assertEquals(Color.BLUE, content(title).get("r2").getColor(), "a run's own colour stays");
      assertEquals(before.getHeight(), after.getHeight());
      assertEquals(before.getWidth(), after.getWidth());
      assertEquals(before.getLines().get(0).getX(), after.getLines().get(0).getX());
      assertNull(after.getBackgroundColor());
   }

   @Test
   void bothBoxColoursGiveTheSameBoxInEitherOrder() {
      RichTitle one = title(new TextRun("r1", "x"));
      one.overrideCell(0, 0, FOREGROUND, RED);
      one.overrideCell(0, 0, BACKGROUND, RunColor.tone(Tone.BAD));
      RichTitle two = title(new TextRun("r1", "x"));
      two.overrideCell(0, 0, BACKGROUND, RunColor.tone(Tone.BAD));
      two.overrideCell(0, 0, FOREGROUND, RED);
      assertEquals(one.runtimeTitle(), two.runtimeTitle());
      assertEquals(new Insets(3, 8, 3, 8),
                   one.runtimeTitle().getCell(0, 0).getBox().getPadding());
   }

   @Test
   void moreLinesLetTheCellWrap() {
      RichTitle title = title(new TextRun("r1", "a title long enough to need a second line"));
      int height = resolve(title, 160).getContentHeight();
      title.overrideCell(0, 0, MAX_LINES, 2);
      assertEquals(2, title.runtimeTitle().getCell(0, 0).getMaxLines());
      assertTrue(resolve(title, 160).getContentHeight() > height);
      assertEquals(1, title.getCell(0, 0).getMaxLines());
   }

   @Test
   void aCellIsFoundWhereItStarts() {
      RichTitle title = title(new TextRun("r1", "x"));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      title.getCells().get(0).setColSpan(2);
      assertSame(title.getCells().get(0), title.getCell(0, 0));
      assertNull(title.getCell(0, 1), "covered by a span");
      assertNull(title.getCell(1, 0));
      assertNull(title.getCell(-1, 0));

      title.getCells().add(new TitleCell(5, 5));
      assertNull(title.getCell(5, 5), "outside the grid nothing is drawn");
   }

   @Test
   void theSpokenSentenceCanBeSet() {
      RichTitle title = title(new TextRun("r1", "Revenue"));
      title.setAltTextValue("Design sentence");
      title.overrideAltText("Scripted");
      assertEquals("Scripted", sentence(title));
      title.overrideAltText("");
      assertEquals("Revenue", sentence(title), "blank reads the title itself");
      title.overrideAltText(null);
      assertEquals("Design sentence", sentence(title));
   }

   @Test
   void aTargetThatIsGoneIsIgnored() {
      RichTitle title = title(new TextRun("r1", "x"));
      title.overrideRun("gone", VALUE, "y");
      title.overrideCell(3, 3, BACKGROUND, RED);
      assertEquals(title, title.runtimeTitle());
   }

   @Test
   void onePropertyLeavesEveryOtherRunAlone() {
      RichTitle title = kinds();
      Map<String, RunContent> before = content(title);
      title.overrideRun("text", COLOR, RED);
      Map<String, RunContent> after = content(title);
      assertNotEquals(before.remove("text"), after.remove("text"));
      assertEquals(before, after);
   }

   @Test
   void noPropertyBreaksARunOrReachesTheDesign() {
      RichTitle title = kinds();
      RichTitle design = title.clone();
      String xml = xml(title);

      for(TitleRun run : design.getRuns()) {
         for(TitleProperty prop : TitleProperty.values()) {
            for(Object value : new Object[] { null, RichTitle.INHERIT, sample(prop) }) {
               assertTrue(title.overrideRun(run.getId(), prop, value));
               assertDoesNotThrow(() -> resolve(title), run.getId() + " " + prop);
               assertDoesNotThrow(() -> sentence(title), run.getId() + " " + prop);
            }
         }
      }

      for(TitleProperty prop : TitleProperty.values()) {
         assertTrue(title.overrideCell(0, 0, prop, sample(prop)));
         assertDoesNotThrow(() -> resolve(title), "cell " + prop);
      }

      assertTrue(title.hasOverrides(), "premise");
      assertEquals(xml, xml(title));
      assertEquals(design, title);
      title.resetRuntimeValues();
      assertSame(title, title.runtimeTitle());
      assertEquals(content(design), content(title));
   }

   @Test
   void theMatchAndPresenceComeBackToTheStoredTitle() {
      TextRun first = new TextRun("r1", "x");
      TextRun second = new TextRun("r2", "y");
      second.setMatchName("old");
      RichTitle title = title(first, second);
      title.takeRuntimeState(title);
      assertEquals("old", second.getMatchName(), "itself is left alone");

      title.overrideRun("r1", VALUE, "z");
      RichTitle runtime = title.runtimeTitle();
      assertEquals("old", runtime.getRun("r2").getMatchName(), "the state is carried over");
      runtime.getRun("r1").setMatchName("Better");
      runtime.getRun("r1").setSeriesPresent(false);
      runtime.getRun("r2").setMatchName(null);
      title.takeRuntimeState(runtime);
      assertEquals("Better", first.getMatchName());
      assertEquals(Boolean.FALSE, first.getSeriesPresent());
      assertNull(second.getMatchName());
      assertNull(second.getSeriesPresent());
   }

   // what the sandbox does after a script
   private static void match(RichTitle title) {
      RichTitle runtime = title.runtimeTitle();
      RichTitleMatch.match(runtime, null, null);
      title.takeRuntimeState(runtime);
   }

   private static RunHighlight highRule() {
      return RichTitleRuleFixtures.rule("High", XSchema.DOUBLE, XCondition.GREATER_THAN, 100.0);
   }

   private static RunHighlightGroup group(RunHighlight rule) {
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      return group;
   }

   private static Object sample(TitleProperty prop) {
      return switch(prop) {
         case VALUE, DRIVER, TARGET -> 12;
         case VISIBLE, SHOW_STATE_WORD -> true;
         case COLOR, TRACK, BACKGROUND, FOREGROUND -> RED;
         case FONT -> new Font("Dialog", Font.PLAIN, 20);
         case FORMAT -> new XFormatInfo("DecimalFormat", "0.0");
         case SHAPE -> SymbolShape.DOWN;
         case POLARITY -> Polarity.HIGHER_WORSE;
         case MAX_LINES -> 2;
         case NULL_TEXT, TOOLTIP, ALT_TEXT -> "text";
      };
   }

   // one run of each kind, its id the kind
   private static RichTitle kinds() {
      SymbolRun info = new SymbolRun("info", SymbolShape.INFO);
      info.setTooltipValue("About");
      return title(new TextRun("text", "Revenue"), new SymbolRun("symbol", SymbolShape.DOT), info,
                   new BadgeRun("badge", "12%"), new KeyRun("key"),
                   new ProgressRun("progress", "62", "100"));
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(runs));
      title.getCells().add(cell);
      return title;
   }

   private static Map<String, RunContent> content(RichTitle title) {
      return content(title, RunTranslator.NONE);
   }

   private static Map<String, RunContent> content(RichTitle title, RunTranslator tr) {
      return RichTitleResolver.content(title.runtimeTitle(), null, false, SeriesColors.NONE,
                                       false, tr);
   }

   private static String text(RichTitle title, String id) {
      return content(title).get(id).getText();
   }

   private static String sentence(RichTitle title) {
      return RichTitleSpeech.sentence(title.runtimeTitle(), null, RunTranslator.NONE);
   }

   private static ResolvedRichTitle resolve(RichTitle title) {
      return resolve(title, 600);
   }

   private static ResolvedRichTitle resolve(RichTitle title, int width) {
      return RichTitleResolver.resolve(title.runtimeTitle(), null, null, width, 0, 0,
                                       new FakeTextMeasurer());
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         title.writeXML(writer);
      }

      return out.toString();
   }

   private static RichTitle parse(String xml) throws Exception {
      RichTitle title = new RichTitle();
      title.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return title;
   }

   private static final RunColor RED = RunColor.fixed(Color.RED);
}
