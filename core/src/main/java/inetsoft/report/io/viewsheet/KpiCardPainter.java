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
package inetsoft.report.io.viewsheet;

import inetsoft.graph.internal.GTool;
import inetsoft.report.*;
import inetsoft.report.io.viewsheet.pdf.PDFTitlePen;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardBox;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.awt.*;
import java.awt.geom.*;
import java.io.Serializable;
import java.util.*;
import java.util.List;

/**
 * Draws the frame of a KPI card: its fill, stripes and border, each as one filled path inside the
 * card's box, so that no format needs a clip or a stroke. It can draw the card's pieces as well.
 */
public class KpiCardPainter implements Painter {
   /**
    * @param box    the geometry and colours of the card.
    * @param format the format of the object, which has the styles and colours of the border.
    */
   public KpiCardPainter(KpiCardBox box, VSCompositeFormat format) {
      this(box.size(), layers(box, format), null, null, null);
   }

   private KpiCardPainter(Dimension size, List<Layer> layers, ResolvedRichTitle title,
                          Rectangle content, String altText)
   {
      this.size = size;
      this.layers = layers;
      this.title = title;
      this.content = content;
      this.altText = altText;
   }

   /**
    * Get a painter that draws the pieces over the same frame.
    * @param title   the pieces, or null for none.
    * @param insets  the space from the card's edges to the pieces.
    * @param altText the sentence a tagged output gives the card as alternative text, or null.
    */
   public KpiCardPainter withTitle(ResolvedRichTitle title, Insets insets, String altText) {
      Rectangle content = title == null ? null : new Rectangle(
         insets.left, insets.top, title.getWidth(),
         Math.min(title.getLaneHeight(), size.height) - insets.top - insets.bottom);
      return new KpiCardPainter(size, layers, title, content, altText);
   }

   @Override
   public void paint(Graphics g, int x, int y, int w, int h) {
      Graphics2D g2 = (Graphics2D) g.create();

      try {
         g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
         g2.translate(x, y);

         for(Layer layer : layers) {
            g2.setColor(layer.color());
            g2.fill(layer.path());
         }
      }
      finally {
         g2.dispose();
      }

      if(title != null && content.width > 0 && content.height > 0) {
         paintTitle(g, x + content.x, y + content.y);
      }
   }

   private void paintTitle(Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D) g.create();

