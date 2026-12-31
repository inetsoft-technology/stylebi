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

import inetsoft.report.composition.execution.RichTitleTestHost;

import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hand-made titles with an icon and a trend, and the check that a writer draws their paths where
 * the resolved title has them.
 */
public final class ShapeFixtures {
   public static final Color INK = new Color(0x12345F);
   public static final Font FONT = new Font("Dialog", Font.PLAIN, 12);
   /**
    * How far an edge may be from its place. Two writers within it are at most 1 px apart.
    */
   public static final double TOLERANCE = 0.5;

   /**
    * Where a writer put ink, in px from the title's top left.
    */
   public interface Ink {
      boolean at(double x, double y);
   }

   private ShapeFixtures() {
   }

   /**
    * @return an icon in a circle, "Revenue" when asked for, and a trend of each type with a gap,
    *         a lone value and an end dot; all shapes in turn, in one line.
    * @param shift how far the last trend is moved to the right, 0 for its place.
    */
   public static ResolvedRichTitle title(boolean text, int shift) {
      List<ResolvedRun> runs = new ArrayList<>();
      runs.add(ResolvedRun.icon(FONT, INK, 0, 3, 26, IconGlyph.of(
         IconShape.INFO_CIRCLE, 16, true, INK, false).shapes(INK)));

      if(text) {
         runs.add(new ResolvedRun("Revenue", FONT, INK, 32, 16, 50, 16, 12));
      }

      runs.add(trend(TrendRun.Type.LINE, 90, 10, 20, null, 0, 40, null, 25, null, 30, 20));
      runs.add(trend(TrendRun.Type.AREA, 200, 10, 20, null, -5, 40));
      runs.add(trend(TrendRun.Type.BARS, 310 + shift, -10, 20, 0, null, 7));
      return title(500, runs.toArray(new ResolvedRun[0]));
   }

   /**
    * @return the title of a host with points, laid out 520 by 60: an icon in a circle, "Revenue"
    *         when asked for, and a trend of each type.
    */
   public static ResolvedRichTitle resolved(boolean text) {
      IconRun icon = new IconRun("i", "mail");
      icon.setCircle(true);
      List<TitleRun> runs = new ArrayList<>(List.of(icon));

      if(text) {
         runs.add(new TextRun("t", "Revenue"));
      }

      for(TrendRun.Type type : TrendRun.Type.values()) {
         TrendRun trend = new TrendRun(type.getName(), type);
         trend.setWidth(100);
         runs.add(trend);
      }

      RichTitleTestHost.CardInfo host = new RichTitleTestHost.CardInfo(
         RichTitleTestHost.title(runs.toArray(new TitleRun[0])));
      host.points = new TrendPoints(Arrays.asList(10d, 20d, null, -5d, null, 30d, 0d, 20d), null);
      host.lightAccent = INK;
      host.setUserTitleHeight(true);
      host.setTitleHeightValue(60);
      ResolvedRichTitle title = host.resolveRichTitle(520, false, true);
      long drawn = title.getCells().get(0).getLines().get(0).getRuns().stream()
         .filter(run -> run.getShapes() != null && !run.getShapes().isEmpty()).count();
      assertEquals(4, drawn, "premise: the icon and the trends are laid out");
      return title;
   }

   /**
    * @return the runs in one line of a cell that doesn't start at the title's corner.
    */
   public static ResolvedRichTitle title(int cellWidth, ResolvedRun... runs) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 10, 5, cellWidth, 45);
      cell.getLines().add(new ResolvedLine(4, 3, 480, 40, 28, List.of(runs)));
      ResolvedRichTitle title = new ResolvedRichTitle(520, new int[] { 520 }, new int[] { 50 },
                                                      List.of(cell));
      title.setOffsetY(2);
      title.setLaneHeight(60);
      return title;
   }

   public static ResolvedRun trend(TrendRun.Type type, int x, Integer... values) {
      TrendPoints points = new TrendPoints(Arrays.stream(values)
         .map(value -> value == null ? null : value.doubleValue()).toList(), null);
      return ResolvedRun.trend(FONT, INK, x, 0, 100, 32, TrendShapes.of(
         new TrendSpec(points, type, true, 100, 100, 32, 1), 100, INK));
   }

   /**
    * @return every shape of the title's runs in drawing order, in px from the title's top left.
    */
   public static List<ResolvedShape> shapes(ResolvedRichTitle title) {
      List<ResolvedShape> shapes = new ArrayList<>();

      for(ResolvedCell cell : title.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               AffineTransform at = AffineTransform.getTranslateInstance(
                  cell.getX() + line.getX() + run.getX(),
                  title.getOffsetY() + cell.getY() + line.getTop() + run.getTop());

               for(ResolvedShape shape : run.getShapes() == null ? List.<ResolvedShape>of() :
                  run.getShapes())
               {
                  shapes.add(ResolvedShape.of(at.createTransformedShape(shape.shape()),
                                              shape.color()));
               }
            }
         }
      }

      return shapes;
   }

   /**
    * Checks what a writer drew against the title's shapes, one by one.
    * @param colors the fill of each drawn shape, its opacity included.
    */
   public static void assertDrawn(ResolvedRichTitle title, List<? extends Shape> drawn,
                                  List<Color> colors)
   {
      List<ResolvedShape> expected = shapes(title);
      assertEquals(expected.size(), drawn.size(), "shapes drawn");
      assertEquals(expected.stream().map(ResolvedShape::color).toList(), colors);

      for(int i = 0; i < drawn.size(); i++) {
         assertInk("shape " + i, expected.get(i).shape(), drawn.get(i)::contains);
      }
   }

   /**
    * Checks the ink at every quarter pixel in and around a shape, but for the points within the
    * tolerance of its edge.
    */
   public static void assertInk(String name, Shape expected, Ink ink) {
      Shape edge = new BasicStroke((float) (2 * TOLERANCE)).createStrokedShape(expected);
      Rectangle2D box = expected.getBounds2D();
      int inside = 0;

      for(double y = box.getMinY() - 4 + 0.125; y < box.getMaxY() + 4; y += 0.25) {
         for(double x = box.getMinX() - 4 + 0.125; x < box.getMaxX() + 4; x += 0.25) {
            if(!edge.contains(x, y)) {
               boolean in = expected.contains(x, y);
               inside += in ? 1 : 0;
               assertEquals(in, ink.at(x, y), name + ": ink at " + x + ", " + y);
            }
         }
      }

      assertTrue(inside > 0, name + ": premise: the shape has an inside");
   }
}
