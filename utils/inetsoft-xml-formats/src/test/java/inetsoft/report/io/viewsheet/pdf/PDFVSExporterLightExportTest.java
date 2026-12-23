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
package inetsoft.report.io.viewsheet.pdf;

import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.report.Margin;
import inetsoft.report.internal.PainterElementDef;
import inetsoft.report.internal.ElementIterator;
import inetsoft.report.ReportSheet;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85033: what the written PDF of a light export shows. The page content of a dark
 * dashboard exported light is compared with that of the same dashboard made light and exported as
 * designed, on the canvas and through a print layout.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("slow")
@Tag("integration")
class PDFVSExporterLightExportTest {
   @BeforeEach
   void openDashboard() throws Exception {
      rvs = vsResource.getRuntimeViewsheet();
      box = rvs.getViewsheetSandbox().orElseThrow();
      vs = box.getViewsheet();
      components(vs);
      child = vs.clone();
      child.setEntry(rvs.getEntry());
      child.getVSAssemblyInfo().setName("Child");
      child.getVSAssemblyInfo().setPixelOffset(new Point(900, 0));
      mark(child, VizMark.MODERN_DARK);
      mark(vs, VizMark.MODERN_DARK);
      vs.addAssembly(child);
      box.resetAll(new ChangedAssemblyList());
   }

   @Test
   void theCanvasEqualsTheLightDashboards() throws Exception {
      String designed = pdf(false, box);
      String light = pdf(true, box);

      assertTrue(fills(designed).contains(DARK_PAGE), "premise: a dark page");
      assertDarkIsGone(light);
      assertSameContent(designed, pdf(false, box));
      assertSameContent(lightDashboard(), light);
   }

