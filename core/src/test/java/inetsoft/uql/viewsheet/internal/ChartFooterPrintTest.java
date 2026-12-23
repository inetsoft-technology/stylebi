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
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.internal.*;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.AbstractLayout;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A chart's footer in a print layout: a painter at the bottom of the chart's printed box, the
 * chart shorter by the footer's band.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFooterPrintTest {
   private enum Title { PLAIN, HIDDEN, RICH, NOTE }

   @ParameterizedTest
   @EnumSource(Title.class)
   void theFooterIsAtTheBottomAndTheChartIsShorterByItsBand(Title title) throws Exception {
      Printed without = print(chart(title, null));
      ChartVSAssembly chart = chart(title, FooterFixtures.twoRows());
      ChartVSAssemblyInfo info = chart.getChartInfo();
      int band = info.getFooterBand(BOX.width, BOX.height, false);
      assertTrue(band > 20, "premise: two rows: " + band);
      Printed with = print(chart);

      assertEquals(new Rectangle(X + PAD.left, Y + BOX.height - PAD.bottom - (band - 4),
                                 BOX.width - PAD.left - PAD.right, band - 4),
                   with.bounds(with.footer()));
      RichTitlePainter painter = (RichTitlePainter) with.footer().getPainter();
      assertEquals("1-2h is the largest bucket|Source: sessions\nForecast if nothing changes.|\u00a0",
                   FooterFixtures.drawn(painter.getTitle()));
      assertEquals(info.getSpokenFooter(), painter.getAltText());

      Rectangle plain = without.bounds(without.chart());
      Rectangle shorter = with.bounds(with.chart());
      assertEquals(new Rectangle(plain.x, plain.y, plain.width, plain.height - band), shorter);
      assertEquals(new Dimension(without.graph.width, without.graph.height - band), with.graph,
                   "the graph is laid out for that box");
      assertEquals(without.elements.size() + 1, with.elements.size(), "nothing else is added");
      assertSame(with.footer(), with.elements.get(with.elements.size() - 1), "read last");
      assertTrue(with.footer().getZIndex() > with.chart().getZIndex());
      // a second print starts from the same box
      assertEquals(without.left, with.left, "the dashboard's own chart keeps its size");
   }

   @Test
   void theFootnoteIsAboveTheFooter() throws Exception {
      Printed alone = print(chart(Title.NOTE, null));
      Printed both = print(chart(Title.NOTE, FooterFixtures.twoRows()));
      Rectangle footer = both.bounds(both.footer());
      Rectangle note = both.bounds(both.note());

      assertEquals(footer.y - 4, note.y + note.height);
      assertEquals(alone.bounds(alone.note()).height, note.height);
      assertEquals(note.y - 4, both.bounds(both.chart()).y + both.bounds(both.chart()).height);
      assertTrue(both.elements.indexOf(both.note()) < both.elements.indexOf(both.footer()));
   }

   // the viewer's rule, at the size of the printed box
   @ParameterizedTest
   @CsvSource({ "PLAIN,1", "HIDDEN,1", "RICH,1", "NOTE,1", "PLAIN,0.5", "PLAIN,1.5", "NOTE,1.5" })
   void aBoxTooSmallDropsTheWholeFooterAndNothingElse(Title title, float scale) throws Exception {
      int dropped = 0;
      int drawn = 0;

      for(int height = 60; height <= 260; height += 10) {
         ChartVSAssembly chart = chart(title, FooterFixtures.twoRows());
         chart.getChartInfo().setLayoutSize(new Dimension(BOX.width, height));
         ChartVSAssembly control = chart(title, null);
         control.getChartInfo().setLayoutSize(new Dimension(BOX.width, height));
         scale(chart, scale);
         scale(control, scale);
         boolean fits = chart.getChartInfo().getFooterBand(BOX.width, height, false) > 0;
         Printed printed = print(chart);

         assertEquals(fits, printed.footer() != null, "height " + height);

         if(fits) {
            drawn++;
            // the plot keeps more than the footer takes, with a title that isn't scaled too
            assertTrue(printed.bounds(printed.chart()).height > printed.bounds(printed.footer()).height,
                       "room for the plot " + height);
         }
         else {
            dropped++;
            Printed same = print(control);
            assertEquals(same.elements.size(), printed.elements.size());
            assertEquals(same.bounds(same.chart()), printed.bounds(printed.chart()));
            assertEquals(same.graph, printed.graph);
         }
      }

      assertTrue(dropped > 0 && drawn > 0, "premise: both, " + dropped + " " + drawn);
   }

   @Test
   void aScaledLayoutPrintsASmallerFooterAtTheSamePlace() throws Exception {
      Printed full = print(chart(Title.PLAIN, FooterFixtures.twoRows()));
      ChartVSAssembly chart = chart(Title.PLAIN, FooterFixtures.twoRows());
      scale(chart, 0.6f);
      Printed scaled = print(chart);
      Rectangle a = full.bounds(full.footer());
      Rectangle b = scaled.bounds(scaled.footer());

      assertTrue(b.height < a.height, a + " " + b);
      assertEquals(a.y + a.height, b.y + b.height);
      assertEquals(full.bounds(full.chart()).height + a.height,
                   scaled.bounds(scaled.chart()).height + b.height, "the plot gets the rest");
   }

   @Test
   void aDarkChartPrintsLightInkAndAClassicOneNothing() throws Exception {
      ChartVSAssembly dark = chart(Title.HIDDEN, FooterFixtures.texts("Source"));
      dark.getChartInfo().setVizMark(VizMark.MODERN_DARK);
      ChartVSAssembly light = chart(Title.HIDDEN, FooterFixtures.texts("Source"));
      assertEquals(Tone.MUTED.ink(true), ink(print(dark)));
      assertEquals(Tone.MUTED.ink(false), ink(print(light)));

      light.getChartInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#222222");
      assertEquals(Tone.MUTED.ink(true), ink(print(light)), "the author's own card");
      dark.getChartInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#ffffff");
      assertEquals(Tone.MUTED.ink(false), ink(print(dark)));

      ChartVSAssembly classic = chart(Title.HIDDEN, FooterFixtures.texts("Source"));
      classic.getChartInfo().setVizMark(null);
      assertNull(print(classic).footer());
   }

   // the time is known once the plot is built
   @Test
   void theTimeIsThatOfThePrintedPlot() throws Exception {
      ChartVSAssembly chart = chart(Title.HIDDEN, FooterFixtures.updated());
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getDataTime()).thenReturn(DataTime.of(0L));
      when(box.getVGraphPair(any(), anyBoolean(), any(), anyBoolean(), anyDouble(), anyBoolean()))
         .thenReturn(pair);
      RichTitlePainter painter = (RichTitlePainter) print(chart, box).footer().getPainter();

      assertTrue(FooterFixtures.drawn(painter.getTitle()).matches(
         "Source: Billing\\|Updated 19(69|70)-\\d\\d-\\d\\d \\d\\d:\\d\\d \\S+"),
                 FooterFixtures.drawn(painter.getTitle()));
      assertTrue(painter.getAltText().contains("Updated 19"), painter.getAltText());
   }

   private static Color ink(Printed printed) {
      return ((RichTitlePainter) printed.footer().getPainter()).getTitle().getCells().get(0)
         .getLines().get(0).getRuns().get(0).getAwtColor();
   }

   private static void scale(ChartVSAssembly chart, float scale) {
      chart.getChartInfo().getFormatInfo().setFormat(
         VSAssemblyInfo.TITLEPATH, new VSCompositeFormat());
      AbstractLayout.applyScaleFont(chart, scale);
   }

   private static ChartVSAssembly chart(Title title, RichTitle footer) {
      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleValue("Trials");
      info.setTitleVisibleValue(title != Title.HIDDEN);
      info.getFormat().getDefaultFormat().setBordersValue(null);
      info.setPadding((Insets) PAD.clone());
      // a print layout doesn't use the size on the screen
      info.setPixelSize(new Dimension(900, 700));
      info.setLayoutPosition(new Point(X, Y));
      info.setLayoutSize(new Dimension(BOX));
      info.setFooter(footer);

      if(title == Title.RICH || title == Title.NOTE) {
         RichTitle rich = FooterFixtures.texts("Revenue");
         SymbolRun symbol = new SymbolRun("r9", SymbolShape.INFO);
         symbol.setTooltipValue("What it means");
         FooterFixtures.add(rich, 0, 0, symbol);
         rich.setInfoFootnote(title == Title.NOTE);
         info.setRichTitle(rich);
      }

      return chart;
   }

   private static Printed print(ChartVSAssembly chart) throws Exception {
      return print(chart, mock(ViewsheetSandbox.class));
   }

   private static Printed print(ChartVSAssembly chart, ViewsheetSandbox box) throws Exception {
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      TabularSheet report = new TabularSheet(null, null);
      ReflectionTestUtils.setField(converter, "report", report);
      ReflectionTestUtils.setField(converter, "box", box);
      SectionElementDef section = new SectionElementDef(report);
      section.setID("section1");
      report.addElement(0, 0, section);
      ReflectionTestUtils.invokeMethod(converter, "addChart", chart, null, "section1");
      ArgumentCaptor<Dimension> size = ArgumentCaptor.forClass(Dimension.class);
      verify(box).getVGraphPair(any(), anyBoolean(), size.capture(), anyBoolean(), anyDouble(),
                                anyBoolean());
      SectionBand band = section.getSection().getSectionContent()[0];
      List<ReportElement> elements = new ArrayList<>();

      for(int i = 0; i < band.getElementCount(); i++) {
         elements.add(band.getElement(i));
      }

      return new Printed(band, elements, size.getValue(), chart.getChartInfo().getLayoutSize());
   }

   /**
    * @param graph the size the graph is laid out for.
    * @param left the layout size the dashboard's chart is left with.
    */
   private record Printed(SectionBand band, List<ReportElement> elements, Dimension graph,
                          Dimension left)
   {
      Rectangle bounds(ReportElement element) {
         return band.getBounds(band.getElementIndex(element));
      }

      ChartElementDef chart() {
         return (ChartElementDef) elements.stream().filter(e -> e instanceof ChartElementDef)
            .findFirst().orElseThrow();
      }

      PainterElementDef note() {
         return painter(RichTitleFootnotePainter.class, 0);
      }

      // the painter after the chart; a rich title's is before it
      PainterElementDef footer() {
         return painter(RichTitlePainter.class, elements.indexOf(chart()));
      }

      private PainterElementDef painter(Class<?> type, int from) {
         return elements.stream().skip(from).filter(
            e -> e instanceof PainterElementDef p && type.isInstance(p.getPainter()))
            .map(e -> (PainterElementDef) e).findFirst().orElse(null);
      }
   }

   private static final int X = 20;
   private static final int Y = 30;
   private static final Dimension BOX = new Dimension(420, 300);
   private static final Insets PAD = new Insets(5, 7, 9, 11);
}
