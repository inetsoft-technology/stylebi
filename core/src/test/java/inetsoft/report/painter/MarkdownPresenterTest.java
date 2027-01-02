/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.report.painter;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.Invocation;

import java.awt.*;
import java.awt.font.GlyphVector;
import java.awt.image.BufferedImage;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

@Tag("core")
class MarkdownPresenterTest {
   private final MarkdownPresenter presenter = new MarkdownPresenter();

   @Test
   void emptyContentHasZeroHeight() {
      assertEquals(0, presenter.getPreferredSize("", 400).height);
      assertEquals(0, presenter.getPreferredSize(null, 400).height);
   }

   @Test
   void narrowerWidthWrapsToGreaterHeight() {
      String md = "The premium band is about 69% of all revenue across every one of the ten categories.";
      int wide = presenter.getPreferredSize(md, 600).height;
      int narrow = presenter.getPreferredSize(md, 150).height;
      assertTrue(wide > 0);
      assertTrue(narrow > wide, "narrower width wraps to more lines: narrow=" + narrow + " wide=" + wide);
   }

   @Test
   void headersBulletsAndParagraphsStackVertically() {
      String md = "## Heading\n\nA paragraph of prose.\n- first bullet\n- second bullet";
      int h = presenter.getPreferredSize(md, 500).height;
      // heading + paragraph + 2 bullets => clearly multiple lines tall
      assertTrue(h > 40, "structured content stacks: " + h);
   }

