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
package inetsoft.graph.guide.axis;

import inetsoft.graph.EGraph;
import inetsoft.graph.VGraph;
import inetsoft.graph.Visualizable;
import inetsoft.graph.coord.AbstractParallelCoord;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.PolarCoord;
import inetsoft.graph.internal.GTool;
import inetsoft.util.graphics.SVGSupport;

import java.awt.*;
import java.awt.geom.*;
import java.util.Map;

/**
 * This is the grid line on a coordinate.
 *
 * @version 10.0
 * @author InetSoft Technology
 */
public class GridLine extends Visualizable {
   /**
    * Constructor.
    * @param shape grid line shape.
    * @param axis axis that grid line belongs to.
    * @param zindex the z index.
    */
   public GridLine(Shape shape, Axis axis, int zindex) {
      this(shape, axis, zindex, false);
   }

   /**
    * Constructor.
    * @param shape grid line shape.
    * @param axis axis that grid line belongs to.
    * @param zindex the z index.
    * @param isGrid true if grid line, otherwise separator line
    */
   public GridLine(Shape shape, Axis axis, int zindex, boolean isGrid) {
      this.shape = shape;
      this.axis = axis;
      this.isGrid = isGrid;
      setZIndex(zindex);

      if(axis != null) {
         color = axis.getScale().getAxisSpec().getGridColor();
         style = axis.getScale().getAxisSpec().getGridStyle();
      }
   }

   /**
    * Paint the visual object on the graphics.
    */
   @Override
   public void paint(Graphics2D g) {
      Shape shp = shape;

      if(axis != null) {
         shp = axis.getGridLineTransform().createTransformedShape(shape);
      }

      Stroke ostroke = g.getStroke();
      Color ocolor = g.getColor();
      Rectangle clip = g.getClipBounds();
      Rectangle2D rect = shp.getBounds2D();

      // GridLine always returns null for bounds since the bounds is not known until paint().
      // we check the bounds here (instead of VGraph) to avoid unnecessary painting.
      // Facet grid lines extend into the axis label area outside the plot clip, so skip the
      // check for them to avoid culling the extended portion before it renders.
      if(!facetGrid && clip != null && !clip.intersects(rect.getMinX() - 1, rect.getMinY() - 1,
                                                        rect.getWidth() + 2, rect.getHeight() + 2))
      {
         return;
      }

      // Facet grid lines must be drawn outside the current plot clip region.
      final Shape savedClip = facetGrid ? g.getClip() : null;

      if(facetGrid) {
         g.setClip(null);
      }

      // @by larryl, in jdk 1.6, a Path2D at the exact same position may be
      // drawn at slightly different offset to a Line2D (AxisLine) at the
      // same position. Change the shape to Line2D to avoid the problem.
      if(rect.getWidth() == 0 || rect.getHeight() == 0) {
         shp = (rect.getWidth() == 0) ?
            new Line2D.Double(rect.getX(), rect.getY(),
                              rect.getX(), rect.getY() + rect.getHeight()) :
            new Line2D.Double(rect.getX(), rect.getY(),
                              rect.getX() + rect.getWidth(), rect.getY());
      }

      // not vertical or horizontal line, anti-alias
      if(rect.getWidth() > 1 && rect.getHeight() > 1 || GTool.isVectorGraphics(g)) {
         g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      }
      else {
         g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
      }

      SVGSupport svg = null;

      // on whole device pixels, so the line doesn't blend over two rows
      if(shp instanceof Line2D && isPixelSnap() && GTool.isVectorGraphics(g)) {
         shp = snapToPixels((Line2D) shp, g.getTransform(), GTool.getLineWidth(style));
         // marked for the browser, which snaps it again to its own device pixels
         svg = SVGSupport.isSVGContext(g) ? SVGSupport.getInstance() : null;
      }

      g.setColor(color);
      g.setStroke(GTool.getStroke(style));

      if(svg != null) {
         svg.beginAnnotationGroup(g, SVGSupport.ANNOTATION_GRID, Map.of());
      }

      try {
         GTool.drawLine(g, shp);
      }
      finally {
         if(svg != null) {
            svg.endAnnotationGroup(g);
         }
      }

      g.setStroke(ostroke);
      g.setColor(ocolor);

      if(facetGrid) {
         g.setClip(savedClip);
      }
   }

   /**
    * Check whether the chart moves its grid lines onto device pixels. Polar and parallel lines
    * join at their spokes, so they keep their positions.
    */
   private boolean isPixelSnap() {
      VGraph vgraph = axis == null ? null : axis.vgraph;
      EGraph egraph = vgraph == null ? null : vgraph.getEGraph();

      if(egraph == null || !egraph.isGridLineSnap()) {
         return false;
      }

      Coordinate coord = vgraph.getCoordinate();
      return !(coord instanceof PolarCoord) && !(coord instanceof AbstractParallelCoord);
   }

