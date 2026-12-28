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
package inetsoft.report.io.viewsheet.svg;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85607: a PNG export trims the empty area left of and above the assemblies, so a pixel of
 * the image is not at its viewsheet position. {@link SVGVSExporter#getImageOrigin()} reports the
 * difference; each test finds an assembly's own pixels in the exported image to prove it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class PNGImageOriginTest {
   // the SVG graphics a helper starts with needs a module that is not on this test classpath; the
   // PNG helper replaces it with the graphics of its own image before anything is drawn
   @BeforeEach
   void stubSvgGraphics() {
      SVGSupport support = mock(SVGSupport.class);
      when(support.createSVGGraphics()).thenReturn(mock(Graphics2D.class));
      svgSupport = mockStatic(SVGSupport.class);
      svgSupport.when(SVGSupport::getInstance).thenReturn(support);
   }

   @AfterEach
   void restoreSvgSupport() {
      svgSupport.close();
   }

   @Test
   void singleAssemblyLeavesOnlyTheMargin() throws Exception {
      Viewsheet vs = new Viewsheet();
      addText(vs, "Target", 24, 24, 100, 20);

      assertEquals(new Point(16, 16), exportAndCheck(vs, new Rectangle(24, 24, 100, 20)));
   }

   @Test
   void originFollowsTheAssemblyPosition() throws Exception {
      Viewsheet vs = new Viewsheet();
      addText(vs, "Target", 210, 135, 80, 40);

      assertEquals(new Point(202, 127), exportAndCheck(vs, new Rectangle(210, 135, 80, 40)));
   }

   @Test
   void hiddenAssemblyFurtherLeftAndTopMovesTheOrigin() throws Exception {
      Viewsheet vs = new Viewsheet();
      addText(vs, "Target", 210, 135, 80, 40);
      addText(vs, "Hidden", 50, 30, 60, 20).getVSAssemblyInfo().setVisible("hide");

      assertEquals(new Point(42, 22), exportAndCheck(vs, new Rectangle(210, 135, 80, 40)));
   }

   @Test
   void warningTextAtTheLeftEdgeMakesTheOriginNegative() throws Exception {
      Viewsheet vs = new Viewsheet();
      addText(vs, "Target", 24, 24, 100, 20);
      vs.getWarningTextAssembly().setTextValue("rows were limited");

      assertEquals(new Point(-8, 16), exportAndCheck(vs, new Rectangle(24, 24, 100, 20)));
   }

   @Test
   void thereIsNoOriginBeforeAnExport() {
      assertNull(new PNGVSExporter(new ByteArrayOutputStream()).getImageOrigin());
   }

   /**
    * Exports the viewsheet, checks the blue area is where the origin says it is, and returns the
    * origin.
    */
   private static Point exportAndCheck(Viewsheet vs, Rectangle target) throws Exception {
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "vs85607", null);
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);

      try {
         ByteArrayOutputStream output = new ByteArrayOutputStream();
         PNGVSExporter exporter = new PNGVSExporter(output);
         exporter.setLogExecution(false);
         exporter.setLogExport(false);
         exporter.setMatchLayout(true);
         exporter.setSandbox(box);
         exporter.export(box, "Current View", null);
         exporter.write();

         Point origin = exporter.getImageOrigin();
         Rectangle drawn = blueArea(ImageIO.read(new ByteArrayInputStream(output.toByteArray())));
         assertNotNull(drawn, "the assembly is not in the image");
         drawn.translate(origin.x, origin.y);
         assertEquals(target, drawn);
         return origin;
      }
      finally {
         box.dispose();
      }
   }

   private static Rectangle blueArea(BufferedImage image) {
      Rectangle area = null;

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            if(image.getRGB(x, y) == Color.BLUE.getRGB()) {
               Rectangle pixel = new Rectangle(x, y, 1, 1);
               area = area == null ? pixel : area.union(pixel);
            }
         }
      }

      return area;
   }

   private static TextVSAssembly addText(Viewsheet vs, String name, int x, int y, int w, int h) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      text.initDefaultFormat();
      text.setPixelOffset(new Point(x, y));
      text.setPixelSize(new Dimension(w, h));
      text.setTextValue("");
      text.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#0000ff");
      vs.addAssembly(text);
      return text;
   }

   private MockedStatic<SVGSupport> svgSupport;
}
