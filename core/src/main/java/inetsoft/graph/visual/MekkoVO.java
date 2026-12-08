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
package inetsoft.graph.visual;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.GLine;
import inetsoft.graph.aesthetic.GTexture;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.MekkoElement;
import inetsoft.graph.geometry.*;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.GTool;
import inetsoft.util.graphics.SVGSupport;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.Map;

/**
 * Visualizable object for a mekko area.
 *
 * @version 12.3
 * @author InetSoft Technology Corp
 */
public class MekkoVO extends ElementVO {
   public MekkoVO(Geometry gobj, Coordinate coord, double base, double fraction,
                  double groupFraction, double[] tuple)
   {
      super(gobj);
      this.coord = coord;

      MekkoGeometry obj = (MekkoGeometry) gobj;
      MekkoElement elem = (MekkoElement) obj.getElement();

      Point2D loc = coord.getPosition(tuple);
      double w = groupFraction * Coordinate.GWIDTH;
      double h = fraction * Coordinate.GHEIGHT;
      double y = base * Coordinate.GHEIGHT;
      double x = loc.getX();
      this.rect = new Rectangle2D.Double(x, y, w, h);

      // overlaid shape shouldn't draw label
      if(elem.getHint("overlaid") == null) {
         Object label = obj.getText(0);

         if(label != null) {
            vtext = new VOText(label, this, getMeasureName(), coord.getDataSet(),
                               obj.getSubRowIndex(), obj);
            vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
            vtext.setAlignmentY(GraphConstants.MIDDLE_ALIGNMENT);

            if(elem.isAutoTextColor()) {
               vtext.setAutoBackground(obj.getColor(0));
               vtext.setContrastInk(elem.isContrastInk());
            }
         }
      }
   }

