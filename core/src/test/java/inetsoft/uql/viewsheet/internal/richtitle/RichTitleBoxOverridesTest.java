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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Insets;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Script values together with the highlight rules of a cell box.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleBoxOverridesTest {
   @Test
   void theMatchOnTheRuntimeTitleComesBack() {
      RichTitle title = title(rule(null, RED));
      match(title);
      assertNull(box(title).getMatchName(), "premise: 100 is not over 300");

      title.overrideRun("r1", VALUE, 412);
      match(title);
      assertEquals("Critical", box(title).getMatchName());
      assertEquals("Critical", box(title.runtimeTitle()).getMatchName());

      title.overrideRun("r1", VALUE, null);
      match(title);
      assertNull(box(title).getMatchName());
   }

   @Test
   void aBoxReadsTheScriptedDriverBeforeTheScriptedValue() {
      RichTitle title = title(rule(null, RED));
      title.overrideRun("r1", VALUE, 1);
      title.overrideRun("r1", DRIVER, 412);
      match(title);
      assertEquals("Critical", box(title).getMatchName());

      title.overrideRun("r1", VISIBLE, false);
      match(title);
      assertEquals("Critical", box(title).getMatchName(), "a hidden run still has its number");

      box(title).setDriver("5");
      match(title);
      assertNull(box(title).getMatchName(), "the box's own driver wins");
   }

   @Test
   void aRuleBeatsTheScriptedColoursFieldByField() {
      RichTitle title = title(rule(GREEN, RED));
      title.overrideRun("r1", VALUE, 412);
      title.overrideCell(0, 0, BACKGROUND, BLUE);
      title.overrideCell(0, 0, FOREGROUND, BLUE);
      match(title);
      assertEquals(Color.RED, fill(title));
      assertEquals(Color.GREEN, ink(title));

      box(title).setHighlightGroup(group(rule(null, RED)));
      match(title);
      assertEquals(Color.RED, fill(title));
      assertEquals(Color.BLUE, ink(title), "the rule sets no text colour");

      box(title).setHighlightGroup(group(rule(GREEN, null)));
      match(title);
      assertEquals(Color.BLUE, fill(title), "the rule sets no background");
      assertEquals(Color.GREEN, ink(title));

      title.overrideRun("r1", VALUE, 1);
      match(title);
      assertEquals(Color.BLUE, fill(title));
      assertEquals(Color.BLUE, ink(title), "no match");
   }

   @Test
   void theMatchedWordIsSaidForTheScriptedNumber() {
      RichTitle title = title(rule(null, RED));
      title.overrideRun("r1", VALUE, 412);
      match(title);
      assertEquals("412, Critical", spoken(title));
      assertEquals("412", RichTitleText.flatten(title.runtimeTitle(), null));

      title.overrideCell(0, 0, VISIBLE, false);
      match(title);
      assertNull(spoken(title), "a hidden cell says nothing");
      assertTrue(resolve(title).getCells().isEmpty(), "nor draws its box");

      title.overrideAltText("Said");
      assertEquals("Said", spoken(title));
   }

   @Test
   void aBoxMadeByAScriptIsAnOrdinaryBoxWithoutRules() {
      RichTitle title = title(rule(null, RED));
      title.getCell(0, 0).setBox(null);
      title.overrideCell(0, 0, BACKGROUND, BLUE);
      match(title);
      RichTitle runtime = title.runtimeTitle();
      CellBox made = box(runtime);
      assertNull(made.getId());
      assertFalse(made.hasRules());
      assertEquals(new Insets(3, 8, 3, 8), made.getPadding());
      assertEquals(made, made.clone());
      assertEquals(made.hashCode(), made.clone().hashCode());
      assertEquals(runtime, title.runtimeTitle(), "the cache finds the same title again");
      assertEquals(Color.BLUE, fill(title));
      assertEquals("100", spoken(title));
      assertEquals(RichTitleLocalization.rows(title), RichTitleLocalization.rows(runtime));
      assertEquals(title.getEffectiveRunIdMark(), runtime.getEffectiveRunIdMark());
      runtime.repairRunIds();
      assertNull(made.getId(), "a box without rules needs no ID");
      assertNull(title.getCell(0, 0).getBox());
   }

   // what the sandbox does after a script
   private static void match(RichTitle title) {
      RichTitle runtime = title.runtimeTitle();
      RichTitleMatch.match(runtime, null, null);
      title.takeRuntimeState(runtime);
   }

   private static String spoken(RichTitle title) {
      return RichTitleSpeech.sentence(title.runtimeTitle(), null, RunTranslator.NONE,
                                      KeyEntries.NONE);
   }

   private static Color fill(RichTitle title) {
      return resolve(title).getCells().get(0).getBackgroundColor();
   }

   private static Color ink(RichTitle title) {
      return RichTitleResolver.content(title.runtimeTitle(), null, false).get("r1").getColor();
   }

   private static ResolvedRichTitle resolve(RichTitle title) {
      return RichTitleResolver.resolve(title.runtimeTitle(), null, null, 1000, 0, 0,
                                       new FakeTextMeasurer());
   }

   private static CellBox box(RichTitle title) {
      return title.getCell(0, 0).getBox();
   }

   private static RunHighlight rule(RunColor ink, RunColor fill) {
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Critical", XSchema.DOUBLE, XCondition.GREATER_THAN, 300.0);
      rule.setRunForeground(ink);
      rule.setRunBackground(fill);
      return rule;
   }

   private static RunHighlightGroup group(RunHighlight rule) {
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      return group;
   }

   // one cell whose box follows the run "=100"
   private static RichTitle title(RunHighlight rule) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TextRun run = new TextRun("r1", "=100");
      run.getValue().setRValue(100);
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      CellBox box = new CellBox();
      box.setId("r90");
      box.setFollow("r1");
      box.setHighlightGroup(group(rule));
      cell.setBox(box);
      title.getCells().add(cell);
      return title;
   }

   private static final RunColor RED = RunColor.fixed(Color.RED);
   private static final RunColor GREEN = RunColor.fixed(Color.GREEN);
   private static final RunColor BLUE = RunColor.fixed(Color.BLUE);
}
