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
package inetsoft.report.io.viewsheet.html;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static inetsoft.uql.viewsheet.internal.richtitle.ShapeFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * An HTML title holds an icon's and a trend's paths where the resolved title has them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class HTMLRichTitleShapesTest {
   @Test
   void everyShapeIsInItsPlace() {
      ResolvedRichTitle title = title(true, 0);
      Element html = render(title);
      assertHtml(title, html);
      assertEquals("Revenue", html.wholeText());
      assertThrows(AssertionError.class, () -> assertHtml(title, render(title(true, 1))),
                   "control: a pixel off is seen");
   }

   @Test
   void aLaidOutTitleIsInItsPlace() {
      ResolvedRichTitle title = resolved(true);
      Element html = render(title);
      assertHtml(title, html);
      assertEquals("Revenue", html.wholeText());
   }

   @Test
   void theMarkupIsTheResolvedPath() {
      ResolvedRun run = trend(TrendRun.Type.AREA, 7, 1, 2);
      Element svg = render(title(500, run)).selectFirst("svg");

      assertEquals("0 0 100 32", svg.attr("viewBox"));
      assertEquals("true", svg.attr("aria-hidden"));
      assertEquals(3, svg.children().size());

      for(int i = 0; i < 3; i++) {
         assertEquals(run.getShapes().get(i).getPath(), svg.child(i).attr("d"));
         assertEquals("#12345f", svg.child(i).attr("fill"));
      }

      assertEquals("0.149", svg.child(0).attr("fill-opacity"));
      assertFalse(svg.child(1).hasAttr("fill-opacity"), "the line is opaque");
   }

   @Test
   void noIconIsAGlyph() {
      for(IconShape icon : IconShape.values()) {
         assertNoText(title(500, ResolvedRun.icon(
            FONT, INK, 0, 0, 16, IconGlyph.of(icon, 16, false, INK, false).shapes(INK))));
      }

      assertNoText(title(false, 0));
      ResolvedRichTitle star =
         title(500, new ResolvedRun("\u2605", FONT, INK, 0, 0, 12, 16, 12));
      assertThrows(AssertionError.class, () -> assertNoText(star), "control: a star is text");
   }

   private static void assertNoText(ResolvedRichTitle title) {
      Element html = render(title);
      assertTrue(html.select("svg path").size() > 0 || !html.wholeText().isEmpty(), "premise");
      assertEquals("", html.wholeText());
      assertEquals(0, html.select("text, img, [class]").size());
   }

   private static void assertHtml(ResolvedRichTitle expected, Element html) {
      List<Shape> shapes = new ArrayList<>();
      List<Color> colors = new ArrayList<>();

      for(Element path : html.select("svg > path")) {
         Element svg = path.parent();
         String[] box = svg.attr("viewBox").split(" ");
         AffineTransform at = new AffineTransform();

         for(Element e = svg; e != html; e = e.parent()) {
            at.preConcatenate(AffineTransform.getTranslateInstance(px(e, "left"), px(e, "top")));
         }

         at.scale(px(svg, "width") / Double.parseDouble(box[2]),
                  px(svg, "height") / Double.parseDouble(box[3]));
         shapes.add(at.createTransformedShape(parse(path.attr("d"))));
         String opacity = path.attr("fill-opacity");
         Color fill = Color.decode(path.attr("fill"));
         colors.add(new Color(fill.getRed(), fill.getGreen(), fill.getBlue(), opacity.isEmpty() ?
            255 : (int) Math.round(255 * Double.parseDouble(opacity))));
      }

      assertDrawn(expected, shapes, colors);
   }

   private static Path2D parse(String data) {
      Path2D path = new Path2D.Double();
      Matcher parts = Pattern.compile("([MLCZ])([^MLCZ]*)").matcher(data);

      while(parts.find()) {
         double[] c = parts.group(2).isEmpty() ? new double[0] :
            Arrays.stream(parts.group(2).split(" ")).mapToDouble(Double::parseDouble).toArray();

         switch(parts.group(1)) {
         case "M" -> path.moveTo(c[0], c[1]);
         case "L" -> path.lineTo(c[0], c[1]);
         case "C" -> path.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
         default -> path.closePath();
         }
      }

      return path;
   }

   private static double px(Element element, String name) {
      Matcher value = Pattern.compile("(?:^|;)" + name + ":(-?[\\d.]+)px")
         .matcher(element.attr("style"));
      assertTrue(value.find(), name + " in " + element.attr("style"));
      return Double.parseDouble(value.group(1));
   }

   private static Element render(ResolvedRichTitle title) {
      return Jsoup.parse("<body>" + HTMLRichTitle.title(
         title, "t", new Rectangle(20, 30, 520, 60), null, 1, null) + "</body>").body().child(0);
   }
}
