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

import inetsoft.graph.GraphConstants;
import inetsoft.graph.TextSpec;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.element.RelationElement;
import inetsoft.graph.geometry.*;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GTool;
import inetsoft.util.graphics.SVGSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Visualizable object for a relation area.
 *
 * @version 12.3
 * @author InetSoft Technology Corp
 */
public class RelationVO extends ElementVO {
   public RelationVO(Geometry gobj, Coordinate coord) {
      super(gobj);

      RelationGeometry obj = (RelationGeometry) gobj;
      RelationElement elem = (RelationElement) obj.getElement();

      this.shape = obj.getShape();
      // mxCell ids are only unique within a facet panel (each panel builds its own mxGraph),
      // so the panel key is stamped alongside the id for hover matching. Null when not faceted.
      this.panelId = GTool.getFacetPanelId(coord);

      // only add label on 'all'
      if(elem.getHint("overlay") == null) {
         Object label = obj.getText();

         if(label != null) {
            String measure = getMeasureName();
            vtext = new VOText(label, this, measure, coord.getDataSet(), obj.getSubRowIndex(), obj);

            if(isTinted(elem, obj)) {
               if(elem.isLabelInside() && elem.getBoxInk() != null) {
                  TextSpec spec = vtext.getTextSpec().clone();
                  spec.setColor(elem.getBoxInk());
                  vtext.setTextSpec(spec);
               }
            }
            else if(elem.isAutoTextColor() && elem.isLabelInside()) {
               vtext.setAutoBackground(obj.getColor());
               vtext.setContrastInk(elem.isContrastInk());
            }

            // avoid edge line strikes through labels.
            if(!elem.isLabelInside() && vtext.getTextSpec().getBackground() == null) {
               if(elem.getLabelBoxFallback() != null) {
                  // the colour painted behind the plot, opaque, in a copy of the shared spec
                  TextSpec spec = vtext.getTextSpec().clone();
                  spec.setBackground(GTool.getSurfaceColor(coord, elem.getLabelBoxFallback()));
                  vtext.setTextSpec(spec);
               }
               else {
                  vtext.getTextSpec().setBackground(new Color(1, 1, 1, 0.8f));
               }
            }

            vtext.setWrapping(true);
            vtext.setEllipsis(elem.isLabelEllipsis());
            vtext.setCollisionModifier(VLabel.MOVE_FREE);
            vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
            vtext.setAlignmentY(GraphConstants.MIDDLE_ALIGNMENT);
         }

         CurrentTextFrame.setCurrentField(null);
      }
   }

   private boolean isColorBound(RelationElement elem) {
      return elem.getNodeColorFrame() != null &&
         elem.getNodeColorFrame().getVisualField() != null ||
         // brushed, using auto text color
         elem.getHint("overlaid") != null;
   }

   // whether a node box is a tint of its colour rather than a solid fill
   private boolean isTinted(RelationElement elem, RelationGeometry gobj) {
      return elem.getBoxTintAlpha() > 0 && elem.getBoxTintBackdrop() != null &&
         elem.getFillColor() == null &&
         !isHighlighted(elem.getNodeColorFrame(), gobj);
   }

   // whether the node colour comes from a highlight
   private boolean isHighlighted(ColorFrame frame, RelationGeometry gobj) {
      if(frame == null) {
         return false;
      }

      if(frame instanceof CompositeColorFrame) {
         CompositeColorFrame cframe = (CompositeColorFrame) frame;

         for(int i = 0; i < cframe.getFrameCount(); i++) {
            if(isHighlighted((ColorFrame) cframe.getFrame(i), gobj)) {
               return true;
            }
         }

         return false;
      }

      return frame.isHighlightFrame() &&
         frame.getColor(gobj.getVisualModel().getDataSet(), gobj.getVar(),
                        gobj.getSubRowIndex()) != null;
   }

   private static Color blend(Color color, double alpha, Color backdrop) {
      return new Color(
         (int) Math.round(color.getRed() * alpha + backdrop.getRed() * (1 - alpha)),
         (int) Math.round(color.getGreen() * alpha + backdrop.getGreen() * (1 - alpha)),
         (int) Math.round(color.getBlue() * alpha + backdrop.getBlue() * (1 - alpha)));
   }

