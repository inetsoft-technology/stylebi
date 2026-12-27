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

import inetsoft.report.io.ArabicTextUtil;
import inetsoft.report.pdf.PDF8Printer;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Math signs and Greek letters are written as codes of the base 14 Symbol font. That font has
 * no bold or italic variant, and selecting it must not change the font or the encoding of the
 * text around the sign.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PDFPrinterSymbolFontTest {
   private static final String GE = "\u2265"; // greater-than or equal, 0xb3 in Symbol
   private static final String GE_CODE = "<b3>";
   private static final String L_STROKE = "\u0141"; // above U+00FF and not a symbol

   private Object savedArabic;

   @BeforeEach
   void stubArabicTextUtil() throws Exception {
      // ArabicTextUtilImpl is not on core's test classpath
      Field field = ArabicTextUtil.class.getDeclaredField("instance");
      field.setAccessible(true);
      savedArabic = field.get(null);
      field.set(null, new ArabicTextUtil() {
         @Override
         public boolean containsArabic(String text) {
            return false;
         }

         @Override
         public String createSubstituteString(String text) {
            return text;
         }

         @Override
         public char getMirrorCharacter(char c) {
            return c;
         }
      });
   }

   @AfterEach
   void restoreArabicTextUtil() throws Exception {
      Field field = ArabicTextUtil.class.getDeclaredField("instance");
      field.setAccessible(true);
      field.set(null, savedArabic);
   }

   // Helvetica is a base 14 font, so nothing depends on the installed fonts
   static Stream<Arguments> printersAndStyles() {
      Map<String, Function<OutputStream, PDFPrinter>> printers = new LinkedHashMap<>();
      printers.put("PDFPrinter", PDFPrinter::new);
      printers.put("PDF8Printer", PDF8Printer::new);
      Map<Integer, String> fonts = new LinkedHashMap<>();
      fonts.put(Font.PLAIN, "Helvetica");
      fonts.put(Font.BOLD, "Helvetica-Bold");
      fonts.put(Font.ITALIC, "Helvetica-Oblique");
      fonts.put(Font.BOLD | Font.ITALIC, "Helvetica-BoldOblique");

      return printers.entrySet().stream().flatMap(p -> fonts.entrySet().stream().map(
         f -> Arguments.of(p.getKey(), f.getValue(), p.getValue(),
                           new Font("Helvetica", f.getKey(), 12))));
   }

   @ParameterizedTest(name = "{0} {1}")
   @MethodSource("printersAndStyles")
   void signIsWrittenInTheBase14SymbolFont(String name, String textFont,
                                           Function<OutputStream, PDFPrinter> factory, Font font)
   {
      Pdf pdf = render(factory, font, p -> p.drawString("x " + GE + " 5", 10, 20));

      assertEquals(List.of("(x )", GE_CODE, "( 5)"), pdf.shown(), pdf.source);
      pdf.assertFont(1, "Symbol", "/PDFDocEncoding");
      pdf.assertFont(0, textFont, "/WinAnsiEncoding");
      pdf.assertFont(2, textFont, "/WinAnsiEncoding");
      assertFalse(pdf.source.contains("/BaseFont /Symbol-"), pdf.source);
   }

   @ParameterizedTest(name = "{0} {1}")
   @MethodSource("printersAndStyles")
   void textAfterTrailingSignUsesTheTextFont(String name, String textFont,
                                             Function<OutputStream, PDFPrinter> factory, Font font)
   {
      Pdf pdf = render(factory, font, p -> {
         p.drawString("only " + GE, 10, 20);
         assertEquals(font, p.getFont(), "the caller's font is kept");
         p.drawString("next", 10, 40);
      });

      assertEquals(List.of("(only )", GE_CODE, "(next)"), pdf.shown(), pdf.source);
      pdf.assertFont(2, textFont, "/WinAnsiEncoding");
   }

   @ParameterizedTest(name = "{0} {1}")
   @MethodSource("printersAndStyles")
   void signAfterRangeCharacterEndsTheRangeEncoding(String name, String textFont,
                                                    Function<OutputStream, PDFPrinter> factory,
                                                    Font font)
   {
      Pdf pdf = render(factory, font, p -> p.drawString(L_STROKE + GE, 10, 20));

      assertEquals(2, pdf.runs.size(), pdf.source);
      assertTrue(pdf.runs.get(0).font.matches("(?s).*/Encoding \\d+ 0 R.*"),
                 "the first character needs a range encoding\n" + pdf.source);
      assertEquals(GE_CODE, pdf.runs.get(1).text, pdf.source);
      pdf.assertFont(1, "Symbol", "/PDFDocEncoding");
      assertFont(pdf.lastFont, textFont, "/WinAnsiEncoding", pdf.source);
      // a Symbol font registered for a range is written a second time on close
      assertEquals(List.of(), pdf.duplicateObjects, pdf.source);
   }

   private static Pdf render(Function<OutputStream, PDFPrinter> factory, Font font,
                             Consumer<PDFPrinter> painter)
   {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = factory.apply(out);
      printer.setCompressText(false);
      printer.setMapSymbols(true);
      printer.setFont(font);
      painter.accept(printer);
      printer.dispose();
      printer.close();
      return new Pdf(out.toString(StandardCharsets.ISO_8859_1));
   }

   private static void assertFont(String font, String baseFont, String encoding, String source) {
      assertNotNull(font, source);
      assertTrue(font.contains("/BaseFont /" + baseFont + "\n"),
                 "expected " + baseFont + " but was " + font + "\n" + source);
      assertTrue(font.contains("/Encoding " + encoding + "\n"),
                 "expected " + encoding + " but was " + font + "\n" + source);
   }

   /** A shown string and the font object it is shown in. */
   private record Run(String text, String font) {
   }

   /** The text runs of a one page, uncompressed document. */
   private static final class Pdf {
      Pdf(String raw) {
         source = raw.replace("\r\n", "\n");
         Map<String, String> objects = new HashMap<>();
         Matcher m = Pattern.compile("(?ms)^(\\d+) 0 obj\n(.*?)^endobj").matcher(source);

         while(m.find()) {
            if(objects.put(m.group(1), m.group(2)) != null) {
               duplicateObjects.add(m.group(1));
            }
         }

         Map<String, String> fonts = new HashMap<>();
         m = Pattern.compile("(?m)^/(F\\d+) (\\d+) 0 R").matcher(source);

         while(m.find()) {
            fonts.put(m.group(1), objects.get(m.group(2)));
         }

         m = Pattern.compile("(?m)^/(F\\d+) \\d+ Tf$|^(\\(.*\\)|<.*>) Tj$").matcher(source);

         while(m.find()) {
            if(m.group(1) != null) {
               lastFont = fonts.get(m.group(1));
            }
            else {
               runs.add(new Run(m.group(2), lastFont));
            }
         }
      }

      List<String> shown() {
         return runs.stream().map(Run::text).toList();
      }

      void assertFont(int run, String baseFont, String encoding) {
         PDFPrinterSymbolFontTest.assertFont(runs.get(run).font, baseFont, encoding, source);
      }

      final String source;
      final List<Run> runs = new ArrayList<>();
      final List<String> duplicateObjects = new ArrayList<>();
      String lastFont;
   }
}
