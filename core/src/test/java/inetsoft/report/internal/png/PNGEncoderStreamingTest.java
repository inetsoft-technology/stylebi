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
package inetsoft.report.internal.png;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.*;
import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The PNG encoder streams the image row by row (Bug #81607). It used to hold two more
 * whole-image copies besides the image itself (the grabbed {@code int[]} pixels and a
 * {@code byte[]} of the converted image data), so a large chart picture needed about
 * 12 bytes per pixel while it was encoded, and a few concurrent scheduled exports ran out
 * of heap. The encoded bytes must stay exactly the same.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PNGEncoderStreamingTest {
   @BeforeEach
   void saveFiltered() {
      savedFiltered = SreeEnv.getProperty(FILTERED);
   }

   @AfterEach
   void restoreFiltered() {
      if(savedFiltered == null) {
         SreeEnv.remove(FILTERED);
      }
      else {
         SreeEnv.setProperty(FILTERED, savedFiltered);
      }
   }

   /**
    * Encoding a large chart-like picture allocates far less than one copy of the image:
    * the encoder only keeps row buffers. Before the fix it allocated about 40 bytes per
    * pixel, including two whole-image arrays.
    */
   @Test
   void encodingLargeImageAllocatesLessThanTheImage() throws Exception {
      com.sun.management.ThreadMXBean threads =
         (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
      assumeAllocationMeasurable(threads);

      // warm up class loading and the deflater outside the measurement
      VSUtil.getImageBytes(chartImage(64, 64, BufferedImage.TYPE_4BYTE_ABGR), 144);

      BufferedImage image = chartImage(4000, 2000, BufferedImage.TYPE_4BYTE_ABGR);
      long imageBytes = 4L * image.getWidth() * image.getHeight();
      long thread = Thread.currentThread().threadId();
      long before = threads.getThreadAllocatedBytes(thread);
      byte[] png = VSUtil.getImageBytes(image, 144);
      long allocated = threads.getThreadAllocatedBytes(thread) - before;

      assertTrue(png.length > 0);
      assertTrue(allocated < imageBytes / 4,
                 "encoding a " + imageBytes + "-byte image allocated " + allocated + " bytes");
   }

   /**
    * The streaming encoder writes the same bytes as the encoder it replaced, for every image
    * type, with and without alpha, resolution and the filtered setting.
    */
   @Test
   void producesSameBytesAsPreviousEncoder() throws Exception {
      Image[] images = {
         chartImage(1, 1, BufferedImage.TYPE_4BYTE_ABGR),
         chartImage(3, 7, BufferedImage.TYPE_4BYTE_ABGR),
         chartImage(301, 157, BufferedImage.TYPE_4BYTE_ABGR),
         transparentImage(97, 61, BufferedImage.TYPE_4BYTE_ABGR),
         transparentImage(97, 61, BufferedImage.TYPE_INT_ARGB),
         transparentImage(33, 45, BufferedImage.TYPE_INT_ARGB_PRE),
         chartImage(129, 77, BufferedImage.TYPE_INT_ARGB),
         chartImage(129, 77, BufferedImage.TYPE_INT_RGB),
         chartImage(7, 3, BufferedImage.TYPE_INT_RGB),
         chartImage(64, 50, BufferedImage.TYPE_3BYTE_BGR),
         chartImage(64, 50, BufferedImage.TYPE_USHORT_565_RGB),
         chartImage(64, 50, BufferedImage.TYPE_BYTE_GRAY),
         chartImage(64, 50, BufferedImage.TYPE_BYTE_INDEXED),
         chartImage(65, 50, BufferedImage.TYPE_BYTE_BINARY),
         toolkitImage(1, 1),
         toolkitImage(3, 7),
         toolkitImage(83, 59),
         // larger than one grabbed strip, so the rows come from several grabs
         toolkitImage(613, 1201),
      };

      for(String filtered : new String[] { "false", "true" }) {
         SreeEnv.setProperty(FILTERED, filtered);

         for(Image image : images) {
            for(boolean alpha : new boolean[] { true, false }) {
               for(Integer dpi : new Integer[] { null, 144 }) {
                  String name = describe(image) + " alpha=" + alpha + " dpi=" + dpi +
                     " filtered=" + filtered;
                  byte[] expected = LegacyPNGEncoder.encode(image, alpha, dpi,
                                                            "true".equals(filtered));
                  assertArrayEquals(expected, encode(image, alpha, dpi), name);
               }
            }
         }
      }
   }

   /**
    * {@link VSUtil#getImageBytes} still writes the same bytes as before for a chart image.
    */
   @Test
   void imageBytesOfChartUnchanged() throws Exception {
      BufferedImage image = transparentImage(501, 333, BufferedImage.TYPE_4BYTE_ABGR);

      assertArrayEquals(LegacyPNGEncoder.encode(image, true, 144, false),
                        VSUtil.getImageBytes(image, 144));
   }

   private static byte[] encode(Image image, boolean alpha, Integer dpi) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PNGEncoder encoder = new PNGEncoder(image, alpha);

      if(dpi != null) {
         encoder.setResolution(dpi);
      }

      encoder.encode(out);
      return out.toByteArray();
   }

   /**
    * An image drawn the way a chart picture is: a white background with shapes and text.
    */
   private static BufferedImage chartImage(int width, int height, int type) {
      BufferedImage image = new BufferedImage(width, height, type);
      Graphics2D g = image.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, width, height);
      Random random = new Random(width * 31L + height);

      for(int i = 0; i < 50; i++) {
         g.setColor(new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
         double x = random.nextDouble() * width;
         double y = random.nextDouble() * height;
         g.fill(new Ellipse2D.Double(x, y, 9, 9));
      }

      g.setColor(Color.DARK_GRAY);
      g.drawLine(0, height - 1, width - 1, 0);
      g.drawString("Census", width / 4f, height / 2f);
      g.dispose();
      return image;
   }

   /**
    * An image with fully transparent pixels whose color is not white, semi-transparent
    * pixels and opaque ones.
    */
   private static BufferedImage transparentImage(int width, int height, int type) {
      BufferedImage image = new BufferedImage(width, height, type);
      Random random = new Random(width * 17L + height);

      for(int y = 0; y < height; y++) {
         for(int x = 0; x < width; x++) {
            int alpha = switch((x + y) % 3) {
               case 0 -> 0;
               case 1 -> random.nextInt(256);
               default -> 255;
            };

            image.setRGB(x, y, (alpha << 24) | random.nextInt(0x1000000));
         }
      }

      return image;
   }

   /**
    * An image that is not a {@link BufferedImage}, produced by an image producer.
    */
   private static Image toolkitImage(int width, int height) {
      int[] pixels = new int[width * height];
      Random random = new Random(width * 13L + height);

      for(int i = 0; i < pixels.length; i++) {
         pixels[i] = i % 5 == 0 ? random.nextInt(0x1000000) : 0xff000000 | random.nextInt();
      }

      Image image = Toolkit.getDefaultToolkit().createImage(
         new MemoryImageSource(width, height, pixels, 0, width));
      assertEquals(width, image.getWidth(null), "toolkit image not loaded");
      assertEquals(height, image.getHeight(null), "toolkit image not loaded");
      return image;
   }

   private static String describe(Image image) {
      String type = image instanceof BufferedImage ?
         "type " + ((BufferedImage) image).getType() : image.getClass().getSimpleName();
      return type + " " + image.getWidth(null) + "x" + image.getHeight(null);
   }

   private static void assumeAllocationMeasurable(com.sun.management.ThreadMXBean threads) {
      Assumptions.assumeTrue(threads.isThreadAllocatedMemorySupported());

      if(!threads.isThreadAllocatedMemoryEnabled()) {
         threads.setThreadAllocatedMemoryEnabled(true);
      }
   }

   private static final String FILTERED = "image.filtered";
   private String savedFiltered;
}
