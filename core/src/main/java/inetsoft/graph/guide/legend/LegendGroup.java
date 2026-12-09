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
package inetsoft.graph.guide.legend;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.StackedMeasuresFrame;
import inetsoft.graph.aesthetic.VisualFrame;

import java.awt.*;
import java.awt.geom.Dimension2D;
import java.awt.geom.Rectangle2D;
import java.util.HashSet;
import java.util.Set;

/**
 * Visual legends.
 *
 * @version 10.0
 * @author InetSoft Technology
 */
public class LegendGroup extends BoundedContainer {
   /**
    * Constructor.
    * @param frames, array of VisualFrame to create each legend.
    * @param graph the graph corresponding to this legend.
    */
   public LegendGroup(VisualFrame[] frames, EGraph graph) {
      this.layout = graph.getLegendLayout();
      this.modernSpacing = graph.isLegendModernSpacing();
      this.maxRatio = graph.getLegendMaxRatio() > 0 ? graph.getLegendMaxRatio() : 0.5;
      this.alignment = graph.getLegendAlignment();
      Set added = new HashSet();

      for(int i = 0; i < frames.length; i++) {
         for(VisualFrame frame : getLegendFrames(frames[i])) {
            // same frame type (e.g. color) may have different frames and should
            // show each legend. (57333)
            String id = frame.getUniqueId() + ":" + frame.getClass().getName();

            if(!added.contains(id)) {
               addVisual(Legend.createLegend(frame, graph));
               added.add(id);
            }
         }
      }
   }

   /**
    * Get the frames used for creating legend. This expands nested frames inside
    * MultiplexFrame.
    */
   public static VisualFrame[] getLegendFrames(VisualFrame frame) {
      if(frame instanceof StackedMeasuresFrame) {
         return ((StackedMeasuresFrame<?>) frame).getLegendFrames();
      }

      return new VisualFrame[] { frame };
   }

   /**
    * Get min width.
    * @return legends min width.
    */
   @Override
   protected double getMinWidth0() {
      // the legends are laid out in the group size minus the gap
      boolean gapped = modernSpacing &&
         (layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT);
      return minW + (gapped ? getEffectiveGap() : 0);
   }

   /**
    * Get min height.
    * @return legends min height.
    */
   @Override
   protected double getMinHeight0() {
      // the legends are laid out in the group size minus the gap
      boolean gapped = modernSpacing &&
         (layout == GraphConstants.TOP || layout == GraphConstants.BOTTOM);
      return minH + (gapped ? getEffectiveGap() : 0);
   }

   /**
    * Get Preferred width.
    * @return legends preferred width.
    */
   @Override
   protected double getPreferredWidth0() {
      return prefW;
   }

   /**
    * Get preferred height.
    * @return legends preferred height.
    */
   @Override
   protected double getPreferredHeight0() {
      return prefH;
   }

   /**
    * Layout. Set legend size and position.
    */
   public void layout() {
      if(layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT) {
         layoutLR();
      }
      else if(layout == GraphConstants.TOP || layout == GraphConstants.BOTTOM) {
         layoutTB();
      }
   }

   /**
    * Layout function for legend lay on left or right side of chart.
    */
   private void layoutLR() {
      Rectangle2D bounds = getBounds();
      int gap = getEffectiveGap();
      double w = bounds.getWidth() - gap;
      double h = bounds.getHeight();
      double x = bounds.getX();
      double y = bounds.getY() + h;
      double lasth = h;
      double maxh = h;
      int xOffset = layout == GraphConstants.RIGHT ? gap : 0;

      refixRatios(w, h, true);

      for(int i = getVisualCount() - 1; i >= 0; i--) {
         Legend legend = (Legend) getVisual(i);
         double height = h * ratios[i];

         height = Math.min(Math.min(lasth, legend.getPreferredHeight(w, maxh)),
                           height);

         height = legend.getEntireItemHeight(height);

         if(i > 0) {
            lasth = lasth - height;
         }

         y -= height;
         legend.setBounds(x + xOffset, y, w, height);
         legend.layout();
      }

      if(alignment != 0 && alignRange != null) {
         alignColumn();
      }
   }