   @Test
   void aPrintLayoutEqualsTheLightDashboards() throws Exception {
      printLayout(vs);
      String designed = pdf(false, box);
      Map<String, String> before = LookDump.of(vs);
      String light = pdf(true, box);

      assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)),
                   "a print layout export works on a copy too");
      assertSame(vs, box.getViewsheet());
      assertTrue(light.contains("HEADERTEXT"), "premise: the print layout is used");
      // the last component, as the converter logs a failure and stops
      assertTrue(light.contains("TABTWO"), "premise: every component is printed");
      assertDarkIsGone(light);
      assertTrue(fills(designed).contains(DARK_LABEL), "premise: dark cards");
      assertSameContent(designed, pdf(false, box));
      assertSameContent(lightDashboard(), light);
   }

   // the layout of an embedded dark sheet, drawn for a light sheet around it
   @Test
   void anInheritedPrintLayoutIsLight() throws Exception {
      for(Assembly assembly : vs.getAssemblies()) {
         if(assembly != vs.getAssembly("Child")) {
            vs.removeAssembly(assembly.getName());
         }
      }

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);
      addTableTitles(child, TABLE, "Crosstab");
      printLayout(child);
      child.setPrimary(true);
      box.resetAll(new ChangedAssemblyList());

      String designed = pdf(false, box);
      assertTableTitles(true, designed, true, TABLE, "Crosstab");
      Map<String, String> before = LookDump.of(vs);
      String light = pdf(true, box);
      assertTableTitles(true, light, false, TABLE, "Crosstab");

      assertTrue(light.contains("HEADERTEXT"), "premise: the child's print layout is used");
      assertTrue(fills(designed).contains(DARK_LABEL), "premise: dark cards");
      assertDarkIsGone(light);
      assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)));
      assertSameContent(designed, pdf(false, box));
   }

   /**
    * Rich titles, on the canvas and through a print layout. Their runs have the inherited ink, a
    * tone, an author's colour, and on a chart a series' colour and a legend key, on a table a badge
    * and a progress bar.
    */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void richTitlesAreLight(boolean layout) throws Exception {
      // last again below, as in lightDashboard()
      vs.removeAssembly("Child");

      for(Viewsheet sheet : new Viewsheet[] { vs, child }) {
         TableVSAssembly table = (TableVSAssembly) sheet.getAssembly(TABLE);
         TableDataVSAssembly freehand = RichTitleTable.FREEHAND.create(
            sheet, "Freehand", table.getSourceInfo(), table.getColumnSelection());
         freehand.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
         add(sheet, freehand, 0, 1100, 300, 100);

         addTableTitles(sheet, TABLE, "Crosstab", "Freehand");

         CategoricalColorFrame frame = new CategoricalColorFrame();
         frame.setDefaultColors(VSChartPaletteDefaults.activePalette(DARK));
         VSChartDimensionRef dim =
            new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "type")));
         dim.setGroupColumnValue("type");
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(dim);
         color.setVisualFrame(frame);
         ((ChartVSAssembly) sheet.getAssembly("Chart")).getVSChartInfo().setColorField(color);
      }

      vs.addAssembly(child);
      box.resetAll(new ChangedAssemblyList());
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) vs.getAssembly("Chart").getInfo();
      SeriesKey series = ChartSeriesTable.of(
         box.getVGraphPair("Chart", true, null).getEGraph(),
         info.getVSChartInfo()).getEntries().get(0).key();

      for(Viewsheet sheet : new Viewsheet[] { vs, child }) {
         ChartVSAssemblyInfo chart = (ChartVSAssemblyInfo) sheet.getAssembly("Chart").getInfo();
         chart.setTitleVisibleValue(true);
         chart.setRichTitle(RichTitleTestHost.title(
            run("t", "TITLEChart", null), run("tone", "TONE", RunColor.tone(Tone.MUTED)),
            run("s", "SERIES", RunColor.series(series)), run("a", "AUTHOR", AUTHOR),
            new KeyRun("k")));
      }

      if(layout) {
         printLayout(vs);
         List<VSAssemblyLayout> items = new ArrayList<>();

         // apart from each other, as the page has no room for all components
         for(String name : new String[] { "Chart", TABLE, "Crosstab", "Freehand" }) {
            items.add(new VSAssemblyLayout(
               name, new Point(0, 160 * items.size()), new Dimension(400, 150)));
         }

         vs.getLayoutInfo().getPrintLayout().setVSAssemblyLayouts(items);
      }

      box.resetAll(new ChangedAssemblyList());
      LookDump.forgetDrawn(box);
      // what the viewer shows
      Color seriesColor = viewerSeriesColor(series);
      String designed = pdf(false, box);
      Map<String, String> before = LookDump.of(vs);
      ResolvedRichTitle viewed = info.resolveRichTitle();
      List<Color> dark = List.of(TITLE_DARK, Tone.MUTED.ink(true), seriesColor);
      List<Color> palette = List.of(VSChartPaletteDefaults.activePalette(DARK));
      assertTrue(palette.contains(seriesColor), "premise: " + seriesColor);
      assertTableTitles(layout, designed, true, TABLE, "Crosstab", "Freehand");
      assertTrue(fills(designed).containsAll(dark), "premise: " + fills(designed));

      String light = pdf(true, box);

      assertTableTitles(layout, light, false, TABLE, "Crosstab", "Freehand");
      assertDarkIsGone(light);
      Set<Color> left = fills(light);
      left.retainAll(dark);
      assertEquals(Set.of(), left);
      assertTrue(fills(light).contains(AUTHOR.resolve(RunColor.Role.INK, false)),
                 "the author's colour stays");
      // a legend key makes the picture of its own colour on first use
      List<String> changed = new ArrayList<>(LookDump.diff(before, LookDump.of(vs)));
      changed.removeIf(line -> line.contains(".swatch.svgs{"));
      assertEquals(List.of(), changed);
      assertEquals(seriesColor, viewerSeriesColor(series));
      assertEquals(viewed, info.resolveRichTitle());
      assertSameContent(designed, pdf(false, box));
      assertSameContent(lightDashboard(), light);
   }

   // through a print layout, that of the dashboard or that of an embedded one
   // A dark chart is queried again, and so is any embedded one, and the fixture's data has no time. A
   // chart that is light already is drawn from the viewer's data, here with a made up time
   @ParameterizedTest
   @CsvSource({ "false,true", "false,false", "true,true", "true,false" })
   void aPrintedFooterIsLightAndHasItsTime(boolean inherited, boolean dark) throws Exception {
      Viewsheet sheet = inherited ? child : vs;

      if(inherited) {
         for(Assembly assembly : vs.getAssemblies()) {
            if(assembly != vs.getAssembly("Child")) {
               vs.removeAssembly(assembly.getName());
            }
         }

         child.setPrimary(true);
      }

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) sheet.getAssembly("Chart").getInfo();
      RichTitle footer = FooterFixtures.updated();
      FooterFixtures.add(footer, 0, 0, run("a", "FOOTAUTHOR", AUTHOR));
      info.setFooter(footer);

      if(!dark) {
         info.setVizMark(VizMark.MODERN_LIGHT);
         info.initDefaultFormat();
      }

      printLayout(sheet);
      // the fixture leaves it at 0, a footer without a size is not drawn
      sheet.getLayoutInfo().getPrintLayout().setScaleFont(1);
      sheet.getLayoutInfo().getPrintLayout().setVSAssemblyLayouts(new ArrayList<>(List.of(
         new VSAssemblyLayout("Chart", new Point(), new Dimension(400, 250)))));
      box.resetAll(new ChangedAssemblyList());
      ViewsheetSandbox own = inherited ? box.getSandbox("Child") : box;
      String name = info.getAbsoluteName();
      assertNotNull(box.getData(name), "premise: the viewer has read it");
      // the fixture's data is embedded, which has no time
      ((DataMap) ReflectionTestUtils.getField(own, "readTimes"))
         .put("Chart", 1_000_000_000_000L, DataMap.NORMAL);
      LookDump.forgetDrawn(box);
      box.getVGraphPair(name, true, null);
      assertEquals(DataTime.of(1_000_000_000_000L), info.getDataTime(), "premise");

      pdf(false, box);
      // a print layout as designed is made from the viewer's own sheet
      DataTime viewed = info.getDataTime();
      ResolvedRichTitle designed = printedTitles.get("Source: Billing");
      Set<Color> designedInks = printed.get("Source: Billing");
      String light = pdf(true, box);
      ResolvedRichTitle drawn = printedTitles.get("Source: Billing");

      String text = FooterFixtures.drawn(drawn);
      assertTrue(text.contains(dark || inherited ? "|Updated \u2014" : "|Updated 2001-09-0"), text);

      if(!dark) {
         assertEquals(FooterFixtures.drawn(designed), text);
      }

      assertEquals(designed.getLaneHeight(), drawn.getLaneHeight());
      assertEquals(Set.of(Tone.MUTED.ink(dark), AUTHOR.resolve(RunColor.Role.INK, dark)),
                   designedInks, "premise");
      assertEquals(Set.of(Tone.MUTED.ink(false), AUTHOR.resolve(RunColor.Role.INK, false)),
                   printed.get("Source: Billing"));
      assertTrue(light.contains("FOOTAUTHOR"), "on the page");
      assertFalse(fills(light).contains(Tone.MUTED.ink(true)));
      assertEquals(viewed, info.getDataTime());
   }

   // one run to a line, so that none is cut
   private static void addTableTitles(Viewsheet sheet, String... names) {
      for(String name : names) {
         TableDataVSAssemblyInfo info =
            (TableDataVSAssemblyInfo) sheet.getAssembly(name).getInfo();
         BadgeRun badge = new BadgeRun("b", "BADGE");
         ProgressRun progress = new ProgressRun("p", "30", "100");
         TitleRun[] runs = {
            run("t", "TITLE" + name, null), run("tone", "WARN", RunColor.tone(Tone.WARNING)),
            run("a", "TABLEAUTHOR", TABLE_AUTHOR), badge, progress };
         RichTitle title = RichTitleTestHost.title(runs[0]);

         for(int i = 1; i < runs.length; i++) {
            title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
            TitleCell cell = new TitleCell(i, 0);
            cell.getRuns().add(runs[i]);
            title.getCells().add(cell);
         }

         info.setTitleVisibleValue(true);
         info.setRichTitle(title);
         info.setPixelSize(new Dimension(info.getPixelSize().width, 260));
      }
   }

   /**
    * The colours the tables' titles are drawn with, on the pages, and for a print layout also title
    * by title from the painters of its report.
    */
   private void assertTableTitles(boolean layout, String pdf, boolean dark, String... names) {
      Color ink = Color.decode(VSTitleChromeDefaults.titleForegroundValue(
         VizContext.of(dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT)));
      Set<Color> expected = new HashSet<>(List.of(
         ink, Tone.WARNING.ink(dark), TABLE_AUTHOR.resolve(RunColor.Role.INK, dark),
         Tone.NEUTRAL.ink(dark), Tone.NEUTRAL.fill(dark), ProgressRun.defaultFill(dark),
         Tone.MUTED.fill(dark)));

      for(String name : names) {
         assertTrue(pdf.contains("TITLE" + name), name);

         if(layout) {
            assertEquals(expected, printed.get("TITLE" + name), name);
         }
      }

      assertTrue(fills(pdf).containsAll(expected), expected + " in " + fills(pdf));
      assertFalse(fills(pdf).contains(Tone.WARNING.ink(!dark)), "the other look");
      assertFalse(fills(pdf).contains(Tone.NEUTRAL.fill(!dark)), "the other look");
   }

   private static Set<Color> colors(ResolvedRichTitle title) {
      Set<Color> colors = new HashSet<>();

      for(ResolvedCell cell : title.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               colors.add(run.getAwtColor());
               colors.add(run.getAwtTrack());

               if(run.getBadge() != null) {
                  colors.add(run.getBadge().getAwtFill());
               }
            }
         }
      }

      colors.remove(null);
      return colors;
   }

   private Color viewerSeriesColor(SeriesKey series) throws Exception {
      return ChartSeriesTable.of(
         box.getVGraphPair("Chart", true, null).getEGraph(),
         ((ChartVSAssembly) vs.getAssembly("Chart")).getVSChartInfo()).colorOf(series);
   }

   private static TextRun run(String id, String text, RunColor color) {
      TextRun run = new TextRun(id, text);
      run.setForeground(color);
      return run;
   }

   // each state has its own sandbox
   @Test
   void everyStateOfOneFileIsLight() throws Exception {
      for(boolean layout : new boolean[] { false, true }) {
         if(layout) {
            printLayout(vs);
         }

         ViewsheetSandbox bookmark = new ViewsheetSandbox(
            vs.clone(), Viewsheet.SHEET_RUNTIME_MODE, rvs.getUser(), false, rvs.getEntry());
         bookmark.resetAll(new ChangedAssemblyList());

         try {
            String one = pdf(true, box);
            String two = pdf(true, box, bookmark);
            assertDarkIsGone(two);
            assertEquals(2 * count(one, "TEXTVALUE"), count(two, "TEXTVALUE"));
            assertTrue(fills(pdf(false, box, bookmark)).contains(DARK_LABEL));
         }
         finally {
            bookmark.dispose();
         }
      }
   }

   @Test
   void theDashboardStaysDarkWhenTheFileCannotBeWritten() throws Exception {
      Map<String, String> before = designedLook();

      for(boolean layout : new boolean[] { false, true }) {
         if(layout) {
            printLayout(vs);
            before = designedLook();
         }

         AbstractVSExporter exporter = exporter(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
               throw new IOException("disk full");
            }
         }, true);

         try {
            exporter.export(box, "View", 0, null);
            exporter.write();
         }
         catch(Exception expected) {
            // the writer logs or throws, depending on where the stream fails
         }

         assertSame(vs, box.getViewsheet());
         assertSame(vs, rvs.getViewsheet());
         assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)));
      }
   }

   private Map<String, String> designedLook() throws Exception {
      pdf(false, box);
      return LookDump.of(vs);
   }

   /** The same dashboard made light with the marks, exported as designed. */
   private String lightDashboard() throws Exception {
      vs.removeAssembly("Child");
      mark(child, VizMark.MODERN_LIGHT);
      mark(vs, VizMark.MODERN_LIGHT);
      vs.addAssembly(child);

      PrintLayout layout = vs.getLayoutInfo().getPrintLayout();

      if(layout != null) {
         VSAssemblyInfo header =
            ((VSEditableAssemblyLayout) layout.getHeaderLayouts().get(0)).getInfo();
         header.setVizMark(VizMark.MODERN_LIGHT);
         header.initDefaultFormat();
      }

      box.resetAll(new ChangedAssemblyList());
      LookDump.forgetDrawn(box);
      return pdf(false, box);
   }

   /** Embedded content keeps its own mark, so a sheet is marked before it is embedded. */
   private static void mark(Viewsheet sheet, VizMark mark) {
      sheet.setViewsheet(null);
      VizModernizeUtil.applyMark(sheet, mark);
   }

   private static void assertDarkIsGone(String pdf) {
      Set<Color> dark = fills(pdf);
      dark.retainAll(Arrays.asList(DARK_PAGE, DARK_VALUE, DARK_INK, DARK_LABEL));
      assertEquals(Set.of(), dark);
   }

   private String pdf(boolean light, ViewsheetSandbox... states) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = exporter(out, light);
      exporter.prepareStates(List.of(states));

      for(int i = 0; i < states.length; i++) {
         exporter.export(states[i], "State" + i, i, null);
      }

      printed.clear();
      printedTitles.clear();

      for(Object report : (List<?>)
         ReflectionTestUtils.getField(exporter, PDFVSExporter.class, "reportList"))
      {
         Enumeration<?> elements = ElementIterator.elements((ReportSheet) report);

         while(elements.hasMoreElements()) {
            if(elements.nextElement() instanceof PainterElementDef element &&
               element.getPainter() instanceof RichTitlePainter painter)
            {
               ResolvedRichTitle title =
                  (ResolvedRichTitle) ReflectionTestUtils.getField(painter, "rt");
               String first =
                  title.getCells().get(0).getLines().get(0).getRuns().get(0).getText();
               printed.put(first, colors(title));
               printedTitles.put(first, title);
            }
         }
      }

      exporter.write();
      return content(out.toByteArray());
   }

   private AbstractVSExporter exporter(OutputStream out, boolean light) {
      AbstractVSExporter exporter = (AbstractVSExporter) AbstractVSExporter.getVSExporter(
         FileFormatInfo.EXPORT_TYPE_PDF, PortalThemesManager.getColorTheme(), out, false, null);
      exporter.setSandbox(box);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setRuntimeViewsheet(rvs);
      exporter.setMatchLayout(true);
      exporter.setLightExport(light);
      return exporter;
   }

   private static void components(Viewsheet vs) {
      TableVSAssembly table = (TableVSAssembly) vs.getAssembly(TABLE);
      table.getTableDataVSAssemblyInfo().setTableStyleValue(null);
      SourceInfo source = table.getSourceInfo();

      TextVSAssembly text = add(vs, new TextVSAssembly(vs, "Text"), 0, 300, 120, 40);
      text.setTextValue("TEXTVALUE");

      ChartVSAssembly chart = add(vs, new ChartVSAssembly(vs, "Chart"), 0, 360, 300, 200);
      chart.setSourceInfo((SourceInfo) source.clone());
      VSChartDimensionRef dim =
         new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "type")));
      dim.setGroupColumnValue("type");
      chart.getVSChartInfo().addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      chart.getVSChartInfo().addYField(agg);

      CrosstabVSAssembly crosstab =
         add(vs, new CrosstabVSAssembly(vs, "Crosstab"), 320, 360, 250, 150);
      crosstab.setSourceInfo((SourceInfo) source.clone());
      VSDimensionRef row = new VSDimensionRef(new ColumnRef(new AttributeRef(null, "type")));
      row.setGroupColumnValue("type");
      VSAggregateRef sum = new VSAggregateRef();
      sum.setColumnValue("wind");
      sum.setFormulaValue("Sum");
      crosstab.getVSCrosstabInfo().setDesignRowHeaders(new DataRef[] { row });
      crosstab.getVSCrosstabInfo().setDesignAggregates(new DataRef[] { sum });

      SelectionListVSAssembly list =
         add(vs, new SelectionListVSAssembly(vs, "List"), 600, 360, 150, 120);
      SelectionListVSAssemblyInfo linfo = (SelectionListVSAssemblyInfo) list.getInfo();
      linfo.setTableName(source.getSource());
      linfo.setDataRef(new ColumnRef(new AttributeRef(null, "type")));

      CheckBoxVSAssembly check = add(vs, new CheckBoxVSAssembly(vs, "Check"), 600, 500, 150, 60);
      ListData data = new ListData();
      data.setDataType(XSchema.STRING);
      data.setLabels(new String[] { "CHECKONE", "CHECKTWO" });
      data.setValues(new Object[] { "one", "two" });
      check.setListData(data);
      check.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);

      add(vs, new GaugeVSAssembly(vs, "Gauge"), 0, 600, 120, 120);
      add(vs, new CalendarVSAssembly(vs, "Calendar"), 150, 600, 200, 200);
      add(vs, new SliderVSAssembly(vs, "Slider"), 400, 600, 200, 60);

      TimeSliderVSAssembly range = add(vs, new TimeSliderVSAssembly(vs, "Range"), 0, 850, 200, 60);
      range.setTableName(source.getSource());
      ColumnRef wind = new ColumnRef(new AttributeRef(null, "wind"));
      wind.setDataType(XSchema.DOUBLE);
      SingleTimeInfo time = new SingleTimeInfo();
      time.setDataRef(wind);
      time.setRangeTypeValue(TimeInfo.NUMBER);
      range.setTimeInfo(time);

      add(vs, new CurrentSelectionVSAssembly(vs, "Container"), 220, 850, 200, 60);
      add(vs, new RadioButtonVSAssembly(vs, "Radio"), 440, 850, 150, 60)
         .setListData((ListData) data.clone());
      add(vs, new ComboBoxVSAssembly(vs, "Combo"), 600, 850, 120, 28);
      add(vs, new SpinnerVSAssembly(vs, "Spinner"), 600, 890, 120, 28);
      add(vs, new TextInputVSAssembly(vs, "Input"), 600, 930, 120, 28);
      add(vs, new RectangleVSAssembly(vs, "Rectangle"), 0, 930, 100, 40);
      add(vs, new LineVSAssembly(vs, "Line"), 120, 930, 100, 1);

      add(vs, new TextVSAssembly(vs, "Tab1"), 0, 1030, 200, 40).setTextValue("TABONE");
      add(vs, new TextVSAssembly(vs, "Tab2"), 0, 1030, 200, 40).setTextValue("TABTWO");
      TabVSAssembly tabs = add(vs, new TabVSAssembly(vs, "Tabs"), 0, 1000, 200, 28);
      tabs.setAssemblies(new String[] { "Tab1", "Tab2" });
      tabs.setSelectedValue("Tab2");
   }

   private static <T extends VSAssembly> T add(Viewsheet vs, T assembly, int x, int y, int width,
                                               int height)
   {
      assembly.initDefaultFormat();
      assembly.getVSAssemblyInfo().setPixelOffset(new Point(x, y));
      assembly.getVSAssemblyInfo().setPixelSize(new Dimension(width, height));
      vs.addAssembly(assembly);
      return assembly;
   }

   private static void printLayout(Viewsheet vs) {
      TextVSAssembly header = new TextVSAssembly(vs, "Header");
      header.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      header.initDefaultFormat();
      header.setTextValue("HEADERTEXT");
      List<VSAssemblyLayout> items = new ArrayList<>();

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof Viewsheet)) {
            Point pos = assembly.getPixelOffset();
            items.add(new VSAssemblyLayout(
               assembly.getName(), new Point(pos.x / 2, pos.y / 2), assembly.getPixelSize()));
         }
      }

      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      page.setMargin(new Margin(1, 0.5, 0.5, 0.5));
      page.setHeaderFromEdge(0.25f);
      PrintLayout layout = new PrintLayout();
      layout.setPrintInfo(page);
      layout.setHeaderLayouts(new ArrayList<>(List.of(new VSEditableAssemblyLayout(
         header.getVSAssemblyInfo(), "Header", new Point(), new Dimension(200, 20)))));
      layout.setVSAssemblyLayouts(items);
      vs.getLayoutInfo().setPrintLayout(layout);
   }

   /** The operators of every page and form, in the order they are written. */
   private static String content(byte[] bytes) {
      Matcher stream = STREAM.matcher(new String(bytes, StandardCharsets.ISO_8859_1));
      StringBuilder content = new StringBuilder();

      while(stream.find()) {
         byte[] data = stream.group(1).getBytes(StandardCharsets.ISO_8859_1);

         try(InputStream in = new InflaterInputStream(new ByteArrayInputStream(data))) {
            content.append(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
         }
         catch(IOException notDeflated) {
            content.append(new String(data, StandardCharsets.ISO_8859_1));
         }
      }

      return content.toString();
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   /** Names the first difference only, as a page is too long for a message. */
   private static void assertSameContent(String expected, String actual) {
      String[] first = expected.split("\n");
      String[] second = actual.split("\n");
      int line = Arrays.mismatch(first, second);

      if(line >= 0) {
         int from = Math.max(0, line - 5);
         fail("line " + line + " of " + first.length + " / " + second.length + ": " +
              Arrays.toString(Arrays.copyOfRange(first, from, line + 5)) + " / " +
              Arrays.toString(Arrays.copyOfRange(second, from, line + 5)));
      }
   }

   /** The fill colours, which text is drawn with too. */
   private static Set<Color> fills(String content) {
      Set<Color> colors = new HashSet<>();
      Matcher fill = FILL.matcher(content);

      while(fill.find()) {
         colors.add(new Color(channel(fill.group(1)), channel(fill.group(2)),
                              channel(fill.group(3))));
      }

      // a grey has an operator of its own
      Matcher gray = GRAY.matcher(content);

      while(gray.find()) {
         int level = channel(gray.group(1));
         colors.add(new Color(level, level, level));
      }

      return colors;
   }

   private static int channel(String value) {
      return (int) Math.round(Double.parseDouble(value) * 255);
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());

   private RuntimeViewsheet rvs;
   private ViewsheetSandbox box;
   private Viewsheet vs;
   private Viewsheet child;
   // the first run's text of each rich title in the last print layout, and all its colours
   private final Map<String, Set<Color>> printed = new HashMap<>();
   private final Map<String, ResolvedRichTitle> printedTitles = new HashMap<>();

   private static final String TABLE = "TableView1";
   private static final VizContext DARK = VizContext.of(VizMark.MODERN_DARK);
   private static final Color DARK_PAGE = VSObjectChromeDefaults.pageBackground(DARK);
   private static final Color DARK_VALUE =
      Color.decode(VSOutputChromeDefaults.valueForegroundValue(DARK));
   private static final Color DARK_INK =
      Color.decode(VSObjectChromeDefaults.darkForegroundValue());
   private static final Color TITLE_DARK =
      Color.decode(VSTitleChromeDefaults.titleForegroundValue(DARK));
   private static final RunColor TABLE_AUTHOR = RunColor.parse("#8a2be2");
   private static final RunColor AUTHOR = RunColor.parse("#19766d");
   private static final Color DARK_LABEL = VSChartChromeDefaults.labelColor(DARK);
   private static final Pattern FILL = Pattern.compile("([\\d.]+) ([\\d.]+) ([\\d.]+) rg\\b");
   private static final Pattern GRAY = Pattern.compile("([\\d.]+) g\\b");
   private static final Pattern STREAM =
      Pattern.compile("stream\r?\n(.*?)\r?\n?endstream", Pattern.DOTALL);
}
