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
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import inetsoft.util.css.CSSDictionary;
import inetsoft.web.viewsheet.service.PrintLayoutHighlightFixture;
import org.apache.poi.ss.usermodel.PictureData;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84935: a dark modern calendar's weekday names, days and months are seeded light for the dark
 * page behind them. A spreadsheet paints no page, so the calendar's picture is white and they have
 * to go back to near-black, as its title does. The calendars go through the real Excel exporter and
 * the assertions read the picture in the written workbook.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  PrintLayoutHighlightFixture.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExcelCalendarDarkOptOutTest {
   @BeforeEach
   void savePrincipal() {
      principal = ThreadContext.getContextPrincipal();
   }

   @AfterEach
   void restore() throws Exception {
      ThreadContext.setContextPrincipal(principal);
      DataSpace space = DataSpace.getDataSpace();

      if(space.exists("portal", "format.css")) {
         space.delete("portal", "format.css");
         CSSDictionary.resetDictionaryCache();
      }
   }

   @ParameterizedTest(name = "year={0}, double={1}, match={2}")
   @CsvSource({ "false, false, true", "false, false, false", "true, false, true",
                "false, true, true", "true, true, true" })
   void aDarkCalendarIsWrittenInNearBlack(boolean year, boolean dual, boolean match)
      throws Exception
   {
      BufferedImage image = excelPicture(calendar(VizMark.MODERN_DARK, info -> {
         info.setYearViewValue(year);
         info.setViewModeValue(dual ? CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE :
                                  CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      }), match);

      assertBodyInk(image, NEAR_BLACK, 0);

      if(dual) {
         assertBodyInk(image, NEAR_BLACK, image.getWidth() / 2);
      }

      // the header is painted on its own dark band, so it keeps its light ink
      assertTrue(count(image, HEADER_BAND, 0, 0) > image.getWidth(), "the header band");
      assertTrue(count(image, HEADER_INK, 0, 0) > 0, "the header's ink");
   }

   @Test
   void aSelectedDayIsWrittenInNearBlack() throws Exception {
      BufferedImage image = excelPicture(calendar(VizMark.MODERN_DARK, info -> {
         info.setDates(new String[] { "d2026-11-15" });
      }), true);

      assertBodyInk(image, NEAR_BLACK, 0);
      assertTrue(count(image, new Color(0xCCCCE5), 0, 0) > 100, "the selection's highlight");
   }

   @Test
   void anAuthorColourIsKept() throws Exception {
      for(TableDataPath path : List.of(CalendarVSAssemblyInfo.CALENDAR_MONTH_PATH,
                                       VSAssemblyInfo.OBJECTPATH))
      {
         BufferedImage image = excelPicture(calendar(VizMark.MODERN_DARK, info ->
            userFormat(info, path).setForegroundValue("0xff0000")), true);

         assertTrue(count(image, Color.RED, 0, 0) > 0, "red ink set on " + path);
         assertEquals(0, count(image, NEAR_BLACK, 0, BODY_TOP), "near-black, with " + path);
      }
   }

   @Test
   void aStylesheetColourIsKept() throws Exception {
      DataSpace.getDataSpace().withOutputStream("portal", "format.css", out ->
         out.write("CalendarDays { color: #ff0000; }".getBytes(StandardCharsets.UTF_8)));
      CSSDictionary.resetDictionaryCache();

      BufferedImage image = excelPicture(calendar(VizMark.MODERN_DARK, info -> {}), true);

      assertTrue(count(image, Color.RED, 0, 0) > 0, "red ink");
      assertEquals(0, count(image, NEAR_BLACK, 0, BODY_TOP), "near-black");
   }

   // an author's dark fill is painted in the picture, so the light ink is the readable one
   @Test
   void aDarkFillKeepsTheLightInk() throws Exception {
      for(TableDataPath path : List.of(CalendarVSAssemblyInfo.CALENDAR_MONTH_PATH,
                                       VSAssemblyInfo.OBJECTPATH))
      {
         BufferedImage image = excelPicture(calendar(VizMark.MODERN_DARK, info ->
            userFormat(info, path).setBackgroundValue("0x202020")), true);

         assertBodyInk(image, SEEDED_LIGHT, 0);
      }
   }

   // light, or so translucent that it is light over the white cells
   @ParameterizedTest
   @CsvSource({ "0xffff99, 100", "0x202020, 10" })
   void aLightFillGetsNearBlackInk(String fill, int alpha) throws Exception {
      BufferedImage image = excelPicture(calendar(VizMark.MODERN_DARK, info -> {
         VSFormat format = userFormat(info, CalendarVSAssemblyInfo.CALENDAR_MONTH_PATH);
         format.setBackgroundValue(fill);
         format.setAlphaValue(alpha);
      }), true);

      assertBodyInk(image, NEAR_BLACK, 0);
   }

   // neither has a seeded light ink to put back, so the days stay plain black
   @ParameterizedTest
   @ValueSource(strings = { "light", "none" })
   void aCalendarThatIsNotDarkIsUnchanged(String mark) throws Exception {
      BufferedImage image = excelPicture(calendar(
         "light".equals(mark) ? VizMark.MODERN_LIGHT : null, info -> {}), true);

      assertBodyInk(image, Color.BLACK, 0);
   }

   @Test
   void aDarkDropdownIsStillWrittenAsItsTitleCell() throws Exception {
      XSSFWorkbook book = export(calendar(VizMark.MODERN_DARK, info ->
         info.setShowTypeValue(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE)), true);

      assertTrue(book.getAllPictures().isEmpty(), "a dropdown has no picture");
      assertTrue(book.getNumberOfSheets() > 0);
   }

   @Test
   void theLiveCalendarKeepsItsFormats() throws Exception {
      CalendarVSAssembly calendar = calendar(VizMark.MODERN_DARK, info -> {});

      export(calendar, true);

      FormatInfo formats = calendar.getVSAssemblyInfo().getFormatInfo();
      assertEquals(SEEDED_LIGHT,
                   formats.getFormat(CalendarVSAssemblyInfo.CALENDAR_MONTH_PATH).getForeground());
      assertEquals(SEEDED_LIGHT,
                   formats.getFormat(CalendarVSAssemblyInfo.CALENDAR_YEAR_PATH).getForeground());
   }

   // a format that paints the page shows the calendar on it, so the light ink stays
   @Test
   void aFormatThatPaintsThePageKeepsTheLightInk() throws Exception {
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(
         exportBytes(calendar(VizMark.MODERN_DARK, info -> {}),
                     FileFormatInfo.EXPORT_TYPE_PNG, true)));

      assertTrue(count(image, SEEDED_LIGHT, 0, 0) > 0, "the seeded light ink");
      assertEquals(0, count(image, NEAR_BLACK, 0, 0), "near-black ink");
   }

   // the ink with the most pixels: the edges of black text have a few near-black ones too
   private static void assertBodyInk(BufferedImage image, Color ink, int left) {
      int pixels = count(image, ink, left, BODY_TOP);
      assertTrue(pixels > 100, pixels + " body pixels have the ink " + ink);

      for(Color other : List.of(NEAR_BLACK, SEEDED_LIGHT, Color.BLACK)) {
         if(!other.equals(ink)) {
            int others = count(image, other, left, BODY_TOP);
            assertTrue(others < pixels / 4, others + " body pixels have the ink " + other);
         }
      }
   }

   // pixels of a colour right of and below a point, as they show on white
   private static int count(BufferedImage image, Color color, int left, int top) {
      int pixels = 0;

      for(int y = top; y < image.getHeight(); y++) {
         for(int x = left; x < image.getWidth(); x++) {
            Color shown = VSObjectChromeDefaults.flattenOver(
               new Color(image.getRGB(x, y), true), null);
            pixels += shown.equals(color) ? 1 : 0;
         }
      }

      return pixels;
   }

   private static VSFormat userFormat(CalendarVSAssemblyInfo info, TableDataPath path) {
      return info.getFormatInfo().getFormat(path).getUserDefinedFormat();
   }

   static CalendarVSAssembly calendar(VizMark mark, Consumer<CalendarVSAssemblyInfo> setup)
      throws Exception
   {
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, new Worksheet());
      vs.getVSAssemblyInfo().setVizMark(mark);
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      calendar.initDefaultFormat();
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setPixelOffset(new Point(0, 0));
      info.setPixelSize(new Dimension(440, 400));
      info.setTitleValue("Calendar");
      info.setCurrentDate1("2026-11");
      info.setCurrentDate2("2026-11");
      setup.accept(info);

      if(info.isYearView()) {
         info.setCurrentDate1("2026");
         info.setCurrentDate2("2026");
      }

      vs.addAssembly(calendar);
      return calendar;
   }

   private static BufferedImage excelPicture(CalendarVSAssembly calendar, boolean match)
      throws Exception
   {
      List<? extends PictureData> pictures = export(calendar, match).getAllPictures();
      assertEquals(1, pictures.size(), "the calendar's picture");
      return ImageIO.read(new ByteArrayInputStream(pictures.get(0).getData()));
   }

   private static XSSFWorkbook export(CalendarVSAssembly calendar, boolean match)
      throws Exception
   {
      return new XSSFWorkbook(new ByteArrayInputStream(
         exportBytes(calendar, FileFormatInfo.EXPORT_TYPE_EXCEL, match)));
   }

   static byte[] exportBytes(CalendarVSAssembly calendar, int type, boolean match)
      throws Exception
   {
      Viewsheet vs = calendar.getViewsheet();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "test/Bug84935", null);
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, Viewsheet.SHEET_RUNTIME_MODE, null, false, entry);
      ByteArrayOutputStream out = new ByteArrayOutputStream();

      try {
         box.processOnInit();
         box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);

         AbstractVSExporter exporter = (AbstractVSExporter)
            AbstractVSExporter.getVSExporter(type, PortalThemesManager.getColorTheme(), out, false,
                                             null);
         exporter.setAssetEntry(entry);
         exporter.setSandbox(box);
         exporter.setMatchLayout(match);
         exporter.export(box, "Current View", 0, null);
         exporter.write();
      }
      finally {
         box.dispose();
      }

      return out.toByteArray();
   }

   private Principal principal;

   private static final Color NEAR_BLACK = new Color(0x2B2B2B);
   private static final Color SEEDED_LIGHT = new Color(0xE6E0E9);
   private static final Color HEADER_BAND = new Color(0x38383A);
   private static final Color HEADER_INK = new Color(0xCAC4D0);
   // below the title and the month header, above the weekday names
   private static final int BODY_TOP = 85;
}
