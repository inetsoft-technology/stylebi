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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.image.*;

/**
 * The pixels of an image as PNG scan lines. The rows are read from the image one at a time
 * as they are written, so encoding needs memory for a few rows rather than for whole-image
 * copies of the pixels (Bug #81607). A {@link BufferedImage} is read directly; any other
 * image is grabbed from its producer in strips of rows.
 */
public class PNGImage {
   public PNGImage(Image image, int bitDepth, boolean alpha) {
      this.image = image;
      this.bitDepth = bitDepth;
      this.alpha = alpha;

      int bytesPer = alpha ? 4 : 3;

      width = image.getWidth(null);
      height = image.getHeight(null);
      row = 0;
      lineSize = width * bitDepth / 8 * bytesPer;
   }

   /**
    * Get the next scan line, or null after the last row. The returned array is reused by
    * the call after the next one, so a caller can keep the previous line while it handles
    * the current one, but must not keep a line longer than that.
    */
   public byte[] getScanLine() {
      if(row >= height) {
         return null;
      }

      if(lines == null) {
         lines = new byte[][] { new byte[lineSize], new byte[lineSize] };
      }

      byte[] scanLine = lines[row & 1];
      fillScanLine(row, scanLine);
      row++;

      return scanLine;
   }

   public void reset() {
      row = 0;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   public int getBitDepth() {
      return bitDepth;
   }

   /**
    * Convert one row of the image into the scan line.
    */
   private void fillScanLine(int y, byte[] scanLine) {
      ColorModel defaultRGB = ColorModel.getRGBdefault();
      int[] pixels;
      int off;
      ColorModel model;

      if(width <= 0) {
         return;
      }

      if(image instanceof BufferedImage) {
         if(rowPixels == null) {
            rowPixels = new int[width];
         }

         // the same default RGB values a PixelGrabber produces for a BufferedImage
         ((BufferedImage) image).getRGB(0, y, width, 1, rowPixels, 0, width);
         pixels = rowPixels;
         off = 0;
         model = defaultRGB;
      }
      else {
         grabStrip(y);
         pixels = stripPixels;
         off = (y - stripStart) * width;
         model = stripModel;
      }

      int end = off + width;

      // optimize for default color model and 8 bit, very very tight loop
      if(model == defaultRGB && bitDepth == 8) {
         int red, green, blue, aa;

         for(int i = off, j = -1; i < end; i++) {
            red = (pixels[i] >>> 16) & 0xFF;
            green = (pixels[i] >>> 8) & 0xFF;
            blue = pixels[i] & 0xFF;
            aa = (pixels[i] >>> 24) & 0xFF;

            if(aa == 0) {
               scanLine[++j] = (byte) 255;
               scanLine[++j] = (byte) 255;
               scanLine[++j] = (byte) 255;
            }
            else {
               scanLine[++j] = (byte) red;
               scanLine[++j] = (byte) green;
               scanLine[++j] = (byte) blue;
            }

            if(alpha) {
               scanLine[++j] = (byte) aa;
            }
         }
      }
      // generic loop handle all color model and bit depth
      else {
         for(int i = off, j = -1; i < end; i++) {
            int red, green, blue, aa;

            if(model == defaultRGB) {
               red = (pixels[i] >>> 16) & 0xFF;
               green = (pixels[i] >>> 8) & 0xFF;
               blue = pixels[i] & 0xFF;
               aa = (pixels[i] >>> 24) & 0xFF;
            }
            else {
               red = model.getRed(pixels[i]);
               green = model.getGreen(pixels[i]);
               blue = model.getBlue(pixels[i]);
               aa = model.getAlpha(pixels[i]);
            }

            if(bitDepth == 16) {
               scanLine[++j] = (byte) ((red >> 8) & 0xff);
               scanLine[++j] = (byte) (red & 0xff);
               scanLine[++j] = (byte) ((green >> 8) & 0xff);
               scanLine[++j] = (byte) (green & 0xff);
               scanLine[++j] = (byte) ((blue >> 8) & 0xff);
               scanLine[++j] = (byte) (blue & 0xff);

               if(alpha) {
                  scanLine[++j] = (byte) ((aa >> 8) & 0xff);
                  scanLine[++j] = (byte) (aa & 0xff);
               }
            }
            else {
               if(aa == 0) {
                  scanLine[++j] = (byte) 255;
                  scanLine[++j] = (byte) 255;
                  scanLine[++j] = (byte) 255;
               }
               else {
                  scanLine[++j] = (byte) red;
                  scanLine[++j] = (byte) green;
                  scanLine[++j] = (byte) blue;
               }

               if(alpha) {
                  scanLine[++j] = (byte) aa;
               }
            }
         }
      }
   }

   /**
    * Grab the strip of rows that contains row y from the image producer, unless it is the
    * strip grabbed last.
    */
   private void grabStrip(int y) {
      if(stripPixels != null && y >= stripStart && y < stripStart + stripRows) {
         return;
      }

      int maxRows = Math.max(1, Math.min(height, STRIP_PIXELS / width));

      if(stripPixels == null) {
         stripPixels = new int[maxRows * width];
      }

      stripStart = y;
      stripRows = Math.min(maxRows, height - y);
      java.util.Arrays.fill(stripPixels, 0);

      PixelGrabber grabber = new PixelGrabber(image, 0, y, width, stripRows,
                                              stripPixels, 0, width);

      try {
         if(image.getSource() == null) {
            LOG.error("Could not get PNG image producer");
         }
         else if(!interrupted) {
            grabber.grabPixels();
         }
      }
      catch(InterruptedException e) {
         // leave the remaining rows empty instead of waiting for every strip again
         interrupted = true;
         Thread.currentThread().interrupt();
         LOG.error("Image fetch interrupted", e);
      }

      if((grabber.getStatus() & ImageObserver.ABORT) != 0) {
         LOG.error("Image fetch aborted or error");
      }

      stripModel = grabber.getColorModel();
   }

   /**
    * The number of pixels grabbed at a time from an image that is not a BufferedImage.
    */
   private static final int STRIP_PIXELS = 256 * 1024;

   private Image image;
   private int width;
   private int height;
   private int row;
   private int bitDepth;
   private int lineSize;
   private boolean alpha = false;
   private byte[][] lines;
   private int[] rowPixels;
   private int[] stripPixels;
   private int stripStart;
   private int stripRows;
   private ColorModel stripModel;
   private boolean interrupted;

   private static final Logger LOG =
      LoggerFactory.getLogger(PNGImage.class);
}
