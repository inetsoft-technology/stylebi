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
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Space before on the text after a bar: nothing while the bar is drawn, one space once the bar
 * is dropped by fit or hidden, and the words never touch.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressSpaceBeforeTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final TextMeasurer M = new FakeTextMeasurer();
   // a space in the title's 12 px font
   private static final int SPACE = (int) Math.ceil(M.width(" ", F12));
   private static final String FLAT = "72% Target $3.2M";

   @Test
   void theFlagAddsNothingBesideADrawnBar() {
      int drawn = 0;

      for(int width = 20; width <= 420; width++) {
         ResolvedRichTitle flagged = resolve(board("100", true, false), width);
         ResolvedRichTitle plain = resolve(board("100", false, false), width);

         assertEquals(bars(plain), bars(flagged), "the bar goes at the same width " + width);

         if(bars(flagged) > 0) {
            drawn++;
            assertEquals(boxes(plain), boxes(flagged), "width " + width);
         }
      }

      assertTrue(drawn > 0, "premise: some widths draw the bar");
      assertEquals(328, x(line(resolve(board("100", true, false), 400)), "Target $3.2M"),
                   "set off by the bar's gap alone");
   }

   @Test
   void aBarDroppedByFitLeavesOneSpace() {
      assertEquals(6, SPACE, "premise: the measurer's space");

      for(int width : new int[] { 147, 140, 125, 100, 96 }) {
         ResolvedRichTitle rt = resolve(board("100", true, false), width);
         ResolvedLine line = line(rt);

         assertEquals(0, bars(rt), "premise: dropped at " + width);
         assertEquals(List.of("72%", "Target $3.2M"), texts(line), "uncut at " + width);
         assertOneSpaceApart(line, "width " + width);
         assertEquals(boxes(resolve(deleted(true), width)), boxes(rt),
                      "as if the bar were deleted, at " + width);
      }

      ResolvedLine touching = line(resolve(board("100", false, false), 140));
      assertEquals(end(touching, "72%"), x(touching, "Target $3.2M"),
                   "premise: without the flag the words touch");
   }

   @Test
   void aHiddenBarLeavesOneSpace() {
      for(int width : new int[] { 400, 200, 140, 96 }) {
         ResolvedRichTitle rt = resolve(board("0", true, true), width);
         ResolvedLine line = line(rt);

         assertEquals(0, bars(rt), "premise: hidden at " + width);
         assertEquals(List.of("72%", "Target $3.2M"), texts(line), "uncut at " + width);
         assertOneSpaceApart(line, "width " + width);
      }

      ResolvedLine touching = line(resolve(board("0", false, true), 400));
      assertEquals(end(touching, "72%"), x(touching, "Target $3.2M"),
                   "premise: without the flag the words touch");
   }

   @Test
   void theHiddenTitleReadsWithOneSpace() {
      RichTitle hidden = board("0", true, true);

      assertEquals(FLAT, RichTitleText.flatten(hidden, format()));
      assertEquals(FLAT, RichTitleText.plainValue(hidden, format()));
      String sentence = RichTitleSpeech.sentence(hidden, format());
      assertEquals(FLAT, sentence);
      assertFalse(sentence.contains("72%Target"), sentence);

      // a drawn bar still reads with one space, never two
      RichTitle shown = board("100", true, false);
      assertEquals(FLAT, RichTitleText.flatten(shown, format()));
      assertEquals("72% 72% of target Target $3.2M", RichTitleSpeech.sentence(shown, format()));

      assertEquals("72%Target $3.2M", RichTitleText.flatten(board("0", false, true), format()),
                   "premise: without the flag the words are glued");
   }

   @Test
   void aHiddenBarTakesNoSpace() {
      for(int width : new int[] { 400, 140, 96, 90, 60, 30 }) {
         assertEquals(boxes(resolve(deleted(true), width)),
                      boxes(resolve(board("0", true, true), width)), "width " + width);
      }
   }

   private static void assertOneSpaceApart(ResolvedLine line, String message) {
      int end = end(line, "72%");

      assertEquals(18, end, message);
      assertEquals(end + SPACE, x(line, "Target $3.2M"), message);
   }

   // "72%", a Fill bar of 72 over the target and "Target $3.2M", flagged or not
   private static RichTitle board(String target, boolean flagged, boolean hideWhenEmpty) {
      ProgressRun bar = new ProgressRun("p", "72", target);
      bar.setHideWhenEmpty(hideWhenEmpty);
      return title(flagged, bar);
   }

   private static RichTitle deleted(boolean flagged) {
      return title(flagged, null);
   }

   private static RichTitle title(boolean flagged, ProgressRun bar) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      rt.getCells().add(cell);
      TextRun target = new TextRun("c", "Target $3.2M");
      target.setSpaceBefore(flagged);
      cell.getRuns().add(new TextRun("a", "72%"));

      if(bar != null) {
         cell.getRuns().add(bar);
      }

      cell.getRuns().add(target);
      return rt;
   }

   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setFont(new StyleFont("Dialog", Font.PLAIN, 12));
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private static ResolvedRichTitle resolve(RichTitle rt, int width) {
      return RichTitleResolver.resolve(rt, format(), null, width, 0, 0, false, M);
   }

   private static ResolvedLine line(ResolvedRichTitle rt) {
      return rt.getCells().get(0).getLines().get(0);
   }

   private static ResolvedRun text(ResolvedLine line, String text) {
      return line.getRuns().stream()
         .filter(r -> r.getKind() == null && text.equals(r.getText()))
         .findFirst().orElseThrow(() -> new AssertionError("no '" + text + "'"));
   }

   private static int x(ResolvedLine line, String text) {
      return text(line, text).getX();
   }

   private static int end(ResolvedLine line, String text) {
      ResolvedRun run = text(line, text);
      return run.getX() + run.getWidth();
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

   private static int bars(ResolvedRichTitle rt) {
      int count = 0;

      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  count++;
               }
            }
         }
      }

      return count;
   }

   // every cell, line and run box, in order
   private static List<String> boxes(ResolvedRichTitle rt) {
      List<String> list = new ArrayList<>();
      list.add("rows " + Arrays.toString(rt.getRowHeights()) + " cols " +
               Arrays.toString(rt.getColumnWidths()) + " lane " + rt.getLaneHeight() +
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
                        run.getAwtFont().getSize2D() + " " + run.getColor() + " fill " +
                        run.getFillWidth());
            }
         }
      }

      return list;
   }
}
