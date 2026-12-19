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
import inetsoft.graph.aesthetic.TextFrame;
import inetsoft.graph.aesthetic.ValueTextFrame;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.Geometry;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.GTool;
import inetsoft.util.graphics.SVGSupport;

import java.awt.*;
import java.awt.geom.*;
import java.util.Map;

/**
 * This class defines visual text.
 *
 * @version 10.0
 * @author InetSoft Technology
 */
public class VOText extends VLabel implements PlotObject {
   /**
    * Constructor.
    * @param label the output string.
    * @param vo the element vo this text is a label of.
    * @param mname measure name.
    */
   public VOText(Object label, ElementVO vo, String mname) {
      this(label, vo, mname, null, -1, null);
   }

   /**
    * Constructor.
    * @param label the output string.
    * @param vo the element vo this text is a label of.
    * @param mname measure name.
    * @param data dataset to be used to evaluate highlight condition.
    * @param row row index of the corresponding data.
    */
   public VOText(Object label, ElementVO vo, String mname,
                 DataSet data, int row, Geometry gobj)
   {
      super(label, getLabelTextSpec(label, ((ElementGeometry) gobj).getElement(), mname));

      if(data != null && row >= 0) {
         String txtcol = null;

         // only use label value if it's a stacked (number). it could also be concated
         // string with both text binding and show values.
         if(label instanceof Number) {
            txtcol = getTextField(mname);
         }

         setTextSpec(getTextSpec().evaluate(data, row, gobj, txtcol, label));
      }

      this.mname0 = this.mname = mname;
      this.vo = vo;

      setMaxSize(new Dimension(150, 150));
      setZIndex(GDefaults.TEXT_Z_INDEX);
      setCollisionModifier(MOVE_FREE);
   }

   private String getTextField(String mname) {
      GraphElement elem = getGraphElement();
      TextFrame frame = elem != null ? elem.getTextFrame() : null;
      String txtcol = null;

      if(frame instanceof ValueTextFrame && valueText) {
         txtcol = ((ValueTextFrame) frame).getValueFrame().getField();
      }
      else if(frame != null) {
         txtcol = frame.getField();
      }

      // if no binding (show value), use measure name.
      return txtcol != null ? txtcol : mname;
   }

   private static TextSpec getLabelTextSpec(Object label, GraphElement elem, String mname) {
      TextSpec spec = elem.getLabelTextSpec(mname);

      if(label == null || !label.getClass().isArray() ||
         !(elem.getTextFrame() instanceof ValueTextFrame))
      {
         return spec;
      }

      ValueTextFrame fmt0 = (ValueTextFrame) elem.getTextFrame();
      spec = fmt0.applyCombinedFormat(spec);
      return spec;
   }

   /**
    * Get the measure/dimension associated with this point (for radar).
    */
   public String getPointMeasureName() {
      return mname0;
   }

   /**
    * Get measure name.
    */
   public String getMeasureName() {
      return mname;
   }

   /**
    * Set measure name.
    */
   public void setMeasureName(String mname) {
      this.mname = mname;
      GraphElement elem = getGraphElement();
      setTextSpec(getLabelTextSpec(getLabel(), elem, mname));
   }

   /**
    * Get the col index.
    */
   public int getColIndex() {
      return cidx;
   }

   /**
    * Set the col index.
    * @param cidx index the specified column index.
    */
   public void setColIndex(int cidx) {
      this.cidx = cidx;
   }

   /**
    * Check if this text should be kept in plot area.
    */
   @Override
   public boolean isInPlot() {
      return getGraphElement().isInPlot();
   }

   /**
    * Get the graph element.
    */
   public GraphElement getGraphElement() {
      return vo != null ? ((ElementGeometry) vo.getGeometry()).getElement() : null;
   }

   /**
    * Get the element vo this label is associated with.
    */
   public ElementVO getElementVO() {
      return vo;
   }

   /**
    * Check if this is a stack label.
    */
   public boolean isStacked() {
      return stacked;
   }

   /**
    * Set if this is a stack label.
    */
   public void setStacked(boolean stacked) {
      this.stacked = stacked;
   }

