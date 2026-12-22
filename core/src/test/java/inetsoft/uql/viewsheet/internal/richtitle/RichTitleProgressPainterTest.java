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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The painter draws a progress bar's track and fill at the resolved box, so every export shows
 * the bar the browser shows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressPainterTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color FILL = ProgressRun.defaultFill(false);
   private static final Color TRACK = Tone.MUTED.fill(false);
   private static final Color AMBER = new Color(0xFFB000);
   private static final int REST = 0;

   @Test
   void theFillCoversItsShareAndTheTrackTheRest() {
      ResolvedRichTitle rt = fixedBar(96, 8, 0.72, FILL, TRACK);
      ResolvedRun bar = onlyBar(rt);
      assertEquals(0, bar.getX());
      assertEquals(4, bar.getTop());
      assertEquals(69, bar.getFillWidth());
      BufferedImage img = paint(rt, 120, 24);
      int y = 8;

      for(int x = 1; x <= 67; x++) {
         assertEquals(0xff0490ff, img.getRGB(x, y), "fill at " + x);
      }

      for(int x = 70; x <= 94; x++) {
         assertEquals(0xffe4e3e0, img.getRGB(x, y), "track at " + x);
      }

      assertEquals(69.12, fillEnd(img, y, 0, 96, FILL, TRACK), 1);

      for(int x = 0; x < 120; x++) {
         assertEquals(0, alpha(img, x, 3), "above at " + x);
         assertEquals(0, alpha(img, x, 12), "below at " + x);
      }

      for(int x = 96; x < 120; x++) {
         assertEquals(0, alpha(img, x, y), "right of the bar at " + x);
      }
   }

   @Test
   void overTargetTheFillCoversTheTrack() {
      BufferedImage img = paint(fixedBar(96, 8, 1, FILL, TRACK), 120, 24);

      for(int x = 1; x <= 94; x++) {
         assertEquals(0xff0490ff, img.getRGB(x, 8), "fill at " + x);
      }

      assertEquals(0, count(img, p -> (p & 0xffffff) == 0xe4e3e0), "no track pixel shows");
   }

   @Test
   void aZeroFillDrawsTheTrackOnly() {
      ResolvedRichTitle rt = fixedBar(96, 8, 0, FILL, TRACK);
      assertEquals(0, onlyBar(rt).getFillWidth());
      BufferedImage img = paint(rt, 120, 24);

      assertEquals(0, count(img, RichTitleProgressPainterTest::blue), "no fill pixel");

      for(int x = 1; x <= 94; x++) {
         assertEquals(0xffe4e3e0, img.getRGB(x, 8), "track at " + x);
      }
   }

   @Test
   void theDarkColoursAreDrawnAsResolved() {
      BufferedImage img = paint(fixedBar(96, 8, 0.72, ProgressRun.defaultFill(true),
                                         Tone.MUTED.fill(true)), 120, 24);

      assertEquals(0xff4fa5ff, img.getRGB(30, 8));
      assertEquals(0xff3d3b41, img.getRGB(80, 8));
   }

   @Test
   void aRuleColourFillsTheSameLength() {
      BufferedImage img = paint(fixedBar(96, 8, 0.72, AMBER, TRACK), 120, 24);

      for(int x = 1; x <= 67; x++) {
         assertEquals(0xffffb000, img.getRGB(x, 8), "fill at " + x);
      }

      assertEquals(fillEnd(paint(fixedBar(96, 8, 0.72, FILL, TRACK), 120, 24), 8, 0, 96, FILL,
                           TRACK),
                   fillEnd(img, 8, 0, 96, AMBER, TRACK));
   }

   @Test
   void thePaintedBoxIsTheResolvedBox() {
      int[][] sizes = { { 96, 2 }, { 96, 8 }, { 96, 16 }, { 120, 8 } };

      for(int[] s : sizes) {
         ResolvedRichTitle rt = fixedBar(s[0], s[1], 0.72, FILL, TRACK);
         ResolvedRun bar = onlyBar(rt);
         Rectangle painted = bounds(paint(rt, 140, 24));

         assertEquals(new Rectangle(bar.getX(), bar.getTop(), s[0], s[1]), painted,
                      s[0] + "x" + s[1]);
      }
   }

   @Test
   void theEndsAreRound() {
      for(int h : new int[] { 8, 16 }) {
         ResolvedRichTitle rt = fixedBar(96, h, 0.72, FILL, TRACK);
         int top = onlyBar(rt).getTop();
         BufferedImage img = paint(rt, 120, 24);
         int mid = top + h / 2;

         for(int[] corner : new int[][] { { 0, top }, { 95, top }, { 0, top + h - 1 },
                                          { 95, top + h - 1 } })
         {
            assertTrue(alpha(img, corner[0], corner[1]) < 0x20,
                       "corner " + corner[0] + "," + corner[1] + " of " + h);
         }

         assertTrue(alpha(img, 0, mid) >= 0x80, "the left end, " + h);
         assertTrue(closer(img.getRGB(0, mid), FILL, TRACK), "the fill's end, " + h);
         assertTrue(alpha(img, 95, mid) >= 0x80, "the right end, " + h);
         assertTrue(closer(img.getRGB(95, mid), TRACK, FILL), "the track's end, " + h);
      }
   }

   @Test
   void aFillShorterThanTheBarIsItsOwnRoundShape() {
      ResolvedRichTitle rt = fixedBar(96, 8, 0.03, FILL, TRACK);
      assertEquals(3, onlyBar(rt).getFillWidth());
      BufferedImage img = paint(rt, 120, 24);
      int inside = 0;

      for(int x = 0; x < 120; x++) {
         for(int y = 0; y < 24; y++) {
            if(blue(img.getRGB(x, y))) {
               assertTrue(x < 3, "fill pixel at " + x + "," + y);
               inside++;
            }
         }
      }

      assertTrue(inside > 0, "the sliver is drawn");
   }

   @Test
   void aFillShorterThanTheBarIsTallStaysInsideTheTrack() {
      for(int h : new int[] { 8, 16 }) {
         BufferedImage alone = paint(fixedBar(96, h, 0, FILL, TRACK), 120, 24);

         for(int fill = 1; fill < h; fill++) {
            ResolvedRichTitle rt = fixedBar(96, h, fill / 96.0, FILL, TRACK);
            ResolvedRun bar = onlyBar(rt);
            assertEquals(fill, bar.getFillWidth(), "premise: the fill width");
            Point at = origin(rt);
            BufferedImage img = paint(rt, 120, 24);
            String what = "fill " + fill + " of " + h;

            assertEquals(0, alpha(alone, at.x, at.y), "premise: the track's corner is empty");
            assertEquals(0, alpha(img, at.x, at.y), "top corner, " + what);
            assertEquals(0, alpha(img, at.x, at.y + h - 1), "bottom corner, " + what);

            for(int x = 0; x < 120; x++) {
               for(int y = 0; y < 24; y++) {
                  if(alpha(alone, x, y) == 0) {
                     assertEquals(0, alpha(img, x, y), "outside the track at " + x + "," + y +
                                  ", " + what);
                  }
               }
            }

            assertTrue(count(img, RichTitleProgressPainterTest::blue) > 0, "drawn, " + what);
         }
      }
   }

   @Test
   void aFillAtLeastAsWideAsTheBarIsTallIsDrawnAsBefore() {
      int[][] cases = { { 8, 8 }, { 8, 9 }, { 8, 20 }, { 8, 69 }, { 8, 96 }, { 16, 16 },
                        { 16, 40 }, { 2, 2 }, { 2, 50 } };

      for(int[] c : cases) {
         int h = c[0];
         int fill = c[1];
         ResolvedRichTitle rt = fixedBar(96, h, fill / 96.0, FILL, TRACK);
         assertEquals(fill, onlyBar(rt).getFillWidth(), "premise: the fill width");
         Point at = origin(rt);
         BufferedImage img = paint(rt, 120, 24);
         BufferedImage before = twoRoundBars(120, 24, at, 96, h, fill);

         for(int x = 0; x < 120; x++) {
            for(int y = 0; y < 24; y++) {
               assertEquals(before.getRGB(x, y), img.getRGB(x, y),
                            x + "," + y + " of fill " + fill + " on " + h);
            }
         }
      }
   }

   @Test
   void anExistingClipIsKept() {
      for(double fraction : new double[] { 3 / 96.0, 0.72 }) {
         ResolvedRichTitle rt = fixedBar(96, 8, fraction, FILL, TRACK);
         Point at = origin(rt);
         BufferedImage whole = paint(rt, 120, 24);
         Rectangle[] clips = { new Rectangle(0, 0, at.x + 2, 24),
                               new Rectangle(0, 0, 120, at.y + 4) };

         for(Rectangle clip : clips) {
            BufferedImage img = new BufferedImage(120, 24, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();

            try {
               g.setClip(clip);
               new RichTitlePainter(rt).paint(g, 0, 0, 120, 24);
               assertEquals(clip, g.getClipBounds(), "the caller's clip is left as it was");
            }
            finally {
               g.dispose();
            }

            for(int x = 0; x < 120; x++) {
               for(int y = 0; y < 24; y++) {
                  int expected = clip.contains(x, y) ? whole.getRGB(x, y) : 0;
                  assertEquals(expected, img.getRGB(x, y),
                               x + "," + y + " in " + clip + " at " + fraction);
               }
            }
         }
      }
   }

   @Test
   void theBarIsPaintedAtItsCellLineAndRunOffsets() {
      ResolvedRichTitle rt = board().layout(400);
      rt.setOffsetY(5);
      ResolvedCell cell = rt.getCells().get(0);
      ResolvedLine line = cell.getLines().get(0);
      ResolvedRun bar = onlyBar(rt);
      int x = 10 + cell.getX() + line.getX() + bar.getX();
      int y = 20 + rt.getOffsetY() + cell.getY() + line.getTop() + bar.getTop();
      BufferedImage img = new BufferedImage(430, 60, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      new RichTitlePainter(rt).paint(g, 10, 20, 430, 40);
      g.dispose();

      assertEquals(new Rectangle(37, 29, 292, 8), new Rectangle(x, y, bar.getWidth(),
                                                                bar.getHeight()),
                   "premise: the resolved box");
      assertEquals(new Rectangle(x, y, bar.getWidth(), bar.getHeight()), bounds(img));
      assertEquals(x + bar.getFillWidth(), fillEnd(img, y + 4, x, bar.getWidth(), FILL, TRACK),
                   1);
   }

   @Test
   void aBarWithoutContentPaintsNothing() {
      Doc hidden = board();
      hidden.content.remove(hidden.barId);
      Doc deleted = Doc.fill();
      TitleCell cell = deleted.cell(0, 0);
      deleted.text(cell, "72%");
      deleted.text(cell, "Target $3.2M");
      BufferedImage a = paint(hidden.layout(400), 400, 24);
      BufferedImage b = paint(deleted.layout(400), 400, 24);

      for(int x = 0; x < 400; x++) {
         for(int y = 0; y < 24; y++) {
            assertEquals(b.getRGB(x, y), a.getRGB(x, y), x + "," + y);
         }
      }

      assertEquals(0, count(a, RichTitleProgressPainterTest::blue));
   }

   // a fixed bar alone in an auto column
   private static ResolvedRichTitle fixedBar(int width, int height, double fraction, Color fill,
                                             Color track)
   {
      Doc d = new Doc().col(TitleColumn.Width.AUTO).row();
      d.bar(d.cell(0, 0), width, height, fraction, fill, track);
      return d.layout(400);
   }

   // "72%", a Fill bar and "Target $3.2M" on one line
   private static Doc board() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%");
      d.barId = d.bar(cell, REST, 8, 0.72, FILL, TRACK);
      d.text(cell, "Target $3.2M");
      return d;
   }

   private static BufferedImage paint(ResolvedRichTitle rt, int w, int h) {
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         new RichTitlePainter(rt).paint(g, 0, 0, w, h);
      }
      finally {
         g.dispose();
      }

      return img;
   }

   // the bar's upper left corner in the painted image
   private static Point origin(ResolvedRichTitle rt) {
      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  return new Point(cell.getX() + line.getX() + run.getX(),
                                   rt.getOffsetY() + cell.getY() + line.getTop() + run.getTop());
               }
            }
         }
      }

      throw new AssertionError("no bar");
   }

   // the track, then the fill as its own round-ended bar over it, both smoothed
   private static BufferedImage twoRoundBars(int w, int h, Point at, int barWidth, int barHeight,
                                             int fill)
   {
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
         float arc = Math.min(barWidth, barHeight);
         g.setColor(TRACK);
         g.fill(new RoundRectangle2D.Float(at.x, at.y, barWidth, barHeight, arc, arc));
         arc = Math.min(fill, barHeight);
         g.setColor(FILL);
         g.fill(new RoundRectangle2D.Float(at.x, at.y, fill, barHeight, arc, arc));
      }
      finally {
         g.dispose();
      }

      return img;
   }

   private static ResolvedRun onlyBar(ResolvedRichTitle rt) {
      ResolvedRun found = null;

      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  assertNull(found, "one bar");
                  found = run;
               }
            }
         }
      }

      assertNotNull(found, "a bar");
      return found;
   }

   private static int alpha(BufferedImage img, int x, int y) {
      return img.getRGB(x, y) >>> 24;
   }

   // a mostly opaque pixel that is not the black of text
   private static boolean barPixel(int p) {
      int r = (p >> 16) & 0xff;
      int g = (p >> 8) & 0xff;
      int b = p & 0xff;
      return (p >>> 24) >= 0x80 && r + g + b > 150;
   }

   // a pixel of the default fill's hue
   private static boolean blue(int p) {
      int r = (p >> 16) & 0xff;
      int b = p & 0xff;
      return (p >>> 24) > 0 && b - r > 60;
   }

   private static int count(BufferedImage img, java.util.function.IntPredicate test) {
      int n = 0;

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            if(test.test(img.getRGB(x, y))) {
               n++;
            }
         }
      }

      return n;
   }

   // the box of the bar's mostly opaque pixels
   private static Rectangle bounds(BufferedImage img) {
      Rectangle box = null;

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            if(barPixel(img.getRGB(x, y))) {
               Rectangle px = new Rectangle(x, y, 1, 1);
               box = box == null ? px : box.union(px);
            }
         }
      }

      return box;
   }

   private static boolean closer(int p, Color to, Color than) {
      return distance(p, to) < distance(p, than);
   }

   private static int distance(int p, Color c) {
      return Math.abs(((p >> 16) & 0xff) - c.getRed()) + Math.abs(((p >> 8) & 0xff) -
         c.getGreen()) + Math.abs((p & 0xff) - c.getBlue());
   }

   // where the fill ends on a row of the bar: one past its last pixel nearer the fill
   private static double fillEnd(BufferedImage img, int y, int x0, int w, Color fill,
                                 Color track)
   {
      int end = x0;

      for(int x = x0; x < x0 + w; x++) {
         if(closer(img.getRGB(x, y), fill, track)) {
            end = x + 1;
         }
      }

      return end;
   }

   // one title and its content, built run by run
   private static final class Doc {
      static Doc fill() {
         return new Doc().col(TitleColumn.Width.FILL).row();
      }

      Doc col(TitleColumn.Width w) {
         title.getColumns().add(new TitleColumn(w, TitleColumn.Align.START));
         return this;
      }

      Doc row() {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         return this;
      }

      TitleCell cell(int r, int c) {
         TitleCell cell = new TitleCell(r, c);
         title.getCells().add(cell);
         return cell;
      }

      void text(TitleCell cell, String text) {
         String id = "r" + nextId++;
         cell.getRuns().add(new TextRun(id, text));
         content.put(id, new RunContent(text, F12, Color.BLACK));
      }

      String bar(TitleCell cell, int fixed, int height, double fraction, Color fill,
                 Color track)
      {
         String id = "r" + nextId++;
         cell.getRuns().add(new ProgressRun(id, "72", "100"));
         content.put(id, RunContent.progress(F12, fill, new ProgressBar(
            fixed, fixed > 0 ? fixed : ProgressRun.FILL_MIN_WIDTH, height, track, fraction)));
         return id;
      }

      ResolvedRichTitle layout(int width) {
         return RichTitleLayout.layout(title, content, width, M);
      }

      final RichTitle title = new RichTitle();
      final Map<String, RunContent> content = new HashMap<>();
      String barId;
      private int nextId = 1;
   }
}
