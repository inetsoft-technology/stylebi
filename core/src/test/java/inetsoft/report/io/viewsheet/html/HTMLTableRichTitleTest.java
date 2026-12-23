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
package inetsoft.report.io.viewsheet.html;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.io.excel.SheetMaxRowsException;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.graphics.SVGSupport;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.slf4j.LoggerFactory;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The HTML export draws a table's rich title inside the table's title cell, as positioned text.
 * All else is written as for the same table with a plain title of the same height, its twin.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class HTMLTableRichTitleTest {
   @BeforeEach
   void setUp() {
      savedSvgSupport = SVGSupport._CACHE[0];
      // core has no batik: an SVG support that only gives plain graphics
      SVGSupport svg = mock(SVGSupport.class);
      when(svg.createSVGGraphics()).thenAnswer(
         inv -> new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics());
      SVGSupport._CACHE[0] = svg;
      logger = (Logger) LoggerFactory.getLogger(HTMLTableDataHelper.class);
      log.start();
      logger.addAppender(log);
   }

   @AfterEach
   void tearDown() {
      logger.detachAppender(log);
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   static Stream<Arguments> cards() {
      return Stream.of(RichTitleTable.values()).flatMap(
         kind -> Stream.of(0, 12).flatMap(
            padding -> Stream.of(false, true).map(
               shrink -> Arguments.of(kind, padding, shrink))));
   }

   @ParameterizedTest
   @MethodSource("cards")
   void onlyTheTitleCellDiffersFromThePlainTwin(RichTitleTable kind, int padding, boolean shrink)
      throws Exception
   {
      TableDataVSAssemblyInfo info = add(kind, padding, shrink);

      String rich = export();
      Element title = drawnTitle(rich);
      Element lane = title.parent();
      int height = (int) px(lane, "height");
      Insets in = info.getRichTitleInsets();
      assertTrue(height > 40, "premise: more than one line: " + height);

      ResolvedRichTitle drawn = info.resolveRichTitle(
         (int) px(title, "width"), false, true);
      assertEquals(drawn.getLaneHeight(), height, "as high as the drawn title");
      assertEquals(gridWidth(lane), px(title, "width") + in.left + in.right,
                   "as wide as the drawn table");
      assertEquals(HTMLRichTitle.title(
                      drawn, "richTitle_Orders1",
                      new Rectangle(padding(info).left, padding(info).top, drawn.getWidth(),
                                    height - in.top - in.bottom), null, 1, info.getSpokenTitle()),
                   content(rich), "the title at its own places");

      String twin = twin(info, height);
      assertEquals(withoutLane(twin), withoutLane(rich), "the rows follow as in the twin");
      assertEquals(lane(twin), lane(rich).replace(";position:relative;'>", "'>"),
                   "the same title cell");
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theSentenceIsReadOnceAndTheTextStaysText(RichTitleTable kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, 12, false);
      info.getRichTitle().setAltTextValue("Sales is \"up\" & <b>good</b>.");

      Document page = Jsoup.parse(export());

      assertEquals(1, page.select("[role=img]").size());
      assertEquals(1, page.select("[aria-label]").size());
      assertEquals("Sales is \"up\" & <b>good</b>.",
                   page.select("[role=img]").attr("aria-label"));
      assertEquals(0, page.select("img, canvas").size(), "no picture");
      Element lane = page.getElementById("richTitle_Orders1").parent();
      assertEquals(1, lane.children().size(), "the title only");
      assertEquals("", lane.ownText());
      assertEquals(List.of("<Sales>", "Row 1", "Row 2"), page.select("text").eachText());
   }

   // the columns are 120 wide, the table 400
   @Test
   void aShrunkTableWrapsTheTitleAtItsColumns() {
      TableVSAssembly table = table(true, 60, 60);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setRichTitle(title("At-Risk Subscriptions of every region"));
      Insets in = info.getRichTitleInsets();
      assertTrue(info.getTitleHeight(400, true) < info.getTitleHeight(120, true),
                 "premise: it wraps in the shrunk table only");

      String page = write(table);

      Element title = drawnTitle(page);
      int height = info.getTitleHeight(120, true);
      assertEquals(120 - in.left - in.right, px(title, "width"));
      assertEquals(height, px(title.parent(), "height"));
      TableVSAssembly twin = table(true, 60, 60);
      plain(twin, height);
      assertEquals(withoutLane(write(twin)), withoutLane(page), "the card grows with it");
   }

   @Test
   void theTitlesBorderMovesTheContentOnce() {
      TableVSAssembly table = table(false);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setTitlePadding(new Insets(4, 8, 5, 9), CompositeValue.Type.CSS);
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THICK_LINE, StyleConstants.THICK_LINE,
         StyleConstants.THICK_LINE));
      format.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));
      info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, format);
      Insets in = info.getRichTitleInsets();
      assertEquals(new Insets(7, 11, 8, 12), in, "premise: a border of 3 pixels");

      Element title = drawnTitle(write(table));

      // an absolute box is placed from inside the border
      assertEquals(8, px(title, "left"));
      assertEquals(4, px(title, "top"));
      assertEquals(400 - 23, px(title, "width"));
      assertEquals(px(title.parent(), "height") - 15, px(title, "height"));
   }

   @Test
   void aTitleTallerThanTheCardIsCut() {
      TableVSAssembly table = table(false);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(400);
      Insets in = info.getRichTitleInsets();

      String page = write(table);

      Element title = drawnTitle(page);
      assertEquals(250, px(title.parent(), "height"));
      assertEquals(250 - in.top - in.bottom, px(title, "height"));
      assertTrue(page.contains(";height:0'"), "no height below 0 for the rows");
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aTitleTallerThanAnyCardLeavesNoHeightBelowZero(RichTitleTable kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, 12, false);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(400);

      String page = export();

      assertEquals(300 - 24, px(drawnTitle(page).parent(), "height"));
      assertFalse(page.contains("height:-"), "no height below 0");
   }

   @Test
   void anAnnotationPointsAtItsCellBelowTheTitle() {
      TableVSAssembly table = table(true, 60, 60);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setRichTitle(title("At-Risk Subscriptions of every region"));
      int height = info.getTitleHeight(120, true);
      assertTrue(height > info.getTitleHeight(), "premise: higher than on the screen");
      AnnotationVSAssemblyInfo note = annotate(table);
      write(table);

      TableVSAssembly twin = table(true, 60, 60);
      plain(twin, height);
      AnnotationVSAssemblyInfo expected = annotate(twin);
      write(twin);

      assertTrue(expected.getPixelOffset().y > 60 + height, "premise: it was placed");
      assertEquals(expected.getPixelOffset(), note.getPixelOffset());
   }

   private static void plain(TableVSAssembly table, int height) {
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setRichTitle(null);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(height);
   }

   // an annotation of the cell in row 2 and column 1
   private static AnnotationVSAssemblyInfo annotate(TableVSAssembly table) {
      Viewsheet vs = table.getViewsheet();
      vs.addAssembly(new LineVSAssembly(vs, "Line1"));
      AnnotationVSAssembly note = new AnnotationVSAssembly(vs, "Note1");
      AnnotationVSAssemblyInfo info = (AnnotationVSAssemblyInfo) note.getVSAssemblyInfo();
      info.setType(AnnotationVSAssemblyInfo.DATA);
      info.setLine("Line1");
      info.setRow(2);
      info.setCol(1);
      vs.addAssembly(note);
      ((BaseAnnotationVSAssemblyInfo) table.getVSAssemblyInfo()).addAnnotation("Note1");
      return info;
   }

   @Test
   void aDarkTableDrawsItsDarkTones() {
      TableVSAssembly table = table(false);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      TextRun good = new TextRun("title", "Good");
      good.setForeground(RunColor.tone(Tone.GOOD));
      info.setRichTitle(RichTitleTestHost.title(good));
      Matcher light = FILL.matcher(write(table));
      info.setVizMark(VizMark.MODERN_DARK);
      Matcher dark = FILL.matcher(write(table));

      assertTrue(light.find() && dark.find(), "premise: both are drawn");
      assertEquals(hex(Tone.GOOD.ink(false)), light.group(1));
      assertEquals(hex(Tone.GOOD.ink(true)), dark.group(1));
   }

   @Test
   void aHiddenOrClassicTitleIsWrittenAsAPlainOne() {
      TableVSAssembly table = table(false);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setTitleVisible(false);
      String hidden = write(table);
      assertFalse(hidden.contains("richTitle_"), hidden);
      assertTrue(hidden.contains(";height:250'"), "the rows take all the height");

      info.setTitleVisible(true);
      info.setVizMark(null);
      String classic = write(table);
      assertFalse(classic.contains("richTitle_"), classic);
      assertTrue(classic.contains("<Sales> \u00B7 Row 1 \u00B7 Row 2</span>"), classic);
   }

   // the first cell is drawn, the second has no font
   @Test
   void aTitleThatFailsHalfWayLeavesAnEmptyCellAndAllRows() {
      TableVSAssembly table = failing(null);

      String page = write(table);

      Document doc = Jsoup.parse(page);
      assertFalse(page.contains("richTitle_") || page.contains("drawn first"), page);
      assertEquals(4, doc.select("tr").size());
      assertEquals(page.split("<div", -1).length, page.split("</div>", -1).length,
                   "every box is closed");
      assertTrue(page.contains(";position:relative;'></div>"), "an empty title cell: " + page);
      assertEquals(1, log.list.stream().filter(e -> e.getLevel() == Level.ERROR).count(),
                   "one log entry: " + log.list);
      assertTrue(log.list.get(0).getFormattedMessage().contains("Table1"), "names the table");
   }

   @Test
   void cancellingOrARowLimitStillStopsTheExport() {
      assertThrows(CancellationException.class,
                   () -> write(failing(new CancellationException())));
      assertThrows(SheetMaxRowsException.class,
                   () -> write(failing(mock(SheetMaxRowsException.class))));
   }

   // the modern 400 x 250 table, without a card padding, of a header and 3 rows
   private static TableVSAssembly table(boolean shrink, double... widths) {
      Viewsheet vs = new Viewsheet();
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      vs.addAssembly(table);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelOffset(new Point(40, 60));
      info.setPixelSize(new Dimension(400, 250));
      info.setPadding(new Insets(0, 0, 0, 0));
      info.setTitleVisibleValue(true);
      info.setShrinkValue(shrink);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(title());

      for(int i = 0; i < widths.length; i++) {
         info.setColumnWidthValue(i, widths[i]);
      }

      return table;
   }

   private static String write(TableVSAssembly table) {
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      DefaultTableLens data = new DefaultTableLens(new Object[][] {
         { "A", "B" }, { 1, 2 }, { 3, 4 }, { 5, 6 } });
      data.setLineWrap(false);
      VSTableLens lens = new VSTableLens(data);
      lens.initTableGrid(info);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      HTMLVSExporter exporter = new HTMLVSExporter(out);
      exporter.prepareAssembly(table);
      exporter.writeTable(table, lens);
      return close(exporter, out);
   }

   /**
    * @param failure what resolving the drawn title throws, or null for a title that fails while
    *                it is written.
    */
   private static TableVSAssembly failing(RuntimeException failure) {
      TableVSAssembly table = spy(table(false));
      TableVSAssemblyInfo info = spy((TableVSAssemblyInfo) table.getVSAssemblyInfo());
      doReturn(info).when(table).getVSAssemblyInfo();
      doReturn(info).when(table).getTableDataVSAssemblyInfo();
      Font font = new Font("Dialog", Font.PLAIN, 12);
      ResolvedRichTitle poison = new ResolvedRichTitle(
         300, new int[] { 300 }, new int[] { 40 }, List.of(
            cell(0, new ResolvedRun("drawn first", font, Color.BLACK, 0, 0, 40, 16, 12)),
            cell(20, new ResolvedRun("poison", null, Color.BLACK, 0, 0, 40, 16, 12))));
      poison.setLaneHeight(60);
      doReturn(60).when(info).getTitleHeight(anyInt(), anyBoolean());

      if(failure == null) {
         doReturn(poison).when(info).resolveRichTitle(anyInt(), anyBoolean(), anyBoolean());
      }
      else {
         doThrow(failure).when(info).resolveRichTitle(anyInt(), anyBoolean(), anyBoolean());
      }

      return table;
   }

   private static ResolvedCell cell(int y, ResolvedRun run) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, y, 100, 20);
      cell.getLines().add(new ResolvedLine(0, 0, 100, 20, 12, List.of(run)));
      return cell;
   }

   // the kind on the data of the open dashboard's chart
   private TableDataVSAssemblyInfo add(RichTitleTable kind, int padding, boolean shrink) {
      TableDataVSAssembly table = kind.add(chart.chart(), "Orders1", title());
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPadding(new Insets(padding, padding, padding, padding));
      info.setShrinkValue(shrink);
      info.setShrink(shrink);

      if(info instanceof TableVSAssemblyInfo plain) {
         plain.setMaxRows(5);
      }

      return info;
   }

   private String export() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      HTMLVSExporter exporter = new HTMLVSExporter(out);
      exporter.setMatchLayout(true);
      exporter.export(chart.box(), "Current View", 0, null);
      return normalize(close(exporter, out));
   }

   // the page of the same table with an empty plain title of the height
   private String twin(TableDataVSAssemblyInfo info, int height) throws Exception {
      RichTitle rich = info.getRichTitle();
      info.setRichTitle(null);
      info.setTitleValue("");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(height);

      try {
         return export();
      }
      finally {
         info.setRichTitle(rich);
         info.setUserTitleHeight(false);
      }
   }

   private static String close(HTMLVSExporter exporter, ByteArrayOutputStream out) {
      try {
         exporter.write();
      }
      catch(IOException ex) {
         throw new UncheckedIOException(ex);
      }

      return out.toString(StandardCharsets.UTF_8);
   }

   // a crosstab's style classes are named per run and written in any order
   private static String normalize(String page) {
      Matcher rule = Pattern.compile("(?m)^\\.(c\\d+) (\\{.*})\\R").matcher(page);
      String result = rule.replaceAll("");
      rule.reset();

      while(rule.find()) {
         result = result.replaceAll("\\b" + rule.group(1) + "\\b",
                                    Matcher.quoteReplacement(rule.group(2)));
      }

      return result;
   }

   private static Element drawnTitle(String page) {
      Element title = Jsoup.parse(page).select("[id^=richTitle_]").first();
      assertNotNull(title, "a rich title is written");
      return title;
   }

   // the title cell's own tag
   private static String lane(String page) {
      Matcher lane = LANE.matcher(page);
      assertTrue(lane.find(), page);
      return lane.group();
   }

   // the markup inside the title cell
   private static String content(String page) {
      int start = page.indexOf(lane(page)) + lane(page).length();
      return page.substring(start, end(page, start));
   }

   private static String withoutLane(String page) {
      int start = page.indexOf(lane(page));
      return page.substring(0, start) + "|" +
         page.substring(end(page, start + lane(page).length()) + "</div>".length());
   }

   // the place of the tag that closes the div whose content starts at an index
   private static int end(String page, int start) {
      Matcher tag = Pattern.compile("<div|</div>").matcher(page);
      int depth = 1;

      for(int at = start; tag.find(at); at = tag.end()) {
         depth += tag.group().equals("<div") ? 1 : -1;

         if(depth == 0) {
            return tag.start();
         }
      }

      throw new AssertionError("the title cell is not closed");
   }

   // the width of the box around the title cell
   private static double gridWidth(Element lane) {
      return px(lane.parent(), "width");
   }

   private static Insets padding(TableDataVSAssemblyInfo info) {
      Insets padding = info.getTitlePadding();
      return padding == null ? new Insets(0, 0, 0, 0) : padding;
   }

   private static double px(Element element, String name) {
      Matcher value = Pattern.compile("(?:^|;)" + name + ":([0-9.]+)px")
         .matcher(element.attr("style"));
      assertTrue(value.find(), name + " of " + element.attr("style"));
      return Double.parseDouble(value.group(1));
   }

   private static String hex(Color color) {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   private static RichTitle title() {
      return title("<Sales>");
   }

   // three rows of text, the first of up to two lines
   private static RichTitle title(String text) {
      RichTitle title = RichTitleTestHost.title(new TextRun("title", text));
      title.getCells().get(0).setMaxLines(2);

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + i, "Row " + i));
         title.getCells().add(cell);
      }

      return title;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private final ListAppender<ILoggingEvent> log = new ListAppender<>();
   private Logger logger;
   private SVGSupport savedSvgSupport;

   private static final Pattern LANE =
      Pattern.compile("<div style='overflow:hidden;box-sizing: border-box;[^>]*>");
   private static final Pattern FILL = Pattern.compile("[;']fill:(#[0-9a-f]{6})");
}