   /**
    * Get the size that is unscaled by screen transformation.
    * @param pos the position (side) in the shape, e.g. GraphConstants.TOP.
    */
   @Override
   public double getUnscaledSize(int pos, Coordinate coord) {
      if(pos == GraphConstants.TOP) {
         boolean hor = GTool.isHorizontal(coord.getCoordTransform());
         return hor ? getPreferredHeight() : getPreferredWidth();
      }
      else if(pos == GraphConstants.LEFT && getPlacement() == GraphConstants.LEFT) {
         boolean hor = GTool.isHorizontal(coord.getCoordTransform());
         return hor ? getPreferredWidth() : getPreferredHeight();
      }

      return 0;
   }

   @Override
   public boolean isRemovable() {
      GraphElement elem = getGraphElement();
      return !(elem instanceof PointElement && ((PointElement) elem).isWordCloud())
         && super.isRemovable();
   }

   /**
    * Set the bounds to clip text for painting.
    */
   public void setClipBounds(Rectangle2D b) {
      this.clipBounds = b;
   }

   /**
    * Get the bounds to clip text for painting.
    */
   public Rectangle2D getClipBounds() {
      return this.clipBounds;
   }

   @Override
   protected void clipGraphics(Graphics2D g2) {
      super.clipGraphics(g2);

      if(clipBounds != null) {
         g2.clip(clipBounds);
      }
   }

   /**
    * Get the baseline of the text this label paints, the line the client draws a hover
    * underline along. The line follows the painted text: where the paint is clipped by
    * {@link #getClipBounds()}, only the visible part of the line is returned.
    * Call after the bounds of the label are set.
    * @return {startX, startY, endX, endY, lineHeight} in graph coordinates (y up), or null if the
    * baseline of the painted text is not known: the label is drawn in a way it has no straight
    * baseline for (see {@link VLabel#getBaseline(VLabel)}), or nothing of it is painted.
    * @hidden
    */
   public double[] getTextBaseline() {
      double[] box = getBaseline(this);

      if(box == null) {
         return null;
      }

      box = clipBaseline(box, clipBounds);
      return box == null ? null : new double[] { box[0], box[1], box[2], box[3], box[4] };
   }

   /**
    * Cut the baseline of a label to the part of it painted inside a clip rectangle.
    * @param box {startX, startY, endX, endY, lineHeight, descent, ...} of the unclipped label.
    * @param clip the clip rectangle, or null for none.
    * @return the box with the ends moved to the clip, or null if no text is painted inside.
    */
   static double[] clipBaseline(double[] box, Rectangle2D clip) {
      if(clip == null) {
         return box;
      }

      double dx = box[2] - box[0];
      double dy = box[3] - box[1];
      double length = Math.hypot(dx, dy);

      if(length <= 0) {
         return null;
      }

      // the unit vectors along the baseline and up from it
      double ux = dx / length;
      double uy = dy / length;
      double nx = -uy;
      double ny = ux;
      // the line box the glyphs lie in
      double below = box[5];
      double above = box[4] - box[5];
      Path2D.Double path = new Path2D.Double();
      path.moveTo(box[0] - nx * below, box[1] - ny * below);
      path.lineTo(box[2] - nx * below, box[3] - ny * below);
      path.lineTo(box[2] + nx * above, box[3] + ny * above);
      path.lineTo(box[0] + nx * above, box[1] + ny * above);
      path.closePath();

      Area area = new Area(path);
      area.intersect(new Area(clip));

      if(area.isEmpty()) {
         return null;
      }

      // the part of the baseline inside the clip (Liang-Barsky); if the clip only reaches the
      // upper part of the text, the extent of the visible part of the line box along the baseline
      double lo = 0;
      double hi = length;
      double[] p = { -dx, dx, -dy, dy };
      double[] q = { box[0] - clip.getMinX(), clip.getMaxX() - box[0],
                     box[1] - clip.getMinY(), clip.getMaxY() - box[1] };
      double t0 = 0;
      double t1 = 1;
      boolean hit = true;

      for(int i = 0; i < 4 && hit; i++) {
         if(p[i] == 0) {
            hit = q[i] >= 0;
         }
         else {
            double t = q[i] / p[i];

            if(p[i] < 0) {
               t0 = Math.max(t0, t);
            }
            else {
               t1 = Math.min(t1, t);
            }

            hit = t0 <= t1;
         }
      }

      if(hit) {
         lo = t0 * length;
         hi = t1 * length;
      }
      else {
         lo = length;
         hi = 0;
         double[] pt = new double[6];

         for(PathIterator it = area.getPathIterator(null, 0.01); !it.isDone(); it.next()) {
            if(it.currentSegment(pt) != PathIterator.SEG_CLOSE) {
               double t = (pt[0] - box[0]) * ux + (pt[1] - box[1]) * uy;
               lo = Math.min(lo, t);
               hi = Math.max(hi, t);
            }
         }
      }

      lo = Math.max(0, lo);
      hi = Math.min(length, hi);

      // less than a pixel of the text is visible
      if(hi - lo < 1) {
         return null;
      }

      double[] result = box.clone();
      result[0] = box[0] + ux * lo;
      result[1] = box[1] + uy * lo;
      result[2] = box[0] + ux * hi;
      result[3] = box[1] + uy * hi;
      return result;
   }

