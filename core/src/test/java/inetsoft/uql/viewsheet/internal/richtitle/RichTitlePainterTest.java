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
}
