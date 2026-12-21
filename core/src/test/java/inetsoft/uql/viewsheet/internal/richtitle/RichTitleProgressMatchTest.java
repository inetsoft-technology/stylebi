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
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.UserVariable;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Highlight rules on a progress run: the Driver defaults to the ratio, and a match sets the
 * fill colour only.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressMatchTest {
   private static final Color AMBER = new Color(0xFFB000);
   private static final Color FILL_LIGHT = new Color(0x0490FF);

   @Test
   void theDriverIsTheRealRatio() {
      assertEquals(0.72, (Double) bar("72", "100").getDriverValue(), 1e-12);
      assertEquals(1.2, (Double) bar("120", "100").getDriverValue(), 1e-12,
                   "not the clamped fill");
      assertNull(bar("72", "0").getDriverValue());
   }

   @Test
   void atOrAboveTargetMatchesFromOneUp() {
      for(String value : new String[] { "100", "104", "120" }) {
         ProgressRun run = ruled(value, group(atLeast("Good", 1.0, Tone.GOOD)));
         assertEquals("Good", matched(run), "value " + value);
      }

      assertNull(matched(ruled("72", group(atLeast("Good", 1.0, Tone.GOOD)))));
      assertNull(matched(ruled("99.9", group(atLeast("Good", 1.0, Tone.GOOD)))));
   }

   @Test
   void theRuleColoursTheFill() {
      ProgressRun run = ruled("72", rulesR());
      match(run);

      assertEquals("Amber", run.getMatchName());
      assertEquals(AMBER, fill(run, false));
   }

   @Test
   void theFirstMatchWins() {
      ProgressRun run = ruled("120", rulesR());
      match(run);
      assertEquals("Good", run.getMatchName(), "both hold; the first wins");
      assertEquals(Tone.GOOD.ink(false), fill(run, false));

      ProgressRun reversed = ruled("120", group(atLeast("Amber", 0.5, AMBER),
                                                atLeast("Good", 1.0, Tone.GOOD)));
      match(reversed);
      assertEquals("Amber", reversed.getMatchName());
      assertEquals(AMBER, fill(reversed, false));
   }

   @Test
   void noMatchKeepsTheDefaultFill() {
      ProgressRun run = ruled("30", rulesR());
      match(run);

      assertNull(run.getMatchName());
      assertEquals(FILL_LIGHT, fill(run, false));
   }

   @Test
   void anUnsetThresholdNeverMatches() {
      RunHighlight blank = RichTitleRuleFixtures.rule("Blank", XSchema.DOUBLE,
                                                      XCondition.GREATER_THAN);
      blank.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlight unset = RichTitleRuleFixtures.rule("Unset", XSchema.DOUBLE,
                                                      XCondition.GREATER_THAN, limit());
      unset.setRunForeground(RunColor.fixed(Color.RED));
      ProgressRun run = ruled("104", group(blank, unset, atLeast("Good", 1.0, Tone.GOOD)));
      match(run);

      assertEquals("Good", run.getMatchName());
      assertEquals(Tone.GOOD.ink(false), fill(run, false));
   }

   @Test
   void aMissingRatioMatchesNothing() {
      for(String target : new String[] { "0", "-5", "", "abc" }) {
         ProgressRun run = new ProgressRun("p", "72", target);
         run.setHighlightGroup(group(atLeast("Any", -1000.0, AMBER),
                                     atLeast("Good", 1.0, Tone.GOOD)));
         match(run);

         assertNull(run.getMatchName(), "target " + target);
         RunContent rc = content(run, false);
         assertEquals(FILL_LIGHT, rc.getColor(), "target " + target);
         assertEquals(0, rc.getProgress().fraction(), "target " + target);
      }
   }

   @Test
   void aCustomDriverIsTestedInsteadOfTheRatio() {
      RunHighlightGroup rules = group(atLeast("Behind", 30.0, Tone.BAD));
      ProgressRun pace = ruled("72", rules);
      pace.setDriver("=$(pace)");
      pace.getDriver().setRValue(23);
      match(pace);
      assertNull(pace.getMatchName(), "the rule reads the Driver, not the ratio");
      assertEquals(FILL_LIGHT, fill(pace, false));

      pace.getDriver().setRValue(35);
      match(pace);
      assertEquals("Behind", pace.getMatchName());
      assertEquals(Tone.BAD.ink(false), fill(pace, false));
      assertEquals(0.72, content(pace, false).getProgress().fraction(), 1e-12,
                   "the fill still shows the ratio");
   }

   @Test
   void aCustomDriverStillMatchesWhenTheRatioIsMissing() {
      ProgressRun run = new ProgressRun("p", "72", "0");
      run.setHighlightGroup(group(atLeast("Behind", 30.0, Tone.BAD)));
      run.setDriver("=pace");
      run.getDriver().setRValue(35);
      match(run);

      assertEquals("Behind", run.getMatchName());
      assertEquals(0, content(run, false).getProgress().fraction(), "track only");
   }

   @Test
   void theBoundaryIsInclusiveForAtLeastAndExclusiveForAbove() {
      RunHighlightGroup atLeast = group(atLeast("Hit", 0.72, AMBER));
      RunHighlight above = RichTitleRuleFixtures.rule("Above", XSchema.DOUBLE,
                                                      XCondition.GREATER_THAN, 0.72);
      RunHighlightGroup aboveGroup = group(above);

      for(String[] pair : new String[][] { { "72", "100" }, { "2304000", "3200000" } }) {
         ProgressRun hit = new ProgressRun("p", pair[0], pair[1]);
         hit.setHighlightGroup(atLeast);
         match(hit);
         assertEquals("Hit", hit.getMatchName(), pair[0] + " / " + pair[1]);

         ProgressRun miss = new ProgressRun("p", pair[0], pair[1]);
         miss.setHighlightGroup(aboveGroup);
         match(miss);
         assertNull(miss.getMatchName(), pair[0] + " / " + pair[1]);
      }

      ProgressRun onTarget = ruled("100", group(atLeast("Good", 1.0, Tone.GOOD)));
      match(onTarget);
      assertEquals("Good", onTarget.getMatchName());
   }

   @Test
   void aNegativeZeroRatioMatchesAsZero() {
      ProgressRun typed = bar("0", "100");
      typed.getValue().setRValue(-0.0);

      for(ProgressRun premise : new ProgressRun[] { bar("-0.0", "100"), typed }) {
         assertEquals(Double.doubleToRawLongBits(-0.0),
                      Double.doubleToRawLongBits((Double) premise.getDriverValue()),
                      "premise: the ratio is -0.0");
      }

      for(boolean runtime : new boolean[] { false, true }) {
         ProgressRun started = zero(runtime, group(atLeast("Started", 0.0, Tone.GOOD)));
         match(started);
         assertEquals("Started", started.getMatchName(), "Driver >= 0, runtime " + runtime);
         assertEquals(Tone.GOOD.ink(false), fill(started, false));
         assertEquals(0, content(started, false).getProgress().fraction(), "an empty fill");

         RunHighlight below = RichTitleRuleFixtures.rule("Below", XSchema.DOUBLE,
                                                         XCondition.LESS_THAN, 0.0);
         below.setRunForeground(RunColor.fixed(Color.RED));
         ProgressRun negative = zero(runtime, group(below));
         match(negative);
         assertNull(negative.getMatchName(), "Driver < 0, runtime " + runtime);
         assertEquals(FILL_LIGHT, fill(negative, false));

         ProgressRun equal = zero(runtime, group(RichTitleRuleFixtures.rule(
            "Zero", XSchema.DOUBLE, XCondition.EQUAL_TO, 0.0)));
         match(equal);
         assertEquals("Zero", equal.getMatchName(), "Driver == 0, runtime " + runtime);
      }

      assertEquals("0% of target",
                   RichTitleSpeech.sentence(title(bar("-0.0", "100")), format()));
   }

   @Test
   void aMatchChangesOnlyTheFillColour() {
      RunHighlight loud = atLeast("Loud", 0.5, Tone.BAD);
      loud.setFont(new StyleFont("Dialog", Font.BOLD, 40));
      loud.setRunBackground(RunColor.fixed(Color.MAGENTA));
      RunHighlightGroup rules = group(loud);

      for(boolean dark : new boolean[] { false, true }) {
         ProgressRun plain = new ProgressRun("p", "72", "100");
         plain.setBarWidth(120);
         plain.setBarHeight(12);
         ProgressRun ruled = plain.clone();
         ruled.setHighlightGroup(rules);
         TextRun neighbour = new TextRun("t", "72%");

         RichTitle plainTitle = title(plain, neighbour);
         RichTitle ruledTitle = title(ruled, neighbour.clone());
         RichTitleMatch.match(ruledTitle, null, null);
         assertEquals("Loud", ruled.getMatchName(), "premise");

         Map<String, RunContent> before = RichTitleResolver.content(plainTitle, format(), dark);
         Map<String, RunContent> after = RichTitleResolver.content(ruledTitle, format(), dark);
         RunContent was = before.get("p");
         RunContent is = after.get("p");

         assertEquals(ProgressRun.defaultFill(dark), was.getColor());
         assertEquals(Tone.BAD.ink(dark), is.getColor(), "dark " + dark);
         assertEquals(was.getProgress(), is.getProgress(), "track, sizes and fill length");
         assertEquals(was.getFont(), is.getFont(), "a rule's font is ignored");
         assertEquals(was.getKind(), is.getKind());
         assertEquals(before.get("t"), after.get("t"), "the other run is untouched");
         assertEquals(RichTitleSpeech.sentence(plainTitle, format()),
                      RichTitleSpeech.sentence(ruledTitle, format()), "the sentence is the same");
      }
   }

   @Test
   void aToneRuleFollowsTheLook() {
      ProgressRun run = ruled("120", rulesR());
      match(run);

      assertEquals(Tone.GOOD.ink(false), fill(run, false));
      assertEquals(Tone.GOOD.ink(true), fill(run, true));
   }

   // Driver >= 1 is the Good tone, Driver >= 0.5 a fixed amber
   private static RunHighlightGroup rulesR() {
      return group(atLeast("Good", 1.0, Tone.GOOD), atLeast("Amber", 0.5, AMBER));
   }

   private static RunHighlight atLeast(String name, double threshold, Tone tone) {
      RunHighlight rule = atLeast(name, threshold);
      rule.setRunForeground(RunColor.tone(tone));
      return rule;
   }

   private static RunHighlight atLeast(String name, double threshold, Color color) {
      RunHighlight rule = atLeast(name, threshold);
      rule.setRunForeground(RunColor.fixed(color));
      return rule;
   }

   private static RunHighlight atLeast(String name, double threshold) {
      RunHighlight rule = RichTitleRuleFixtures.rule(name, XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, threshold);
      ConditionList list = rule.getConditionGroup().getConditionList();
      ((Condition) list.getXCondition(0)).setEqual(true);
      return rule;
   }

   private static UserVariable limit() {
      UserVariable var = new UserVariable("limit");
      var.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      return var;
   }

   private static ProgressRun bar(String value, String target) {
      return new ProgressRun("p", value, target);
   }

   private static ProgressRun ruled(String value, RunHighlightGroup rules) {
      ProgressRun run = new ProgressRun("p", value, "100");
      run.setHighlightGroup(rules);
      return run;
   }

   // a bar of -0.0 over 100, the value typed or read at runtime
   private static ProgressRun zero(boolean runtime, RunHighlightGroup rules) {
      ProgressRun run = bar(runtime ? "0" : "-0.0", "100");

      if(runtime) {
         run.getValue().setRValue(-0.0);
      }

      run.setHighlightGroup(rules);
      return run;
   }

   private static String matched(ProgressRun run) {
      match(run);
      return run.getMatchName();
   }

   private static void match(ProgressRun run) {
      RichTitleMatch.match(title(run), new VariableTable(), null);
   }

   private static Color fill(ProgressRun run, boolean dark) {
      return content(run, dark).getColor();
   }

   private static RunContent content(ProgressRun run, boolean dark) {
      return RichTitleResolver.content(title(run), format(), dark).get(run.getId());
   }

   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private static RunHighlightGroup group(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(java.util.Arrays.asList(runs));
      title.getCells().add(cell);
      return title;
   }
}
