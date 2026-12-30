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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.*;
import inetsoft.report.internal.*;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The print layout draws a table's rich title as a painter over an empty title box. All else is
 * laid out as for the same table with an empty plain title of the same height, its twin.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class PrintTableRichTitleTest {
   @ParameterizedTest
   @ValueSource(ints = { 0, 12 })
   void thePainterFillsTheTitleBoxAndTheRowsFollow(int inset) throws Exception {
      PrintLayoutConverterFixture fixture = rich(inset);
      List<ReportElement> elements = fixture.addTable();

      PainterElementDef painter = painter(elements);
      TextBoxElementDef box = titleBox(elements);
      ResolvedRichTitle drawn = ((RichTitlePainter) painter.getPainter()).getTitle();
      int height = drawn.getLaneHeight();
      Rectangle lane = fixture.bounds(box);
      Insets in = fixture.info.getRichTitleInsets();
      assertTrue(height > 40, "premise: more than one line: " + height);
      assertEquals(height, lane.height, "the whole title is reserved");
      assertEquals(new Rectangle(lane.x + in.left, lane.y + in.top,
                                 lane.width - in.left - in.right, height - in.top - in.bottom),
                   fixture.bounds(painter));
      assertEquals(lane.width - in.left - in.right, drawn.getWidth(), "laid out at the box");
      assertEquals("", box.getTextLens().getText(), "no second title");
      // drawn over the box, and read before the rows
      assertEquals(box.getZIndex(), painter.getZIndex());
      assertTrue(elements.indexOf(painter) > elements.indexOf(box), "added after the box");
      assertEquals(fixture.info.getSpokenTitle(),
                   ((RichTitlePainter) painter.getPainter()).getAltText());

      PrintLayoutConverterFixture twin = plain(inset, height);
      List<ReportElement> expected = twin.addTable();
      elements.remove(painter);
      assertEquals(bounds(twin, expected), bounds(fixture, elements));
      assertEquals(twin.printHeight(), fixture.printHeight(), "the height a bottom tab needs");
   }

   // the fonts are scaled before the title is laid out
   @ParameterizedTest
   @ValueSource(ints = { 0, 12 })
   void theFontScaleReachesOnlyAnAuthorsHeight(int inset) throws Exception {
      PrintLayoutConverterFixture auto = rich(inset).scaleFont(0.8f);
      List<ReportElement> elements = auto.addTable();
      ResolvedRichTitle drawn =
         ((RichTitlePainter) painter(elements).getPainter()).getTitle();
      assertEquals(drawn.getLaneHeight(), auto.bounds(titleBox(elements)).height);

      PrintLayoutConverterFixture set = rich(inset).scaleFont(0.8f);
      set.info.setUserTitleHeight(true);
      set.info.setTitleHeightValue(101);
      assertEquals(81, set.bounds(titleBox(set.addTable())).height);
      PrintLayoutConverterFixture twin = plain(inset, 101).scaleFont(0.8f);
      assertEquals(twin.printHeight(), set.printHeight());
   }

   @Test
   void theTitleWrapsAtThePrintedWidth() throws Exception {
      PrintLayoutConverterFixture wide = rich(0);
      PrintLayoutConverterFixture narrow = rich(0);
      narrow.info.setLayoutSize(new Dimension(120, 250));
      assertEquals(400, narrow.info.getPixelSize().width, "premise: as wide on the screen");

      int height = wide.bounds(titleBox(wide.addTable())).height;
      List<ReportElement> elements = narrow.addTable();

      assertTrue(narrow.bounds(titleBox(elements)).height > height, "two lines, not one");
      assertEquals(narrow.printHeight() - wide.printHeight(),
                   narrow.bounds(titleBox(elements)).height - height);
   }

   @Test
   void theTitlesBorderMovesTheContent() throws Exception {
      PrintLayoutConverterFixture fixture = rich(0);
      fixture.info.setTitlePadding(new Insets(4, 8, 5, 9), CompositeValue.Type.CSS);
      fixture.titleFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THICK_LINE, StyleConstants.THICK_LINE,
         StyleConstants.THICK_LINE));
      fixture.titleFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));
      List<ReportElement> elements = fixture.addTable();

      Rectangle lane = fixture.bounds(titleBox(elements));
      assertEquals(new Rectangle(lane.x + 11, lane.y + 7, lane.width - 23, lane.height - 15),
                   fixture.bounds(painter(elements)));
   }

   @Test
   void aDarkTableDrawsItsDarkTones() throws Exception {
      TextRun good = new TextRun("title", "Good");
      good.setForeground(RunColor.tone(Tone.GOOD));

      for(VizMark mark : List.of(VizMark.MODERN_LIGHT, VizMark.MODERN_DARK)) {
         PrintLayoutConverterFixture fixture = rich(0);
         fixture.info.setVizMark(mark);
         fixture.info.setRichTitle(RichTitleTestHost.title(good));
         RichTitlePainter painter =
            (RichTitlePainter) painter(fixture.addTable()).getPainter();
         assertEquals(Tone.GOOD.ink(mark == VizMark.MODERN_DARK), painter.getTitle().getCells()
            .get(0).getLines().get(0).getRuns().get(0).getAwtColor());
      }
   }

   @ParameterizedTest
   @ValueSource(ints = { 0, 12 })
   void aHiddenOrClassicTitleIsLaidOutAsAPlainOne(int inset) throws Exception {
      PrintLayoutConverterFixture hidden = rich(inset);
      hidden.info.setTitleVisibleValue(false);
      PrintLayoutConverterFixture hiddenTwin = modern(inset);
      hiddenTwin.info.setTitleVisibleValue(false);
      assertEquals(bounds(hiddenTwin, hiddenTwin.addTable()), bounds(hidden, hidden.addTable()));
      assertEquals(hiddenTwin.printHeight(), hidden.printHeight());

      PrintLayoutConverterFixture classic = rich(inset);
      classic.info.setVizMark(null);
      List<ReportElement> elements = classic.addTable();
      assertTrue(elements.stream().noneMatch(e -> e.getClass() == PainterElementDef.class));
      assertEquals("At-Risk Subscriptions of every region \u00B7 Row 1 \u00B7 Row 2",
                   titleBox(elements).getTextLens().getText());
   }

   @ParameterizedTest
   @CsvSource({ "0, 250", "12, 250", "0, 90", "12, 90", "0, 0" })
   void aTitleTallerThanTheCardStaysInside(int inset, int height) throws Exception {
      PrintLayoutConverterFixture fixture = rich(inset);
      fixture.info.setLayoutSize(new Dimension(400, height));
      fixture.info.setUserTitleHeight(true);
      fixture.info.setTitleHeightValue(400);
      List<ReportElement> elements = fixture.addTable();

      Rectangle card = new Rectangle(20, 10, 400, height);
      Rectangle lane = fixture.bounds(titleBox(elements));
      assertTrue(lane.height >= 0 && lane.y + lane.height <= card.y + card.height - inset,
                 "inside the card: " + lane);

      for(ReportElement element : elements) {
         assertTrue(fixture.bounds(element).height >= 0, element + ": " + fixture.bounds(element));
      }

      assertDoesNotThrow(() -> render(fixture));
   }

   // from a card without any room for the title to one with a little
   @ParameterizedTest
   @ValueSource(ints = { 0, 12 })
   void aCardTooSmallForItsTitleDrawsNoneOfIt(int inset) throws Exception {
      int drawn = 0;
      int left = 0;

      for(int height = 1; height <= 80; height++) {
         PrintLayoutConverterFixture fixture = rich(inset);
         fixture.info.setTitlePadding(new Insets(4, 3, 4, 3), CompositeValue.Type.USER);
         fixture.info.setLayoutSize(new Dimension(400, height));

         for(ReportElement element : fixture.addTable()) {
            if(element instanceof PainterElementDef painter &&
               painter.getPainter() instanceof RichTitlePainter)
            {
               Rectangle bounds = fixture.bounds(element);
               assertTrue(bounds.width > 0 && bounds.height > 0, height + ": " + bounds);
               drawn++;
               left--;
            }
         }

         left++;
      }

      assertTrue(drawn > 0 && left > 0, "premise: both, " + drawn + " " + left);
   }

   @Test
   void aTitleWithoutRoomIsLeftOut() throws Exception {
      for(int width : new int[] { 0, 5, 30 }) {
         PrintLayoutConverterFixture fixture = rich(12);
         fixture.info.setLayoutSize(new Dimension(width, 250));
         assertDoesNotThrow(() -> render(fixture), "width " + width);
      }
   }

   // ---- the printed pages ----

   @ParameterizedTest
   @CsvSource({ "0, 10", "12, 10", "0, 640", "12, 640" })
   void eachPageHasTheRowsOfTheTwin(int inset, int y) throws Exception {
      PrintLayoutConverterFixture fixture = rich(inset).rows(80);
      int height = fixture.bounds(titleBox(fixture.addTable())).height;
      fixture = rich(inset).rows(80);
      PrintLayoutConverterFixture twin = plain(inset, height).rows(80);
      fixture.info.setLayoutPosition(new Point(20, y));
      twin.info.setLayoutPosition(new Point(20, y));

      List<StylePage> pages = fixture.print();
      List<StylePage> expected = twin.print();

      assertTrue(expected.size() > 1, "premise: more than one page");
      assertEquals(regions(expected), regions(pages));
      List<Integer> titled = new ArrayList<>();

      for(int i = 0; i < pages.size(); i++) {
         for(PainterPaintable painter : richPaintables(pages.get(i))) {
            titled.add(i);
            assertFalse(painter.isFragment(), "whole");
         }
      }

      assertEquals(1, titled.size(), "the title is drawn once: " + titled);
      Reference.reachabilityFence(fixture);
      Reference.reachabilityFence(twin);
   }

   // as in the twin, the title box itself is split
   @ParameterizedTest
   @ValueSource(ints = { 0, 12 })
   void aTitleOverThePagesEndKeepsAllRowsBelowItsText(int inset) throws Exception {
      PrintLayoutConverterFixture fixture = rich(inset).rows(80);
      fixture.info.setLayoutPosition(new Point(20, 690));
      List<StylePage> pages = fixture.print();
      assertTrue(richPaintables(pages.get(0)).get(0).isFragment(), "premise: split");
      int next = 1;

      for(int p = 0; p < pages.size(); p++) {
         for(TablePaintable table : tables(pages.get(p))) {
            assertEquals(next, table.getTableRegion().y, "the rows go on");
            next += table.getTableRegion().height;

            for(PainterPaintable painter : richPaintables(pages.get(p))) {
               assertTrue(table.getBounds().y >=
                             painter.getBounds().y + painter.getBounds().height - 1,
                          "below the title, but for the line they share: " + table.getBounds() + painter.getBounds());
            }
         }
      }

      assertEquals(81, next, "every row");
      Reference.reachabilityFence(fixture);
   }

   // a title cut by its author's height must not paint over the rows
   @ParameterizedTest
   @ValueSource(ints = { 0, 12 })
   void aCutTitleLeavesTheRowsAlone(int inset) throws Exception {
      PrintLayoutConverterFixture fixture = rich(inset);
      fixture.info.setUserTitleHeight(true);
      fixture.info.setTitleHeightValue(30);
      PrintLayoutConverterFixture twin = plain(inset, 30);
      BufferedImage image = render(fixture);
      BufferedImage expected = render(twin);
      Rectangle painter = richPaintables(fixture.print().get(0)).get(0).getBounds();

      int inside = 0;

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            if(image.getRGB(x, y) != expected.getRGB(x, y)) {
               assertTrue(painter.contains(x, y), "outside the title: " + x + ", " + y);
               inside++;
            }
         }
      }

      assertTrue(inside > 0, "premise: the title is drawn");
   }

   private static BufferedImage render(PrintLayoutConverterFixture fixture) throws Exception {
      StylePage page = fixture.print().get(0);
      Dimension size = page.getPageDimension();
      BufferedImage image =
         new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = image.createGraphics();
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, size.width, size.height);
      page.print(g);
      g.dispose();
      // an element holds its report weakly
      Reference.reachabilityFence(fixture);
      return image;
   }

   private static List<TablePaintable> tables(StylePage page) {
      List<TablePaintable> found = new ArrayList<>();

      for(int i = 0; i < page.getPaintableCount(); i++) {
         if(page.getPaintable(i) instanceof TablePaintable table) {
            found.add(table);
         }
      }

      return found;
   }

   private static List<PainterPaintable> richPaintables(StylePage page) {
      List<PainterPaintable> found = new ArrayList<>();

      for(int i = 0; i < page.getPaintableCount(); i++) {
         if(page.getPaintable(i) instanceof PainterPaintable paintable &&
            paintable.getPainter() instanceof RichTitlePainter)
         {
            found.add(paintable);
         }
      }

      return found;
   }

   // each page's boxes and table regions
   private static List<String> regions(List<StylePage> pages) {
      List<String> regions = new ArrayList<>();

      for(int p = 0; p < pages.size(); p++) {
         for(int i = 0; i < pages.get(p).getPaintableCount(); i++) {
            Paintable paintable = pages.get(p).getPaintable(i);

            if(paintable instanceof TablePaintable table) {
               regions.add(p + ": rows " + table.getTableRegion() + " " + table.getBounds());
            }
            else if(!(paintable instanceof PainterPaintable painter &&
               painter.getPainter() instanceof RichTitlePainter))
            {
               regions.add(p + ": " + paintable.getClass().getSimpleName() + " " +
                              paintable.getBounds());
            }
         }
      }

      return regions;
   }

   private static List<Rectangle> bounds(PrintLayoutConverterFixture fixture,
                                         List<ReportElement> elements)
   {
      return elements.stream().map(fixture::bounds).toList();
   }

   private static PainterElementDef painter(List<ReportElement> elements) {
      List<ReportElement> painters = elements.stream()
         .filter(e -> e.getClass() == PainterElementDef.class).toList();
      assertEquals(1, painters.size(), "one painter: " + elements);
      return (PainterElementDef) painters.get(0);
   }

   // the box right before the table, the painter aside
   private static TextBoxElementDef titleBox(List<ReportElement> elements) {
      return (TextBoxElementDef) elements.stream()
         .filter(e -> e instanceof TextBoxElementDef).reduce((a, b) -> b).orElseThrow();
   }

   private static PrintLayoutConverterFixture rich(int inset) throws Exception {
      PrintLayoutConverterFixture fixture = modern(inset);
      RichTitle title = RichTitleTestHost.title(
         new TextRun("title", "At-Risk Subscriptions of every region"));
      title.getCells().get(0).setMaxLines(2);

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + i, "Row " + i));
         title.getCells().add(cell);
      }

      fixture.info.setRichTitle(title);
      return fixture;
   }

   private static PrintLayoutConverterFixture plain(int inset, int height) throws Exception {
      PrintLayoutConverterFixture fixture = modern(inset);
      fixture.info.setTitleValue("");
      fixture.info.setUserTitleHeight(true);
      fixture.info.setTitleHeightValue(height);
      return fixture;
   }

   private static PrintLayoutConverterFixture modern(int inset) throws Exception {
      PrintLayoutConverterFixture fixture =
         new PrintLayoutConverterFixture().inset(inset, inset, inset, inset);
      fixture.info.setVizMark(VizMark.MODERN_LIGHT);
      fixture.info.setPadding(new Insets(inset, inset, inset, inset));
      fixture.info.getFormat().getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.RED, Color.RED, Color.RED, Color.RED));
      return fixture;
   }
}
