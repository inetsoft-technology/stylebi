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

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.report.painter.BarPresenter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.*;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * A KPI card in an open dashboard, and the normal text a format without cards writes for it.
 */
public final class KpiCardExportFixture {
   public KpiCardExportFixture(TitleRunScriptFixture chart) {
      this.chart = chart;
   }

   /**
    * Adds a card that shows {@link #LABEL} over {@link #VALUE}, with a stored presenter, URL and
    * auto-size, which a card doesn't use.
    */
   public TextVSAssembly card() throws Exception {
      TextVSAssembly text = text();
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setPresenterValue(new PresenterRef(BarPresenter.class.getName()));
      info.setAutoSizeValue(true);
      info.setUrlValue(true);
      KpiCard card = new KpiCard();
      card.setLabel(LABEL);
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      chart.cardData(NAME, KpiCardData.builder().value(41200d).build());
      chart.view(NAME);
      return text;
   }

   /**
    * Adds the {@link #card} without the modern mark, which is written as text.
    */
   public TextVSAssembly unmarkedCard() throws Exception {
      TextVSAssembly card = card();
      card.getVSAssemblyInfo().setVizMark(null);
      return card;
   }

   /**
    * Adds the normal text that has the card's text, in its place and format.
    */
   public TextVSAssembly twin() throws Exception {
      TextVSAssembly text = text();
      text.setTextValue(LABEL + "\n" + VALUE);
      chart.view(NAME);
      return text;
   }

   /**
    * Adds a card with every piece: icon, label, value, change, comparison, target with its bar, and
    * trend. It reads the table {@link #SALES}, whose rows are {@link #ROWS} if there is none yet.
    * @param settings changes its settings before its pieces are built.
    */
   public TextVSAssembly full(String name, Rectangle bounds, VizMark mark,
                              Consumer<KpiCard> settings) throws Exception
   {
      if(chart.box().getWorksheet().getAssembly(SALES) == null) {
         table(SALES, rows(ROWS));
      }

      TextVSAssembly text = full(name, SALES, bounds, mark, settings);
      chart.view(name);
      assertNull(((TextVSAssemblyInfo) text.getVSAssemblyInfo()).getCardData().error());
      return text;
   }

   /**
    * Adds the {@link #full} card of a table without reading it.
    */
   public TextVSAssembly full(String name, String table, Rectangle bounds, VizMark mark,
                              Consumer<KpiCard> settings)
   {
      TextVSAssembly text = new TextVSAssembly(chart.vs(), name);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(mark);
      text.initDefaultFormat();
      info.setPixelOffset(bounds.getLocation());
      info.setPixelSize(bounds.getSize());
      info.setScalarBindingInfo(sum(table));
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue("$#,##0");
      KpiCard card = new KpiCard();
      card.setLabel(LABEL);
      card.setDateField(DAY);
      card.setComparison(KpiCard.Comparison.PREVIOUS_PERIOD);
      card.setTargetValue("50000");
      card.setTrend(KpiCard.Trend.AREA);
      card.setIcon("mail");
      card.setIconCircle(true);
      settings.accept(card);
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      info.seedCardChrome();
      chart.vs().addAssembly(text);
      return text;
   }

   /**
    * Adds a table with a day and an amount to the worksheet, or replaces it. Its cards and texts
    * read it with their next view.
    */
   public void table(String name, XEmbeddedTable data) {
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(chart.box().getWorksheet(), name);
      table.setEmbeddedData(data);
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(column(DAY, XSchema.TIME_INSTANT));
      columns.addAttribute(column(AMOUNT, XSchema.DOUBLE));
      table.setColumnSelection(columns, false);
      table.setColumnSelection(columns.clone(), true);
      chart.box().getWorksheet().addAssembly(table);
      Arrays.stream(chart.vs().getAssemblies())
         .forEach(assembly -> chart.box().resetDataMap(assembly.getName()));
   }

   /**
    * @param rows a day like "2024-06-30" and an amount each.
    */
   public static XEmbeddedTable rows(Object[]... rows) {
      return new XEmbeddedTable(TYPES, cells(rows));
   }

   /**
    * Gets rows that can't be read, as if the database failed.
    * @param read runs at each look at a row, and throws.
    */
   public static XEmbeddedTable failing(Runnable read, Object[]... rows) {
      return new XEmbeddedTable(TYPES, cells(rows)) {
         @Override
         public Object getObject(int row, int column) {
            if(row > 0) {
               read.run();
            }

            return super.getObject(row, column);
         }
      };
   }

   private static Object[][] cells(Object[][] rows) {
      List<Object[]> cells = new ArrayList<>();
      cells.add(new Object[] { DAY, AMOUNT });

      for(Object[] row : rows) {
         cells.add(new Object[] {
            Timestamp.valueOf(row[0] + " 10:00:00"), ((Number) row[1]).doubleValue() });
      }

      return cells.toArray(new Object[0][]);
   }

   public static ColumnRef column(String name, String type) {
      ColumnRef column = new ColumnRef(new AttributeRef(null, name));
      column.setDataType(type);
      return column;
   }

   /**
    * Gets the binding to the sum of a table's amounts.
    */
   public static ScalarBindingInfo sum(String table) {
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName(table);
      binding.setColumnValue(AMOUNT);
      binding.setColumn(column(AMOUNT, XSchema.DOUBLE));
      binding.setAggregateValue("Sum");
      binding.changeColumnType("Sum", XSchema.DOUBLE);
      return binding;
   }

