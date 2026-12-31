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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.report.*;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.ShapeFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A PDF page has an icon's and a trend's paths where the resolved title has them.
 */
@ExtendWith({ SpringExtension.class, PdfTextExtension.class })
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PDFRichTitleShapesTest {
   @Test
   void everyShapeIsInItsPlace() {
      ResolvedRichTitle title = title(true, 0);
      PdfContent pdf = pdf(title);
      assertPdf(title, pdf);
      assertEquals("Revenue", pdf.text(), "the text between them");
      assertEquals(INK, pdf.texts().get(0).color(), "keeps its colour");
      assertEquals(1f, pdf.texts().get(0).alpha(), "and is opaque");
      assertThrows(AssertionError.class, () -> assertPdf(title, pdf(title(true, 1))),
                   "control: a pixel off is seen");
   }

   @Test
   void aLaidOutTitleIsInItsPlace() {
      ResolvedRichTitle title = resolved(true);
      PdfContent pdf = pdf(title);
      assertPdf(title, pdf);
      assertEquals("Revenue", pdf.text());
   }

   @Test
   void noIconIsAGlyph() {
      for(IconShape icon : IconShape.values()) {
         PdfContent pdf = pdf(title(500, ResolvedRun.icon(
            FONT, INK, 0, 0, 26, IconGlyph.of(icon, 16, true, INK, false).shapes(INK))));
         assertEquals(List.of(), pdf.texts());
         assertEquals(2, pdf.fills().size(), "the circle and the glyph of " + icon);
      }

      assertFalse(pdf(title(500, new ResolvedRun("*", FONT, INK, 0, 0, 12, 16, 12))).texts()
                     .isEmpty(), "control: a star is text");
   }

   private static void assertPdf(ResolvedRichTitle expected, PdfContent pdf) {
      AffineTransform back = AffineTransform.getTranslateInstance(-20, -30);
      List<Color> colors = pdf.fills().stream().map(fill -> new Color(
         fill.color().getRed(), fill.color().getGreen(), fill.color().getBlue(),
         Math.round(255 * fill.alpha()))).toList();
      assertDrawn(expected, pdf.fillShapes().stream().map(back::createTransformedShape).toList(),
                  colors);
   }

   // the title at 20, 30 of a page
   private static PdfContent pdf(ResolvedRichTitle title) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = new PDFPrinter(out);
      printer.setCompressText(false);
      new RichTitlePainter(title, null, new PDFTitlePen()).paint(printer, 20, 30, 520, 60);
      printer.dispose();
      printer.close();
      return new PdfContent(out.toString(StandardCharsets.ISO_8859_1));
   }
}