   /**
    * Move a horizontal or vertical line so the edges of its stroke fall on device pixel
    * boundaries, e.g. a 1px line onto a pixel centre. Other lines are returned as they are.
    * @param trans the transform from the line's space to the device.
    * @param width the stroke width.
    */
   private static Line2D snapToPixels(Line2D line, AffineTransform trans, double width) {
      Point2D p1 = trans.transform(line.getP1(), null);
      Point2D p2 = trans.transform(line.getP2(), null);
      // a thinner stroke snaps as a 1px one
      double w = Math.max(width, 1) * Math.sqrt(Math.abs(trans.getDeterminant()));
      double dx = Math.abs(p1.getX() - p2.getX());
      double dy = Math.abs(p1.getY() - p2.getY());

      if(dy < SNAP_EPSILON && dx >= SNAP_EPSILON) {
         double y = snapCentre((p1.getY() + p2.getY()) / 2, w);
         p1.setLocation(p1.getX(), y);
         p2.setLocation(p2.getX(), y);
      }
      else if(dx < SNAP_EPSILON && dy >= SNAP_EPSILON) {
         double x = snapCentre((p1.getX() + p2.getX()) / 2, w);
         p1.setLocation(x, p1.getY());
         p2.setLocation(x, p2.getY());
      }
      else {
         return line;
      }

      try {
         return new Line2D.Double(trans.inverseTransform(p1, null),
                                  trans.inverseTransform(p2, null));
      }
      catch(NoninvertibleTransformException ex) {
         return line;
      }
   }

   // the centre that puts both stroke edges on pixel boundaries
   private static double snapCentre(double v, double width) {
      return Math.floor(v - width / 2 + 0.5) + width / 2;
   }

   /**
    * Get the preferred width of this visualizable.
    */
   @Override
   protected double getPreferredWidth0() {
      // egnore this method
      return 0;
   }

   /**
    * Get the preferred height of this visualizable.
    */
   @Override
   protected double getPreferredHeight0() {
      // egnore this method
      return 0;
   }

   /**
    * Get the min width of this visualizable.
    */
   @Override
   protected double getMinWidth0() {
      // egnore this method
      return 0;
   }

   /**
    * Get the min height of this visualizable.
    */
   @Override
   protected double getMinHeight0() {
      // egnore this method
      return 0;
   }

   /**
    * Gets the bounds of this visual in the form of a Rectangle2D object.
    * The bounds specify this visual's width, height, and location relative to
    * the whole graph.
    * @return always return null.
    */
   @Override
   public Rectangle2D getBounds() {
      return null;
   }

   /**
    * Get grid line shape.
    */
   public Shape getShape() {
      return shape;
   }

   /**
    * Set grid line shape.
    */
   public void setShape(Shape shape) {
      this.shape = shape;
   }

   /**
    * Get the axis that contains this axis line.
    */
   public Axis getAxis() {
      return axis;
   }

   /**
    * Set the axis that contains this axis line.
    */
   public void setAxis(Axis axis) {
      this.axis = axis;
   }

   /**
    * Get the line color.
    */
   public Color getColor() {
      return color;
   }

   /**
    * Set the line color.
    */
   public void setColor(Color color) {
      this.color = color;
   }

   /**
    * Get the line style.
    */
   public int getStyle() {
      return style;
   }

   /**
    * Set the line style, e.g. GraphConstants.THIN_LINE.
    */
   public void setStyle(int style) {
      this.style = style;
   }

   /**
    * Check whether this grid line extends into the axis label area (facet grid).
    */
   public boolean isFacetGrid() {
      return facetGrid;
   }

   /**
    * Set whether this grid line extends into the axis label area (facet grid).
    * When true, the line is drawn outside the current plot clip region so the
    * extended portion is not clipped away.
    */
   public void setFacetGrid(boolean facetGrid) {
      this.facetGrid = facetGrid;
   }

   /**
    * Returns the distance from one grid line left top corner to another.
    */
   double distance(GridLine line) {
      Rectangle2D bounds1 = shape.getBounds2D();
      Rectangle2D bounds2 = line.getShape().getBounds2D();
      Point2D pos1 = new Point2D.Double(bounds1.getX(), bounds1.getY());
      Point2D pos2 = new Point2D.Double(bounds2.getX(), bounds2.getY());

      return pos1.distance(pos2);
   }

   private Shape shape;
   private Axis axis;
   private Color color;
   private int style;
   private boolean isGrid;
   private boolean facetGrid;
   private static final double SNAP_EPSILON = 1e-6;
}