   public void remove() {
      chart.vs().removeAssembly(NAME);
   }

   /**
    * Gives the dashboard a print layout that shows only the text.
    */
   public void print() {
      PrintLayout layout = new PrintLayout();
      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      layout.setPrintInfo(page);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(
         new VSAssemblyLayout(NAME, new Point(20, 30), new Dimension(220, 100)))));
      chart.vs().getLayoutInfo().setPrintLayout(layout);
   }

   /**
    * Gives the dashboard a print layout with the objects at these places, on letter paper without
    * margins, where a pixel is a point.
    */
   public void print(float scaleFont, VSAssemblyLayout... places) {
      PrintLayout layout = new PrintLayout();
      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      layout.setPrintInfo(page);
      layout.setScaleFont(scaleFont);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(places)));
      chart.vs().getLayoutInfo().setPrintLayout(layout);
   }

   /**
    * Adds a normal text in the place of a card.
    */
   public TextVSAssembly plain(String name, Rectangle bounds, VizMark mark, String value)
      throws Exception
   {
      TextVSAssembly text = new TextVSAssembly(chart.vs(), name);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(mark);
      text.initDefaultFormat();
      info.setPixelOffset(bounds.getLocation());
      info.setPixelSize(bounds.getSize());
      text.setTextValue(value);
      chart.vs().addAssembly(text);
      chart.view(name);
      return text;
   }

   /**
    * Exports a dashboard to no format, for what an export runs.
    */
   public static void export(ViewsheetSandbox box) throws Exception {
      AbstractVSExporter exporter = mock(
         AbstractVSExporter.class,
         withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
      doNothing().when(exporter).writeText(any(VSAssembly.class), any());
      exporter.export(box, "Current View", 0, null);
   }

   /**
    * Exports the dashboard to a format of {@link FileFormatInfo}.
    */
   public byte[] export(int type) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = (AbstractVSExporter) AbstractVSExporter.getVSExporter(
         type, PortalThemesManager.getColorTheme(), out, false, null);
      write(exporter);
      return out.toByteArray();
   }

   public void write(AbstractVSExporter exporter) throws Exception {
      exporter.setSandbox(chart.box());
      exporter.setAssetEntry(chart.rvs().getEntry());
      exporter.setRuntimeViewsheet(chart.rvs());
      exporter.setMatchLayout(true);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
   }

   /**
    * Exports the dashboard to an uncompressed PDF.
    * @return the file's bytes as ISO-8859-1 text.
    */
   public String pdf(boolean tagged) throws Exception {
      String compress = SreeEnv.getProperty("pdf.compress.text");
      String accessible = SreeEnv.getProperty("accessibility.enabled");
      SreeEnv.setProperty("pdf.compress.text", "false");
      SreeEnv.setProperty("accessibility.enabled", tagged + "");

      try {
         return new String(export(FileFormatInfo.EXPORT_TYPE_PDF), StandardCharsets.ISO_8859_1);
      }
      finally {
         SreeEnv.setProperty("pdf.compress.text", compress);
         SreeEnv.setProperty("accessibility.enabled", accessible);
      }
   }

   /**
    * Changes the pieces of a card that is worked out.
    */
   public static KpiCardDrawing withTitle(KpiCardDrawing card, ResolvedRichTitle title) {
      return new KpiCardDrawing(card.box(), card.info(), card.geometry(), card.frame(), title,
                                card.insets(), card.alt());
   }

   /**
    * Gets pieces that can't be drawn after some whole cells: a badge without its parts.
    */
   public static ResolvedRichTitle broken(ResolvedRichTitle rich, int whole) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 100, 20);
      cell.getLines().add(new ResolvedLine(0, 0, 100, 20, 14, List.of(ResolvedRun.badge(
         "x", new Font("Dialog", Font.PLAIN, 12), Color.RED, 0, 0, 70, 20, 12, null))));
      List<ResolvedCell> cells = new ArrayList<>(
         rich.getCells().subList(0, Math.min(whole, rich.getCells().size())));
      cells.add(cell);
      ResolvedRichTitle broken = new ResolvedRichTitle(
         rich.getWidth(), new int[] { rich.getWidth() }, new int[] { 20 }, cells);
      broken.setLaneHeight(rich.getLaneHeight());
      return broken;
   }

   private TextVSAssembly text() {
      TextVSAssembly text = new TextVSAssembly(chart.vs(), NAME);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();
      info.setPixelOffset(new Point(20, 700));
      info.setPixelSize(new Dimension(220, 100));
      info.setPadding(new Insets(12, 12, 12, 12));
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue("$#,##0.00");
      format.setBackgroundValue("0xffffcc");
      format.setBordersValue(new Insets(4097, 4097, 4097, 4097));
      chart.vs().addAssembly(text);
      return text;
   }

   public static final String NAME = "Card1";
   public static final String LABEL = "New MRR";
   public static final String VALUE = "$41,200.00";
   public static final String SALES = "CardSales";
   public static final String DAY = "Day";
   public static final String AMOUNT = "Amount";
   // $41,200 in June 2024, 6.2 % more than in May and 82 % of 50,000, and no row in March
   public static final Object[][] ROWS = {
      { "2024-01-10", 10000 }, { "2024-02-10", 20000 }, { "2024-04-10", 0 },
      { "2024-05-31", 38795 }, { "2024-06-10", 30000 }, { "2024-06-30", 11200 } };
   private static final String[] TYPES = { XSchema.TIME_INSTANT, XSchema.DOUBLE };
   private final TitleRunScriptFixture chart;
}
