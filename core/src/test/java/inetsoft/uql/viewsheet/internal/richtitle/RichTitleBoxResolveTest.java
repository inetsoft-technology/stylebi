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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleBoxResolveTest {
   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private static RunHighlight rule(String name, Tone fg, Tone bg) {
      RunHighlight rule = RichTitleRuleFixtures.rule(name, XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, 0.0);

      if(fg != null) {
         rule.setRunForeground(RunColor.tone(fg));
      }

      if(bg != null) {
         rule.setRunBackground(RunColor.tone(bg));
      }

      return rule;
   }

   private static CellBox box(boolean fill, RunHighlight rule, boolean matched) {
      CellBox box = new CellBox();
      box.setId("r9");
      box.setFill(fill);
      box.setBackground(RunColor.tone(Tone.NEUTRAL));

      if(rule != null) {
         RunHighlightGroup group = new RunHighlightGroup();
         group.addHighlight(rule.getName(), rule);
         box.setHighlightGroup(group);

         if(matched) {
            box.setMatchName(rule.getName());
         }
      }

      return box;
   }

   private static TitleCell cell(int col, CellBox box, TitleRun... runs) {
      TitleCell cell = new TitleCell(0, col);

      for(TitleRun run : runs) {
         cell.getRuns().add(run);
      }

      cell.setBox(box);
      return cell;
   }

   private static RichTitle title(TitleCell... cells) {
      RichTitle rt = new RichTitle();
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));

      for(TitleCell cell : cells) {
         rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
         rt.getCells().add(cell);
      }

      return rt;
   }

   private static ResolvedRichTitle resolve(RichTitle rt, boolean dark) {
      return RichTitleResolver.resolve(rt, format(), null, 400, 20, 0, dark,
                                       new FakeTextMeasurer());
   }

   private static ResolvedRun first(ResolvedRichTitle rt, int cell) {
      return rt.getCells().get(cell).getLines().get(0).getRuns().get(0);
   }

   @Test
   void aMatchedBoxTakesTheRuleFillAndInk() {
      for(boolean dark : new boolean[] { false, true }) {
         RichTitle rt = title(cell(0, box(true, rule("Warn", Tone.WARNING, Tone.WARNING), true),
                                   new TextRun("r1", "Revenue")));
         ResolvedRichTitle resolved = resolve(rt, dark);
         assertEquals(Tone.WARNING.fill(dark), resolved.getCells().get(0).getBackgroundColor());
         assertEquals(Tone.WARNING.ink(dark), first(resolved, 0).getAwtColor());
      }
   }

   @Test
   void runsWithTheirOwnColourKeepIt() {
      TextRun own = new TextRun("r1", "Own");
      own.setForeground(RunColor.tone(Tone.MUTED));
      TextRun ruled = new TextRun("r2", "Ruled");
      RunHighlight runRule = rule("Run", Tone.GOOD, null);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Run", runRule);
      ruled.setHighlightGroup(group);
      ruled.setMatchName("Run");
      RichTitle rt = title(cell(0, box(true, rule("Warn", Tone.WARNING, Tone.WARNING), true),
                                own, ruled));
      ResolvedRichTitle resolved = resolve(rt, false);
      assertEquals(Tone.MUTED.ink(false), first(resolved, 0).getAwtColor());
      assertEquals(Tone.GOOD.ink(false),
                   resolved.getCells().get(0).getLines().get(0).getRuns().get(1).getAwtColor());
   }

   @Test
   void aCustomFillBadgeWithAutomaticTextTakesTheMatchedInk() {
      BadgeRun custom = new BadgeRun("r1", "A");
      custom.setBackground(RunColor.parse("#334455"));
      BadgeRun toned = new BadgeRun("r2", "B");
      toned.setBackground(RunColor.tone(Tone.GOOD));
      RichTitle rt = title(cell(0, box(true, rule("Warn", Tone.WARNING, null), true),
                                custom, toned));
      ResolvedRichTitle resolved = resolve(rt, false);
      assertEquals(Tone.WARNING.ink(false), first(resolved, 0).getAwtColor());
      assertEquals(Tone.GOOD.ink(false),
                   resolved.getCells().get(0).getLines().get(0).getRuns().get(1).getAwtColor());
   }

   @Test
   void anUnchangedBackgroundKeepsTheBoxFill() {
      RichTitle rt = title(cell(0, box(true, rule("Ink", Tone.BAD, null), true),
                                new TextRun("r1", "Revenue")));
      ResolvedRichTitle resolved = resolve(rt, false);
      assertEquals(Tone.NEUTRAL.fill(false), resolved.getCells().get(0).getBackgroundColor());
      assertEquals(Tone.BAD.ink(false), first(resolved, 0).getAwtColor());
   }

   @Test
   void aBoxWithoutAnIdStillPaintsItsMatchedFill() {
      CellBox box = box(true, rule("Warn", Tone.WARNING, Tone.WARNING), true);
      box.setId(null);
      ResolvedRichTitle resolved = resolve(title(cell(0, box, new TextRun("r1", "R"))), false);
      assertEquals(Tone.WARNING.fill(false), resolved.getCells().get(0).getBackgroundColor());
   }

   @Test
   void noMatchResolvesAsWithoutRules() {
      RunHighlight rule = rule("Warn", Tone.WARNING, Tone.WARNING);
      ResolvedRichTitle unmatched = resolve(
         title(cell(0, box(false, rule, false), new TextRun("r1", "Revenue"))), false);
      ResolvedRichTitle removed = resolve(
         title(cell(0, box(false, null, false), new TextRun("r1", "Revenue"))), false);
      assertSame(unmatched, removed);
      assertEquals(removed.getCells().get(0).getBackgroundColor(),
                   unmatched.getCells().get(0).getBackgroundColor());
      assertEquals(first(removed, 0).getAwtColor(), first(unmatched, 0).getAwtColor());
   }

   @Test
   void aMatchChangesNoGeometry() {
      RunHighlight rule = rule("Warn", Tone.WARNING, Tone.WARNING);
      ResolvedRichTitle matched = resolve(
         title(cell(0, box(false, rule, true), new TextRun("r1", "Revenue"))), false);
      ResolvedRichTitle unmatched = resolve(
         title(cell(0, box(false, rule, false), new TextRun("r1", "Revenue"))), false);
      assertNotEquals(unmatched.getCells().get(0).getBackgroundColor(),
                      matched.getCells().get(0).getBackgroundColor());
      assertSame(unmatched, matched);
   }

   @Test
   void twoBoxesKeepTheirOwnFills() {
      RichTitle rt = title(
         cell(0, box(false, rule("Bad", Tone.BAD, Tone.BAD), true), new TextRun("r1", "A")),
         cell(1, box(true, rule("Good", Tone.GOOD, Tone.GOOD), true), new TextRun("r2", "B")));
      ResolvedRichTitle resolved = resolve(rt, false);
      assertEquals(Tone.BAD.fill(false), resolved.getCells().get(0).getBackgroundColor());
      assertEquals(Tone.GOOD.fill(false), resolved.getCells().get(1).getBackgroundColor());
   }

   @Test
   void theCacheKeepsMatchedAndUnmatchedApart() {
      RunHighlight rule = rule("Warn", Tone.WARNING, Tone.WARNING);
      RichTitle rt = title(cell(0, box(true, rule, false), new TextRun("r1", "Revenue")));
      Map<String, RunContent> unmatched = RichTitleResolver.content(rt, format(), false);
      rt.getCells().get(0).getBox().setMatchName("Warn");
      Map<String, RunContent> matched = RichTitleResolver.content(rt, format(), false);
      ResolvedTitleCache cache = new ResolvedTitleCache();
      AtomicInteger runs = new AtomicInteger();

      for(Map<String, RunContent> content : new Map[] { unmatched, matched }) {
         cache.get(rt, content, null, 400, 20, 0, false, 0, () -> {
            runs.incrementAndGet();
            return RichTitleResolver.resolve(rt, content, null, 400, 20, 0, false,
                                             new FakeTextMeasurer());
         });
      }

      assertEquals(2, runs.get());

      for(Map<String, RunContent> content : new Map[] { unmatched, matched }) {
         cache.get(rt, content, null, 400, 20, 0, false, 0, () -> {
            runs.incrementAndGet();
            return RichTitleResolver.resolve(rt, content, null, 400, 20, 0, false,
                                             new FakeTextMeasurer());
         });
      }

      assertEquals(2, runs.get());
   }

   private static void assertSame(ResolvedRichTitle a, ResolvedRichTitle b) {
      assertEquals(a.getRowHeights()[0], b.getRowHeights()[0]);
      assertEquals(a.getCells().size(), b.getCells().size());
      ResolvedCell x = a.getCells().get(0);
      ResolvedCell y = b.getCells().get(0);
      assertEquals(x.getHeight(), y.getHeight());
      assertEquals(x.getBoxX(), y.getBoxX());
      assertEquals(x.getBoxY(), y.getBoxY());
      assertEquals(x.getBoxWidth(), y.getBoxWidth());
      assertEquals(x.getBoxHeight(), y.getBoxHeight());
      assertEquals(x.getLines().size(), y.getLines().size());

      for(int i = 0; i < x.getLines().size(); i++) {
         assertEquals(x.getLines().get(i).getX(), y.getLines().get(i).getX());
         assertEquals(x.getLines().get(i).getTop(), y.getLines().get(i).getTop());
      }
   }
}
