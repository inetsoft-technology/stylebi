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

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ImageVSAssemblyInfo;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.web.viewsheet.service.PrintLayoutHighlightFixture;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83699: the Alpha of a raster image must be applied when the viewsheet is exported to PDF
 * through a print layout (VsToReportConverter.addImage). Exports a viewsheet whose print layout
 * places one PNG image and inspects the PDF: a faded image is written with a soft mask.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  PrintLayoutHighlightFixture.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PDFVSExporterPrintLayoutImageAlphaTest {
   @Test
   void alpha80WritesSoftMask() throws Exception {
      String pdf = export("80", null);
      assertTrue(pdf.contains("/SMask"), "a faded image needs a soft mask");
   }

   @Test
   void alpha0ExportsWithoutFailure() throws Exception {
      // fully transparent: the export still succeeds and the image is not drawn opaque
      String pdf = export("0", null);
      assertTrue(pdf.startsWith("%PDF"));
      assertFalse(pdf.contains("/Filter /DCTDecode"), "image must not be written as an opaque jpeg");
   }

   @Test
   void alpha100IsUnchanged() throws Exception {
      assertFalse(export("100", null).contains("/SMask"));
   }

   @Test
   void defaultAlphaIsUnchanged() throws Exception {
      assertFalse(export(null, null).contains("/SMask"));
   }

   @Test
   void invalidAlphaIsUnchanged() throws Exception {
      assertFalse(export("abc", null).contains("/SMask"));
   }

   @Test
   void decimalAlphaIsApplied() throws Exception {
      assertTrue(export("80.0", null).contains("/SMask"));
   }

   @Test
   void outOfRangeAlphaIsClamped() throws Exception {
      assertFalse(export("250", null).contains("/SMask"));
   }

   @Test
   void alpha80WithBackgroundWritesSoftMaskAndNoOpaqueBackground() throws Exception {
      String opaque = export("100", Color.BLUE);
      String faded = export("80", Color.BLUE);

      assertTrue(faded.contains("/SMask"));
      // the blue background is painted by a fill with blue; at 100 it is an opaque element
      // background, at 80 it lives only in the translucent image
      assertTrue(opaque.contains("0 0 1 rg"), "opaque case should fill the blue background");
      assertFalse(faded.contains("0 0 1 rg"),
                  "the opaque background must not stay under a faded image");
   }

   private static String export(String alpha, Color bg) throws Exception {
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, new Worksheet());

      BufferedImage png = new BufferedImage(120, 40, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = png.createGraphics();
      g.setColor(Color.RED);
      g.fillRect(0, 0, 120, 40);
      g.dispose();
      ByteArrayOutputStream pngBytes = new ByteArrayOutputStream();
      ImageIO.write(png, "png", pngBytes);
      vs.addUploadedImage("red83699.png", pngBytes.toByteArray());

      ImageVSAssembly image = new ImageVSAssembly(vs, "Image1");
      ImageVSAssemblyInfo info = (ImageVSAssemblyInfo) image.getVSAssemblyInfo();
      info.setImage("red83699.png");

      if(alpha != null) {
      // design value: unlike setImageAlpha it is not validated or clamped
         info.setImageAlphaValue(alpha);
      }

      if(bg != null) {
         info.getFormat().getUserDefinedFormat().setBackground(bg);
      }

      vs.addAssembly(image);

      PrintInfo printInfo = new PrintInfo();
      printInfo.setUnit("inches");
      PrintLayout layout = new PrintLayout();
      layout.setPrintInfo(printInfo);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(
         new VSAssemblyLayout("Image1", new Point(50, 50), new Dimension(200, 100)))));
      vs.getLayoutInfo().setPrintLayout(layout);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug83699", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box = new ViewsheetSandbox(vs, Viewsheet.SHEET_RUNTIME_MODE, null,
                                                  false, entry);
      ByteArrayOutputStream out = new ByteArrayOutputStream();

      try {
         box.processOnInit();
         box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);

         PDFVSExporter exporter = (PDFVSExporter) AbstractVSExporter.getVSExporter(
            FileFormatInfo.EXPORT_TYPE_PDF, null, out, false, null);
         exporter.setAssetEntry(entry);
         exporter.setSandbox(box);
         exporter.export(box, "Current View", 0, null);

         Field field = PDFVSExporter.class.getDeclaredField("reportList");
         field.setAccessible(true);
         assertEquals(1, ((List<?>) field.get(exporter)).size(),
                      "the sheet should be exported through the print layout");

         exporter.write();
      }
      finally {
         box.dispose();
      }

      return contentStreams(out.toByteArray());
   }

   // the PDF text including its inflated streams
   private static String contentStreams(byte[] pdf) {
      String text = new String(pdf, StandardCharsets.ISO_8859_1);
      Matcher matcher = Pattern.compile("(?s)stream\r?\n(.*?)endstream").matcher(text);
      StringBuilder all = new StringBuilder(text).append('\n');

      while(matcher.find()) {
         byte[] data = matcher.group(1).getBytes(StandardCharsets.ISO_8859_1);
         all.append(inflate(data)).append('\n');
      }

      return all.toString();
   }

   private static String inflate(byte[] data) {
      Inflater inflater = new Inflater();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];

      try {
         inflater.setInput(data);

         while(!inflater.finished()) {
            int n = inflater.inflate(buf);

            if(n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
               break;
            }

            out.write(buf, 0, n);
         }

         return out.toString(StandardCharsets.ISO_8859_1);
      }
      catch(Exception ex) {
         return new String(data, StandardCharsets.ISO_8859_1);
      }
      finally {
         inflater.end();
      }
   }
}
