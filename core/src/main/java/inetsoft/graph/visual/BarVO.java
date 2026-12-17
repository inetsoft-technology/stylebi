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
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.PolarCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.*;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.*;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.report.pdf.PDFDevice;
import inetsoft.util.CoreTool;
import inetsoft.util.graphics.SVGSupport;
import net.jafama.FastMath;

import java.awt.*;
import java.awt.geom.*;
import java.lang.ref.SoftReference;
import java.lang.reflect.Array;
import java.util.List;
import java.util.*;

import static inetsoft.graph.coord.Coordinate.GHEIGHT;

/**
 * This visual object represents a bar in a graphic output.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class BarVO extends ElementVO {
   /**
    * Create a visual object at 0,0 location.
    * @param coord the coordinate the visual object is plotted on.
    */
   public BarVO(Geometry gobj, Coordinate coord) {
      super(gobj);
      this.coord = coord;

      IntervalGeometry geom = (IntervalGeometry) gobj;
      IntervalElement elem = (IntervalElement) geom.getElement();
      double interval = geom.getInterval();
      Point2D loc = coord.getPosition(geom.getTuple());
      double size = geom.getSize(0);
      GShape gshape = getGShape();
      double height = coord.getIntervalSize(interval);
      double width = getBarSize(coord, size);
      Object label = geom.getText(0);

      if(height == 0 && interval == 0) {
         height = elem.getZeroHeight();
      }

      // if shape is not filled, make sure the edge is not covered by axis. (58343)
      if(gshape != null && !gshape.isFill()) {
         setZIndex(GDefaults.VO_OUTLINE_Z_INDEX);
      }

      has_border = geom.getTexture(0) != null || geom.getLine(0) != null ||
         elem.getBorderColor() != null;
      negative = height < 0;

      // a funnel stage's place from the top; the stage axis runs up the plot
      if(elem.getStageStepBase() != null && coord instanceof RectCoord rect &&
         rect.getXScale() instanceof CategoricalScale scale)
      {
         stageCount = scale.getValues().length;
         stage = stageCount - 1 - (int) Math.floor(geom.getTuple()[0]);
      }

      // one scale is null?
      if(isRect1(coord)) {
         loc = new Point2D.Double(coord.getMaxWidth() / 2, loc.getY());
      }

      shape = gshape.getShape(loc.getX(), loc.getY(), width, height);

      // leave shape at tick position if no move (for histogram)
      if((elem.getCollisionModifier() & GraphElement.MOVE_CENTER) != 0) {
         shape = GTool.centerShape(shape, true, width, height);
      }

      geomShape = shape;
      progress = geom.getProgress();
      stripOnly = geom.isStripOnly();
      summaryColor = geom.isSummary() ? geom.getSummaryColor() : null;

      // a Gantt bar's done share runs from its Start end, the end away from the base, over
      // the progress share of the whole interval. it is kept in the bar's own logic space
      // (a rect coord does not move shapes), so the fill ends at the true date even when an
      // axis bound cuts the bar off, and grows from Start on a reversed axis too. a segment
      // drawn only for its baseline strip has no bar to fill
      if(!Double.isNaN(progress) && !isPolar() && !stripOnly) {
         Rectangle2D bounds = shape.getBounds2D();
         double start = negative ? bounds.getMinY() : bounds.getMaxY();
         double done = negative ? start + progress * bounds.getHeight()
            : start - progress * bounds.getHeight();

         progressFrom = Math.min(start, done);
         progressTo = Math.max(start, done);
      }
      else {
         progress = Double.NaN;
      }

      // a Gantt bar's baseline strip spans its two baseline dates along the bar, in the bar's
      // own logic space as the done share above: it ends at the true dates even when an axis
      // bound cuts it, and runs from the right end on a reversed axis. the dates are on the
      // bar's own scale, measured from the bar's base (the last of its tuple)
      if(!Double.isNaN(geom.getBaselineFrom()) && !isPolar() && !(this instanceof Bar3DVO)) {
         double[] tuple = geom.getTuple();
         double base = tuple[tuple.length - 1];
         double from = loc.getY() + coord.getIntervalSize(geom.getBaselineFrom() - base);
         double to = loc.getY() + coord.getIntervalSize(geom.getBaselineTo() - base);

         baselineFrom = Math.min(from, to);
         baselineTo = Math.max(from, to);
      }

      // a Gantt critical path bar, and the hatch of its slack after its End: along the bar in
      // its own logic space, as the baseline strip above
      if(geom.getCriticalState() != IntervalGeometry.NONE && !stripOnly && !isPolar() &&
         !(this instanceof Bar3DVO))
      {
         criticalState = geom.getCriticalState();

         if(criticalState == IntervalGeometry.MUTED && !Double.isNaN(geom.getSlackFrom())) {
            double[] tuple = geom.getTuple();
            double base = tuple[tuple.length - 1];
            double from = loc.getY() + coord.getIntervalSize(geom.getSlackFrom() - base);
            double to = loc.getY() + coord.getIntervalSize(geom.getSlackTo() - base);

            slackFrom = Math.min(from, to);
            slackTo = Math.max(from, to);
         }
      }

      // a strip-only row has no bar to label
      if(label != null && !stripOnly) {
         Object stackLabel = null;

         if(label.getClass().isArray()) {
            int len = Array.getLength(label);

            if(len == 2 && elem.isStack() && !isPolar() &&
               // don't move label to the side for funnel.
               elem.getLabelPlacement() != GraphConstants.CENTER)
            {
               stackLabel = Array.get(label, 1);
               label = Array.get(label, 0);
            }
            else if(len == 1) {
               label = Array.get(label, 0);
            }
         }

         if(label != null) {
            if(isPolar() && elem.getLabelPlacement() == GraphConstants.CENTER) {
               vtext = new CircularVOText(label, this, getMeasureName(), coord.getDataSet(),
                                     geom.getSubRowIndex(), geom);
            }
            else if(isPolar()) {
               vtext = new ArcVOText(label, this, getMeasureName(), coord.getDataSet(),
                                     geom.getSubRowIndex(), geom);
            }
            else {
               vtext = new VOText(label, this, getMeasureName(), coord.getDataSet(),
                                  geom.getSubRowIndex(), geom);
            }

            vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
            vtext.setAlignmentY(GraphConstants.MIDDLE_ALIGNMENT);
         }

         if(stackLabel != null) {
            stackText = new VOText(stackLabel, this, getMeasureName(), coord.getDataSet(),
                                   geom.getSubRowIndex(), geom);

            stackText.setValueText(true);
            stackText.setStacked(true);
            stackText.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
            stackText.setAlignmentY(GraphConstants.TOP_ALIGNMENT);
         }

         if(elem.getTextFrame() instanceof ValueTextFrame &&
            // if text is already combined, don't apply the message format again. (61335)
            !((ValueTextFrame) elem.getTextFrame()).isTextCombined() &&
            label != null && !label.getClass().isArray())
         {
            ValueTextFrame frame = (ValueTextFrame) elem.getTextFrame();
            vtext.setTextSpec(frame.applyTextFormat(vtext.getTextSpec()));

            if(stackText != null) {
               stackText.setTextSpec(frame.applyValueFormat(stackText.getTextSpec()));
            }
         }
      }
   }

   /**
    * Transform the logic coordinate to chart coordinate.
    * @param coord the visual object's coordinate.
    */
   @Override
   public void transform(Coordinate coord) {
      Object over = overShape == null ? null : coord.transformShape(overShape);
      boolean clockwise = drawsClockwise(coord);
      shape = (Shape) explode(coord.transformShape(shape), this, over, clockwise);
      Arc2D arc = getOuterArc(shape);

      // a clockwise whole circle starts at twelve o'clock
      if(arc != null && (arc.getAngleStart() == 0 || clockwise) &&
         Math.abs(arc.getAngleExtent()) == 360)
      {
         if(vtext instanceof ArcVOText) {
            VGraph vgraph = coord.getVGraph();
            IntervalGeometry gobj = (IntervalGeometry) getGeometry();

            vgraph.removeVisual(vtext);
            vtext = new VOText(vtext.getLabel(), vtext.getElementVO(), vtext.getMeasureName(),
                               coord.getDataSet(), gobj.getSubRowIndex(), gobj);
            vgraph.addVisual(vtext);
         }
      }
   }

   /**
    * Get the shape of the bar.
    */
   protected Shape getPath() {
      return getPath0(false);
   }

   /**
    * Get the bar shape.
    * @param paint true if for painting.
    */
   Shape getPath0(boolean paint) {
      CachedShape cachedShape = this.cachedShape.get();
      Shape path0 = cachedShape != null ? cachedShape.path : null;
      AffineTransform trans0 = cachedShape != null ? cachedShape.trans : null;

      if(path0 == null || !getScreenTransform().equals(trans0)) {
         path0 = shape;
         trans0 = (AffineTransform) getScreenTransform().clone();
         Rectangle2D box = path0.getBounds2D();

         IntervalElement ielem0 = (IntervalElement) ((ElementGeometry) getGeometry()).getElement();
         boolean isFunnel = (ielem0.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0;

         // reserve 1 pt between bars (skip for funnel: seamless trapezoid edges must align)
         if(paint && box.getWidth() > 3 && getOuterArc(path0) == null && !isFunnel) {
            AffineTransform trans = new AffineTransform();
            double cx = box.getX() + box.getWidth() / 2;
            double one = 1 * GTool.getScaleFactor(trans0, 0);

            trans.translate(cx, box.getY());
            trans.scale((box.getWidth() - one) / box.getWidth(), 1);
            trans.translate(-cx, -box.getY());

            path0 = trans.createTransformedShape(path0);
            trans0.concatenate(trans);
         }

         path0 = transformShape(path0, getScreenTransform());
         double clampRef = 0;
         double slotRef = 0;

         if(isWidthClamped() && getOuterArc(path0) == null) {
            // an overlay follows the clamp of the bar it overlays
            Rectangle2D ref = overlaidBounds != null
               ? transformShape(overlaidBounds, getScreenTransform()).getBounds2D()
               : path0.getBounds2D();
            clampRef = getThickness(ref);
            slotRef = getSizeFactor();
            path0 = scaleThickness(path0, getClampRatio(clampRef, getMinBarPx(slotRef)));
         }

         // cache pre-rounding bounds for region/metadata computation
         Rectangle2D preRounding = path0.getBounds2D();
         boolean roundingApplied = false;

         double r = cornerFraction(ielem0, preRounding);
         IntervalGeometry geom = (IntervalGeometry) getGeometry();
         boolean stdOrientation = GTool.isHorizontal(getScreenTransform());
         int openDir = stdOrientation ? (negative ? 0 : 1) : (negative ? 3 : 2);
         boolean rect = !(this instanceof Bar3DVO) && getOuterArc(path0) == null && !isFunnel;

         if(r > 0 && rect) {
            roundingApplied = true;

            if(!ielem0.isStack()) {
               boolean roundAll = ielem0.isRoundAllCorners();
               path0 = buildRoundedBarShape(
                  path0.getBounds2D(), r, openDir, roundAll);
            }
            else {
               path0 = applyStackRounding(path0, geom, ielem0, r, openDir, stdOrientation);
            }
         }

         double minStep = ielem0.getMinStepPx();

         // a zero interval still draws nothing, unless the element also draws zero intervals
         // (zero height, e.g. a Gantt zero-duration tick): then the tick gets the same floor
         if(rect && minStep > 0 && (geom.getInterval() != 0 || ielem0.getZeroHeight() > 0)) {
            Rectangle2D drawn = path0.getBounds2D();

            if((stdOrientation ? drawn.getHeight() : drawn.getWidth()) < minStep) {
               Rectangle2D step = growFromBase(preRounding, minStep, openDir);
               // the step's corner comes from its own bounds, as its region's does
               path0 = r > 0
                  ? buildRoundedBarShape(step, cornerFraction(ielem0, step), openDir, true)
                  : step;
               // the region draws the grown step too
               preRounding = (Rectangle2D) step.clone();
            }
         }

         this.cachedShape = new SoftReference<>(
            new CachedShape(trans0, path0, preRounding, roundingApplied, clampRef, slotRef));
      }

      return path0;
   }

   /**
    * Paint the visual object on the graphics.
    * @param g the graphics context to use for painting.
    */
   @Override
   public void paint(Graphics2D g) {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      GraphElement elem = gobj.getElement();
      Color color = getFillColor();
      GTexture fill = gobj.getTexture(0);
      GLine line = gobj.getLine(0);
      Color borderColor = elem.getBorderColor();
      GShape shape = getGShape();
      Shape path = getPath0(true);
      Rectangle2D box = path.getBounds2D();
      boolean horizontal = GTool.isHorizontal(getScreenTransform());
      boolean fraction = horizontal && (box.getWidth() < 4.5 || box.getHeight() < 1) ||
         !horizontal && (box.getHeight() < 4.5 || box.getWidth() < 1);
      // optimization, only create new graphics for pdf, more efficient for pdf and less
      // efficient for svg
      boolean createG = g instanceof PDFDevice;

      if(createG) {
         g = (Graphics2D) g.create();
      }

      // fraction (<1) shape may not show up without antialiasing.
      // also if the bar is too narrow, no anti-alias would cause the bars to
      // appear to be different size
      double r = ((IntervalElement) elem).getCornerRadius();
      // funnel segments are trapezoids with sloped edges; without anti-aliasing the
      // diagonal sides render as jagged steps in raster exports (e.g. PNG).
      boolean isFunnel = (elem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0;
      if(getOuterArc(path) != null || fraction || (r > 0 && !(this instanceof Bar3DVO)) || isFunnel) {
         g.setRenderingHint(GHints.CURVE, "true");
      }

      Stroke ostroke = g.getStroke();
      Paint opaint = g.getPaint();

      if(criticalState != IntervalGeometry.NONE && borderColor == null) {
         // a bar of the Gantt critical path has its edge: a critical bar's is a little bolder
         if(criticalState == IntervalGeometry.MUTED) {
            borderColor = ((IntervalElement) elem).getMutedEdgeColor();
         }
         else {
            borderColor = ((IntervalElement) elem).getCriticalEdgeColor();

            if(line == null) {
               line = CRITICAL_EDGE;
            }
         }
      }

      // Only annotate SVG contexts — avoid loading Batik classes during
      // non-SVG rendering (gauges, raster images, PDF).
      SVGSupport svg = SVGSupport.isSVGContext(g) ? SVGSupport.getInstance() : null;

      if(criticalState != IntervalGeometry.NONE) {
         // the halo and the hatch under the bar, out of its svg group so the group's box (the
         // tooltip anchor's) stays the bar's. they are in a group of the bar's value label
         // instead, keyed by the bar's row and column, which the hover dim fades and lights
         // with the bar (and which fades in after the bars, as the arrows do)
         if(svg != null) {
            svg.beginAnnotationGroup(g, SVGSupport.ANNOTATION_LABEL, Map.of(
               SVGSupport.ATTR_ROW, String.valueOf(getRowIndex()),
               SVGSupport.ATTR_COL, String.valueOf(getColIndex())));
         }

         try {
            paintCriticalDecor(g, path);
         }
         finally {
            if(svg != null) {
               svg.endAnnotationGroup(g);
            }
         }
      }

      if(svg != null) {
         // GTool.isHorizontal returns true when shearX/Y==0 (no rotation = vertical chart).
         // A horizontal bar chart has a 90° rotation → shear≠0 → isHorizontal=false.
         // Bounding box aspect ratio is unreliable for stacked bars (thin segments are
         // wider than tall even in a vertical chart).
         boolean isHorizontalBar = !GTool.isHorizontal(getScreenTransform());
         Map<String, String> attrs = new HashMap<>();
         attrs.put(SVGSupport.ATTR_COL, String.valueOf(getColIndex()));
         attrs.put(SVGSupport.ATTR_ROW, String.valueOf(getRowIndex()));
         attrs.put(SVGSupport.ATTR_ORIENT, isHorizontalBar ? "h" : "v");

         String anchor = getAnchorFraction(path, g.getTransform());

         if(anchor != null) {
            attrs.put(SVGSupport.ATTR_ANCHOR, anchor);
         }

         // a Gantt bar's task, so a hover of the bar also lights its link arrows
         if(getGeometry() instanceof IntervalGeometry ig && ig.getTaskId() != null) {
            attrs.put(SVGSupport.ATTR_TASK, ig.getTaskId());
         }

         svg.beginAnnotationGroup(g, SVGSupport.ANNOTATION_BAR, attrs);
      }

      try {
         // a segment kept only for its baseline strip draws no bar
         if(!stripOnly) {
            paintBar(g, path, color, shape, fill, line, borderColor);
         }

         paintBaselineStrip(g, path);
      }
      finally {
         if(svg != null) {
            svg.endAnnotationGroup(g);
         }
      }

      if(createG) {
         g.dispose();
      }
      else {
         g.setStroke(ostroke);
         g.setPaint(opaint);
      }
   }

   // the colour the bar fills with, a funnel stage stepped toward the card
   private Color getFillColor() {
      // a summary bar is neutral, not the aesthetic color
      if(summaryColor != null) {
         return summaryColor;
      }

      ElementGeometry gobj = (ElementGeometry) getGeometry();

      // the Gantt critical path replaces the aesthetic color
      if(criticalState != IntervalGeometry.NONE) {
         IntervalElement elem = (IntervalElement) gobj.getElement();
         return criticalState == IntervalGeometry.CRITICAL ? elem.getCriticalColor()
            : elem.getMutedColor();
      }

      Color color = gobj.getColor(0);

      if(stage < 0) {
         return color;
      }

      return ((IntervalElement) gobj.getElement()).getStageColor(color, stage, stageCount);
   }

   /**
    * The colour of the part of a bar that is not done yet (a Gantt Progress): the bar colour
    * blended 70% toward white, alpha kept. A bar so light the tint would hardly differ (under
    * 24 on every channel) is blended 25% toward black instead, so the two parts stay apart.
    * @param bar the bar's colour.
    */
   public static Color progressTint(Color bar) {
      Color tint = blendToward(bar, 255, 0.7);

      if(Math.abs(tint.getRed() - bar.getRed()) < 24 &&
         Math.abs(tint.getGreen() - bar.getGreen()) < 24 &&
         Math.abs(tint.getBlue() - bar.getBlue()) < 24)
      {
         tint = blendToward(bar, 0, 0.25);
      }

      return tint;
   }

   // the colour moved the share toward the grey level target on each channel, alpha kept
   private static Color blendToward(Color color, int target, double share) {
      return new Color((int) Math.round(color.getRed() + (target - color.getRed()) * share),
                       (int) Math.round(color.getGreen() + (target - color.getGreen()) * share),
                       (int) Math.round(color.getBlue() + (target - color.getBlue()) * share),
                       color.getAlpha());
   }

   /**
    * The part of the painted bar that is done (a Gantt Progress): the done share's extent
    * along the bar, from the bar's logic space, and the whole painted bar across it.
    * @param path the painted bar.
    */
   private Shape getProgressClip(Shape path) {
      Rectangle2D bounds = shape.getBounds2D();
      Rectangle2D logic = new Rectangle2D.Double(bounds.getX(), progressFrom,
                                                 bounds.getWidth(), progressTo - progressFrom);
      Rectangle2D done = transformShape(logic, getScreenTransform()).getBounds2D();
      Rectangle2D box = path.getBounds2D();

      // with no rotation the bar runs up the screen, otherwise across it
      if(GTool.isHorizontal(getScreenTransform())) {
         double[] range = extendToBar(done.getY(), done.getMaxY(), box.getY(), box.getMaxY());
         return new Rectangle2D.Double(box.getX() - 1, range[0],
                                       box.getWidth() + 2, range[1] - range[0]);
      }

      double[] range = extendToBar(done.getX(), done.getMaxX(), box.getX(), box.getMaxX());
      return new Rectangle2D.Double(range[0], box.getY() - 1,
                                    range[1] - range[0], box.getHeight() + 2);
   }

   /**
    * Extend the done range over the end of the bar that it starts at. A clip is not anti-aliased,
    * it keeps the pixels whose centre it contains, so a bar end that is not on a pixel edge has a
    * faint anti-aliased pixel that is outside the done range and was painted in the tint of the
    * part that is not done, a light halo around the end of the bar.
    * @return the range of the done share, along the bar.
    */
   private static double[] extendToBar(double from, double to, double barFrom, double barTo) {
      if(from - barFrom < 1) {
         from = barFrom - 1;
      }

      if(barTo - to < 1) {
         to = barTo + 1;
      }

      return new double[] { from, to };
   }

   /**
    * Paint the Gantt baseline strip under the bar, in the strip's color at the bar's alpha,
    * with the bar's corners.
    * @param path the painted bar.
    */
   private void paintBaselineStrip(Graphics2D g2, Shape path) {
      Rectangle2D bar = path.getBounds2D();
      Rectangle2D strip = getStripBounds(bar);

      if(strip == null) {
         return;
      }

      IntervalElement elem = (IntervalElement) ((ElementGeometry) getGeometry()).getElement();
      // a strip-only row has no bar color to follow
      Color color = GanttBaselineStrip.color(elem.getBaselineColor(), elem.isBaselineFollowsBar(),
                                             stripOnly ? null : getFillColor());
      double r = cornerFraction(elem, bar);
      double side = Math.min(bar.getWidth(), bar.getHeight());

      g2.setColor(applyAlpha(color));
      g2.fill(GanttBaselineStrip.shape(strip, r > 0 ? Math.min(r * side, side / 2) : 0));
   }

   /**
    * The Gantt baseline strip's screen rectangle for a bar with these screen bounds: across the
    * bar's dates in its free space below it (left of a bar that runs up the screen),
    * after the gap. Null when the bar has no baseline or the strip does not fit in the lane.
    * @param bar the bar's screen bounds.
    */
   private Rectangle2D getStripBounds(Rectangle2D bar) {
      if(Double.isNaN(baselineFrom)) {
         return null;
      }

      AffineTransform screen = getScreenTransform();
      // with no rotation the bar runs up the screen, otherwise across it
      boolean across = !GTool.isHorizontal(screen);
      double height = GanttBaselineStrip.fit(across ? bar.getHeight() : bar.getWidth(),
                                             getSizeFactor());

      if(height <= 0) {
         return null;
      }

      Rectangle2D logic = shape.getBounds2D();
      Rectangle2D dates = transformShape(new Rectangle2D.Double(
         logic.getX(), baselineFrom, logic.getWidth(), baselineTo - baselineFrom), screen)
         .getBounds2D();
      double min = GanttBaselineStrip.MIN_LENGTH_PX;
      double gap = GanttBaselineStrip.GAP_PX;

      if(across) {
         double length = Math.max(min, dates.getWidth());
         return new Rectangle2D.Double(dates.getCenterX() - length / 2,
                                       bar.getMinY() - gap - height, length, height);
      }

      double length = Math.max(min, dates.getHeight());
      return new Rectangle2D.Double(bar.getMinX() - gap - height,
                                    dates.getCenterY() - length / 2, height, length);
   }

   /**
    * Get the screen bounds of the Gantt baseline strip, null when none is drawn.
    */
   public Rectangle2D getBaselineStripBounds() {
      return getStripBounds(getPath().getBounds2D());
   }

   /**
    * Paint what the Gantt critical path draws under a bar: a dashed halo in the critical color
    * a few pixels outside a critical bar, with a faint fill; the slack hatch after a muted bar.
    * Neither changes the bar's bounds or hit area.
    * @param path the painted bar.
    */
   private void paintCriticalDecor(Graphics2D g, Shape path) {
      IntervalElement elem = (IntervalElement) ((ElementGeometry) getGeometry()).getElement();
      Rectangle2D bar = path.getBounds2D();
      Graphics2D g2 = (Graphics2D) g.create();

      try {
         g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

         if(criticalState == IntervalGeometry.CRITICAL) {
            Color color = elem.getCriticalColor();
            Shape halo = getHaloShape(bar);
            Rectangle2D clip = getHaloClip(g2);

            if(clip != null) {
               g2.setClip(clip);
            }

            // a little stronger on a dark theme, whose muted bars are dark
            double share = isDark(elem.getMutedColor()) ? HALO_DARK_ALPHA : HALO_ALPHA;

            g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(),
                                  (int) Math.round(color.getAlpha() * share * getAlphaHint())));
            g2.fill(halo);
            g2.setColor(applyAlpha(color));
            g2.setStroke(new BasicStroke(HALO_LINE_WIDTH, BasicStroke.CAP_BUTT,
                                         BasicStroke.JOIN_ROUND, 10, HALO_DASH, 0));
            g2.draw(halo);
         }
         else {
            Rectangle2D hatch = getHatchBounds(bar);

            if(hatch != null) {
               paintHatch(g2, hatch, applyAlpha(elem.getHatchColor()));
            }
         }
      }
      finally {
         g2.dispose();
      }
   }

   /**
    * Paint the slack hatch: 45 degree lines in a rounded rectangle, with a dashed edge.
    */
   private static void paintHatch(Graphics2D g2, Rectangle2D hatch, Color color) {
      double arc = Math.min(HATCH_CORNER * 2, Math.min(hatch.getWidth(), hatch.getHeight()));
      Shape shape = new RoundRectangle2D.Double(hatch.getX(), hatch.getY(), hatch.getWidth(),
                                                hatch.getHeight(), arc, arc);
      Shape clip = g2.getClip();
      double height = hatch.getHeight();
      // the lines are HATCH_SPACING apart, on a grid shared by every hatch
      double step = HATCH_SPACING * Math.sqrt(2);
      double x0 = Math.floor((hatch.getMinX() - height) / step) * step;

      g2.setColor(color);
      g2.clip(shape);
      g2.setStroke(new BasicStroke(HATCH_LINE_WIDTH));

      for(double x = x0; x < hatch.getMaxX(); x += step) {
         g2.draw(new Line2D.Double(x, hatch.getMinY(), x + height, hatch.getMaxY()));
      }

      g2.setClip(clip);
      g2.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10,
                                   HATCH_DASH, 0));
      g2.draw(shape);
   }

   /**
    * The clip of a critical bar's halo: the graph clips its bars to the plot (see
    * VGraph.paintVisualizables), which would cut the halo of a bar at the plot's edge, so the
    * clip is widened by the halo's reach on each side where it is the plot's edge. A side the
    * clip cuts inside the plot (a tile or a viewport) is kept. Null to keep the clip as it is.
    */
   private Rectangle2D getHaloClip(Graphics2D g) {
      VGraph vgraph = lvgraph;
      Rectangle2D plot = vgraph == null ? null : vgraph.getPlotBounds();
      Rectangle clip = g.getClipBounds();

      if(plot == null || clip == null) {
         return null;
      }

      // the plot clip, one wider and higher so a border line is not cut
      Rectangle2D pclip = new Rectangle2D.Double(plot.getX(), plot.getY(),
                                                 plot.getWidth() + 1, plot.getHeight() + 1);
      double reach = HALO_GAP + HALO_LINE_WIDTH + 1;
      double x0 = clip.getMinX();
      double y0 = clip.getMinY();
      double x1 = clip.getMaxX();
      double y1 = clip.getMaxY();

      // the clip bounds are whole pixels around the plot clip's
      x0 = Math.abs(x0 - pclip.getMinX()) < 1.5 ? pclip.getMinX() - reach : x0;
      y0 = Math.abs(y0 - pclip.getMinY()) < 1.5 ? pclip.getMinY() - reach : y0;
      x1 = Math.abs(x1 - pclip.getMaxX()) < 1.5 ? pclip.getMaxX() + reach : x1;
      y1 = Math.abs(y1 - pclip.getMaxY()) < 1.5 ? pclip.getMaxY() + reach : y1;

      return x1 > x0 && y1 > y0 ? new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0) : null;
   }

   /**
    * The halo of a critical bar with these screen bounds.
    */
   private static Shape getHaloShape(Rectangle2D bar) {
      return new RoundRectangle2D.Double(bar.getX() - HALO_GAP, bar.getY() - HALO_GAP,
                                         bar.getWidth() + HALO_GAP * 2,
                                         bar.getHeight() + HALO_GAP * 2,
                                         HALO_CORNER * 2, HALO_CORNER * 2);
   }

   /**
    * The screen rectangle of the slack hatch of a bar with these screen bounds: across the
    * bar's thickness, from its End for its slack, clipped to the plot. Null when there is none.
    */
   private Rectangle2D getHatchBounds(Rectangle2D bar) {
      if(Double.isNaN(slackFrom)) {
         return null;
      }

      AffineTransform screen = getScreenTransform();
      // with no rotation the bar runs up the screen, otherwise across it
      boolean across = !GTool.isHorizontal(screen);
      Rectangle2D logic = shape.getBounds2D();
      Rectangle2D dates = transformShape(new Rectangle2D.Double(
         logic.getX(), slackFrom, logic.getWidth(), slackTo - slackFrom), screen).getBounds2D();
      Rectangle2D hatch = across
         ? new Rectangle2D.Double(dates.getX(), bar.getY(), dates.getWidth(), bar.getHeight())
         : new Rectangle2D.Double(bar.getX(), dates.getY(), bar.getWidth(), dates.getHeight());
      VGraph vgraph = lvgraph;
      Rectangle2D plot = vgraph == null ? null : vgraph.getPlotBounds();

      // a hatch never runs past the plot
      if(plot != null) {
         hatch = hatch.createIntersection(plot);
      }

      return hatch.getWidth() > 0 && hatch.getHeight() > 0 ? hatch : null;
   }

   // a color darker than the middle grey
   private static boolean isDark(Color color) {
      return color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114 < 128000;
   }

   /**
    * Get the area the bar paints: with the Gantt critical path, its halo or its slack hatch and
    * the muted edge too. Its bounds stay the bar's.
    */
   @Override
   public Rectangle2D getPaintBounds() {
      Rectangle2D box = super.getPaintBounds();

      if(criticalState == IntervalGeometry.NONE) {
         return box;
      }

      Rectangle2D bar = getPath().getBounds2D();
      Rectangle2D decor = criticalState == IntervalGeometry.CRITICAL
         ? getHaloShape(bar).getBounds2D() : getHatchBounds(bar);
      Rectangle2D paint = box.createUnion(grow(bar, 1));
      return decor == null ? paint : paint.createUnion(grow(decor, 1));
   }

   private static Rectangle2D grow(Rectangle2D box, double by) {
      return new Rectangle2D.Double(box.getX() - by, box.getY() - by,
                                    box.getWidth() + by * 2, box.getHeight() + by * 2);
   }

   /**
    * Paint the bar shape.
    */
   protected void paintBar(Graphics2D g2, Shape path, Color color,
                           GShape shape, GTexture fill, GLine line, Color lineColor)
   {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      IntervalElement elem = (IntervalElement) gobj.getElement();
      boolean textured = fill != null;
      boolean applyEffect = "true".equals(elem.getHint(GraphElement.HINT_SHINE));
      Rectangle2D bounds = path.getBounds2D();
      boolean smallInterval = elem.getBaseVar(0) != null &&
         (bounds.getHeight() < 1 && bounds.getHeight() > 0 ||
            bounds.getWidth() < 1 && bounds.getWidth() > 0);
      // a Gantt Progress below full: the done share in the bar colour, the rest in the tint
      boolean split = !Double.isNaN(progress) && progress < 1;
      Color tint = split ? applyAlpha(progressTint(color)) : null;

      color = applyAlpha(color);
      g2.setColor(color);

      if(line != null) {
         g2.setStroke(line.getStroke());
      }

      if(!split) {
         fillBar(g2, path, color, shape, fill, applyEffect);
      }
      else if(progress <= 0) {
         g2.setColor(tint);
         fillBar(g2, path, tint, shape, fill, applyEffect);
         g2.setColor(color);
      }
      else {
         // each part fills the painted path under its own clip, so the path's edge (rounded
         // corners, the 1pt gap) is kept and every pixel is painted once: an alpha, the
         // shine and the anti-aliased edge composite over the background as a plain bar's
         Shape clip = g2.getClip();
         Shape done = getProgressClip(path);
         Rectangle2D box = path.getBounds2D();
         Area rest = new Area(new Rectangle2D.Double(box.getX() - 1, box.getY() - 1,
                                                     box.getWidth() + 2, box.getHeight() + 2));
         rest.subtract(new Area(done));

         g2.setColor(tint);
         g2.clip(rest);
         fillBar(g2, path, tint, shape, fill, applyEffect);
         g2.setClip(clip);

         g2.setColor(color);
         g2.clip(done);
         fillBar(g2, path, color, shape, fill, applyEffect);
         g2.setClip(clip);
      }

      if(line != null && shape.isFill()) {
         paintLine(g2, path, line, lineColor != null ? lineColor : color.darker());
      }
      // force a border if texture is used otherwise the shape looks incomplete and distorted.
      // if interval is very small, force it to show or it would appear missing.
      else if(textured || smallInterval || lineColor != null) {
         paintLine(g2, path, new GLine(1), lineColor != null ? lineColor : color);
      }
   }

   /**
    * Fill the bar shape in the graphics' colour, with the texture and the shine effect.
    */
   private void fillBar(Graphics2D g2, Shape path, Color color, GShape shape, GTexture fill,
                        boolean applyEffect)
   {
      if(fill == null) {
         shape.paint(g2, path);
      }
      else {
         fill.paint(g2, path);
      }

      if(applyEffect && fill == null) {
         applyEffect(g2, path, color);
      }
   }

   /**
    * Paint a line around the shape.
    */
   static void paintLine(Graphics2D g2, Shape path, GLine line, Color color) {
      g2 = (Graphics2D) g2.create();
      g2.setColor(color != null ? color : g2.getColor().darker());

      if(line != null) {
         g2.setStroke(line.getStroke());
      }

      g2.draw(path);
      g2.dispose();
   }

   /**
    * Apply the gradual effect.
    */
   private void applyEffect(Graphics2D g2d, Shape path, Color fill) {
      Arc2D arc = getOuterArc(path);
      Shape clip = g2d.getClip();

      if(arc != null) {
         Ellipse2D ellipse = new Ellipse2D.Double(arc.getX(), arc.getY(),
            arc.getWidth(), arc.getHeight());
         Rectangle2D rect = ellipse.getBounds2D();
         double x = rect.getX();
         double y = rect.getY();
         double width = rect.getWidth();
         double height = rect.getHeight();

         g2d.clip(path);

         // clear -> partial transparent white
         Color col1 = new Color(255, 255, 255, 0);
         Color col2 = new Color(255, 255, 255, 180);

         // top left gradient
         GradientPaint paint1 = new GradientPaint(
            (float) (x + width), (float) y, col2, (float) (x + 2 * width / 3),
            (float) (y + height / 3), col1);

         g2d.setPaint(paint1);
         g2d.fill(path);

         // bottom right gradient
         GradientPaint paint2 = new GradientPaint(
            (float) x, (float) (y + height), col2, (float) (x + width / 3),
            (float) (y + 2 * height / 3), col1);

         g2d.setPaint(paint2);
         g2d.fill(path);
      }
      else {
         Rectangle2D rect = path.getBounds2D();
         double x = rect.getX();
         double y = rect.getY();
         double width = rect.getWidth();
         double height = Math.max(0, rect.getHeight());

         // @by larryl, jdk1.6 draw a little shiny line for height == 0
         if(height > 0) {
            // clear -> partial transparent white
            Color col1 = new Color(255, 255, 255, 0);
            Color col2 = new Color(255, 255, 255, 120);

            g2d.clip(path);
            fillGradient(g2d, x, y, width, height, col1, col2);
         }
      }

      g2d.setClip(clip);
   }

   /**
    * Create a gradient paint including the transformation.
    */
   private void fillGradient(Graphics2D g, double x, double y, double width,
                             double height, Color c1, Color c2)
   {
      double x1, y1, x2, y2;

      if(GTool.isHorizontal(getScreenTransform())) {
         y1 = y + height / 2;
         y2 = y + height / 2;
         x1 = x;
         x2 = x + width / 2;

         GradientPaint paint = new GradientPaint((float) x1 - 1, (float) y1, c2,
                                                 (float) x2, (float) y2, c1);
         g.setPaint(paint);
         // g is clipped by shape. we enlarge the area to make sure the entire
         // shape is covered by paint
         g.fill(new Rectangle2D.Double(x - 1, y - 1, width / 2 + 3, height + 3));
      }
      else {
         x1 = x + width / 2;
         x2 = x + width / 2;
         y1 = y + height;
         y2 = y + height / 2;

         GradientPaint paint = new GradientPaint((float) x1, (float) y1 + 1, c2,
                                                 (float) x2, (float) y2, c1);
         g.setPaint(paint);
         // see above
         g.fill(new Rectangle2D.Double(x - 1, y + height / 2 - 1, width + 3,
                                       height / 2 + 3));
      }
   }

   /**
    * Get the visual object's text.
    * @return the VLabel of this visual object.
    */
   @Override
   public VOText[] getVOTexts() {
      return (stackText != null)
         ? new VOText[] {vtext, stackText} : new VOText[] {vtext};
   }

   /**
    * Layout text labels.
    * @param vgraph the vgraph to hold the text labels.
    */
   @Override
   public void layoutText(VGraph vgraph) {
      // the graph the bar is laid out in, for the plot its slack hatch is clipped to
      if(criticalState != IntervalGeometry.NONE) {
         lvgraph = vgraph;
      }

      if(vtext != null) {
         vgraph.removeVisual(vtext);
         vgraph.addVisual(vtext);
      }

      if(stackText != null) {
         vgraph.removeVisual(stackText);
         vgraph.addVisual(stackText);
      }

      // Funnel charts go through 3 layoutText passes with different screen transforms.
      // Only the final pass (with the rotated/shear transform) produces correct label positions.
      // Skip the intermediate passes where the transform is still the normal scale.
      IntervalElement ielem = (IntervalElement) ((ElementGeometry) getGeometry()).getElement();
      if((ielem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0) {
         AffineTransform st = getScreenTransform();
         if(Math.abs(st.getShearX()) < 1e-10 && Math.abs(st.getShearY()) < 1e-10) {
            return;
         }
      }

      // Tag value labels with paint-time SVG annotation so the hover dim CSS can pair each
      // label with its bar without any post-hoc DOM geometry matching. The row/col here is the
      // bar's data key — the same key written on the inetsoft-bar group in paint().
      Map<String, String> labelAnnotation = Map.of(
         SVGSupport.ATTR_ROW, String.valueOf(getRowIndex()),
         SVGSupport.ATTR_COL, String.valueOf(getColIndex())
      );
      if(vtext != null) {
         vtext.setSvgAnnotation(SVGSupport.ANNOTATION_LABEL, labelAnnotation);
      }
      if(stackText != null) {
         stackText.setSvgAnnotation(SVGSupport.ANNOTATION_LABEL, labelAnnotation);
      }

      Shape shape = getPath();
      Arc2D arc = getOuterArc(shape);

      ElementGeometry gobj = (ElementGeometry) getGeometry();

      if(arc != null) {
         if(vtext != null) {
            layoutTextArc(vgraph, arc, shape);
         }
      }
      else {
         int placement = gobj.getLabelPlacement();

         if(placement == GraphConstants.AUTO) {
            placement = getAutoPlacement(false);
         }

         if(vtext != null) {
            layoutText0(vgraph, placement, shape.getBounds2D(), negative, vtext);
         }

         if(stackText != null) {
            placement = getAutoPlacement(true);
            layoutText0(vgraph, placement, shape.getBounds2D(), negative, stackText);
         }
      }
   }

   /**
    * Layout label on an arc.
    */
   private void layoutTextArc(VGraph vgraph, Arc2D arc, Shape slice) {
      double w = arc.getWidth();
      double h = arc.getHeight();
      double cx = arc.getX() + w / 2;
      double cy = arc.getY() + h / 2;
      double wr = (w / 2);
      double hr = (h / 2);
      double angle = -Math.toRadians(arc.getAngleStart() + arc.getAngleExtent() / 2);

      Rectangle2D bounds = vgraph.getPlotBounds();
      double plotw = bounds.getWidth();
      double ploth = bounds.getHeight();
      double plotRadius = ((PolarCoord) coord).getRadius();
      boolean moveable = ((PolarCoord) coord).isLabelMoveable();

      double textw = PolarUtil.getPieLabelWidth((int) plotw, plotRadius, angle, vtext, moveable);
      double texth = PolarUtil.getPieLabelHeight((int) ploth, plotRadius, angle, vtext);
      int placement = ((ElementGeometry) getGeometry()).getElement().getLabelPlacement();
      boolean autoCenter = placement == GraphConstants.AUTO ||
         placement == GraphConstants.CENTER ||
         placement == GraphConstants.CENTER_FILL;

      if(vtext instanceof CircularVOText) {
         double r = Math.min(wr, hr);
         Arc2D inner = slice instanceof Donut ? ((Donut) slice).getInnerArc() : null;
         double innerR = inner != null ? Math.min(inner.getWidth(), inner.getHeight()) / 2 : r / 2;
         ((CircularVOText) vtext).setCircle(cx, cy, r, innerR,
                                            Math.toRadians(arc.getAngleStart()),
                                            Math.toRadians(arc.getAngleExtent()));
      }
      // center label, changed to VOText in transform().
      // only place label in middle for center/auto placement, or the label of outer
      // pie would collide with middle label in donut chart. (57561)
      else if(autoCenter && (arc.getAngleStart() == 0 || drawsClockwise(coord)) &&
         arc.getAngleExtent() == 360)
      {
         if(placement == GraphConstants.CENTER_FILL) {
            vtext.setFont(PolarUtil.fillCircle(Math.min(wr, hr), vtext.getText(),
                                               vtext.getFont(), 24));
            vtext.invalidate();
         }

         double prefw = getVOTextWidth(vtext, vgraph, (ElementGeometry) getGeometry());
         double prefh = vtext.getPreferredHeight();
         vtext.setPosition(new Point2D.Double(cx - prefw / 2, cy - prefh / 2));
         vtext.setSize(new DimensionD(prefw, prefh));
         vtext.setCollisionModifier(VLabel.MOVE_NONE);
      }
      else {
         if(!(vtext instanceof ArcVOText)) {
            vgraph.removeVisual(vtext);
            vtext = new ArcVOText(vtext.getLabel(), vtext.getElementVO(),
                                  vtext.getMeasureName(), coord.getDataSet(),
                                  getSubRowIndex(), getGeometry());
            vgraph.addVisual(vtext);
         }

         vtext.setSize(new Dimension((int) textw, (int) texth));

         ArcVOText vtext2 = (ArcVOText) vtext;
         vtext2.setArc(cx, cy, wr, hr, 0);
         vtext2.layout(angle);
         // the label layout expects the counter-clockwise sign
         double extent = drawsClockwise(coord) ? -arc.getAngleExtent() : arc.getAngleExtent();
         vtext2.setExtent(Math.toRadians(extent));
      }
   }

   /**
    * Layout text around a rectangle.
    */
   void layoutText0(VGraph vgraph, int placement, Rectangle2D box,
                    boolean negative, VOText vtext)
   {
      double prefw = getVOTextWidth(vtext, vgraph, (ElementGeometry) getGeometry());
      double prefh = vtext.getPreferredHeight();
      double tx, ty;
      double midx, midy;
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      GraphElement elem = gobj.getElement();

      switch(placement) {
      case GraphConstants.BOTTOM:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY();
         tx = midx - prefw / 2;
         ty = midy - prefh - TEXT_GAP;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         vtext.setCollisionModifier(VLabel.MOVE_UP);
         break;
      case GraphConstants.LEFT:
         midx = box.getX();
         midy = box.getY() + box.getHeight() / 2;
         tx = midx - prefw - TEXT_GAP;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.RIGHT_ALIGNMENT);
         vtext.setCollisionModifier(VLabel.MOVE_RIGHT);
         break;
      case GraphConstants.RIGHT:
         midx = box.getX() + box.getWidth();
         midy = box.getY() + box.getHeight() / 2;
         tx = midx + TEXT_GAP;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.LEFT_ALIGNMENT);
         vtext.setCollisionModifier(VLabel.MOVE_RIGHT);
         break;
      case GraphConstants.CENTER:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY() + box.getHeight() / 2;
         tx = midx - prefw / 2;
         ty = midy - prefh / 2;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);

         if(GTool.isHorizontal(getScreenTransform())) {
            vtext.setCollisionModifier(VLabel.MOVE_UP);
         }
         else {
            vtext.setCollisionModifier(VLabel.MOVE_RIGHT);
         }

         // text in middle of bar, support auto text color
         if(elem.isAutoTextColor() && !(elem.isValueFitInside() && isHighlightColor(vtext, elem))) {
            vtext.setAutoBackground(getFillColor());
            vtext.setContrastInk(elem.isContrastInk());
         }

         break;
      case GraphConstants.TOP:
      default:
         midx = box.getX() + box.getWidth() / 2;
         midy = box.getY() + box.getHeight();
         tx = midx - prefw / 2;
         ty = midy + TEXT_GAP;
         vtext.setAlignmentX(GraphConstants.CENTER_ALIGNMENT);
         vtext.setCollisionModifier(VLabel.MOVE_UP);
         break;
      }

      vtext.setPosition(new Point2D.Double(tx, ty));
      vtext.setSize(new DimensionD(prefw, prefh));
      vtext.setPlacement(placement);

      if(elem.isValueFitInside()) {
         applyValueFit(vtext, prefw, prefh, box, placement == GraphConstants.CENTER);
      }

      Point2D pt = new Point2D.Double(midx, midy);
      Point2D offset = vtext.getRotationOffset(pt, placement);
      vtext.setOffset(offset);
   }

   // hide a centred value that does not fit its mark, and show it again once it does
   private void applyValueFit(VOText text, double prefw, double prefh, Rectangle2D box,
                              boolean centered)
   {
      // the stack total is placed off centre and never fitted
      if(text == stackText) {
         return;
      }

      boolean fits = !centered || prefw + 2 * VALUE_FIT_INSET_X <= box.getWidth() &&
         prefh + 2 * VALUE_FIT_INSET_Y <= box.getHeight();

      if(!fits) {
         text.setZIndex(-1);
      }
      else if(fitHidden) {
         text.setZIndex(GDefaults.TEXT_Z_INDEX);
      }

      fitHidden = !fits;
   }

   // a highlight gives the label its own colour, which the automatic colour must not replace
   private static boolean isHighlightColor(VOText text, GraphElement elem) {
      TextSpec base = elem.getLabelTextSpec(text.getMeasureName());
      return base != null && !Objects.equals(text.getTextSpec().getColor(), base.getColor());
   }

   /**
    * Get the auto label placement according to transformation.
    */
   private int getAutoPlacement(boolean stack) {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      IntervalElement elem = (IntervalElement) gobj.getElement();
      boolean horizontal = GTool.isHorizontal(getScreenTransform());

      // don't place label in middle of waterfall bars.
      if(elem.isVisualStacked() == null || elem.isVisualStacked()) {
         if(elem.isStack() && !(elem.getTextFrame() instanceof StackTextFrame || stack)) {
            return GraphConstants.CENTER;
         }
      }

      if(horizontal) {
         return negative ? GraphConstants.BOTTOM : GraphConstants.TOP;
      }

      return negative ? GraphConstants.LEFT : GraphConstants.RIGHT;
   }

   /**
    * Get the bounding box of the visual object in the graphics output.
    * @return the bounding box of the visual object in the graphics output.
    */
   @Override
   public Rectangle2D getBounds() {
      Rectangle2D box = getPath().getBounds2D();

      // if borders exists, there is 0.5 pt (half of a line) outside of the area
      if(has_border && !box.isEmpty()) {
         box = new Rectangle2D.Double(box.getX() - 0.5, box.getY() - 0.5,
                                      box.getWidth() + 1, box.getHeight() + 1);
      }

      return box;
   }

   /**
    * Get the size that is unscaled by screen transformation.
    * @param pos the position (side) in the shape, e.g. GraphConstants.TOP.
    */
   @Override
   public double getUnscaledSize(int pos, Coordinate coord) {
      if(!has_border) {
         return 0;
      }

      return 0.5;
   }

   /**
    * Get max width.
    */
   private double getMaxWidth(List vos) {
      double max = 0;

      for(int i = 0; i < vos.size(); i++) {
         BarVO vo = (BarVO) vos.get(i);
         max = Math.max(vo.getGeomShape().getBounds2D().getWidth(), max);
      }

      return max;
   }

   /**
    * Move the visual objects to avoid overlapping.
    * @param comap collision map, from the first visual object to a list (List)
    * of overlapping visual objects.
    * @param coord the coordinate the visual object is plotted on.
    */
   @Override
   public void dodge(Map<ElementVO,List<ElementVO>> comap, Coordinate coord) {
      GraphElement elem = ((ElementGeometry) getGeometry()).getElement();
      Rectangle2D rect = shape.getBounds2D();
      List<ElementVO> vos = comap.get(this);
      // item in stackbars is a list of all stacked bars for a var/element
      // stackbars.size() is the number of stacks
      List<List<ElementVO>> stacks = getStackBars(vos);
      double factor = 1;

      // for funnel
      if((elem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0) {
         // All centering and reshaping is done in one pass by the first bar to call
         // dodge(). Subsequent bars must return immediately — if they run the centering step below,
         // their shape is already a trapezoid whose bounding-box
         // height differs from the original rectangle height, causing a wrong extra shift.
         //
         // The guard must be scoped per-coordinate, not per-element: in a faceted
         // (multi-dimension) chart each facet is rendered as a separate sub-graph with its
         // own dodge() pass, but they all share this single GraphElement instance. An
         // element-wide flag would let the first facet set it and suppress funnel shaping in
         // every other facet, leaving those bars as plain rectangles. The coord passed to
         // dodge() is the facet's own inner coordinate, so it uniquely identifies the pass.
         if(!markFunnelShaped(elem, coord)) {
            return;
         }

         reshapeFunnel(comap, elem);
         return;
      }

      // get max total width of all bars that will be dodged and calculate the
      // scale factor so the width are reduced to prepare for dodging
      if((elem.getCollisionModifier() & GraphElement.MOVE_DODGE) != 0) {
         Double factorObj = (Double) elem.getHint("_dodge_factor_");

         if(factorObj != null) {
            factor = factorObj;
         }
         else {
            double maxbar = getMaxBarSize(coord);

            for(Visualizable visual : comap.keySet()) {
               if(!(visual instanceof BarVO)) {
                  continue;
               }

               BarVO vo = (BarVO) visual;
               double totalw = 0;

               List<ElementVO> overlapped = comap.get(vo);
               List<List<ElementVO>> stacks2 = vo.getStackBars(overlapped);

               for(int j = 0; j < stacks2.size(); j++) {
                  totalw += getMaxWidth(stacks2.get(j));
               }

               double factor2 = Math.min(1, maxbar / totalw);
               factor = Math.min(factor, factor2);
            }

            // optimization, remember it to avoid calculating it for every
            // stack, which results in n^2 iterations
            elem.setHint("_dodge_factor_", factor);
         }
      }

      double cx = rect.getX() + rect.getWidth() / 2;
      double x0 = rect.getX();
      double totalw2 = 0;
      Point2D center = new Point2D.Double(cx, rect.getCenterY());

      List<List<ElementVO>> placed = stacks;

      // place the series from the far end so the first reads first on a reversed axis
      if(elem instanceof IntervalElement && ((IntervalElement) elem).isDodgeReversed()) {
         placed = new ArrayList<>(stacks);
         Collections.reverse(placed);
      }

      // shift to the right to unwind the bar
      for(int i = 0; i < placed.size(); i++) {
         List<ElementVO> stack = placed.get(i);
         double barw = 0;

         for(int j = 0; j < stack.size(); j++) {
            BarVO bar = (BarVO) stack.get(j);
            Rectangle2D rect2 = shape.getBounds2D();
            Shape shape2 = bar.shape;

            shape2 = GTool.scale(shape2, factor, 1);
            rect2 = shape2.getBounds2D();
            shape2 = GTool.move(shape2, x0 - rect2.getX(), 0);
            bar.setShape(shape2);
            bar.clusterCenter = center;
            bar.clusterSize = stacks.size();
            barw = Math.max(barw, rect2.getWidth());
         }

         // center bar
         for(int j = 0; j < stack.size(); j++) {
            BarVO bar = (BarVO) stack.get(j);
            Rectangle2D rect2 = bar.shape.getBounds2D();
            bar.shape = GTool.move(bar.shape, (barw - rect2.getWidth()) / 2, 0);
         }

         x0 += barw;
         totalw2 += barw;
      }

      // center if symmetric
      if((elem.getCollisionModifier() & GraphElement.MOVE_CENTER) != 0) {
         x0 = cx - totalw2 / 2; // left most after centered
         double offset = x0 - rect.getX();

         for(int i = 0; i < stacks.size(); i++) {
            List<ElementVO> stack = stacks.get(i);

            for(int j = 0; j < stack.size(); j++) {
               BarVO bar = (BarVO) stack.get(j);
               bar.setShape(GTool.move(bar.shape, offset, 0));
            }
         }
      }
   }

   /**
    * Reshape every funnel segment of a MOVE_MIDDLE element into the connected trapezoid
    * "funnel" silhouette. Extracted from dodge() so the funnel geometry is independently
    * readable and unit-testable; it reads only comap/elem and computes everything locally.
    *
    * @param comap collision map, from the first visual object to its overlapping objects.
    * @param elem  the funnel (MOVE_MIDDLE) element whose segments are reshaped.
    */
   static void reshapeFunnel(Map<ElementVO,List<ElementVO>> comap, GraphElement elem) {
      // Collect every funnel segment for this element. The collision map only keys the
      // bottom segment of each stacked column; when a text/color aesthetic adds a peer
      // group dimension, the remaining stacked segments are stored in the overlapped
      // value lists (the dodge driver marks them "moved" so they never become keys).
      // Gather keys and values so every segment is reshaped, not just the bottom one,
      // otherwise the upper segments keep their stacked rectangles and the funnel
      // renders disordered. (Bug #75528)
      Set<BarVO> barSet = new LinkedHashSet<>();

      for(Map.Entry<ElementVO, List<ElementVO>> e : comap.entrySet()) {
         collectFunnelBar(barSet, e.getKey(), elem);

         for(ElementVO ov : e.getValue()) {
            collectFunnelBar(barSet, ov, elem);
         }
      }

      // Group segments into funnel levels by x position (one column per inner-dimension
      // value). Stacked segments within a level share the same x/width and differ in y.
      Map<Long, List<BarVO>> levelMap = new LinkedHashMap<>();

      for(BarVO bar : barSet) {
         long key = Math.round(bar.shape.getBounds2D().getX());
         levelMap.computeIfAbsent(key, k -> new ArrayList<>()).add(bar);
      }

      // Sort levels left to right by x position.
      List<List<BarVO>> levels = new ArrayList<>(levelMap.values());
      levels.sort(Comparator.comparingDouble(lvl -> lvl.get(0).shape.getBounds2D().getX()));

      // Each level's funnel height is the total of its stacked segment heights.
      double[] levelH = new double[levels.size()];

      for(int i = 0; i < levels.size(); i++) {
         double sum = 0;

         for(BarVO bar : levels.get(i)) {
            sum += bar.shape.getBounds2D().getHeight();
         }

         levelH[i] = sum;
      }

      double cy = GHEIGHT / 2.0;

      // Reshape each level so its outer silhouette forms the funnel: the bottom-most
      // segment's bottom edge and the top-most segment's top edge follow the taper
      // (this level's height on the left, the next level's height on the right), while
      // the dividers between stacked segments stay straight (horizontal). Inner segments
      // are therefore rectangles and only the top/bottom segments are trapezoids. With a
      // single segment per level this reduces to a plain left-to-right trapezoid.
      for(int i = 0; i < levels.size(); i++) {
         List<BarVO> level = levels.get(i);
         // Stack segments bottom-to-top.
         level.sort(Comparator.comparingDouble(b -> b.shape.getBounds2D().getY()));

         double leftH  = levelH[i];
         // Right edge = next level's height; last level is a flat trapezoid end.
         double rightH = (i + 1 < levels.size()) ? levelH[i + 1] : leftH;

         Rectangle2D bounds = level.get(0).shape.getBounds2D();
         double x = bounds.getX();
         double w = bounds.getWidth();
         double cum = 0;        // height consumed from the bottom of this level
         int n = level.size();

         for(int s = 0; s < n; s++) {
            BarVO bar = level.get(s);
            double segH = bar.shape.getBounds2D().getHeight();
            double divLow  = cy - leftH / 2 + cum;          // straight divider below
            double divHigh = cy - leftH / 2 + cum + segH;   // straight divider above
            cum += segH;

            boolean isBottom = s == 0;
            boolean isTop = s == n - 1;
            // Only the outer edges follow the taper; inner dividers stay horizontal.
            double bL = isBottom ? cy - leftH  / 2 : divLow;
            double bR = isBottom ? cy - rightH / 2 : divLow;
            double tL = isTop    ? cy + leftH  / 2 : divHigh;
            double tR = isTop    ? cy + rightH / 2 : divHigh;

            GeneralPath path = new GeneralPath();
            path.moveTo((float) x,       (float) tL); // top-left
            path.lineTo((float)(x + w),  (float) tR); // top-right
            path.lineTo((float)(x + w),  (float) bR); // bottom-right
            path.lineTo((float) x,       (float) bL); // bottom-left
            path.closePath();

            bar.shape = path;
            bar.geomShape = path;
            bar.cachedShape.clear();
         }
      }
   }

   /**
    * Add vo to the set if it is a funnel (MOVE_MIDDLE) bar belonging to elem.
    */
   private static void collectFunnelBar(Set<BarVO> set, ElementVO vo, GraphElement elem) {
      if(vo instanceof BarVO) {
         GraphElement ke = ((ElementGeometry) vo.getGeometry()).getElement();

         if((ke.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0 && ke == elem) {
            set.add((BarVO) vo);
         }
      }
   }

   /**
    * Check if this element needs to dodge from overlapping.
    */
   @Override
   public boolean requiresDodge() {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      GraphElement elem = gobj.getElement();
      int mask = GraphElement.MOVE_DODGE | GraphElement.MOVE_MIDDLE;

      // do not dodge if dodge is not required, e.g. pie
      return (elem.getCollisionModifier() & mask) != 0 && !isPolar();
   }

   /**
    * Check if dodging is required.
    */
   @Override
   public boolean requiresDodge(ElementVO vo) {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      GraphElement elem = gobj.getElement();

      // dodge() needs to be called on self for middle (funnel).
      if(vo == this) {
         return (elem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0;
      }

      // only dodge for vo from same element type, e.g. interval and interval
      if(!getClass().equals(vo.getClass())) {
         return false;
      }

      // optimization, since overlapping is not impacted by scaling, we could
      // use the untransformed shape safely here
      Rectangle2D b = shape.getBounds2D();
      Rectangle2D b2 = ((BarVO) vo).shape.getBounds2D();

      if(!intersects(b.getX(), b.getWidth(), b2.getX(), b2.getWidth())) {
         return false;
      }

      if(!CoreTool.equals(getHint("overlay"), vo.getHint("overlay"))) {
         return false;
      }

      return true;
   }

   /**
    * Check if bars intersect.
    */
   private boolean intersects(double x, double w, double x2, double w2) {
      double adj = 0.5;

      if(has_border) {
         adj += 1;
      }

      return x == x2 || x < x2 && x + w > x2 + adj ||
         x2 < x && x2 + w2 > x + adj;
   }

   /**
    * Split the bar vos into stacks.
    */
   private List<List<ElementVO>> getStackBars(List<ElementVO> vos) {
      List<List<ElementVO>> stacks = new ArrayList();
      List<ElementVO> stack = new ArrayList();
      GraphElement elem = ((ElementGeometry) getGeometry()).getElement();

      stacks.add(stack);
      stack.add(this);

      for(ElementVO vo : vos) {
         GraphElement elem2 = ((ElementGeometry) vo.getGeometry()).getElement();
         // check if this bar is in a new group
         boolean newgroup = elem != elem2 || !elem.isStack();

         if(newgroup) {
            stacks.add(stack = new ArrayList());
         }

         stack.add(vo);
         elem = elem2;
      }

      return stacks;
   }

   /**
    * Get min width of this vo.
    * @return min width of this vo.
    */
   @Override
   protected double getMinWidth0() {
      double textw = vtext == null ? 0 : vtext.getMinWidth();
      return Math.max(BAR_MIN_WIDTH, textw);
   }

   /**
    * Get preferred width of this vo.
    * @return preferred width of this vo.
    */
   @Override
   protected double getPreferredWidth0() {
      double textw = vtext == null ? 0 : vtext.getPreferredWidth();
      return Math.max(BAR_PREFERRED_WIDTH, textw);
   }

   /**
    * Get linkable shapes.
    */
   @Override
   public Shape[] getShapes() {
      // a segment kept only for its baseline strip is the strip's own rectangle, or an empty
      // one at the segment when the strip does not fit
      if(stripOnly) {
         Rectangle2D strip = getBaselineStripBounds();

         if(strip == null) {
            Rectangle2D box = getPath().getBounds2D();
            strip = new Rectangle2D.Double(box.getCenterX(), box.getCenterY(), 0, 0);
         }

         return new Shape[] {strip};
      }

      // ensure the cache is populated
      getPath();
      // use pre-rounding bounds so the region rectangle matches the original
      // segment, allowing the frontend to reconstruct rounding from metadata.
      // for non-stacked rounded bars, pre-rounding bounds equals the path's
      // bounding box (rounding only clips corners, doesn't change the bbox).
      CachedShape cached = this.cachedShape.get();
      Shape bar = cached != null && cached.roundingApplied ? cached.preRoundingBounds : getPath();
      Rectangle2D strip = getBaselineStripBounds();

      // the bar first (an overlay and the region's anchor use it), then its Gantt baseline
      // strip, so hovering the strip shows the bar's tooltip
      return strip == null ? new Shape[] {bar} : new Shape[] {bar, strip};
   }

   /**
    * Get the bar shape.
    */
   public Shape getShape() {
      return shape;
   }

   /**
    * Get geometry shape that is not processed by dodge and other transform.
    */
   private Shape getGeomShape() {
      return geomShape;
   }

   /**
    * Set shape.
    */
   public void setShape(Shape shape) {
      this.shape = shape;
      cachedShape.clear(); // clear cached path
   }

   /**
    * Get the gshape for this bar.
    */
   private GShape getGShape() {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      GShape shape = gobj.getShape(0);

      return (shape == null || shape == GShape.NIL) ? GShape.FILLED_SQUARE : shape;
   }

   /**
    * Size factor for bar is the maximum width of the bar after transformation.
    */
   @Override
   public double getSizeFactor() {
      Point2D p1 = new Point2D.Double(0, 0);
      Point2D p2 = new Point2D.Double(coord.getMaxWidth(), 0);

      p1 = getScreenTransform().transform(p1, null);
      p2 = getScreenTransform().transform(p2, null);

      return p1.distance(p2);
   }

   /**
    * Scale the shape to the specified size factor.
    */
   @Override
   public void scaleToSizeFactor(double factor) {
      Arc2D arc = getOuterArc(shape);

      // if this is a circular shape, its side should not be scaled since they
      // are already uniform as the size of the plot space (polar).
      if(arc != null) {
         return;
      }

      double myfactor = getSizeFactor();

      if(myfactor == factor) {
         return;
      }

      double angle = GTool.getRotation(getScreenTransform());
      AffineTransform trans = AffineTransform.getRotateInstance(-angle);
      Shape path2 = transformShape(getPath(), trans);
      Rectangle2D box = path2.getBounds2D();

      trans = new AffineTransform();
      trans.translate(box.getX(), box.getY() + box.getHeight() / 2);
      trans.scale(factor / myfactor, 1);
      trans.translate(-box.getX(), -box.getY() - box.getHeight() / 2);
      path2 = transformShape(path2, trans);

      trans = AffineTransform.getRotateInstance(angle);

      CachedShape cachedShape = this.cachedShape.get();

      if(cachedShape != null) {
         cachedShape.path = transformShape(path2, trans);

         // re-clamp from the rescaled unclamped thickness and slot
         if(cachedShape.clampRef > 0) {
            double ref = cachedShape.clampRef * factor / myfactor;
            double slot = cachedShape.slotRef * factor / myfactor;
            double ratio = getClampRatio(ref, getMinBarPx(slot)) /
               getClampRatio(cachedShape.clampRef, getMinBarPx(cachedShape.slotRef));

            cachedShape.path = scaleThickness(cachedShape.path, ratio);
            cachedShape.clampRef = ref;
            cachedShape.slotRef = slot;
         }
      }
   }

   /**
    * Calculate the bar size.
    */
   protected double getBarSize(Coordinate coord, double size) {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      SizeFrame frame = gobj.getVisualModel().getSizeFrame();
      double maxbar = coord.getMaxWidth();

      if(frame == null) {
         return isPolar() ? maxbar : Math.max(1, maxbar / 2);
      }

      double largest = frame.getLargest();
      double smallest = frame.getSmallest();
      double max = frame.getMax();

      if(largest == smallest) {
         return Math.max(1, maxbar / 2);
      }

      double minwidth = maxbar * smallest / max;
      double w = maxbar - minwidth;

      return minwidth + w * size / max;
   }

   /**
    * Calculate the bar size.
    */
   private double getMaxBarSize(Coordinate coord) {
      ElementGeometry gobj = (ElementGeometry) getGeometry();
      SizeFrame frame = gobj.getVisualModel().getSizeFrame();

      if(frame instanceof StaticSizeFrame) {
         return getBarSize(coord, ((StaticSizeFrame) frame).getSize());
      }

      return coord.getMaxWidth();
   }

   /**
    * Make the visual object overlay another visual object.
    * @param vo the specified visual object to be overlaid.
    */
   @Override
   public void overlay(VisualObject vo) {
      BarVO base = (BarVO) vo;

      if(isStageOverlay()) {
         overlayStage(base);
         return;
      }

      boolean clamped = base.isWidthClamped();
      // the clamp needs screen pixels, so overlay a clamped base's unclamped shape. a strip-only
      // base's shapes are its strip, so overlay its segment
      Rectangle2D bounds0 = clamped || base.stripOnly ? base.shape.getBounds2D()
         : ((ElementVO) vo).getShapes()[0].getBounds2D();
      Rectangle2D bounds = shape.getBounds2D();
      // make the overlay vo thiner than the base vo
      double width = Math.min(bounds0.getWidth() * getOverlayRatio(), bounds.getWidth());
      double x = isPolar() ? bounds0.getX() : bounds0.getX() + (bounds0.getWidth() - width) / 2;
      double y = bounds0.getY();

      if(negative) {
         y = bounds0.getY() + bounds0.getHeight() - bounds.getHeight();
      }

      double height = bounds.getHeight();

      // for polar, the effect looks strange if upper-arc covers other parts
      if(isPolar() && height > bounds0.getHeight()) {
         height = bounds0.getHeight();
      }

      Shape nshape = null;

      // for polar, maintain rectangle for PolarCoord to transform properly
      if(shape instanceof Rectangle2D) {
         nshape = new Rectangle2D.Double(x, y, width, height);
      }
      else {
         // move to x,y and scale to width
         AffineTransform trans = new AffineTransform();
         trans.translate(x + width / 2, y);
         trans.scale(width / bounds.getWidth(), 1);
         trans.translate(-bounds.getX() - bounds.getWidth() / 2, -bounds.getY());
         nshape = transformShape(shape, trans);
      }

      overShape = ((BarVO) vo).shape;
      cachedShape.clear();
      setShape(nshape);

      // scale with the base so this bar stays inside it
      if(clamped) {
         overlaidBounds = bounds0;
         clusterCenter = base.clusterCenter != null ? base.clusterCenter
            : new Point2D.Double(bounds0.getCenterX(), bounds0.getCenterY());
         clusterSize = base.clusterSize;
      }

      // the base bar's Gantt baseline strip stands for this (brushed) bar: a strip of its own
      // would follow the thinner bar, so it is thinner and higher and paints over the base's
      baselineFrom = baselineTo = Double.NaN;
      // a brushed bar keeps its own colours: no critical path color, halo or hatch of its own
      criticalState = IntervalGeometry.NONE;
      slackFrom = slackTo = Double.NaN;
   }

   /**
    * Check if this bar is a brushed funnel stage that draws as part of the stage it overlays.
    */
   private boolean isStageOverlay() {
      GraphElement elem = ((ElementGeometry) getGeometry()).getElement();
      return elem instanceof IntervalElement interval && interval.isStageOverlay() &&
         (elem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0 && !isPolar();
   }

   /**
    * Make a brushed funnel stage the middle of the stage it overlays, scaled toward the funnel's
    * centre line by the brushed share of the stage, so it keeps the stage's shape and centre.
    * @param base the funnel stage to be overlaid.
    */
   private void overlayStage(BarVO base) {
      Rectangle2D bounds0 = base.shape.getBounds2D();
      double width = Math.min(bounds0.getWidth() * getOverlayRatio(),
                              shape.getBounds2D().getWidth());
      double x = bounds0.getX() + (bounds0.getWidth() - width) / 2;
      double full = base.getValueLength();
      double ratio = full > 0 ? getValueLength() / full : 1;
      // the line reshapeFunnel centres every stage on
      double cy = GHEIGHT / 2.0;
      Area middle = new Area(base.shape);
      middle.intersect(new Area(new Rectangle2D.Double(
         x, bounds0.getY() - 1, width, bounds0.getHeight() + 2)));
      AffineTransform trans = new AffineTransform();
      trans.translate(0, cy);
      trans.scale(1, ratio);
      trans.translate(0, -cy);

      overShape = base.shape;
      cachedShape.clear();
      setShape(new Path2D.Double(middle, trans));
   }

   // the length of this bar's own value along the value axis, as drawn before any reshaping
   private double getValueLength() {
      double interval = ((IntervalGeometry) getGeometry()).getInterval();
      return Math.abs(coord.getIntervalSize(interval));
   }

   /**
    * Get the width ratio for overlay.
    */
   double getOverlayRatio() {
      return 0.7;
   }

   /**
    * Check if is polar coord.
    */
   private boolean isPolar() {
      return coord instanceof PolarCoord;
   }

   /**
    * Check if the coordinate draws its slices clockwise from twelve o'clock.
    */
   private static boolean drawsClockwise(Coordinate coord) {
      return coord instanceof PolarCoord && ((PolarCoord) coord).drawsClockwise();
   }

   /**
    * Check if a slice extent (degrees, sign flipped from Arc2D) is a whole circle.
    */
   private static boolean isWholeCircle(double extent, boolean clockwise) {
      return clockwise ? Math.abs(extent) == 360 : extent == 360;
   }

   /**
    * Visual middle of an arc slice as an x,y fraction of its device bounding box, or null for a
    * plain bar whose box centre already lands on the mark. A fraction rather than a coordinate so
    * the client need not reproduce the transform chain; point and box are both taken in device
    * space so a flip or rotation cancels out.
    */
   static String getAnchorFraction(Shape path, AffineTransform at) {
      Point2D mid;

      if(path instanceof Donut) {
         mid = ((Donut) path).getCentroid();
      }
      else {
         Arc2D arc = getOuterArc(path);

         if(arc == null) {
            return null;
         }

         // Half the extent lands the end point on the slice's mid-angle; halfway out from the
         // centre is the equivalent of the donut's mid-radius.
         Arc2D half = (Arc2D) arc.clone();
         half.setAngleExtent(arc.getAngleExtent() / 2);
         Point2D edge = half.getEndPoint();
         mid = new Point2D.Double((arc.getCenterX() + edge.getX()) / 2,
                                  (arc.getCenterY() + edge.getY()) / 2);
      }

      Rectangle2D box = at.createTransformedShape(path).getBounds2D();

      if(box.getWidth() <= 0 || box.getHeight() <= 0) {
         return null;
      }

      Point2D dev = at.transform(mid, null);

      return String.format(Locale.ROOT, "%.4f,%.4f",
                           (dev.getX() - box.getX()) / box.getWidth(),
                           (dev.getY() - box.getY()) / box.getHeight());
   }

   /**
    * Get the outer (surrounding) arc of the shape.
    */
   public static Arc2D getOuterArc(Shape shape) {
      if(shape instanceof Arc2D) {
         return (Arc2D) shape;
      }
      else if(shape instanceof Donut) {
         return ((Donut) shape).getOuterArc();
      }
      else if(shape instanceof Ellipse2D) {
         Ellipse2D oval = (Ellipse2D) shape;
         return new Arc2D.Double(oval.getX(), oval.getY(), oval.getWidth(), oval.getHeight(),
                                 0, 360, Arc2D.OPEN);
      }

      return null;
   }

   /**
    * Apply transformation on shape.
    */
   static Shape transformShape(Shape shape, AffineTransform trans) {
      Arc2D arc = getOuterArc(shape);

      if(arc != null) {
         Ellipse2D outer = new Ellipse2D.Double(
            arc.getX(), arc.getY(), arc.getWidth(), arc.getHeight());
         Rectangle2D rect = getTransformedBounds(outer, trans);
         double start = arc.getAngleStart();
         double extent = arc.getAngleExtent();
         double end = arc.getAngleStart() + extent;
         double mid = getAngle(start + extent / 2, trans);

         start = getAngle(start, trans);
         end = getAngle(end, trans);
         extent = end - start;

         // if the mid is not between start and end, use the other side of arc
         if(Math.abs((start + end) / 2 - mid) > 0.01) {
            extent = (extent > 0) ? extent - 360 : extent + 360;
         }

         if(shape instanceof Arc2D) {
            return new Arc2D.Double(rect.getX(), rect.getY(), rect.getWidth(),
                                    rect.getHeight(), start, extent, arc.getArcType());
         }
         else if(shape instanceof Ellipse2D) {
            return new Ellipse2D.Double(rect.getX(), rect.getY(), rect.getWidth(),
                                        rect.getHeight());
         }
         else {
            Arc2D iarc = ((Donut) shape).getInnerArc();
            Ellipse2D inner = new Ellipse2D.Double(
               iarc.getX(), iarc.getY(), iarc.getWidth(), iarc.getHeight());
            Rectangle2D irect = getTransformedBounds(inner, trans);

            return new Donut(rect.getX(), rect.getY(), rect.getWidth(),
                             rect.getHeight(), irect.getWidth(),
                             irect.getHeight(), start, extent);
         }
      }

      return trans.createTransformedShape(shape);
   }

   /**
    * Get the transformed bounds of an arc. The getBounds2D on Path2D doesn't
    * return a correct bounds. It may be larger than the actual bounds if the
    * rotation is not a multiple of 90. This method convert the transformed
    * shape to Area, which returns the correct bounds.
    */
   private static Rectangle2D getTransformedBounds(Shape outer, AffineTransform trans) {
      Shape shape = trans.createTransformedShape(outer);
      return (new Area(shape)).getBounds2D();
   }

   /**
    * The the angle after transformation, in degrees.
    */
   private static double getAngle(double v, AffineTransform trans) {
      // Since the graphics space is flipped in graph, the angle actually means
      // the opposite of the y, we change the sign before transform and after
      // transform to match the graphics

      v = -v * Math.PI / 180;

      Point2D pt1 = new Point2D.Double(0, 0);
      Point2D pt2 = new Point2D.Double(100 * FastMath.cos(v), 100 * FastMath.sin(v));

      pt1 = trans.transform(pt1, null);
      pt2 = trans.transform(pt2, null);

      return -GTool.getAngle(pt1, pt2) * 180 / Math.PI;
   }

   /**
    * Explode a pie slice.
    */
   static Object explode(Object shape, ElementVO elem, Object overShape) {
      return explode(shape, elem, overShape, false);
   }

   /**
    * Explode a pie slice.
    * @param clockwise true if the slices run clockwise, so their extents are negative here.
    */
   static Object explode(Object shape, ElementVO elem, Object overShape, boolean clockwise) {
      if(!"true".equals(elem.getHint(GraphElement.HINT_EXPLODED))) {
         return shape;
      }

      final int explodedRatio = 20;
      Arc2D arc = getOuterArc((Shape) shape);
      Arc2D arc2 = null;

      if(arc == null) {
         return shape;
      }
      else if(shape instanceof Donut) {
         arc2 = ((Donut) shape).getInnerArc();
      }

      double extent = -arc.getAngleExtent();
      double overext = Double.NaN;

      if(overShape instanceof Shape) {
         Arc2D overarc = getOuterArc((Shape) overShape);

         if(overarc != null) {
            overext = -overarc.getAngleExtent();
         }
      }

      extent = clockwise ? Math.max(-360, extent) : Math.min(360, extent);

      if(isWholeCircle(extent, clockwise) || isWholeCircle(overext, clockwise)) {
         return shape;
      }

      double x = arc.getX();
      double y = arc.getY();
      double w = arc.getWidth();
      double h = arc.getHeight();
      double start = -arc.getAngleStart();
      // use base shape to calculate extent, then the overlaid
      // shape could also align with its base shape when explode it
      double aextent = Double.isNaN(overext) ? extent : overext;
      double angle = Math.toRadians(start + aextent / 2);
      int type = arc.getArcType();
      double yratio = h / w;
      double r = w / 2;
      double radius = r / explodedRatio;
      r -= radius;

      if(shape instanceof Arc2D) {
         return new Arc2D.Double(-r + radius * FastMath.cos(angle),
                                 (-r + radius * FastMath.sin(angle)) * yratio,
                                 2 * r, 2 * r * yratio,
                                 -start, -extent, type);
      }
      else if(shape instanceof Donut) {
         double r2 = Math.max(0, arc2.getWidth() / 2 - radius);

         return new Donut(-r + radius * FastMath.cos(angle),
                          (-r + radius * FastMath.sin(angle)) * yratio,
                          2 * r, 2 * r * yratio,
                          2 * r2, 2 * r2 * yratio, -start, -extent);
      }

      return shape;
   }

   @Override
   public BarVO clone() {
      BarVO obj = (BarVO) super.clone();
      obj.vtext = cloneVOText(vtext);
      return obj;
   }

   private static class CachedShape {
      public CachedShape(AffineTransform trans, Shape shape,
                         Rectangle2D preRoundingBounds, boolean roundingApplied,
                         double clampRef, double slotRef)
      {
         this.trans = trans;
         this.path = shape;
         this.preRoundingBounds = preRoundingBounds;
         this.roundingApplied = roundingApplied;
         this.clampRef = clampRef;
         this.slotRef = slotRef;
      }

      AffineTransform trans; // transform as of last path0
      Shape path; // transformed shape ready for drawing
      Rectangle2D preRoundingBounds; // bounds before rounding was applied
      boolean roundingApplied; // true if corner rounding changed the shape
      double clampRef; // unclamped thickness the width clamp scaled from, 0 if none
      double slotRef; // slot width in screen pixels for clampRef, 0 if none
   }

   /**
    * Return true if this bar extends in the negative direction (below/left of baseline).
    */
   public boolean isNegative() {
      return negative;
   }

   /**
    * Get the screen-space bounds of the bar before corner rounding was applied.
    * Used for region metadata so the frontend can reconstruct the correct rounded shape.
    */
   public Rectangle2D getPreRoundingBounds() {
      getPath(); // ensure cache is populated
      CachedShape cached = this.cachedShape.get();

      if(cached != null && cached.roundingApplied) {
         return cached.preRoundingBounds;
      }

      return getBounds();
   }

   /**
    * Get the corner radius fraction this bar draws with, after the corner floor.
    */
   public double getEffectiveCornerRadius() {
      IntervalElement elem = (IntervalElement) ((ElementGeometry) getGeometry()).getElement();
      // a classic bar needs no path to know its corner
      return elem.isCornerFloor() ? cornerFraction(elem, getPreRoundingBounds())
         : elem.getCornerRadius();
   }

   // the corner fraction for a bar with these pre-rounding screen bounds
   private double cornerFraction(IntervalElement elem, Rectangle2D bounds) {
      if(!elem.isCornerFloor()) {
         return elem.getCornerRadius();
      }

      // a bar rounded on all four corners takes its corner from its short side
      double side = isRoundedAllRound(elem)
         ? Math.min(bounds.getWidth(), bounds.getHeight())
         : GTool.isHorizontal(getScreenTransform()) ? bounds.getWidth() : bounds.getHeight();
      return flooredCornerFraction(elem.getCornerRadius(), side);
   }

   // whether this bar draws as one shape rounded on all four corners
   private boolean isRoundedAllRound(IntervalElement elem) {
      if(!elem.isRoundAllCorners()) {
         return false;
      }

      IntervalGeometry geom = (IntervalGeometry) getGeometry();
      // a segment of a taller stack rounds only the stack's ends, by its thickness
      return !elem.isStack() || geom.isStackOutermost() && geom.isStackInnermost();
   }

   /**
    * Check if this bar's thickness is clamped to MIN_BAR_PX..MAX_BAR_PX. A bar that overlays
    * another follows the bar it overlays.
    */
   private boolean isWidthClamped() {
      if(overShape != null) {
         return overlaidBounds != null;
      }

      IntervalElement elem = (IntervalElement) ((ElementGeometry) getGeometry()).getElement();
      return elem.isWidthClamp() && !(this instanceof Bar3DVO) && !isPolar() &&
         (elem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) == 0;
   }

   // the thickness of a bar with these screen bounds
   private double getThickness(Rectangle2D bounds) {
      return GTool.isHorizontal(getScreenTransform()) ? bounds.getWidth() : bounds.getHeight();
   }

   // the scale that brings a thickness into minPx..MAX_BAR_PX
   private static double getClampRatio(double thickness, double minPx) {
      return thickness > 0
         ? Math.min(MAX_BAR_PX, Math.max(minPx, thickness)) / thickness : 1;
   }

   // the thinnest this bar draws: MIN_BAR_PX, or its share of a slot too narrow for that
   private double getMinBarPx(double slotPx) {
      return Math.min(MIN_BAR_PX, slotPx / clusterSize);
   }

   // scale a screen path along the bar thickness about the cluster centre
   private Shape scaleThickness(Shape path, double ratio) {
      if(ratio == 1) {
         return path;
      }

      AffineTransform screen = getScreenTransform();
      Rectangle2D own = shape.getBounds2D();
      Point2D center = screen.transform(clusterCenter != null ? clusterCenter
         : new Point2D.Double(own.getCenterX(), own.getCenterY()), null);
      AffineTransform trans = new AffineTransform();

      trans.translate(center.getX(), center.getY());

      if(GTool.isHorizontal(screen)) {
         trans.scale(ratio, 1);
      }
      else {
         trans.scale(1, ratio);
      }

      trans.translate(-center.getX(), -center.getY());
      return trans.createTransformedShape(path);
   }

   /**
    * Apply rounding to a stacked bar segment. Any segment whose bounds fall within the
    * arc zone of the outer (or inner, if roundAllCorners) end is clipped against the
    * full-bar rounded shape so the arc continues visually across segment boundaries.
    */
   private static Shape applyStackRounding(Shape path0, IntervalGeometry geom,
                                           IntervalElement ielem, double r,
                                           int openDir, boolean stdOrientation)
   {
      // negGrp=false stacks (e.g. waterfall) carry signed values; use magnitude.
      double totalStackInterval = Math.abs(geom.getTotalStackInterval());

      if(totalStackInterval == 0 || geom.getInterval() == 0) {
         return path0;
      }

      Rectangle2D segBounds = path0.getBounds2D();
      double segDim = stdOrientation ? segBounds.getHeight() : segBounds.getWidth();
      double barWidth = stdOrientation ? segBounds.getWidth() : segBounds.getHeight();

      ArcZoneInfo zones = computeArcZones(
         geom, r, barWidth, segDim, ielem.isRoundAllCorners());

      if(!zones.inOuterArcZone() && !zones.inInnerArcZone()) {
         return path0;
      }

      // single-segment stack: round all if roundAllCorners, else just outer end
      if(geom.isStackOutermost() && geom.isStackInnermost()) {
         boolean roundAll = ielem.isRoundAllCorners();
         return buildRoundedBarShape(segBounds, r, openDir, roundAll);
      }

      Rectangle2D fullBounds = computeFullBarBounds(
         segBounds, stdOrientation, openDir,
         geom.getInterval(), Math.abs(geom.getCumulativeStackInterval()),
         totalStackInterval);

      Area result = new Area(segBounds);

      if(zones.inOuterArcZone()) {
         Shape outerShape = buildRoundedBarShape(fullBounds, r, openDir, false);
         result.intersect(new Area(outerShape));
      }

      if(zones.inInnerArcZone()) {
         int baseDir = openDir ^ 1;
         Shape innerShape = buildRoundedBarShape(fullBounds, r, baseDir, false);
         result.intersect(new Area(innerShape));
      }

      return result;
   }

   /**
    * Mark a funnel facet as shaped, scoping the guard per-coordinate rather than per-element.
    *
    * In a faceted (multi-dimension) funnel chart, every facet shares the same GraphElement
    * instance but is laid out in its own sub-graph with its own dodge() pass and its own
    * coordinate. The "_funnel_shaped_" hint therefore holds a set of the coordinates already
    * shaped (identity-based, since each facet has a distinct Coordinate instance) instead of a
    * single boolean. The first bar of a facet records its coordinate and proceeds with the
    * reshaping; later bars in the same facet pass the same coordinate and are de-duplicated.
    *
    * @return true if this coordinate had not been shaped yet (caller should proceed),
    *         false if it was already shaped (caller should return early).
    */
   static boolean markFunnelShaped(GraphElement elem, Coordinate coord) {
      @SuppressWarnings("unchecked")
      Set<Coordinate> shaped = (Set<Coordinate>) elem.getHint("_funnel_shaped_");

      if(shaped == null) {
         shaped = Collections.newSetFromMap(new IdentityHashMap<>());
         elem.setHint("_funnel_shaped_", shaped);
      }

      return shaped.add(coord);
   }

   /**
    * Compute the full-bar screen bounds from a single segment's position within the stack.
    */
   static Rectangle2D computeFullBarBounds(
      Rectangle2D segBounds, boolean vertical, int openDir,
      double interval, double cumulative, double totalStackInterval)
   {
      double segDim = vertical ? segBounds.getHeight() : segBounds.getWidth();
      double scale = segDim / Math.abs(interval);
      double stackDim = totalStackInterval * scale;
      double innerOffset = (cumulative - Math.abs(interval)) * scale;

      if(vertical) {
         double fullBarY;

         if(openDir == 1) {
            // open at top (y+h): inner end at bottom
            fullBarY = segBounds.getY() - innerOffset;
         }
         else {
            // open at bottom (y): inner end at top
            fullBarY = segBounds.getY() + segBounds.getHeight() + innerOffset - stackDim;
         }

         return new Rectangle2D.Double(
            segBounds.getX(), fullBarY, segBounds.getWidth(), stackDim);
      }
      else {
         double fullBarX;

         if(openDir == 2) {
            // open at right (x+w): inner end at left
            fullBarX = segBounds.getX() - innerOffset;
         }
         else {
            // open at left (x): inner end at right
            fullBarX = segBounds.getX() + segBounds.getWidth() + innerOffset - stackDim;
         }

         return new Rectangle2D.Double(
            fullBarX, segBounds.getY(), stackDim, segBounds.getHeight());
      }
   }

   /**
    * Build a rounded-corner bar shape.
    *
    * @param bounds          screen-space bounding rectangle of the bar
    * @param radiusFraction  fraction of bar width (or height for horizontal) to use as arc radius
    * @param direction       open-end direction (Y-up coords): 0=bottom (y), 1=top (y+h), 2=right (x+w), 3=left (x)
    * @param roundAllCorners true to round all four corners equally via RoundRectangle2D;
    *                        false to round only the open (value) end corners
    */
   static Shape buildRoundedBarShape(Rectangle2D bounds, double radiusFraction,
                                      int direction, boolean roundAllCorners)
   {
      double x = bounds.getX();
      double y = bounds.getY();
      double w = bounds.getWidth();
      double h = bounds.getHeight();
      double shortDim = Math.min(w, h);
      double arc = Math.min(radiusFraction * shortDim, shortDim / 2);

      if(roundAllCorners) {
         return new RoundRectangle2D.Double(x, y, w, h, arc * 2, arc * 2);
      }

      arc = direction < 2
         ? Math.min(radiusFraction * w, Math.min(w / 2, h))
         : Math.min(radiusFraction * h, Math.min(h / 2, w));

      GeneralPath path = new GeneralPath();

      switch(direction) {
         case 0: // open end at bottom (y); round bottom-left, bottom-right
            path.moveTo(x + arc, y);
            path.lineTo(x + w - arc, y);
            path.quadTo(x + w, y, x + w, y + arc);   // bottom-right
            path.lineTo(x + w, y + h);
            path.lineTo(x, y + h);
            path.lineTo(x, y + arc);
            path.quadTo(x, y, x + arc, y);            // bottom-left
            break;

         case 1: // open end at top (y+h); round top-left, top-right
            path.moveTo(x, y);
            path.lineTo(x + w, y);
            path.lineTo(x + w, y + h - arc);
            path.quadTo(x + w, y + h, x + w - arc, y + h); // top-right
            path.lineTo(x + arc, y + h);
            path.quadTo(x, y + h, x, y + h - arc);          // top-left
            break;

         case 2: // right — open end at right; round top-right, bottom-right
            path.moveTo(x, y);
            path.lineTo(x + w - arc, y);
            path.quadTo(x + w, y, x + w, y + arc);          // top-right
            path.lineTo(x + w, y + h - arc);
            path.quadTo(x + w, y + h, x + w - arc, y + h);  // bottom-right
            path.lineTo(x, y + h);
            break;

         case 3: // left — open end at left; round top-left, bottom-left
            path.moveTo(x + arc, y);
            path.lineTo(x + w, y);
            path.lineTo(x + w, y + h);
            path.lineTo(x + arc, y + h);
            path.quadTo(x, y + h, x, y + h - arc);  // bottom-left
            path.lineTo(x, y + arc);
            path.quadTo(x, y, x + arc, y);           // top-left
            break;

         default:
            throw new IllegalArgumentException("direction: " + direction);
      }

      path.closePath();
      return path;
   }

   /**
    * Get a rectangle of a length along the value axis that starts at a bar's base edge (the end
    * opposite its open end) and runs toward its open end.
    *
    * @param bounds    screen-space bounding rectangle of the bar
    * @param length    the length along the value axis, in screen pixels
    * @param direction open-end direction, as in {@link #buildRoundedBarShape}
    */
   static Rectangle2D growFromBase(Rectangle2D bounds, double length, int direction) {
      double x = bounds.getX();
      double y = bounds.getY();
      double w = bounds.getWidth();
      double h = bounds.getHeight();

      return switch(direction) {
         case 0 -> new Rectangle2D.Double(x, y + h - length, w, length);
         case 1 -> new Rectangle2D.Double(x, y, w, length);
         case 2 -> new Rectangle2D.Double(x, y, length, h);
         case 3 -> new Rectangle2D.Double(x + w - length, y, length, h);
         default -> throw new IllegalArgumentException("direction: " + direction);
      };
   }

   /**
    * Floor a corner radius fraction so the corner of a bar this thick is at least 2px, or a
    * quarter of a thinner bar. A zero fraction or thickness is returned unchanged.
    *
    * @param fraction  corner radius as a fraction of the bar thickness
    * @param thickness bar thickness in screen pixels
    */
   public static double flooredCornerFraction(double fraction, double thickness) {
      if(fraction <= 0 || thickness <= 0) {
         return fraction;
      }

      return Math.max(fraction * thickness, Math.min(MIN_CORNER_ARC, thickness / 4)) / thickness;
   }

   /**
    * The thinnest a width-clamped bar draws when its slot holds it, in screen pixels.
    */
   static final double MIN_BAR_PX = 3;
   /**
    * The thickest a width-clamped bar draws, in screen pixels.
    */
   static final double MAX_BAR_PX = 32;
   private static final double MIN_CORNER_ARC = 2;
   private static final int BAR_MIN_WIDTH = 10;
   /**
    * Result of arc zone detection for a stacked bar segment.
    */
   public record ArcZoneInfo(double stackDim, double arc,
                      double distFromOuter, double distFromInner,
                      boolean inOuterArcZone, boolean inInnerArcZone) {}

   /**
    * Compute arc zone information for a stacked bar segment.
    */
   public static ArcZoneInfo computeArcZones(IntervalGeometry geom, double r,
                                      double barWidth, double segDim,
                                      boolean roundAllCorners)
   {
      // negGrp=false stacks (e.g. waterfall) carry signed values; use magnitude.
      double totalStackInterval = Math.abs(geom.getTotalStackInterval());
      double scale = segDim / Math.abs(geom.getInterval());
      double stackDim = totalStackInterval * scale;
      double cumulative = Math.abs(geom.getCumulativeStackInterval());

      double arc = Math.min(r * barWidth, Math.min(barWidth / 2, stackDim));
      double distFromOuter = (totalStackInterval - cumulative) * scale;
      double distFromInner = (cumulative - Math.abs(geom.getInterval())) * scale;

      boolean inOuterArcZone = distFromOuter < arc;
      boolean inInnerArcZone = roundAllCorners && distFromInner < arc;

      return new ArcZoneInfo(stackDim, arc, distFromOuter, distFromInner,
                             inOuterArcZone, inInnerArcZone);
   }

   private static final int BAR_PREFERRED_WIDTH = 16;

   protected Shape shape; // the shape to draw for this vo
   private Shape overShape;
   private Shape geomShape;
   private boolean negative = false;
   private VOText vtext;
   private boolean fitHidden;
   private static final double VALUE_FIT_INSET_Y = 3;
   // negative: the label box may pass each side of the bar by 1px
   private static final double VALUE_FIT_INSET_X = -1;
   private VOText stackText;
   private Coordinate coord;
   private boolean has_border = false;
   // a funnel stage's place from the top and the number of stages, -1 for no stage
   private int stage = -1;
   private int stageCount = 0;
   // the share of the bar that is done (a Gantt Progress), NaN for a plain bar
   private double progress = Double.NaN;
   // the done share's extent along the bar in logic space, from the Start end
   private double progressFrom;
   private double progressTo;
   // the Gantt baseline's extent along the bar in logic space, NaN for none
   private double baselineFrom = Double.NaN;
   private double baselineTo = Double.NaN;
   // a segment kept only for its baseline strip, with no bar to draw
   private boolean stripOnly;
   // the color of a summary bar (a collapsed Gantt group's roll-up), null for a normal bar
   private Color summaryColor;
   // how the Gantt critical path draws the bar, IntervalGeometry.NONE when it is off
   private int criticalState = IntervalGeometry.NONE;
   // the slack hatch's extent along the bar in logic space, NaN for none
   private double slackFrom = Double.NaN;
   private double slackTo = Double.NaN;
   // the graph the bar is laid out in (critical path bars only): layout state
   private transient volatile VGraph lvgraph;
   // the critical path halo: its gap outside the bar, corner, line, dashes and fill alpha
   private static final double HALO_GAP = 4;
   // the edge of a critical bar
   private static final GLine CRITICAL_EDGE = new GLine(0, 1.2);
   private static final double HALO_CORNER = 6;
   private static final float HALO_LINE_WIDTH = 1.3f;
   private static final float[] HALO_DASH = { 4, 3 };
   private static final double HALO_ALPHA = 0.14;
   private static final double HALO_DARK_ALPHA = 0.16;
   // the slack hatch: its line spacing and width, corner and edge dashes
   private static final double HATCH_SPACING = 5;
   private static final float HATCH_LINE_WIDTH = 1.4f;
   private static final double HATCH_CORNER = 3;
   private static final float[] HATCH_DASH = { 3, 2 };
   // the centre a clamped bar scales about, pre-screen; null for its own centre
   private Point2D clusterCenter;
   // the bars dodged into this bar's slot, which share its width floor
   private int clusterSize = 1;
   // the unclamped pre-screen bounds of the clamped bar this bar overlays
   private Rectangle2D overlaidBounds;
   // cached value
   private SoftReference<CachedShape> cachedShape = new SoftReference<>(null);
}