   /**
    * Paint the visual object on the graphics.
    */
   @Override
   public void paint(Graphics2D g) {
      RelationGeometry gobj = (RelationGeometry) getGeometry();
      RelationElement elem = (RelationElement) gobj.getElement();

      if(this.shape == null) {
         return;
      }

      SVGSupport svg = SVGSupport.isSVGContext(g) ? SVGSupport.getInstance() : null;

      // Pre-compute bounds from the untransformed layout shape so data-y can be stamped
      // on the annotation group regardless of the final rendered node shape (rect, circle, etc.).
      Shape screenShape = getScreenTransform().createTransformedShape(this.shape);
      Rectangle2D b = screenShape.getBounds2D();

      if(svg != null) {
         Map<String, String> nodeAttrs = new LinkedHashMap<>();
         nodeAttrs.put(SVGSupport.ATTR_ROW, String.valueOf(gobj.getRowIndex()));
         nodeAttrs.put(SVGSupport.ATTR_COL, String.valueOf(gobj.getColIndex()));
         nodeAttrs.put(SVGSupport.ATTR_NODE_ID, gobj.getMxCell().getId());

         if(panelId != null) {
            nodeAttrs.put(SVGSupport.ATTR_PANEL, panelId);
         }

         nodeAttrs.put(SVGSupport.ATTR_Y, String.valueOf(b.getCenterY()));
         svg.beginAnnotationGroup(g, SVGSupport.ANNOTATION_RELATION, nodeAttrs);
      }

      try {
         Graphics2D g2 = (Graphics2D) g.create();

         GTool.setRenderingHint(g2, false);

         Shape shape = screenShape;
         Shape custom = resolveNodeShape(b, elem);

         if(custom != null) {
            shape = custom;

            // Custom shapes may be curved; enable anti-aliasing for smooth rendering.
            // The rounded-rectangle fallback (no nodeShape set) keeps the default hint.
            if(elem.getNodeShape() != null) {
               GTool.setRenderingHint(g2, true);
            }
         }

         Color borderColor = elem.getBorderColor();
         GTexture texture = gobj.getTexture(0);
         Color color = gobj.getColor();
         Color fillColor = elem.getFillColor();
         GLine line = gobj.getLine(0);

         boolean tinted = isTinted(elem, gobj);
         Color full = color;
         color = applyAlpha(color);

         g2.setColor(color);

         if(tinted) {
            GTool.setRenderingHint(g2, true);
            g2.setColor(applyAlpha(
               blend(full, elem.getBoxTintAlpha(), elem.getBoxTintBackdrop())));
            g2.fill(shape);
            borderColor = applyAlpha(borderColor != null ? borderColor : full);
            line = null;
         }
         // use node fill color to fill if color is not bound.
         else if(fillColor != null && !isColorBound(elem)) {
            g2.setColor(fillColor);
            g2.fill(shape);
            // use the static color for border.
            borderColor = color;
         }
         else if(texture != null) {
            texture.paint(g2, shape);
         }
         // fill color if color is from binding.
         else {
            g2.fill(shape);
         }

         if(borderColor != null) {
            g2.setColor(borderColor);
            g2.setStroke(line != null ? line.getStroke() : new BasicStroke(1));
            g2.draw(shape);
         }

         g2.dispose();
      }
      finally {
         if(svg != null) {
            svg.endAnnotationGroup(g);
         }
      }
   }

