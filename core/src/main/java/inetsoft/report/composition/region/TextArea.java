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
package inetsoft.report.composition.region;

import inetsoft.graph.element.PointElement;
import inetsoft.graph.visual.CircularVOText;
import inetsoft.graph.visual.VOText;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.*;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/**
 * TextArea defines the method of write data to an OutputStream and parse it
 * from an InputStream.
 *
 * @version 10.1
 * @author InetSoft Technology Corp
 */
public class TextArea extends InteractiveArea implements MenuArea, RollOverArea,
                                                         GraphComponentArea
{
   /**
    * Constructor.
    */
   public TextArea(VOText text, AffineTransform trans, IndexedSet<String> palette) {
      super(text, trans, palette);

      this.votext = text;
      setMeasureName(GraphUtil.getOriginalCol(text.getMeasureName()));
      setColIndex(text.getColIndex());

      if(text.getGraphElement() instanceof PointElement) {
         PointElement point = (PointElement) text.getGraphElement();

         if(point.isWordCloud() && point.getTextFrame() != null) {
            setMeasureName(point.getTextFrame().getField());
         }
      }
   }

   @Override
   public Region[] getRegions() {
      if(votext instanceof CircularVOText) {
         Polygon poly = ((CircularVOText) votext).getPolyBounds();

         if(poly == null) {
            return new Region[0];
         }

         Point2D p = getRelPos();
         int[] ypoints = new int[poly.ypoints.length];
         int[] xpoints = new int[poly.xpoints.length];

         for(int i = 0; i < ypoints.length; i++) {
            Point2D ptSrc = new Point2D.Double(poly.xpoints[i], poly.ypoints[i]);
            Point2D ptDst = new Point2D.Double();
            ptDst = trans.transform(ptSrc, ptDst);
            ypoints[i] = (int) (ptDst.getY() - p.getY());
            xpoints[i] = (int) (ptDst.getX() - p.getX());
         }

         return new Region[] { new PolygonRegion(xpoints, ypoints, poly.npoints) };
      }

      Region[] regions = super.getRegions();
      double[] box = getTextBox();

      // a linked flat label with a hover cue: the hit region is the text plus the same margin on
      // each side. The label bounds put the text off centre, which left less margin on one side
      // than on the other. Only the sides move; the cursor, tooltip and cue share this region.
      if(box != null && Math.abs(box[4]) < 1e-6 && regions.length == 1 &&
         regions[0] instanceof RectangleRegion)
      {
         Rectangle2D.Double b = ((RectangleRegion) regions[0]).getDoubleBounds();
         double x0 = Math.min(box[0], box[2]) - CUE_MARGIN;
         double x1 = Math.max(box[0], box[2]) + CUE_MARGIN;
         return new Region[] { new RectangleRegion(
            new Rectangle2D.Double(x0, b.y, x1 - x0, b.height)) };
      }

      return regions;
   }

   /**
    * Get the data info for this area.
    */
   @Override
   public ChartAreaInfo getChartAreaInfo() {
      boolean wordcloud = false;

      if(votext != null) {
         if(votext.getGraphElement() instanceof PointElement) {
            wordcloud = ((PointElement) votext.getGraphElement()).isWordCloud();
         }
      }

      ChartAreaInfo info = ChartAreaInfo.createText(
              votext != null && votext.isValueText());
      info.setProperty("column", getMeasureName());
      info.setProperty("row", getRowIndex());

      return info;
   }

   /**
    * Paint area.
    * @param g the graphic of the area.
    */
   @Override
   public void paintArea(Graphics g, Color color) {
      Region region = getRegion();

      if(region instanceof RectangleRegion) {
         ((RectangleRegion) region).fill(g, color);
      }
      else if(region instanceof PolygonRegion) {
         g.setColor(color);
         ((PolygonRegion) region).fillPolygon(g);
      }
   }

   /**
    * Get all the area which this contains.
    */
   @Override
   public DefaultArea[] getAllAreas() {
      return new DefaultArea[] {this};
   }

   /**
    * Method to test whether regions contain the specified point.
    * @param point the specified point.
    */
   @Override
   public boolean contains(Point point) {
      return getRegion().contains(point.x, point.y);
   }

   /**
    * Get the visual text this area stands for.
    */
   public VOText getVOText() {
      return votext;
   }

   /**
    * Set the colour the text is drawn in, the baseline of the text and that the tile draws it,
    * for the client's hover cue. Only set for a linked label of a modern chart the client may
    * draw a cue under.
    * @param baseline {startX, startY, endX, endY, lineHeight} of the text in graph coordinates
    *                 (y up), see {@link VOText#getTextBaseline()}.
    */
   public void setCue(Color color, double[] baseline) {
      this.labelColor = color;
      this.baseline = baseline;
   }

   /**
    * Get the colour the text is drawn in.
    * @return null if not set, see {@link #setCue(Color, double[])}.
    */
   public Color getLabelColor() {
      return baseline == null ? null : labelColor;
   }

   /**
    * Get whether the tile draws the label. Every text area is of a drawn label (a hidden label
    * gets no area).
    * @return null if the cue is not set, see {@link #setCue(Color, double[])}.
    */
   public Boolean getDrawn() {
      return baseline == null ? null : Boolean.TRUE;
   }

   /**
    * Get the baseline of the text in region coordinates (the coordinates of the regions of this
    * area): {startX, startY, endX, endY, angle, textHeight}, the angle in degrees (y down,
    * clockwise positive).
    * @return the text box, or null if not set or not known.
    */
   public double[] getTextBox() {
      if(baseline == null) {
         return null;
      }

      Point2D p = getRelPos();
      AffineTransform toArea = AffineTransform.getTranslateInstance(-p.getX(), -p.getY());
      toArea.concatenate(trans);
      double[] pts = { baseline[0], baseline[1], baseline[2], baseline[3] };
      toArea.transform(pts, 0, pts, 0, 2);
      double angle = Math.toDegrees(Math.atan2(pts[3] - pts[1], pts[2] - pts[0]));

      return new double[] { pts[0], pts[1], pts[2], pts[3], angle, baseline[4] };
   }

   /** The margin of the hit region of a label with a hover cue, on each side of the text. */
   private static final double CUE_MARGIN = 3.5;
   private VOText votext;
   private Color labelColor;
   private double[] baseline;
}
