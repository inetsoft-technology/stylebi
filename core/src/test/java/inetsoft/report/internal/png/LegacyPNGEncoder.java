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

import java.awt.*;
import java.awt.image.ColorModel;
import java.awt.image.PixelGrabber;
import java.io.*;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * A copy of the PNG encoder as it was before Bug #81607, kept as the oracle for the
 * byte-identity test. It grabs the whole image into an {@code int[]}, converts it into a
 * whole-image {@code byte[]} and then filters and deflates it row by row, with a new
 * filter buffer for every row. The streaming encoder must produce exactly the same bytes.
 */
final class LegacyPNGEncoder implements PNGConstants {
   private LegacyPNGEncoder() {
   }

   static byte[] encode(Image image, boolean alpha, Integer dpi, boolean filtered)
      throws IOException
   {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(new BufferedOutputStream(bytes));
      int bytesPer = alpha ? 4 : 3;
      int bitDepth = 8;
      int width = image.getWidth(null);
      int height = image.getHeight(null);
      byte[] imageData = imageData(image, width, height, bitDepth, alpha);
      CRC32 crc = new CRC32();

      out.write(PNG_SIGNATURE);

      byte colorType = PNG_COLOR_TYPE_COLOR;

      if(alpha) {
         colorType |= PNG_COLOR_TYPE_ALPHA;
      }

      byte[] hdr = { (byte) ((width >> 24) & 0xff), (byte) ((width >> 16) & 0xff),
         (byte) ((width >> 8) & 0xff), (byte) (width & 0xff),
         (byte) ((height >> 24) & 0xff), (byte) ((height >> 16) & 0xff),
         (byte) ((height >> 8) & 0xff), (byte) (height & 0xff), (byte) bitDepth,
         colorType, PNG_COMPRESSION_TYPE_DEFAULT, PNG_FILTER_METHOD_DEFAULT,
         PNG_INTERLACE_NONE };
      chunk(out, crc, PNG_IHDR, hdr, 13);

      if(dpi != null) {
         int dpm = (int) (dpi * 39.370079);
         byte[] phys = { (byte) ((dpm >> 24) & 0xff), (byte) ((dpm >> 16) & 0xff),
            (byte) ((dpm >> 8) & 0xff), (byte) (dpm & 0xff),
            (byte) ((dpm >> 24) & 0xff), (byte) ((dpm >> 16) & 0xff),
            (byte) ((dpm >> 8) & 0xff), (byte) (dpm & 0xff), (byte) 1 };
         chunk(out, crc, PNG_PHYS, phys, phys.length);
      }

      Deflater zstream = new Deflater();
      zstream.setStrategy(filtered ? Deflater.FILTERED : Deflater.DEFAULT_STRATEGY);
      zstream.setLevel(Deflater.DEFAULT_COMPRESSION);
      byte[] zbuf = new byte[PNG_ZBUF_SIZE];
      int zoffset = 0;
      int rowSize = width * bitDepth / 8 * bytesPer;
      byte[] scanLine = new byte[Math.max(rowSize, 0)];
      byte[] priorLine;

      for(int row = 0; row < height; row++) {
         priorLine = scanLine;
         scanLine = new byte[rowSize];
         System.arraycopy(imageData, row * rowSize, scanLine, 0, rowSize);
         byte[] filteredLine = applyFilter(scanLine, priorLine, bitDepth, alpha, filtered);
         zstream.setInput(filteredLine, 0, filteredLine.length);

         do {
            zoffset += zstream.deflate(zbuf, zoffset, zbuf.length - zoffset);

            if(zoffset == zbuf.length) {
               chunk(out, crc, PNG_IDAT, zbuf, zoffset);
               zoffset = 0;
            }
         }
         while(!zstream.needsInput());
      }

      zstream.finish();

      do {
         zoffset += zstream.deflate(zbuf, zoffset, zbuf.length - zoffset);

         if(zstream.finished() || zoffset == zbuf.length) {
            chunk(out, crc, PNG_IDAT, zbuf, zoffset);
            zoffset = 0;
         }
      }
      while(!zstream.finished());

      chunk(out, crc, PNG_IEND, new byte[] { 0 }, 0);
      out.flush();
      return bytes.toByteArray();
   }

