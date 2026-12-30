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
package inetsoft.report.io.viewsheet.excel;

import inetsoft.report.TableDataPath;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The ink of a dark modern title in an Excel file. It stays light on a dark fill, whether the fill
 * is the default card's or the author's, and is near-black on a light or missing one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ExcelTitleInkTest {
   @ParameterizedTest
   @ValueSource(strings = { "CHART", "TABLE", "CROSSTAB", "FREEHAND", "LIST", "TREE",
                            "CONTAINER" })
   void aTitleOnAnAuthorsDarkFillKeepsItsLightInk(String kind) throws Exception {
      fill(add(kind, VizMark.MODERN_DARK), OBJECT, "#1c1b1f", 100);

      for(boolean match : new boolean[] { true, false }) {
         assertEquals(new Written(LIGHT_INK, "1C1B1F"), title(kind, match), "match layout " + match);
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "CHART", "TABLE", "CROSSTAB", "FREEHAND" })
   void aDarkTitleFillKeepsTheLightInk(String kind) throws Exception {
      VSAssemblyInfo info = add(kind, VizMark.MODERN_DARK);
      fill(info, TITLE, "#202020", 100);
      assertEquals(new Written(LIGHT_INK, "202020"), title(kind, true), "on the default card");

      fill(info, OBJECT, "#ffffff", 100);
      assertEquals(new Written(LIGHT_INK, "202020"), title(kind, true), "on a white object");
   }

   // Excel shows a translucent cell or text box as solid
   @ParameterizedTest
   @CsvSource({ "TABLE,10", "TABLE,0", "CHART,10" })
   void aTranslucentDarkFillIsShownSolid(String kind, int alpha) throws Exception {
      fill(add(kind, VizMark.MODERN_DARK), OBJECT, "#1c1b1f", alpha);
      assertEquals(new Written(LIGHT_INK, "1C1B1F"), title(kind, true));
   }

   @ParameterizedTest
   @ValueSource(strings = { "CHART", "TABLE" })
   void aLightFillGetsNearBlackInk(String kind) throws Exception {
      VSAssemblyInfo info = add(kind, VizMark.MODERN_DARK);
      fill(info, OBJECT, "#ffffff", 100);
      assertEquals(new Written(NEAR_BLACK, "FFFFFF"), title(kind, true), "a white object");

      fill(info, OBJECT, "#1c1b1f", 100);
      fill(info, TITLE, "#ffff99", 100);
      assertEquals(new Written(NEAR_BLACK, "FFFF99"), title(kind, true), "a light title");

      fill(info, TITLE, "#ffffff", 10);
      assertEquals(new Written(NEAR_BLACK, "FFFFFF"), title(kind, true), "a translucent title");
   }

   @Test
   void aFullyTransparentChartHasNoFillUnderItsTitle() throws Exception {
      fill(add("CHART", VizMark.MODERN_DARK), OBJECT, "#1c1b1f", 0);
      assertEquals(new Written(NEAR_BLACK, null), title("CHART", true));
   }

   // the title format still holds the fill it copied before the object's changed
   @ParameterizedTest
   @ValueSource(strings = { "CHART", "TABLE" })
   void aStaleDarkCopyInTheTitleIsNotItsFill(String kind) throws Exception {
      VSAssemblyInfo info = add(kind, VizMark.MODERN_DARK);
      fill(info, OBJECT, "#1c1b1f", 100);
      info.getFormatInfo().getFormat(TITLE, false);
      fill(info, OBJECT, "='#ffffff'", 100);
      assertEquals(new Color(0x1C1B1F), info.getFormatInfo().getFormat(TITLE).getBackground(),
                   "premise: a stale copy");

      assertEquals(new Written(NEAR_BLACK, "FFFFFF"), title(kind, true));
   }

   // a dropdown or a Date field is a cell that does not take the object's fill, whatever its view
   @ParameterizedTest
   @CsvSource({ "true,false,1,false", "true,false,2,true", "false,true,1,false",
                "false,true,2,false", "true,true,1,false", "true,true,2,false" })
   void aCalendarWrittenAsACellReadsOnItsOwnFill(boolean dropdown, boolean field, int view,
                                                 boolean year) throws Exception
   {
      CalendarVSAssemblyInfo info = calendar(dropdown, field, view, year);

      for(int alpha : new int[] { 100, 10 }) {
         fill(info, OBJECT, "#1c1b1f", alpha);

         for(boolean match : new boolean[] { true, false }) {
            assertEquals(new Written(NEAR_BLACK, null), calendarCell(match), "alpha " + alpha);
         }
      }

      fill(info, TITLE, "#202020", 100);
      assertEquals(new Written(LIGHT_INK, "202020"), calendarCell(true));
   }

   // a period keeps the Date field a Classic calendar, which is a picture
   @ParameterizedTest
   @CsvSource({ "false,1,false", "false,1,true", "false,2,false", "false,2,true", "true,1,false" })
   void aCalendarDrawnInAPictureReadsOnTheObjectsFill(boolean field, int view, boolean year)
      throws Exception
   {
      CalendarVSAssemblyInfo info = calendar(false, field, view, year);
      info.setPeriod(field);
      fill(info, OBJECT, "#1c1b1f", 100);
      assertInk(titleImage(info), LIGHT_INK, NEAR_BLACK);
   }

   // a cell in the container, also for a range slider, whose picture is under the cell
   @ParameterizedTest
   @CsvSource({ "SLIDER,false", "SLIDER,true", "LIST,false", "TREE,false" })
   void aTitleInASelectionContainerReadsOnItsSolidCell(String kind, boolean embedded)
      throws Exception
   {
      Viewsheet vs = chart.vs();
      vs.removeAssembly(TitleRunScriptFixture.CHART);

      if(embedded) {
         vs = new Viewsheet();
         vs.setEntry(chart.vs().getRuntimeEntry());
         vs.createVSAssembly("VS1");
         chart.vs().addAssembly(vs);
      }

      VSAssembly child = switch(kind) {
         case "LIST" -> new SelectionListVSAssembly(vs, NAME);
         case "TREE" -> new SelectionTreeVSAssembly(vs, NAME);
         default -> new TimeSliderVSAssembly(vs, NAME);
      };
      VSAssemblyInfo info = init(child, VizMark.MODERN_DARK);
      vs.addAssembly(child);
      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "Container");
      init(container, VizMark.MODERN_DARK);
      container.setTitleValue("Container");
      vs.addAssembly(container);
      container.setAssemblies(new String[] { NAME });
      info.setPixelOffset(new Point(40, 100));
      info.setPixelSize(new Dimension(400, 100));
      vs.layout();
      chart.vs().layout();

      for(int alpha : new int[] { 100, 10, 0 }) {
         fill(info, OBJECT, "#1c1b1f", alpha);

         for(boolean match : new boolean[] { true, false }) {
            assertEquals(new Written(LIGHT_INK, "1C1B1F"), title(kind, match), "alpha " + alpha);
         }
      }

      fill(info, TITLE, "#ffff99", 100);
      assertEquals(new Written(NEAR_BLACK, "FFFF99"), title(kind, true), "a light title");
   }

   @ParameterizedTest
   @ValueSource(strings = { "CALENDAR", "CHECKBOX", "RADIO" })
   void aPaintedTitlesOwnDarkFillKeepsTheLightInk(String kind) throws Exception {
      VSAssemblyInfo info = add(kind, VizMark.MODERN_DARK);
      fill(info, OBJECT, "#ffffff", 100);
      fill(info, TITLE, "#202020", 100);
      assertInk(titleImage(info), LIGHT_INK, NEAR_BLACK);
   }

   // drawn in a picture, which keeps the fill's alpha
   @ParameterizedTest
   @CsvSource({ "CALENDAR,100,true", "CHECKBOX,100,true", "RADIO,100,true",
                "CALENDAR,50,true", "CHECKBOX,50,true", "RADIO,50,true",
                "CALENDAR,10,false", "CHECKBOX,10,false", "RADIO,10,false" })
   void aPaintedTitleReadsOnTheFillInItsPicture(String kind, int alpha, boolean light)
      throws Exception
   {
      VSAssemblyInfo info = add(kind, VizMark.MODERN_DARK);
      fill(info, OBJECT, "#1c1b1f", alpha);
      assertInk(titleImage(info), light ? LIGHT_INK : NEAR_BLACK, light ? NEAR_BLACK : LIGHT_INK);
   }

   @ParameterizedTest
   @ValueSource(strings = { "CHART", "TABLE" })
   void anAuthorsInkIsKept(String kind) throws Exception {
      VSAssemblyInfo info = add(kind, VizMark.MODERN_DARK);
      user(info, TITLE).setForegroundValue("#ff0000");

      for(String fill : new String[] { "1C1B1F", "FFFFFF" }) {
         fill(info, OBJECT, "#" + fill, 100);
         assertEquals(new Written("FF0000", fill), title(kind, true));
      }
   }

   @ParameterizedTest
   @CsvSource({ "CHART,MODERN_LIGHT,6A685F", "TABLE,MODERN_LIGHT,6A685F", "CHART,,000000",
                "TABLE,,000000" })
   void aTitleThatIsNotDarkIsUnchanged(String kind, VizMark mark, String ink) throws Exception {
      fill(add(kind, mark), OBJECT, "#1c1b1f", 100);
      assertEquals(new Written(ink, "1C1B1F"), title(kind, true));
   }

   // the badge is on the title's fill, and the footnote on the chart's
   @ParameterizedTest
   @CsvSource({ "#1c1b1f,100,,true,true", "#1c1b1f,100,#ffff99,false,true",
                "#ffffff,100,#202020,true,false", "#1c1b1f,10,,true,false",
                "#ffffff,100,,false,false" })
   void aRichTitleAndItsFootnoteReadOnTheirOwnFills(String object, int alpha, String title,
                                                    boolean darkTitle, boolean darkNote)
      throws Exception
   {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) add("CHART", VizMark.MODERN_DARK);
      BadgeRun badge = new BadgeRun("b1", "12.4%");
      badge.setForeground(RunColor.tone(Tone.BAD));
      badge.setBackground(RunColor.tone(Tone.BAD));
      SymbolRun symbol = new SymbolRun("i1", SymbolShape.INFO);
      symbol.setTooltipValue("The text of the footnote");
      RichTitle rich = TitleRunScriptFixture.title(new TextRun("t1", "Revenue"), badge, symbol);
      rich.setInfoFootnote(true);
      info.setRichTitle(rich);
      fill(info, OBJECT, object, alpha);

      if(title != null) {
         fill(info, TITLE, title, 100);
      }

      XSSFWorkbook book = export(true);
      assertPictureInk(book, darkTitle ? BAD_DARK : BAD_LIGHT, darkTitle ? BAD_LIGHT : BAD_DARK);
      assertPictureInk(book, darkNote ? MUTED_DARK : MUTED_LIGHT,
                       darkNote ? MUTED_LIGHT : MUTED_DARK);
   }

   private CalendarVSAssemblyInfo calendar(boolean dropdown, boolean field, int view, boolean year) {
      CalendarVSAssemblyInfo info =
         (CalendarVSAssemblyInfo) add("CALENDAR", VizMark.MODERN_DARK);
      info.setShowTypeValue(dropdown ? CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE :
                               CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
      info.setDateControlValue(field ? "field" : null);
      info.setViewModeValue(view);
      info.setYearViewValue(year);
      return info;
   }

   // the ink and fill of the only cell with text, as a calendar has no other
   private Written calendarCell(boolean match) throws Exception {
      XSSFWorkbook book = export(match);
      assertEquals(0, book.getAllPictures().size(), "premise: written as a cell");
      Written written = null;

      for(Row row : book.getSheetAt(0)) {
         for(Cell cell : row) {
            if(cell.getCellType() == CellType.STRING && !cell.getStringCellValue().isBlank()) {
               assertNull(written, "premise: one cell with text");
               written = written(cell);
            }
         }
      }

      return written;
   }

   // the title's part of the only picture in the sheet
   private BufferedImage titleImage(VSAssemblyInfo info) throws Exception {
      XSSFWorkbook book = export(true);
      assertEquals(1, book.getAllPictures().size(), "premise: drawn in a picture");
      BufferedImage image = image(book.getAllPictures().get(0));
      int height = ((TitledVSAssemblyInfo) info).getTitleHeight();
      return image.getSubimage(0, 0, image.getWidth(), height);
   }

   // an assembly of the kind as the product creates it, alone on the sheet
   private VSAssemblyInfo add(String kind, VizMark mark) {
      Viewsheet vs = chart.vs();
      ChartVSAssembly source = chart.chart();
      VSAssembly assembly = switch(kind) {
         case "CHART" -> source;
         case "LIST" -> new SelectionListVSAssembly(vs, NAME);
         case "TREE" -> new SelectionTreeVSAssembly(vs, NAME);
         case "CONTAINER" -> new CurrentSelectionVSAssembly(vs, NAME);
         case "CALENDAR" -> new CalendarVSAssembly(vs, NAME);
         case "CHECKBOX" -> new CheckBoxVSAssembly(vs, NAME);
         case "RADIO" -> new RadioButtonVSAssembly(vs, NAME);
         default -> RichTitleTable.valueOf(kind).add(source, NAME, null);
      };

      if(assembly != source) {
         vs.removeAssembly(TitleRunScriptFixture.CHART);
         vs.addAssembly(assembly);
      }

      VSAssemblyInfo info = init(assembly, mark);

      if(info instanceof TableVSAssemblyInfo table) {
         table.setMaxRows(5);
      }

      vs.layout();
      return info;
   }

   private static VSAssemblyInfo init(VSAssembly assembly, VizMark mark) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      info.setFormatInfo(new FormatInfo());
      info.setVizMark(mark);
      assembly.initDefaultFormat();
      info.setPixelOffset(new Point(40, 60));
      info.setPixelSize(new Dimension(400, 300));
      TitledVSAssemblyInfo titled = (TitledVSAssemblyInfo) info;
      titled.setTitleValue(TEXT);
      titled.setTitleVisibleValue(true);
      return info;
   }

   private static void fill(VSAssemblyInfo info, TableDataPath path, String color, int alpha) {
      VSFormat format = user(info, path);
      format.setBackgroundValue(color);
      format.setAlphaValue(alpha);
   }

   private static VSFormat user(VSAssemblyInfo info, TableDataPath path) {
      FormatInfo formats = info.getFormatInfo();
      VSCompositeFormat format = formats.getFormat(path);

      if(format == null) {
         format = new VSCompositeFormat();
         formats.setFormat(path, format);
      }

      return format.getUserDefinedFormat();
   }

   private XSSFWorkbook export(boolean match) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      VSExporter exporter = AbstractVSExporter.getVSExporter(
         FileFormatInfo.EXPORT_TYPE_EXCEL, PortalThemesManager.getColorTheme(), out);
      exporter.setMatchLayout(match);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
   }

   // a chart's title is a text box, and the others are cells
   private Written title(String kind, boolean match) throws Exception {
      XSSFSheet sheet = export(match).getSheetAt(0);

      if(kind.equals("CHART")) {
         for(XSSFShape shape : sheet.getDrawingPatriarch().getShapes()) {
            if(shape instanceof XSSFSimpleShape box && TEXT.equals(box.getText())) {
               var properties = box.getCTShape().getSpPr();
               return new Written(
                  color(box.getCTShape().getTxBody().xmlText()),
                  properties.isSetSolidFill() ? color(properties.getSolidFill().xmlText()) : null);
            }
         }
      }

      for(Row row : sheet) {
         for(Cell cell : row) {
            if(cell.getCellType() == CellType.STRING &&
               cell.getStringCellValue().startsWith(TEXT))
            {
               return written(cell);
            }
         }
      }

      return fail("no title in the sheet");
   }

   private static Written written(Cell cell) {
      XSSFCellStyle style = (XSSFCellStyle) cell.getCellStyle();
      return new Written(hex(style.getFont().getXSSFColor()),
                         hex(style.getFillForegroundXSSFColor()));
   }

   private static String color(String xml) {
      Matcher matcher = Pattern.compile("srgbClr val=\"(\\w+)\"").matcher(xml);
      return matcher.find() ? matcher.group(1).toUpperCase() : null;
   }

   private static String hex(XSSFColor color) {
      return color == null ? null : color.getARGBHex().substring(2);
   }

   private static void assertPictureInk(XSSFWorkbook book, String ink, String other)
      throws Exception
   {
      int pixels = 0;

      for(PictureData picture : book.getAllPictures()) {
         BufferedImage image = image(picture);
         pixels += count(image, ink);
         assertEquals(0, count(image, other), "pixels of " + other);
      }

      assertTrue(pixels > 0, "pixels of " + ink);
   }

   private static void assertInk(BufferedImage image, String ink, String other) {
      assertTrue(count(image, ink) > 0, "pixels of " + ink);
      assertEquals(0, count(image, other), "pixels of " + other);
   }

   private static int count(BufferedImage image, String color) {
      int rgb = 0xFF000000 | Integer.parseInt(color, 16);
      int pixels = 0;

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            pixels += image.getRGB(x, y) == rgb ? 1 : 0;
         }
      }

      return pixels;
   }

   private static BufferedImage image(PictureData picture) throws Exception {
      return ImageIO.read(new ByteArrayInputStream(picture.getData()));
   }

   // the colours in the file, null for none
   private record Written(String ink, String fill) {
   }

   private static final TableDataPath OBJECT = VSAssemblyInfo.OBJECTPATH;
   private static final TableDataPath TITLE = VSAssemblyInfo.TITLEPATH;
   private static final String NAME = "Titled";
   private static final String TEXT = "The title";
   private static final String LIGHT_INK = "CAC4D0";
   private static final String NEAR_BLACK = "2B2B2B";
   private static final String BAD_DARK = "E8954A";
   private static final String BAD_LIGHT = "9D5817";
   private static final String MUTED_DARK = "A8A5AD";
   private static final String MUTED_LIGHT = "646464";

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
}
