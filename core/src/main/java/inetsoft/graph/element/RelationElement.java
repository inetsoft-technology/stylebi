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
package inetsoft.graph.element;

import com.inetsoft.build.tern.TernMethod;
import inetsoft.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.data.*;
import inetsoft.graph.geometry.*;
import inetsoft.graph.guide.form.GraphForm;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.mxgraph.layout.hierarchical.mxHierarchicalLayout;
import inetsoft.graph.mxgraph.layout.*;
import inetsoft.graph.mxgraph.model.mxCell;
import inetsoft.graph.mxgraph.model.mxGeometry;
import inetsoft.graph.mxgraph.util.mxPoint;
import inetsoft.graph.mxgraph.view.mxGraph;
import inetsoft.graph.visual.*;
import inetsoft.sree.SreeEnv;
import inetsoft.util.CoreTool;
import inetsoft.util.DefaultComparator;

import java.awt.*;
import java.awt.geom.*;
import java.text.Format;
import java.util.*;
import java.util.List;

/**
 * This defines a relation chart element.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class RelationElement extends GraphElement {
   /**
    * Relation layout algorithms.
    */
   public enum Algorithm {
      HIERARCHICAL, CIRCLE, COMPACT_TREE, EDGE_LABEL,
      FAST_ORGANIC, ORGANIC, PARALLEL_EDGE, PARTITION, STACK
   }

   /**
    * Define an empty relation. Source and target dimensions must be set.
    */
   public RelationElement() {
   }

   /**
    * Create a relation with specified tree dimensions.
    */
   public RelationElement(String fromDim, String toDim) {
      this.fromDim = fromDim;
      this.toDim = toDim;
   }

   /**
    * Get the relation layout algorithm. Defaults to CIRCULAR.
    */
   public Algorithm getAlgorithm() {
      return algorithm;
   }

   /**
    * Set the relation layout algorithm.
    */
   public void setAlgorithm(Algorithm algorithm) {
      this.algorithm = algorithm;
   }

   /**
    * Get the dimension containing the from vertex of connections.
    */
   public String getSourceDim() {
      return fromDim;
   }

   /**
    * Set the dimension containing the from vertex of connections.
    */
   public void setSourceDim(String dim) {
      this.fromDim = dim;
   }

   /**
    * Get the dimension containing the to vertex of connections.
    */
   public String getTargetDim() {
      return toDim;
   }

   /**
    * Set the dimension containing the to vertex of connections.
    */
   public void setTargetDim(String dim) {
      this.toDim = dim;
   }

   @Override
   public void createGeometry(DataSet data0, GGraph graph) {
      laidOutBox = null;
      layoutDeferred = false;
      VisualModel vmodel = createVisualModel(data0);
      SortedDataSet sdata = sortData(data0, graph);

      if(sdata != null) {
         data0 = getSortedDataSetInRange(data0, sdata);
         // values must be sorted for the treemap chart to render properly
         sdata.setForceSort(true);
      }

      if(fromDim == null || toDim == null) {
         return;
      }

      DataSet data = data0;
      int max = getEndRow(data);
      String sizeField = vmodel != null ? vmodel.getSizeFrame().getField() : null;
      Map<Object, RelationGeometry> nodes = new HashMap<>();
      List<RelationEdgeGeometry> edges = new ArrayList<>();
      boolean overlay = getHint("overlay") != null;
      mxGraph mxgraph = new mxGraph();
      final Object mxroot = mxgraph.getDefaultParent();
      final int maxNodes = Integer.parseInt(SreeEnv.getProperty("graph.max.nodes", "1000"));

      // A node's "representative row" (the row whose value drives its color lookup, see
      // RelationGeometry.getColor()/getSubRowIndex()) must be resolved independently for
      // root (source) and leaf (target) nodes, since RelationGeometry.getColor() consults
      // a *different* frame depending on node type: a root node normally falls through to
      // the general Color frame (getColorFrame()), while a leaf node consults the Node
      // Color frame (getNodeColorFrame()) directly. A single shared tie-break (as
      // previously implemented) would let one frame's field incorrectly decide the other
      // node type's representative row whenever the two frames are bound to different
      // fields. (76417)
      //
      // Root nodes keep the pre-existing structural precedence -- among all rows sharing a
      // source (fromDim) value, the one with the earliest target (toDim) value in the sorted
      // (display) order wins, not the natural-order smallest target (78457) -- and
      // only break ties *within* that earliest-target group using whichever frame
      // RelationGeometry.getColor() would actually consult for a root: when
      // isApplyAestheticsToSource() is true, that method's general-Color fallback branch
      // is skipped entirely and a root's color comes from Node Color directly, exactly
      // like a leaf -- so the tie-break field must follow suit. Leaf nodes are drawn under
      // the source of their first row in the sorted (display) order, so only rows with that
      // same source are eligible -- a multi-parent leaf must not take its color, size or
      // label from a row under another parent (78519) -- and ties within that
      // [source, target] group are always resolved directly by the Node Color field. In
      // all cases, the smallest tie-break value wins (the first row with the color field
      // ascending, 78519), and a missing/unbound color field falls back to the first row
      // encountered -- an exact no-op match for the pre-fix behavior.
      //
      // The To-node loop below doesn't draw a leaf from a row whose size is null (e.g. a
      // brushed row of a BrushDataSet, where the __all__ columns are null), so such rows
      // are not eligible as a leaf's representative row either. Otherwise a brushed leaf
      // in the all-data element would read its __all__ size and label from a brushed row
      // and be drawn at the minimum size without a label. Roots are drawn from every row
      // and keep their pre-existing selection. (78569)
      ColorFrame rootColorFrame = isApplyAestheticsToSource() ? getNodeColorFrame() : getColorFrame();
      String leafNullSizeField = sizeField != null &&
         (overlay || sizeField.startsWith(ElementVO.ALL_PREFIX)) ? sizeField : null;
      Map<String, Integer> rootRepresentativeRows = findRepresentativeRows(
         data, sdata, fromDim, toDim, resolveTieField(rootColorFrame, data), null);
      Map<String, Integer> leafRepresentativeRows = findRepresentativeRows(
         data, sdata, toDim, fromDim, resolveTieField(getNodeColorFrame(), data),
         leafNullSizeField);

      // add To nodes
      for(int i = getStartRow(data); i < max; i++) {
         if(!isAccepted(data, i)) {
            continue;
         }

         Object to = data.getData(toDim, i);
         final String id = getId(to, i, data, toDim);
         final int baseSidx = sdata == null ? i : sdata.getBaseRow(i);
         final int sidx = leafRepresentativeRows.getOrDefault(id, baseSidx);
         RelationGeometry toNode = nodes.get(id);

         if(nodes.containsKey(id)) {
            toNode.setMultiParent(true);
            continue;
         }

         if(leafNullSizeField != null && data.getData(leafNullSizeField, i) == null) {
            continue;
         }

         toNode = createGeometry(id, mxgraph, graph, vmodel, to, i, sidx, data, toDim);
         nodes.put(id, toNode);
         graph.addGeometry(toNode);

         setNodeSize(toNode, toNode.getSize());

         if(nodes.size() > maxNodes) {
            showMaxWarning(maxNodes);
            break;
         }
      }

      // layout the areas
      // overlay area gets size/position from underlying element so don't need to laid out
      if(!overlay) {
         List<RelationGeometry> roots = new ArrayList<>();
         boolean staticSize = getSizeFrame() instanceof StaticSizeFrame;
         Set<String> edgeIds = new HashSet<>();

         // add from nodes and edges
         for(int i = getStartRow(data); i < max; i++) {
            if(!isAccepted(data, i)) {
               continue;
            }

            Object from = data.getData(fromDim, i);
            Object to = data.getData(toDim, i);
            final String fromId = getId(from, i, data, fromDim);
            final String toId = getId(to, i, data, toDim);
            // sidx for the edge itself always reflects the current row (unchanged); only
            // the root node's own subRowIndex is resolved from the precomputed
            // representative-row map (see comment above the To-node loop). (76417)
            final int sidx = sdata == null ? i : sdata.getBaseRow(i);
            String edgeId = fromId + "-" + toId;

            RelationGeometry fromNode = nodes.get(fromId);

            if(fromNode == null) {
               if(nodes.size() > maxNodes * 2) {
                  showMaxWarning(maxNodes);
                  continue;
               }

               int nodeSidx = rootRepresentativeRows.getOrDefault(fromId, sidx);
               fromNode = createGeometry(fromId, mxgraph, graph, vmodel, from, i, nodeSidx,
                                         data, fromDim);
               fromNode.setRoot(true);
               roots.add(fromNode);
               nodes.put(fromId, fromNode);

               // dynamic size only applied to child
               if(staticSize) {
                  setNodeSize(fromNode, fromNode.getSize());
               }

               graph.addGeometry(fromNode);
            }

            // having bi-directional edges causes the graph to be messed up. (56755)
            if(edgeIds.contains(edgeId) || edgeIds.contains(toId + "-" + fromId)) {
               continue;
            }

            RelationGeometry toNode = nodes.get(toId);

            if(toNode != null) {
               RelationEdgeGeometry edgeGeometry = createEdgeGeometry(
                  graph, vmodel, data, mxgraph, mxroot, i, sidx, edgeId,
                  fromNode, toNode);
               graph.addGeometry(edgeGeometry);
               edges.add(edgeGeometry);
               edgeIds.add(edgeId);
            }
         }

         // if size is bound, the size of roots are not set since there is no value to calculate
         // a meaningful size. leaving it at default may look odd. set use the average size
         // of children in this case, which may be somewhat meaningful and aesthetically
         // more pleasing.
         if(!staticSize) {
            roots.stream().forEach(r -> r.getMxCell().setAutoSize());
         }

         prepareLayout(graph);

         // if a forest, create a fake root and add the root of individual trees to the fake root.
         // this is needed since the tree layouts don't work with forest.
         if(roots.size() > 1) {
            mxCell root0 = (mxCell) mxgraph.insertVertex(mxroot, FOREST_ROOT_ID, "root",
                                                         0, 0, nodeWidth, nodeHeight);

            for(RelationGeometry fromNode : roots) {
               mxgraph.insertEdge(mxroot, "__graph_forest_child__" + fromNode.getMxCell().getId(),
                                  null, root0, fromNode.getMxCell());
            }
         }

         laidOutBox = resolveLayoutBox(graph);
         // no plot box before the first plot, which is always replotted, so the replot lays out
         layoutDeferred = laidOutBox != null &&
            graph.getCoordinate() instanceof RelationCoord coord && coord.getPlotBox() == null;

         if(layoutDeferred) {
            layoutCenter = null;
            layoutRadius = 0;
         }
         else {
            mxLayout(nodes, edges, mxgraph, mxroot, graph);
         }

         if(shapeBorderShape != null && layoutCenter != null && layoutRadius > 0) {
            graph.getEGraph().addForm(new BorderForm(this));
         }
      }
   }

   // a circle layout that places each node followed by the nodes it points to, so that the
   // trees of a forest are spread around the circle and the edges cross less. the nodes are
   // otherwise in insertion order, which puts all of the roots next to each other. (84973)
   private static mxCircleLayout createCircleLayout(mxGraph mxgraph,
                                                    List<RelationEdgeGeometry> edges)
   {
      return new mxCircleLayout(mxgraph) {
         // the fake root of a forest is not drawn, so it must not take a place on the circle
         @Override
         public boolean isVertexIgnored(Object vertex) {
            return super.isVertexIgnored(vertex) ||
               FOREST_ROOT_ID.equals(((mxCell) vertex).getId());
         }

         @Override
         public void circle(Object[] vertices, double r, double left, double top) {
            super.circle(orderDepthFirst(vertices, edges), r, left, top);
         }
      };
   }

   // depth first order of the vertices, starting from the roots. vertices not reachable from
   // a root (cycles) are placed after them.
   private static Object[] orderDepthFirst(Object[] vertices, List<RelationEdgeGeometry> edges) {
      Map<Object, List<Object>> children = new HashMap<>();
      Set<Object> targets = new HashSet<>();

      for(RelationEdgeGeometry edgeGeometry : edges) {
         mxCell edge = (mxCell) edgeGeometry.getEdge();
         children.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge.getTarget());

         if(edge.getSource() != edge.getTarget()) {
            targets.add(edge.getTarget());
         }
      }

      // roots first, keeping the insertion order otherwise
      List<Object> starts = new ArrayList<>(Arrays.asList(vertices));
      starts.sort(Comparator.comparing(targets::contains));
      Set<Object> order = new LinkedHashSet<>();
      Deque<Object> stack = new ArrayDeque<>();

      for(Object start : starts) {
         stack.push(start);

         while(!stack.isEmpty()) {
            Object vertex = stack.pop();

            if(order.add(vertex)) {
               List<Object> next = children.getOrDefault(vertex, List.of());

               // reversed so the first child is visited first
               for(int i = next.size() - 1; i >= 0; i--) {
                  stack.push(next.get(i));
               }
            }
         }
      }

      return order.toArray();
   }

   private void showMaxWarning(int maxNodes) {
      String msg = GTool.getString("viewer.viewsheet.chart.maxNodes", maxNodes);
      CoreTool.addUserMessage(msg);
   }

   // the plot box to lay out in, or null when the layout does not follow the plot
   private Dimension2D resolveLayoutBox(GGraph graph) {
      if(!plotFit || getHint("overlay") != null || !isFittedAlgorithm()) {
         return null;
      }

      if(!(graph.getCoordinate() instanceof RelationCoord coord) ||
         coord.getParentCoordinate() != null)
      {
         return null;
      }

      Dimension2D box = coord.getPlotBox();
      return box != null ? box : new DimensionD(layoutSize.width, layoutSize.height);
   }

   /**
    * Check whether the algorithm lays out inside the plot box under plotFit.
    * @hidden
    */
   public boolean isFittedAlgorithm() {
      return algorithm == Algorithm.CIRCLE || algorithm == Algorithm.ORGANIC ||
         algorithm == Algorithm.COMPACT_TREE;
   }

   private void mxLayout(Map<Object, RelationGeometry> nodes, List<RelationEdgeGeometry> edges,
                         mxGraph mxgraph, Object mxroot, GGraph ggraph)
   {
      mxGraphLayout layout0;
      boolean scalePositions = true;
      double layoutW = laidOutBox != null ? laidOutBox.getWidth() : layoutSize.width;
      double layoutH = laidOutBox != null ? laidOutBox.getHeight() : layoutSize.height;

      // leave space for label since mxLayout is not aware of labels and the labels are
      // laid out later.
      if(getTextFrame() != null && !isLabelInside()) {
         layoutW -= 20;
         layoutH -= GTool.getFontMetrics(getTextSpec().getFont()).getHeight() * 2;
      }

      switch(algorithm) {
      case CIRCLE: {
         mxCircleLayout layout = createCircleLayout(mxgraph, edges);
         double maxNodeSize = nodes.values().stream()
            .mapToDouble(n -> Math.max(n.getMxCell().getGeometry().getWidth(),
                                       n.getMxCell().getGeometry().getHeight()))
            .max().orElse(1);

         if(laidOutBox != null) {
            double minr = Math.min(laidOutBox.getWidth(), laidOutBox.getHeight());
            layout.setSizeFactor(0);
            layout.setRadius(Math.max(0, (0.8 * minr - maxNodeSize) / 2));
         }
         else {
            double minr = Math.min(layoutW * widthRatio, layoutH * heightRatio);
            layout.setRadius((minr - maxNodeSize) * 0.9 / 2);
         }

         //double maxr = Math.max(nodeWidth, nodeHeight);
         //layout.setSizeFactor(Math.max(0.75, 15 * Math.max(widthRatio, heightRatio) / maxr));
         layout0 = layout;
         scalePositions = false;
         break;
      }
      case COMPACT_TREE: {
         layout0 = createTreeLayout(mxgraph, horizontal);
         scalePositions = false;
         break;
      }
      case EDGE_LABEL: {
         mxEdgeLabelLayout layout = new mxEdgeLabelLayout(mxgraph);
         layout0 = layout;
         break;
      }
      case FAST_ORGANIC: {
         mxFastOrganicLayout layout = new mxFastOrganicLayout(mxgraph);
         layout0 = layout;
         break;
      }
      case ORGANIC: {
         // since the layout doesn't guarantee to place all nodes within bounds, we add
         // a small padding to try to fit all in default size to avoid scrolling.
         double xgap = Math.min(20, layoutW * 0.05);
         double ygap = Math.min(20, layoutH * 0.05);
         mxOrganicLayout layout = new mxOrganicLayout(
            mxgraph, new Rectangle2D.Double(0, 0, layoutW - xgap, layoutH - ygap));
         //layout.setFineTuning(true);
         layout.setTriesPerCell(16);
         //layout.setMaxIterations(2000);
         layout.setRadiusScaleFactor(0.95);
         //layout.setBorderLineCostFactor(10);
         layout.setEdgeLengthCostFactor(0.03);
         double crossingFactor = Math.min(20000, 6000 / (edges.size() / 30.0));
         layout.setOptimizeEdgeCrossing(crossingFactor > 1000);
         layout.setEdgeCrossingCostFactor(crossingFactor);
         layout.setAverageNodeArea(0); // don't apply 'dynamic' sizing
         layout.setOptimizeNodeDistribution(true);
         //layout.setNodeDistributionCostFactor(120000);
         layout0 = layout;
         break;
      }
      case PARALLEL_EDGE: {
         mxParallelEdgeLayout layout = new mxParallelEdgeLayout(mxgraph);
         layout0 = layout;
         break;
      }
      case PARTITION: {
         mxPartitionLayout layout = new mxPartitionLayout(mxgraph);
         layout0 = layout;
         break;
      }
      case STACK: {
         mxStackLayout layout = new mxStackLayout(mxgraph);
         layout0 = layout;
         break;
      }
      case HIERARCHICAL:
      default: {
         mxHierarchicalLayout layout = new mxHierarchicalLayout(mxgraph);
         layout.setInterRankCellSpacing(15);
         layout.setIntraCellSpacing(10);
         layout0 = layout;
         break;
      }
      }

      layout0.setUseBoundingBox(false);
      layout0.execute(mxroot);
      double treeScale = 1;
      boolean treeHorizontal = horizontal;
      autoHorizontal = false;

      if(laidOutBox != null && layout0 instanceof mxCompactTreeLayout tree) {
         // AUTO starts from the vertical layout, and only the plot-fitted layout can choose
         treeHorizontal = !treeLayoutAuto && horizontal;
         treeScale = fitTreeBreadth(tree, nodes.values(), mxroot,
                                    treeHorizontal ? layoutH : layoutW, treeHorizontal);

         if(treeLayoutAuto) {
            double[] vertical = getTreeExtent(nodes.values(), treeScale);

            if(!fitsBox(vertical, layoutW, layoutH)) {
               mxCompactTreeLayout hlayout = createTreeLayout(mxgraph, true);
               hlayout.setUseBoundingBox(false);
               hlayout.execute(mxroot);
               double hscale = fitTreeBreadth(hlayout, nodes.values(), mxroot, layoutH, true);
               double[] horizontalExtent = getTreeExtent(nodes.values(), hscale);

               if(isHorizontalBetter(vertical, horizontalExtent, layoutW, layoutH)) {
                  treeHorizontal = true;
                  treeScale = hscale;
               }
               else {
                  // the layouts share the graph, so lay out the kept vertical one again
                  mxCompactTreeLayout vlayout = createTreeLayout(mxgraph, false);
                  vlayout.setUseBoundingBox(false);
                  vlayout.execute(mxroot);
                  treeScale = fitTreeBreadth(vlayout, nodes.values(), mxroot, layoutW, false);
               }
            }
         }

         autoHorizontal = treeLayoutAuto && treeHorizontal;
      }

      flipY(ggraph);

      if(scalePositions) {
         scaleGeometries(ggraph);
      }

      // some layout places nodes far from the origin. move them to relative to top-left corner.
      double minX = nodes.values().stream()
         .mapToDouble(v -> v.getMxCell().getGeometry().getX()).min().orElse(0);
      double minY = nodes.values().stream()
         .mapToDouble(v -> v.getMxCell().getGeometry().getY()).min().orElse(0);
      nodes.values().stream()
         .forEach(v -> v.getMxCell().getGeometry().translate(-minX, -minY));
      edges.stream()
         .forEach(v -> v.getEdge().getGeometry().translate(-minX, -minY));

      if(laidOutBox != null && algorithm == Algorithm.ORGANIC) {
         fitPositions(nodes, edges, layoutW, layoutH);
      }

      if(treeScale != 1) {
         scaleTree(nodes.values(), edges, treeScale);
      }

      // Cache centroid of node centres for smooth-edge rendering. Only CIRCLE consumes it;
      // skip the O(n) pass for other algorithms. Computed in the same post-flip /
      // post-translate space the edge geometry produces.
      if(algorithm == Algorithm.CIRCLE) {
         double sumCx = 0, sumCy = 0;

         for(RelationGeometry n : nodes.values()) {
            mxGeometry g = n.getMxCell().getGeometry();
            sumCx += g.getX() + g.getWidth() / 2.0;
            sumCy += g.getY() + g.getHeight() / 2.0;
         }

         int nodeCount = nodes.size();
         layoutCenter = nodeCount > 0
            ? new Point2D.Double(sumCx / nodeCount, sumCy / nodeCount) : null;

         // radius = distance from centroid to any node centre (all equidistant on CIRCLE layout).
         // The ring intentionally passes through node centers rather than their outer edges,
         // so it visually connects node centers without adding extra padding around each node.
         if(layoutCenter != null && nodeCount > 0) {
            mxGeometry g = nodes.values().iterator().next().getMxCell().getGeometry();
            layoutRadius = layoutCenter.distance(g.getX() + g.getWidth() / 2.0,
                                                 g.getY() + g.getHeight() / 2.0);
         }
         else {
            layoutRadius = 0;
         }

         // The border ring passes through node centers, so it can bulge past the node
         // bounding box between nodes. The node-only translation above leaves the ring's
         // min-x/min-y edge (left/bottom in this post-flipY, y-up space) at a negative
         // coordinate the plot can't scroll to reveal (#75648). Shift nodes, edges and the
         // cached center so the ring's bounding box also starts at the origin.
         if(shapeBorderShape != null && layoutCenter != null && layoutRadius > 0) {
            double dx = Math.max(0, -(layoutCenter.getX() - layoutRadius));
            double dy = Math.max(0, -(layoutCenter.getY() - layoutRadius));

            if(dx > 0 || dy > 0) {
               nodes.values()
                  .forEach(v -> v.getMxCell().getGeometry().translate(dx, dy));
               edges
                  .forEach(v -> v.getEdge().getGeometry().translate(dx, dy));
               layoutCenter = new Point2D.Double(layoutCenter.getX() + dx,
                                                 layoutCenter.getY() + dy);
            }
         }
      }
      else {
         layoutCenter = null;
         layoutRadius = 0;
      }

      if(flipped && algorithm == Algorithm.COMPACT_TREE) {
         flipMajorAxis(nodes, edges, treeHorizontal);
      }
   }

   private static mxCompactTreeLayout createTreeLayout(mxGraph mxgraph, boolean horizontal) {
      mxCompactTreeLayout layout = new mxCompactTreeLayout(mxgraph, horizontal);
      layout.setPrefVertEdgeOff(0);
      layout.setEdgeSpacing(0);
      layout.setNodeDistance(12);
      return layout;
   }

   // width and height the tree needs once the squeeze is applied (real nodes only, the hidden
   // forest root is not a node)
   private static double[] getTreeExtent(Collection<RelationGeometry> nodes, double scale) {
      double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
      double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;

      for(RelationGeometry node : nodes) {
         mxGeometry g = node.getMxCell().getGeometry();
         minX = Math.min(minX, g.getX());
         minY = Math.min(minY, g.getY());
         maxX = Math.max(maxX, g.getX() + g.getWidth());
         maxY = Math.max(maxY, g.getY() + g.getHeight());
      }

      return nodes.isEmpty() ? new double[] { 0, 0 } :
         new double[] { (maxX - minX) * scale, (maxY - minY) * scale };
   }

   // true if the tree fits the box, so the plot is not stretched (same tolerance as the replot)
   private static boolean fitsBox(double[] extent, double boxW, double boxH) {
      return extent[0] <= boxW + 0.5 && extent[1] <= boxH + 0.5;
   }

   // true only if the horizontal tree overflows the box strictly less than the vertical one,
   // so a tie keeps the vertical layout
   static boolean isHorizontalBetter(double[] vertical, double[] horizontal, double boxW,
                                     double boxH)
   {
      return getOverflow(horizontal, boxW, boxH) < getOverflow(vertical, boxW, boxH);
   }

   // the worse overflow ratio of the two axes (unclamped, so an axis that fits counts as
   // its own ratio, not 1)
   private static double getOverflow(double[] extent, double boxW, double boxH) {
      return Math.max(extent[0] / Math.max(1, boxW), extent[1] / Math.max(1, boxH));
   }

   // close the sibling gaps of a tree wider than available, then fit its breadth down to 75%
   private double fitTreeBreadth(mxCompactTreeLayout layout, Collection<RelationGeometry> nodes,
                                 Object mxroot, double available, boolean horizontal)
   {
      if(getTreeBreadth(nodes, horizontal) <= available) {
         return 1;
      }

      layout.setNodeDistance(4);
      layout.setLevelDistance(18);
      layout.execute(mxroot);
      double breadth = getTreeBreadth(nodes, horizontal);

      return breadth > available ? Math.max(0.75, available / breadth) : 1;
   }

   // the extent of the nodes across the levels (the hidden forest root is not a node)
   private double getTreeBreadth(Collection<RelationGeometry> nodes, boolean horizontal) {
      double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;

      for(RelationGeometry node : nodes) {
         mxGeometry g = node.getMxCell().getGeometry();
         min = Math.min(min, horizontal ? g.getY() : g.getX());
         max = Math.max(max, horizontal ? g.getY() + g.getHeight() : g.getX() + g.getWidth());
      }

      return nodes.isEmpty() ? 0 : max - min;
   }

   // scale positions and sizes about the origin (mxRectangle.transform scales about the centre)
   private static void scaleTree(Collection<RelationGeometry> nodes,
                                 List<RelationEdgeGeometry> edges, double scale)
   {
      for(RelationGeometry node : nodes) {
         mxGeometry g = node.getMxCell().getGeometry();
         g.setRect(g.getX() * scale, g.getY() * scale, g.getWidth() * scale,
                   g.getHeight() * scale);
      }

      // an edge geometry has no size, so this scales its position and points about the origin
      AffineTransform trans = AffineTransform.getScaleInstance(scale, scale);
      edges.forEach(v -> v.getEdge().getGeometry().transformPosition(trans));
   }

   // spread node positions so the node boxes fill the available width and height
   private void fitPositions(Map<Object, RelationGeometry> nodes, List<RelationEdgeGeometry> edges,
                             double availW, double availH)
   {
      double sx = Double.MAX_VALUE, sy = Double.MAX_VALUE;

      for(RelationGeometry node : nodes.values()) {
         mxGeometry g = node.getMxCell().getGeometry();

         if(g.getX() > 0) {
            sx = Math.min(sx, (availW - g.getWidth()) / g.getX());
         }

         if(g.getY() > 0) {
            sy = Math.min(sy, (availH - g.getHeight()) / g.getY());
         }
      }

      sx = sx == Double.MAX_VALUE ? 1 : Math.max(0, sx);
      sy = sy == Double.MAX_VALUE ? 1 : Math.max(0, sy);
      AffineTransform trans = AffineTransform.getScaleInstance(sx, sy);

      // scale the top-left corner (not the centre) so the nodes stay anchored at the origin
      for(RelationGeometry node : nodes.values()) {
         mxGeometry g = node.getMxCell().getGeometry();
         g.setX(g.getX() * sx);
         g.setY(g.getY() * sy);
      }

      edges.forEach(v -> v.getEdge().getGeometry().transformPosition(trans));
   }

   // 180° flip on the major axis (X if horizontal, otherwise Y).
   // Used to convert the default top-down/left-right layout into bottom-up/right-left.
   private void flipMajorAxis(Map<Object, RelationGeometry> nodes,
                              List<RelationEdgeGeometry> edges,
                              boolean horizontal)
   {
      double bound = horizontal
         ? nodes.values().stream()
            .mapToDouble(v -> v.getMxCell().getGeometry().getX()
                            + v.getMxCell().getGeometry().getWidth())
            .max().orElse(0)
         : nodes.values().stream()
            .mapToDouble(v -> v.getMxCell().getGeometry().getY()
                            + v.getMxCell().getGeometry().getHeight())
            .max().orElse(0);

      for(RelationGeometry node : nodes.values()) {
         mxGeometry geo = node.getMxCell().getGeometry();

         if(horizontal) {
            geo.setX(bound - geo.getX() - geo.getWidth());
         }
         else {
            geo.setY(bound - geo.getY() - geo.getHeight());
         }
      }

      for(RelationEdgeGeometry edge : edges) {
         mxGeometry geo = edge.getEdge().getGeometry();

         // The edge's visible path is determined by its endpoint nodes and the
         // waypoints below; the geometry's own x/y is not a bounding-box corner,
         // so no width/height compensation is needed here. Mirrors the existing
         // flipY(), which transforms edge geometries the same way.
         if(horizontal) {
            geo.setX(bound - geo.getX());
         }
         else {
            geo.setY(bound - geo.getY());
         }

         List<mxPoint> points = geo.getPoints();

         if(points != null) {
            for(mxPoint p : points) {
               if(horizontal) {
                  p.setX(bound - p.getX());
               }
               else {
                  p.setY(bound - p.getY());
               }
            }
         }
      }
   }

   // flip the Y so root is on top.
   // (also mxGraph use top-left as origin while we use bottom-left).
   private void flipY(GGraph graph) {
      if(layoutSize == null) {
         return;
      }

      AffineTransform trans = new AffineTransform();
      trans.scale(1, -1);
      trans.translate(0, -layoutSize.getHeight());

      for(int i = 0; i < graph.getGeometryCount(); i++) {
         Geometry gobj = graph.getGeometry(i);

         if(gobj instanceof RelationGeometry) {
            ((RelationGeometry) gobj).getMxCell().getGeometry().transformPosition(trans);
         }
         else if(gobj instanceof RelationEdgeGeometry) {
            ((RelationEdgeGeometry) gobj).getEdge().getGeometry().transformPosition(trans);
         }
      }
   }

   private RelationEdgeGeometry createEdgeGeometry(
      GGraph graph, VisualModel vmodel, DataSet data, mxGraph mxgraph, Object mxroot,
      int i, int sidx, String edgeId, RelationGeometry fromNode, RelationGeometry toNode)
   {
      RelationEdgeGeometry edgeGeometry = new RelationEdgeGeometry(this, graph, fromDim,
                                                                   sidx, vmodel);

      mxCell edge = (mxCell) mxgraph.insertEdge(mxroot, edgeId, null, fromNode.getMxCell(),
                                                toNode.getMxCell());
      edgeGeometry.setEdge(edge);
      edgeGeometry.setRowIndex(getRootRowIndex(data, i));
      return edgeGeometry;
   }

   private void prepareLayout(GGraph graph) {
      graph.sortGeometries();

      if(!isLabelInside()) {
         for(int i = 0; i < graph.getGeometryCount(); i++) {
            Geometry gobj = graph.getGeometry(i);

            if(gobj instanceof RelationGeometry) {
               setOuterSize((RelationGeometry) gobj);
            }
         }
      }
   }

   // set the outer bounds to consider label overlapping.
   private void setOuterSize(RelationGeometry gobj) {
      VOText vtext = new VOText(gobj.getText(), null, gobj.getVar(), null, -1, gobj);
      Rectangle cellbox = gobj.getMxCell().getGeometry().getRectangle();
      double prefw = vtext.getPreferredWidth();
      double prefh = vtext.getPreferredHeight();

      switch(getLabelPlacement()) {
      case GraphConstants.TOP:
      case GraphConstants.BOTTOM:
         gobj.getMxCell().getGeometry().setOuterWidth(Math.max(prefw, cellbox.width));
         gobj.getMxCell().getGeometry().setOuterHeight(prefh + cellbox.height);
         break;
      case GraphConstants.LEFT:
      case GraphConstants.RIGHT:
         gobj.getMxCell().getGeometry().setOuterWidth(prefw + cellbox.width);
         gobj.getMxCell().getGeometry().setOuterHeight(Math.max(prefh, cellbox.height));
      }
   }

   public boolean isLabelInside() {
      return getLabelPlacement() == GraphConstants.AUTO ||
         getLabelPlacement() == GraphConstants.CENTER;
   }

   private void setNodeSize(RelationGeometry fromNode, double size) {
      if(isLabelInside()) {
         fromNode.setCellSize(nodeWidth * widthRatio + size * 4,
                              nodeHeight * heightRatio + Math.max(0, size - 1) * 3);
      }
      else {
         fromNode.setCellSize(nodeWidth + size, nodeHeight + size);
      }
   }

   private String getId(Object obj, int row, DataSet data, String dim) {
      // differentiate between null and "null"
      if(obj == null) {
         return "null";
      }

      Format fmt = data instanceof AttributeDataSet
         ? ((AttributeDataSet) data).getFormat(dim, row) : null;

      try {
         return (fmt != null ? fmt.format(obj) : obj) + "_id";
      }
      catch(Exception ex) {
         return obj + "_id";
      }
   }

   private RelationGeometry createGeometry(String id, mxGraph mxgraph,
                                           GGraph graph, VisualModel vmodel, Object obj,
                                           int row, int sidx, DataSet data, String dim)
   {
      RelationGeometry gobj = null;

      Object root = mxgraph.getDefaultParent();
      double vertexWidth = isLabelInside() ? this.nodeWidth * widthRatio : this.nodeWidth;
      double vertexHeight = isLabelInside() ? this.nodeHeight * heightRatio : this.nodeHeight;
      mxCell node = (mxCell) mxgraph.insertVertex(root, id, obj, 0, 0, vertexWidth, vertexHeight);
      gobj = new RelationGeometry(this, graph, dim, sidx, vmodel, node);

      gobj.setSubRowIndex(sidx);
      gobj.setRowIndex(getRootRowIndex(data, row));
      gobj.setColIndex(getRootColIndex(data, dim));

      return gobj;
   }

   // sort data by tree dimensions
   @Override
   public SortedDataSet sortData(DataSet data, GGraph graph) {
      SortedDataSet sdata = super.sortData(data, graph);

      if(sdata == null) {
         sdata = createSortedDataSet(data, getSourceDim(), getTargetDim());
      }
      else {
         sdata.addSortColumn(getSourceDim(), false);
         sdata.addSortColumn(getTargetDim(), false);
      }

      return sdata;
   }

   /**
    * Resolve the field a color frame is bound to, or {@code null} if the frame has no
    * bound field (e.g. a plain {@code StaticColorFrame}) or the field isn't present in
    * the data being processed (e.g. a brushed/derived dataset missing the column). Used
    * by {@link #findRepresentativeRows} as the (optional) tie-break field -- a
    * {@code null} return makes the tie-break step of that method a no-op. (76417)
    */
   private String resolveTieField(ColorFrame frame, DataSet data) {
      if(frame == null) {
         return null;
      }

      String field = frame.getField();
      return field == null || data.indexOfHeader(field) < 0 ? null : field;
   }

   /**
    * Determine, for each distinct value of {@code groupDim} (identified the same way node
    * identity is -- via {@link #getId}, to stay consistent with the {@code nodes} map keys
    * in {@link #createGeometry}), which row is that group's "representative row" -- the
    * row whose value should drive the node's color lookup (see
    * {@code RelationGeometry.getColor()}/{@code getSubRowIndex()}).
    * <p>
    * This replaces the previous approach of adding the color field(s) as extra descending
    * sort columns on top of {@code [sourceDim, targetDim]}: that approach applied a single,
    * shared tie-break to both root and leaf nodes, which is wrong whenever the general
    * Color frame and the Node Color frame are bound to different fields, since
    * {@code RelationGeometry.getColor()} consults a different frame depending on node type
    * (76417 code review finding). Computing independent maps -- one per node type, each
    * using only its own color-driving field -- fixes that.
    * <p>
    * Selection rule, in a single linear scan over {@code data} (the same [sourceDim,
    * targetDim]-sorted view {@link #createGeometry} already iterates, so the fallback
    * order below matches this element's pre-existing, already-verified behavior):
    * <ol>
    *   <li>The first row seen for a given group id is the initial candidate.</li>
    *   <li>If {@code rankField} is non-null, a later row is eligible only if its
    *       {@code rankField} value equals the first row's. For root nodes it is the target
    *       dimension ("earliest target wins" -- a root fans out across many target values,
    *       and only the earliest-target subgroup is eligible to be its representative row).
    *       For leaf nodes it is the source dimension: a leaf with several parents is drawn
    *       under its first displayed parent, so only rows under that parent are eligible
    *       (78519). "Earliest" means first in the sorted (display) order, which follows the
    *       dataset's own comparators (sort by value, descending, manual order, original
    *       order for brushing), not the natural order, so the first row seen is never
    *       replaced by a row with a different rank value (78457).</li>
    *   <li>Among rows with that same {@code rankField} value (or, when {@code rankField}
    *       is null, among *all* rows sharing the group id), a later row whose
    *       {@code tieField} value is smaller (via {@link DefaultComparator}'s natural
    *       ordering, not the field's display order) than the current candidate's replaces
    *       it, so the node takes the first row with the color field ascending (78519). An
    *       equal value never replaces the candidate, and a null value never replaces a
    *       non-null one.</li>
    *   <li>If {@code tieField} is null (see {@link #resolveTieField}), step 3 never fires,
    *       so the first row at the winning rank keeps its position -- an exact no-op match
    *       for the pre-fix, order-dependent selection when there is no color field to
    *       tie-break on.</li>
    * </ol>
    * If {@code nullSizeField} is non-null, a row whose {@code nullSizeField} value is null
    * is skipped before any of the steps above, so it can neither be the first row nor set
    * the rank. This is the same rule the To-node loop uses to skip rows it doesn't draw a
    * leaf from (78569). A group with no eligible row has no entry, and the caller falls
    * back to its own row.
    */
   private Map<String, Integer> findRepresentativeRows(
      DataSet data, SortedDataSet sdata, String groupDim, String rankField, String tieField,
      String nullSizeField)
   {
      Map<String, Integer> result = new HashMap<>();
      Map<String, Object> ranks = new HashMap<>();
      Map<String, Object> tieValues = new HashMap<>();
      DefaultComparator comp = new DefaultComparator();
      int max = getEndRow(data);

      for(int i = getStartRow(data); i < max; i++) {
         if(!isAccepted(data, i)) {
            continue;
         }

         if(nullSizeField != null && data.getData(nullSizeField, i) == null) {
            continue;
         }

         Object groupVal = data.getData(groupDim, i);
         String id = getId(groupVal, i, data, groupDim);
         int sidx = sdata == null ? i : sdata.getBaseRow(i);

         if(!result.containsKey(id)) {
            result.put(id, sidx);

            if(rankField != null) {
               ranks.put(id, data.getData(rankField, i));
            }

            if(tieField != null) {
               tieValues.put(id, data.getData(tieField, i));
            }

            continue;
         }

         // the data is sorted with the dataset's own comparators (e.g. sort by value), so the
         // first row seen already has the earliest rank value in display order. only later
         // rows with that same rank value compete in the tie-break below. don't use the
         // dataset's comparator here, it may tie distinct values (e.g. equal sums). (78457)
         if(rankField != null && comp.compare(data.getData(rankField, i), ranks.get(id)) != 0) {
            continue;
         }

         if(tieField != null) {
            Object newTie = data.getData(tieField, i);
            Object oldTie = tieValues.get(id);

            // smallest value wins (78519). null sorts first, so keep it from replacing a value
            if(newTie != null && (oldTie == null || comp.compare(newTie, oldTie) < 0)) {
               result.put(id, sidx);
               tieValues.put(id, newTie);
            }
         }
      }

      return result;
   }

   @Override
   public boolean supportsOverlay() {
      return true;
   }

   /**
    * Get the vertex width (without size scale).
    */
   public int getNodeWidth() {
      return nodeWidth;
   }

   /**
    * Set the vertex width (without size scale).
    */
   public void setNodeWidth(int nodeWidth) {
      this.nodeWidth = nodeWidth;
   }

   /**
    * Get the vertex height.
    */
   public int getNodeHeight() {
      return nodeHeight;
   }

   /**
    * Set the vertex height.
    */
   public void setNodeHeight(int nodeHeight) {
      this.nodeHeight = nodeHeight;
   }

   public double getWidthRatio() {
      return widthRatio;
   }

   public void setWidthRatio(double widthRatio) {
      this.widthRatio = widthRatio;
   }

   public double getHeightRatio() {
      return heightRatio;
   }

   public void setHeightRatio(double heightRatio) {
      this.heightRatio = heightRatio;
   }

   /**
    * Whether edges should be drawn as smooth curves (currently only honored for Algorithm.CIRCLE).
    */
   public boolean isSmoothEdges() {
      return smoothEdges;
   }

   public void setSmoothEdges(boolean smoothEdges) {
      this.smoothEdges = smoothEdges;
   }

   /**
    * Whether to lay out inside the plot box (circle, network, tree). Off keeps the layout
    * in the layout size.
    */
   public boolean isPlotFit() {
      return plotFit;
   }

   public void setPlotFit(boolean plotFit) {
      this.plotFit = plotFit;
   }

   /**
    * Get the box the last createGeometry laid out in, or null if it used no box. A deferred
    * layout keeps the box it would have used.
    */
   public Dimension2D getLaidOutBox() {
      return laidOutBox;
   }

   /**
    * Check whether the last createGeometry left its nodes unplaced because the plot box was
    * not known yet. The coordinate then asks for a replot, which lays them out.
    * @hidden
    */
   public boolean isLayoutDeferred() {
      return layoutDeferred;
   }

   /**
    * Centroid of all node positions after layout, in graph coordinates. Populated by mxLayout()
    * and consumed by RelationEdgeGeometry to bend curves toward the ring centre. Null until
    * layout runs.
    */
   public Point2D getLayoutCenter() {
      return layoutCenter;
   }

   /**
    * Radius of the node ring after circular layout, in graph coordinates. Populated by mxLayout()
    * for Algorithm.CIRCLE only; 0 for all other algorithms.
    */
   public double getLayoutRadius() {
      return layoutRadius;
   }

   /**
    * Configure a shape to be drawn as a border ring around the layout. The shape is drawn in
    * graph coordinates using {@code gshape.getShape(cx-r, cy-r, 2r, 2r)} and scales correctly
    * with the chart. Pass {@code null} for {@code gshape} to remove a previously-set border;
    * {@code null} color falls back to the default line color, {@code null} line falls back to
    * {@link inetsoft.graph.GraphConstants#THIN_LINE}.
    * <p>
    * Only symmetric shapes (e.g. {@link GShape#CIRCLE}) are visually meaningful here; a
    * non-symmetric shape is centered on the layout centroid but will not follow the node
    * positions.
    */
   public void addShapeBorder(GShape gshape, Color color, GLine line) {
      this.shapeBorderShape = gshape;
      this.shapeBorderColor = color;
      this.shapeBorderLine = line;
   }

   /**
    * Set the color frame for getting the color aesthetic for nodes.
    */
   public void setNodeColorFrame(ColorFrame colors) {
      this.nodeColors = colors;
   }

   /**
    * Get the color frame for getting the color aesthetic for nodes.
    */
   public ColorFrame getNodeColorFrame() {
      return nodeColors;
   }

   /**
    * Set the size frame for getting the size aesthetic for nodes.
    */
   public void setNodeSizeFrame(SizeFrame sizes) {
      this.nodeSizes = sizes;
   }

   /**
    * Get the size frame for getting the size aesthetic for nodes.
    */
   public SizeFrame getNodeSizeFrame() {
      return nodeSizes;
   }

   @Override
   public VisualFrame[] getVisualFrames() {
      List<VisualFrame> list = new ArrayList<>();
      list.add(nodeColors);
      list.add(nodeSizes);
      list.addAll(Arrays.asList(super.getVisualFrames()));
      return list.toArray(new VisualFrame[0]);
   }

   /**
    * Set the size to layout graph. It is the 'default' size where the graph will tried to
    * be fitted into. The actual size may be larger or smaller.
    */
   public void setLayoutSize(Dimension size) {
      this.layoutSize = size != null ? size : new Dimension(200, 200);
   }

   /**
    * Get the size to layout graph.
    */
   public Dimension getLayoutSize() {
      return layoutSize;
   }

   /**
    * Get the node fill color.
    */
   public Color getFillColor() {
      return fillColor;
   }

   /**
    * Set the node fill color.
    */
   public void setFillColor(Color fillColor) {
      this.fillColor = fillColor;
   }

   private void scaleGeometries(GGraph graph) {
      AffineTransform trans = AffineTransform.getScaleInstance(widthRatio, heightRatio);

      for(int i = 0; i < graph.getGeometryCount(); i++) {
         Geometry gobj = graph.getGeometry(i);

         if(gobj instanceof RelationGeometry) {
            ((RelationGeometry) gobj).getMxCell().getGeometry().transformPosition(trans);
         }
         else if(gobj instanceof RelationEdgeGeometry) {
            ((RelationEdgeGeometry) gobj).getEdge().getGeometry().transformPosition(trans);
         }
      }
   }

   @Override
   public ColorFrame getSharedColorFrame(VisualFrame frame) {
      // node size should only use node color frame
      if(frame == nodeSizes) {
         ColorFrame edgeColors = getColorFrame();

         // if edge color is defined and is same as node color, don't share the color frame
         // so a color legend will be shown for the edge. (57573)
         if(nodeColors != null && edgeColors != null &&
            nodeColors.getShareId().equals(edgeColors.getShareId()) &&
            edgeColors.getLegendSpec().isVisible())
         {
            return null;
         }

         // don't share color if color is (only) defined for node, and (same) size is defined for
         // both edge and node. (57599)
         if(getSizeFrame() != null && nodeSizes != null &&
            nodeSizes.getField() != null &&
            nodeSizes.getShareId().equals(getSizeFrame().getShareId()) &&
            (getColorFrame() == null || getColorFrame() instanceof StaticColorFrame))
         {
            return null;
         }

         boolean edgeSizeSame = getSizeFrame() != null &&
            getSizeFrame().getShareId().equals(nodeSizes.getShareId());

         // if edge size bound to the same field as node size, we should check for edge
         // size shared color frame if node size frame don't have a shared color. (59817)
         if(!edgeSizeSame) {
            return nodeColors;
         }
      }

      // other (line/size) frames use edge color frame.
      ColorFrame shared = super.getSharedColorFrame(frame);

      // don't share brushing/highlight color frames. (57627)
      if(shared instanceof CompositeColorFrame) {
         return null;
      }

      // if node color is defined and is same as line color, don't share the color frame
      // so a color legend will be shown for the node. (57546)
      if(shared != null && nodeColors != null &&
         shared.getShareId().equals(nodeColors.getShareId()) &&
         nodeColors.getLegendSpec().isVisible())
      {
         return null;
      }

      // don't share color if color is (only) defined for edge, and (same) size is defined for
      // both edge and node. (57525, 57582)
      if(shared != null && getSizeFrame() != null && nodeSizes != null &&
         nodeSizes.getField() != null &&
         nodeSizes.getShareId().equals(getSizeFrame().getShareId()) &&
         (nodeColors == null || nodeColors instanceof StaticColorFrame))
      {
         return null;
      }

      return shared;
   }

   /**
    * Check if aesthetic binding should be applied to source node.
    */
   public boolean isApplyAestheticsToSource() {
      return applyAestheticsToSource;
   }

   /**
    * Set if aesthetic binding should be applied to source node.
    */
   public void setApplyAestheticsToSource(boolean applyAestheticsToSource) {
      this.applyAestheticsToSource = applyAestheticsToSource;
   }

   /**
    * Get the corner radius fraction for node rounding (0 = sharp, 0.5 = pill).
    */
   @TernMethod
   public double getNodeCornerRadius() {
      return nodeCornerRadius;
   }

   /**
    * Set the corner radius fraction for node rounding.
    * @param nodeCornerRadius fraction in [0, 0.5]; 0 disables rounding.
    */
   @TernMethod
   public void setNodeCornerRadius(double nodeCornerRadius) {
      this.nodeCornerRadius = Math.max(0, Math.min(0.5, nodeCornerRadius));
   }

   /**
    * Check whether a rounded node's corner is kept at least 2px (or a quarter of a smaller
    * node).
    */
   public boolean isCornerFloor() {
      return cornerFloor;
   }

   /**
    * Set whether a rounded node's corner is kept at least 2px (or a quarter of a smaller
    * node).
    */
   public void setCornerFloor(boolean cornerFloor) {
      this.cornerFloor = cornerFloor;
   }

   /**
    * Check if the tree layout is horizontal (root on left, children to the right).
    */
   public boolean isHorizontal() {
      return horizontal;
   }

   /**
    * Set if the tree layout is horizontal. Only honored by the COMPACT_TREE algorithm.
    */
   public void setHorizontal(boolean horizontal) {
      this.horizontal = horizontal;
   }

   /**
    * Check if the tree orientation is chosen by the layout. When set (and the tree is fitted
    * to the plot) the vertical layout is kept unless it overflows the plot and the horizontal
    * layout overflows less. The input is kept apart from the resolved orientation.
    */
   public boolean isTreeLayoutAuto() {
      return treeLayoutAuto;
   }

   /**
    * Set if the tree orientation is chosen by the layout. Only honored by the COMPACT_TREE
    * algorithm when the layout follows the plot box (plotFit).
    */
   public void setTreeLayoutAuto(boolean treeLayoutAuto) {
      this.treeLayoutAuto = treeLayoutAuto;
   }

   /**
    * Check if the tree is laid out horizontally after resolving the AUTO input. This is the
    * orientation the last layout used, and differs from {@link #isHorizontal()} only for AUTO.
    * @hidden
    */
   public boolean isResolvedHorizontal() {
      return treeLayoutAuto ? autoHorizontal : horizontal;
   }

   /**
    * Check if the layout is flipped 180° on the major axis after layout
    * (bottom-to-top when vertical, right-to-left when horizontal).
    */
   public boolean isFlipped() {
      return flipped;
   }

   /**
    * Set if the layout should be flipped 180° on the major axis after layout.
    */
   public void setFlipped(boolean flipped) {
      this.flipped = flipped;
   }

   /**
    * Get the GShape used to render nodes. When null the default rectangular rendering is used.
    */
   @TernMethod
   public GShape getNodeShape() {
      return nodeShape;
   }

   /**
    * Set the GShape used to render nodes. When set, overrides the default rectangular
    * rendering and the nodeCornerRadius setting is ignored. Only the geometric outline
    * from {@link GShape#getShape} is used; GShape fill/line-colour properties (fillcolor,
    * linecolor, lineStyle, fill flag) are ignored — node colours are controlled by the
    * element's fill colour, border colour, and colour frame. Shapes with custom paint
    * logic (e.g. ImageShape) will not render their image. Note: GShape.NIL returns null
    * from getShape() and will fall back to the default rectangular rendering.
    * @param nodeShape the shape to use, or null to restore default behaviour.
    */
   @TernMethod
   public void setNodeShape(GShape nodeShape) {
      this.nodeShape = nodeShape;
   }

   /**
    * Tint node boxes instead of filling them solid.
    * @param alpha the share of the node colour in the fill, 0 for solid boxes.
    * @param backdrop the colour the node colour is blended over.
    */
   public void setBoxTint(double alpha, Color backdrop) {
      this.boxTintAlpha = alpha;
      this.boxTintBackdrop = backdrop;
   }

   /**
    * Get the share of the node colour in a tinted box fill, 0 for solid boxes.
    */
   public double getBoxTintAlpha() {
      return boxTintAlpha;
   }

   /**
    * Get the colour a tinted box fill is blended over.
    */
   public Color getBoxTintBackdrop() {
      return boxTintBackdrop;
   }

   /**
    * Set the colour of labels drawn inside tinted boxes, null for the automatic colour.
    */
   public void setBoxInk(Color boxInk) {
      this.boxInk = boxInk;
   }

   /**
    * Get the colour of labels drawn inside tinted boxes.
    */
   public Color getBoxInk() {
      return boxInk;
   }

   /**
    * Set the card colour the box behind a label outside its node falls back to. The box takes the
    * colour painted behind the plot, or this card colour where the plot paints none, opaque.
    * @param card the card colour, null for a white box at 0.8.
    */
   public void setLabelBoxFallback(Color card) {
      this.labelBoxFallback = card;
   }

   /**
    * Get the card colour the box behind a label outside its node falls back to, null for a white
    * box at 0.8.
    */
   public Color getLabelBoxFallback() {
      return labelBoxFallback;
   }

   @Override
   public boolean equalsContent(Object obj) {
      if(!super.equalsContent(obj)) {
         return false;
      }

      if(obj instanceof RelationElement) {
         RelationElement elem = (RelationElement) obj;
         return Objects.equals(fromDim, elem.fromDim) && Objects.equals(toDim, elem.toDim) &&
            this.algorithm == elem.algorithm && widthRatio == elem.widthRatio &&
            heightRatio == elem.heightRatio &&
            applyAestheticsToSource == elem.applyAestheticsToSource &&
            nodeCornerRadius == elem.nodeCornerRadius &&
            cornerFloor == elem.cornerFloor &&
            smoothEdges == elem.smoothEdges &&
            plotFit == elem.plotFit &&
            horizontal == elem.horizontal &&
            treeLayoutAuto == elem.treeLayoutAuto &&
            flipped == elem.flipped &&
            Objects.equals(nodeShape, elem.nodeShape) &&
            boxTintAlpha == elem.boxTintAlpha &&
            Objects.equals(boxTintBackdrop, elem.boxTintBackdrop) &&
            Objects.equals(boxInk, elem.boxInk) &&
            Objects.equals(labelBoxFallback, elem.labelBoxFallback) &&
            Objects.equals(nodeColors, elem.nodeColors) &&
            Objects.equals(nodeSizes, elem.nodeSizes) &&
            Objects.equals(layoutSize, elem.layoutSize) &&
            Objects.equals(fillColor, elem.fillColor) &&
            Objects.equals(shapeBorderShape, elem.shapeBorderShape) &&
            Objects.equals(shapeBorderColor, elem.shapeBorderColor) &&
            Objects.equals(shapeBorderLine, elem.shapeBorderLine);
      }

      return false;
   }

   /**
    * Default vertex width.
    */
   public static final int VERTEX_WIDTH = 40;
   /**
    * Default vertex height.
    */
   public static final int VERTEX_HEIGHT = 30;

   private int nodeWidth = VERTEX_WIDTH;
   private int nodeHeight = VERTEX_HEIGHT;
   private String fromDim;
   private String toDim;
   private Algorithm algorithm = Algorithm.HIERARCHICAL;
   private double widthRatio = 1;
   private double heightRatio = 1;
   private ColorFrame nodeColors;
   private SizeFrame nodeSizes;
   private Dimension layoutSize = new Dimension(200, 200);
   private Color fillColor;
   private boolean applyAestheticsToSource = false;
   private double nodeCornerRadius = 0;
   private boolean cornerFloor = false;
   private boolean smoothEdges = false;
   private boolean plotFit = false;
   private GShape shapeBorderShape;
   private Color shapeBorderColor;
   private GLine shapeBorderLine;
   private GShape nodeShape;
   private double boxTintAlpha = 0;
   private Color boxTintBackdrop;
   private Color boxInk;
   private Color labelBoxFallback;
   // derived; populated by mxLayout, not part of element identity
   private transient Point2D layoutCenter;
   private transient double layoutRadius;
   private transient Dimension2D laidOutBox;
   private transient boolean layoutDeferred;
   private boolean horizontal = false;
   // the AUTO input; never overwritten by the layout (see autoHorizontal)
   private boolean treeLayoutAuto = false;
   // derived; the orientation the last layout chose for the AUTO input
   private boolean autoHorizontal = false;
   private boolean flipped = false;

   // Bumped to 2L when shapeBorderShape/Color/Line nodeShape were added; null on deserialization = no border (safe).
   private static final long serialVersionUID = 2L;

   /**
    * Renders the configured shape border around the circular layout. The shape is created in
    * mxGraph layout space so that RelationCoord's screen transform scales it correctly.
    */
   private static final class BorderForm extends GraphForm {
      BorderForm(RelationElement elem) {
         this.elem = elem;
         setColor(elem.shapeBorderColor);
         setLine(elem.shapeBorderLine != null
            ? elem.shapeBorderLine.getStyle() : GraphConstants.THIN_LINE);
      }

      @Override
      public Visualizable createVisual(Coordinate coord) { // coord not used here; the renderer calls FormVO.transform() to apply the coordinate transform
         Point2D center = elem.getLayoutCenter();
         double radius = elem.getLayoutRadius();

         if(center == null || radius <= 0) {
            return null;
         }

         double cx = center.getX();
         double cy = center.getY();
         java.awt.Shape s = elem.shapeBorderShape.getShape(
            cx - radius, cy - radius, 2 * radius, 2 * radius);
         FormVO vo = new FormVO(this);
         vo.setShape(s);
         return vo;
      }

      private final RelationElement elem;
      private static final long serialVersionUID = 1L;
   }
   private static final String FOREST_ROOT_ID = "__graph_forest_root__";
}
