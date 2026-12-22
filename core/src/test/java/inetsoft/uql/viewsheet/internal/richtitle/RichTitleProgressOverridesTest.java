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
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Script values on a progress run.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressOverridesTest {
   @Test
   void aScriptedValueAndTargetGiveTheBar() {
      assertEquals(0.36, bar().fraction(), 1e-9, "premise");
      title.overrideRun("p", VALUE, 62);
      assertEquals(0.62, bar().fraction(), 1e-9);
      title.overrideRun("p", TARGET, 200.0);
      assertEquals(0.31, bar().fraction(), 1e-9);
      title.overrideRun("p", VALUE, " 50 ");
      assertEquals(0.25, bar().fraction(), 1e-9, "a text that is a number");
      title.overrideRun("p", TARGET, RichTitle.INHERIT);
      assertEquals(0.5, bar().fraction(), 1e-9);
      assertEquals("50% of target", spoken());
      assertEquals(300, drawn().getFillWidth(), "half of the drawn track");
      assertEquals(600, drawn().getWidth());

      title.resetRuntimeValues();
      assertEquals(0.36, bar().fraction(), 1e-9);
   }

   @Test
   void aMissingOrBadNumberIsTheMissingStateNeverAFullBar() throws Exception {
      Object[] values = { null, "", "abc", "1,234", true, new Date(), Double.NaN,
                          Double.POSITIVE_INFINITY };
      Object[] targets = { null, 0, -0.0, -5, "0", "abc", true, Double.NaN };

      for(Object value : values) {
         title.overrideRun("p", TARGET, RichTitle.INHERIT);
         title.overrideRun("p", VALUE, value);
         assertMissing("value " + value);
      }

      for(Object target : targets) {
         title.overrideRun("p", VALUE, 50);
         title.overrideRun("p", TARGET, target);
         assertMissing("target " + target);
      }

      title.overrideRun("p", VALUE, null);
      title.overrideRun("p", TARGET, null);
      assertMissing("both");
   }

   private void assertMissing(String message) throws Exception {
      assertNull(runtime().ratio(), message);
      assertEquals(0, bar().fraction(), message);
      assertEquals(0, drawn().getFillWidth(), message);
      assertEquals("no quota", spoken(), message);
      String json = new ObjectMapper().writeValueAsString(resolve());
      assertFalse(json.contains("NaN") || json.contains("Infinity"), json);

      run.setHideWhenEmpty(true);
      assertNull(content(false).get("p"), message);
      assertNull(spoken(), message);
      assertTrue(resolve().getCells().isEmpty(), message);
      run.setHideWhenEmpty(false);
   }

   @Test
   void overTheTargetTheBarIsFullAndTheNumberIsSaid() {
      title.overrideRun("p", VALUE, 236);
      assertEquals(1, bar().fraction());
      assertEquals(drawn().getWidth(), drawn().getFillWidth());
      assertEquals("236% of target", spoken());
      title.overrideRun("p", VALUE, -10);
      assertEquals(0, drawn().getFillWidth());
      assertEquals("-10% of target", spoken());
   }

   @Test
   void aBarHidesByItsNumbersAndTheScript() {
      run.setHideWhenEmpty(true);
      title.overrideRun("p", VISIBLE, false);
      assertNull(content(false).get("p"), "though it has a ratio");
      assertNull(spoken());

      title.overrideRun("p", VISIBLE, true);
      assertNotNull(content(false).get("p"));
      title.overrideRun("p", TARGET, 0);
      assertNull(content(false).get("p"), "visible = true doesn't bring a missing bar back");

      run.setTarget("");
      title.overrideRun("p", TARGET, 100);
      assertNotNull(content(false).get("p"), "a scripted target makes it appear");
   }

   @Test
   void theColourIsTheFillAndTheTrackItsOwn() {
      for(boolean dark : new boolean[] { false, true }) {
         assertColours(ProgressRun.defaultFill(dark), Tone.MUTED.fill(dark), dark);
         title.overrideRun("p", COLOR, RunColor.tone(Tone.GOOD));
         title.overrideRun("p", TRACK, RunColor.tone(Tone.BAD));
         assertColours(Tone.GOOD.ink(dark), Tone.BAD.fill(dark), dark);
         title.overrideRun("p", COLOR, RunColor.fixed(Color.RED));
         title.overrideRun("p", TRACK, RunColor.fixed(Color.BLUE));
         assertColours(Color.RED, Color.BLUE, dark);
         title.overrideRun("p", COLOR, null);
         title.overrideRun("p", TRACK, null);
         assertColours(ProgressRun.defaultFill(dark), Tone.MUTED.fill(dark), dark);
      }

      run.setTrack(RunColor.tone(Tone.GOOD));
      title.overrideRun("p", TRACK, RunColor.tone(Tone.BAD));
      title.overrideRun("p", TRACK, null);
      assertEquals(Tone.GOOD.fill(false), bar().track(), "the design's");
   }

   private void assertColours(Color fill, Color track, boolean dark) {
      assertEquals(fill, content(dark).get("p").getColor());
      assertEquals(track, content(dark).get("p").getProgress().track());
   }

   @Test
   void theRulesReadTheScriptedRatioElseTheScriptedDriver() {
      run.setHighlightGroup(rule(0.5));
      match();
      assertNull(run.getMatchName(), "premise");

      title.overrideRun("p", VALUE, 62);
      title.overrideRun("p", COLOR, RunColor.tone(Tone.GOOD));
      title.overrideRun("p", TRACK, RunColor.tone(Tone.GOOD));
      match();
      assertEquals("Hot", run.getMatchName());
      assertColours(Color.RED, Tone.GOOD.fill(false), false);

      title.overrideRun("p", TARGET, 1000);
      match();
      assertNull(run.getMatchName());
      title.overrideRun("p", TARGET, 0);
      match();
      assertNull(run.getMatchName(), "a missing ratio matches nothing");

      title.overrideRun("p", DRIVER, 0.9);
      match();
      assertEquals("Hot", run.getMatchName(), "the driver is read first");
      assertEquals(0, bar().fraction(), "and moves no bar");
      title.overrideRun("p", TARGET, 100);
      title.overrideRun("p", DRIVER, null);
      match();
      assertNull(run.getMatchName(), "no driver value, not the ratio");
   }

   @Test
   void theFlattenedTextNeverHasTheBar() {
      title.getCells().get(0).getRuns().add(0, new TextRun("a", "Sales"));
      title.getCells().get(0).getRuns().add(new TextRun("b", "YTD"));

      for(Object value : new Object[] { 62, null }) {
         title.overrideRun("p", VALUE, value);
         assertEquals("Sales YTD", RichTitleText.flatten(title.runtimeTitle(), null));
      }

      assertTrue(spoken().contains("no quota"), spoken());
   }

   @Test
   void theScriptsMissingTextIsNotTranslated() {
      RunTranslator all = child -> "translated " + child;
      title.overrideRun("p", VALUE, null);
      assertEquals("translated NullText.p", spoken(all), "premise");
      title.overrideRun("p", NULL_TEXT, "nothing yet");
      assertEquals("nothing yet", spoken(all));
      title.overrideRun("p", NULL_TEXT, null);
      assertEquals("translated NullText.p", spoken(all));
   }

   @Test
   void aBoxDoesNotFollowABar() {
      CellBox box = new CellBox();
      box.setId("r90");
      box.setFollow("p");
      box.setHighlightGroup(rule(0.5));
      title.getCells().get(0).setBox(box);
      title.overrideRun("p", VALUE, 90);
      title.overrideRun("p", DRIVER, 90);
      match();
      assertNull(box.getMatchName());

      box.setDriver("0.9");
      match();
      assertEquals("Hot", box.getMatchName(), "its own driver counts");
   }

   @Test
   void anEditedTargetOrValueShowsItsDesign() {
      title.overrideRun("p", VALUE, 62);
      title.overrideRun("p", TARGET, 200);
      title.overrideRun("p", TRACK, RunColor.tone(Tone.BAD));

      RichTitle same = title.clone();
      same.resetRuntimeValues();
      same.takeOverrides(title);
      assertEquals(0.31, ratio(same), 1e-9);

      RichTitle edited = same.clone();
      edited.resetRuntimeValues();
      ((ProgressRun) edited.getRun("p")).setTarget("124");
      edited.takeOverrides(title);
      assertEquals(0.5, ratio(edited), 1e-9, "the script's value on the new target");
      assertEquals(RunColor.tone(Tone.BAD),
                   ((ProgressRun) edited.runtimeTitle().getRun("p")).getTrack());

      edited = same.clone();
      edited.resetRuntimeValues();
      ((ProgressRun) edited.getRun("p")).setValue("20");
      edited.takeOverrides(title);
      assertEquals(0.1, ratio(edited), 1e-9, "the new value on the script's target");
   }

   private static double ratio(RichTitle title) {
      return ((ProgressRun) title.runtimeTitle().getRun("p")).ratio();
   }

   // what the sandbox does after a script
   private void match() {
      RichTitle runtime = title.runtimeTitle();
      RichTitleMatch.match(runtime, null, null);
      title.takeRuntimeState(runtime);
   }

   private static RunHighlightGroup rule(double limit) {
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit);
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      return group;
   }

   private ProgressRun runtime() {
      return (ProgressRun) title.runtimeTitle().getRun("p");
   }

   private ProgressBar bar() {
      return content(false).get("p").getProgress();
   }

   private Map<String, RunContent> content(boolean dark) {
      return RichTitleResolver.content(title.runtimeTitle(), null, dark);
   }

   private ResolvedRichTitle resolve() {
      return RichTitleResolver.resolve(title.runtimeTitle(), null, null, 600, 0, 0,
                                       new FakeTextMeasurer());
   }

   private ResolvedRun drawn() {
      return resolve().getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private String spoken() {
      return spoken(RunTranslator.NONE);
   }

   private String spoken(RunTranslator tr) {
      return RichTitleSpeech.sentence(title.runtimeTitle(), null, tr, KeyEntries.NONE);
   }

   private static RichTitle title(ProgressRun bar) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(bar));
      title.getCells().add(cell);
      bar.setNullText("no quota");
      return title;
   }

   private final ProgressRun run = new ProgressRun("p", "36", "100");
   private final RichTitle title = title(run);
}