   /**
    * Layout the text labels.
    * @param vgraph the vgraph to hold the text labels.
    */
   @Override
   public void layoutText(VGraph vgraph) {
      if(vtext == null || shape == null) {
         return;
      }

      vgraph.removeVisual(vtext);
      vgraph.addVisual(vtext);

      RelationGeometry gobj = (RelationGeometry) getGeometry();
      Map<String, String> labelAttrs = new LinkedHashMap<>();
      labelAttrs.put(SVGSupport.ATTR_ROW, String.valueOf(gobj.getRowIndex()));
      labelAttrs.put(SVGSupport.ATTR_COL, String.valueOf(gobj.getColIndex()));
      vtext.setSvgAnnotation(SVGSupport.ANNOTATION_RELATION_LABEL, labelAttrs);
      RelationElement elem = (RelationElement) gobj.getElement();

      Rectangle2D box = getScreenTransform().createTransformedShape(shape).getBounds2D();
      // inside labels: confine wrapping to inscribed rect so text stays within curved edges
      Rectangle2D textBox = elem.isLabelInside() ? getInsideTextBox(box, elem) : box;
      double prefw = getVOTextWidth(vtext, vgraph, (ElementGeometry) getGeometry());

      // a label outside the node is cut at the label limit, scaled from 10px text
      if(!elem.isLabelInside() && elem.getLabelLimit() > 0) {
         prefw = Math.min(prefw, elem.getLabelLimit() * vtext.getFont().getSize2D() / 10);
      }

      double prefh = elem.isLabelInside()
         ? vtext.getPreferredHeight(textBox.getWidth(), textBox.getHeight()) : vtext.getPreferredHeight();

      Rectangle2D vbounds = vgraph.getPlotBounds();
      int placement = gobj.getLabelPlacement();
      double tx, ty;
      double midx, midy;
      final int XGAP = 2;
      final int YGAP = 2;

      switch(placement) {
      case GraphConstants.BOTTOM:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY();
         tx = midx - prefw / 2;
         ty = midy - prefh - YGAP;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         break;
      case GraphConstants.LEFT:
         midx = box.getX();
         midy = box.getY() + box.getHeight() / 2;
         tx = midx - prefw - XGAP;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.RIGHT_ALIGNMENT);
         break;
      case GraphConstants.RIGHT:
         midx = box.getX() + box.getWidth();
         midy = box.getY() + box.getHeight() / 2;
         tx = midx + XGAP;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.LEFT_ALIGNMENT);
         break;
      case GraphConstants.TOP:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY() + box.getHeight();
         tx = midx - prefw / 2;
         ty = midy + YGAP;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         break;
      case GraphConstants.CENTER:
      default: // auto
         midx = box.getX() + box.getWidth() / 2;
         tx = midx - Math.min(textBox.getWidth(), prefw) / 2;

         midy = box.getY() + box.getHeight() / 2;
         ty = midy - Math.min(textBox.getHeight(), prefh) / 2;