   @Test
   void paintDrawsVisibleContent() {
      String md = "**Bold lead.** then *italic* and normal text.\n- a bullet point";
      int w = 400;
      int h = presenter.getPreferredSize(md, w).height + 10;
      BufferedImage img = new BufferedImage(w, Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, w, h);
      presenter.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));

      assertDoesNotThrow(() -> presenter.paint(g, md, 0, 0, w, h));

      int nonWhite = 0;

      for(int px = 0; px < w; px++) {
         for(int py = 0; py < h; py++) {
            if((img.getRGB(px, py) & 0x00FFFFFF) != 0x00FFFFFF) {
               nonWhite++;
            }
         }
      }

      g.dispose();
      assertTrue(nonWhite > 50, "rendered glyphs leave visible pixels: " + nonWhite);
   }

   @Test
   void paintSliceClipsToVerticalWindow() {
      // A tall block; painting only the top slice should draw fewer pixels than the full height.
      StringBuilder sb = new StringBuilder();

      for(int i = 0; i < 20; i++) {
         sb.append("- bullet line number ").append(i).append("\n");
      }

      String md = sb.toString();
      int w = 400;
      int full = presenter.getPreferredSize(md, w).height;
      BufferedImage img = new BufferedImage(w, full, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, w, full);
      // paint only the top third
      presenter.paint(g, md, 0, 0, w, full / 3, 0, full / 3f);
      g.dispose();

      int nonWhiteBottom = 0;

      for(int py = full * 2 / 3; py < full; py++) {
         for(int px = 0; px < w; px++) {
            if((img.getRGB(px, py) & 0x00FFFFFF) != 0x00FFFFFF) {
               nonWhiteBottom++;
            }
         }
      }

      assertEquals(0, nonWhiteBottom, "bottom of the block must be clipped out of the top slice");
   }

   @Test
   void aPageBreakNeverLeavesAHeadingWithoutTheTextThatFollowsIt() {
      assertHeadingKept(SPACER + "## Insights", "text");
      assertHeadingKept(SPACER + "## Insights", "- first\n- second");
      assertHeadingKept("A paragraph of prose.\n\n## Assumptions", "text");
   }

   @Test
   void aPageBreakKeepsConsecutiveHeadingsWithTheFollowingText() {
      assertHeadingKept(SPACER + "## Insights\n\n## Assumptions", "text");
      // spacer, three headings and a line of text are about 90pt
      assertHeadingKept(SPACER + "## Insights\n\n## First\n\n## Second", "text");
   }

   @Test
   void aHeadingRunTooTallToMoveKeepsThePlainLineBreak() {
      String headings = "## Heading\n\n".repeat(12);
      String md = headings + "text";
      float runBottom = height(headings);
      assertTrue(runBottom > 144, "the run is taller than the bound: " + runBottom);

      for(float bufh = runBottom; bufh < height(md); bufh++) {
         float kept = bufh - adjustment(md, 0, bufh);
         assertTrue(kept >= runBottom, "bufh=" + bufh + " kept only " + kept);
      }
   }

   @Test
   void aContinuationPageStartingAtAHeadingPrintsItWithItsText() {
      String intro = "First paragraph.";
      String md = intro + "\n\n## Assumptions\n\ntext\n\nmore text";
      float headingTop = height(intro) + 6;
      float textBottom = height(intro + "\n\n## Assumptions\n\ntext");

      for(float bufh = textBottom - headingTop; bufh <= height(md) - headingTop; bufh++) {
         float kept = bufh - adjustment(md, headingTop, bufh);
         assertTrue(headingTop + kept >= textBottom, "bufh=" + bufh + " kept only " + kept);
      }

      // paginate with short pages: every page prints something
      for(float page = 45; page < height(md); page++) {
         for(float starty = 0; starty < height(md); ) {
            float kept = page - adjustment(md, starty, page);
            assertTrue(kept > 0, "page=" + page + " stalls at " + starty);
            starty += kept;
         }
      }
   }

   @Test
   void headingOnlyAndHeadingLessTextBreakAtTheLineOnly() {
      float headingHeight = height("## Alone");

      for(float bufh = 1; bufh < headingHeight; bufh++) {
         assertEquals(bufh, adjustment("## Alone", 0, bufh), "bufh=" + bufh);
      }

      String prose = "one\n\ntwo";
      float first = height("one");

      for(float bufh = first; bufh <= first + 6; bufh++) {
         assertEquals(0, adjustment(prose, 0, bufh), "bufh=" + bufh);
      }
   }

   /** Bug #85679: Han text has no spaces, so it has to wrap between its characters. */
   @Test
   void hanTextWrapsInsideTheWidth() {
      String text = "华东地区销售额同比增长12.5%，达到$2,345.67万元（占比38%），高于《年度计划》的预期。" +
         "“重点”品类：Q3家具下降-5.2%！建议关注库存、价格；复核2024-01的数据？";
      int lineHeight = presenter.getPreferredSize("x", 500).height;

      for(int width = 100; width <= 500; width += 7) {
         List<String> lines = paintedLines(text, width);
         String message = "width=" + width + " " + lines;
         assertEquals(text, String.join("", lines), message);
         assertInsideWidth(text, width);
         assertEquals(lines.size() * lineHeight, presenter.getPreferredSize(text, width).height,
                      message);

         for(String line : lines) {
            assertFalse("，。、）》”！？：；%".contains(line.substring(0, 1)), message);
            assertFalse("（《“$-".contains(line.substring(line.length() - 1)), message);
         }

         for(String token : new String[] { "12.5%", "$2,345.67", "38%", "Q3", "-5.2%", "2024-01" }) {
            assertTrue(lines.stream().anyMatch(line -> line.contains(token)), token + " " + message);
         }
      }
   }

   @Test
   void anIconSharesItsLineWithTheHanTextAfterIt() {
      String text = "华东地区销售额同比增长高于预期".repeat(4);
      List<String> lines = paintedLines("- \uD83D\uDCC8 " + text, 200);
      assertEquals("•", lines.get(0));
      assertTrue(lines.get(1).startsWith("\uD83D\uDCC8 华东"), lines.toString());
      assertEquals("\uD83D\uDCC8 " + text, String.join("", lines.subList(1, lines.size())));
   }

   @Test
   void punctuationAfterABoldLeadDoesNotStartALine() {
      String md = "**华东地区销售额同比增长**，高于**年度计划**：表现良好";

      for(int width = 60; width <= 300; width++) {
         for(String line : paintedLines(md, width)) {
            assertFalse("，：".contains(line.strip().substring(0, 1)), "width=" + width + " " + line);
         }
      }
   }

   @Test
   void wordsThatFitOnALineBreakOnlyAtSpaces() {
      String text = "Year-over-year growth (2024-01/2024-12) was 12.5% for price_band/category, e.g. café-bar";
      List<String> words = List.of(text.split(" "));

      for(int width = 160; width <= 500; width += 5) {
         for(String line : paintedLines(text, width)) {
            assertTrue(words.containsAll(List.of(line.split(" "))), "width=" + width + " " + line);
         }
      }
   }

   @Test
   void aWordWiderThanTheLineIsSplitBetweenWholeCharacters() {
      String url = "https://example.com/reports/2024/quarterly-sales-by-region?category=all";
      String thai = "ภาษาไทยไม่มีช่องว่างระหว่างคำ";
      // a family joined by ZWJ, a thumb with a skin tone, and e with a combining accent
      String clusters = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\uD83D\uDC4D\uD83C\uDFFDe\u0301"
         .repeat(30);
      // some emoji fonts measure emoji as zero width, so they never need a split; these clusters
      // (a ZWJ sequence with a skin tone, and a surrogate pair with an accent) keep a width
      String marked = "\u00A9\uD83C\uDFFD\u200D\u00A9\uD835\uDC00\u0301".repeat(30);

      for(String text : new String[] { url, thai, clusters, marked }) {
         assertInsideWidth(text, 100);
         assertInsideWidth("- " + text, 100);

         BreakIterator characters = BreakIterator.getCharacterInstance(Locale.ROOT);
         characters.setText(text);

         // narrower than one character, or than the bullet indent
         for(int width : new int[] { 1, 10, 100 }) {
            List<String> lines = paintedLines(text, width);
            assertEquals(text, String.join("", lines), "width=" + width);
            assertTrue(lines.size() > 1, "width=" + width);
            int end = 0;

            for(String line : lines) {
               end += line.length();
               assertTrue(characters.isBoundary(end), "width=" + width + " splits after " + line);
            }

            assertEquals("•" + text, String.join("", paintedLines("- " + text, width)));
         }
      }

      // the parts between the URL's own break positions fit, so no part is cut
      for(int width = 200; width <= 300; width += 5) {
         List<String> lines = paintedLines(url, width);

         for(String line : lines.subList(0, lines.size() - 1)) {
            assertTrue(line.matches(".*[-/.:?]"), "width=" + width + " cut inside a part: " + line);
         }
      }
   }

   /** The text painted at each y, top to bottom; a device without Graphics2D is given the strings. */
   private List<String> paintedLines(String md, int width) {
      Graphics g = mock(Graphics.class);
      presenter.paint(g, md, 0, 0, width, presenter.getPreferredSize(md, width).height);
      List<String> lines = new ArrayList<>();
      int y = -1;

      for(Invocation call : calls(g, "drawString")) {
         String text = call.getArgument(0);
         int baseline = call.getArgument(2);

         if(baseline == y && !lines.get(lines.size() - 1).equals("•")) {
            lines.set(lines.size() - 1, lines.get(lines.size() - 1) + text);
         }
         else {
            lines.add(text);
         }

         y = baseline;
      }

      return lines;
   }

   private void assertInsideWidth(String md, int width) {
      Graphics2D g = mock(Graphics2D.class);
      int x = 20;
      presenter.paint(g, md, x, 0, width, presenter.getPreferredSize(md, width).height);
      List<Invocation> calls = calls(g, "drawGlyphVector");
      assertFalse(calls.isEmpty());

      for(Invocation call : calls) {
         GlyphVector gv = call.getArgument(0);
         float right = (float) call.getArgument(1) +
            (float) gv.getGlyphPosition(gv.getNumGlyphs()).getX();
         assertTrue(right <= x + width + 0.1, "width=" + width + " right edge at " + (right - x));
      }
   }

   private static List<Invocation> calls(Graphics g, String method) {
      return mockingDetails(g).getInvocations().stream()
         .filter(c -> c.getMethod().getName().equals(method))
         .toList();
   }

   /** Sweeps every page break: no page piece may end between a heading and its first line. */
   private void assertHeadingKept(String upToHeading, String following) {
      String md = upToHeading + "\n\n" + following;
      float headingBottom = height(upToHeading);
      // a one-word paragraph is as tall as the first line of the following text
      float firstLineBottom = height(upToHeading + "\n\nx");

      for(float bufh = 1; bufh < height(md); bufh++) {
         float kept = bufh - adjustment(md, 0, bufh);
         assertFalse(kept >= headingBottom && kept < firstLineBottom,
                     md + " bufh=" + bufh + " leaves a heading at the page bottom, kept=" + kept);
      }
   }

   private float height(String md) {
      return presenter.getPreferredSize(md, 500).height;
   }

   private float adjustment(String md, float starty, float bufh) {
      return presenter.getHeightAdjustment(md, null, presenter.getPreferredSize(md, 500),
                                           starty, 500, bufh);
   }

   private static final String SPACER = "\u00a0\n\n";
}