   /**
    * Paint the visual object on the graphics.
    */
   @Override
   public void paint(Graphics2D g) {
      MekkoGeometry gobj = (MekkoGeometry) getGeometry();
      GraphElement elem = gobj.getElement();

      Shape shape = getScreenTransform().createTransformedShape(rect);
      Color color = gobj.getColor(0);
      GLine line = gobj.getLine(0);
      Color borderColor = elem.getBorderColor();
      GTexture texture = gobj.getTexture(0);

      SVGSupport svg = SVGSupport.isSVGContext(g) ? SVGSupport.getInstance() : null;

      if(svg != null) {
         svg.beginAnnotationGroup(g, SVGSupport.ANNOTATION_MEKKO, Map.of(
            SVGSupport.ATTR_ROW, String.valueOf(getRowIndex()),
            SVGSupport.ATTR_COL, String.valueOf(getColIndex())
         ));
      }

      try {
         Graphics2D g2 = (Graphics2D) g.create();
         color = applyAlpha(color);
         g2.setColor(color);

         float strokeWidth = line != null && line.getStroke() instanceof BasicStroke
            ? ((BasicStroke) line.getStroke()).getLineWidth() : 1f;
         VGraph vg = coord != null ? coord.getVGraph() : null;
         // the fill and the border line of a cell at the plot boundary, snapped to whole device
         // pixels so the border is one crisp line on the outer edge with no fill outside it
         Rectangle2D[] snapped = snapBoundary(g2, shape.getBounds2D(),
                                              vg == null ? null : vg.getPlotBounds(), strokeWidth);
         Shape fillShape = snapped == null ? shape
            : shape.getBounds2D().createIntersection(snapped[0]);

         if(texture != null) {
            texture.paint(g2, fillShape);
         }
         else {
            g2.fill(fillShape);
         }

         if(isThinSegment()) {
            // a 1px line on a pixel row, so the segment is not eaten by its separators
            Rectangle2D tb = shape.getBounds2D();
            double ly = Math.floor(tb.getCenterY()) + 0.5;
            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g2.draw(new Line2D.Double(tb.getX(), ly, tb.getMaxX(), ly));
            g2.dispose();
            return;
         }

         if(borderColor != null) {
            g2.setColor(borderColor);
         }
         else if(elem instanceof MekkoElement mekko && mekko.getSeparatorFallback() != null) {
            // the colour painted behind the plot
            g2.setColor(GTool.getSurfaceColor(coord, mekko.getSeparatorFallback()));
         }
         else {
            g2.setColor(Color.WHITE);
         }

         if(line != null) {
            g2.setStroke(line.getStroke());
         }

         if(snapped != null) {
            g2.draw(snapped[1]);
            g2.dispose();
            return;
         }

         // Not a plain 1px border on a unit translate/flip (a scaled export, a thicker line):
         // at edges shared with an adjacent cell the neighbour's fill covers the outer half
         // of the stroke, giving a clean single-width seam. At plot-boundary edges nothing
         // covers that bleed, so inset by halfStroke only where the shape touches the plot
         // boundary so the full stroke stays inside the clip area.
         double hs = strokeWidth / 2.0;
         Rectangle2D sb = shape.getBounds2D();
         double bx = sb.getX(), by = sb.getY(), bw = sb.getWidth(), bh = sb.getHeight();

         if(vg != null) {
            Rectangle2D pb = vg.getPlotBounds();
            double eps = 2.0;
            if(Math.abs(sb.getX() - pb.getX()) < eps)        { bx += hs; bw -= hs; }
            if(Math.abs(sb.getMaxX() - pb.getMaxX()) < eps)  { bw -= hs; }
            if(Math.abs(sb.getY() - pb.getY()) < eps)        { by += hs; bh -= hs; }
            // SVG group transform is translate(SVG_TILE_TRANSLATE, T) flipY where
            // T = plotBounds.maxY - SVG_TILE_TRANSLATE (see VGraphPair.getSubGraphic).
            // The visual top boundary maps to SVG y = -SVG_TILE_TRANSLATE (just outside the
            // viewport). Insetting by hs alone leaves ~half the stroke clipped; add the extra
            // SVG_TILE_TRANSLATE so the stroke's inner edge lands exactly at SVG y = 0.
            if(Math.abs(sb.getMaxY() - pb.getMaxY()) < eps)  { bh -= hs + (svg != null ? GDefaults.SVG_TILE_TRANSLATE : 0); }
         }

         if(bw <= 0 || bh <= 0) {
            g2.dispose();
            return;
         }

         g2.draw(new Rectangle2D.Double(bx, by, bw, bh));
         g2.dispose();
      }
      finally {
         if(svg != null) {
            svg.endAnnotationGroup(g);
         }
      }
   }

