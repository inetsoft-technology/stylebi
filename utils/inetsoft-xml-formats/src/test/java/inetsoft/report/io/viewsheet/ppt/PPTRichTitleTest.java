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
package inetsoft.report.io.viewsheet.ppt;

import inetsoft.graph.aesthetic.GLine;
import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.aesthetic.GTexture;
import inetsoft.report.StyleFont;
import inetsoft.report.internal.Common;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.apache.poi.sl.usermodel.PaintStyle.SolidPaint;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.sl.usermodel.TextParagraph.TextAlign;
import org.apache.poi.sl.usermodel.TextShape.TextAutofit;
import org.apache.poi.sl.usermodel.VerticalAlignment;
import org.apache.poi.xslf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.openxmlformats.schemas.drawingml.x2006.main.CTRegularTextRun;
import org.openxmlformats.schemas.presentationml.x2006.main.CTGroupShape;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.List;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A resolved title becomes one group of native shapes and editable text boxes, at 0.75 points to
 * the pixel. The titles are laid out by hand, so no position depends on the machine's fonts.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PPTRichTitleTest {
   private XMLSlideShow show;
   private XSLFSlide slide;

   @BeforeEach
   void setUp() {
      show = new XMLSlideShow();
      slide = show.createSlide();
   }

   @AfterEach
   void tearDown() throws Exception {
      show.close();
   }

   // text stretches

   @Test
   void neighbouringTextRunsShareABoxAndASymbolSplitsThem() {
      Font small = new StyleFont("Arial", Font.BOLD | StyleFont.UNDERLINE, 12);
      Font large = new StyleFont("Georgia", Font.ITALIC | StyleFont.STRIKETHROUGH, 28);
      ResolvedCell cell = cell(0, 0, 300, 40, line(5, 2,
         new ResolvedRun("Sales ", small, Color.RED, 0, 16, 40, 14, 11),
         new ResolvedRun("$42K", large, Color.BLUE, 40, 0, 70, 34, 27),
         ResolvedRun.symbol(SymbolShape.UP, small, Color.GREEN, 114, 17, 10),
         new ResolvedRun("up", small, Color.BLACK, 128, 16, 14, 14, 11)));

      XSLFGroupShape group = title(300, 40, cell);
      List<XSLFTextBox> boxes = boxes(group);

      assertEquals(List.of("Sales $42K", "up"), texts(boxes));
      List<XSLFTextRun> runs = runs(boxes.get(0));
      assertEquals(2, runs.size());
      assertRun(runs.get(0), "Sales ", "Arial", 9, Color.RED);
      assertRun(runs.get(1), "$42K", "Georgia", 21, Color.BLUE);
      assertTrue(runs.get(0).isBold() && runs.get(0).isUnderlined());
      assertFalse(runs.get(0).isItalic() || runs.get(0).isStrikethrough());
      assertTrue(runs.get(1).isItalic() && runs.get(1).isStrikethrough());
      assertFalse(runs.get(1).isBold() || runs.get(1).isUnderlined());
      // the tallest run sets the line's top
      assertTextBox(5, 110, 29, 7, large, boxes.get(0));
      assertTextBox(133, 14, 29, 3, small, boxes.get(1));
      assertEquals(1, freeforms(group).size(), "the symbol");
   }

   @Test
   void aTextBoxNeverWrapsShrinksOrInsetsItsLine() {
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 20, line(0, 0, text("Revenue", 0, 60))));
      XSLFTextBox box = boxes(group).get(0);

      assertFalse(box.getWordWrap());
      assertEquals(TextAutofit.NONE, box.getTextAutofit());
      assertEquals(VerticalAlignment.TOP, box.getVerticalAlignment());
      assertEquals(0, box.getTopInset());
      assertEquals(0, box.getLeftInset());
      assertEquals(0, box.getBottomInset());
      assertEquals(0, box.getRightInset());
      assertEquals(1, box.getTextParagraphs().size());
   }

   @Test
   void aGapBetweenRunsIsSpacingAfterTheLastCharacter() {
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 20, line(
         0, 0, text("Net", 0, 20), text("sales", 24, 30), text("now", 54, 20))));
      List<XSLFTextRun> runs = runs(boxes(group).get(0));

      assertEquals(List.of("Ne", "t", "sales", "now"),
                   runs.stream().map(XSLFTextRun::getRawText).toList());
      assertEquals(List.of(0.0, 3.0, 0.0, 0.0),
                   runs.stream().map(XSLFTextRun::getCharacterSpacing).toList());
      assertEquals("Netsalesnow", boxes(group).get(0).getText());
   }

   @Test
   void anAccentStaysWithItsLetterWhenAGapFollows() {
      String text = "cafe" + (char) 0x301;
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 20, line(
         0, 0, text(text, 0, 24), text("x", 30, 8))));

      assertEquals(List.of("caf", "e" + (char) 0x301, "x"),
                   runs(boxes(group).get(0)).stream().map(XSLFTextRun::getRawText).toList());
   }

   @Test
   void runsOnDifferentBaselinesAreApart() {
      Font font = new Font("Arial", Font.PLAIN, 12);
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 40, line(
         0, 0, text("a", 0, 8), new ResolvedRun("b", font, Color.BLACK, 8, 1, 8, 14, 11),
         new ResolvedRun("c", font, Color.BLACK, 16, 5, 8, 14, 11))));

      assertEquals(List.of("ab", "c"), texts(boxes(group)));
   }

   @Test
   void eachLineHasItsOwnBox() {
      XSLFGroupShape group = title(300, 60, 4, cell(10, 6, 200, 40,
         line(0, 0, text("First", 0, 40)), line(3, 16, text("second", 0, 40))));
      List<XSLFTextBox> boxes = boxes(group);

      assertEquals(List.of("First", "second"), texts(boxes));
      assertTextBox(10, 40, 21, 3, FONT, boxes.get(0));
      assertTextBox(13, 40, 37, 3, FONT, boxes.get(1));
   }

   @ParameterizedTest
   @ValueSource(strings = { "Sales", HEBREW })
   void aRightToLeftRunIsABoxOfItsOwn(String beside) {
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 20, line(
         0, 0, text(beside, 0, 40), text(HEBREW + "!", 44, 40), text("2026", 90, 30))));
      List<XSLFTextBox> boxes = boxes(group);

      assertEquals(List.of(beside, HEBREW + "!", "2026"), texts(boxes));
      assertTextBox(44, 40, 11, 3, FONT, boxes.get(1));
      assertEquals(1, runs(boxes.get(1)).size(), "no gap spacing splits it");
      assertEquals(0, runs(boxes.get(1)).get(0).getCharacterSpacing());
      assertTrue(isRtl(boxes.get(1)), "its mark goes at the left, as the title draws it");
      assertEquals(TextAlign.LEFT, boxes.get(1).getTextParagraphs().get(0).getTextAlign());
      assertFalse(isRtl(boxes.get(2)));
   }

   @ParameterizedTest
   @MethodSource("mixedDirections")
   void eachDirectionIsARunInItsLanguage(String text, boolean rtl, List<String> expected) {
      XSLFTextBox box = boxes(title(300, 40, cell(0, 0, 300, 20, line(
         0, 0, text(text, 0, 200))))).get(0);

      assertEquals(expected, languages(box));
      assertEquals(text, box.getText(), "in reading order, with nothing added");
      assertEquals(rtl, isRtl(box));
   }

   static Stream<Arguments> mixedDirections() {
      return Stream.of(
         Arguments.of(HEBREW + " 12 Rev", true, List.of("he-IL:" + HEBREW + " 12 ", "en-US:Rev")),
         Arguments.of("(" + HEBREW + ") 42%", true, List.of("he-IL:(" + HEBREW + ") 42%")),
         Arguments.of("Rev " + HEBREW + " 12", false,
                      List.of("en-US:Rev ", "he-IL:" + HEBREW + " 12")),
         Arguments.of("Q3 (12%) " + HEBREW, false,
                      List.of("en-US:Q3 (12%) ", "he-IL:" + HEBREW)),
         Arguments.of("(Rev " + HEBREW + ")", false,
                      List.of("en-US:(Rev ", "he-IL:" + HEBREW, "en-US:)")),
         Arguments.of(HEBREW + " (Rev 12) " + HEBREW, true,
                      List.of("he-IL:" + HEBREW + " (", "en-US:Rev 12", "he-IL:) " + HEBREW)),
         Arguments.of(HEBREW + " $4.2M", true, List.of("he-IL:" + HEBREW + " ", "en-US:$4.2M")),
         Arguments.of(HEBREW + " -$1,200 " + HEBREW, true,
                      List.of("he-IL:" + HEBREW + " -", "en-US:$1,200", "he-IL: " + HEBREW)),
         Arguments.of(HEBREW + " 12/22/2026", true, List.of("he-IL:" + HEBREW + " 12/22/2026")),
         Arguments.of(ARABIC + " 12 Rev", true, List.of("ar-SA:" + ARABIC + " 12 ", "en-US:Rev")),
         Arguments.of("Rev " + ARABIC + " 12", false,
                      List.of("en-US:Rev ", "ar-SA:" + ARABIC + " 12")),
         Arguments.of("42% (12)", false, List.of("en-US:42% (12)")),
         Arguments.of("Revenue (12%)", false, List.of("en-US:Revenue (12%)")));
   }

   @Test
   void badgesKeysAndFootnotesSplitDirectionsToo() {
      String text = HEBREW + " 12 Rev";
      List<String> expected = List.of("he-IL:" + HEBREW + " 12 ", "en-US:Rev");
      ResolvedBadge badge = new ResolvedBadge(Color.ORANGE, 9, 6, 2, 14, null);
      ResolvedKeyEntry entry = new ResolvedKeyEntry(text, 0, 0, 0, 0, 0, null);
      XSLFGroupShape group = title(600, 40, cell(0, 0, 600, 30, line(
         0, 0, ResolvedRun.badge(text, FONT, Color.BLACK, 0, 0, 100, 18, 11, badge))),
         cell(200, 0, 300, 30, line(0, 0, key(List.of(entry), null, 0, 0))));

      assertEquals(expected, languages(autoShapes(group).stream()
         .filter(s -> !s.getText().isEmpty()).findFirst().orElseThrow()));
      assertEquals(expected, languages(boxes(group).get(0)));

      XSLFGroupShape note = PPTRichTitle.footnote(
         slide, new ResolvedFootnote(List.of(new ResolvedFootnote.Line(List.of(
            new ResolvedFootnote.Run(text, FONT, Color.GRAY, 0)))), 15, 11.25f, 400, text),
         new Rectangle2D.Double(X, Y, 300, 33.75), text);
      assertEquals(expected, languages(boxes(note).get(0)));
   }

   @Test
   void mixedTextIsCutAsItIsShown() {
      // shown as "Rev 12 " and then the Hebrew
      String text = HEBREW + " 12 Rev";
      int width = (int) Math.ceil(Common.stringWidth(text, FONT));
      int rev = (int) Math.ceil(Common.stringWidth("Rev", FONT)) + 1;

      XSLFTextBox left = boxes(title(300, 40, cell(0, 0, rev, 20, line(
         0, 0, text(text, 0, width))))).get(0);
      assertEquals("Rev", left.getText().strip());
      assertTrue(isRtl(left), "it still belongs to a right-to-left text");

      XSLFTextBox right = boxes(title(300, 40, cell(50, 0, 200, 20, line(
         -rev, 0, text(text, 0, width))))).get(0);
      assertEquals(HEBREW + " 12", right.getText().strip());
   }

   @ParameterizedTest
   @MethodSource("cutDirections")
   void aCutKeepsTheDirectionsOfTheWholeText(String text, String shown, List<String> expected) {
      int width = (int) Math.ceil(Common.stringWidth(text, FONT));
      int room = (int) Math.ceil(Common.stringWidth(shown, FONT)) + 1;

      assertEquals(expected, languages(boxes(title(300, 40, cell(0, 0, room, 20, line(
         0, 0, text(text, 0, width))))).get(0)));
   }

   static Stream<Arguments> cutDirections() {
      return Stream.of(
         // a bracket or a hyphen at the cut stays on the side it was
         Arguments.of("2026 Rev: " + HEBREW + " (12)", "2026 Rev: (",
                      List.of("en-US:2026 Rev: ", "he-IL:)")),
         Arguments.of(HEBREW + " Q3-2026", "Q3-", List.of("en-US:Q3-")),
         Arguments.of(HEBREW + " $4.2M", "$4", List.of("en-US:$4")));
   }

   @Test
   void aLineTakesTheAlignmentItsPlaceShows() {
      assertEquals(TextAlign.CENTER, align(line(70, 0, text("mid", 0, 60))));
      assertEquals(TextAlign.CENTER, align(line(70, 0, text("mid", 0, 61))));
      assertEquals(TextAlign.RIGHT, align(line(140, 0, text("end", 0, 60))));
      assertEquals(TextAlign.RIGHT, align(line(139, 0, text("end", 0, 60))));
      assertEquals(TextAlign.LEFT, align(line(0, 0, text("start", 0, 60))));
      assertEquals(TextAlign.LEFT, align(line(60, 0, text("off", 0, 60))));
      assertEquals(TextAlign.LEFT, align(line(0, 0, text("full", 0, 200))));
      // a symbol before the text holds it in place
      assertEquals(TextAlign.LEFT, align(line(
         130, 0, ResolvedRun.symbol(SymbolShape.UP, FONT, Color.RED, 0, 0, 10),
         text("end", 10, 60))));
   }

   @Test
   void aBoxedLineIsAlignedByItsBox() {
      ResolvedCell cell = cell(0, 0, 200, 30, line(20, 5, text("mid", 0, 60)));
      cell.setBackgroundColor(Color.PINK);
      cell.setBox(0, 0, 100, 30);

      assertEquals(TextAlign.CENTER, boxes(title(300, 40, cell)).get(0).getTextParagraphs()
         .get(0).getTextAlign());
   }

   @Test
   void everyScriptNamesTheRunsFont() {
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 20, line(
         0, 0, text(CJK + " Sales", 0, 80))));
      String xml = boxes(group).get(0).getXmlObject().toString();

      for(String tag : new String[] { "latin", "ea", "cs" }) {
         assertTrue(xml.contains(":" + tag + " typeface=\"Arial\""), tag + " in " + xml);
      }
   }

   // run kinds and boxes

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aBadgeIsAPillWithItsOwnText(boolean dark) {
      Color fill = Tone.GOOD.fill(dark);
      Color ink = Tone.GOOD.ink(dark);
      ResolvedBadge badge = new ResolvedBadge(fill, 9, 20, 2, 14,
         ResolvedRun.symbol(SymbolShape.UP, FONT, ink, 6, 4, 10));
      XSLFGroupShape group = title(300, 40, cell(10, 5, 200, 20, line(
         0, 0, text("Net", 0, 24),
         ResolvedRun.badge("+12%", FONT, ink, 30, 1, 60, 18, 11, badge), text("now", 96, 24))));

      List<XSLFAutoShape> pills = autoShapes(group);
      assertEquals(1, pills.size());
      XSLFAutoShape pill = pills.get(0);
      assertBox(40, 6, 60, 18, pill.getAnchor());
      assertEquals(ShapeType.ROUND_RECT, pill.getShapeType());
      assertTrue(pill.getXmlObject().toString().contains("val 50000"), "round ends");
      assertEquals(fill, pill.getFillColor());
      assertNull(pill.getLineColor());
      assertEquals("+12%", pill.getText());
      assertRun(runs(pill).get(0), "+12%", "Arial", 9, ink);
      assertFalse(pill.getWordWrap());
      assertEquals(TextAutofit.NONE, pill.getTextAutofit());
      // a preset's text area starts inside its round corner
      double corner = 9 * (1 - Math.sqrt(0.5));
      assertEquals((20 - corner) * 0.75, pill.getLeftInset(), 0.01);
      assertEquals((13 - rise(FONT) - corner) * 0.75, pill.getTopInset(), 0.01);
      assertEquals(List.of("Net", "now"), texts(boxes(group)), "the badge splits the text");
      assertEquals(ink, freeforms(group).get(0).getFillColor());
      List<XSLFShape> shapes = group.getShapes();
      assertTrue(shapes.indexOf(pill) < shapes.indexOf(freeforms(group).get(0)),
                 "the symbol is over the pill");
   }

   @Test
   void aBadgeWithoutAFillIsATextBox() {
      ResolvedBadge badge = new ResolvedBadge(null, 9, 6, 2, 14, null);
      XSLFGroupShape group = title(300, 40, cell(0, 0, 200, 20, line(
         0, 0, ResolvedRun.badge("+12%", FONT, Color.RED, 0, 0, 60, 18, 11, badge))));

      assertEquals(0, autoShapes(group).size());
      assertEquals(List.of("+12%"), texts(boxes(group)));
      assertEquals(X + 4.5, boxes(group).get(0).getAnchor().getX(), 0.01);
      assertEquals(Y + (13 - rise(FONT)) * 0.75, boxes(group).get(0).getAnchor().getY(), 0.01);
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aSymbolIsAShapeInItsBoxAndColor(boolean dark) {
      Color ink = Tone.BAD.ink(dark);
      XSLFGroupShape group = title(300, 40, cell(10, 5, 200, 20, line(
         4, 2, ResolvedRun.symbol(SymbolShape.DOT, FONT, ink, 0, 0, 20))));

      XSLFFreeformShape dot = freeforms(group).get(0);
      // the dot is 8 of the 10 units
      assertBox(16, 9, 16, 16, dot.getAnchor());
      assertEquals(ink, dot.getFillColor());
      assertNull(dot.getLineColor());
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aProgressRunIsATrackAndAFill(boolean dark) {
      Color track = Tone.MUTED.fill(dark);
      Color fill = ProgressRun.defaultFill(dark);
      XSLFGroupShape group = title(300, 40, cell(0, 0, 200, 20, line(
         0, 0, text("72%", 0, 24),
         ResolvedRun.progress(FONT, fill, 30, 5, 100, 6, track, 72), text("left", 136, 24))));

      List<XSLFAutoShape> bars = autoShapes(group);
      assertEquals(2, bars.size());
      assertBox(30, 5, 100, 6, bars.get(0).getAnchor());
      assertEquals(track, bars.get(0).getFillColor());
      assertBox(30, 5, 72, 6, bars.get(1).getAnchor());
      assertEquals(fill, bars.get(1).getFillColor());
      assertEquals(List.of("72%", "left"), texts(boxes(group)));
   }

   @Test
   void aShortFillStaysInTheTracksRoundEnd() {
      XSLFGroupShape group = title(300, 40, cell(0, 0, 200, 20, line(
         0, 0, ResolvedRun.progress(FONT, Color.RED, 0, 0, 100, 10, Color.GRAY, 2))));

      Rectangle2D fill = freeforms(group).get(0).getAnchor();
      assertTrue(fill.getHeight() < 10 * 0.75 - 0.5, "cut by the round end: " + fill);
   }

   @ParameterizedTest
   @ValueSource(ints = { 0, 6 })
   void aCellBoxIsAnEditableRectangleUnderItsText(int radius) {
      ResolvedCell cell = cell(10, 5, 200, 30, line(8, 6, text("Boxed", 0, 60)));
      cell.setBackgroundColor(new Color(0x313034));
      cell.setRadius(radius);
      cell.setBox(0, 0, 90, 28);
      XSLFGroupShape group = title(300, 40, cell);

      XSLFAutoShape box = autoShapes(group).get(0);
      assertBox(10, 5, 90, 28, box.getAnchor());
      assertEquals(new Color(0x313034), box.getFillColor());
      assertEquals(radius == 0 ? ShapeType.RECT : ShapeType.ROUND_RECT, box.getShapeType());

      if(radius > 0) {
         // 6 of the 28 px side
         assertTrue(box.getXmlObject().toString().contains("val 21429"),
                    box.getXmlObject().toString());
      }

      assertSame(box, group.getShapes().get(0));
      assertEquals(List.of("Boxed"), texts(boxes(group)));
   }

   @Test
   void aKeyIsSwatchesAndALabelBoxEach() {
      Swatch line = new Swatch((g, h) -> {
         Point2D start = new Point2D.Double(0, h / 2.0);
         Point2D end = new Point2D.Double(h, h / 2.0);
         GLine.paint(g, start, end, Color.RED, Color.RED,
                     GLine.getShape(start, end, 2, 2, null, null));
      });
      Swatch point = new Swatch((g, h) -> {
         g.setColor(Color.BLUE);
         GShape.FILLED_TRIANGLE.paint(g, 0, 0, h, h);
      });
      XSLFGroupShape group = title(400, 60, cell(0, 0, 400, 50, line(0, 0, key(
         List.of(new ResolvedKeyEntry("East", 14, 0, 2, 10, 10, line),
                 new ResolvedKeyEntry("West", 80, 66, 18, 10, 10, 16, point)),
         "+3 more", 140, 16))));

      assertEquals(List.of("East", "West", "+3 more"), texts(boxes(group)));
      assertEquals(X + 14 * 0.75, boxes(group).get(0).getAnchor().getX(), 0.01);
      double top = Y + (11 - rise(FONT)) * 0.75;
      assertEquals(top, boxes(group).get(0).getAnchor().getY(), 0.01);
      assertEquals(X + 80 * 0.75, boxes(group).get(1).getAnchor().getX(), 0.01);
      assertEquals(top + 12, boxes(group).get(1).getAnchor().getY(), 0.01);
      assertEquals(X + 105, boxes(group).get(2).getAnchor().getX(), 0.01);
      assertEquals(top + 12, boxes(group).get(2).getAnchor().getY(), 0.01);

      List<XSLFFreeformShape> swatches = freeforms(group);
      assertEquals(Color.RED, swatches.get(0).getFillColor(), "a line's paint is a gradient");
      assertEquals(Color.BLUE, swatches.get(1).getFillColor());
      assertTrue(pixels(66, 18, 10, 10).contains(swatches.get(1).getAnchor().getCenterX(),
                                                 swatches.get(1).getAnchor().getCenterY()));
   }

   @Test
   void aKeyLineSettledInItsRoomIsDrawnThere() {
      Swatch point = new Swatch((g, h) -> {
         g.setColor(Color.BLUE);
         GShape.FILLED_TRIANGLE.paint(g, 0, 0, h, h);
      });
      XSLFGroupShape group = title(400, 60, cell(0, 0, 400, 50, line(0, 0, key(
         List.of(new ResolvedKeyEntry("East", 14, 0, 10, 10, 10, 8, point)), null, 0, 0))));

      assertEquals(List.of("East"), texts(boxes(group)));
      // the baseline is 11 below the line's top
      assertEquals(Y + (8 + 11 - rise(FONT)) * 0.75, boxes(group).get(0).getAnchor().getY(), 0.01);
      Rectangle2D swatch = freeforms(group).get(0).getAnchor();
      assertTrue(pixels(0, 10, 10, 10).contains(swatch.getCenterX(), swatch.getCenterY()));
   }

   @Test
   void aTexturedSwatchKeepsItsLinesInsideItsBox() {
      Swatch swatch = new Swatch((g, h) -> {
         g.setColor(Color.BLUE);
         GTexture.PATTERN_1.paintSwatch(g, new Rectangle2D.Double(0, 0, h, h));
      });
      XSLFGroupShape group = title(400, 60, cell(0, 0, 400, 50, line(0, 0, key(
         List.of(new ResolvedKeyEntry("East", 20, 0, 2, 14, 14, swatch)), null, 0, 0))));

      assertTrue(freeforms(group).size() > 1, "a ground and its lines");
      assertTrue(freeforms(group).stream().anyMatch(s -> Color.BLUE.equals(s.getFillColor())));
      assertInside(pixels(0, 2, 14, 14), group.getShapes().stream()
         .filter(s -> s instanceof XSLFFreeformShape).toList());
   }

   @Test
   void anImageSwatchIsAPictureInItsBox() throws Exception {
      BufferedImage img = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
      Graphics2D ig = img.createGraphics();
      ig.setColor(Color.RED);
      ig.fillRect(0, 0, 20, 10);
      ig.setColor(Color.BLUE);
      ig.fillRect(0, 10, 20, 10);
      ig.dispose();
      Swatch swatch = new Swatch((g, h) ->
         g.drawImage(img, new AffineTransform(h / 20.0, 0, 0, -h / 20.0, 0, h), null));
      XSLFGroupShape group = title(400, 60, cell(0, 0, 400, 50, line(0, 0, key(
         List.of(new ResolvedKeyEntry("East", 20, 0, 2, 16, 16, swatch)), null, 0, 0))));

      XSLFPictureShape picture = (XSLFPictureShape) group.getShapes().stream()
         .filter(s -> s instanceof XSLFPictureShape).findFirst().orElseThrow();
      assertBox(0, 2, 16, 16, picture.getAnchor());
      BufferedImage drawn = ImageIO.read(
         new ByteArrayInputStream(picture.getPictureData().getData()));
      assertEquals(Color.RED.getRGB(), drawn.getRGB(drawn.getWidth() / 2, 4), "upright");
      assertEquals(Color.BLUE.getRGB(),
                   drawn.getRGB(drawn.getWidth() / 2, drawn.getHeight() - 4));
   }

   // clipping

   @Test
   void shapesThatCrossTheCellAreCut() {
      ResolvedBadge badge = new ResolvedBadge(Color.ORANGE, 9, 6, 2, 14, null);
      ResolvedCell cell = cell(10, 0, 80, 20, line(
         0, 0, ResolvedRun.symbol(SymbolShape.DOT, FONT, Color.RED, -5, 0, 10),
         ResolvedRun.badge("overflow", FONT, Color.BLACK, 40, 1, 60, 18, 11, badge),
         ResolvedRun.progress(FONT, Color.RED, 90, 5, 40, 6, Color.GRAY, 20)));
      cell.setBackgroundColor(Color.PINK);
      cell.setBox(0, 0, 80, 26);
      XSLFGroupShape group = title(300, 40, cell);

      assertEquals(0, autoShapes(group).size(), "a cut shape is a freeform");
      assertEquals(3, freeforms(group).size(), "the bar outside is not drawn");
      assertInside(pixels(10, 0, 80, 20), group.getShapes());
      assertBox(50, 1, 40, 18, freeforms(group).get(2).getAnchor());
   }

   @Test
   void textThatCrossesTheCellIsCutAtACharacter() {
      String text = "A long label that runs on";
      double width = Common.stringWidth(text, FONT);
      int room = (int) (width / 2);
      XSLFGroupShape group = title(600, 40, cell(0, 0, room, 20, line(
         0, 0, text(text, 0, (int) Math.ceil(width)), text("gone", 300, 30))));

      assertEquals(1, boxes(group).size());
      String shown = boxes(group).get(0).getText();
      assertTrue(text.startsWith(shown) && shown.length() < text.length(), shown);
      assertTrue(Common.stringWidth(shown, FONT) <= room);
      assertTrue(Common.stringWidth(text.substring(0, shown.length() + 1), FONT) > room,
                 "no more is dropped than has to be");
      assertTrue(boxes(group).get(0).getAnchor().getMaxX() <= X + room * 0.75 + 0.01);
   }

   @Test
   void textThatStartsBeforeTheCellKeepsItsEnd() {
      String text = "A long label that runs on";
      int width = (int) Math.ceil(Common.stringWidth(text, FONT));
      XSLFGroupShape group = title(600, 40, cell(50, 0, 300, 20, line(
         -20, 0, text(text, 0, width))));

      String shown = boxes(group).get(0).getText();
      assertTrue(text.endsWith(shown) && shown.length() < text.length(), shown);
      assertEquals(X + (30 + width) * 0.75, boxes(group).get(0).getAnchor().getMaxX(), 0.01);
      assertTrue(boxes(group).get(0).getAnchor().getX() >= X + 50 * 0.75 - 0.01);
   }

   @Test
   void rightToLeftTextIsCutWhereItEndsOnTheRight() {
      String text = HEBREW + " " + HEBREW + " " + HEBREW;
      double width = Common.stringWidth(text, FONT);
      XSLFGroupShape group = title(600, 40, cell(0, 0, (int) (width / 2), 20, line(
         0, 0, text(text, 0, (int) Math.ceil(width)))));

      String shown = boxes(group).get(0).getText();
      // its first character is at the right
      assertTrue(text.endsWith(shown) && shown.length() < text.length(), shown);
   }

   @Test
   void aLineIsKeptOnlyWithItsBaselineInTheCellAndTheLane() {
      // baselines at 11, 27 and 43
      ResolvedLine[] lines = { line(0, 0, text("one", 0, 30)), line(0, 16, text("two", 0, 30)),
                               line(0, 32, text("three", 0, 30)) };

      assertEquals(List.of("one", "two"), texts(boxes(title(300, 60, cell(0, 0, 200, 28, lines)))));
      assertEquals(List.of("one"), texts(boxes(title(300, 26, cell(0, 0, 200, 60, lines)))),
                   "the lane cuts as well");
   }

   // text and alternative text

   @Test
   void theSentenceIsTheGroupsDescriptionOnly() {
      XSLFGroupShape group = PPTRichTitle.title(
         slide, rich(300, 40, 0, cell(0, 0, 300, 20, line(0, 0, text("Revenue", 0, 60)))),
         new Rectangle2D.Double(X, Y, 225, 30), "Revenue <up> & \"steady\"");

      assertEquals("Revenue <up> & \"steady\"", descr(group));
      String children = group.getShapes().stream().map(s -> s.getXmlObject().toString())
         .reduce("", String::concat);
      assertFalse(children.contains("descr="), "nothing else is described: " + children);
      assertNull(descr(title(300, 40, cell(0, 0, 300, 20))), "no sentence, no description");
   }

   @Test
   void anyTextSurvivesTheFile() throws Exception {
      String control = String.valueOf((char) 1);
      String text = "a<b> & \"c\" " + CJK + " " + new String(Character.toChars(0x1F600)) + control;
      ResolvedBadge badge = new ResolvedBadge(Color.ORANGE, 9, 6, 2, 14, null);
      ResolvedCell cell = cell(0, 0, 900, 20, line(
         0, 0, text(control + text, 0, 300), text(control, 304, 4), text("z", 310, 10),
         ResolvedRun.badge("b" + control, FONT, Color.BLACK, 340, 0, 60, 18, 11, badge)));
      PPTRichTitle.title(slide, rich(900, 40, 0, cell), new Rectangle2D.Double(X, Y, 675, 30),
                         "alt" + control);

      try(XMLSlideShow read = reopen()) {
         XSLFGroupShape group = (XSLFGroupShape) read.getSlides().get(0).getShapes().get(0);
         assertEquals(List.of(text.replace(control, "") + "z"), texts(boxes(group)));
         assertEquals("b", autoShapes(group).get(0).getText());
         assertEquals("alt", descr(group));
      }
   }

   // the group

   @Test
   void theGroupsChildrenAreInSlidePoints() {
      XSLFGroupShape group = title(300, 40, cell(0, 0, 300, 20, line(0, 0, text("Revenue", 0, 60))));

      assertEquals(1, slide.getShapes().size());
      assertBox(0, 0, 300, 40, group.getAnchor());
      assertEquals(group.getAnchor(), group.getInteriorAnchor());
      assertTextBox(0, 60, 11, 3, FONT, boxes(group).get(0));
   }

   @Test
   void everyShapeOnASlideHasItsOwnId() throws Exception {
      for(int i = 0; i < 2; i++) {
         ResolvedCell cell = cell(0, 0, 300, 30, line(
            0, 0, text("Net", 0, 24), ResolvedRun.symbol(SymbolShape.UP, FONT, Color.RED, 30, 0, 10),
            ResolvedRun.progress(FONT, Color.RED, 50, 0, 40, 6, Color.GRAY, 20)));
         cell.setBackgroundColor(Color.PINK);
         cell.setBox(0, 0, 100, 28);
         PPTRichTitle.title(slide, rich(300, 40, 0, cell),
                            new Rectangle2D.Double(X, Y + 100 * i, 225, 30), "title " + i);
      }

      try(XMLSlideShow read = reopen()) {
         List<Integer> ids = new ArrayList<>();

         for(XSLFShape group : read.getSlides().get(0).getShapes()) {
            ids.add(group.getShapeId());
            ((XSLFGroupShape) group).getShapes().forEach(s -> ids.add(s.getShapeId()));
         }

         assertEquals(12, ids.size());
         assertEquals(ids.size(), new HashSet<>(ids).size(), "ids " + ids);
      }
   }

   @Test
   void aTitleThatFailsHalfwayLeavesNothing() throws Exception {
      ResolvedCell good = cell(0, 0, 100, 20, line(0, 0, text("Good", 0, 40)));
      good.setBackgroundColor(Color.PINK);
      good.setBox(0, 0, 100, 20);
      ResolvedCell bad = cell(100, 0, 100, 20, line(
         0, 0, new ResolvedRun("Bad", null, Color.BLACK, 0, 0, 40, 14, 11)));
      Rectangle2D bounds = new Rectangle2D.Double(X, Y, 225, 30);

      assertThrows(RuntimeException.class,
                   () -> PPTRichTitle.title(slide, rich(300, 40, 0, good, bad), bounds, "bad"));
      assertEquals(0, slide.getShapes().size());

      title(300, 40, good);

      try(XMLSlideShow read = reopen()) {
         assertEquals(1, read.getSlides().get(0).getShapes().size(), "the next title is written");
      }
   }

   // the footnote

   @Test
   void aFootnoteIsABoxPerLine() {
      Font star = new Font("Arial", Font.BOLD, 11);
      Font note = new Font("Arial", Font.PLAIN, 11);
      ResolvedFootnote footnote = new ResolvedFootnote(List.of(
         new ResolvedFootnote.Line(List.of(
            new ResolvedFootnote.Run("Revenue: ", star, Color.RED, 0),
            new ResolvedFootnote.Run("active customers", note, Color.GRAY, 50.5f))),
         new ResolvedFootnote.Line(List.of()),
         new ResolvedFootnote.Line(List.of(
            new ResolvedFootnote.Run(HEBREW, note, Color.GRAY, 0)))),
         15, 11.25f, 400, "Revenue: active customers");

      XSLFGroupShape group = PPTRichTitle.footnote(
         slide, footnote, new Rectangle2D.Double(X, Y, 300, 33.75), footnote.getText());
      List<XSLFTextBox> boxes = boxes(group);

      assertEquals("Revenue: active customers", descr(group));
      assertEquals(List.of("Revenue: active customers", HEBREW), texts(boxes));
      assertRun(runs(boxes.get(0)).get(0), "Revenue: ", "Arial", 8.25, Color.RED);
      assertRun(runs(boxes.get(0)).get(1), "active customers", "Arial", 8.25, Color.GRAY);
      Rectangle2D first = boxes.get(0).getAnchor();
      double top = Y + (11.25 - Math.max(rise(star), rise(note))) * 0.75;
      assertEquals(X, first.getX(), 0.01);
      assertEquals(top, first.getY(), 0.01);
      assertEquals(Y + 15 * 0.75, first.getMaxY(), 0.01);
      assertEquals(Y + (30 + 11.25 - rise(note)) * 0.75, boxes.get(1).getAnchor().getY(), 0.01);
      assertFalse(boxes.get(0).getWordWrap());
   }

   // the graphics

   @Test
   void aCopysTransformAndClipAreItsOwn() {
      XSLFGroupShape group = slide.createGroup();
      PPTRichTitle.ShapeGraphics g = new PPTRichTitle.ShapeGraphics(group);
      g.clipRect(0, 0, 100, 100);
      Graphics2D copy = (Graphics2D) g.create();
      copy.translate(50, 50);
      copy.scale(2, 2);
      copy.clipRect(0, 0, 10, 10);
      copy.dispose();

      assertTrue(g.getTransform().isIdentity());
      assertEquals(new Rectangle(0, 0, 100, 100), g.getClipBounds());
      assertEquals(new Rectangle(0, 0, 10, 10), copy.getClipBounds(), "in the copy's own space");
      copy.fill(new Rectangle(0, 0, 40, 40));
      assertEquals(new Rectangle2D.Double(50, 50, 20, 20), group.getShapes().get(0).getAnchor());
   }

   @Test
   void aStrokeScalesWithTheGraphics() {
      XSLFGroupShape group = slide.createGroup();
      PPTRichTitle.ShapeGraphics g = new PPTRichTitle.ShapeGraphics(group);
      g.scale(0.75, 0.75);
      g.setColor(Color.RED);
      g.setStroke(new BasicStroke(4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
      g.draw(new Line2D.Double(0, 10, 40, 10));

      XSLFFreeformShape line = (XSLFFreeformShape) group.getShapes().get(0);
      assertRect(0, 6, 30, 3, line.getAnchor());
      assertEquals(Color.RED, line.getFillColor());
   }

   @Test
   void aShapeOutsideTheClipOrEmptyIsNotMade() {
      XSLFGroupShape group = slide.createGroup();
      PPTRichTitle.ShapeGraphics g = new PPTRichTitle.ShapeGraphics(group);
      g.clipRect(0, 0, 10, 10);
      g.fill(new Rectangle(20, 20, 5, 5));
      g.fillRoundRect(20, 20, 5, 5, 2, 2);
      g.fill(new Rectangle(1, 1, 0, 5));
      g.clipRect(50, 50, 5, 5);
      g.fill(new Rectangle(0, 0, 100, 100));

      assertEquals(0, group.getShapes().size());
   }

   @Test
   void aTranslucentFillKeepsItsAlpha() {
      ResolvedCell cell = cell(0, 0, 100, 20);
      cell.setBackgroundColor(new Color(10, 20, 30, 128));
      cell.setBox(0, 0, 100, 20);

      Color fill = autoShapes(title(300, 40, cell)).get(0).getFillColor();
      assertEquals(new Color(10, 20, 30).getRGB(), fill.getRGB() | 0xFF000000);
      assertEquals(128, fill.getAlpha(), 1);
   }

   // helpers

   private XSLFGroupShape title(int width, int height, ResolvedCell... cells) {
      return title(width, height, 0, cells);
   }

   private XSLFGroupShape title(int width, int height, int offsetY, ResolvedCell... cells) {
      return PPTRichTitle.title(slide, rich(width, height, offsetY, cells),
                                new Rectangle2D.Double(X, Y, width * 0.75, height * 0.75), null);
   }

   private static ResolvedRichTitle rich(int width, int height, int offsetY,
                                         ResolvedCell... cells)
   {
      ResolvedRichTitle rich = new ResolvedRichTitle(width, new int[] { width },
                                                     new int[] { height }, List.of(cells));
      rich.setLaneHeight(height);
      rich.setOffsetY(offsetY);
      return rich;
   }

   private static ResolvedCell cell(int x, int y, int width, int height, ResolvedLine... lines) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, x, y, width, height);
      cell.getLines().addAll(List.of(lines));
      return cell;
   }

   private static ResolvedLine line(int x, int top, ResolvedRun... runs) {
      return new ResolvedLine(x, top, 100, 14, 11, List.of(runs));
   }

   private static ResolvedRun text(String text, int x, int width) {
      return new ResolvedRun(text, FONT, Color.BLACK, x, 0, width, 14, 11);
   }

   private static ResolvedRun key(List<ResolvedKeyEntry> entries, String more, int moreX,
                                  int moreTop)
   {
      return ResolvedRun.key(FONT, Color.BLACK, 0, 0, 200, 30, 11, entries, more, moreX, moreTop,
                             2);
   }

   // the alignment of a line in a cell of 200
   private TextAlign align(ResolvedLine line) {
      return boxes(title(300, 40, cell(20, 0, 200, 20, line))).get(0).getTextParagraphs().get(0)
         .getTextAlign();
   }

   private static List<XSLFTextBox> boxes(XSLFGroupShape group) {
      return shapes(group, XSLFTextBox.class);
   }

   private static List<XSLFFreeformShape> freeforms(XSLFGroupShape group) {
      return shapes(group, XSLFFreeformShape.class);
   }

   private static List<XSLFAutoShape> autoShapes(XSLFGroupShape group) {
      return shapes(group, XSLFAutoShape.class);
   }

   private static <T extends XSLFShape> List<T> shapes(XSLFGroupShape group, Class<T> type) {
      return group.getShapes().stream().filter(s -> s.getClass() == type).map(type::cast).toList();
   }

   private static List<String> texts(List<XSLFTextBox> boxes) {
      return boxes.stream().map(XSLFTextShape::getText).toList();
   }

   private static List<XSLFTextRun> runs(XSLFTextShape shape) {
      return shape.getTextParagraphs().get(0).getTextRuns();
   }

   // each run as language:text
   private static List<String> languages(XSLFTextShape shape) {
      return runs(shape).stream()
         .map(r -> ((CTRegularTextRun) r.getXmlObject()).getRPr().getLang() + ":" + r.getRawText())
         .toList();
   }

   private static boolean isRtl(XSLFTextShape shape) {
      return shape.getXmlObject().toString().contains("rtl=\"true\"") ||
         shape.getXmlObject().toString().contains("rtl=\"1\"");
   }

   private static String descr(XSLFGroupShape group) {
      var props = ((CTGroupShape) group.getXmlObject()).getNvGrpSpPr().getCNvPr();
      return props.isSetDescr() ? props.getDescr() : null;
   }

   private XMLSlideShow reopen() throws IOException {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      show.write(out);
      return new XMLSlideShow(new ByteArrayInputStream(out.toByteArray()));
   }

   private static void assertRun(XSLFTextRun run, String text, String font, double size,
                                 Color color)
   {
      assertEquals(text, run.getRawText());
      assertEquals(font, run.getFontFamily());
      assertEquals(size, run.getFontSize(), 0.001);
      assertEquals(color, ((SolidPaint) run.getFontColor())
         .getSolidColor().getColor());
   }

   // a box given in title pixels
   private static void assertBox(double x, double y, double w, double h, Rectangle2D actual) {
      assertRect(X + x * 0.75, Y + y * 0.75, w * 0.75, h * 0.75, actual);
   }

   // a text box whose first line PowerPoint puts on the baseline, in title pixels
   private static void assertTextBox(double x, double width, double baseline, double descent,
                                     Font tallest, XSLFTextBox box)
   {
      assertBox(x, baseline - rise(tallest), width, rise(tallest) + descent, box.getAnchor());
   }

   // PowerPoint's line is 1.2 times the font size
   private static double rise(Font font) {
      LineMetrics m = font.getLineMetrics("H", new FontRenderContext(null, true, true));
      return 1.2 * font.getSize() * m.getAscent() / (m.getAscent() + m.getDescent());
   }

   private static void assertRect(double x, double y, double w, double h, Rectangle2D actual) {
      String message = "expected " + new Rectangle2D.Double(x, y, w, h) + " but was " + actual;
      assertEquals(x, actual.getX(), 0.01, message);
      assertEquals(y, actual.getY(), 0.01, message);
      assertEquals(w, actual.getWidth(), 0.01, message);
      assertEquals(h, actual.getHeight(), 0.01, message);
   }

   private static Rectangle2D pixels(double x, double y, double w, double h) {
      return new Rectangle2D.Double(X + x * 0.75, Y + y * 0.75, w * 0.75, h * 0.75);
   }

   private static void assertInside(Rectangle2D clip, List<? extends XSLFShape> shapes) {
      assertFalse(shapes.isEmpty());
      Rectangle2D near = new Rectangle2D.Double(clip.getX() - 0.01, clip.getY() - 0.01,
                                                clip.getWidth() + 0.02, clip.getHeight() + 0.02);

      for(XSLFShape shape : shapes) {
         assertTrue(near.contains(shape.getAnchor()),
                    shape.getClass().getSimpleName() + " " + shape.getAnchor() + " in " + clip);
      }
   }

   // paints y-up as a legend's swatch does
   private record Swatch(BiConsumer<Graphics2D, Integer> painter)
      implements KeySwatch
   {
      @Override
      public int width(int height) {
         return height;
      }

      @Override
      public void paint(Graphics2D g, int x, int y, int height) {
         Graphics2D g2 = (Graphics2D) g.create();
         g2.translate(x, y + height);
         g2.scale(1, -1);
         painter.accept(g2, height);
         g2.dispose();
      }

      @Override
      public String svg(int height) {
         return null;
      }
   }

   private static final double X = 30;
   private static final double Y = 60;
   private static final Font FONT = new Font("Arial", Font.PLAIN, 12);
   private static final String HEBREW = "\u05e9\u05dc\u05d5\u05dd";
   private static final String ARABIC = "\u0645\u0631\u062d\u0628\u0627";
   private static final String CJK = "\u6536\u5165";
}
