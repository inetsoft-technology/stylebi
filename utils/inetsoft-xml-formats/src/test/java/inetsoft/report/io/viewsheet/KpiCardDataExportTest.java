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
package inetsoft.report.io.viewsheet;

import inetsoft.report.PdfAltTexts;
import inetsoft.report.PdfContent;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import inetsoft.util.CancelledException;
import inetsoft.util.LockRestoreException;
import inetsoft.util.script.ScriptException;
import inetsoft.util.swap.SwapFileReadException;
import org.apache.poi.xslf.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openxmlformats.schemas.presentationml.x2006.main.CTGroupShape;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.PathIterator;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Files of a KPI card whose numbers are read from a table during the export.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardDataExportTest {
   enum Format {
      HTML(FileFormatInfo.EXPORT_TYPE_HTML), PDF(FileFormatInfo.EXPORT_TYPE_PDF),
      PRINT(FileFormatInfo.EXPORT_TYPE_PDF), POWERPOINT(FileFormatInfo.EXPORT_TYPE_POWERPOINT),
      EXCEL(FileFormatInfo.EXPORT_TYPE_EXCEL), SVG(-1),
      PNG(FileFormatInfo.EXPORT_TYPE_PNG);

      Format(int type) {
         this.type = type;
      }

      // SVG has outlines and PNG has pixels
      boolean hasWords() {
         return this != SVG && this != PNG;
      }

      private final int type;
   }

   // June 33,000 after 30,000 in May; 33,000 of 44,000 are 75 %
   @ParameterizedTest
   @EnumSource(Format.class)
   void theNumbersOfTheTableAreInTheFile(Format format) throws Exception {
      sheet.table(SALES, KpiCardExportFixture.rows(MONTHS));
      sheet.table("Other", KpiCardExportFixture.rows(new Object[] { "2024-06-10", 7 }));
      TextVSAssembly card = card("Card1", SALES);
      byte[] file = export(format);

      if(format.hasWords()) {
         assertEquals(List.of("New MRR, $33,000, trend from $10,000 to $33,000, " +
                                 "up 10.0% vs previous month, 75% of target $44,000"),
                      sentences(format, file));

         if(format != Format.EXCEL) {
            String words = words(format, file);

            for(String piece : List.of("New MRR", "$33,000", "10.0%", "vs previous month",
                                       "75% of target $44,000"))
            {
               assertEquals(1, count(words, piece), piece + " in " + words);
            }
         }
      }

      // the same card with the numbers worked out by hand
      chart.vs().removeAssembly(card);
      card("Card1", "Other");
      assertFalse(Arrays.equals(drawn(format, file), drawn(format, export(format))),
                  "control: the numbers of another table");
      chart.cardData("Card1", KpiCardData.builder()
         .value(33000d).previous(30000d).change(3000d).percentChange(0.1).target(44000d)
         .targetChange(-11000d).targetPercent(0.75).compareLabel("vs previous month")
         .targetLabel("75% of target $44,000")
         .trend(Arrays.asList(10000d, 20000d, null, 25000d, 30000d, 33000d)).build());
      assertArrayEquals(drawn(format, file), drawn(format, export(format)));
   }

   // the area ends with the value on top, and nothing is drawn over the month without a row
   @Test
   void theTrendHasTheHeightsOfTheMonths() throws Exception {
      sheet.table(SALES, KpiCardExportFixture.rows(MONTHS));
      card("Card1", SALES);
      PdfContent pdf = new PdfContent(new String(export(Format.PDF),
                                                 StandardCharsets.ISO_8859_1));
      TreeMap<Long, Double> tops = new TreeMap<>();

      for(int i = 0; i < pdf.fills().size(); i++) {
         if(Math.abs(pdf.fills().get(i).alpha() - 0.15) < 0.01) {
            double[] at = new double[6];

            for(PathIterator path = pdf.fillShapes().get(i).getPathIterator(null, 0.1);
                !path.isDone(); path.next())
            {
               if(path.currentSegment(at) != PathIterator.SEG_CLOSE) {
                  tops.merge(Math.round(at[0]), at[1], Math::min);
               }
            }
         }
      }

      assertEquals(5, tops.size(), "months with a row: " + tops);
      List<Double> y = new ArrayList<>(tops.values());
      List<Long> x = new ArrayList<>(tops.keySet());
      double unit = (y.get(0) - y.get(4)) / 23;
      assertTrue(unit > 0.2, "premise: high enough, " + tops);
      assertEquals(13 * unit, y.get(1) - y.get(4), 0.1, "February");
      assertEquals(8 * unit, y.get(2) - y.get(4), 0.1, "April");
      assertEquals(3 * unit, y.get(3) - y.get(4), 0.1, "May");
      assertEquals(2 * (x.get(1) - x.get(0)), x.get(2) - x.get(1), 1.1, "the gap of March");
   }

   // the viewer picked May on it: 30,000 after 25,000 in April
   @ParameterizedTest
   @EnumSource(value = Format.class, names = { "HTML", "PDF", "PRINT", "POWERPOINT", "EXCEL" })
   void aCalendarThatIsHiddenOnPrintKeepsTheComparison(Format format) throws Exception {
      sheet.table(SALES, KpiCardExportFixture.rows(MONTHS));
      card("Card1", SALES);
      CalendarVSAssembly calendar = new CalendarVSAssembly(chart.vs(), "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setTableName(SALES);
      info.setDataRef(KpiCardExportFixture.column(
         KpiCardExportFixture.DAY, XSchema.TIME_INSTANT));
      info.setPixelOffset(new Point(40, 400));
      chart.vs().addAssembly(calendar);
      pick(calendar, "m2024-4");
      String may = "New MRR, $30,000, trend from $10,000 to $30,000, " +
         "up 20.0% vs previous month, 68% of target $44,000";

      for(String visible : List.of("show", "hide on print and export")) {
         info.setVisibleValue(visible);
         forget();
         byte[] file = export(format);
         assertEquals(List.of(may), sentences(format, file).stream()
            .filter(sentence -> sentence.startsWith("New MRR")).toList(), visible);

         if(format == Format.HTML) {
            assertEquals(visible.equals("show"),
                         new String(file, StandardCharsets.UTF_8).contains("Calendar1"),
                         "premise: the calendar is in the file");
         }
      }

      // the author's own filter, which leaves no other month
      info.setVisibleValue("hide");
      forget();
      String hidden = sentences(format, export(format)).get(0);
      assertTrue(hidden.startsWith("New MRR, $30,000") && !hidden.contains("previous"),
                 "control: " + hidden);
   }

   // a manual export: the card says that its numbers are missing, and the others are whole
   @ParameterizedTest
   @EnumSource(Format.class)
   void aCardWhoseTableFailsLeavesTheFile(Format format) throws Exception {
      AtomicInteger reads = broken(() -> {
         throw new IllegalStateException("the database is down");
      });
      byte[] file = export(format);

      assertTrue(reads.get() > 0, "premise: read during the export");
      TextVSAssembly bad = (TextVSAssembly) chart.vs().getAssembly("Bad");
      KpiCardData data = ((TextVSAssemblyInfo) bad.getVSAssemblyInfo()).getCardData();
      assertTrue(data == null || data.value() == null);

      if(!format.hasWords()) {
         chart.cardData("Bad", KpiCardData.EMPTY);
         assertArrayEquals(file, export(format), "as a card without numbers");
         chart.cardData("Bad", KpiCardData.builder().value(1d).build());
         assertFalse(Arrays.equals(file, export(format)), "control");
         return;
      }

      List<String> sentences = sentences(format, file);
      assertEquals(2, sentences.size(), sentences + "");
      assertTrue(sentences.contains("New MRR, \u2014"), "no old and no wrong number: " + sentences);
      assertTrue(sentences.stream().anyMatch(s -> s.contains("$33,000, up 10.0% vs previous")),
                 sentences + "");
      String words = words(format, file);
      assertEquals(1, count(words, "after"), "the text after it");

      if(format != Format.EXCEL) {
         assertEquals(2, count(words, "New MRR"));
         assertEquals(1, count(words, "$33,000"));
      }
   }

   // the reads of a scheduled run throw, as its file must not go out without the number
   @ParameterizedTest
   @EnumSource(Format.class)
   void aFailedLoadEndsTheExport(Format format) throws Exception {
      for(boolean wrapped : new boolean[] { false, true }) {
         TableLoadException failure =
            new TableLoadException("Query1", new RuntimeException("down"));
         AtomicInteger reads = broken(() -> {
            throw wrapped ? new IllegalStateException(failure) : failure;
         });
         Throwable thrown = assertThrows(
            Throwable.class, () -> export(format), "wrapped " + wrapped);

         assertSame(failure, TableLoadException.find(thrown), thrown + "");
         assertTrue(reads.get() > 0, "premise: read during the export");
         clear();
      }
   }

   // going on would leave the objects after the card without their values
   @ParameterizedTest
   @EnumSource(Format.class)
   void aReadThatIsCancelledOrLostEndsTheExport(Format format) throws Exception {
      Map<String, Runnable> causes = new LinkedHashMap<>();
      causes.put("CancelledException", () -> chart.box().getQueryManager("Bad").cancel());
      causes.put("SwapFileReadException", () -> {
         throw new SwapFileReadException(new File("lost"), new IOException("lost"));
      });
      causes.put("LockRestoreException", () -> {
         throw new LockRestoreException("lock");
      });

      causes.put("ScriptException", () -> {
         ScriptException stopped = new ScriptException("stopped");
         stopped.setStopped(true);
         throw stopped;
      });

      for(Map.Entry<String, Runnable> cause : causes.entrySet()) {
         AtomicInteger reads = broken(cause.getValue());
         Throwable thrown = assertThrows(Throwable.class, () -> export(format), cause.getKey());

         assertEquals(cause.getKey(), thrown.getClass().getSimpleName());
         assertTrue(reads.get() > 0, "premise: read during the export");
         clear();
      }

      broken(() -> {
         throw new IllegalStateException("the database is down");
      });
      later();
      byte[] file = export(format);

      if(format.hasWords()) {
         assertEquals(1, count(words(format, file), "later 2"), "control: the text after it");
      }
   }

   // also when the card's own dashboard or container isn't the exported one
   @ParameterizedTest
   @EnumSource(Format.class)
   void aCancelledReadInsideAnotherObjectEndsTheExport(Format format) throws Exception {
      for(boolean embedded : new boolean[] { false, true }) {
         AtomicInteger reads = broken(() -> {
            throw new CancelledException("cancelled");
         });

         if(embedded) {
            TextVSAssembly card = (TextVSAssembly) chart.vs().getAssembly("Bad");
            Viewsheet inner = new Viewsheet();
            ReflectionTestUtils.setField(inner, "ws", chart.box().getWorksheet());
            inner.setEntry(chart.rvs().getEntry());
            inner.getVSAssemblyInfo().setName("Inner1");
            chart.vs().removeAssembly("Bad");
            card = (TextVSAssembly) card.clone();
            card.setViewsheet(inner);
            inner.addAssembly(card);
            chart.vs().addAssembly(inner);
            inner.layout();
            chart.box().getSandbox("Inner1").resetDataMap("Bad");
         }
         else {
            GroupContainerVSAssembly group = new GroupContainerVSAssembly(chart.vs(), "Group1");
            group.setAssemblies(new String[] { "Bad" });
            group.setPixelOffset(new Point(40, 60));
            group.setPixelSize(new Dimension(300, 180));
            chart.vs().addAssembly(group);
         }

         forget();
         reads.set(0);
         assertThrows(CancelledException.class, () -> export(format), "embedded " + embedded);
         assertTrue(reads.get() > 0, "premise: read during the export");
         chart.vs().removeAssembly(embedded ? "Inner1" : "Group1");
         clear();
      }
   }

   // as before there were cards
   @ParameterizedTest
   @EnumSource(Format.class)
   void aCancelledValueOfATextLeavesTheFile(Format format) throws Exception {
      sheet.table(SALES, KpiCardExportFixture.rows(MONTHS));
      card("Good", SALES);
      TextVSAssembly text = later();
      AtomicInteger runs = new AtomicInteger();
      ReflectionTestUtils.setField(
         text.getVSAssemblyInfo(), "textValue", new DynamicValue("='cancelled'") {
            @Override
            public void setRValue(Object value) {
               if("cancelled".equals(value)) {
                  runs.incrementAndGet();
                  throw new CancelledException("cancelled");
               }

               super.setRValue(value);
            }
         });
      byte[] file = export(format);

      assertTrue(runs.get() > 0, "premise");

      if(format.hasWords()) {
         assertEquals(1, sentences(format, file).size(), "the card");
      }
   }

   private TextVSAssembly later() throws Exception {
      TextVSAssembly text =
         sheet.plain("Zlast", new Rectangle(360, 260, 220, 40), VizMark.MODERN_LIGHT, "x");
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setTextValue("='later ' + (1 + 1)");
      return text;
   }

   private void clear() {
      for(String name : List.of("Bad", "Good", "Text1")) {
         chart.vs().removeAssembly(name);
      }
   }

   /**
    * Adds the card Bad, whose table fails, a good card and a text.
    * @param failure runs at each look at a row of its table.
    * @return the number of looks at the rows.
    */
   private AtomicInteger broken(Runnable failure) throws Exception {
      AtomicInteger reads = new AtomicInteger();
      // other rows than the good table's, which the cache would hand over
      XEmbeddedTable data = KpiCardExportFixture.failing(() -> {
         reads.incrementAndGet();
         failure.run();
      }, new Object[] { "2024-05-10", 1 }, new Object[] { "2024-06-10", 2 });
      sheet.table(SALES, KpiCardExportFixture.rows(MONTHS));
      sheet.table("Broken", data);
      card("Bad", "Broken");
      card("Good", SALES).setPixelOffset(new Point(360, 60));
      sheet.plain("Text1", new Rectangle(40, 260, 220, 40), VizMark.MODERN_LIGHT, "after");
      forget();
      reads.set(0);
      return reads;
   }

   // so that the export reads the data
   private void forget() {
      AssetDataCache.getCache().clearCache();
      Arrays.stream(chart.vs().getAssemblies())
         .forEach(assembly -> chart.box().resetDataMap(assembly.getName()));
   }

   private TextVSAssembly card(String name, String table) {
      return sheet.full(
         name, table, new Rectangle(40, 60, 300, 180), VizMark.MODERN_LIGHT, card -> {
            card.setTargetValue("44000");
            card.setTrendPoints(6);
         });
   }

   private void pick(CalendarVSAssembly calendar, String... dates) throws Exception {
      chart.box().lockWrite();

      try {
         chart.box().processChange(calendar.getAbsoluteName(), calendar.setDates(dates),
                                   new ChangedAssemblyList(true));
      }
      finally {
         chart.box().unlockWrite();
      }
   }

   private byte[] export(Format format) throws Exception {
      if(format == Format.PRINT) {
         sheet.print(1, Arrays.stream(chart.vs().getAssemblies())
            .filter(TextVSAssembly.class::isInstance)
            .map(text -> new VSAssemblyLayout(
               text.getName(), ((VSAssembly) text).getPixelOffset(),
               ((VSAssembly) text).getPixelSize())).toArray(VSAssemblyLayout[]::new));
      }

      if(format == Format.SVG) {
         ByteArrayOutputStream out = new ByteArrayOutputStream();
         sheet.write(new SVGVSExporter(out));
         return out.toByteArray();
      }

      return format.type == FileFormatInfo.EXPORT_TYPE_PDF ?
         sheet.pdf(true).getBytes(StandardCharsets.ISO_8859_1) : sheet.export(format.type);
   }

   // without the dates and the IDs of a file
   private static byte[] drawn(Format format, byte[] file) throws Exception {
      return format == Format.SVG || format == Format.PNG ? file :
         (sentences(format, file) + words(format, file)).getBytes(StandardCharsets.UTF_8);
   }

   private static List<String> sentences(Format format, byte[] file) throws Exception {
      List<String> sentences = new ArrayList<>();

      switch(format) {
      case HTML -> {
         Matcher label = Pattern.compile("aria-label='([^']*)'")
            .matcher(new String(file, StandardCharsets.UTF_8));

         while(label.find()) {
            sentences.add(label.group(1));
         }
      }
      case PDF, PRINT -> sentences.addAll(
         PdfAltTexts.altTexts(new String(file, StandardCharsets.ISO_8859_1)));
      case POWERPOINT -> {
         for(XSLFShape shape : slide(file)) {
            if(shape instanceof XSLFGroupShape group) {
               sentences.add(((CTGroupShape) group.getXmlObject()).getNvGrpSpPr().getCNvPr()
                                .getDescr());
            }
         }
      }
      case EXCEL -> {
         for(XSSFShape shape : shapes(file)) {
            if(shape instanceof XSSFPicture picture) {
               sentences.add(picture.getCTPicture().getNvPicPr().getCNvPr().getDescr());
            }
         }
      }
      default -> throw new IllegalArgumentException(format + "");
      }

      return sentences;
   }

   // the drawn texts, for a workbook those beside its pictures
   private static String words(Format format, byte[] file) throws Exception {
      return switch(format) {
         case HTML -> new String(file, StandardCharsets.UTF_8).replaceAll("<[^>]*>", "|");
         case PDF, PRINT ->
            new PdfContent(new String(file, StandardCharsets.ISO_8859_1)).text();
         case POWERPOINT -> words(slide(file));
         case EXCEL -> String.join("|", shapes(file).stream()
            .filter(XSSFSimpleShape.class::isInstance)
            .map(shape -> ((XSSFSimpleShape) shape).getText()).toList());
         default -> throw new IllegalArgumentException(format + "");
      };
   }

   private static String words(List<XSLFShape> shapes) {
      StringBuilder words = new StringBuilder();

      for(XSLFShape shape : shapes) {
         words.append(shape instanceof XSLFGroupShape group ? words(group.getShapes()) :
                         shape instanceof XSLFTextShape text ? text.getText() + "|" : "");
      }

      return words.toString();
   }

   private static List<XSLFShape> slide(byte[] file) throws Exception {
      return new XMLSlideShow(new ByteArrayInputStream(file)).getSlides().get(0).getShapes();
   }

   private static List<XSSFShape> shapes(byte[] file) throws Exception {
      return new XSSFWorkbook(new ByteArrayInputStream(file)).getSheetAt(0).getDrawingPatriarch()
         .getShapes();
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   private static final String SALES = KpiCardExportFixture.SALES;
   private static final Object[][] MONTHS = {
      { "2024-01-10", 10000 }, { "2024-02-10", 20000 }, { "2024-04-10", 25000 },
      { "2024-05-10", 18000 }, { "2024-05-31", 12000 }, { "2024-06-10", 20000 },
      { "2024-06-30", 13000 } };

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
}