   private static byte[] imageData(Image image, int width, int height, int bitDepth,
                                   boolean alpha)
   {
      int bytesPer = alpha ? 4 : 3;
      byte[] imageData = new byte[width * bitDepth / 8 * bytesPer * height];
      int[] pixels = new int[width * height];
      PixelGrabber grabber = new PixelGrabber(image, 0, 0, width, height, pixels, 0, width);

      try {
         if(image.getSource() != null) {
            grabber.grabPixels();
         }
      }
      catch(InterruptedException e) {
         throw new IllegalStateException(e);
      }

      ColorModel model = grabber.getColorModel();
      ColorModel defaultRGB = ColorModel.getRGBdefault();

      for(int i = 0, j = -1; i < pixels.length; i++) {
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

         if(aa == 0) {
            imageData[++j] = (byte) 255;
            imageData[++j] = (byte) 255;
            imageData[++j] = (byte) 255;
         }
         else {
            imageData[++j] = (byte) red;
            imageData[++j] = (byte) green;
            imageData[++j] = (byte) blue;
         }

         if(alpha) {
            imageData[++j] = (byte) aa;
         }
      }

      return imageData;
   }

   private static void chunk(DataOutputStream out, CRC32 crc, byte[] id, byte[] data,
                             int len) throws IOException
   {
      out.writeInt(len);
      out.write(id);
      out.write(data, 0, len);
      crc.reset();
      crc.update(id, 0, id.length);
      crc.update(data, 0, len);
      out.writeInt((int) crc.getValue());
   }

   // the filter selection exactly as before, including that the second buffer is reused
   // by the later filters once it has been chosen
   private static byte[] applyFilter(byte[] scanLine, byte[] priorLine, int bitDepth,
                                     boolean alpha, boolean filtered)
   {
      int bpp = bitDepth / 8 * (alpha ? 4 : 3);
      byte[] buff1 = new byte[scanLine.length + 1];
      buff1[0] = PNG_FILTER_NULL;
      System.arraycopy(scanLine, 0, buff1, 1, buff1.length - 1);

      if(!filtered) {
         return buff1;
      }

      byte[] buff2 = new byte[scanLine.length + 1];
      int sum1 = 0;

      for(int i = 1; i < buff1.length; i++) {
         sum1 += ((int) buff1[i]) & 0xFF;
      }

      int sum2 = buff2[0];
      buff2[0] = PNG_FILTER_SUB;

      for(int i = 1; i < buff2.length; i++) {
         byte b = i - 1 - bpp >= 0 ? scanLine[i - 1 - bpp] : 0;
         buff2[i] = (byte) (u(scanLine[i - 1]) - u(b));
         sum2 += Math.abs((int) buff2[i]);
      }

      if(sum2 < sum1) {
         buff1 = buff2;
         sum1 = sum2;
      }

      sum2 = 0;
      buff2[0] = PNG_FILTER_UP;

      for(int i = 1; i < buff2.length; i++) {
         buff2[i] = (byte) (u(scanLine[i - 1]) - u(priorLine[i - 1]));
         sum2 += Math.abs((int) buff2[i]);
      }

      if(sum2 < sum1) {
         buff1 = buff2;
         sum1 = sum2;
      }

      sum2 = 0;
      buff2[0] = PNG_FILTER_AVERAGE;

      for(int i = 1; i < buff2.length; i++) {
         byte b = i - 1 - bpp >= 0 ? scanLine[i - 1 - bpp] : 0;
         buff2[i] = (byte) (u(scanLine[i - 1]) - ((u(b) + u(priorLine[i - 1])) / 2));
         sum2 += Math.abs((int) buff2[i]);
      }

      if(sum2 < sum1) {
         buff1 = buff2;
         sum1 = sum2;
      }

      sum2 = 0;
      buff2[0] = PNG_FILTER_PAETH;

      for(int i = 1; i < buff2.length; i++) {
         byte a = scanLine[i - 1];
         byte b = i - 1 - bpp >= 0 ? scanLine[i - 1 - bpp] : 0;
         byte c = priorLine[i - 1];
         byte d = i - 1 - bpp >= 0 ? priorLine[i - 1 - bpp] : 0;
         buff2[i] = (byte) (u(a) - u(paeth(b, c, d)));
         sum2 += Math.abs((int) buff2[i]);
      }

      if(sum2 < sum1) {
         buff1 = buff2;
      }

      return buff1;
   }

   private static byte paeth(byte left, byte up, byte upLeft) {
      int p = u(left) + u(up) - u(upLeft);
      int pleft = Math.abs(p - u(left));
      int pup = Math.abs(p - u(up));
      int pupLeft = Math.abs(p - u(upLeft));

      if(pleft <= pup && pleft <= pupLeft) {
         return left;
      }

      if(pup <= pupLeft) {
         return up;
      }

      return upLeft;
   }

   private static int u(byte b) {
      return ((int) b) & 0xFF;
   }
}