   /**
    * Get the placement of this label. It would be the actual placement if the element
    * label placement is AUTO.
    */
   public int getPlacement() {
      return placement;
   }

   /**
    * Set the placement of this label. It would be the actual placement if the element
    * label placement is AUTO.
    */
   public void setPlacement(int placement) {
      this.placement = (byte) placement;
   }

   /**
    * Check if this is displaying show-values instead of text binding value.
    */
   public boolean isValueText() {
      return valueText;
   }

   /**
    * Set whether this is displaying show-values instead of text binding value.
    */
   public void setValueText(boolean valueText) {
      this.valueText = valueText;
   }

   /**
    * Return sub-regions if this text is composed of multiple parts. This is used
    * for UI to select and set individual properties.
    */
   public VOText[] getSubTexts() {
      GraphElement elem = getGraphElement();

      if(getLabel() != null && getLabel().getClass().isArray() &&
         elem.getTextFrame() instanceof ValueTextFrame)
      {
         Rectangle2D bounds = getBounds();
         VOText textText = (VOText) clone();
         VOText valueText = (VOText) clone();
         // Sub-texts are split layout artifacts, not independent chart labels — clear the SVG
         // annotation so each clone doesn't emit its own duplicate annotation group when painted.
         textText.svgAnnotationClass = null;
         textText.svgAnnotationAttrs = null;
         valueText.svgAnnotationClass = null;
         valueText.svgAnnotationAttrs = null;
         textText.valueText = false;
         textText.setBounds(bounds.getX(), bounds.getY() + bounds.getHeight() / 2,
                            bounds.getWidth(), bounds.getHeight() / 2);
         valueText.valueText = true;
         valueText.setBounds(bounds.getX(), bounds.getY(),
                            bounds.getWidth(), bounds.getHeight() / 2);
         return new VOText[] { textText, valueText };
      }

      return new VOText[] { this };
   }

   /**
    * Tag this text for SVG annotation grouping when painted in an SVG context.
    * When set, {@link #paint} wraps all drawing in a {@code <g class="cssClass" data-*="...">}
    * annotation group so the injector and JS hover logic can identify this label.
    */
   public void setSvgAnnotation(String cssClass, Map<String, String> attrs) {
      this.svgAnnotationClass = cssClass;
      this.svgAnnotationAttrs = attrs;
   }

   @Override
   public void paint(Graphics2D g) {
      SVGSupport svg = svgAnnotationClass != null && SVGSupport.isSVGContext(g)
         ? SVGSupport.getInstance() : null;
      if(svg != null) {
         svg.beginAnnotationGroup(g, svgAnnotationClass, svgAnnotationAttrs);
      }
      try {
         super.paint(g);
      }
      finally {
         if(svg != null) {
            svg.endAnnotationGroup(g);
         }
      }
   }

   private int cidx;
   private byte placement;
   // measure/dimension name for this point, may be different from the line measure name
   // for radar.
   private String mname0;
   private String mname;
   private ElementVO vo;
   private boolean stacked;
   private boolean valueText;
   private Rectangle2D clipBounds;
   private String svgAnnotationClass;
   private Map<String, String> svgAnnotationAttrs;
}