   /**
    * Snap the fill and the border line of a cell that touches the plot boundary to whole device
    * pixels. The outermost line is one full pixel wide on the boundary and the fill stops at its
    * outer edge, so nothing of the cell shows outside the border. Edges shared with a neighbour
    * keep the cell's own edge, where the neighbour's fill covers the outer half of the stroke.
    * The device transform already includes the half pixel tile translate of the SVG tiles, which
    * a graph space inset cannot account for.
    *
    * @return the fill box and the border line rectangle in the cell's coordinates, or null when
    *         the cell is not at the boundary or the transform/stroke is not a plain 1px one.
    */
   private static Rectangle2D[] snapBoundary(Graphics2D g2, Rectangle2D cell, Rectangle2D plot,
                                             float strokeWidth)
   {
      if(plot == null || Math.abs(strokeWidth - 1) > 1e-6) {
         return null;
      }

      AffineTransform t = g2.getTransform();

      if(t.getShearX() != 0 || t.getShearY() != 0 ||
         Math.abs(Math.abs(t.getScaleX()) - 1) > 1e-6 ||
         Math.abs(Math.abs(t.getScaleY()) - 1) > 1e-6)
      {
         return null;
      }

      AffineTransform inv;

      try {
         inv = t.createInverse();
      }
      catch(NoninvertibleTransformException ex) {
         return null;
      }

      Rectangle2D dev = t.createTransformedShape(cell).getBounds2D();
      Rectangle2D pdev = t.createTransformedShape(plot).getBounds2D();
      double eps = 2.0;
      double tol = 1e-6;
      double l = dev.getMinX(), r = dev.getMaxX(), top = dev.getMinY(), bot = dev.getMaxY();
      boolean onLeft = Math.abs(l - pdev.getMinX()) < eps;
      boolean onRight = Math.abs(r - pdev.getMaxX()) < eps;
      boolean onTop = Math.abs(top - pdev.getMinY()) < eps;
      boolean onBottom = Math.abs(bot - pdev.getMaxY()) < eps;

      if(!onLeft && !onRight && !onTop && !onBottom) {
         return null;
      }

      // the first and last whole pixel inside the plot
      double fl = onLeft ? Math.ceil(pdev.getMinX() - tol) : l;
      double fr = onRight ? Math.floor(pdev.getMaxX() + tol) : r;
      double ft = onTop ? Math.ceil(pdev.getMinY() - tol) : top;
      double fb = onBottom ? Math.floor(pdev.getMaxY() + tol) : bot;

      if(fr <= fl || fb <= ft) {
         return null;
      }

      // the border line is centred half a pixel inside the fill box on the boundary edges
      Rectangle2D fillDev = new Rectangle2D.Double(fl, ft, fr - fl, fb - ft);
      double ll = fl + (onLeft ? 0.5 : 0), lr = fr - (onRight ? 0.5 : 0);
      double lt = ft + (onTop ? 0.5 : 0), lb = fb - (onBottom ? 0.5 : 0);
      Rectangle2D lineDev = new Rectangle2D.Double(ll, lt, lr - ll, lb - lt);

      return new Rectangle2D[] { inv.createTransformedShape(fillDev).getBounds2D(),
                                 inv.createTransformedShape(lineDev).getBounds2D() };
   }

   // check if the segment is under 2px (and over 0) along the value axis and draws as a line
   private boolean isThinSegment() {
      GraphElement elem = ((MekkoGeometry) getGeometry()).getElement();

      if(!(elem instanceof MekkoElement) || !((MekkoElement) elem).isThinSegmentLine()) {
         return false;
      }

      double h = getScreenTransform().createTransformedShape(rect).getBounds2D().getHeight();
      return h > 0 && h < 2;
   }

   /**
    * Layout the text labels.
    * @param vgraph the vgraph to hold the text labels.
    */
   @Override
   public void layoutText(VGraph vgraph) {
      // a thin segment's line paints over its neighbours' separators
      if(((MekkoGeometry) getGeometry()).getElement() instanceof MekkoElement elem &&
         elem.isThinSegmentLine())
      {
         setZIndex(GDefaults.VO_Z_INDEX + (isThinSegment() ? 1 : 0));
      }

      if(vtext == null) {
         return;
      }

      vgraph.removeVisual(vtext);
      vgraph.addVisual(vtext);

      Rectangle2D vbounds = vgraph.getPlotBounds();
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      int placement = gobj.getLabelPlacement();
      double prefw = getVOTextWidth(vtext, vgraph, gobj);
      double prefh = vtext.getPreferredHeight();
      double tx, ty;
      double midx, midy;
      Rectangle2D box = getScreenTransform().createTransformedShape(rect).getBounds2D();
      final int GAP = 2;

      if(prefw * 0.9 > box.getWidth() && prefw * 0.8 < box.getHeight()) {
         double tmp = prefw;
         prefw = prefh;
         prefh = tmp;
         TextSpec spec = vtext.getTextSpec().clone();
         spec.setRotation(90);
         vtext.setTextSpec(spec);
      }
      else if(prefh * 0.8 > box.getHeight()) {
         vtext.setZIndex(-1);
      }

      switch(placement) {
      case GraphConstants.BOTTOM:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY();
         tx = midx - prefw / 2;
         ty = midy + GAP;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         break;
      case GraphConstants.LEFT:
         midx = box.getX();
         midy = box.getY() + box.getHeight() / 2;
         tx = midx + GAP;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.RIGHT_ALIGNMENT);
         break;
      case GraphConstants.RIGHT:
         midx = box.getX() + box.getWidth();
         midy = box.getY() + box.getHeight() / 2;
         tx = midx - prefw - GAP;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.LEFT_ALIGNMENT);
         break;
      case GraphConstants.TOP:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY() + box.getHeight();
         tx = midx - prefw / 2;
         ty = midy - prefh - GAP;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         break;
      case GraphConstants.AUTO:
         placement = GraphConstants.CENTER;
      default: // auto or center
         Point2D cp = new Point2D.Double(box.getCenterX(), box.getCenterY());

