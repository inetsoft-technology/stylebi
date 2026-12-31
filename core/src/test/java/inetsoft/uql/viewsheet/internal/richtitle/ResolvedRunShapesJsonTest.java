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
package inetsoft.uql.viewsheet.internal.richtitle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.*;
import inetsoft.web.WebConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.io.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shapes of an icon or a trend, in Java and as the browser gets them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ResolvedRunShapesJsonTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Color INK = new Color(0x0490FF);
   private final ObjectMapper server = new WebConfig().objectMapper();

   @Test
   void aShapeWritesItsPathColourAndOpacity() throws Exception {
      Path2D path = new Path2D.Double();
      path.moveTo(0, 1.004);
      path.lineTo(10.126, 20);
      path.curveTo(1, 2, 3.5, 4, -0.001, 6);
      path.closePath();

      assertEquals("{\"path\":\"M0 1L10.13 20C1 2 3.5 4 0 6Z\",\"color\":\"#0490ff\"}",
                   server.writeValueAsString(ResolvedShape.of(path, INK)));
      assertEquals("{\"path\":\"M0 1L10.13 20C1 2 3.5 4 0 6Z\",\"color\":\"#0490ff\"," +
                   "\"opacity\":0.122}",
                   server.writeValueAsString(ResolvedShape.of(path, alpha(31))));
   }

   @Test
   void theOpacityGivesTheExactAlphaBack() {
      Shape path = new Rectangle(1, 1);

      for(int alpha = 0; alpha < 255; alpha++) {
         assertEquals(alpha, Math.round(
            255 * ResolvedShape.of(path, alpha(alpha)).getOpacity()), "alpha " + alpha);
      }

      assertNull(ResolvedShape.of(path, INK).getOpacity());
   }

   @Test
   void thePaintedPathIsTheWrittenOne() {
      ResolvedShape shape = ResolvedShape.of(new Ellipse2D.Double(1.2345, 2.3456, 7.777, 8.888),
                                             INK);
      double[] c = new double[6];

      for(PathIterator iter = shape.shape().getPathIterator(null); !iter.isDone(); iter.next()) {
         int type = iter.currentSegment(c);
         assertNotEquals(PathIterator.SEG_QUADTO, type);

         for(int i = 0; i < 6; i++) {
            assertEquals(Math.round(c[i] * 100) / 100.0, c[i]);
         }
      }

      assertEquals(Path2D.WIND_NON_ZERO, shape.shape().getWindingRule());
      assertFalse(shape.getPath().matches(".*\\.\\d{3}.*"), shape.getPath());
   }

   @Test
   void aPathNotEveryWriterDrawsIsRefused() {
      Path2D quadratic = new Path2D.Double();
      quadratic.moveTo(0, 0);
      quadratic.quadTo(1, 1, 2, 0);
      Path2D evenOdd = new Path2D.Double(Path2D.WIND_EVEN_ODD);
      evenOdd.moveTo(0, 0);
      Path2D endless = new Path2D.Double();
      endless.moveTo(0, 0);
      endless.lineTo(Double.NaN, 1);

      for(Path2D path : List.of(quadratic, evenOdd, endless)) {
         assertThrows(IllegalArgumentException.class, () -> ResolvedShape.of(path, INK));
      }
   }

   @Test
   void aShapeWithoutAColourIsRefused() {
      assertThrows(NullPointerException.class,
                   () -> ResolvedShape.of(new Rectangle(1, 1), null));
   }

   @Test
   void aShapeDoesNotFollowItsSource() {
      Path2D path = new Path2D.Double();
      path.moveTo(0, 0);
      path.lineTo(5, 5);
      ResolvedShape shape = new ResolvedShape(path, INK);
      path.lineTo(9, 9);
      assertEquals("M0 0L5 5", shape.getPath());
   }

   @Test
   void anIconAndATrendWriteTheirShapes() {
      ResolvedShape shape = ResolvedShape.of(new Rectangle(4, 5), INK);
      ResolvedRun icon = ResolvedRun.icon(F12, INK, 27, 4, 26, List.of(shape, shape));
      ResolvedRun trend = ResolvedRun.trend(F12, INK, 3, 2, 96, 32, List.of(shape));

      for(ResolvedRun run : List.of(icon, trend)) {
         JsonNode json = server.valueToTree(run);
         assertEquals(Set.of("text", "x", "top", "width", "height", "ascent", "cssFont", "color",
                             "kind", "shapes"), fields(json));
         assertEquals(run.getShapes().size(), json.get("shapes").size());
         assertEquals(Set.of("path", "color"), fields(json.get("shapes").get(0)));
         assertEquals("#0490ff", json.get("color").asText());
         assertEquals("", json.get("text").asText());
      }

      assertEquals("icon", icon.getKind());
      assertEquals(List.of(27, 4, 26, 26),
                   List.of(icon.getX(), icon.getTop(), icon.getWidth(), icon.getHeight()));
      assertEquals("trend", trend.getKind());
      assertEquals(List.of(3, 2, 96, 32),
                   List.of(trend.getX(), trend.getTop(), trend.getWidth(), trend.getHeight()));
   }

   @Test
   void otherRunsHaveNoShapes() {
      for(ResolvedRun run : List.of(
         new ResolvedRun("A", F12, Color.BLACK, 0, 0, 5, 14, 10),
         ResolvedRun.symbol(SymbolShape.UP, F12, Color.BLACK, 13, 2, 8),
         ResolvedRun.info(SymbolShape.INFO, F12, Color.BLACK, 5, 2, 8, "About it", "Revenue"),
         ResolvedRun.badge("OK", F12, Color.BLACK, 18, 0, 22, 20, 10,
                           new ResolvedBadge(new Color(0xe0f5f3), 10, 6, 3, 14, null)),
         ResolvedRun.key(F12, Color.BLACK, 4, 0, 60, 14, 10, List.of(), null, 0),
         ResolvedRun.progress(F12, INK, 0, 0, 96, 8, Color.GRAY, 10)))
      {
         assertNull(run.getShapes());
         assertFalse(server.valueToTree(run).has("shapes"), String.valueOf(run.getKind()));
      }
   }

   @Test
   void aShapedRunSurvivesSerialization() throws Exception {
      ResolvedRun run = ResolvedRun.icon(F12, INK, 1, 2, 26, IconGlyph.of(
         IconShape.MAIL, 16, true, INK, false).shapes(INK));
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(run);
      }

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         JsonNode copy = server.valueToTree(in.readObject());
         assertEquals(server.<JsonNode>valueToTree(run), copy);
      }
   }

   private static Color alpha(int alpha) {
      return new Color(INK.getRed(), INK.getGreen(), INK.getBlue(), alpha);
   }

   private static Set<String> fields(JsonNode node) {
      Set<String> names = new HashSet<>();
      node.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
