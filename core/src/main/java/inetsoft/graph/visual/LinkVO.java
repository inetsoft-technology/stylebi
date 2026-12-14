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
package inetsoft.graph.visual;

import inetsoft.graph.VGraph;
import inetsoft.graph.Visualizable;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.*;
import inetsoft.graph.internal.GDefaults;
import inetsoft.util.graphics.SVGSupport;

import java.awt.*;
import java.awt.geom.*;
import java.util.List;
import java.util.*;

/**
 * The arrow of a Gantt link, an elbow from the predecessor's bar to the successor's bar (see
 * {@link GanttLinkRouter}).
 * <p>
 * The arrow has no position of its own. Its two tasks are looked up by their task id among the
 * bars of the graph it is laid out in (the graph passed to the last {@link #layoutText}), and
 * the path is made from their current bounds each time it is asked for, so it follows the bars
 * through every layout pass and transform. No bar is kept from one graph to another (a graph
 * is cloned for some layout passes). A task with several bars spans them all, on its first
 * bar's lane; a task with no bar but a milestone is at its diamond. When a task has neither,
 * the arrow has empty bounds and paints nothing.
 *
 * @author InetSoft Technology Corp
 */
public final class LinkVO extends ElementVO {
   /**
    * Create the arrow of a link.
    */
   public LinkVO(LinkGeometry gobj) {
      super(gobj);
      // above the plot background and the axis lines, below the bars and their labels. a link
      // on the Gantt critical path is above the other links
      setZIndex(GDefaults.VO_Z_INDEX - (gobj.isCritical() ? 4 : 5));
   }

   /**
    * Check if the link is drawn as a link on the Gantt critical path.
    */
   private boolean isCritical() {
      return ((LinkGeometry) getGeometry()).isCritical();
   }

   private float getLineWidth() {
      return isCritical() ? CRITICAL_LINE_WIDTH : LINE_WIDTH;
   }

   private double getHeadLength() {
      return isCritical() ? CRITICAL_HEAD_LENGTH : HEAD_LENGTH;
   }

   private double getHeadHalfWidth() {
      return isCritical() ? CRITICAL_HEAD_HALF_WIDTH : HEAD_HALF_WIDTH;
   }

   /**
    * The arrow has no position of its own, it follows the bars.
    */
   @Override
   public void transform(Coordinate coord) {
      // do nothing
   }

   /**
    * Remember the graph the arrow is laid out in, to find its bars in.
    */
   @Override
   public void layoutText(VGraph vgraph) {
      lvgraph = vgraph;
      index = null;
      route = null;
   }

   /**
    * Find the bars of the two tasks, now that the graph is laid out.
    */
   @Override
   public void postLayoutText() {
      getPoints();
   }

   /**
    * Get the points of the arrow's path, from the predecessor's edge to the successor's edge
    * (the tip of the arrowhead), in the coordinates of {@link #getBounds()}. Empty when either
    * task is not drawn in the graph.
    */
   public List<Point2D> getPoints() {
      VGraph vgraph = lvgraph;
      TaskIndex index = getIndex(vgraph);

      if(index == null) {
         return List.of();
      }

      GanttLink link = getLink();
      Rectangle2D from = index.span(link.predecessor());
      Rectangle2D to = index.span(link.successor());

      if(from == null || to == null) {
         return List.of();
      }

      double laneGap = index.getLaneGap();
      Rectangle2D plot = vgraph.getPlotBounds();
      Route route = this.route;

      if(route == null || !route.matches(from, to, laneGap, plot)) {
         route = new Route(from, to, laneGap, plot,
                           GanttLinkRouter.route(from, to, link.type(), STUB, laneGap, plot));
         this.route = route;
      }

      return route.points;
   }

   /**
    * Get the id of the arrow: the row of its hit region and of its svg group. The arrow is not a
    * data row (it is never selected), so the id is a negative number of its own, made from the
    * root row the link is read from and its position among that row's links: below
    * {@link #LINK_ID_BASE}, apart from the data rows and from the Gantt summary bars' rows (-2,
    * -3, ...). Unique for up to 256 links per row and about eight million
    * rows; past that two arrows may share an id, which only lights them together on hover.
    */
   public int getLinkId() {
      return linkId(getRowIndex(), ((LinkGeometry) getGeometry()).getLinkIndex());
   }

