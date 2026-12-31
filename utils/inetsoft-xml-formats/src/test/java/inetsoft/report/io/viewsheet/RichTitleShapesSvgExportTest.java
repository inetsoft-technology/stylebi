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
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.apache.batik.parser.AWTPathProducer;
import org.apache.batik.parser.AWTTransformProducer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.geom.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.ShapeFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The real SVG export holds an icon's and a trend's paths where the resolved title has them. The
 * title is laid out by hand and handed to the exporter in place of the chart's own.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
class RichTitleShapesSvgExportTest {
   @Test
   void everyShapeIsInItsPlace() throws Exception {
      ResolvedRichTitle title = title(false, 0);
      Export svg = export(title);
      assertSvg(title, svg);
      Export moved = export(title(false, 1));
      assertThrows(AssertionError.class, () -> assertSvg(title, moved),
                   "control: a pixel off is seen");
   }

   @Test
   void aLaidOutTitleIsInItsPlace() throws Exception {
      ResolvedRichTitle title = resolved(true);
      assertSvg(title, export(title));
   }

   private static void assertSvg(ResolvedRichTitle expected, Export svg) {
      AffineTransform toTitle = AffineTransform.getTranslateInstance(-svg.lane().getX(),
                                                                     -svg.lane().getY());
      List<Shape> shapes = new ArrayList<>();
      List<Color> colors = new ArrayList<>();
      NodeList all = svg.root().getElementsByTagName("*");

      for(int i = 0; i < all.getLength(); i++) {
         Element element = (Element) all.item(i);

         // nothing else in the file has this ink; the title has no text, which would be a path too
         if("path".equals(element.getTagName()) && FILL.equals(inherited(element, "fill"))) {
            AffineTransform at = new AffineTransform();

            for(Node e = element; e instanceof Element parent; e = e.getParentNode()) {
               at.preConcatenate(AWTTransformProducer.createAffineTransform(
                  parent.getAttribute("transform")));
            }

            at.preConcatenate(toTitle);
            assertNotEquals("evenodd", inherited(element, "fill-rule"));
            shapes.add(at.createTransformedShape(parse(element.getAttribute("d"))));
            String opacity = inherited(element, "fill-opacity");
            colors.add(new Color(INK.getRed(), INK.getGreen(), INK.getBlue(),
                                 opacity.isEmpty() ? 255 :
                                    Math.round(255 * Float.parseFloat(opacity))));
         }
      }

      assertDrawn(expected, shapes, colors);
   }

   private static Shape parse(String data) {
      try {
         return AWTPathProducer.createShape(new StringReader(data), PathIterator.WIND_NON_ZERO);
      }
      catch(IOException ex) {
         throw new UncheckedIOException(ex);
      }
   }

   // an attribute or a style of the element or the nearest group around it that has one
   private static String inherited(Element element, String name) {
      for(Node node = element; node instanceof Element e; node = e.getParentNode()) {
         if(!e.getAttribute(name).isEmpty()) {
            return e.getAttribute(name);
         }

         for(String style : e.getAttribute("style").split(";")) {
            if(style.trim().startsWith(name + ":")) {
               return style.substring(style.indexOf(':') + 1).trim();
            }
         }
      }

      return "";
   }

   private record Export(Element root, Rectangle2D lane) {
   }

   private Export export(ResolvedRichTitle title) throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      ChartVSAssemblyInfo info =
         (ChartVSAssemblyInfo) box.getViewsheet().getAssembly("Chart1").getInfo();
      info.setTitleVisibleValue(true);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelSize(new Dimension(800, 400));
      info.setRichTitle(anyTitle());
      List<Rectangle2D> lanes = new ArrayList<>();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      SVGVSExporter exporter = new SVGVSExporter(out) {
         @Override
         protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                      ResolvedRichTitle rich, Insets insets, String alt)
         {
            // where the file's own origin moves the lane to
            Graphics2D g = ReflectionTestUtils.invokeMethod(getHelper(), "getGraphics");
            lanes.add(g.getTransform().createTransformedShape(
               getTitleImageBounds(getHelper(), box, insets)).getBounds2D());
            super.drawRichTitle(info, box, title, insets, alt);
         }
      };
      exporter.setSandbox(box);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setRuntimeViewsheet(rvs);
      exporter.export(box, "Current View", 0, null);
      exporter.write();
      assertEquals(1, lanes.size(), "premise: one title");
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      return new Export(factory.newDocumentBuilder().parse(
         new ByteArrayInputStream(out.toByteArray())).getDocumentElement(), lanes.get(0));
   }

   // any title, so that the export draws one
   private static RichTitle anyTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Revenue"));
      title.getCells().add(cell);
      return title;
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

   private static final String FILL = "rgb(18,52,95)";
}
