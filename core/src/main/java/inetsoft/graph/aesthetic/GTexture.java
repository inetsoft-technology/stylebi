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
package inetsoft.graph.aesthetic;

import com.inetsoft.build.tern.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RectangularShape;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Objects;

/**
 * The GTexture class is the base class for all texture aesthetics.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
@TernClass(url = "#cshid=GTexture")
public class GTexture implements Cloneable, Serializable {
   private static final int GAP0 = 3;
   private static final int GAP1 = 4;
   private static final int GAP2 = 5;
   private static final int WIDTH0 = 1;
   private static final int WIDTH1 = 2;
   private static final double ROTATION0 = Math.PI / 4;
   private static final double ROTATION1 = 3 * Math.PI / 4;
   private static final double ROTATION2 = Math.atan(2d);
   private static final double ROTATION3 = Math.PI - Math.atan(1d / 2d);
   // the white margin, in pixels, between a built-in pattern and the edge of the shape
   private static final double PATTERN_MARGIN = 2;
   // a path of one piece with no more segments than this is a simple shape, such as a bar or slice
   private static final int MAX_SIMPLE_SEGMENTS = 8;
   /**
    * Pattern0.
    */
   @TernField
   public static final GTexture PATTERN_0 =
      new GTexture(GAP0, WIDTH0, ROTATION0, 1);

   /**
    * Pattern1.
    */
   @TernField
   public static final GTexture PATTERN_1 =
      new GTexture(GAP0, WIDTH0, ROTATION0, 2);

   /**
    * Pattern2.
    */
   @TernField
   public static final GTexture PATTERN_2 =
      new GTexture(GAP2, WIDTH0, ROTATION1, 1);

   /**
    * Pattern3.
    */
   @TernField
   public static final GTexture PATTERN_3 =
      new GTexture(GAP0, WIDTH1, ROTATION1, 1);

   /**
    * Pattern4.
    */
   @TernField
   public static final GTexture PATTERN_4 =
      new GTexture(GAP2, WIDTH0, ROTATION2, 1);

   /**
    * Pattern5.
    */
   @TernField
   public static final GTexture PATTERN_5 =
      new GTexture(GAP2, WIDTH1, ROTATION0, 2);

   /**
    * Pattern6.
    */
   @TernField
   public static final GTexture PATTERN_6 =
      new GTexture(GAP0, WIDTH0, ROTATION2, 1);

   /**
    * Pattern7.
    */
   @TernField
   public static final GTexture PATTERN_7 =
      new GTexture(GAP2, WIDTH1, ROTATION1, 1);

   /**
    * Pattern8.
    */
   @TernField
   public static final GTexture PATTERN_8 =
      new GTexture(GAP2, WIDTH0, ROTATION3, 1);

   /**
    * Pattern9.
    */
   @TernField
   public static final GTexture PATTERN_9 =
      new GTexture(GAP0, WIDTH1, ROTATION0, 1);

   /**
    * Pattern10.
    */
   @TernField
   public static final GTexture PATTERN_10 =
      new GTexture(GAP2, WIDTH0, ROTATION0, 1);

   /**
    * Pattern11.
    */
   @TernField
   public static final GTexture PATTERN_11 =
      new GTexture(GAP0, WIDTH1, ROTATION3, 1);

   /**
    * Pattern12.
    */
   @TernField
   public static final GTexture PATTERN_12 =
      new GTexture(GAP0, WIDTH0, ROTATION1, 1);

   /**
    * Pattern13.
    */
   @TernField
   public static final GTexture PATTERN_13 =
      new GTexture(GAP0, WIDTH1, ROTATION0, 2);

   /**
    * Pattern14.
    */
   @TernField
   public static final GTexture PATTERN_14 =
      new GTexture(GAP0, WIDTH1, ROTATION2, 1);

   /**
    * Pattern15.
    */
   @TernField
   public static final GTexture PATTERN_15 =
      new GTexture(GAP2, WIDTH1, ROTATION2, 1);

   /**
    * Pattern16.
    */
   @TernField
   public static final GTexture PATTERN_16 =
      new GTexture(GAP2, WIDTH0, ROTATION0, 2);

   /**
    * Pattern17.
    */
   @TernField
   public static final GTexture PATTERN_17 =
      new GTexture(GAP2, WIDTH1, ROTATION3, 1);

   /**
    * Pattern18.
    */
   @TernField
   public static final GTexture PATTERN_18 =
      new GTexture(GAP0, WIDTH0, ROTATION3, 1);

   /**
    * Pattern19.
    */
   @TernField
   public static final GTexture PATTERN_19 =
      new GTexture(GAP2, WIDTH1, ROTATION0, 1);

   /**
    * The upright patterns drawn for a modern chart, in the same order as PATTERN_0 to PATTERN_19.
    * They are separate instances; the classic PATTERN_n singletons keep their diagonal stripes.
    */
   private static final GTexture[] MODERN_PATTERNS = new GTexture[20];

   private static final GTexture[] LEGACY_PATTERNS = {
      PATTERN_0, PATTERN_1, PATTERN_2, PATTERN_3, PATTERN_4, PATTERN_5, PATTERN_6,
      PATTERN_7, PATTERN_8, PATTERN_9, PATTERN_10, PATTERN_11, PATTERN_12, PATTERN_13,
      PATTERN_14, PATTERN_15, PATTERN_16, PATTERN_17, PATTERN_18, PATTERN_19
   };

   static {
      TexturePattern[] patterns = TexturePattern.values();

      for(int i = 0; i < MODERN_PATTERNS.length; i++) {
         MODERN_PATTERNS[i] = new GTexture(patterns[i]);
      }
   }

   /**
    * The kind of a generated tile: the upright line lattices of a modern chart's left tilt,
    * right tilt and grid frames (Bug #83518). NONE for every other texture.
    */
   public enum Kind {
      NONE, LEFT_TILT, RIGHT_TILT, GRID
   }

   /**
    * Create a solid fill.
    */
   public GTexture() {
   }

   /**
    * Create a generated tile: a lattice of 1 px lines in the current color, with no gap or
    * rotation. The tile has two sizes: the period (px) of its lines on a mark, and the number of
    * lines per direction on a legend swatch.
    * @param kind the kind, not NONE.
    * @param period the line period on a mark.
    * @param lines the lines per direction on a legend swatch.
    */
   static GTexture generated(Kind kind, int period, int lines) {
      GTexture texture = new GTexture();
      texture.kind = kind == Kind.NONE ? null : kind;
      texture.period = period;
      texture.lines = lines;
      return texture;
   }

   /**
    * Get the kind of this texture, NONE unless it is a generated tile.
    */
   public Kind getKind() {
      return kind == null ? Kind.NONE : kind;
   }

   /**
    * Get the line period (px) of a generated tile on a mark, 0 for any other texture.
    */
   public int getPeriod() {
      return period;
   }

   /**
    * Get the number of lines per direction of a generated tile on a legend swatch, 0 for any
    * other texture.
    */
   public int getSwatchLines() {
      return lines;
   }

   /**
    * Create a texture with specified fill pattern.
    * @param gap the line gap.
    * @param width the line stroke.
    * @param rotation the angle to be rotated.
    * @param size the number of the line.
    */
   private GTexture(int gap, int width, double rotation, int size) {
      for(int i = 0; i < size; i++) {
         gaps.add(gap);
         widths.add(width);

         if(i == 1) {
            rotations.add(Math.PI - rotation);
         }
         else {
            rotations.add(rotation);
         }
      }
   }

   /**
    * Create one of the upright built-in patterns of a modern chart.
    */
   private GTexture(TexturePattern pattern) {
      this.pattern = pattern;
   }

   /**
    * Create a texture with specified fill pattern.
    * @param gap gap between lines.
    * @param rotation the angle to be rotated.
    * @param size the number of the line.
    */
   @TernConstructor
   public GTexture(int gap, double rotation, int size) {
      for(int i = 0; i < size; i++) {
         gaps.add(gap);
         widths.add(WIDTH0);

         if(i == 1) {
            rotations.add(Math.PI - rotation);
         }
         else {
            rotations.add(rotation);
         }
      }
   }

   /**
    * Get the line gap.
    */
   @TernMethod
   public int getLineGap() {
      int gap = gaps.isEmpty() ? 0 : gaps.getFirst();

      return Math.max(gap, 1);
   }

   /**
    * Get the line rotation.
    */
   private double getLineRotation(int idx) {
      double v = rotations.get(idx);

      while(v < 0) {
         v += Math.PI * 2;
      }

      return v;
   }

   /**
    * Get the line width.
    */
   @TernMethod
   public int getLineWidth() {
      return widths.isEmpty() ? 0 : widths.getFirst();
   }

   /**
    * Paint the texture.
    * @param clip the shape to paint.
    */
   public void paint(Graphics2D g2, Shape clip) {
      g2 = (Graphics2D) g2.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                          RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
			  RenderingHints.VALUE_STROKE_PURE);

      // before the solid branch below: a generated tile has no line lists, which would fill solid
      if(kind != null) {
         paintGenerated(g2, clip, false);
         g2.dispose();
         return;
      }

      if(pattern != null) {
         paintPattern(g2, clip);
         g2.dispose();
         return;
      }

      double lineW = getLineWidth();
      double gap = getLineGap() + lineW;
      Color saveColor = g2.getColor();

      if(widths.isEmpty() && gaps.isEmpty() && rotations.isEmpty() || gap == 0) {
         g2.fill(clip);
         g2.dispose();
         return;
      }

      g2.setStroke(new BasicStroke(getLineWidth()));
      g2.clip(clip);

      g2.setColor(Color.white);
      g2.fill(clip);
      g2.setColor(saveColor);

      Rectangle2D rect = clip.getBounds2D();
      double x = rect.getX();
      double y = rect.getY();
      double w = rect.getWidth();
      double h = rect.getHeight();

      for(int i = 0; i < rotations.size(); i++) {
         double rotation =  getLineRotation(i);
         boolean ver = rotation != 0 && rotation % (Math.PI / 2) < 0.01;

         if(ver) {
            float[] dashes = { (float) lineW, (float) gap };
            BasicStroke stroke = new BasicStroke(
               (float) h, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, dashes, 0);
            g2.setStroke(stroke);
            g2.draw(new Line2D.Double(x + gap, y + (h / 2), x + w, y + (h / 2)));

            continue;
         }

         double normalRotation = rotation % (2 * Math.PI);

         if(normalRotation < 0) {
            normalRotation += 2 * Math.PI;
         }

         double lw;
         double x1;
         double y1;
         double x2;
         double y2;

         if(normalRotation >= 0 && normalRotation < Math.PI / 2 ||
            normalRotation >= Math.PI && normalRotation < 3 * Math.PI / 2)
         {
            double theta;

            if(normalRotation < Math.PI / 2) {
               theta = normalRotation;
            }
            else {
               theta = normalRotation - Math.PI;
            }

            x1 = x;
            y1 = y + h;

            if(w <= h) {
               double w2 = Math.abs(h / Math.tan(theta));
               lw = 2 * Math.abs(h / Math.sin(theta));
               x2 = x + w2;
               y2 = y;
            }
            else {
               double h2 = Math.abs(Math.tan(theta) * w);
               lw = 2 * Math.abs(w / Math.cos(theta));
               x2 = x + w;
               y2 = y + h - h2;
            }
         }
         else {
            double theta;

            if(normalRotation < Math.PI) {
               theta = normalRotation - Math.PI / 2;
            }
            else {
               theta = normalRotation - 3 * Math.PI / 2;
            }

            x1 = x;
            y1 = y;

            if(w <= h) {
               double w2 = Math.abs(h / Math.tan(theta));
               lw = 2 * Math.abs(h / Math.sin(theta));
               x2 = x + w2;
               y2 = y + h;
            }
            else {
               double h2 = Math.abs(Math.tan(theta) * w);
               lw = 2 * Math.abs(w / Math.cos(theta));
               x2 = x + w;
               y2 = y + h2;
            }
         }

         float[] dashes = { (float) lineW, (float) gap };
         BasicStroke stroke = new BasicStroke(
            (float) lw, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, dashes, 0);
         g2.setStroke(stroke);
         g2.draw(new Line2D.Double(x1, y1, x2, y2));
      }

      g2.dispose();
   }

   /**
    * Paint the texture on a legend swatch. A generated tile draws its swatch form, a few lines
    * per direction spread over the swatch; any other texture paints as in {@link #paint}.
    * @param clip the swatch, a square.
    */
   public void paintSwatch(Graphics2D g2, Shape clip) {
      if(kind == null) {
         paint(g2, clip);
         return;
      }

      g2 = (Graphics2D) g2.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      paintGenerated(g2, clip, true);
      g2.dispose();
   }

   /**
    * Paint a generated tile: a white fill, then 1 px lines in the current color that start at the
    * inner edge of the 1 px outline (the outline is centered on the shape's edge, so the inner
    * edge is half a pixel inside). The lattice is laid out on the bounding box and clipped to the
    * shape. Draw order: lattice, the white band along the outline (as for the built-in
    * patterns), then the forced centre line of a mark too small for two periods, which the band
    * never erases.
    */
   private void paintGenerated(Graphics2D g2, Shape clip, boolean swatch) {
      Color color = g2.getColor();
      g2.clip(clip);
      g2.setColor(Color.white);
      g2.fill(clip);
      g2.setColor(color);

      Rectangle2D rect = clip.getBounds2D();
      // whole inner sizes: the bounding box is rounded to the nearest whole size, the origin
      // stays fractional
      long w = Math.round(rect.getWidth());
      long h = Math.round(rect.getHeight());
      int[] vertical = {};
      int[] horizontal = {};
      boolean forcedV = false;
      boolean forcedH = false;
      boolean ver = kind == Kind.RIGHT_TILT || kind == Kind.GRID;
      boolean hor = kind == Kind.LEFT_TILT || kind == Kind.GRID;

      if(swatch) {
         int size = (int) Math.min(Math.min(w, h), Integer.MAX_VALUE);
         int[] offsets = swatchOffsets(size, lines);
         vertical = ver ? offsets : vertical;
         horizontal = hor ? offsets : horizontal;
      }
      double left = rect.getX() + 0.5;
      // the chart is painted on a graphics flipped in y (GDefaults.FLIPY), where the largest y is
      // the screen top: the screen bottom edge is then the smallest y. d for horizontal lines is
      // counted from the screen bottom, so the lattice of an even inner size sits nearer to it.
      boolean flipped = g2.getTransform().getScaleY() < 0;

      if(!swatch) {
         // only the lines that reach the visible part of the shape (as the built-in tiles do), so
         // a mark far larger than the plot costs no more than the plot; the positions stay
         // anchored to the bounding box
         Rectangle2D vis = g2.getClipBounds() == null ? rect : g2.getClipBounds();

         if(ver) {
            vertical = lineOffsets(w - 1, period, (long) Math.floor(vis.getMinX() - left) - 1,
                                   (long) Math.ceil(vis.getMaxX() - left) + 1);
            forcedV = isForcedLine(w - 1, period);
         }

         if(hor) {
            long lo;
            long hi;

            if(flipped) {
               lo = (long) Math.floor(vis.getMinY() - rect.getY() - 0.5) - 1;
               hi = (long) Math.ceil(vis.getMaxY() - rect.getY() - 0.5) + 1;
            }
            else {
               lo = (long) Math.floor(rect.getMaxY() - 1.5 - vis.getMaxY()) - 1;
               hi = (long) Math.ceil(rect.getMaxY() - 1.5 - vis.getMinY()) + 1;
            }

            horizontal = lineOffsets(h - 1, period, lo, hi);
            forcedH = isForcedLine(h - 1, period);
         }
      }

      if(!forcedV) {
         for(int d : vertical) {
            g2.fill(new Rectangle2D.Double(left + d, rect.getY(), 1, rect.getHeight()));
         }
      }

      if(!forcedH) {
         for(int d : horizontal) {
            g2.fill(new Rectangle2D.Double(rect.getX(), lineY(rect, d, flipped), rect.getWidth(),
                                          1));
         }
      }

      double margin = getBandMargin(clip, rect);

      if(margin > 0) {
         g2.setColor(Color.white);
         g2.setStroke(new BasicStroke((float) (2 * margin)));
         g2.draw(clip);
         g2.setColor(color);
      }

      if(forcedV) {
         for(int d : vertical) {
            g2.fill(new Rectangle2D.Double(left + d, rect.getY(), 1, rect.getHeight()));
         }
      }

      if(forcedH) {
         for(int d : horizontal) {
            g2.fill(new Rectangle2D.Double(rect.getX(), lineY(rect, d, flipped), rect.getWidth(),
                                          1));
         }
      }
   }

   /**
    * Get the top y of the horizontal line at offset d from the screen bottom inner stroke edge.
    */
   private static double lineY(Rectangle2D rect, int d, boolean flipped) {
      return flipped ? rect.getY() + 0.5 + d : rect.getMaxY() - 0.5 - d - 1;
   }

   /**
    * Get the offsets of the lines of a mark along one axis, in whole pixels from the inner edge
    * of the outline at the device left edge (vertical lines) or bottom edge (horizontal lines).
    * The direction of the mark is not used.
    * <ul>
    * <li>n is the space between the inner edges of the outline, W - 1 for a mark of size W.
    * No lines for n &lt;= 2 (the outline only).</li>
    * <li>The centre offset is c = floor((n - 1) / 2). If n &lt; 2p there is exactly one line, at
    * c, even when it is closer than 2 px to the outline.</li>
    * <li>Otherwise the lines are at c + j x p for every whole j in 0..n-1, less every line at
    * less than 2 px from the outline on either side (d &lt; 2 or d &gt; n - 3).</li>
    * </ul>
    * @param n the inner size.
    * @param period the line period, at least 1.
    */
   static int[] lineOffsets(int n, int period) {
      return lineOffsets(n, period, 0, n);
   }

   /**
    * Get the offsets of {@link #lineOffsets(int, int)} that lie in lo..hi. The positions do not
    * depend on the range; the range only bounds the work (and the result) to the visible part of
    * a huge mark.
    */
   static int[] lineOffsets(long n, int period, long lo, long hi) {
      if(n <= 2 || period < 1) {
         return new int[0];
      }

      long c = (n - 1) / 2;

      if(isForcedLine(n, period)) {
         return c >= lo && c <= hi && c <= Integer.MAX_VALUE ? new int[] { (int) c } : new int[0];
      }

      long first = c % period;
      long from = Math.max(lo, 2);
      long to = Math.min(Math.min(hi, n - 3), Integer.MAX_VALUE - period);

      if(to < from) {
         return new int[0];
      }

      // the first d >= from with d = first (mod period)
      long d0 = first + Math.floorDiv(from - first + period - 1, (long) period) * period;

      if(d0 > to) {
         return new int[0];
      }

      int[] offsets = new int[(int) ((to - d0) / period + 1)];

      for(int i = 0; i < offsets.length; i++) {
         offsets[i] = (int) (d0 + (long) i * period);
      }

      return offsets;
   }

   /**
    * Check if the lines of a mark along one axis are the single forced centre line.
    */
   static boolean isForcedLine(long n, int period) {
      return n > 2 && n < 2 * period;
   }

   /**
    * Get the offsets of the lines of a legend swatch along one axis, in whole pixels from the
    * inner edge of the outline at the device left edge or bottom edge: d_i = round(i x S / (k +
    * 1)) - 1 for line i = 1..k, half up. The line count is capped to floor((S - 2) / 2) so a
    * small swatch keeps its lines apart.
    * @param size the swatch side S.
    * @param lines the line count k.
    */
   static int[] swatchOffsets(int size, int lines) {
      int k = Math.min(lines, (size - 2) / 2);

      if(k < 1) {
         return new int[0];
      }

      int[] offsets = new int[k];

      for(int i = 1; i <= k; i++) {
         // floor(i x S / (k + 1) + 1/2) - 1, in integers
         offsets[i - 1] = (2 * i * size + (k + 1)) / (2 * (k + 1)) - 1;
      }

      return offsets;
   }

   /**
    * Get half the width of the white band along the outline of a shape: min(2, 12 % of the
    * smaller side), none (0) when under 0.25 or when stroking the shape would not draw only its
    * outline.
    */
   private static double getBandMargin(Shape clip, Rectangle2D rect) {
      double margin = Math.min(PATTERN_MARGIN, 0.12 * Math.min(rect.getWidth(), rect.getHeight()));
      return margin < 0.25 || !hasSimpleOutline(clip) ? 0 : margin;
   }

   /**
    * Fill the shape with the tiles of the built-in pattern, starting from the bottom-left corner
    * of the shape, less a thin white margin. The margin keeps a bold line or a block of the
    * pattern from running into the border drawn around the shape. It is drawn as a white stroke
    * along the outline, so it works the same for a rectangle, a slice or an area, and costs no
    * more than outlining the shape.
    */
   private void paintPattern(Graphics2D g2, Shape clip) {
      Color color = g2.getColor();
      g2.clip(clip);
      g2.setColor(Color.white);
      g2.fill(clip);
      g2.setColor(color);
      g2.setStroke(TexturePattern.LINE);

      Rectangle2D rect = clip.getBounds2D();
      Rectangle visible = g2.getClipBounds();

      if(visible == null) {
         return;
      }

      // a small shape, such as a legend swatch, gets a smaller margin so it still shows the
      // pattern
      double margin = getBandMargin(clip, rect);

      double tw = pattern.getTileWidth();
      double th = pattern.getTileHeight();
      double left = rect.getX() + margin;
      double bottom = rect.getMaxY() - margin;
      // only the tiles that reach the visible part of the shape
      int c0 = (int) Math.max(0, Math.floor((visible.getMinX() - left) / tw));
      int c1 = (int) Math.ceil((visible.getMaxX() - left) / tw);
      int r0 = (int) Math.max(0, Math.floor((bottom - visible.getMaxY()) / th));
      int r1 = (int) Math.ceil((bottom - visible.getMinY()) / th);

      for(int r = r0; r < r1; r++) {
         double y = bottom - (r + 1) * th;

         for(int c = c0; c < c1; c++) {
            pattern.paintTile(g2, left + c * tw, y);
         }
      }

      if(margin > 0) {
         // the stroke is centered on the outline; the half outside the shape is clipped away
         g2.setColor(Color.white);
         g2.setStroke(new BasicStroke((float) (2 * margin)));
         g2.draw(clip);
      }
   }

   /**
    * Check if stroking the shape draws only its outline. A rectangle, an ellipse, an arc or a
    * small polygon does. A large shape built from many pieces, such as an area chart's fill (one
    * path of appended segments, filled with the non-zero rule), also has the edges between its
    * pieces, which a stroke would draw across the shape.
    */
   private static boolean hasSimpleOutline(Shape shape) {
      if(shape instanceof RectangularShape) {
         return true;
      }

      int moves = 0;
      int segments = 0;

      for(PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
         double[] coords = new double[6];
         int type = it.currentSegment(coords);

         if(type == PathIterator.SEG_MOVETO) {
            moves++;
         }
         else if(type != PathIterator.SEG_CLOSE) {
            segments++;
         }

         if(moves > 1 || segments > MAX_SIMPLE_SEGMENTS) {
            return false;
         }
      }

      return true;
   }

   /**
    * Get the index (0 to 19) of a built-in texture, either the classic PATTERN_n singleton or
    * its modern counterpart, matched by reference.
    * @return the index, or -1 if the texture is not one of the built-in patterns.
    */
   public static int getPatternIndex(GTexture texture) {
      if(texture == null) {
         return -1;
      }

      for(int i = 0; i < LEGACY_PATTERNS.length; i++) {
         if(LEGACY_PATTERNS[i] == texture || MODERN_PATTERNS[i] == texture) {
            return i;
         }
      }

      return -1;
   }

   /**
    * Get the upright counterpart of a classic PATTERN_n singleton. The texture is matched by
    * reference, not equals, so a texture built by a tilt, grid or orientation frame that happens
    * to have the same lines as a built-in one is returned as is.
    * @return the modern pattern, or the texture itself if it is not a classic singleton.
    */
   public static GTexture modernOf(GTexture texture) {
      for(int i = 0; i < LEGACY_PATTERNS.length; i++) {
         if(LEGACY_PATTERNS[i] == texture) {
            return MODERN_PATTERNS[i];
         }
      }

      return texture;
   }

   /**
    * Get the classic PATTERN_n singleton of a texture, matched by reference.
    * @return the classic pattern for a modern one or a classic one, otherwise null.
    */
   public static GTexture legacyOf(GTexture texture) {
      int idx = getPatternIndex(texture);
      return idx < 0 ? null : LEGACY_PATTERNS[idx];
   }

   /**
    * Create a copy of this object.
    * @return a copy of this object.
    */
   @Override
   public Object clone() {
      try {
         return super.clone();
      }
      catch(Exception ex) {
         LOG.error("Failed to clone texture", ex);
      }

      return null;
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof GTexture texture)) {
         return false;
      }

      return pattern == texture.pattern && getKind() == texture.getKind() &&
         period == texture.period && lines == texture.lines && gaps.equals(texture.gaps) &&
         widths.equals(texture.widths) && rotations.equals(texture.rotations);
   }

   @Override
   public int hashCode() {
      return gaps.hashCode() + widths.hashCode() + rotations.hashCode() +
         Objects.hashCode(pattern) + (kind == null ? 0 : kind.ordinal()) + 31 * period + 17 * lines;
   }

   public String toString() {
      if(kind != null) {
         return "GTexture[" + kind + ", period=" + period + ", lines=" + lines + "]";
      }

      return pattern != null ? "GTexture[" + pattern + "]" :
         "GTexture[" + gaps + ", " + widths + ", " + rotations + "]";
   }

   private final java.util.List<Integer> gaps = new ArrayList<>();
   private final java.util.List<Integer> widths = new ArrayList<>();
   private final java.util.List<Double> rotations = new ArrayList<>();
   // the built-in pattern, or null for a solid fill or line texture
   private TexturePattern pattern;
   // the kind of a generated tile of a modern chart, or null; added after the first release, so
   // an older stream reads with no generated tile
   private Kind kind;
   // the line period on a mark and the lines per direction on a swatch of a generated tile
   private int period;
   private int lines;

   @Serial
   private static final long serialVersionUID = 1L;
   private static final Logger LOG = LoggerFactory.getLogger(GTexture.class);
}
