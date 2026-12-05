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
package inetsoft.graph.coord;

import com.inetsoft.build.tern.*;
import inetsoft.graph.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DataSetIndex;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.*;
import inetsoft.graph.internal.*;
import inetsoft.graph.internal.text.PolarLayoutManager;
import inetsoft.graph.internal.text.TextLayoutManager;
import inetsoft.graph.scale.*;
import inetsoft.graph.visual.VOText;
import inetsoft.sree.SreeEnv;

import java.awt.*;
import java.awt.geom.*;
import java.util.List;
import java.util.*;

/**
 * A polar coordinate transforms the visual objects and their shapes in a
 * circular arrangement around the center of the coordinate.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
@TernClass(url = "#cshid=PolarCoord")
public class PolarCoord extends Coordinate {
   /**
    * This causes the Y position being mapped to the theta (angle).
    */
   @TernField
   public static final int THETA = 1;
   /**
    * This causes the Y position being mapped to the radius.
    */
   @TernField
   public static final int RHO = 2;
   /**
    * This causes the mapped shapes to start from the outer circumference of
    * a circle.
    */
   @TernField
   public static final int PLUS = 4;
   /**
    * This maps X to theta and Y to r.
    */
   @TernField
   public static final int THETA_RHO = THETA | RHO;

   /**
    * Default constructor.
    */
   public PolarCoord() {
   }

   /**
    * Create a polar (circular) coordinate.
    */
   public PolarCoord(Scale yscale) {
      this(null, yscale);
      setType(THETA);
   }

   /**
    * Create a polar (circular) coordinate.
    */
   @TernConstructor
   public PolarCoord(Scale xscale, Scale yscale) {
      this(new RectCoord(xscale, yscale));

      if(xscale != null) {
	 xscale.getAxisSpec().setAxisStyle(AxisSpec.AXIS_NONE);
      }

      if(yscale != null) {
	 yscale.getAxisSpec().setAxisStyle(AxisSpec.AXIS_NONE);
      }
   }

   /**
    * Create a polar coord that applies polar transformation to the embedded
    * coord.
    */
   public PolarCoord(Coordinate coord) {
      setType(THETA_RHO);
      setCoordinate(coord);
   }

   /**
    * Set the coordinate to be transformed by this polar coord.
    */
   @TernMethod
   public void setCoordinate(Coordinate coord) {
      this.coord = coord;

      if(coord instanceof RectCoord) {
         Scale xscale = ((RectCoord) coord).getXScale();
         Scale yscale = ((RectCoord) coord).getYScale();

         // ignore ticks for full circle
         if(xscale != null) {
            xscale.setScaleOption(Scale.ZERO);

            // the angular axis is the rect coord's top x axis (the bottom one is at radius 0
            // and is dropped in createAxis()), so the default single style would leave the
            // polar chart without it. A style set after this call is left as it is.
            AxisSpec xspec = xscale.getAxisSpec();

            if(xspec.getAxisStyle() == AxisSpec.AXIS_SINGLE) {
               xspec.setAxisStyle(AxisSpec.AXIS_DOUBLE);
            }
         }

         if(yscale != null) {
            yscale.setScaleOption(Scale.ZERO);
         }

         if(xscale instanceof CategoricalScale) {
            ((CategoricalScale) xscale).setFill(true);
	    // for pie, we should leave the space on the right
	    // so slices don't overlap each other
            ((CategoricalScale) xscale).setGrid(true);
         }
      }
   }

   /**
    * Get the coordinate to be transformed by this polar coord.
    */
   @TernMethod
   public Coordinate getCoordinate() {
      return coord;
   }

   /**
    * Set the polar transformation type.
    * @param type one of the constants defined in PolarCoord: THETA, THETA_RHO,
    * RHO, PLUS, RHO_PLUS.
    */
   @TernMethod
   public void setType(int type) {
      this.type = type;
   }

   /**
    * Get the polar transformation type.
    */
   @TernMethod
   public int getType() {
      return type;
   }

   /**
    * Rotate the plot counter-clock wise.
    * @param degree angle in degrees.
    */
   @Override
   @TernMethod
   public void rotate(double degree) {
      // rotate in polar should not be concerned with moving the parts outside
      // of the coord. This is taken care of in fit.
      getCoordTransform().rotate(Math.PI * degree / 180);
   }

   /**
    * Transform the coordinate so the plot is flipped vertically.
    * @param vertical true to reflect on vertical axis.
    */
   @Override
   @TernMethod
   public void reflect(boolean vertical) {
      AffineTransform trans;

      // see comments in rotate
      if(vertical) {
         trans = new AffineTransform(1, 0, 0, -1, 0, 0);
      }
      else {
         trans = new AffineTransform(-1, 0, 0, 1, 0, 0);
      }

      getCoordTransform().concatenate(trans);
   }

   /**
    * Transform a shape or point to this coordinate space.
    * @param geom a shape or a point to transform.
    * @return the transformed shape or point.
    */
   @Override
   public Object transformShape(Object geom) {
      if(geom == null) {
         return null;
      }
      else if(geom instanceof Point2D) {
         return transformPoint((Point2D) geom);
      }
      else if(geom instanceof Line2D) {
         return transformLine((Line2D) geom);
      }
      // special treatment for performance (pie)
      else if(geom instanceof Rectangle2D) {
         return transformRectangle((Rectangle2D) geom);
      }

      Shape shape = (Shape) geom;
      float[] moveto = {0, 0};
      AffineTransform trans = coord.getCoordTransform();
      GeneralPath path = new GeneralPath();

      for(PathIterator iter = shape.getPathIterator(trans); !iter.isDone();
          iter.next())
      {
         float[] coords = new float[6];
         int segmentType = iter.currentSegment(coords);
         Point2D pt;
         Point2D pt2;
         Point2D pt3;

         switch(segmentType) {
         case PathIterator.SEG_MOVETO:
            pt = transformPoint0(coords[0], coords[1]);
            path.moveTo((float) pt.getX(), (float) pt.getY());
            moveto = coords;
            break;
         case PathIterator.SEG_LINETO:
            pt = transformPoint0(coords[0], coords[1]);
            path.lineTo((float) pt.getX(), (float) pt.getY());
            break;
         case PathIterator.SEG_QUADTO:
            pt = transformPoint0(coords[0], coords[1]);
            pt2 = transformPoint0(coords[2], coords[3]);
            path.quadTo((float) pt.getX(), (float) pt.getY(),
                        (float) pt2.getX(), (float) pt2.getY());
            break;
         case PathIterator.SEG_CUBICTO:
            pt = transformPoint0(coords[0], coords[1]);
            pt2 = transformPoint0(coords[2], coords[3]);
            pt3 = transformPoint0(coords[4], coords[5]);
            path.curveTo((float) pt.getX(), (float) pt.getY(),
                         (float) pt2.getX(), (float) pt2.getY(),
                         (float) pt3.getX(), (float) pt3.getY());
            break;
         case PathIterator.SEG_CLOSE:
            path.moveTo(moveto[0], moveto[1]);
            break;
         }
      }

      return path;
   }

   /**
    * Transform a line to a curve or another line in the polar space.
    */
   private Shape transformLine(Line2D line) {
      Point2D p1 = coord.getCoordTransform().transform(line.getP1(), null);
      Point2D p2 = coord.getCoordTransform().transform(line.getP2(), null);

      // special case, vertical
      if(p1.getX() == p2.getX()) {
         p1 = transformPoint0(p1.getX(), p1.getY());
         p2 = transformPoint0(p2.getX(), p2.getY());

         return new Line2D.Double(p1, p2);
      }
      // horizontal line into arc (or polygon segment when webGrid is on)
      else if(p1.getY() == p2.getY()) {
         double r = modernWeb ? dataRadius(p1.getY()) : getR(p1.getY());
         double yratio = getRatioY();
         int n = webGrid ? getSidesCount() : 0;
         boolean clockwise = drawsClockwise();

         if(n >= 3) {
            double f1 = p1.getX() / GWIDTH;
            double f2 = p2.getX() / GWIDTH;
            double shift = getStartShift() / (2 * Math.PI);

            // a quarter turn less the shifted fraction is the clockwise angle
            return clockwise
               ? createPolygonRing(r, yratio, 0.25 - (f1 - shift), 0.25 - (f2 - shift))
               : createPolygonRing(r, yratio, f1, f2);
         }

         double start = p1.getX() * 360 / GWIDTH;
         double end = p2.getX() * 360 / GWIDTH;
         double shift = Math.toDegrees(getStartShift());

         return new Arc2D.Double(-r, -r * yratio, 2 * r, 2 * r * yratio,
                                 clockwise ? start - shift - 90 : -start,
                                 clockwise ? end - start : -(end - start), Arc2D.OPEN);
      }

      // convert to a curve
      GeneralPath path = new GeneralPath();

      // break into small edges
      double dist = p2.distance(p1);
      int n = (int) Math.max(dist / 5, 1);
      double xdiff = p2.getX() - p1.getX();
      double ydiff = p2.getY() - p1.getY();

      for(int i = 0; i <= n; i++) {
         Point2D pt = transformPoint0(p1.getX() + xdiff * i / n,
                                      p1.getY() + ydiff * i / n);

         if(i == 0) {
            path.moveTo((float) pt.getX(), (float) pt.getY());
         }
         else {
            path.lineTo((float) pt.getX(), (float) pt.getY());
         }
      }

      return path;
   }

   private double getR(double y) {
      switch(type) {
      case PLUS:
         return ((y / GHEIGHT) * (1 - holeRatio) + holeRatio) * (GHEIGHT / 2);
      case RHO:
      case THETA_RHO:
         // same radius as transformPoint0() so a horizontal line (e.g. a grid line) is
         // transformed into an arc through the points at the same y.
         return y * (Math.min(GWIDTH, GHEIGHT) / 2) / GHEIGHT;
      default:
         return y;
      }
   }

   // the radius a data point at y is drawn at
   private double dataRadius(double y) {
      return type == PLUS ? getR(y) : y * Math.min(GWIDTH, GHEIGHT) / 2 / GHEIGHT;
   }

   /**
    * Transform a rectangle to a pie slice.
    */
   private Shape transformRectangle(Rectangle2D rect) {
      // apply nested coord transform
      Shape path = coord.getCoordTransform().createTransformedShape(rect);
      rect = path.getBounds2D();

      double maxr = Math.min(GWIDTH, GHEIGHT) / 2;
      double yratio = getRatioY();

      switch(type) {
      case THETA: {
         double r = maxr;
         double start = rect.getY() / GHEIGHT * 360;
         double extent = rect.getHeight() / GHEIGHT * 360;
         return createShape(r, 0, start, extent);
      }
      case RHO: {
         double r = (rect.getY() + rect.getHeight()) * maxr / GHEIGHT;
         double r2 = rect.getY() * maxr / GHEIGHT;
         return new Donut(-r, -r * yratio, 2 * r, 2 * r * yratio,
                          2 * r2, 2 * r2 * yratio);
      }
      case PLUS: {
         double r = getR(rect.getY() + rect.getHeight());
         double r2 = getR(rect.getY());
         double start = rect.getX() * 360 / GWIDTH;
         double extent = rect.getWidth() * 360 / GWIDTH;
         return createShape(r, r2, start, extent);
      }
      case THETA_RHO: {
         double r = (rect.getY() + rect.getHeight()) * maxr / GHEIGHT;
         double r2 = rect.getY() * maxr / GHEIGHT;
         double start = rect.getX() * 360 / GWIDTH;
         double extent = rect.getWidth() * 360 / GWIDTH;
         return createShape(r, r2, start, extent);
      }
      default:
         throw new RuntimeException("Unsupported transformation: " + type);
      }
   }

   // create donut or simplified donut
   private Shape createShape(double r, double r2, double start, double extent) {
      double yratio = getRatioY();
      boolean clockwise = drawsClockwise();
      // Arc2D takes y as down, so its angles are the graph angles negated
      double arcStart = clockwise ? start - Math.toDegrees(getStartShift()) - 90 : -start;
      double arcExtent = clockwise ? extent : -extent;

      // donut has small margin of error that can leave a thin border at the edge in
      // some case, avoid this with Arc if donut is not necessary. it's also faster.
      if(r2 == 0) {
         // svg graphics has a bug that doesn't fill arc2d if it's a circle
         if(extent > 359.9) {
            return new Ellipse2D.Double(-r, -r * yratio, 2 * r, 2 * r * yratio);
         }

         return new Arc2D.Double(-r, -r * yratio, 2 * r, 2 * r * yratio, arcStart, arcExtent,
                                 Arc2D.PIE);
      }

      return new Donut(-r, -r * yratio, 2 * r, 2 * r * yratio,
                       2 * r2, 2 * r2 * yratio, arcStart, arcExtent);
   }

   /**
    * Transform a point in regular (rect) coordinate to polar coordinate.
    */
   private Point2D transformPoint(Point2D pt) {
      pt = coord.getCoordTransform().transform(pt, null);
      return transformPoint0(pt.getX(), pt.getY());
   }

   /**
    * Transform a point in regular (rect) coordinate to polar coordinate,
    * without applying coord transformation.
    */
   private Point2D transformPoint0(double x, double y) {
      double maxr = Math.min(GWIDTH, GHEIGHT) / 2;
      double yratio = getRatioY();

      switch(type) {
      case THETA: {
         double r = maxr;
         double theta = drawnTheta(y * Math.PI * 2 / GWIDTH);

         return new Point2D.Double(r * Math.cos(theta),
                                   r * Math.sin(theta) * yratio);
      }
      case RHO: {
         double r = y * maxr / GHEIGHT;
         double theta = drawnTheta(Math.PI * 2);

         return new Point2D.Double(r * Math.cos(theta),
                                   r * Math.sin(theta) * yratio);
      }
      case PLUS: {
         double r = getR(y);
         double theta = drawnTheta(x * Math.PI * 2 / GWIDTH);

         return new Point2D.Double(r * Math.cos(theta),
                                   r * Math.sin(theta) * yratio);
      }
      case THETA_RHO: {
         double r = y * maxr / GHEIGHT;
         double theta = drawnTheta(x * Math.PI * 2 / GWIDTH);

         return new Point2D.Double(r * Math.cos(theta),
                                   r * Math.sin(theta) * yratio);
      }
      default:
         throw new RuntimeException("Unsupported transformation: " + type);
      }
   }

   /**
    * Get the angle a classic angle (counter-clockwise from three o'clock) is drawn at.
    */
   private double drawnTheta(double theta) {
      return PolarUtil.getDrawnAngle(theta, drawsClockwise(), getStartShift());
   }

   // the classic angle drawn at twelve o'clock: half a spoke step on a radar, else zero
   private double getStartShift() {
      if(coord instanceof AbstractParallelCoord) {
         Scale[] scales = ((AbstractParallelCoord) coord).getParallelScales();

         if(scales != null && scales.length > 0) {
            return Math.PI / scales.length;
         }
      }

      return 0;
   }

   // only a radar turns its axes, a pie's axes keep the classic angles
   private boolean drawsAxesClockwise() {
      return drawsClockwise() && coord instanceof AbstractParallelCoord;
   }

   /**
    * Create axis and other guides for the graph.
    */
   @Override
   public void createAxis(VGraph vgraph) {
      int acount = vgraph.getAxisCount();
      AffineTransform ctrans = coord.getCoordTransform();
      List<Axis> vaxes = new ArrayList<>();
      List<Double> thetas = new ArrayList<>();
      List<DefaultAxis> spokes = new ArrayList<>();
      List<Point2D[]> ends = new ArrayList<>(); // each spoke's logic end points
      PolarAxis outer = null;

      // this should be called since the fit won't be called on the base
      // coord. It adds the grid lines and to be transformed in polar.
      coord.createAxis(vgraph);

      // transform axis into the current space
      for(int i = acount; i < vgraph.getAxisCount(); i++) {
         Axis axis = vgraph.getAxis(i);
         AffineTransform trans = axis.getScreenTransform();
         Point2D pos = new Point2D.Double(0, 0);
         Point2D pos2 = new Point2D.Double(pos.getX() + GWIDTH, pos.getY());
         double maxr = Math.min(GWIDTH, GHEIGHT) / 2;

         pos = trans.transform(pos, null);
         pos2 = trans.transform(pos2, null);
         pos = ctrans.transform(pos, null);
         pos2 = ctrans.transform(pos2, null);

         // horizontal axis is changed to PolarAxis
         if(pos.getY() == pos2.getY()) {
            double r = pos.getY() * maxr / GHEIGHT;

            if(r == 0) {
               vgraph.removeAxis(i--);
               continue;
            }

            PolarAxis axis2 = new PolarAxis(axis.getScale(), getVGraph());

            axis2.setTickDown(axis.isTickDown());
            axis2.setZIndex(axis.getZIndex());
            axis2.setWidth(r);
            axis2.setHeight(r);
            axis2.setClockwiseFromTop(drawsAxesClockwise(), getStartShift());

            if(webGrid && getSidesCount() >= 3) {
               axis2.setUsePolygon(true);
            }

            vgraph.setAxis(i, axis2);
            axises.add(axis2);
            outer = axis2;

            // copy grid lines
            while(axis.getGridLineCount() > 0) {
               GridLine line = axis.getGridLine(0);

               axis.removeGridLine(0);
               axis2.addGridLine(line);
            }

            axis2.transformGridLines(this);
            // apply coord transform so axis rotation is correct when
            // calculating size. The screen transform will be reset in fit.
            axis2.getScreenTransform().preConcatenate(getCoordTransform());
         }
         // vertical axis is moved to the center and rotated
         else if(pos.getX() == pos2.getX()) {
            double theta = pos.getX() * Math.PI * 2 / GWIDTH;
            theta = drawsAxesClockwise() ? drawnTheta(theta) : theta;

            thetas.add(theta);
            trans = new GTransform();
            trans.rotate(theta);

            vaxes.add(axis);
            axises.add(axis);
            axis.setScreenTransform(trans);
            axis.transformGridLines(this);

            if(axis instanceof DefaultAxis spoke) {
               spokes.add(spoke);
               ends.add(new Point2D[] { pos, pos2 });
            }
         }
         // diagonal axis not supported yet, need to be transformed into
         // a curve
         else {
            throw new RuntimeException("Unsupported axis transformation: " +
                                       axis);
         }
      }

      // multiple axes pointing to the center (e.g. radar) would have the min
      // tick interwined. Don't think it should ever be necessary.
      if(vaxes.size() > 1 && type != PLUS) {
         for(Axis axis : vaxes) {
            if(axis.getScale() instanceof LinearScale) {
               axis.setMinTickVisible(false);
            }
         }

         if(spokeLabelRule && coord instanceof AbstractParallelCoord) {
            applySpokeLabelModes(vaxes, thetas);
         }
      }

      if(modernWeb && coord instanceof AbstractParallelCoord) {
         createWebLines(vgraph, spokes, ends, outer);
      }
   }

   /**
    * Draw the spoke and outer ring lines as grid lines under the series.
    * @param ends each spoke's logic end points, at its index in spokes.
    */
   private void createWebLines(VGraph vgraph, List<DefaultAxis> spokes, List<Point2D[]> ends,
                               PolarAxis outer)
   {
      weblines.clear();

      for(int i = 0; i < spokes.size(); i++) {
         DefaultAxis spoke = spokes.get(i);
         Point2D p0 = ends.get(i)[0];
         Point2D p1 = ends.get(i)[1];

         if(spoke.isLineVisible() && spoke.getLineColor() != null) {
            addWebLine(vgraph, spoke, new Line2D.Double(transformPoint0(p0.getX(), p0.getY()),
                                                        transformPoint0(p1.getX(), p1.getY())));
         }
      }

      if(outer != null && outer.isLineVisible() && outer.getLineColor() != null) {
         addWebLine(vgraph, outer, createOuterRing());
      }
   }

   // the closed path through the spoke ends, or a circle without polygon sides
   private Shape createOuterRing() {
      double maxr = Math.min(GWIDTH, GHEIGHT) / 2;

      if(!webGrid || getSidesCount() < 3) {
         double yratio = getRatioY();
         return new Ellipse2D.Double(-maxr, -maxr * yratio, 2 * maxr, 2 * maxr * yratio);
      }

      int n = ((AbstractParallelCoord) coord).getParallelScales().length;
      Path2D path = new Path2D.Double();

      for(int i = 0; i < n; i++) {
         // the x of spoke i, as the parallel coord places it
         Point2D pt = transformPoint(new Point2D.Double((i + 0.5) * GWIDTH / n, GHEIGHT));

         if(i == 0) {
            path.moveTo(pt.getX(), pt.getY());
         }
         else {
            path.lineTo(pt.getX(), pt.getY());
         }
      }

      path.closePath();
      return path;
   }

   // a grid line in place of the owner's axis line
   private void addWebLine(VGraph vgraph, Axis owner, Shape shape) {
      GridLine line = new GridLine(shape, owner, GDefaults.GRIDLINE_Z_INDEX, true);

      line.setColor(owner.getLineColor());
      line.setStyle(GraphConstants.THIN_LINE);
      vgraph.addVisual(line);
      weblines.add(line);
      owner.setLineAsGrid(true);
   }

   /**
    * Get the spoke and outer ring lines drawn under the series.
    * @hidden
    */
   public List<GridLine> getWebLines() {
      return Collections.unmodifiableList(weblines);
   }

   /**
    * Show the labels of equal spokes on the spoke nearest twelve o'clock only, and only the
    * outermost label of each spoke when the scales differ.
    * @param thetas each spoke's drawn angle, at its axis's index in vaxes (both lists are
    * appended together).
    */
   private void applySpokeLabelModes(List<Axis> vaxes, List<Double> thetas) {
      List<Integer> shown = new ArrayList<>();

      for(int i = 0; i < vaxes.size(); i++) {
         if(vaxes.get(i) instanceof DefaultAxis && vaxes.get(i).isLabelVisible()) {
            shown.add(i);
         }
      }

      if(shown.isEmpty()) {
         return;
      }

      boolean same = true;
      int first = shown.get(0);

      for(int k = 1; k < shown.size() && same; k++) {
         same = isSameScale(vaxes.get(first), vaxes.get(shown.get(k)));
      }

      int top = -1;
      double best = Double.MAX_VALUE;

      for(int i : shown) {
         double d = Math.abs(thetas.get(i) - Math.PI / 2);
         d = Math.min(d, Math.PI * 2 - d);

         if(d < best - 1e-9) {
            best = d;
            top = i;
         }
      }

      for(int i : shown) {
         ((DefaultAxis) vaxes.get(i)).setLabelMode(
            same ? (i == top ? DefaultAxis.LABELS_ALL : DefaultAxis.LABELS_NONE)
               : DefaultAxis.LABELS_OUTERMOST);
      }
   }

   /**
    * Check if two spokes have the same scale and draw the same label texts.
    */
   static boolean isSameScale(Axis a, Axis b) {
      Scale s1 = a.getScale();
      Scale s2 = b.getScale();

      if(!(s1 instanceof LinearScale) || s1.getClass() != s2.getClass()) {
         return false;
      }

      LinearScale l1 = (LinearScale) s1;
      LinearScale l2 = (LinearScale) s2;

      if(l1.isReversed() != l2.isReversed()) {
         return false;
      }

      if(l1 instanceof LogScale && ((LogScale) l1).getBase() != ((LogScale) l2).getBase() ||
         l1 instanceof PowerScale &&
            ((PowerScale) l1).getExponent() != ((PowerScale) l2).getExponent())
      {
         return false;
      }

      double eps = 1e-9 * Math.max(1, Math.abs(l1.getMax() - l1.getMin()));
      double[] t1 = l1.getTicks();
      double[] t2 = l2.getTicks();

      if(t1 == null || t2 == null || t1.length != t2.length) {
         return false;
      }

      for(int i = 0; i < t1.length; i++) {
         if(Math.abs(t1[i] - t2[i]) > eps) {
            return false;
         }
      }

      VLabel[] v1 = a.getLabels();
      VLabel[] v2 = b.getLabels();

      if(v1 == null || v2 == null || v1.length != v2.length) {
         return false;
      }

      for(int i = 0; i < v1.length; i++) {
         if(!Arrays.equals(v1[i].getDisplayLabel(), v2[i].getDisplayLabel())) {
            return false;
         }
      }

      return true;
   }

   /**
    * Set the screen transformation to fit the graph to the coord bounds.
    */
   @Override
   public void fit(double x, double y, double w, double h) {
      // translates around the transformation so it's not done at an offset.
      // for polar, the rotation should be the center of the area
      double cx = x + w / 2;
      double cy = y + h / 2;
      double md = Math.min(w, h);
      AffineTransform c2 = getScaledCoordTransform(cx, cy, md, md);

      // scale visual point locations to fit the remaining area
      double d = getRadius() * 2;
      double plotd = d;
      VGraph vgraph = getVGraph();

      // reduce pie to fit
      AffineTransform trans = new AffineTransform();

      trans.translate(w / 2 + x, h / 2 + y);
      trans.scale(d / GWIDTH, d / GHEIGHT);
      vgraph.concat(trans, true);

      // check if the element is outside of drawing area, and re-scale if
      // necessary. This must be called after the vgraph.transform() is called
      // so the size report is already transformed.
      // left/right/bottom/top are the amount outside of the drawing area.
      Rectangle2D box = getElementBounds(vgraph, false);

      if(box != null && !box.isEmpty()) {
         double left = getElementMargin(x - box.getX());
         double bottom = getElementMargin(y - box.getY());
         double right = getElementMargin(-(x + w - box.getX() - box.getWidth()));
         double top = getElementMargin(-(y + h - box.getY() - box.getHeight()));

         if(left + right + top + bottom > 0) {
            double maxout = Math.max(left, right);
            double r = plotd / 2;

            maxout = Math.max(maxout, top);
            maxout = Math.max(maxout, bottom);
            plotd = (r / (maxout + r)) * plotd;
            plotd = Math.max(plotd, MIN_RADIUS);
         }
      }

      Shape outerBounds = new Rectangle2D.Double(x, y, w, h);

      // layout polar axis
      for(int i = 0; i < axises.size(); i++) {
         Axis axis = axises.get(i);

         // dont support grid line in 3d pie
         if(coord instanceof Rect25Coord) {
            axis.removeAllGridLines();
         }

         if(axis instanceof PolarAxis) {
            PolarAxis yaxis = (PolarAxis) axis;
            double axisd = plotd;

            yaxis.setWidth(axisd);
            yaxis.setHeight(axisd);
            yaxis.setPlotSize(new DimensionD(w, h));

            AffineTransform ytrans = new AffineTransform();

            ytrans.translate((w - axisd) / 2 + x, (h - axisd) / 2 + y);
            ytrans.preConcatenate(c2);
            yaxis.setScreenTransform(ytrans);

            AffineTransform gridtrans = new AffineTransform();

            gridtrans.translate(w / 2 + x, h / 2 + y);
            gridtrans.scale(plotd / GWIDTH, plotd / GHEIGHT);
            gridtrans.preConcatenate(c2);
            yaxis.setGridLineTransform(gridtrans);

            removeMinGridLine(yaxis);
            removeMaxGridLine(yaxis);
            yaxis.layout(new Rectangle2D.Double(x, y, w, h));

            outerBounds = new Ellipse2D.Double(x + (w - axisd) / 2,
                                               y + (h - axisd) / 2,
                                               axisd, axisd);
         }
      }

      // layout default axis. This must be done after the plotd has been
      // calculated
      for(int i = 0; i < axises.size(); i++) {
         Axis axis = axises.get(i);

         if(!(axis instanceof DefaultAxis)) {
            continue;
         }

         DefaultAxis yaxis = (DefaultAxis) axis;
         AffineTransform gridtrans = new AffineTransform();

         gridtrans.translate(w / 2 + x, h / 2 + y);
         gridtrans.scale(plotd / GWIDTH, plotd / GHEIGHT);
         gridtrans.preConcatenate(c2);
         yaxis.setGridLineTransform(gridtrans);

         if(axis.getZIndex() < 0) {
            continue;
         }

         GTransform atrans = (GTransform) yaxis.getScreenTransform();
         double axislen = plotd / 2;
         AffineTransform trans0 = new AffineTransform();

         if(type == PLUS) {
            trans0.translate(plotd / 6, 0);
         }

         trans0.translate(w / 2 + x, h / 2 + y);
         trans0.scale(plotd / GWIDTH, plotd / GHEIGHT);
         atrans.preConcatenate(trans0);

         double xfactor = GTool.getScaleFactor(atrans, 0);
         axislen = axislen * xfactor;

         if(type == PLUS) {
            axislen = axislen * 2 / 3;
         }

         atrans.preConcatenate(c2);
         yaxis.setLength(axislen);

         layoutGridLines(yaxis);

         yaxis.layout(outerBounds);
         // axis inside the plot area could be completely covered by vo,
         // should make it visible
         // on top on a modern web, whose spoke lines are grid lines
         yaxis.setZIndex(modernWeb ? GDefaults.AXIS_Z_INDEX : GDefaults.VO_Z_INDEX + 1);

         //--bug #10925, set axisSize for radar chart/ filled radar chart axis.
         if(yaxis.getAxisSize() == 0) {
            double axisSize = yaxis.isHorizontal()
               ? yaxis.getPreferredHeight() : yaxis.getPreferredWidth();
            yaxis.setAxisSize(axisSize);
         }
      }

      // if the d is further reduced, scale the graph to the new d
      if(plotd < d) {
         trans = new AffineTransform();

         trans.scale(plotd / d, plotd / d);
         vgraph.concat(trans, true);
      }

      vgraph.concat(c2, false);
      // layout text with full size
      vgraph.setPlotBounds(getBounds(x, y, w, h, c2));
      layoutText(vgraph, true);
      // set plot size to size considering rotation
      vgraph.setPlotBounds(getBounds0(x, y, w, h, c2));

      if(pieRatio > 0) {
         hideTinyText(vgraph);
      }

      // a hidden axis hides its web line
      for(GridLine line : weblines) {
         if(line.getAxis().getZIndex() < 0) {
            line.setZIndex(-1);
         }
      }
   }

   // if fixed pie ratio is set, hide texts that are truncated to only 1 char, which looks
   // bad and is quite meaningless.
   private static void hideTinyText(VGraph vgraph) {
      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         Visualizable vobj = vgraph.getVisual(i);

         if(vobj instanceof VOText) {
            VOText text = (VOText) vobj;
            String[] lines = text.getDisplayLabel();
            String str = text.getText();

            if(lines.length == 1 && lines[0].endsWith("..") &&
               // hide a text if only 1 char shown (e.g. A..) and the orig str is > 4.
               lines[0].length() < 4 && str.length() > 4)
            {
               text.setZIndex(-1);
            }
         }
      }
   }

   // fit grid lines in the polar grid.
   private void layoutGridLines(DefaultAxis yaxis) {
      // the grid line shapes are in the polar coord space, and are scaled to the plot
      // size by the grid line transform (set in fit()). they must not be scaled here too,
      // otherwise the grid lines don't line up with the data and axis ticks. (this also
      // covers the modern web's rings, which the epic previously exempted by modernWeb.)

      // top grid line is at outer edge of polar coord, should be ignored.
      yaxis.removeGridLine(yaxis.getGridLineCount() - 1);
   }

   /**
    * Get the bounds with transformtion.
    */
   private static Rectangle2D getBounds0(double x, double y, double w, double h,
                                         AffineTransform trans)
   {
      // no rotation, just use full size
      if(trans.getShearX() == 0 && trans.getShearY() == 0) {
	 return getBounds(x, y, w, h, trans);
      }

      // we rotate a circle here so the bounds is correct when the rotation is
      // not a multiple of 90
      double d = Math.min(w, h);
      x = x + w / 2 - d / 2;
      y = y + h / 2 - d / 2;
      Shape shape = new Ellipse2D.Double(x, y, d, d);
      shape = trans.createTransformedShape(shape);
      return (new Area(shape)).getBounds2D();
   }

   /**
    * Initialize this coordinate for the specified chart data set.
    */
   @Override
   public void init(DataSet dset) {
      Scale[] scales = getScales();

      for(int i = 0; i < scales.length; i++) {
         if(scales[i] instanceof LinearScale) {
            ((LinearScale) scales[i]).setMax(null);
            ((LinearScale) scales[i]).setMin(null);
         }
      }

      super.init(dset);
   }

   /**
    * Map a tuple (from logic coordinate space) to the chart coordinate space.
    * @param tuple the tuple in logic space (scaled values).
    */
   @Override
   @TernMethod
   public Point2D getPosition(double[] tuple) {
      return coord.getPosition(tuple);
   }

   /**
    * Get the interval size in this coordinate.
    */
   @Override
   @TernMethod
   public double getIntervalSize(double interval) {
      return coord.getIntervalSize(interval);
   }

   /**
    * Get the maximum width of an item in this coordinate without overlapping.
    */
   @Override
   @TernMethod
   public double getMaxWidth() {
      return coord.getMaxWidth();
   }

   /**
    * Get the maximum height of an item in this coordinate without overlapping.
    */
   @Override
   @TernMethod
   public double getMaxHeight() {
      return coord.getMaxHeight();
   }

   /**
    * Get the number of dimensions in this coordinate.
    */
   @Override
   @TernMethod
   public int getDimCount() {
      return coord.getDimCount();
   }

   /**
    * Get the scales used in the coordinate.
    */
   @Override
   @TernMethod
   public Scale[] getScales() {
      return coord.getScales();
   }

   /**
    * Get all axes in this coordinate.
    */
   @Override
   @TernMethod
   public Axis[] getAxes(boolean recursive) {
      return axises.toArray(new Axis[0]);
   }

   /**
    * Create graph geometry (nested chart) for this coordinate.
    * @hidden
    * @param rset the specified root data set.
    * @param ridx the specified index for root data set.
    * @param dset dataset of this graph. This may be a subset if this coordinate
    * is a nested coordinate.
    * @param graph the top-level graph definition.
    * @param ggraph the parent ggraph.
    * @param facet the facet coordinate.
    * @param hint the specified hint.
    */
   @Override
   public void createSubGGraph(DataSet rset, DataSetIndex ridx, DataSet dset,
                               EGraph graph, GGraph ggraph, FacetCoord facet, Map xmap, Map ymap,
                               int hint)
   {
      coord.createSubGGraph(rset, ridx, dset, graph, ggraph, facet, xmap, ymap,
                            hint);
   }

   /**
    * Make a copy of this object.
    */
   @Override
   public Object clone() {
      // should not share scale for pie. Radar is debatable.
      return clone(false);
   }

   /**
    * Make a copy of this object.
    * @param srange true to share range, false otherwise.
    */
   @Override
   public Object clone(boolean srange) {
      PolarCoord obj = (PolarCoord) super.clone();
      obj.coord = (Coordinate) coord.clone(srange);
      obj.axises = new Vector<>();
      obj.weblines = new ArrayList<>();
      return obj;
   }

   /**
    * Get unit minimum width.
    * @hidden
    */
   @Override
   public double getUnitMinWidth() {
      return getUnitPreferredSize(MIN_RADIUS);
   }

   /**
    * Get unit minimum height.
    * @hidden
    */
   @Override
   public double getUnitMinHeight() {
      return getUnitPreferredSize(MIN_RADIUS);
   }

   /**
    * Get unit preferred width.
    * @hidden
    */
   @Override
   public double getUnitPreferredWidth() {
      return getUnitPreferredSize(PREFERRED_RADIUS);
   }

   /**
    * Get unit preferred height.
    * @hidden
    */
   @Override
   public double getUnitPreferredHeight() {
      return getUnitPreferredSize(PREFERRED_RADIUS);
   }

   /**
    * Get the preferred width/height.
    */
   private double getUnitPreferredSize(double prefr) {
      // optimization
      if(Double.isNaN(rx0)) {
         VGraph graph = getVGraph();
         double r1;
         double r2;
         double d1;

         if(isPolarAxisVisible()) {
            r1 = PolarUtil.getLabelPieRadius(500, 500, this);
            r2 = PolarUtil.getLabelPieRadius(1000, 1000, this);
         }
         else if(coord instanceof Rect25Coord) {
            r1 = PolarUtil.getText3DPieRadius(500, 500, graph);
            d1 = PolarUtil.getDefaultRadius(500, 500);

            // optimization, avoid getText3DPieRadius if no text labels
            if(r1 == d1) {
               r2 = PolarUtil.getDefaultRadius(1000, 1000);
            }
            else {
               r2 = PolarUtil.getText3DPieRadius(1000, 1000, graph);
            }
         }
         else {
            r1 = PolarUtil.getTextPieRadius(500, 500, graph);
            d1 = PolarUtil.getDefaultRadius(500, 500);

            // optimization, avoid getTextPieRadius if no text labels
            if(r1 == d1) {
               r2 = PolarUtil.getDefaultRadius(1000, 1000);
            }
            else {
               r2 = PolarUtil.getTextPieRadius(1000, 1000, graph);
            }
         }

         // r is the min of (w / 2 - text_prefw) / cos(angle)
         // it can be rewritten to: w * x - c = r
         // where w is the width, x is a variable, c is a constant, and r is the
         // returned radius
         // so we can solve the equations with two r's, and calculate the w for
         // the prefr:
         // x = (r2 - r1) / (w2 - w1)
         // c = w2 * x - r2
         // w = (r + c) / x
         rx0 = Math.abs(r1 - r2) < 0.00001 ? 1 : (r2 - r1) / (1000 - 500);
         rc0 = 1000 * rx0 - r2;
      }

      double x = rx0;
      double c = rc0;

      return Math.max((prefr + c) / x, prefr * 2);
   }

   /**
    * Get the Y direction ratio.
    */
   private double getRatioY() {
      return (coord instanceof Rect25Coord) ? 0.5 : 1;
   }

   /**
    * Get polar radius.
    */
   @TernMethod
   public double getRadius() {
      if(pradius == null) {
         double radius;
         double w = getCoordBounds().getWidth();
         double h = getCoordBounds().getHeight();
         VGraph graph = GTool.getTopVGraph(this);

         if(pieRatio > 0) {
            radius = Math.min(w, h) * pieRatio / 2;
         }
         else if(isPolarAxisVisible()) {
            radius = PolarUtil.getLabelPieRadius(w, h, this);
         }
         else {
            if(coord instanceof Rect25Coord) {
               radius = PolarUtil.getText3DPieRadius(w, h, graph);
            }
            else {
               radius = PolarUtil.getTextPieRadius(w, h, graph);
            }

            double minRatio = Double.parseDouble(SreeEnv.getProperty("graph.pie.min.ratio", "0.5"));
            double minRadius = Math.min(w, h) * minRatio / 2;

            if(radius < minRadius) {
               radius = minRadius;
               minApplied = true;
            }
         }

         if(pieCapRatio > 0 && pieRatio == 0) {
            radius = Math.min(radius, Math.min(w, h) * pieCapRatio / 2);
         }

         // leave gap so the edge doesn't overlap border
         radius = Math.min(radius - 1, Math.min(w, h) / 2 - 2);
         radius = Math.max(radius, 1);
         pradius = radius;
      }

      return pradius;
   }

   /**
    * Get the center hole size as ratio of coord width/height for PLUS, between 0 and 1.
    */
   @TernMethod(url = "#cshid=PolarCoordGetHoleRatio")
   public double getHoleRatio() {
      return holeRatio;
   }

   /**
    * Set the center hole size as ratio of coord width/height for PLUS, between 0 and 1.
    * Default value is 0.3.
    */
   @TernMethod(url = "#cshid=PolarCoordSetHoleRatio")
   public void setHoleRatio(double holeRatio) {
      this.holeRatio = holeRatio;
   }

   /**
    * Get the pie size as ratio of coord width/height, between >0 and 1.
    */
   @TernMethod
   public double getPieRatio() {
      return pieRatio;
   }

   /**
    * Set the pie size as ratio of coord width/height, between >0 and 1. Default is 0,
    * which is to use the maximum space after reserving space for labels.
    */
   @TernMethod
   public void setPieRatio(double pieRatio) {
      this.pieRatio = pieRatio;
   }

   /**
    * Get the share of the shorter side that an automatic pie may span.
    * @hidden
    */
   public double getPieCapRatio() {
      return pieCapRatio;
   }

   /**
    * Set the share of the shorter side that an automatic pie may span. Default is 0,
    * which is no cap.
    * @hidden
    */
   public void setPieCapRatio(double pieCapRatio) {
      this.pieCapRatio = pieCapRatio;
   }

   /**
    * Set whether the angle runs clockwise from twelve o'clock instead of counter-clockwise
    * from three o'clock. Default is false.
    * @hidden
    */
   public void setClockwiseFromTop(boolean clockwiseFromTop) {
      this.clockwiseFromTop = clockwiseFromTop;
   }

   /**
    * Check whether the angle runs clockwise from twelve o'clock.
    * @hidden
    */
   public boolean isClockwiseFromTop() {
      return clockwiseFromTop;
   }

   /**
    * Check if the angle is drawn clockwise from twelve o'clock, which a rotated or
    * reflected coordinate never is.
    * @hidden
    */
   public boolean drawsClockwise() {
      return clockwiseFromTop && getCoordTransform().isIdentity();
   }

   /**
    * Check if polar axis is visible.
    */
   private boolean isPolarAxisVisible() {
      for(int i = 0 ; i < axises.size(); i++) {
         if(axises.get(i) instanceof PolarAxis) {
            PolarAxis polar = (PolarAxis) axises.get(i);

            if(polar.getScale().getAxisSpec().isLabelVisible()) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Check if pie labels can be moved. This is currently determined by whether a fixed
    * pie ratio is applied. This may change in the future.
    * @hidden
    */
   public boolean isLabelMoveable() {
      return pieRatio > 0 || minApplied;
   }

   @Override
   protected void resolveTextOverlapping() {
      TextLayoutManager layout = new PolarLayoutManager(getVGraph());
      layout.resolve();
   }

   /**
    * Check if the coordinate has the same structure as this.
    */
   @Override
   public boolean equalsContent(Object obj) {
      if(!super.equalsContent(obj)) {
         return false;
      }

      PolarCoord coord = (PolarCoord) obj;
      return type == coord.type && holeRatio == coord.holeRatio &&
             pieRatio == coord.pieRatio && pieCapRatio == coord.pieCapRatio &&
             clockwiseFromTop == coord.clockwiseFromTop &&
             webGrid == coord.webGrid &&
             spokeLabelRule == coord.spokeLabelRule &&
             sidesFromSpokes == coord.sidesFromSpokes &&
             modernWeb == coord.modernWeb;
   }

   /**
    * Set whether the spoke scale labels of a radar are thinned out.
    * @hidden
    */
   public void setSpokeLabelRule(boolean spokeLabelRule) {
      this.spokeLabelRule = spokeLabelRule;
   }

   /**
    * @hidden
    */
   public boolean isSpokeLabelRule() {
      return spokeLabelRule;
   }

   /**
    * Enable polygon (spider-web) grid rings instead of circular arcs.
    * When enabled, concentric grid rings and the polar axis boundary are drawn
    * as N-sided polygons where N equals the number of theta-axis categories.
    */
   @TernMethod
   public void setWebGrid(boolean webGrid) {
      this.webGrid = webGrid;
   }

   @TernMethod
   public boolean isWebGrid() {
      return webGrid;
   }

   /**
    * Set whether the polygon sides of a radar follow its spokes.
    * @hidden
    */
   public void setSidesFromSpokes(boolean sidesFromSpokes) {
      this.sidesFromSpokes = sidesFromSpokes;
   }

   /**
    * @hidden
    */
   public boolean isSidesFromSpokes() {
      return sidesFromSpokes;
   }

   /**
    * Set whether the rings of a radar are placed at their radius.
    * @hidden
    */
   public void setModernWeb(boolean modernWeb) {
      this.modernWeb = modernWeb;
   }

   /**
    * @hidden
    */
   public boolean isModernWeb() {
      return modernWeb;
   }

   private int getSidesCount() {
      if(sidesFromSpokes && coord instanceof AbstractParallelCoord) {
         return ((AbstractParallelCoord) coord).getParallelScales().length;
      }

      if(coord instanceof RectCoord) {
         Scale xscale = ((RectCoord) coord).getXScale();

         if(xscale != null) {
            double[] ticks = xscale.getTicks();

            if(ticks != null) {
               return ticks.length;
            }
         }
      }
      else if(coord != null) {
         int n = coord.getDimCount();

         if(n > 0) {
            return n;
         }
      }

      return 0;
   }

   private static Shape createPolygonRing(double r, double yratio,
                                          double startFrac, double endFrac)
   {
      double startAngle = startFrac * 2 * Math.PI;
      double endAngle = endFrac * 2 * Math.PI;
      return new Line2D.Double(
         r * Math.cos(startAngle), r * yratio * Math.sin(startAngle),
         r * Math.cos(endAngle), r * yratio * Math.sin(endAngle));
   }

   private static final double MIN_RADIUS = 20;
   private static final double PREFERRED_RADIUS = 48;
   private static final long serialVersionUID = 1L;

   private int type = THETA_RHO; // polar transformation type
   private Coordinate coord; // inner coordinate
   private Vector<Axis> axises = new Vector<>(); // all axises in this coord
   private List<GridLine> weblines = new ArrayList<>(); // spokes and outer ring under the series
   private Double pradius = null; // polar radius
   private double holeRatio = 0.3;
   private double pieRatio = 0;
   private double pieCapRatio = 0;
   private boolean clockwiseFromTop = false;
   private boolean webGrid = false;
   private boolean spokeLabelRule = false;
   private boolean sidesFromSpokes = false;
   private boolean modernWeb = false;
   private boolean minApplied;
   private transient double rx0 = Double.NaN; // cached radio ratio x
   private transient double rc0 = Double.NaN; // cached radio ratio c
}
