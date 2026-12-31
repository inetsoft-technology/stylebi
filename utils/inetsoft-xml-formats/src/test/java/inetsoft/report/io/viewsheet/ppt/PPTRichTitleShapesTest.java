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
package inetsoft.report.io.viewsheet.ppt;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.apache.poi.xslf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.ShapeFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A slide has an icon's and a trend's paths as freeforms where the resolved title has them, at
 * 0.75 points to the pixel.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PPTRichTitleShapesTest {
   @BeforeEach
   void setUp() {
      show = new XMLSlideShow();
      slide = show.createSlide();
   }

   @AfterEach
   void tearDown() throws Exception {
      show.close();
   }

   @Test
   void everyShapeIsInItsPlace() {
      ResolvedRichTitle title = title(true, 0);
      XSLFGroupShape group = write(title);
      assertSlide(title, group);
      assertEquals("Revenue", text(group));
      XSLFGroupShape moved = write(title(true, 1));
      assertThrows(AssertionError.class, () -> assertSlide(title, moved),
                   "control: a pixel off is seen");
   }

   @Test
   void aLaidOutTitleIsInItsPlace() {
      ResolvedRichTitle title = resolved(true);
      XSLFGroupShape group = write(title);
      assertSlide(title, group);
      assertEquals("Revenue", text(group));
   }

   @Test
   void noIconIsAGlyph() {
      for(IconShape icon : IconShape.values()) {
         XSLFGroupShape group = write(title(500, ResolvedRun.icon(
            FONT, INK, 0, 0, 26, IconGlyph.of(icon, 16, true, INK, false).shapes(INK))));
         assertEquals(2, freeforms(group).size(), "the circle and the glyph of " + icon);
         assertEquals(2, group.getShapes().size(), "and nothing else");
         assertEquals("", text(group));
      }

      assertEquals("\u2605", text(write(title(500, new ResolvedRun(
         "\u2605", FONT, INK, 0, 0, 12, 16, 12)))), "control: a star is text");
   }

   @Test
   void aRunPastItsCellIsCutAtTheCell() {
      ResolvedRun trend = trend(TrendRun.Type.BARS, 0, 1, 1, 1, 1);
      Rectangle2D whole = freeforms(write(title(500, trend))).get(0).getAnchor();
      Rectangle2D cut = freeforms(write(title(50, trend))).get(0).getAnchor();
      // the cell ends 60 px into the title
      assertTrue(whole.getMaxX() > LEFT + 60 * 0.75, "premise: it is wider than the cell");
      assertTrue(cut.getMaxX() <= LEFT + 60 * 0.75 + 0.01, cut.toString());
      assertEquals(whole.getMinX(), cut.getMinX(), 0.01);
   }

   private static void assertSlide(ResolvedRichTitle expected, XSLFGroupShape group) {
      AffineTransform toPixels = AffineTransform.getScaleInstance(1 / 0.75, 1 / 0.75);
      toPixels.translate(-LEFT, -TOP);
      List<XSLFFreeformShape> forms = freeforms(group);
      assertDrawn(expected, forms.stream()
                     .map(form -> toPixels.createTransformedShape(form.getPath())).toList(),
                  forms.stream().map(XSLFSimpleShape::getFillColor).toList());

      for(int i = 0; i < forms.size(); i++) {
         Rectangle2D box = shapes(expected).get(i).shape().getBounds2D();
         Rectangle2D anchor =
            toPixels.createTransformedShape(forms.get(i).getAnchor()).getBounds2D();
         assertEquals(box.getX(), anchor.getX(), TOLERANCE);
         assertEquals(box.getY(), anchor.getY(), TOLERANCE);
         assertEquals(box.getMaxX(), anchor.getMaxX(), TOLERANCE);
         assertEquals(box.getMaxY(), anchor.getMaxY(), TOLERANCE);
      }
   }

   private XSLFGroupShape write(ResolvedRichTitle title) {
      return PPTRichTitle.title(slide, title,
                                new Rectangle2D.Double(LEFT, TOP, 520 * 0.75, 60 * 0.75), null);
   }

   private static List<XSLFFreeformShape> freeforms(XSLFGroupShape group) {
      return group.getShapes().stream().filter(XSLFFreeformShape.class::isInstance)
         .map(XSLFFreeformShape.class::cast).toList();
   }

   private static String text(XSLFGroupShape group) {
      StringBuilder text = new StringBuilder();
      group.getShapes().stream().filter(XSLFTextShape.class::isInstance)
         .forEach(shape -> text.append(((XSLFTextShape) shape).getText()));
      return text.toString();
   }

   private static final double LEFT = 15;
   private static final double TOP = 22.5;
   private XMLSlideShow show;
   private XSLFSlide slide;
}