   /**
    * Move the stacked legends of a left or right group against the align range, the plot's
    * vertical extent: Start (the top of the plot), Center or End (the bottom). The graph's y axis
    * points up, so the top of the plot is its largest y. The stack stays inside the group.
    */
   private void alignColumn() {
      int count = getVisualCount();

      if(count == 0) {
         return;
      }

      double top = Double.MAX_VALUE;
      double bottom = -Double.MAX_VALUE;

      for(int i = 0; i < count; i++) {
         Rectangle2D box = ((Legend) getVisual(i)).getBounds();
         top = Math.min(top, box.getY());
         bottom = Math.max(bottom, box.getMaxY());
      }

      double stackh = bottom - top;
      double y0 = alignRange[0];
      double y1 = alignRange[1];
      double wanted;

      switch(alignment) {
      case GraphConstants.LEFT_ALIGNMENT:
         wanted = y1 - stackh;
         break;
      case GraphConstants.CENTER_ALIGNMENT:
         wanted = y0 + (y1 - y0 - stackh) / 2;
         break;
      case GraphConstants.RIGHT_ALIGNMENT:
         wanted = y0;
         break;
      default:
         return;
      }

      Rectangle2D gb = getBounds();
      wanted = Math.max(gb.getY(), Math.min(wanted, gb.getMaxY() - stackh));
      double dy = wanted - top;

      if(Math.abs(dy) < 0.001) {
         return;
      }

      for(int i = 0; i < count; i++) {
         Legend legend = (Legend) getVisual(i);
         Rectangle2D box = legend.getBounds();
         legend.setBounds(box.getX(), box.getY() + dy, box.getWidth(), box.getHeight());
         legend.layout();
      }
   }

   /**
    * Layout function for legend lay on left or right side of chart.
    * @param width is the legends width.
    * @param height is the legends height.
    * @param pos is the legends position.
    */
   private void layoutTB() {
      Rectangle2D bounds = getBounds();
      int gap = getEffectiveGap();
      double x = bounds.getX();
      double y = bounds.getY();
      double w = bounds.getWidth();
      double h = bounds.getHeight() - gap;
      double totalw = 0;
      int yOffset = layout == GraphConstants.TOP ? gap : 0;

      refixRatios(w, h, false);

      if(alignment != 0 && alignRange != null && layoutAligned(y + yOffset, w, h)) {
         return;
      }

      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         double width = w * ratios[i];

         // if multiple legends, fill the whole width looks better
         if(getVisualCount() == 1) {
            width = Math.min(width, legend.getPreferredWidth(h, w));
         }

         legend.setBounds(x, y + yOffset, width, h);
         x += width;
         totalw += width;
      }

