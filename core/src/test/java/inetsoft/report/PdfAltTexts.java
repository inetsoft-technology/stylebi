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

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the /Alt strings of an unencrypted PDF as a reader decodes them.
 */
public final class PdfAltTexts {
   private PdfAltTexts() {
   }

   /**
    * @param pdf the PDF's bytes as ISO-8859-1 text.
    * @return each /Alt string, in file order.
    */
   public static List<String> altTexts(String pdf) {
      List<String> texts = new ArrayList<>();
      Matcher alt = ALT.matcher(pdf);

      while(alt.find()) {
         int start = alt.end();
         byte[] bytes = pdf.charAt(start) == '<' ? hex(pdf, start) : literal(pdf, start);
         texts.add(decode(bytes));
      }

      return texts;
   }

   // a hex string, whitespace ignored, an odd last digit followed by 0
   private static byte[] hex(String pdf, int start) {
      StringBuilder digits = new StringBuilder();

      for(int i = start + 1; pdf.charAt(i) != '>'; i++) {
         if(!Character.isWhitespace(pdf.charAt(i))) {
            digits.append(pdf.charAt(i));
         }
      }

      if(digits.length() % 2 != 0) {
         digits.append('0');
      }

      byte[] bytes = new byte[digits.length() / 2];

      for(int i = 0; i < bytes.length; i++) {
         bytes[i] = (byte) Integer.parseInt(digits.substring(2 * i, 2 * i + 2), 16);
      }

      return bytes;
   }

   // a literal string: balanced parentheses and backslash escapes
   private static byte[] literal(String pdf, int start) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      int depth = 0;

      for(int i = start + 1; ; i++) {
         char c = pdf.charAt(i);

         if(c == '\\') {
            char next = pdf.charAt(++i);
            int esc = "nrtbf()\\".indexOf(next);

            if(esc >= 0) {
               out.write("\n\r\t\b\f()\\".charAt(esc));
            }
            else if(next >= '0' && next <= '7') {
               int end = i;

               while(end < i + 3 && pdf.charAt(end) >= '0' && pdf.charAt(end) <= '7') {
                  end++;
               }

               out.write(Integer.parseInt(pdf.substring(i, end), 8));
               i = end - 1;
            }
            else if(next == '\r' && pdf.charAt(i + 1) == '\n') {
               i++;
            }
            // any other character after a backslash stands for itself
            else if(next != '\n' && next != '\r') {
               out.write(next);
            }
         }
         else if(c == '(') {
            depth++;
            out.write(c);
         }
         else if(c == ')') {
            if(depth == 0) {
               break;
            }

            depth--;
            out.write(c);
         }
         // an unescaped end of line reads as a line feed
         else if(c == '\r') {
            out.write('\n');

            if(pdf.charAt(i + 1) == '\n') {
               i++;
            }
         }
         else {
            out.write(c);
         }
      }

      return out.toByteArray();
   }

   // UTF-16BE after a byte order mark, else PDFDocEncoding, which is Latin-1 for text
   private static String decode(byte[] bytes) {
      if(bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
         return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
      }

      return new String(bytes, StandardCharsets.ISO_8859_1);
   }

   private static final Pattern ALT = Pattern.compile("/Alt\\s*(?=[(<])");
}
