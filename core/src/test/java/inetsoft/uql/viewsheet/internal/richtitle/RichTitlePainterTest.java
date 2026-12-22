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
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitlePainterTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final TextMeasurer M = new FakeTextMeasurer();

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private void col(TitleColumn.Width w, TitleColumn.Align a) {
      title.getColumns().add(new TitleColumn(w, a));
   }

   private void row() {
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
   }

   private TitleCell text(int r, int c, String text, Font font) {
      TitleCell cell = new TitleCell(r, c);
      title.getCells().add(cell);
      String id = "r" + nextId++;
      cell.getRuns().add(new TextRun(id, text));
      content.put(id, new RunContent(text, font, Color.BLACK));
      return cell;
   }

   private ResolvedRichTitle twoRows() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue", F10);
      text(0, 1, "Q3 2026", F10);
      text(1, 0, "$4.82M", F20);
      text(1, 1, "Target $4.50M", F10);
      return RichTitleLayout.layout(title, content, 400, M);
   }

   private ResolvedRichTitle box() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      TitleCell cell = text(0, 0, "98.2%", F20);
      CellBox box = new CellBox();
      box.setPadding(new Insets(3, 8, 3, 8));
      box.setBackground(RunColor.parse("#0f766e"));
      box.setRadius(18);
      cell.setBox(box);
      return RichTitleLayout.layout(title, content, 400, M);
   }

   private static final class Recorder extends RichTitlePainter {
      Recorder(ResolvedRichTitle rt) {
         super(rt);
      }

      @Override
      protected void drawRun(Graphics g, ResolvedRun run, float x, float baseline) {
         drawn.put(run.getText(), new float[] { x, baseline });
      }

      final Map<String, float[]> drawn = new HashMap<>();
   }

   @Test
   void drawsEachRunAtItsCellLineAndRunOffsets() {
      Recorder p = new Recorder(twoRows());
      BufferedImage img = new BufferedImage(400, 100, BufferedImage.TYPE_INT_ARGB);
      p.paint(img.createGraphics(), 10, 20, 400, 80);
      assertArrayEquals(new float[] { 10, 30 }, p.drawn.get("Revenue"));
      assertArrayEquals(new float[] { 345, 58 }, p.drawn.get("Target $4.50M"));
   }

   @Test
   void theOffsetMovesEveryRunDown() {
      ResolvedRichTitle rt = twoRows();
      rt.setOffsetY(5);
      Recorder p = new Recorder(rt);
      BufferedImage img = new BufferedImage(400, 100, BufferedImage.TYPE_INT_ARGB);
      p.paint(img.createGraphics(), 10, 20, 400, 80);
      assertEquals(35, p.drawn.get("Revenue")[1]);
   }

   @Test
   void fillsACellBoxBehindItsRuns() {
      Recorder p = new Recorder(box());
      BufferedImage img = new BufferedImage(100, 40, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      p.paint(g, 0, 0, 100, 40);
      g.dispose();
      assertEquals(0xff0f766e, img.getRGB(33, 15));
      assertEquals(0, img.getRGB(99, 39) >>> 24);
   }

   @Test
   void fillsOnlyTheHugBox() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "BIG", F20);
      TitleCell cell = text(0, 1, "OK", F10);
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#fde8e8"));
      cell.setBox(box);
      text(1, 1, "LONGER TEXT", F10);
      Recorder p = new Recorder(RichTitleLayout.layout(title, content, 400, M));
      BufferedImage img = new BufferedImage(120, 40, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      p.paint(g, 0, 0, 120, 40);
      g.dispose();
      assertEquals(0xfffde8e8, img.getRGB(46 + 29 + 13, 8 + 9));
      assertEquals(0, img.getRGB(46 + 2, 2) >>> 24);
   }

   @Test
   void drawsSymbolsAndBadgesFromTheirParts() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      TitleCell cell = text(0, 0, "AB", F10);
      Color ink = Color.decode("#19766D");
      SymbolRun symbol = new SymbolRun("s1", SymbolShape.UP);
      cell.getRuns().add(symbol);
      content.put("s1", RunContent.symbol(SymbolShape.UP, F10, ink));
      BadgeRun badge = new BadgeRun("b1", "OK");
      cell.getRuns().add(badge);
      content.put("b1", RunContent.badge("OK", F10, ink, Color.decode("#E0F5F3"), null));
      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, 400, M);
      Recorder p = new Recorder(rt);
      assertSame(rt, p.getTitle());
      BufferedImage img = new BufferedImage(60, 24, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      p.paint(g, 0, 0, 60, 24);
      g.dispose();
      assertEquals(0xff19766d, img.getRGB(17, 9));
      assertEquals(0, img.getRGB(21, 12) >>> 24);
      assertEquals(0xffe0f5f3, img.getRGB(32, 10));
      assertEquals(0, img.getRGB(29, 0) >>> 24);
      assertEquals(new HashSet<>(List.of("AB", "OK")), p.drawn.keySet());
      assertArrayEquals(new float[] { 0, 13 }, p.drawn.get("AB"));
      assertArrayEquals(new float[] { 35, 13 }, p.drawn.get("OK"));
   }

   @Test
   void drawsABadgeLeadingSymbolInsideThePill() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      TitleCell cell = new TitleCell(0, 0);
      title.getCells().add(cell);
      Color ink = Color.decode("#19766D");
      BadgeRun badge = new BadgeRun("b1", "OK");
      badge.setLeading(SymbolShape.UP);
      cell.getRuns().add(badge);
      content.put("b1", RunContent.badge("OK", F10, ink, Color.decode("#E0F5F3"),
                                         SymbolShape.UP));
      Recorder p = new Recorder(RichTitleLayout.layout(title, content, 400, M));
      BufferedImage img = new BufferedImage(60, 24, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      p.paint(g, 0, 0, 60, 24);
      g.dispose();
      assertEquals(0xff19766d, img.getRGB(10, 9));
      assertEquals(Set.of("OK"), p.drawn.keySet());
      assertArrayEquals(new float[] { 17, 13 }, p.drawn.get("OK"));
   }

   @Test
   void preferredSizeIsTheContent() {
      ResolvedRichTitle rt = twoRows();
      rt.setOffsetY(5);
      Dimension d = new RichTitlePainter(rt).getPreferredSize();
      assertEquals(rt.getWidth(), d.width);
      assertEquals(5 + rt.getContentHeight(), d.height);
      assertTrue(new RichTitlePainter(rt).isScalable());
   }

   @Test
   void toImageIsTransparentAndScaled() {
      BufferedImage img = RichTitlePainter.toImage(twoRows(), 100, 30, 2.0);
      assertEquals(200, img.getWidth());
      assertEquals(60, img.getHeight());
      assertEquals(0, img.getRGB(0, 0) >>> 24);
   }

   @Test
   void aBadgeWithoutAFillDrawsNoPill() {
      ResolvedBadge badge = new ResolvedBadge(null, 10, 20, 8, 12, null);
      ResolvedRun run = ResolvedRun.badge("", F10, Color.BLACK, 0, 0, 40, 20, 14, badge);
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 40, 20);
      cell.getLines().add(new ResolvedLine(0, 0, 40, 20, 14, List.of(run)));
      BufferedImage img = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.RED);

      new Recorder(new ResolvedRichTitle(40, new int[] { 40 }, new int[] { 20 }, List.of(cell)))
         .paint(g, 0, 0, 40, 20);
      g.dispose();

      assertEquals(0, img.getRGB(20, 10) >>> 24, "nothing, not the colour set before");
   }

   @Test
   void aPenDrawsEveryTextInItsFontAndColour() {
      ResolvedRun name = new ResolvedRun("Revenue", F20, Color.RED, 5, 0, 70, 24, 20);
      ResolvedRun pill = ResolvedRun.badge("OK", F10, Color.BLUE, 90, 4, 26, 16, 12,
                                           new ResolvedBadge(Color.PINK, 8, 16, 8, 10, null));
      ResolvedRun key = ResolvedRun.key(F10, Color.GRAY, 130, 4, 90, 16, 12, List.of(
         new ResolvedKeyEntry("East", 14, 0, 3, 10, 10, null)), "+2 more", 40);
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 300, 24);
      cell.getLines().add(new ResolvedLine(0, 0, 300, 24, 20, List.of(name, pill, key)));
      ResolvedRichTitle rt =
         new ResolvedRichTitle(300, new int[] { 300 }, new int[] { 24 }, List.of(cell));
      List<String> log = new ArrayList<>();
      BufferedImage img = new BufferedImage(320, 40, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      new RichTitlePainter(rt, null, (pg, text, x, baseline) -> log.add(
         text + " " + x + " " + pg.getFont().getSize() + " " +
         Integer.toHexString(pg.getColor().getRGB()))).paint(g, 10, 0, 300, 40);
      g.dispose();

      assertEquals(List.of("Revenue 15.0 20 ffff0000", "OK 116.0 10 ff0000ff",
                           "East 154.0 10 ff808080", "+2 more 180.0 10 ff808080"), log);
   }

   @Test
   void aPenDrawsEveryFootnoteRun() {
      ResolvedFootnote note = new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("Net:", F10, Color.BLUE, 0),
                    new ResolvedFootnote.Run("sales", F10, Color.GRAY, 30.5f))),
                 new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("only", F10, Color.GRAY, 0)))),
         16, 11, 100, "Net: sales only");
      List<String> log = new ArrayList<>();
      Graphics2D g = new BufferedImage(120, 60, BufferedImage.TYPE_INT_ARGB).createGraphics();

      new RichTitleFootnotePainter(note, null, (pg, text, x, baseline) -> log.add(
         text + " " + x + " " + baseline)).paint(g, 10, 5, 100, 32);
      g.dispose();

      assertEquals(List.of("Net: 10.0 16.0", "sales 40.5 16.0", "only 10.0 32.0"), log);
   }

   // a print layout's report keeps its painters in serialized elements
   @Test
   void aSerializedPainterPaintsTheSame() throws Exception {
      ResolvedRichTitle rt = twoRows();
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(new RichTitlePainter(rt, "Revenue"));
      }

      RichTitlePainter copy;

      try(ObjectInputStream in =
             new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())))
      {
         copy = (RichTitlePainter) in.readObject();
      }

      assertEquals("Revenue", copy.getAltText());
      int[] expected = pixels(new RichTitlePainter(rt, "Revenue"));
      assertTrue(Arrays.stream(expected).anyMatch(p -> p >>> 24 != 0), "precondition: text");
      assertArrayEquals(expected, pixels(copy));
   }

   private static int[] pixels(RichTitlePainter painter) {
      BufferedImage img = new BufferedImage(400, 60, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      painter.paint(g, 0, 0, 400, 60);
      g.dispose();
      return img.getRGB(0, 0, 400, 60, null, 0, 400);
   }

   private static final String MORE = "+{0} more";

   private static final class Swatch implements KeySwatch {
      Swatch(List<int[]> log, int w) {
         this.log = log;
         this.w = w;
      }

      @Override
      public int width(int height) {
         return w;
      }

      @Override
      public void paint(Graphics2D g, int x, int y, int height) {
         log.add(new int[] { x, y, height });
      }

      @Override
      public String svg(int height) {
         return "<svg/>";
      }

      private final List<int[]> log;
      private final int w;
   }

   private static KeyEntries keys(KeySwatch swatch, int total, String... labels) {
      List<KeyEntry> entries = new ArrayList<>();

      for(String label : labels) {
         entries.add(new KeyEntry(label, swatch));
      }

      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return entries;
         }

         @Override
         public int total() {
            return total;
         }

         @Override
         public int entryGap() {
            return 12;
         }
      };
   }

   private ResolvedRichTitle keyTitle(KeyEntries keys) {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = new TitleCell(0, 0);
      title.getCells().add(cell);
      cell.getRuns().add(new KeyRun("k1"));
      content.put("k1", RunContent.key(F20, Color.BLACK, keys, MORE));
      return RichTitleLayout.layout(title, content, 400, M);
   }

   private ResolvedRichTitle twoLineKeyTitle(KeyEntries keys, int width) {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      title.getCells().add(cell);
      cell.getRuns().add(new KeyRun("k1"));
      content.put("k1", RunContent.key(F20, Color.BLACK, keys, MORE));
      return RichTitleLayout.layout(title, content, width, M);
   }

   private static ResolvedRun keyRun(ResolvedRichTitle rt) {
      ResolvedCell cell = rt.getCells().get(0);
      return cell.getLines().get(0).getRuns().get(0);
   }

   private static boolean dark(BufferedImage img, int x, int y, int w, int h) {
      for(int i = x; i < x + w; i++) {
         for(int j = y; j < y + h; j++) {
            if(i >= 0 && j >= 0 && i < img.getWidth() && j < img.getHeight() &&
               (img.getRGB(i, j) >>> 24) > 0x80)
            {
               return true;
            }
         }
      }

      return false;
   }

   @Test
   void keySwatchesPaintAtTheirBoxes() {
      List<int[]> log = new ArrayList<>();
      ResolvedRichTitle rt = keyTitle(keys(new Swatch(log, 10), 2, "Alpha", "Beta"));
      ResolvedCell cell = rt.getCells().get(0);
      ResolvedLine line = cell.getLines().get(0);
      ResolvedRun run = keyRun(rt);
      BufferedImage img = new BufferedImage(400, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      new RichTitlePainter(rt).paint(g, 10, 20, 400, 80);
      g.dispose();

      assertEquals(2, run.getEntries().size());
      assertEquals(2, log.size());

      for(int i = 0; i < 2; i++) {
         ResolvedKeyEntry e = run.getEntries().get(i);
         int[] at = log.get(i);
         assertEquals(10 + cell.getX() + line.getX() + run.getX() + e.getSwatchX(), at[0]);
         assertEquals(20 + rt.getOffsetY() + cell.getY() + line.getTop() + run.getTop() +
                      e.getSwatchTop(), at[1]);
         assertEquals(e.getSwatchHeight(), at[2]);
      }
   }

   @Test
   void keyLabelsAndMoreAreDrawn() {
      ResolvedRichTitle rt = keyTitle(keys(new Swatch(new ArrayList<>(), 10), 3, "Alpha", "Beta"));
      ResolvedRun run = keyRun(rt);
      assertEquals("+1 more", run.getMore());
      BufferedImage img = new BufferedImage(400, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      new RichTitlePainter(rt).paint(g, 0, 0, 400, 100);
      g.dispose();
      int base = rt.getOffsetY() + rt.getCells().get(0).getLines().get(0).getTop() +
         run.getTop() + run.getAscent();

      for(ResolvedKeyEntry e : run.getEntries()) {
         assertTrue(dark(img, run.getX() + e.getTextX(), base - run.getAscent(), 8,
                         run.getAscent()), e.getLabel());
      }

      assertTrue(dark(img, run.getX() + run.getMoreX(), base - run.getAscent(), 8,
                      run.getAscent()));
      assertFalse(dark(img, run.getX() + run.getMoreX() + 200, 0, 100, 100));
   }

   @Test
   void twoLineKeyDrawsLineTwoBelowLineOne() {
      List<int[]> log = new ArrayList<>();
      ResolvedRichTitle rt = twoLineKeyTitle(
         keys(new Swatch(log, 10), 9, "Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta"), 170);
      ResolvedCell cell = rt.getCells().get(0);
      ResolvedRun run = cell.getLines().get(0).getRuns().get(0);
      assertEquals(2, run.getKeyLines());
      assertTrue(run.getEntries().stream().anyMatch(e -> e.getTop() > 0));
      assertNotNull(run.getMoreTop());
      assertTrue(run.getMoreTop() > 0);

      BufferedImage img = new BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      new RichTitlePainter(rt).paint(g, 0, 0, 400, 200);
      g.dispose();
      int runTop = rt.getOffsetY() + cell.getY() + cell.getLines().get(0).getTop() + run.getTop();
      int lineH = run.getAscent() + 4;

      for(ResolvedKeyEntry e : run.getEntries()) {
         assertTrue(dark(img, cell.getX() + cell.getLines().get(0).getX() + run.getX() + e.getTextX(),
                         runTop + e.getTop(), 8, lineH), e.getLabel());
      }

      int moreX = cell.getX() + cell.getLines().get(0).getX() + run.getX() + run.getMoreX();
      assertTrue(dark(img, moreX, runTop + run.getMoreTop(), 8, lineH));
      assertFalse(dark(img, moreX, runTop, 8, run.getMoreTop()));
      assertEquals(run.getEntries().size(), log.size());

      for(int i = 0; i < log.size(); i++) {
         ResolvedKeyEntry e = run.getEntries().get(i);
         assertEquals(runTop + e.getSwatchTop(), log.get(i)[1]);
      }
   }

   @Test
   void aSettledKeyLineIsDrawnWhereItSettled() {
      List<int[]> log = new ArrayList<>();
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      cell.setVAlign(TitleCell.VAlign.END);
      title.getCells().add(cell);
      cell.getRuns().add(new KeyRun("k1"));
      content.put("k1", RunContent.key(F20, Color.BLACK, keys(new Swatch(log, 10), 1, "Alpha"),
                                       MORE));
      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, 400, M);
      ResolvedKeyEntry e = keyRun(rt).getEntries().get(0);
      // one 24 tall line in the room for two
      assertEquals(48, rt.getContentHeight());
      assertEquals(24, e.getTop());

      BufferedImage img = new BufferedImage(400, 48, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      new RichTitlePainter(rt).paint(g, 0, 0, 400, 48);
      g.dispose();
      assertFalse(dark(img, e.getTextX(), 0, 100, 24));
      assertTrue(dark(img, e.getTextX(), 24, 100, 24));
      assertEquals(e.getSwatchTop(), log.get(0)[1]);
      assertTrue(e.getSwatchTop() >= 24);
   }

   @Test
   void keyWithoutSwatchStillDrawsLabels() {
      ResolvedRichTitle rt = keyTitle(keys(null, 1, "Alpha"));
      ResolvedRun run = keyRun(rt);
      assertNull(run.getEntries().get(0).getKeySwatch());
      BufferedImage img = new BufferedImage(400, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      new RichTitlePainter(rt).paint(g, 0, 0, 400, 100);
      g.dispose();
      assertTrue(dark(img, run.getX() + run.getEntries().get(0).getTextX(),
                      run.getTop(), 8, run.getHeight()));
   }
}
