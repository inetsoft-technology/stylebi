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

import inetsoft.graph.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DataSetIndex;
import inetsoft.graph.element.RelationElement;
import inetsoft.graph.geometry.RelationGeometry;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.mxgraph.model.mxGeometry;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.RelationVO;

import java.awt.geom.*;
import java.util.Map;

/**
 * @version 12.3
 * @author InetSoft Technology Corp
 */
public class RelationCoord extends Coordinate {
   public RelationCoord() {
   }

   // a re-plot reuses this coordinate, so drop what was measured from the previous visuals
   @Override
   public void setVGraph(VGraph vgraph) {
      super.setVGraph(vgraph);
      clearElementBounds();
      needLayout = true;
   }

   @Override
   public Point2D getPosition(double[] tuple) {
      return new Point2D.Double(0, 0);
   }

   @Override
   public double getIntervalSize(double interval) {
      return 0;
   }

   @Override
   public void createAxis(VGraph vgraph) {
   }

   /**
    * Set the screen transformation to fit the graph to the specified output
    * size.
    * @param x horizontal position.
    * @param y vertical position.
    * @param w width to scale to.
    * @param h height to scale to.
    */
   @Override
   public void fit(double x, double y, double w, double h) {
      AffineTransform c2 = getScaledCoordTransform(x, y, w, h);

      VGraph vgraph = getVGraph();
      double plotw = w - 1; // circle has anti-aliasing shade, avoid cutting it off
      double ploth = h - 1;
      double plotx = x;
      double ploty = y;

      if(vgraph != null) {
         // vgraph transform
         AffineTransform trans = new AffineTransform();

         trans.translate(plotx, ploty);
         //trans.scale(plotw / GWIDTH, ploth / GHEIGHT);
         vgraph.concat(trans, true);

         AffineTransform trans2 = new AffineTransform();
         /* the position is flipped in RelationElement.flipY() so doesn't need to be done here.
         // flip tree so the root is at top
         trans2.scale(1, -1);
         trans2.translate(GAP, -(h - GAP)); // leave a little gap on sides
         */
         trans2.translate(GAP, GAP); // leave a little gap on sides

         Rectangle2D allBounds = getElementBounds(vgraph, true);
         Rectangle2D selfBounds = getElementBounds(vgraph, false);

         final double w2 = w - GAP * 2;
         final double h2 = h - GAP * 2;
         double ratio = 1;

         // scale if can't fit
         if(h2 > 0 && allBounds != null &&
            (allBounds.getWidth() > w2 || allBounds.getHeight() > h2))
         {
            ratio = Math.min(w2 / allBounds.getWidth(), h2 / allBounds.getHeight());
         }

         // a tree not kept in plot has no in-plot bounds. center it on its nodes anyway, without
         // scaling it (allBounds stays empty)
         if(selfBounds == null || selfBounds.isEmpty()) {
            selfBounds = getNodeBounds(vgraph);
         }

         // center nodes
         if(selfBounds != null && !selfBounds.isEmpty()) {
            double diffW = w2 - selfBounds.getWidth() * ratio;
            double diffH = h2 - selfBounds.getHeight() * ratio;
            double scaledY = selfBounds.getY() * ratio;
            boolean facet = getParentCoordinate() != null;

            // center if extra space
            if(diffW >= 0) {
               trans2.translate(diffW / 2, 0);
            }

            if(diffH >= 0) {
               // selfBounds is measured after the plot translate (except for facet cells), so
               // remove the plot y before scaling, otherwise a scaled-down chart is pushed down
               // by y * (1 - ratio) and out of the plot (e.g. legend at bottom)
               double offsetY = facet ? -(scaledY - y + ploty) : -(selfBounds.getY() - y) * ratio;
               trans2.translate(0, offsetY + diffH / 2);
            }
         }

         if(ratio != 1) {
            trans2.scale(ratio, ratio);
         }

         vgraph.concat(trans2, true);

         // set the plot bounds before c2 transformation so the
         // getElementBounds can get the right boundary
         vgraph.setPlotBounds(new Rectangle2D.Double(plotx, ploty, plotw, ploth));

         vgraph.concat(c2, false);
         vgraph.setPlotBounds(getBounds(plotx, ploty, plotw, ploth, c2));
      }

      // the replot lays out the labels of nodes that were never placed
      if(!isLayoutDeferred()) {
         layoutText(vgraph, true);
      }
   }

   @Override
   VGraph getScaledVGraph() {
      return getVGraph();
   }

