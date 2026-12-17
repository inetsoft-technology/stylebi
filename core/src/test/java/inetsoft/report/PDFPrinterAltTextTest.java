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

import inetsoft.report.internal.PainterElementDef;
import inetsoft.report.internal.PainterPaintable;
import inetsoft.report.pdf.PDF3Generator;
import inetsoft.report.pdf.PDF8Generator;
import inetsoft.report.pdf.PDFEncryptInfo;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRun;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFootnotePainter;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitlePainter;
import inetsoft.uql.viewsheet.internal.richtitle.TextMeasurer;
import inetsoft.uql.viewsheet.internal.richtitle.Tone;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A tagged PDF writes a figure's alternative text as a PDF string a reader decodes back to
 * the text it was given.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class PDFPrinterAltTextTest {
   @Test
   void altTextWithParenthesesAndUmlautsReadsBack() {
      String alt = "($4.82M) Umsatz \\ " + UMLAUT;

      assertEquals(List.of(alt), PdfAltTexts.altTexts(figure(alt)));
   }

   @Test
   void anUnbalancedParenthesisReadsBack() {
      String alt = "Sales) up";

      assertEquals(List.of(alt), PdfAltTexts.altTexts(figure(alt)));
   }

   @Test
   void aPlainAltTextReadsBack() {
      assertEquals(List.of("Chart1"), PdfAltTexts.altTexts(figure("Chart1")));
   }

   @Test
   void aPlainAltTextStaysALiteral() {
      String pdf = figure("Chart1");

      assertEquals("/Alt (Chart1)", altLine(pdf));
   }

   @Test
   void asciiParenthesesAndBackslashAreEscapedInALiteral() {
      String alt = "Sales) (up \\ 4%";
      String pdf = figure(alt);

      assertEquals("/Alt (Sales\\) \\(up \\\\ 4%)", altLine(pdf));
      assertEquals(List.of(alt), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void lineBreaksAndTabsReadBack() {
      String alt = "line 1\nline 2\r\nline 3\rend\t.";
      String pdf = figure(alt);

      assertTrue(altLine(pdf).startsWith("/Alt ("), "a literal: " + altLine(pdf));
      assertEquals(List.of(alt), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void nonAsciiIsUtf16Hex() {
      String alt = "Umsatz " + UMLAUT;
      String pdf = figure(alt);

      assertTrue(altLine(pdf).toLowerCase().startsWith("/alt <feff"), altLine(pdf));
      assertEquals(List.of(alt), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void controlCharactersAreUtf16Hex() {
      for(String alt : new String[] { "delete\u007f", "unit\u001fseparator" }) {
         String pdf = figure(alt);

         assertTrue(altLine(pdf).toLowerCase().startsWith("/alt <feff"), altLine(pdf));
         assertEquals(List.of(alt), PdfAltTexts.altTexts(pdf));
      }
   }

   @Test
   void anEncryptedPdfWritesTheAltEncryptedInHex() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = PDF3Generator.getPDFGenerator(out).getPrinter();
      PDFEncryptInfo encryption = new PDFEncryptInfo();
      encryption.setOwnerPassword("owner");
      printer.setEncryptInfo(encryption);
      assertTrue(printer.isEncrypted(), "precondition: an encrypted PDF");

      String pdf = figure(printer, out, "Chart1");

      Matcher alt = Pattern.compile("(\\d+) 0 obj\\s*<<\\s*/Alt <([0-9a-fA-F]*)>").matcher(pdf);
      assertTrue(alt.find(), "the alt is a hex string: " + altLine(pdf));
      byte[] written = HexFormat.of().parseHex(alt.group(2));
      byte[] text = "Chart1".getBytes(StandardCharsets.UTF_16BE);
      byte[] plain = new byte[text.length + 2];
      plain[0] = (byte) 0xFE;
      plain[1] = (byte) 0xFF;
      System.arraycopy(text, 0, plain, 2, text.length);
      assertFalse(Arrays.equals(plain, written), "the alt is encrypted");

      // the same RC4 key stream decrypts it
      Method encrypt = PDFPrinter.class.getDeclaredMethod(
         "encrypt", int.class, int.class, byte[].class);
      encrypt.setAccessible(true);
      byte[] decrypted = (byte[]) encrypt.invoke(printer, Integer.parseInt(alt.group(1)), 0,
                                                 written);
      assertArrayEquals(plain, decrypted);
   }

   @Test
   void aFigureWithoutAltTextWritesNone() {
      String pdf = figure(null);

      assertTrue(pdf.contains("/Figure"), "precondition: a figure is tagged");
      assertEquals(List.of(), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void aRichTitleWithASentencePrintsAsAFigure() throws Exception {
      String pdf = printRichTitle("Revenue rose (Q3)");

      assertTrue(pdf.contains("/Figure"), "the title is a figure");
      assertEquals(List.of("Revenue rose (Q3)"), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void aRichTitleWithoutASentenceStaysAnArtifact() throws Exception {
      String pdf = printRichTitle(null);

      assertTrue(pdf.contains("/Artifact"), "the title is an artifact");
      assertFalse(pdf.contains("/Figure"));
   }

   @Test
   void aFootnoteWithTextPrintsAsAFigure() throws Exception {
      String pdf = printFootnote("Net (NRR): Revenue " + UMLAUT);

      assertTrue(pdf.contains("/Figure"), "the footnote is a figure");
      assertEquals(List.of("Net (NRR): Revenue " + UMLAUT), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void aFootnoteWithoutTextStaysAnArtifact() throws Exception {
      String pdf = printFootnote(null);

      assertTrue(pdf.contains("/Artifact"), "the footnote is an artifact");
      assertFalse(pdf.contains("/Figure"));
   }

   // an accessible PDF of a print layout's footnote painter
   private static String printFootnote(String alt) throws Exception {
      ResolvedFootnote fn = RichTitleFootnote.layout(
         List.of(new RichTitleFootnote.Note("Net", "Revenue")),
         new Font("Dialog", Font.PLAIN, 12), 300, 100, false, TextMeasurer.common());
      assertNotNull(fn, "precondition: a footnote");
      RichTitleFootnotePainter painter = new RichTitleFootnotePainter(fn, alt) {
         // drawing PDF text needs ArabicTextUtilImpl, which is not available in core
         @Override
         protected void drawRun(Graphics g, ResolvedFootnote.Run run, float x, float baseline) {
         }
      };

      return printPainter(painter);
   }

   // an accessible PDF of a print layout's rich title painter
   private static String printRichTitle(String alt) throws Exception {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));
      ResolvedRichTitle rich = info.resolveRichTitle(300);
      assertNotNull(rich, "precondition: a resolved title");
      RichTitlePainter painter = new RichTitlePainter(rich, alt) {
         // drawing PDF text needs ArabicTextUtilImpl, which is not available in core
         @Override
         protected void drawRun(Graphics g, ResolvedRun run, float x, float baseline) {
         }
      };

      return printPainter(painter);
   }

   private static String printPainter(Painter painter) throws Exception {
      PainterElementDef elem = new PainterElementDef(new TabularSheet(null, null), painter);
      PainterPaintable pt = new PainterPaintable(
         10, 10, 300, 30, new Dimension(300, 30), 300, 30, elem, painter, 0, 0, 0);

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDF8Generator generator = new PDF8Generator(out);
      PDFPrinter printer = generator.getPrinter();
      printer.setAccessible(true);
      printer.setCompressText(false);
      Method print = PDF8Generator.class.getDeclaredMethod(
         "print", StylePage.class, Paintable.class, int.class, Graphics.class, List.class,
         Class.forName("inetsoft.report.pdf.PDF3Generator$LinkContext"), int.class);
      print.setAccessible(true);

      print.invoke(generator, null, pt, 0, printer, List.of(), null, 0);
      printer.dispose();
      printer.close();

      return out.toString(StandardCharsets.ISO_8859_1);
   }

   // the line of the first /Alt entry
   private static String altLine(String pdf) {
      int start = pdf.indexOf("/Alt");
      assertTrue(start >= 0, "an /Alt entry");
      int end = pdf.indexOf('\n', start);
      String line = pdf.substring(start, end < 0 ? pdf.length() : end);
      return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
   }

   // an accessible one-page PDF holding one figure with the alt text
   private static String figure(String alt) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      return figure(PDF3Generator.getPDFGenerator(out).getPrinter(), out, alt);
   }

   private static String figure(PDFPrinter printer, ByteArrayOutputStream out, String alt) {
      printer.setAccessible(true);
      printer.setCompressText(false);

      printer.startFigure(alt);
      printer.fillRect(10, 10, 20, 20);
      printer.endFigure();
      printer.dispose();
      printer.close();

      return out.toString(StandardCharsets.ISO_8859_1);
   }

   // u with diaeresis, a Latin-1 letter outside ASCII
   private static final char UMLAUT = (char) 0xFC;
}