   /**
    * Get the id of the arrow of a link (see {@link #getLinkId()}).
    * @param row the root row the link is read from.
    * @param index the position of the link among the row's links.
    */
   static int linkId(int row, int index) {
      long key = (long) Math.max(row, 0) * LINKS_PER_ROW + Math.max(index, 0);
      return -(LINK_ID_BASE + (int) (key % ((long) Integer.MAX_VALUE - LINK_ID_BASE)));
   }

   /**
    * Get the link drawn.
    */
   private GanttLink getLink() {
      return ((LinkGeometry) getGeometry()).getLink();
   }

   /**
    * Get the bars of the graph the arrow is laid out in, by task id. The first arrow to ask
    * builds the index for the graph and gives it to the graph's other arrows.
    */
   private TaskIndex getIndex(VGraph vgraph) {
      if(vgraph == null) {
         return null;
      }

      TaskIndex index = this.index;

      if(index == null || index.vgraph != vgraph) {
         index = new TaskIndex(vgraph);

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof LinkVO vo && vo.lvgraph == vgraph) {
               vo.index = index;
            }
         }

         this.index = index;
      }

      return index;
   }

   /**
    * Get the bounding box of the arrow, the arrowhead and the stubs included. Empty when it is
    * not drawn.
    */
   @Override
   public Rectangle2D getBounds() {
      List<Point2D> points = getPoints();

      if(points.isEmpty()) {
         return new Rectangle2D.Double();
      }

      Rectangle2D box = new Rectangle2D.Double(points.get(0).getX(), points.get(0).getY(), 0, 0);

      for(Point2D point : points) {
         box.add(point);
      }

      double grow = getHeadHalfWidth() + getLineWidth();
      return new Rectangle2D.Double(box.getX() - grow, box.getY() - grow,
                                    box.getWidth() + grow * 2, box.getHeight() + grow * 2);
   }

   /**
    * Get the area the arrow paints, the whole path with its stubs and head.
    */
   @Override
   public Rectangle2D getPaintBounds() {
      return getBounds();
   }

   /**
    * Get a thin box around each segment of the path, for the hit regions. None when the arrow
    * is not drawn.
    */
   @Override
   public Shape[] getShapes() {
      List<Point2D> points = getPoints();
      List<Shape> shapes = new ArrayList<>();

      for(int i = 1; i < points.size(); i++) {
         Point2D a = points.get(i - 1);
         Point2D b = points.get(i);
         double half = HIT_WIDTH / 2;
         shapes.add(new Rectangle2D.Double(
            Math.min(a.getX(), b.getX()) - half, Math.min(a.getY(), b.getY()) - half,
            Math.abs(a.getX() - b.getX()) + HIT_WIDTH, Math.abs(a.getY() - b.getY()) + HIT_WIDTH));
      }

      return shapes.toArray(new Shape[0]);
   }

   /**
    * Paint the arrow: the line in the link color and a filled arrowhead at the successor.
    */
   @Override
   public void paint(Graphics2D g) {
      List<Point2D> points = getPoints();

      if(points.size() < 2) {
         return;
      }

      // the arrow's svg group: its own row (that of its hit region) and its two task ids, so a
      // hover of either task's bar finds it
      SVGSupport svg = SVGSupport.isSVGContext(g) ? SVGSupport.getInstance() : null;

      if(svg != null) {
         GanttLink link = getLink();
         Map<String, String> attrs = new LinkedHashMap<>();
         attrs.put(SVGSupport.ATTR_ROW, String.valueOf(getLinkId()));
         attrs.put(SVGSupport.ATTR_COL, String.valueOf(getColIndex()));
         attrs.put(SVGSupport.ATTR_SOURCE, link.predecessor());
         attrs.put(SVGSupport.ATTR_TARGET, link.successor());
         String anchor = getAnchorFraction(points, g.getTransform(), getHeadLength(),
                                           getHeadHalfWidth());

         // the tooltip tail points at the line, not at the empty middle of an elbow's box
         if(anchor != null) {
            attrs.put(SVGSupport.ATTR_ANCHOR, anchor);
         }

         svg.beginAnnotationGroup(g, SVGSupport.ANNOTATION_LINK, attrs);
      }

      try {
         paintArrow(g, points);
      }
      finally {
         if(svg != null) {
            svg.endAnnotationGroup(g);
         }
      }
   }

   /**
    * Paint the line and the arrowhead of a path of at least two points: in the link color, or
    * bold in the critical color for a link on the Gantt critical path.
    */
   private void paintArrow(Graphics2D g, List<Point2D> points) {
      LinkElement elem = (LinkElement) ((LinkGeometry) getGeometry()).getElement();
      Color color = applyAlpha(isCritical() ? elem.getCriticalColor() : elem.getLinkColor());
      Graphics2D g2 = (Graphics2D) g.create();
      double headLength = getHeadLength();

      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setColor(color);
      g2.setStroke(new BasicStroke(getLineWidth(), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
      // the line stops at the arrowhead's base, the head ends at the bar's edge
      g2.draw(createPath(points, headLength));
      g2.fill(createHead(points, headLength, getHeadHalfWidth()));
      g2.dispose();
   }

   /**
    * Make the arrowhead of a path of at least two points: a triangle whose tip is the path's
    * last point.
    */
   private static Path2D createHead(List<Point2D> points, double length, double halfWidth) {
      Point2D tip = points.get(points.size() - 1);
      Point2D dir = getDirection(points);
      Path2D head = new Path2D.Double();
      double baseX = tip.getX() - dir.getX() * length;
      double baseY = tip.getY() - dir.getY() * length;
      head.moveTo(tip.getX(), tip.getY());
      head.lineTo(baseX - dir.getY() * halfWidth, baseY + dir.getX() * halfWidth);
      head.lineTo(baseX + dir.getY() * halfWidth, baseY - dir.getX() * halfWidth);
      head.closePath();
      return head;
   }

   /**
    * Get where the tooltip tail of an arrow points: the middle of the longest segment of its
    * path, as an x,y fraction of the device box of what the arrow draws (the line and the
    * head), in the format of {@link BarVO#getAnchorFraction}. The box centre of an elbow is
    * often empty space or a bar. Null when the path has no length or the box is empty.
    * @param points the path, at least two points.
    * @param at the transform from the path's coordinates to the device.
    */
   static String getAnchorFraction(List<Point2D> points, AffineTransform at) {
      return getAnchorFraction(points, at, HEAD_LENGTH, HEAD_HALF_WIDTH);
   }

   /**
    * Get where the tooltip tail of an arrow with a head of this size points (see
    * {@link #getAnchorFraction(List, AffineTransform)}).
    */
   private static String getAnchorFraction(List<Point2D> points, AffineTransform at,
                                           double headLength, double headHalfWidth)
   {
      Point2D a = null;
      Point2D b = null;
      double longest = 0;

      for(int i = 1; i < points.size(); i++) {
         double len = points.get(i - 1).distance(points.get(i));

         if(len > longest) {
            longest = len;
            a = points.get(i - 1);
            b = points.get(i);
         }
      }

      if(a == null) {
         return null;
      }

      Path2D drawn = createPath(points, headLength);
      drawn.append(createHead(points, headLength, headHalfWidth), false);
      Rectangle2D box = at.createTransformedShape(drawn).getBounds2D();

      if(box.getWidth() <= 0 || box.getHeight() <= 0) {
         return null;
      }

      Point2D mid = at.transform(new Point2D.Double((a.getX() + b.getX()) / 2,
                                                    (a.getY() + b.getY()) / 2), null);
      return String.format(Locale.ROOT, "%.4f,%.4f",
                           (mid.getX() - box.getX()) / box.getWidth(),
                           (mid.getY() - box.getY()) / box.getHeight());
   }

   /**
    * Make the polyline of the points, the last segment shortened by a length (when it is
    * longer than that).
    */
   private static Path2D createPath(List<Point2D> points, double shorten) {
      Path2D path = new Path2D.Double();
      int last = points.size() - 1;

      for(int i = 0; i <= last; i++) {
         Point2D pt = points.get(i);

         if(i == 0) {
            path.moveTo(pt.getX(), pt.getY());
         }
         else if(i == last && shorten > 0 && pt.distance(points.get(i - 1)) > shorten) {
            Point2D dir = getDirection(points);
            path.lineTo(pt.getX() - dir.getX() * shorten, pt.getY() - dir.getY() * shorten);
         }
         else {
            path.lineTo(pt.getX(), pt.getY());
         }
      }

      return path;
   }

   /**
    * Get the unit direction of the last segment, the one the arrow enters the successor along.
    */
   private static Point2D getDirection(List<Point2D> points) {
      Point2D tip = points.get(points.size() - 1);

      for(int i = points.size() - 2; i >= 0; i--) {
         Point2D pt = points.get(i);
         double len = pt.distance(tip);

         if(len > 0) {
            return new Point2D.Double((tip.getX() - pt.getX()) / len,
                                      (tip.getY() - pt.getY()) / len);
         }
      }

      return new Point2D.Double(1, 0);
   }

   /**
    * The arrow has no text.
    */
   @Override
   public VOText[] getVOTexts() {
      return new VOText[0];
   }

   /**
    * The arrow is never kept inside the plot: it never resizes the plot.
    */
   @Override
   public boolean isInPlot() {
      return false;
   }

   /**
    * The arrow never moves to make room.
    */
   @Override
   public boolean requiresDodge() {
      return false;
   }

   @Override
   protected double getMinWidth0() {
      return 0;
   }

   @Override
   protected double getPreferredWidth0() {
      return 0;
   }

   /**
    * A clone is for another graph: it finds its bars there, once laid out in it.
    */
   @Override
   public LinkVO clone() {
      LinkVO obj = (LinkVO) super.clone();
      obj.lvgraph = null;
      obj.index = null;
      obj.route = null;
      return obj;
   }

   /**
    * Get where a task is drawn, from the boxes of its visual objects: for bars, the union of
    * their x extents on the first bar's lane (a bar with no width counts at its x); for
    * milestones (a task with no bar), the span of the diamonds' centres on the first one's
    * lane. A box with neither width nor height (not laid out) is skipped. Null when there is
    * none.
    */
   static Rectangle2D span(List<Rectangle2D> boxes, boolean bars) {
      Rectangle2D lane = null;
      double minX = Double.MAX_VALUE;
      double maxX = -Double.MAX_VALUE;

      for(Rectangle2D box : boxes) {
         // a box with neither width nor height is not laid out, not a bar at x 0
         if(box.getWidth() <= 0 && box.getHeight() <= 0) {
            continue;
         }

         if(lane == null) {
            lane = box;
         }

         minX = Math.min(minX, bars ? box.getMinX() : box.getCenterX());
         maxX = Math.max(maxX, bars ? box.getMaxX() : box.getCenterX());
      }

      return lane == null ? null
         : new Rectangle2D.Double(minX, lane.getMinY(), maxX - minX, lane.getHeight());
   }

   /**
    * A routed path and what it was routed from, replaced as one.
    */
   private record Route(Rectangle2D from, Rectangle2D to, double laneGap, Rectangle2D plot,
                        List<Point2D> points)
   {
      boolean matches(Rectangle2D from, Rectangle2D to, double laneGap, Rectangle2D plot) {
         return this.from.equals(from) && this.to.equals(to) &&
            Double.compare(this.laneGap, laneGap) == 0 && Objects.equals(this.plot, plot);
      }
   }

   /**
    * The bars (and milestones) of a graph by task id. Only the visual objects are kept; their
    * bounds are read when a span is asked for.
    */
   private static final class TaskIndex {
      TaskIndex(VGraph vgraph) {
         this.vgraph = vgraph;

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            Visualizable visual = vgraph.getVisual(i);

            // a bar draws its task: not a baseline strip with no bar, not a summary bar and
            // not a hidden bar
            if(visual instanceof BarVO bar && bar.getZIndex() >= 0 &&
               bar.getGeometry() instanceof IntervalGeometry gobj && gobj.getTaskId() != null &&
               !gobj.isStripOnly() && !gobj.isSummary())
            {
               bars.computeIfAbsent(gobj.getTaskId(), k -> new ArrayList<>()).add(bar);
               allBars.add(bar);
            }
            else if(visual instanceof PointVO point && point.getZIndex() >= 0 &&
               point.getGeometry() instanceof PointGeometry gobj && gobj.getTaskId() != null &&
               "true".equals(gobj.getElement().getHint(PointElement.HINT_GANTT_MILESTONE)))
            {
               milestones.computeIfAbsent(gobj.getTaskId(), k -> new ArrayList<>()).add(point);
            }
         }
      }

      /**
       * Get where a task is drawn (see {@link LinkVO#span}), null when it is not drawn.
       */
      Rectangle2D span(String id) {
         List<? extends ElementVO> vos = bars.get(id);
         boolean bar = vos != null;

         if(!bar) {
            vos = milestones.get(id);
         }

         if(vos == null) {
            return null;
         }

         List<Rectangle2D> boxes = new ArrayList<>(vos.size());

         for(ElementVO vo : vos) {
            boxes.add(vo.getBounds());
         }

         return LinkVO.span(boxes, bar);
      }

      /**
       * Get the smallest space between the bars of two neighbouring lanes, NaN when the graph
       * has fewer than two lanes. Read from the bars' current bounds, again when the first or
       * the last bar has moved.
       */
      double getLaneGap() {
         if(allBars.isEmpty()) {
            return Double.NaN;
         }

         Rectangle2D first = allBars.get(0).getBounds();
         Rectangle2D last = allBars.get(allBars.size() - 1).getBounds();
         LaneGap cached = laneGap;

         if(cached == null || !cached.first.equals(first) || !cached.last.equals(last)) {
            cached = new LaneGap(first, last, computeLaneGap());
            laneGap = cached;
         }

         return cached.gap;
      }

      private double computeLaneGap() {
         List<double[]> lanes = new ArrayList<>();

         for(BarVO bar : allBars) {
            Rectangle2D box = bar.getBounds();
            lanes.add(new double[] { box.getMinY(), box.getMaxY() });
         }

         lanes.sort(Comparator.comparingDouble(lane -> lane[0]));
         double gap = Double.NaN;

         for(int i = 1; i < lanes.size(); i++) {
            double space = lanes.get(i)[0] - lanes.get(i - 1)[1];

            if(space > 0 && !(space >= gap)) {
               gap = space;
            }
         }

         return gap;
      }

      private final VGraph vgraph;
      private final Map<String, List<BarVO>> bars = new HashMap<>();
      private final Map<String, List<PointVO>> milestones = new HashMap<>();
      private final List<BarVO> allBars = new ArrayList<>();
      private volatile LaneGap laneGap;
   }

   // the lane gap and the bounds of the first and last bar it was read at
   private record LaneGap(Rectangle2D first, Rectangle2D last, double gap) {
   }

   /**
    * The arrow ids are at and below minus this (see {@link #getLinkId()}).
    */
   public static final int LINK_ID_BASE = 1_000_000;
   // the links of a row with ids of their own
   private static final int LINKS_PER_ROW = 256;
   // the length of the stubs out of and into a bar
   private static final double STUB = 8;
   private static final float LINE_WIDTH = 1.25f;
   private static final double HEAD_LENGTH = 5;
   private static final double HEAD_HALF_WIDTH = 3;
   // a link on the Gantt critical path: a bolder line with a matching head
   private static final float CRITICAL_LINE_WIDTH = 2.4f;
   private static final double CRITICAL_HEAD_LENGTH = 8;
   private static final double CRITICAL_HEAD_HALF_WIDTH = 4.5;
   // the width of a segment's hit region
   private static final double HIT_WIDTH = 5;

   // the graph the arrow is laid out in, its bars, and the last route: layout state only, made
   // again after a clone or a new layout pass
   private transient volatile VGraph lvgraph;
   private transient volatile TaskIndex index;
   private transient volatile Route route;
}