   // bounds of the relation nodes, whether or not they are kept in plot
   private static Rectangle2D getNodeBounds(VGraph vgraph) {
      Rectangle2D nodeBounds = null;

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof RelationVO node) {
            Rectangle2D bounds = node.getBounds();
            nodeBounds = nodeBounds == null ? bounds : nodeBounds.createUnion(bounds);
         }
      }

      return nodeBounds;
   }

   private Rectangle2D getVisualObjectBounds() {
      VGraph vgraph = getVGraph();
      Rectangle2D allBounds = null;

      if(needLayout) {
         layoutText(vgraph, false);
         needLayout = false;
      }

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         Rectangle2D bounds = vgraph.getVisual(i).getBounds();
         allBounds = allBounds == null ? bounds : allBounds.createUnion(bounds);
      }

      return allBounds;
   }

   // an unfaceted circle the author has not enlarged, which fit() shrinks into the plot
   private boolean isShrunkCircle() {
      VGraph vgraph = getVGraph();
      EGraph egraph = vgraph != null ? vgraph.getEGraph() : null;

      return getParentCoordinate() == null && egraph != null && egraph.getElementCount() > 0 &&
         egraph.getElement(0) instanceof RelationElement elem &&
         elem.getAlgorithm() == RelationElement.Algorithm.CIRCLE &&
         elem.getWidthRatio() <= 1 && elem.getHeightRatio() <= 1;
   }

   @Override
   public int getDimCount() {
      return 0;
   }

   @Override
   public Scale[] getScales() {
      return new Scale[0];
   }

   @Override
   public void createSubGGraph(DataSet rset, DataSetIndex ridx, DataSet dset,
                               EGraph graph, GGraph ggraph, FacetCoord facet, Map xmap, Map ymap,
                               int hint)
   {
      // do nothing
   }

   /**
    * @hidden
    */
   @Override
   public Axis[] getAxes(boolean recursive) {
      return new Axis[0];
   }

   /**
    * @hidden
    */
   @Override
   public double getUnitMinWidth() {
      if(isPlotFitted()) {
         return 1;
      }

      RelationElement tree = getFittedTree();

      // the laid-out nodes already hold the size the drawing needs
      if(tree != null) {
         Rectangle2D natural = getNaturalLayoutBounds(tree);

         if(natural != null) {
            return natural.getWidth() + GAP * 2;
         }
      }

      // the circle fits the plot instead of scrolling
      if(isShrunkCircle()) {
         return 1;
      }

      Rectangle2D box = getVisualObjectBounds();

      if(box == null) {
         return 100;
      }

      double width = box.getMaxX() - box.getX();
      // Back-divide recovers the natural width incl. labels (so V-scrollable expand gives the
      // tree a wide enough plot). Skip for horizontal-faceted: per-row scaleX would inflate the
      // depth direction.
      if(isFirstElementHorizontal() && getParentCoordinate() != null) {
         return width + GAP * 2;
      }

      return width / Math.abs(getVGraph().getScreenTransform().getScaleX()) + GAP * 2;
   }

   /**
    * @hidden
    */
   @Override
   public double getUnitMinHeight() {
      if(isPlotFitted()) {
         return 1;
      }

      RelationElement tree = getFittedTree();

      // the laid-out nodes already hold the size the drawing needs
      if(tree != null) {
         Rectangle2D natural = getNaturalLayoutBounds(tree);

         if(natural != null) {
            return natural.getHeight() + GAP * 2;
         }
      }

      // Horizontal mode: read natural mxcell bounds directly. Visual bounds union scaled node
      // positions with fixed-pixel text labels; back-dividing then amplifies the label
      // contribution by 1/scaleY, padding each cell well beyond the rotated tree's actual
      // extent when facet rows shrink scaleY.
      if(isFirstElementHorizontal()) {
         Rectangle2D natural = getNaturalLayoutBounds(null);

         if(natural != null) {
            return natural.getHeight() + GAP * 2;
         }
      }

      // the circle fits the plot instead of scrolling
      if(isShrunkCircle()) {
         return 1;
      }

      Rectangle2D box = getVisualObjectBounds();

      if(box == null) {
         return 100;
      }

      double scaleY = Math.abs(getVGraph().getScreenTransform().getScaleY());
      return (box.getMaxY() - box.getY()) / scaleY + GAP * 2;
   }

   /**
    * Get the box a plot-fitted layout lays out in: the plot less the gaps and the
    * anti-aliasing margin. Null before the coordinate bounds are known or in a facet.
    * @hidden
    */
   public Dimension2D getPlotBox() {
      Rectangle2D bounds = getCoordBounds();

      if(bounds == null || getParentCoordinate() != null) {
         return null;
      }

      return new DimensionD(Math.max(0, bounds.getWidth() - GAP * 2 - 1),
                            Math.max(0, bounds.getHeight() - GAP * 2 - 1));
   }

   /**
    * Re-plot when a plot-fitted element laid out in a box other than the plot box, or
    * deferred its layout to the replot.
    * @hidden
    */
   @Override
   public boolean requiresReplot() {
      Dimension2D box = getPlotBox();
      VGraph vgraph = getVGraph();

      if(box == null || vgraph == null || vgraph.getEGraph() == null) {
         return false;
      }

      // nodes that were never placed, even if the box happens to match
      if(isLayoutDeferred()) {
         return true;
      }

      EGraph egraph = vgraph.getEGraph();

      for(int i = 0; i < egraph.getElementCount(); i++) {
         if(egraph.getElement(i) instanceof RelationElement re && re.isPlotFit() &&
            re.getLaidOutBox() != null)
         {
            Dimension2D laidOut = re.getLaidOutBox();

            if(Math.abs(laidOut.getWidth() - box.getWidth()) > 0.5 ||
               Math.abs(laidOut.getHeight() - box.getHeight()) > 0.5)
            {
               return true;
            }
         }
      }

      return false;
   }

   // whether a plot-fit element left its nodes for the replot to place
   private boolean isLayoutDeferred() {
      VGraph vg = getVGraph();
      EGraph eg = vg != null ? vg.getEGraph() : null;

      for(int i = 0; eg != null && i < eg.getElementCount(); i++) {
         if(eg.getElement(i) instanceof RelationElement re && re.isLayoutDeferred()) {
            return true;
         }
      }

      return false;
   }

   // whether the first element lays out in the plot box and so never needs to scroll
   private boolean isPlotFitted() {
      RelationElement re = getPlotFitElement();
      return re != null && re.isFittedAlgorithm() &&
         re.getAlgorithm() != RelationElement.Algorithm.COMPACT_TREE;
   }

   // a tree laid out in the plot box, not faceted, or null
   private RelationElement getFittedTree() {
      RelationElement re = getPlotFitElement();

      if(re != null && re.getAlgorithm() == RelationElement.Algorithm.COMPACT_TREE &&
         re.getLaidOutBox() != null)
      {
         return re;
      }

      return null;
   }

   // the first element if it is a plot-fit relation outside a facet, or null
   private RelationElement getPlotFitElement() {
      VGraph vg = getVGraph();
      EGraph eg = vg != null ? vg.getEGraph() : null;

      if(getParentCoordinate() == null && eg != null && eg.getElementCount() > 0 &&
         eg.getElement(0) instanceof RelationElement re && re.isPlotFit())
      {
         return re;
      }

      return null;
   }

   // the laid-out node boxes: every node, or a tree's own with room for outside labels
   private Rectangle2D getNaturalLayoutBounds(RelationElement tree) {
      VGraph vgraph = getVGraph();

      if(vgraph == null) {
         return null;
      }

      Rectangle2D bounds = null;

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof RelationVO vo
            && vo.getGeometry() instanceof RelationGeometry geo
            && geo.getMxCell().getGeometry() != null
            && (tree == null || geo.getElement() == tree))
         {
            mxGeometry g = geo.getMxCell().getGeometry();
            Rectangle2D rect = g.getRectangle();

            // the outer size is centred on the node, as the layouts read it
            if(tree != null && !tree.isLabelInside()) {
               double w = Math.max(g.getWidth(), g.getOuterWidth());
               double h = Math.max(g.getHeight(), g.getOuterHeight());
               rect = new Rectangle2D.Double(g.getCenterX() - w / 2, g.getCenterY() - h / 2,
                                             w, h);
            }

            bounds = bounds == null ? rect : bounds.createUnion(rect);
         }
      }

      return bounds;
   }

   /**
    * @hidden
    */
   @Override
   public double getUnitPreferredWidth() {
      return getUnitMinWidth();
   }

   /**
    * Get unit preferred height.
    * @hidden
    */
   @Override
   public double getUnitPreferredHeight() {
      return getUnitMinHeight();
   }

   @Override
   public Object clone(boolean srange) {
      return clone();
   }

   private boolean isFirstElementHorizontal() {
      VGraph vg = getVGraph();
      EGraph eg = vg != null ? vg.getEGraph() : null;
      return eg != null && eg.getElementCount() > 0
         && eg.getElement(0) instanceof RelationElement re
         && re.isResolvedHorizontal();
   }

   private static final int GAP = 4;
   private static final long serialVersionUID = 1L;
   private boolean needLayout = true;
}
