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

import inetsoft.report.ReportElement;
import inetsoft.report.SectionBand;
import inetsoft.report.StyleConstants;
import inetsoft.report.TabularSheet;
import inetsoft.report.internal.*;
import inetsoft.report.TextLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.mockito.ArgumentCaptor;
import java.awt.Dimension;
import java.awt.Point;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Insets;
import java.awt.Rectangle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Feature #83691: the print layout draws a marked chart's rich title as a painter over an
 * empty title text box.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VsToReportConverterRichTitleTest {
   private static final String SECTION = "section1";

   @Test
   void aMarkedRichTitleAddsAPainterOverAnEmptyTextBox() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      Insets pad = info.getTitlePadding() == null ? new Insets(0, 0, 0, 0) :
         info.getTitlePadding();
      Rectangle tbounds = new Rectangle(20, 30, 400, 40);

      SectionBand band = print(info, tbounds);

      List<PainterElementDef> painters = richPainters(band);
      assertEquals(1, painters.size());
      assertInstanceOf(RichTitlePainter.class, painters.get(0).getPainter());
      assertEquals(new Rectangle(tbounds.x + pad.left, tbounds.y + pad.top,
                                 tbounds.width - pad.left - pad.right,
                                 tbounds.height - pad.top - pad.bottom),
                   band.getBounds(band.getElementIndex(painters.get(0))));

      TextBoxElementDef box = elements(band, TextBoxElementDef.class).get(0);
      assertEquals("", text(box));
      assertEquals(box.getZIndex() + 1, painters.get(0).getZIndex());
   }

   @Test
   void theTitleBorderInsetsThePainter() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      // 3, 3, 2 and 1 pixels at the top, left, bottom and right
      VSCompositeFormat fmt = new VSCompositeFormat();
      info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, fmt);
      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THICK_LINE, StyleConstants.MEDIUM_LINE,
         StyleConstants.THIN_LINE));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));
      Rectangle tbounds = new Rectangle(20, 30, 400, 60);

      SectionBand band = print(info, tbounds);

      PainterElementDef painter = richPainters(band).get(0);
      Rectangle content = new Rectangle(20 + 8 + 3, 30 + 4 + 3, 400 - 16 - 4, 60 - 8 - 5);
      assertEquals(content, band.getBounds(band.getElementIndex(painter)));
      // laid out at the content width
      assertEquals(content.width, painter.getPainter().getPreferredSize().width);
   }

   @Test
   void anUnmarkedRichTitlePrintsItsOneLineText() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(null);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      String oneLine = info.getTitle();

      SectionBand band = print(info, new Rectangle(20, 30, 400, 40));

      assertTrue(richPainters(band).isEmpty());
      assertFalse(oneLine.isEmpty());
      assertEquals(oneLine, text(elements(band, TextBoxElementDef.class).get(0)));
   }

   @Test
   void aPlainTitlePrintsAsBefore() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);

      SectionBand band = print(info, new Rectangle(20, 30, 400, 40));

      assertTrue(richPainters(band).isEmpty());
      assertEquals("Chart", text(elements(band, TextBoxElementDef.class).get(0)));
   }

   @Test
   void thePrintLayoutKeepsTheChartsLook() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_DARK);
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));

      SectionBand band = print(info, new Rectangle(20, 30, 400, 40));

      RichTitlePainter painter = (RichTitlePainter) richPainters(band).get(0).getPainter();
      ResolvedRun run =
         painter.getTitle().getCells().get(0).getLines().get(0).getRuns().get(0);
      assertEquals(new Color(0x3FBFB2), run.getAwtColor(), "the good tone's dark ink");
   }

   @Test
   void aWrappingTitleSizesThePlotWithTheBandItDraws() throws Exception {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);
      info.setTitleValue("Chart");
      info.setVizMark(VizMark.MODERN_LIGHT);
      // wraps in the narrow print box, not at the pixel width
      info.setPixelSize(new Dimension(900, 400));
      info.setRichTitle(wrappingTitle());
      info.setLayoutPosition(new Point(0, 0));
      info.setLayoutSize(new Dimension(150, 240));
      Insets padding = info.getLayoutPadding();
      assertTrue(info.getTitleHeight() < info.getTitleHeight(150),
                 "precondition: the title wraps only in print");

      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      TabularSheet report = new TabularSheet(null, null);
      set(converter, "report", report);
      set(converter, "box", box);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);

      Method addChart = VsToReportConverter.class.getDeclaredMethod(
         "addChart", ChartVSAssembly.class, DataSet.class, String.class);
      addChart.setAccessible(true);
      addChart.invoke(converter, assembly, null, SECTION);

      RichTitlePainter painter = (RichTitlePainter) richPainters(
         section.getSection().getSectionContent()[0]).get(0).getPainter();
      int theight = painter.getTitle().getLaneHeight();
      ArgumentCaptor<Dimension> size = ArgumentCaptor.forClass(Dimension.class);
      verify(box).getVGraphPair(any(), anyBoolean(), size.capture(), anyBoolean(),
                                anyDouble(), anyBoolean());
      // the graph size adds the padding top back
      int plotHeight = size.getValue().height - padding.top;
      assertEquals(240 - padding.top - theight, plotHeight);
   }

   private static RichTitle wrappingTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      cell.getRuns().add(new TextRun(
         "r1", "Revenue by region and quarter for the current fiscal year"));
      title.getCells().add(cell);
      return title;
   }

   private static void set(VsToReportConverter converter, String name, Object value)
      throws Exception
   {
      Field field = VsToReportConverter.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(converter, value);
   }

   private static ChartVSAssemblyInfo chart() {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);
      info.setTitleValue("Chart");
      return info;
   }

   // adds the title to a fresh section and returns the section's content band
   private static SectionBand print(ChartVSAssemblyInfo info, Rectangle tbounds)
      throws Exception
   {
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      Field reportField = VsToReportConverter.class.getDeclaredField("report");
      reportField.setAccessible(true);
      TabularSheet report = new TabularSheet(null, null);
      reportField.set(converter, report);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);

      converter.addChartTitle(info, tbounds, SECTION);
      return section.getSection().getSectionContent()[0];
   }

   private static <T extends ReportElement> List<T> elements(SectionBand band, Class<T> type) {
      List<T> found = new ArrayList<>();

      for(int i = 0; i < band.getElementCount(); i++) {
         if(type.isInstance(band.getElement(i))) {
            found.add(type.cast(band.getElement(i)));
         }
      }

      return found;
   }

   // a text box is a painter element too, so pick the rich title painters only
   private static List<PainterElementDef> richPainters(SectionBand band) {
      return elements(band, PainterElementDef.class).stream()
         .filter(e -> e.getPainter() instanceof RichTitlePainter).toList();
   }

   private static String text(TextBoxElementDef box) {
      TextLens lens = box.getTextLens();
      return lens.getText();
   }
}
