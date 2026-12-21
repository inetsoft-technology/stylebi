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
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A progress run goes from the model through resolve, layout, fit and paint to speech with
 * nothing but the title's own format, look and width.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressPipelineTest {
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final String SENTENCE = "Quota attainment 72% 72% of target Target $3.2M";

   @Test
   void aBarGoesFromTheModelToPixelsAndSpeech() {
      for(boolean dark : new boolean[] { false, true }) {
         RichTitle rt = quota("100");
         ResolvedRichTitle resolved = resolve(rt, 400, dark);
         ResolvedRun bar = onlyBar(resolved);

         assertEquals(27, bar.getX(), "dark " + dark);
         assertEquals(4, bar.getTop(), "dark " + dark);
         assertEquals(292, bar.getWidth(), "dark " + dark);
         assertEquals(8, bar.getHeight(), "dark " + dark);
         assertEquals(210, bar.getFillWidth(), "dark " + dark);
         assertEquals(dark ? "#4fa5ff" : "#0490ff", bar.getColor());
         assertEquals(dark ? "#3d3b41" : "#e4e3e0", bar.getTrackColor());

         BufferedImage img = paint(resolved);
         int x = barX(resolved);
         int y = barY(resolved) + 4;

         for(int i = 2; i <= 205; i++) {
            assertEquals(dark ? 0xff4fa5ff : 0xff0490ff, img.getRGB(x + i, y), "fill at " + i);
         }

         for(int i = 212; i <= 289; i++) {
            assertEquals(dark ? 0xff3d3b41 : 0xffe4e3e0, img.getRGB(x + i, y), "track at " + i);
         }

         assertEquals(SENTENCE, RichTitleSpeech.sentence(rt, format()), "dark " + dark);
      }
   }

   @Test
   void aBarDroppedByFitIsStillSpoken() {
      RichTitle rt = quota("100");
      ResolvedRichTitle narrow = resolve(rt, 140, false);

      assertTrue(bars(narrow).isEmpty(), "premise: the fit dropped the bar");
      assertEquals(List.of("72%", "Target $3.2M"), texts(narrow.getCells().get(0).getLines()
                                                           .get(1)));
      assertEquals(SENTENCE, RichTitleSpeech.sentence(rt, format()));
   }

   @Test
   void aRuleColoursThePaintedFill() {
      for(boolean dark : new boolean[] { false, true }) {
         RichTitle rt = quota("100");
         ProgressRun run = (ProgressRun) rt.getRun("p");
         RunHighlight amber = RichTitleRuleFixtures.rule("Amber", XSchema.DOUBLE,
                                                         XCondition.GREATER_THAN, 0.5);
         ((Condition) amber.getConditionGroup().getConditionList().getXCondition(0))
            .setEqual(true);
         amber.setRunForeground(RunColor.fixed(new Color(0xFFB000)));
         RunHighlightGroup group = new RunHighlightGroup();
         group.addHighlight("Amber", amber);
         run.setHighlightGroup(group);
         RichTitleMatch.match(rt, new VariableTable(), null);
         assertEquals("Amber", run.getMatchName(), "premise: the rule holds");

         ResolvedRichTitle resolved = resolve(rt, 400, dark);
         ResolvedRun bar = onlyBar(resolved);
         assertEquals(210, bar.getFillWidth(), "the same length");
         assertEquals("#ffb000", bar.getColor());
         BufferedImage img = paint(resolved);

         for(int i = 2; i <= 205; i++) {
            assertEquals(0xffffb000, img.getRGB(barX(resolved) + i, barY(resolved) + 4),
                         "fill at " + i + ", dark " + dark);
         }
      }
   }

   @Test
   void aMatchedCellBoxPaintsTheCellAndTheBarKeepsItsFillAndTrack() {
      for(boolean dark : new boolean[] { false, true }) {
         RichTitle plain = boxed(quota("100"), "-5");
         RichTitle tinted = boxed(quota("100"), "100");
         RichTitleMatch.match(plain, new VariableTable(), null);
         RichTitleMatch.match(tinted, new VariableTable(), null);
         assertNull(plain.getCells().get(0).getBox().getMatchName(), "premise: no box match");
         assertEquals("Warn", tinted.getCells().get(0).getBox().getMatchName(),
                      "premise: the box rule holds");

         ResolvedRichTitle was = resolve(plain, 400, dark);
         ResolvedRichTitle is = resolve(tinted, 400, dark);
         ResolvedCell cell = is.getCells().get(0);
         assertEquals(Tone.NEUTRAL.fill(dark), was.getCells().get(0).getBackgroundColor());
         assertEquals(Tone.WARNING.fill(dark), cell.getBackgroundColor(), "the box paints the cell");
         assertEquals(Tone.WARNING.ink(dark), textRun(is, "72%").getAwtColor(),
                      "premise: the text takes the box's ink");

         ResolvedRun before = onlyBar(was);
         ResolvedRun bar = onlyBar(is);
         assertEquals(dark ? "#4fa5ff" : "#0490ff", bar.getColor(), "dark " + dark);
         assertEquals(dark ? "#3d3b41" : "#e4e3e0", bar.getTrackColor(), "dark " + dark);
         assertEquals(List.of(before.getX(), before.getTop(), before.getWidth(),
                              before.getHeight(), before.getFillWidth()),
                      List.of(bar.getX(), bar.getTop(), bar.getWidth(), bar.getHeight(),
                              bar.getFillWidth()), "dark " + dark);
         assertTrue(bar.getFillWidth() > 20 && bar.getWidth() - bar.getFillWidth() > 20,
                    "premise: fill and track both show");

         BufferedImage img = paint(is);
         int x = barX(is);
         int y = barY(is) + 4;

         for(int i = 4; i <= bar.getFillWidth() - 4; i++) {
            assertEquals(dark ? 0xff4fa5ff : 0xff0490ff, img.getRGB(x + i, y), "fill at " + i);
         }

         for(int i = bar.getFillWidth() + 4; i <= bar.getWidth() - 5; i++) {
            assertEquals(dark ? 0xff3d3b41 : 0xffe4e3e0, img.getRGB(x + i, y), "track at " + i);
         }

         ResolvedLine first = cell.getLines().get(0);
         int bgX = cell.getX() + first.getX() + 300;
         int bgY = is.getOffsetY() + cell.getY() + first.getTop() + first.getHeight() / 2;
         assertEquals(Tone.WARNING.fill(dark).getRGB(), img.getRGB(bgX, bgY),
                      "the box fill behind the first line, dark " + dark);
         assertEquals(SENTENCE + ", Warn", RichTitleSpeech.sentence(tinted, format()),
                      "the box's rule after the cell's words");

         // a rule on the bar colours its fill only, the box rule the cell only
         ProgressRun run = (ProgressRun) tinted.getRun("p");
         RunHighlight amber = RichTitleRuleFixtures.rule("Amber", XSchema.DOUBLE,
                                                         XCondition.GREATER_THAN, 0.5);
         amber.setRunForeground(RunColor.fixed(new Color(0xFFB000)));
         RunHighlightGroup rules = new RunHighlightGroup();
         rules.addHighlight("Amber", amber);
         run.setHighlightGroup(rules);
         RichTitleMatch.match(tinted, new VariableTable(), null);
         assertEquals("Amber", run.getMatchName(), "premise: the bar's rule holds");
         assertEquals("Warn", tinted.getCells().get(0).getBox().getMatchName());

         ResolvedRichTitle both = resolve(tinted, 400, dark);
         ResolvedRun ruled = onlyBar(both);
         assertEquals(Tone.WARNING.fill(dark), both.getCells().get(0).getBackgroundColor());
         assertEquals("#ffb000", ruled.getColor());
         assertEquals(bar.getTrackColor(), ruled.getTrackColor());
         assertEquals(bar.getFillWidth(), ruled.getFillWidth());
         BufferedImage img2 = paint(both);
         assertEquals(0xffffb000, img2.getRGB(barX(both) + 10, barY(both) + 4));
         assertEquals(Tone.WARNING.fill(dark).getRGB(), img2.getRGB(bgX, bgY));
      }
   }

   @Test
   void aMissingTargetDrawsTheTrackAndSaysTheMissingText() {
      RichTitle rt = quota("0");
      ResolvedRichTitle resolved = resolve(rt, 400, false);
      ResolvedRun bar = onlyBar(resolved);
      BufferedImage img = paint(resolved);

      assertEquals(0, bar.getFillWidth());
      assertEquals(292, bar.getWidth(), "the track still takes its place");
      assertEquals(0xffe4e3e0, img.getRGB(barX(resolved) + 100, barY(resolved) + 4));

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            int p = img.getRGB(x, y);
            assertFalse((p >>> 24) > 0 && (p & 0xff) - ((p >> 16) & 0xff) > 60,
                        "no fill pixel at " + x + "," + y);
         }
      }

      assertEquals("Quota attainment 72% \u2014 Target $3.2M",
                   RichTitleSpeech.sentence(rt, format()));
   }

   @Test
   void aHiddenBarIsAsIfDeleted() {
      RichTitle hidden = quota("0");
      ((ProgressRun) hidden.getRun("p")).setHideWhenEmpty(true);
      RichTitle deleted = quota("0");
      deleted.getCells().get(0).getRuns().removeIf(r -> r instanceof ProgressRun);

      for(int width : new int[] { 400, 120, 60 }) {
         ResolvedRichTitle a = resolve(hidden, width, false);
         ResolvedRichTitle b = resolve(deleted, width, false);
         assertEquals(boxes(b), boxes(a), "width " + width);

         BufferedImage pa = paint(a);
         BufferedImage pb = paint(b);

         for(int x = 0; x < pa.getWidth(); x++) {
            for(int y = 0; y < pa.getHeight(); y++) {
               assertEquals(pb.getRGB(x, y), pa.getRGB(x, y), x + "," + y + " at " + width);
            }
         }
      }

      assertEquals(RichTitleSpeech.sentence(deleted, format()),
                   RichTitleSpeech.sentence(hidden, format()), "a hidden bar is silent");
   }

   // "Quota attainment", then "72%", a Fill bar of 72 over the target and "Target $3.2M"
   private static RichTitle quota(String target) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      rt.getCells().add(cell);
      TextRun percent = new TextRun("b", "72%");
      percent.setBreakBefore(true);
      cell.getRuns().addAll(Arrays.asList(new TextRun("a", "Quota attainment"), percent,
                                          new ProgressRun("p", "72", target),
                                          new TextRun("c", "Target $3.2M")));
      return rt;
   }

   // a filled box on the cell whose own Driver feeds one rule, Driver > 0: Warning ink and fill
   private static RichTitle boxed(RichTitle rt, String driver) {
      RunHighlight warn = RichTitleRuleFixtures.rule("Warn", XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, 0.0);
      warn.setRunForeground(RunColor.tone(Tone.WARNING));
      warn.setRunBackground(RunColor.tone(Tone.WARNING));
      RunHighlightGroup rules = new RunHighlightGroup();
      rules.addHighlight("Warn", warn);
      CellBox box = new CellBox();
      box.setId("r9");
      box.setFill(true);
      box.setBackground(RunColor.tone(Tone.NEUTRAL));
      box.setDriver(driver);
      box.setHighlightGroup(rules);
      rt.getCells().get(0).setBox(box);
      return rt;
   }

   private static ResolvedRun textRun(ResolvedRichTitle rt, String text) {
      for(ResolvedLine line : rt.getCells().get(0).getLines()) {
         for(ResolvedRun run : line.getRuns()) {
            if(text.equals(run.getText())) {
               return run;
            }
         }
      }

      return fail("no run " + text);
   }

   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setFont(new StyleFont("Dialog", Font.PLAIN, 12));
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private static ResolvedRichTitle resolve(RichTitle rt, int width, boolean dark) {
      return RichTitleResolver.resolve(rt, format(), null, width, 0, 0, dark, M);
   }

   private static BufferedImage paint(ResolvedRichTitle rt) {
      return RichTitlePainter.toImage(rt, rt.getWidth(), rt.getLaneHeight(), 1);
   }

   private static List<ResolvedRun> bars(ResolvedRichTitle rt) {
      List<ResolvedRun> bars = new ArrayList<>();

      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  bars.add(run);
               }
            }
         }
      }

      return bars;
   }

   private static ResolvedRun onlyBar(ResolvedRichTitle rt) {
      List<ResolvedRun> bars = bars(rt);
      assertEquals(1, bars.size(), "one bar");
      return bars.get(0);
   }

   // the bar's box in the painted image; it sits on the cell's second line
   private static int barX(ResolvedRichTitle rt) {
      ResolvedCell cell = rt.getCells().get(0);
      return cell.getX() + cell.getLines().get(1).getX() + onlyBar(rt).getX();
   }

   private static int barY(ResolvedRichTitle rt) {
      ResolvedCell cell = rt.getCells().get(0);
      return rt.getOffsetY() + cell.getY() + cell.getLines().get(1).getTop() +
         onlyBar(rt).getTop();
   }

   private static List<String> texts(ResolvedLine line) {
      List<String> texts = new ArrayList<>();

      for(ResolvedRun run : line.getRuns()) {
         if(run.getKind() == null) {
            texts.add(run.getText());
         }
      }

      return texts;
   }

   // every cell, line and run box, in order
   private static List<String> boxes(ResolvedRichTitle rt) {
      List<String> list = new ArrayList<>();
      list.add("rows " + Arrays.toString(rt.getRowHeights()) + " lane " + rt.getLaneHeight() +
               " shortened " + rt.isShortened());

      for(ResolvedCell cell : rt.getCells()) {
         list.add("cell " + cell.getX() + "," + cell.getY() + " " + cell.getWidth() + "x" +
                  cell.getHeight());

         for(ResolvedLine line : cell.getLines()) {
            list.add(" line " + line.getX() + "," + line.getTop() + " " + line.getWidth() + "x" +
                     line.getHeight() + " a" + line.getAscent());

            for(ResolvedRun run : line.getRuns()) {
               list.add("  " + run.getKind() + " '" + run.getText() + "' " + run.getX() + "," +
                        run.getTop() + " " + run.getWidth() + "x" + run.getHeight() + " " +
                        run.getColor());
            }
         }
      }

      return list;
   }
}