      // center
      double offset = (w - totalw) / 2;

      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);

         if(offset > 0) {
            Rectangle2D box = legend.getBounds();
            legend.setBounds(box.getX() + offset, box.getY(),
                             box.getWidth(), box.getHeight());
         }

         legend.layout();
      }
   }

   /**
    * Place the legends side by side at their content widths against the align range.
    * @return false if they don't fit in the group's width or the alignment is unknown.
    */
   private boolean layoutAligned(double y, double w, double h) {
      double x0 = alignRange[0];
      double x1 = alignRange[1];
      double[] widths = new double[getVisualCount()];
      double totalw = 0;

      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         widths[i] = Math.min(w * ratios[i], legend.getPreferredWidth(h, w));
         totalw += widths[i];
      }

      double gx0 = getBounds().getX();
      double gx1 = gx0 + w;

      if(totalw > w) {
         return false;
      }

      double x;

      switch(alignment) {
      case GraphConstants.LEFT_ALIGNMENT:
         // the plot's left edge, or the group's when the row would run past the group from there
         x = x0 + totalw <= gx1 ? x0 : gx0;
         break;
      case GraphConstants.CENTER_ALIGNMENT:
         // the plot's center, or the group's when the row would run past the group from there,
         // so that the gaps on either side stay equal
         x = x0 + (x1 - x0 - totalw) / 2;

         if(x < gx0 || x + totalw > gx1) {
            x = gx0 + (w - totalw) / 2;
         }

         break;
      case GraphConstants.RIGHT_ALIGNMENT:
         // the plot's right edge, or the group's when the row would run past the group from there
         x = x1 - totalw >= gx0 ? x1 - totalw : gx1 - totalw;
         break;
      default:
         return false;
      }

      // a row wider than the plot stays in the group
      x = Math.max(gx0, Math.min(x, gx1 - totalw));

      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         legend.setBounds(x, y, widths[i], h);
         legend.layout();
         x += widths[i];
      }

      return true;
   }

   /**
    * Refix the ratios, such as when layout is RIGHT or LEFT to avoid some
    * legends too height to display, but some legends are not height enough to
    * display.
    * @param w the really width to display all legends.
    * @param h the really height to display all legends.
    * @param isLR the legend layout, if true, layout is RIGHT or LEFT, else,
    *  layout is TOP or BOTTOM.
    */
   private void refixRatios(double w, double h, boolean isLR) {
      double extentsize = isLR ? h : w;
      double[] msizes = new double[ratios.length];
      double[] psizes = new double[ratios.length];
      double mtotal = 0;
      double ptotal = 0;
      double maxw = isLR ? w * maxRatio : w;
      double maxh = isLR ? h : h * maxRatio;

      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         double msize = isLR ? legend.getMinHeight() : legend.getMinWidth();
         double psize = isLR ? legend.getPreferredHeight(w, maxh)
            : legend.getPreferredWidth(h, maxw);

         msizes[i] = msize;
         psizes[i] = psize;
         mtotal += msize;
         ptotal += psize;
      }

      double[] sizes;
      double total = 0;

      // proportional to min size
      if(mtotal > extentsize) {
         sizes = msizes;
         total = mtotal;
      }
      // use min size + preferred size
      else if(ptotal > extentsize) {
         double avail = extentsize - mtotal;

         sizes = new double[ratios.length];

         for(int i = 0; i < sizes.length; i++) {
            sizes[i] = msizes[i] + (psizes[i] - msizes[i]) * avail /
               (ptotal - mtotal);
         }

         total = extentsize;
      }
      // use pref size
      else {
         sizes = psizes;
         total = ptotal;
      }

      // calculate ratio
      for(int i = 0; i < sizes.length; i++) {
         ratios[i] = sizes[i] / total;
      }
   }

   /**
    * Init sizes.
    */
   private void initSizes() {
      invalidate(); // clear cached sizes

      double areaSum = 0;
      double[] areas = new double[getVisualCount()];

      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         areas[i] = legend.getPreferredWidth() * legend.getPreferredHeight();
         areaSum = areaSum + areas[i];
      }

      ratios = new double[areas.length];

      for(int i = 0; i < ratios.length; i++) {
         ratios[i] = areas[i] / areaSum;
      }

      if(layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT) {
         // fix ration to avoid legend's height too small
         for(int i = 0; i < getVisualCount(); i++) {
            Legend legend = (Legend) getVisual(i);
            double aheight = asize.getHeight() * ratios[i];
            double mheight = legend.getMinHeight();

            if(aheight < mheight && mheight < asize.getHeight()) {
               double newRatio = mheight / asize.getHeight();
               int maxIndex = getMaxIndex();
               ratios[maxIndex] = ratios[maxIndex] - (newRatio - ratios[i]);
               ratios[i] = newRatio;
            }
         }

         double maxw = asize.getWidth();
         prefW = 0;

         for(int i = 0; i < getVisualCount(); i++) {
            Legend legend = (Legend) getVisual(i);
            minW = Math.max(minW, legend.getMinWidth());
            minH += legend.getMinHeight();
            double aheight = asize.getHeight() * ratios[i];
            prefW = Math.max(prefW, legend.getPreferredWidth(aheight, maxw));
         }

         prefH = asize.getHeight();
         prefW += getEffectiveGap();
      }
      else if(layout == GraphConstants.TOP || layout == GraphConstants.BOTTOM) {
         double maxh = asize.getHeight();
         prefH = 0;

         for(int i = 0; i < getVisualCount(); i++) {
            Legend legend = (Legend) getVisual(i);

            minW += legend.getMinWidth();
            minH = Math.max(legend.getMinHeight(), minH);

            double awidth = asize.getWidth() * ratios[i];
            prefH = Math.max(legend.getPreferredHeight(awidth, maxh), prefH);
         }

         prefW = asize.getWidth();
         prefH += getEffectiveGap();
      }
   }

   /**
    * Get max ratio index.
    */
   private int getMaxIndex() {
      if(ratios.length == 0) {
         return -1;
      }

      int maxIndex = 0;

      for(int j = 1; j < ratios.length; j++) {
         if(ratios[j] > ratios[maxIndex]) {
            maxIndex = j;
         }
      }

      return maxIndex;
   }

   /**
    * Paint the visual object on the graphics.
    * @param g is the graphics context.
    */
   @Override
   public void paint(Graphics2D g) {
      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         legend.paint(g);
      }
   }

   /**
    * Get legend.
    * @param index specified legend index.
    */
   public Legend getLegend(int index) {
      return index < getLegendCount() ? (Legend) getVisual(index) : null;
   }

   /**
    * Get legend count.
    * @return legend count.
    */
   public int getLegendCount() {
      return getVisualCount();
   }

   /**
    * Get legends layout.
    */
   public int getLayout() {
      return layout;
   }

   /**
    * Set available size for laying out legend.
    */
   public void setLayoutSize(Dimension2D size) {
      this.asize = size;

      if(size != null) {
         initSizes();
      }
   }

   /**
    * Get available size for laying out legend.
    */
   public Dimension2D getLayoutSize() {
      return asize;
   }

   /**
    * Set the range the legends align to, the plot's extent: horizontal for a top or bottom row,
    * vertical for a left or right column.
    */
   public void setAlignRange(double x0, double x1) {
      this.alignRange = new double[] { x0, x1 };
   }

   /**
    * Get the gap limited by the space left in the available size after the legend
    * content min size, so a large gap can't take over the whole legend area.
    */
   public int getEffectiveGap() {
      int gap = getLegendGap();

      // the classic layout takes the full gap whatever room is left
      if(!modernSpacing || asize == null) {
         return gap;
      }

      double avail;
      double content;

      if(layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT) {
         avail = asize.getWidth();
         content = minW;
      }
      else if(layout == GraphConstants.TOP || layout == GraphConstants.BOTTOM) {
         avail = asize.getHeight();
         content = minH;
      }
      else {
         return gap;
      }

      return (int) Math.min(gap, Math.max(0, Math.floor(avail - content)));
   }

   private int getLegendGap() {
      for(int i = 0; i < getVisualCount(); i++) {
         Legend legend = (Legend) getVisual(i);
         LegendSpec spec = legend.getVisualFrame().getLegendSpec();

         if(spec != null) {
            return spec.getGap();
         }
      }

      return 0;
   }

   private static final double GAP = 2;
   private double minW = 0;
   private double minH = 0;
   private double prefW = 0;
   private double prefH = 0;
   private double maxW = 0;
   private double maxH = 0;
   private Dimension2D asize; // available size
   private double[] ratios = new double[0];
   private int layout; // legend layout
   private boolean modernSpacing; // the modern effective-gap rules, see EGraph
   private double maxRatio = 0.5; // legend size cap as a ratio of the graph
   private int alignment; // row (top/bottom) or column (left/right) alignment, 0 for the default
   // x0 and x1 of a row's alignment, y0 and y1 of a column's, null until the plot is fitted
   private double[] alignRange;
}