         vtext.setAlignmentX(GraphConstants.LEFT_ALIGNMENT);
         vtext.setPlacement(placement);
         break;
      }

      vtext.setPosition(new Point2D.Double(Math.max(tx, vbounds.getX()), ty));

      // if wider than area, reduce the width and use ...
      if(prefw > textBox.getWidth() && elem.isLabelInside()) {
         prefw = Math.max(10, textBox.getWidth());
      }

      vtext.setSize(new DimensionD(prefw, prefh));

      Point2D pt = new Point2D.Double(midx, midy);
      Point2D offset = vtext.getRotationOffset(pt, placement);
      vtext.setOffset(offset);
   }

   // Inscribed rect for the painted node shape so wrapping stays inside curved/polygon edges.
   // ellipse: w/sqrt2 x h/sqrt2; polygons: conservative w/2 x h/2 (exact for diamond/triangle).
   static Rectangle2D getInsideTextBox(Rectangle2D box, RelationElement elem) {
      double insetX = 0, insetY = 0;
      double w = box.getWidth(), h = box.getHeight();
      GShape nodeShape = elem.getNodeShape();

      if(nodeShape != null) {
         Shape s = nodeShape.getShape(box.getX(), box.getY(), w, h);

         if(s instanceof Ellipse2D) {
            insetX = w * (1 - 1 / Math.sqrt(2)) / 2;
            insetY = h * (1 - 1 / Math.sqrt(2)) / 2;
         }
         else if(s != null && !(s instanceof Rectangle2D)) {
            // exact for diamond/triangle; over-shrinks open paths (CROSS, STAR) but stays safe
            insetX = w / 4;
            insetY = h / 4;
         }
         // null (NIL) or full-bbox Rectangle2D (SQUARE): no shrinking needed
      }
      else {
         double r = getCornerFraction(elem, w, h);

         if(r > 0) {
            double aRadius = r * Math.min(w, h);
            insetX = insetY = aRadius * (1 - 1 / Math.sqrt(2));
         }
      }

      double tw = Math.max(1, w - 2 * insetX);
      double th = Math.max(1, h - 2 * insetY);
      return new Rectangle2D.Double(box.getX() + (w - tw) / 2,
                                    box.getY() + (h - th) / 2,
                                    tw, th);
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
      if(shape == null) {
         return null;
      }

      return getScreenTransform().createTransformedShape(shape).getBounds2D();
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
    * Returns the rendered node shape (circle, triangle, …) when a custom nodeShape or
    * corner radius is set, so the selection region matches the drawn node (Bug #75650);
    * otherwise the bounding rectangle. GShape.NIL and open/stroked shapes still resolve
    * to the bounding rectangle.
    */
   @Override
   public Shape[] getShapes() {
      if(this.shape == null) {
         return new Shape[0];
      }

      Rectangle2D b = getScreenTransform().createTransformedShape(this.shape).getBounds2D();
      RelationElement elem = (RelationElement) ((RelationGeometry) getGeometry()).getElement();
      Shape custom = resolveNodeShape(b, elem);
      return new Shape[] { custom != null ? custom : b };
   }

   /**
    * Resolve the custom node shape within the given screen-space bounds, or null when the
    * node uses the default bounding rectangle. Mirrors the shape selection in {@link #paint}
    * so the selection region matches what is drawn. GShape.NIL returns null from getShape()
    * and therefore also falls back to the rectangle.
    */
   static Shape resolveNodeShape(Rectangle2D b, RelationElement elem) {
      GShape nodeShape = elem.getNodeShape();

      if(nodeShape != null) {
         return nodeShape.getShape(b.getX(), b.getY(), b.getWidth(), b.getHeight());
      }

      double r = getCornerFraction(elem, b.getWidth(), b.getHeight());

      if(r > 0) {
         double shortDim = Math.min(b.getWidth(), b.getHeight());
         // r is in [0, 0.5]; arc is the corner ellipse diameter
         double arc = r * shortDim * 2;
         return new RoundRectangle2D.Double(b.getX(), b.getY(),
                                            b.getWidth(), b.getHeight(), arc, arc);
      }

      return null;
   }

   /**
    * Get the corner radius fraction this node draws with, after the corner floor.
    */
   public double getEffectiveCornerRadius() {
      RelationElement elem = (RelationElement) ((RelationGeometry) getGeometry()).getElement();
      Rectangle2D b = getBounds();

      return b == null ? elem.getNodeCornerRadius()
         : getCornerFraction(elem, b.getWidth(), b.getHeight());
   }

   // the node corner fraction, floored for a node this size when the element asks for it
   private static double getCornerFraction(RelationElement elem, double w, double h) {
      double r = elem.getNodeCornerRadius();
      return elem.isCornerFloor() ? BarVO.flooredCornerFraction(r, Math.min(w, h)) : r;
   }

   @Override
   public void overlay(VisualObject vo0) {
      ElementVO vo = (ElementVO) vo0;
      RelationGeometry overObj = (RelationGeometry) vo.getGeometry();
      RelationGeometry gobj = (RelationGeometry) getGeometry();
      Rectangle2D over = vo.getShapes()[0].getBounds2D();

      double overH = over.getHeight();
      double overW = over.getWidth();
      double w = overW;
      double h = overH;

      // if a node is not unique, the size may be meaningless so just use the same size
      // as all for simple highlight.
      if(!gobj.isMultiParent()) {
         double mySize = gobj.getSize(0);
         double overSize = overObj.getSize(0);
         // equation:
         // w * h / (overW * overH) = mySize / overSize
         // w / h = overW / overH
         h = overSize != 0 ? Math.sqrt(mySize * overH * overH / overSize) : overH;
         w = overW * h / overH;
      }

      shape = new Rectangle2D.Double(over.getX(), over.getY() + overH - h, w, h);
   }

   @Override
   public RelationVO clone() {
      RelationVO obj = (RelationVO) super.clone();
      obj.vtext = cloneVOText(vtext);
      return obj;
   }

   private Shape shape;
   private VOText vtext;
   private final String panelId;

   private static final Color DEFAULT_LINE_COLOR = new Color(0xafafad);
   private static final Logger LOG = LoggerFactory.getLogger(RelationVO.class);
}
