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
package inetsoft.report;

import inetsoft.report.internal.ImageLocation;
import inetsoft.report.internal.MetaImage;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An image drawn by PDFPrinter must not take the alpha of the current colour (the last
 * translucent fill). As in Java2D, it draws at its own alpha times the alpha of an
 * {@link AlphaComposite#SRC_OVER} composite, and fills keep the colour's alpha.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PDFPrinterImageAlphaTest {
   // alpha 38 of 255 (/ca 0.14901961)
   private static final Color TRANSLUCENT = new Color(31, 41, 51, 38);
   private static final float TRANSLUCENT_CA = 38 / 255f;

   @Test
   void imageAfterTranslucentFillIsOpaque() {
      Page page = render(p -> {
         p.setColor(TRANSLUCENT);
         p.fillRect(0, 0, 100, 40);
         p.drawImage(image(Color.RED, false), 0, 0, 100, 40, null);
      });

      assertEquals(1, page.dos.size(), page.content);
      assertEquals(1f, page.dos.get(0), 0.001f, "the image must not take the fill's alpha\n" + page.content);
   }

   @Test
   void renderedImageAfterOuterTranslucentFillAndClipIsOpaque() {
      // the dashboard path: a translucent fill made before any clip, then an image drawn through
      // setClip and drawRenderedImage (Gop2D.drawImage), as PDFCoordinateHelper.drawImage does
      Page page = render(p -> {
         p.setColor(TRANSLUCENT);
         p.fillRect(0, 0, 200, 40);
         p.setClip(new Rectangle(0, 60, 100, 40));
         p.drawRenderedImage(image(Color.RED, false), AffineTransform.getTranslateInstance(0, 60));
         p.setClip(new Rectangle(120, 60, 100, 40));
         p.drawRenderedImage(image(Color.BLUE, false), AffineTransform.getTranslateInstance(120, 60));
      });

      assertEquals(List.of(1f, 1f), page.dos, page.content);
   }

   @Test
   void fillAfterImageKeepsColourAlpha() {
      Page page = render(p -> {
         p.setColor(TRANSLUCENT);
         p.fillRect(0, 0, 100, 40);
         p.drawImage(image(Color.RED, false), 0, 0, 100, 40, null);
         p.fillRect(0, 50, 100, 40);
      });

      assertEquals(2, page.fills.size(), page.content);
      assertEquals(TRANSLUCENT_CA, page.fills.get(0), 0.001f, page.content);
      assertEquals(TRANSLUCENT_CA, page.fills.get(1), 0.001f,
                   "the image's graphics state must not leak into the next fill\n" + page.content);
   }

   @Test
   void imageUnderTranslucentCompositeKeepsCompositeAlpha() {
      // Java2D: the composite's alpha applies to the image, the colour's alpha does not
      Page page = render(p -> {
         p.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
         p.setColor(TRANSLUCENT);
         p.fillRect(0, 0, 100, 40);
         p.drawImage(image(Color.RED, false), 0, 0, 100, 40, null);
      });

      assertEquals(TRANSLUCENT_CA * 0.5f, page.fills.get(0), 0.001f, page.content);
      assertEquals(List.of(0.5f), page.dos, page.content);
   }

   @Test
   void imageRightAfterTranslucentCompositeTakesCompositeAlpha() {
      Page page = render(p -> {
         p.setColor(Color.BLACK);
         p.fillRect(0, 0, 100, 40);
         p.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
         p.drawImage(image(Color.RED, false), 0, 50, 100, 40, null);
         p.setComposite(AlphaComposite.SrcOver);
         p.drawImage(image(Color.BLUE, false), 0, 100, 100, 40, null);
      });

      assertEquals(List.of(0.5f, 1f), page.dos, page.content);
   }

   @Test
   void imageWithOwnAlphaKeepsSoftMaskAndDrawsAtFullAlpha() {
      Page page = render(p -> {
         p.setColor(TRANSLUCENT);
         p.fillRect(0, 0, 100, 40);
         p.drawImage(image(new Color(255, 0, 0, 128), true), 0, 0, 100, 40, null);
      });

      assertTrue(page.pdf.contains("/SMask "), "the image's own alpha is written as a soft mask");
      assertEquals(List.of(1f), page.dos, page.content);
   }

   @Test
   void jpegAfterTranslucentFillIsOpaque(@TempDir File dir) throws Exception {
      File jpg = new File(dir, "red84149.jpg");
      ImageIO.write(image(Color.RED, false), "jpg", jpg);
      ImageLocation loc = new ImageLocation(dir.getAbsolutePath());
      loc.setPathType(ImageLocation.FULL_PATH);
      loc.setPath(jpg.getAbsolutePath());
      MetaImage meta = new MetaImage(loc);

      Page page = render(p -> {
         p.setColor(TRANSLUCENT);
         p.fillRect(0, 0, 100, 40);
         p.drawImage(meta, 0, 0, 100, 40, null);
      });

      assertTrue(page.pdf.contains("/DCTDecode"), "the JPEG is written as is (doJpeg)\n" + page.content);
      assertEquals(List.of(1f), page.dos, page.content);
   }

   private static BufferedImage image(Color color, boolean alpha) {
      BufferedImage img = new BufferedImage(100, 40, alpha ? BufferedImage.TYPE_INT_ARGB :
                                                          BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.setComposite(AlphaComposite.Src);
      g.setColor(color);
      g.fillRect(0, 0, 100, 40);
      g.dispose();
      return img;
   }

   private static Page render(Consumer<PDFPrinter> draw) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = new PDFPrinter(out);
      printer.setCompressText(false);
      draw.accept(printer);
      printer.dispose();
      printer.close();
      return new Page(out.toString(StandardCharsets.ISO_8859_1));
   }

   /**
    * The page content stream with the /ca in force at each image Do and each fill, found by
    * following q/Q and gs through the stream.
    */
   private static final class Page {
      Page(String pdf) {
         this.pdf = pdf;
         Matcher m = Pattern.compile("\\n\\d+ 0 obj\\b").matcher(pdf);
         String text = null;

         // the first stream object that is not an image is the page content
         while(text == null && m.find()) {
            int end = pdf.indexOf("endobj", m.end());
            int stream = pdf.indexOf("stream", m.end());

            if(stream >= 0 && stream < end && !pdf.substring(m.end(), stream).contains("/Subtype")) {
               int start = pdf.indexOf('\n', stream) + 1;
               text = pdf.substring(start, pdf.indexOf("endstream", start));
            }
         }

         assertNotNull(text, "page content stream");
         content = text;
         Map<String, Float> alphas = new HashMap<>();
         Matcher r = Pattern.compile("(?s)/ExtGState\\s*<<(.*?)>>").matcher(pdf);
         assertTrue(r.find(), "ExtGState resources");
         Matcher g = Pattern.compile("/(GS\\d+) (\\d+) 0 R").matcher(r.group(1));

         while(g.find()) {
            Matcher o = Pattern.compile("(?s)\\n" + g.group(2) + " 0 obj\\s*<<(.*?)>>").matcher(pdf);
            assertTrue(o.find(), "ExtGState object " + g.group(2));
            Matcher ca = Pattern.compile("/ca ([0-9.]+)").matcher(o.group(1));
            alphas.put(g.group(1), ca.find() ? Float.parseFloat(ca.group(1)) : 1f);
         }

         Deque<Float> stack = new ArrayDeque<>();
         float current = 1f;
         String prev = null;

         for(String tok : content.split("\\s+")) {
            switch(tok) {
            case "q" -> stack.push(current);
            case "Q" -> current = stack.pop();
            case "gs" -> current = alphas.get(prev.substring(1));
            case "Do" -> dos.add(current);
            case "f", "f*" -> fills.add(current);
            default -> { }
            }

            prev = tok;
         }
      }

      final String pdf;
      final String content;
      final List<Float> dos = new ArrayList<>();
      final List<Float> fills = new ArrayList<>();
   }
}