      try {
         g2.clipRect(x, y, content.width, content.height);
         // a PDF needs its text ended before the next shape
         new RichTitlePainter(title, null, g instanceof PDFPrinter ? new PDFTitlePen() : null)
            .paint(g2, x, y, content.width, content.height);
      }
      finally {
         g2.dispose();
      }
   }

   @Override
   public Dimension getPreferredSize() {
      return new Dimension(size);
   }

   @Override
   public boolean isScalable() {
      return true;
   }

   /**
    * @return the card's alternative text, or null.
    */
   public String getAltText() {
      return altText;
   }

   private static List<Layer> layers(KpiCardBox box, VSCompositeFormat format) {
      List<Layer> layers = new ArrayList<>();

      if(box.fill() != null) {
         add(layers, new Area(edge(box, 0)), box.fill());
      }

      if(!box.stripes().isEmpty()) {
         Area stripes = new Area();
         box.stripes().values().forEach(stripe -> stripes.add(new Area(stripe)));
         stripes.intersect(new Area(edge(box, 1)));
         add(layers, stripes, box.stripeColor());
      }

      addBorder(layers, box, format);
      return layers;
   }

   private static void add(List<Layer> layers, Area area, Color color) {
      if(!area.isEmpty() && color.getAlpha() > 0) {
         layers.add(new Layer(toPath(area), color));
      }
   }

   // the sides of one style and colour are one path
   private static void addBorder(List<Layer> layers, KpiCardBox box, VSCompositeFormat format) {
      Insets styles = format.getBorders();

      if(styles == null) {
         return;
      }

      Insets widths = box.border();
      BorderColors colors = format.getBorderColors();
      Map<Line, Area> lines = new LinkedHashMap<>();
      Dimension size = box.size();

      if(widths.top > 0) {
         addSide(lines, styles.top, colors == null ? null : colors.topColor, wedge(
            box, 0, 0, size.width, 0));
      }

      if(widths.left > 0) {
         addSide(lines, styles.left, colors == null ? null : colors.leftColor, wedge(
            box, 0, size.height, 0, 0));
      }

      if(widths.bottom > 0) {
         addSide(lines, styles.bottom, colors == null ? null : colors.bottomColor, wedge(
            box, size.width, size.height, 0, size.height));
      }

      if(widths.right > 0) {
         addSide(lines, styles.right, colors == null ? null : colors.rightColor, wedge(
            box, size.width, 0, size.width, size.height));
      }

      lines.forEach((line, sides) -> {
         Area ink = ink(box, line.style());

         if(lines.size() > 1 || dash(line.style()) != null) {
            ink.intersect(sides);
         }

         add(layers, ink, line.color());
      });
   }

   private static void addSide(Map<Line, Area> lines, int style, Color color, Area wedge) {
      lines.computeIfAbsent(
         new Line(style, color == null ? VSAssemblyInfo.DEFAULT_BORDER_COLOR : color),
         line -> new Area()).add(wedge);
   }

   // the lines of a style on all sides
   private static Area ink(KpiCardBox box, int style) {
      float[] dash = dash(style);

      if(dash != null) {
         return new Area(new BasicStroke(
            GTool.getLineWidth(style), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, dash, 0)
            .createStrokedShape(edge(box, 0.5)));
      }

      Area ink = band(box, 0, 1);

      if(style == StyleConstants.DOUBLE_LINE) {
         ink.subtract(band(box, 1 / 3d, 2 / 3d));
      }

      return ink;
   }

   private static Area band(KpiCardBox box, double from, double to) {
      Area band = new Area(edge(box, from));
      band.subtract(new Area(edge(box, to)));
      return band;
   }

   private static float[] dash(int style) {
      return ((BasicStroke) GTool.getStroke(style)).getDashArray();
   }

   /**
    * The part of the box that belongs to a side, parted at the corners where the borders meet.
    * @param x1 the side's first corner, clockwise.
    * @param x2 the side's second corner.
    */
   private static Area wedge(KpiCardBox box, int x1, int y1, int x2, int y2) {
      Point2D from = meet(box, x1, y1);
      Point2D to = meet(box, x2, y2);
      Path2D wedge = new Path2D.Double();
      wedge.moveTo(x1, y1);
      wedge.lineTo(x2, y2);
      wedge.lineTo(to.getX(), to.getY());
      wedge.lineTo(from.getX(), from.getY());
      wedge.closePath();
      return new Area(wedge);
   }

   // a point on the line that parts the two borders of a corner, past the rounding
   private static Point2D meet(KpiCardBox box, int x, int y) {
      Insets widths = box.border();
      double dx = x == 0 ? widths.left : widths.right;
      double dy = y == 0 ? widths.top : widths.bottom;
      double corner = corner(box);
      double scale = Math.max(1, corner / Math.max(1, Math.min(dx, dy)));

      return new Point2D.Double(x == 0 ? dx * scale : x - dx * scale,
                                y == 0 ? dy * scale : y - dy * scale);
   }

   /**
    * The card's outline moved in by a part of its border: 0 is the outer edge, 1 the edge the
    * stripes end at. Its corners follow the border as in a browser.
    */
   private static Path2D edge(KpiCardBox box, double part) {
      Insets widths = box.border();
      double top = widths.top * part;
      double left = widths.left * part;
      double bottom = widths.bottom * part;
      double right = widths.right * part;
      double corner = corner(box);
      double x1 = left;
      double y1 = top;
      double x2 = Math.max(x1, box.size().width - right);
      double y2 = Math.max(y1, box.size().height - bottom);
      Path2D path = new Path2D.Double();
      path.moveTo(x1 + radius(corner, left, top), y1);
      corner(path, x2, y1, -radius(corner, right, top), 0, 0, radius(corner, top, right));
      corner(path, x2, y2, 0, -radius(corner, bottom, right), -radius(corner, right, bottom), 0);
      corner(path, x1, y2, radius(corner, left, bottom), 0, 0, -radius(corner, bottom, left));
      corner(path, x1, y1, 0, radius(corner, top, left), radius(corner, left, top), 0);
      path.closePath();
      return path;
   }

   private static double corner(KpiCardBox box) {
      return Math.min(box.corner(), Math.min(box.size().width, box.size().height) / 2d);
   }

   // a corner is square where one of its radii is used up
   private static double radius(double corner, double width, double other) {
      return corner <= width || corner <= other ? 0 : corner - width;
   }

   // from the side that ends here to the one that starts here
   private static void corner(Path2D path, double x, double y, double dx1, double dy1,
                              double dx2, double dy2)
   {
      path.lineTo(x + dx1, y + dy1);

      if(dx1 != dx2 || dy1 != dy2) {
         path.curveTo(x + dx1 * (1 - ARC), y + dy1 * (1 - ARC),
                      x + dx2 * (1 - ARC), y + dy2 * (1 - ARC), x + dx2, y + dy2);
      }
   }

   // without the quadratic curves that a PDF distorts
   private static Path2D toPath(Area area) {
      Path2D path = new Path2D.Double();
      double[] c = new double[6];

      for(PathIterator it = area.getPathIterator(null); !it.isDone(); it.next()) {
         switch(it.currentSegment(c)) {
         case PathIterator.SEG_MOVETO -> path.moveTo(c[0], c[1]);
         case PathIterator.SEG_LINETO -> path.lineTo(c[0], c[1]);
         case PathIterator.SEG_QUADTO -> {
            Point2D at = path.getCurrentPoint();
            path.curveTo(at.getX() + (c[0] - at.getX()) * 2 / 3,
                         at.getY() + (c[1] - at.getY()) * 2 / 3,
                         c[2] + (c[0] - c[2]) * 2 / 3, c[3] + (c[1] - c[3]) * 2 / 3, c[2], c[3]);
         }
         case PathIterator.SEG_CUBICTO -> path.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
         default -> path.closePath();
         }
      }

      return path;
   }

   private record Layer(Path2D path, Color color) implements Serializable {
   }

   private record Line(int style, Color color) {
   }

   // the handles of a quarter circle
   private static final double ARC = 4 / 3d * (Math.sqrt(2) - 1);

   private final Dimension size;
   private final List<Layer> layers;
   private final ResolvedRichTitle title;
   private final Rectangle content;
   private final String altText;
}