         midx = cp.getX();
         midy = cp.getY();
         tx = midx - prefw / 2;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         break;
      }

      vtext.setCollisionModifier(VLabel.MOVE_NONE);
      vtext.setPosition(new Point2D.Double(Math.max(tx, vbounds.getX()), ty));
      vtext.setPlacement(placement);

      if(prefw * 0.8 > box.getWidth() - GAP) {
         vtext.setZIndex(-1);
      }
      // if wider than area, reduce the width and use ...
      else if(prefw > box.getWidth() - GAP) {
         prefw = Math.min(box.getWidth(), Math.max(30, box.getWidth() - GAP));
      }

      vtext.setSize(new DimensionD(prefw, prefh));

      Point2D pt = new Point2D.Double(midx, midy);
      Point2D offset = vtext.getRotationOffset(pt, placement);
      vtext.setOffset(offset);
   }

   @Override
   public void transform(Coordinate coord) {
      // tree map doesn't support polar coord
   }

   /**
    * Get the bounding box of the visual object in the graphics output.
    */
   @Override
   public Rectangle2D getBounds() {
      return getScreenTransform().createTransformedShape(rect).getBounds2D();
   }

   /**
    * Get min width of this vo.
    * @return min width of this vo.
    */
   @Override
   protected double getMinWidth0() {
      return 1;
   }

   /**
    * Get preferred width of this vo.
    * @return preferred width of this vo.
    */
   @Override
   protected double getPreferredWidth0() {
      return getMinWidth0();
   }

   /**
    * Get the visual object's text.
    * @return the VLabel of this visual object.
    */
   @Override
   public VOText[] getVOTexts() {
      return new VOText[] {vtext};
   }

   /**
    * Get linkable shapes.
    */
   @Override
   public Shape[] getShapes() {
      Rectangle2D shape = getScreenTransform().createTransformedShape(rect).getBounds2D();
      return new Shape[] {shape};
   }

   // called if "overlay" is defined
   @Override
   public void overlay(VisualObject vo0) {
      ElementVO vo = (ElementVO) vo0;
      MekkoGeometry overObj = (MekkoGeometry) vo.getGeometry();
      MekkoGeometry gobj = (MekkoGeometry) getGeometry();

      double overSize = overObj.getSize(0);
      // overlay (brushing),  place at the bottom of the underlying shape
      Rectangle2D over = vo.getShapes()[0].getBounds2D();

      double mySize = gobj.getSize(0);
      double overW = over.getWidth();
      double overH = over.getHeight();
      double h = mySize * overH / overSize;
      rect = new Rectangle2D.Double(over.getX(), over.getY(), overW, h);
   }

   @Override
   public MekkoVO clone() {
      MekkoVO obj = (MekkoVO) super.clone();
      obj.vtext = cloneVOText(vtext);
      return obj;
   }

   private Rectangle2D rect;
   private VOText vtext;
   private final Coordinate coord;
}
