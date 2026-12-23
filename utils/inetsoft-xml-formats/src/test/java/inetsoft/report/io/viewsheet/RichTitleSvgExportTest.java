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
package inetsoft.report.io.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.RichTitleAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An SVG export draws a rich title and its footnote as shapes; a PNG export keeps their images.
 * Runs the real exporters, which need batik.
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
class RichTitleSvgExportTest {
   @Test
   void theTitleAddsShapesAndNoImage() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      String without = svg();
      info.setRichTitle(colouredTitle());

      String with = svg();

      assertEquals(count(without, "<image"), count(with, "<image"), "no image for the title");
      assertTrue(paths(with, INK).size() > paths(without, INK).size(),
                 "the text and symbol are filled shapes in their colour");
      assertTrue(count(with, "<text") == count(without, "<text"), "the text is outlined");
   }

   @Test
   void theFootnoteAddsShapesAndNoImage() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      RichTitle title = infoTitle();
      info.setRichTitle(title);
      String off = svg();
      title.setInfoFootnote(true);

      String on = svg();

      assertEquals(count(off, "<image"), count(on, "<image"), "no image for the footnote");
      assertTrue(count(on, "<path") > count(off, "<path"), "the footnote is shapes");
   }

   @Test
   void theTitleLeavesTheGraphicsAsItWas() throws Exception {
      markedChart().setRichTitle(colouredTitle());
      List<String> drawn = new ArrayList<>();
      SVGVSExporter exporter = new SVGVSExporter(new ByteArrayOutputStream()) {
         @Override
         protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                      ResolvedRichTitle rich, Insets insets, String alt)
         {
            Graphics2D g = ReflectionTestUtils.invokeMethod(getHelper(), "getGraphics");
            Shape clip = g.getClip();
            AffineTransform transform = g.getTransform();
            super.drawRichTitle(info, box, rich, insets, alt);
            assertEquals(clip == null ? null : clip.getBounds2D(),
                         g.getClip() == null ? null : g.getClip().getBounds2D());
            assertEquals(transform, g.getTransform());
            drawn.add("title");
         }
      };

      export(exporter);

      // the exporter logs a failed title and goes on, so count it
      assertEquals(List.of("title"), drawn);
   }

   @Test
   void aTitlePastItsLaneIsClippedToIt() throws Exception {
      markedChart().setRichTitle(infoTitle());
      List<Rectangle2D> lanes = new ArrayList<>();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      SVGVSExporter exporter = new SVGVSExporter(out) {
         @Override
         protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                      ResolvedRichTitle rich, Insets insets, String alt)
         {
            Rectangle2D lane = getTitleImageBounds(getHelper(), box, insets);
            lanes.add(lane);
            int width = (int) lane.getWidth() + 100;
            int height = (int) lane.getHeight() + 50;
            ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, width, height);
            cell.setBackgroundColor(new Color(25, 118, 109));
            cell.setBox(0, 0, width, height);
            super.drawRichTitle(info, box, new ResolvedRichTitle(
               width, new int[] { width }, new int[] { height }, List.of(cell)), insets, alt);
         }
      };

      export(exporter);
      exporter.write();
      String svg = out.toString(StandardCharsets.UTF_8);

      assertEquals(1, paths(svg, INK).size(), "one group in the cell's colour");
      String box = svg.substring(svg.indexOf(paths(svg, INK).get(0)));
      box = box.substring(0, box.indexOf("</g"));
      assertEquals(1, count(box, "clip-path="), "the box is clipped: " + box);
      Matcher id = Pattern.compile("clip-path=\"url\\(#(\\w+)\\)").matcher(box);
      assertTrue(id.find(), box);
      // the clip and the box are both relative to the lane's corner
      assertEquals(new Rectangle2D.Double(0, 0, lanes.get(0).getWidth(), lanes.get(0).getHeight()),
                   clipBounds(svg, id.group(1)));
   }

   @Test
   void aTitleThatFailsLeavesTheRestOfTheFileAsItWas() throws Exception {
      markedChart().setRichTitle(colouredTitle());
      String drawn = svgWithMark(false);

      String failed = svgWithMark(true);

      assertEquals(1, paths(drawn, MARK).size(), "precondition: the mark is one element");
      assertEquals(paths(drawn, MARK), paths(failed, MARK), "neither clipped nor moved");
   }

   // a shape is drawn over the whole chart after the title
   private String svgWithMark(boolean fail) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      List<String> thrown = new ArrayList<>();
      SVGVSExporter exporter = new SVGVSExporter(out) {
         @Override
         protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                      ResolvedRichTitle rich, Insets insets, String alt)
         {
            if(fail) {
               ResolvedCell bad = new ResolvedCell(0, 1, 1, 1, 0, 0, 100, 20);
               // a missing run stops the painter after the first cell
               bad.getLines().add(new ResolvedLine(0, 0, 40, 14, 11, Arrays.asList(
                  (ResolvedRun) null)));
               rich.getCells().add(bad);
            }

            Graphics2D g = ReflectionTestUtils.invokeMethod(getHelper(), "getGraphics");
            Shape clip = g.getClip();
            AffineTransform transform = g.getTransform();

            try {
               super.drawRichTitle(info, box, rich, insets, alt);
            }
            catch(RuntimeException ex) {
               thrown.add(ex.getClass().getSimpleName());
               throw ex;
            }
            finally {
               assertEquals(clip == null ? null : clip.getBounds2D(),
                            g.getClip() == null ? null : g.getClip().getBounds2D());
               assertEquals(transform, g.getTransform());
               Graphics2D mark = (Graphics2D) g.create();
               mark.setColor(new Color(1, 2, 3));
               mark.fill(new Rectangle(0, 0, 3000, 3000));
               mark.dispose();
            }
         }
      };

      export(exporter);
      exporter.write();

      assertEquals(fail ? 1 : 0, thrown.size(), "precondition: " + thrown);
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      factory.newDocumentBuilder().parse(new ByteArrayInputStream(out.toByteArray()));
      return out.toString(StandardCharsets.UTF_8);
   }

   @Test
   void aPngKeepsTheTitleAndFootnoteImages() throws Exception {
      RichTitle title = infoTitle();
      title.setInfoFootnote(true);
      markedChart().setRichTitle(title);
      List<Boolean> footnotes = new ArrayList<>();

      export(new PNGVSExporter(new ByteArrayOutputStream()) {
         @Override
         protected void writeTitleImage(RichTitleAssemblyInfo info, TextVSAssembly box,
                                        BufferedImage img, Insets insets, String alt,
                                        boolean footnote)
         {
            footnotes.add(footnote);
            super.writeTitleImage(info, box, img, insets, alt, footnote);
         }
      });

      assertEquals(List.of(false, true), footnotes);
   }

   private static RichTitle colouredTitle() {
      RichTitle title = infoTitle();
      TitleCell cell = title.getCells().get(0);
      cell.getRuns().forEach(r -> r.setForeground(RunColor.parse("#19766d")));
      return title;
   }

   // "Revenue" and an info symbol with text
   private static RichTitle infoTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Revenue"));
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setTooltipValue("Revenue this month from active customers.");
      cell.getRuns().add(symbol);
      title.getCells().add(cell);
      return title;
   }

   // the elements that carry the colour, as an attribute or in a style
   private static List<String> paths(String svg, String color) {
      List<String> found = new ArrayList<>();
      Matcher elements = Pattern.compile("<[a-z]+ [^>]*" + Pattern.quote(color) + "[^>]*>").matcher(svg);

      while(elements.find()) {
         found.add(elements.group());
      }

      return found;
   }

   // the bounds of a polygonal clip path
   private static Rectangle2D clipBounds(String svg, String id) {
      Matcher clip = Pattern.compile("id=\"" + id + "\"\\s*><path d=\"([^\"]*)\"").matcher(svg);
      assertTrue(clip.find(), "the clip " + id);
      Matcher points = Pattern.compile("[ML](\\S+) (\\S+)").matcher(clip.group(1));
      Rectangle2D bounds = null;

      while(points.find()) {
         double x = Double.parseDouble(points.group(1));
         double y = Double.parseDouble(points.group(2));

         if(bounds == null) {
            bounds = new Rectangle2D.Double(x, y, 0, 0);
         }
         else {
            bounds.add(x, y);
         }
      }

      return bounds;
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   private String svg() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      SVGVSExporter exporter = new SVGVSExporter(out);
      export(exporter);
      exporter.write();
      return out.toString(StandardCharsets.UTF_8);
   }

   private void export(AbstractVSExporter exporter) throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      exporter.setSandbox(box);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setRuntimeViewsheet(rvs);
      exporter.export(box, "Current View", 0, null);
   }

   private ChartVSAssemblyInfo markedChart() {
      ViewsheetSandbox box =
         viewsheetResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      ChartVSAssemblyInfo info =
         (ChartVSAssemblyInfo) box.getViewsheet().getAssembly("Chart1").getInfo();
      info.setTitleVisibleValue(true);
      info.setVizMark(VizMark.MODERN_LIGHT);
      return info;
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static final String INK = "rgb(25,118,109)";
   private static final String MARK = "rgb(1,2,3)";
}
