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
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleFootnoteTest {
   // a footnote at 13 px: 6.5 px a character, 17 px a line
   private static final Font F15 = new Font("Dialog", Font.PLAIN, 15);
   private static final TextMeasurer M = new FakeTextMeasurer();

   @Test
   void notesFollowReadingOrderWithLabels() {
      RichTitle title = grid(2, 2);
      cell(title, 1, 0, text("Logo churn"), info("Customers lost."));
      cell(title, 0, 1, text("Q3"), info("Third quarter."), text(" vs Q2"), info("Prior."));
      cell(title, 0, 0, text("Net revenue retention"), info("Revenue this month."));
      // outside the grid
      cell(title, 2, 0, text("Gone"), info("Never drawn."));

      assertEquals(List.of(
         new RichTitleFootnote.Note("Net revenue retention", "Revenue this month."),
         new RichTitleFootnote.Note("Q3", "Third quarter."),
         new RichTitleFootnote.Note("vs Q2", "Prior."),
         new RichTitleFootnote.Note("Logo churn", "Customers lost.")),
                   RichTitleFootnote.notes(title, new VSCompositeFormat()));
   }

   @Test
   void anInfoAtTheCellStartHasNoLabel() {
      RichTitle title = grid(1, 1);
      cell(title, 0, 0, info("About this chart."), text("Revenue"));

      assertEquals(List.of(new RichTitleFootnote.Note(null, "About this chart.")),
                   RichTitleFootnote.notes(title, new VSCompositeFormat()));
   }

   @Test
   void hiddenInfoIsSkippedAndHideWhenNarrowIsIncluded() {
      RichTitle title = grid(2, 1);
      TitleCell narrow = cell(title, 0, 1, text("Churn"), info("Lost customers."));
      narrow.setHideWhenNarrow(true);
      cell(title, 0, 0, text("Revenue"), info("  "), text(" Margin"),
           new SymbolRun("x", SymbolShape.INFO));

      assertEquals(List.of(new RichTitleFootnote.Note("Churn", "Lost customers.")),
                   RichTitleFootnote.notes(title, new VSCompositeFormat()));
   }

   @Test
   void theFontIsTwoSmallerButAtLeastNine() {
      assertEquals(Set.of(13), sizes(layout(F15, 400, 200, false, note("Label", "Text"))));
      assertEquals(Set.of(9), sizes(layout(new Font("Dialog", Font.PLAIN, 10), 400, 200,
                                           false, note("Label", "Text"))));
      assertEquals(Set.of(13), sizes(layout(F15.deriveFont(14.6f), 400, 200, false,
                                            note("Label", "Text"))));

      for(ResolvedFootnote.Run run : runs(layout(F15, 400, 200, false, note("L", "T")))) {
         assertEquals("Dialog", run.font().getName(), "the title's family");
      }
   }

   @Test
   void theLabelIsBoldAndTheTextPlain() {
      ResolvedFootnote fn = layout(F15, 400, 200, false, note("Net", "Revenue up"));
      List<ResolvedFootnote.Run> runs = fn.getLines().get(0).runs();

      assertEquals(2, runs.size());
      assertEquals("Net: ", runs.get(0).text());
      assertTrue(runs.get(0).font().isBold());
      assertEquals(0, runs.get(0).x(), 0.001);
      assertEquals("Revenue up", runs.get(1).text());
      assertEquals(Font.PLAIN, runs.get(1).font().getStyle());
      assertEquals(M.width("Net: ", runs.get(0).font()), runs.get(1).x(), 0.001);

      List<ResolvedFootnote.Run> plain =
         layout(F15, 400, 200, false, note(null, "Revenue up")).getLines().get(0).runs();
      assertEquals(1, plain.size());
      assertEquals("Revenue up", plain.get(0).text());
      assertEquals(Font.PLAIN, plain.get(0).font().getStyle());
   }

   @Test
   void theInkIsMutedForTheLook() {
      for(boolean dark : new boolean[] { false, true }) {
         for(ResolvedFootnote.Run run : runs(layout(F15, 400, 200, dark, note("L", "T")))) {
            assertEquals(Tone.MUTED.ink(dark), run.color());
         }
      }
   }

   @Test
   void textWrapsToTheWidth() {
      // ten characters to a line
      ResolvedFootnote fn = layout(F15, 65, 200, false, note(null, "aaaa bbbb cccc dddd"));
      assertEquals(List.of("aaaa bbbb", "cccc dddd"), lines(fn));
      assertEquals(17, fn.getLineHeight());
      assertEquals(34, fn.getHeight());

      assertEquals(List.of("abcdefghij", "klmnop"),
                   lines(layout(F15, 65, 200, false, note(null, "abcdefghijklmnop"))));
      assertEquals(List.of("one", "two"),
                   lines(layout(F15, 65, 200, false, note(null, "one\ntwo"))));
      assertEquals(List.of("A: x", "y"),
                   lines(layout(F15, 65, 200, false, note("A", "x"), note(null, "y"))));

      for(ResolvedFootnote.Line line : fn.getLines()) {
         assertTrue(width(line) <= 65, "within the width: " + width(line));
      }
   }

   @Test
   void aCappedBandEndsInAnEllipsisNotAfterASpace() {
      ResolvedFootnote fn = layout(F15, 65, 40, false, note(null, "aaaa bbbb cccccccc d eeee"));

      assertEquals(List.of("aaaa bbbb", "cccccccc…"), lines(fn));
      assertEquals(34, fn.getHeight());
      assertTrue(width(fn.getLines().get(1)) <= 65);

      ResolvedFootnote labelled = layout(F15, 65, 17, false, note("Label", "aaaa"));
      assertEquals(List.of("Label:…"), lines(labelled));

      ResolvedFootnote whole = layout(F15, 65, 51, false,
                                      note(null, "aaaa bbbb cccccccc d eeee"));
      assertEquals(List.of("aaaa bbbb", "cccccccc d", "eeee"), lines(whole));
   }

   @Test
   void noNotesGiveNull() {
      assertNull(RichTitleFootnote.layout(List.of(), F15, 400, 200, false, M));
      assertNull(layout(F15, 400, 0, false, note("L", "T")));
      // too short for one line
      assertNull(layout(F15, 400, 16, false, note("L", "T")));
      assertTrue(RichTitleFootnote.notes(grid(1, 1), new VSCompositeFormat()).isEmpty());
   }

   @Test
   void theTextIsTheNotesInFull() {
      ResolvedFootnote fn = layout(F15, 65, 17, false, note("Net", "Revenue this month"),
                                   note(null, "Excludes new customers"));

      assertEquals("Net: Revenue this month\nExcludes new customers", fn.getText());
   }

   @Test
   void thePainterDrawsEachRunOnItsLine() {
      ResolvedFootnote fn = layout(F15, 65, 200, false, note("A", "x"), note(null, "y"));
      List<String> drawn = new ArrayList<>();
      RichTitleFootnotePainter painter = new RichTitleFootnotePainter(fn, "alt") {
         @Override
         protected void drawRun(Graphics g, ResolvedFootnote.Run run, float x, float baseline) {
            drawn.add(run.text() + "@" + x + "," + baseline);
         }
      };
      BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         painter.paint(g, 10, 20, 65, fn.getHeight());
      }
      finally {
         g.dispose();
      }

      // a line's baseline is its top plus the ascent, 13
      assertEquals(List.of("A: @10.0,33.0", "x@29.5,33.0", "y@10.0,50.0"), drawn);
      assertEquals(new Dimension(65, 34), painter.getPreferredSize());
      assertEquals("alt", painter.getAltText());

      BufferedImage scaled = RichTitleFootnotePainter.toImage(fn, 65, 34, 2);
      assertEquals(130, scaled.getWidth());
      assertEquals(68, scaled.getHeight());
   }

   private static ResolvedFootnote layout(Font font, int width, int maxHeight, boolean dark,
                                          RichTitleFootnote.Note... notes)
   {
      return RichTitleFootnote.layout(Arrays.asList(notes), font, width, maxHeight, dark, M);
   }

   private static RichTitleFootnote.Note note(String label, String text) {
      return new RichTitleFootnote.Note(label, text);
   }

   private static List<ResolvedFootnote.Run> runs(ResolvedFootnote fn) {
      List<ResolvedFootnote.Run> runs = new ArrayList<>();

      for(ResolvedFootnote.Line line : fn.getLines()) {
         runs.addAll(line.runs());
      }

      return runs;
   }

   private static Set<Integer> sizes(ResolvedFootnote fn) {
      Set<Integer> sizes = new HashSet<>();

      for(ResolvedFootnote.Run run : runs(fn)) {
         sizes.add(run.font().getSize());
      }

      return sizes;
   }

   private static List<String> lines(ResolvedFootnote fn) {
      List<String> lines = new ArrayList<>();

      for(ResolvedFootnote.Line line : fn.getLines()) {
         StringBuilder text = new StringBuilder();
         line.runs().forEach(r -> text.append(r.text()));
         lines.add(text.toString());
      }

      return lines;
   }

   private static float width(ResolvedFootnote.Line line) {
      ResolvedFootnote.Run last = line.runs().get(line.runs().size() - 1);
      return last.x() + M.width(last.text(), last.font());
   }

   private static TextRun text(String value) {
      return new TextRun("t" + value.hashCode(), value);
   }

   private static SymbolRun info(String tooltip) {
      SymbolRun run = new SymbolRun("i" + tooltip.hashCode(), SymbolShape.INFO);
      run.setTooltipValue(tooltip);
      return run;
   }

   private static TitleCell cell(RichTitle title, int row, int col, TitleRun... runs) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().addAll(Arrays.asList(runs));
      title.getCells().add(cell);
      return cell;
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

   @Test
   void notesTranslate() {
      RichTitle title = grid(1, 1);
      TextRun label = new TextRun("a", "Revenue");
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("This month.");
      cell(title, 0, 0, label, info);
      RunTranslator tr = java.util.Map.of("Run.a", "Umsatz", "Info.i", "Diesen Monat.")::get;

      assertEquals(List.of(new RichTitleFootnote.Note("Umsatz", "Diesen Monat.")),
                   RichTitleFootnote.notes(title, new VSCompositeFormat(), tr));
      assertEquals(List.of(new RichTitleFootnote.Note("Revenue", "This month.")),
                   RichTitleFootnote.notes(title, new VSCompositeFormat(), null));
   }
}
