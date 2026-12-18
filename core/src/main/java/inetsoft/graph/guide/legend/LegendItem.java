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
import inetsoft.graph.aesthetic.LineFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GTool;
import inetsoft.util.Tool;

import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RectangularShape;
import java.awt.geom.RoundRectangle2D;
import java.text.Format;

/**
 * Legend item.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public abstract class LegendItem extends BoundedContainer {
   /**
    * Constructor.
    * @param label the item show string.
    * @param value the symbol's type.
    * @param frame the legend frame to create item.
    */
   public LegendItem(Object label, Object value, VisualFrame frame) {
      this.value = value;
      this.frame = frame;

      TextSpec spec0 = frame.getLegendSpec().getTextSpec();

      // if label is from explicitly defined alias, don't format
      if(!Tool.equals(label, value) && spec0 != null) {
         spec0 = spec0.clone();
         spec0.setFormat(null);
      }

      Insets padding = frame.getLegendSpec().getPadding();

      if(padding != null) {
         topPadding = padding.top;
         bottomPadding = padding.bottom;
      }

      symbolSize = frame.getLegendSpec().getSymbolSize();

      // use value instead, or VLabel format will cause error
      vlabel = new VLabel(label, spec0);
      vlabel.setAlignmentX(GraphConstants.LEFT_ALIGNMENT);
      vlabel.setAlignmentY(GraphConstants.MIDDLE_ALIGNMENT);
      addVisual(vlabel);
      initSizes();
   }

   /**
    * Set the format of a label that shows its value. An alias label stays unformatted.
    */
   void setLabelFormat(Format fmt) {
      TextSpec spec = vlabel.getTextSpec();

      if(spec.getFormat() == null) {
         return;
      }

      spec = spec.clone();
      spec.setFormat(fmt);
      vlabel.setTextSpec(spec);
      // drop the text and sizes measured with the old format
      vlabel.setLabel(vlabel.getLabel());
      vlabel.invalidate();
      initSizes();
   }

   /**
    * Set whether the item lays out and paints with the modern spacing (label band between the
    * paddings, centred symbol). Set by Legend from EGraph.isLegendModernSpacing; false is the
    * classic layout.
    */
   void setModernSpacing(boolean modernSpacing) {
      this.modernSpacing = modernSpacing;
   }

   boolean isModernSpacing() {
      return modernSpacing;
   }

   /**
    * Set whether a cut label ends in an ellipsis character instead of "..".
    */
   void setEllipsis(boolean ellipsis) {
      vlabel.setEllipsis(ellipsis);
      initSizes();
   }

   /**
    * Get the value of the legend item.
    * @return value the symbol's type.
    */
   public Object getValue() {
      return value;
   }

   /**
    * Get label.
    */
   public String getLabel() {
      return vlabel.getText();
   }

   /**
    * Get minimum width of the item.
    * @return item minimum width.
    */
   @Override
   protected double getMinWidth0() {
      return minW;
   }

   /**
    * Get minimum height of the item.
    * @return item minimum height.
    */
   @Override
   protected double getMinHeight0() {
      return minH;
   }

   /**
    * Get maximum width of the item.
    * @return item maximum width.
    */
   @Override
   protected double getPreferredWidth0() {
      return preferW;
   }

   /**
    * Get preferred width of the item.
    * @return item preferred width.
    */
   @Override
   protected double getPreferredHeight0() {
      return preferH;
   }

   /**
    * Get the preferred width of the symbol and the label, without the padding after the label.
    */
   double getContentWidth() {
      return preferW - getEndPadding();
   }

   /**
    * Get the padding the preferred width keeps after the label.
    */
   double getEndPadding() {
      return LEFT_PADDING + RIGHT_PADDING;
   }

   /**
    * Set the room the bounds keep before the symbol and after the label, 0 for none. Set before
    * layout.
    */
   void setMargins(double before, double after) {
      this.before = before;
      this.after = after;
   }

   /**
    * Get the x of the symbol's left edge, after the room before it.
    */
   public double getSymbolX() {
      return getPosition().getX() + before;
   }

   /**
    * Get maximum width of the item.
    * @return item maximum width.
    */
   public double getMaxWidth() {
      return maxW;
   }

   /**
    * Get maximum height of the item.
    * @return item height width.
    */
   public double getMaxHeight() {
      return maxH;
   }

   /**
    * Init min size, preferred size, max size.
    */
   private void initSizes() {
      double symbolW = 0;

      if(frame instanceof LineFrame) {
         symbolW = LINESYMBOL_WIDTH;
      }
      else {
         symbolW = symbolSize;
      }

      double labelMinH = vlabel.getMinHeight();
      double labelPrefH = vlabel.getPreferredHeight();

      // null or empty label should still account for height
      if(labelMinH == 0 && labelPrefH == 0) {
         labelMinH = vlabel.getPreferredHeight("A");
         labelPrefH = vlabel.getPreferredHeight("A");
      }

      minW = symbolW + GAP + vlabel.getWidth(MIN_CHAR_COUNT) + LEFT_PADDING + RIGHT_PADDING;
      minH = topPadding + bottomPadding + Math.max(labelMinH, symbolSize + 2);

      preferW = symbolW + GAP + vlabel.getPreferredWidth() + LEFT_PADDING + RIGHT_PADDING;
      preferH = topPadding + bottomPadding + Math.max(labelMinH, symbolSize + 2);

      maxW = symbolW + GAP + vlabel.getPreferredWidth() + LEFT_PADDING + RIGHT_PADDING;
      maxH = topPadding + bottomPadding + Math.max(labelPrefH, symbolSize + 2);
   }

   /**
    * Get the legend frame of this legend.
    * @return item's frame.
    */
   public VisualFrame getVisualFrame() {
      return frame;
   }

   /**
    * Get the symbol size for this legend item.
    */
   protected int getSymbolSize() {
      return symbolSize;
   }

   /**
    * Paint the item.
    * @param g is the graphics context.
    */
   @Override
   public void paint(Graphics2D g) {
      if(!modernSpacing) {
         double height = getSize().getHeight();

         // the padding left logic has moved to VLegend
         paintSymbol(g, getSymbolX(),
                     getPosition().getY() + (height - symbolSize) / 2);
         vlabel.paint(g);
         return;
      }

      double bandH = getSize().getHeight() - topPadding - bottomPadding;

      // the padding left logic has moved to VLegend
      // center the symbol in the content band (between the paddings), same as the label
      paintSymbol(g, getSymbolX(),
                  getPosition().getY() + bottomPadding + (bandH - symbolSize) / 2);
      // Pass false to suppress the VLabel's own background fill. The legend-level
      // background is already painted by Legend.paintBg() before items are drawn,
      // so re-painting it per-label would overdraw with potentially mismatched alpha.
      vlabel.paint(g, false);
   }

   /**
    * Layout.
    */
   public void layout() {
      // the symbol and the label, without the room around them
      double width = getSize().getWidth() - before - after;
      // the label fills the content band [y + bottomPadding, y + height - topPadding]
      // (y-up) so it stays centered on the symbol for any top/bottom padding
      double bandH = modernSpacing ?
         getSize().getHeight() - topPadding - bottomPadding : getSize().getHeight();
      // the classic label starts one padding step above the item origin and is as tall as the item
      double labelY = modernSpacing ? bottomPadding : bottomPadding - topPadding;
      Point2D pos = new Point2D.Double(getSymbolX(), getPosition().getY());

      // the padding left logic has moved to VLegend
      if(frame instanceof LineFrame) {
         pos = new Point2D.Double(pos.getX() + LINESYMBOL_WIDTH + GAP,
                                  pos.getY() + labelY);

         vlabel.setSize(new DimensionD(width - LINESYMBOL_WIDTH - GAP, bandH));
         vlabel.setPosition(pos);
      }
      else {
         pos = new Point2D.Double(pos.getX() + symbolSize + GAP,
                                  pos.getY() + labelY);

         vlabel.setSize(new DimensionD(width - symbolSize - GAP, bandH));
         vlabel.setPosition(pos);
      }

      pos = new Point2D.Double(pos.getX(), pos.getY() + bandH / 2);
      Point2D offset = vlabel.getRotationOffset(pos, GraphConstants.RIGHT);
      vlabel.setOffset(offset);
   }

   /**
    * Set the color for drawing item symbol.
    */
   public void setSymbolColor(Color c) {
      this.symbolClr = c;
   }

   /**
    * Get the color for drawing item symbol.
    */
   public Color getSymbolColor() {
      return GTool.getColor(symbolClr, alpha);
   }

   /**
    * Paint the symbol at the specified location.
    * @param x is the symbol position x.
    * @param y is the symbol position y.
    */
   protected abstract void paintSymbol(Graphics2D g, double x, double y);

   /**
    * Paint the symbol at the specified location, as a key swatch.
    * @param x is the symbol position x.
    * @param y is the symbol position y.
    */
   public void paintKeySymbol(Graphics2D g, double x, double y) {
      paintSymbol(g, x, y);
   }

   /**
    * Paint the symbol at the specified location, as a key swatch scaled about (x, y).
    * @param x is the symbol position x.
    * @param y is the symbol position y.
    * @param scale the swatch size over the symbol size.
    */
   public void paintKeySymbol(Graphics2D g, double x, double y, double scale) {
      Graphics2D g2 = (Graphics2D) g.create();

      try {
         g2.translate(x, y);
         g2.scale(scale, scale);
         paintKeySymbol(g2, 0, 0);
      }
      finally {
         g2.dispose();
      }
   }

   /**
    * Get the width the symbol takes, the line width for a line frame.
    */
   public double getKeySymbolWidth() {
      return frame instanceof LineFrame ? LINESYMBOL_WIDTH : getSymbolSize();
   }

   /**
    * Get the gap between the symbol and the label.
    */
   public int getKeyLabelGap() {
      return GAP;
   }

   /**
    * Get the symbol size for this legend item.
    */
   public int getKeySymbolSize() {
      return getSymbolSize();
   }

   /**
    * Build the swatch rect honoring LegendSpec.isSymbolRoundCorners().
    */
   protected RectangularShape createSymbolRect(double x, double y, double w, double h) {
      return createSymbolRect(x, y, w, h, true);
   }

   /**
    * Build the swatch rect; allowRound=false forces a sharp rect even when the
    * spec asks for rounded corners (used for narrow size-legend bars).
    */
   protected RectangularShape createSymbolRect(double x, double y, double w, double h,
                                               boolean allowRound)
   {
      if(allowRound && getSymbolSpec().isSymbolRoundCorners()) {
         double arc = Math.min(w, h) * SYMBOL_CORNER_RADIUS_RATIO * 2;
         return new RoundRectangle2D.Double(x, y, w, h, arc, arc);
      }

      return new Rectangle2D.Double(x, y, w, h);
   }

   /**
    * Paint the symbol from a spec other than the frame's, or from the frame's when null.
    */
   public void setKeySymbolSpec(LegendSpec spec) {
      symbolSpec = spec;
      symbolSize = getSymbolSpec().getSymbolSize();
      initSizes();
   }

   /**
    * Get the spec the symbol is painted from.
    */
   protected LegendSpec getSymbolSpec() {
      return symbolSpec != null ? symbolSpec : frame.getLegendSpec();
   }

   /**
    * Set the color alpha of symbol.
    * @param alpha the color alpha.
    */
   void setAlpha(double alpha) {
      this.alpha = alpha;
   }

   /**
    * Get the color alpha of symbol.
    * @return the symbol color alpha.
    */
   double getAlpha() {
      return this.alpha;
   }

   public String toString() {
      return super.toString() + "[" + value + "]";
   }

   public static final int DEFAULT_SYMBOL_SIZE = 12;
   /** Corner-radius of legend symbols, as a fraction of symbol size. */
   static final double SYMBOL_CORNER_RADIUS_RATIO = 0.3;
   protected static final int LINESYMBOL_WIDTH = 30;
   protected static final Color SYMBOL_BORDER = new Color(0xa3, 0xa3, 0xa3);
   protected static final Color SYMBOL_COLOR = new Color(0x759595);
   private int symbolSize = DEFAULT_SYMBOL_SIZE;
   private LegendSpec symbolSpec;
   private static final int TOP_PADDING = 0;
   private static final int BOTTOM_PADDING = 1;
   private static final int LEFT_PADDING = 5;
   private static final int RIGHT_PADDING = 0;
   private static final int GAP = 5;
   private static final int MIN_CHAR_COUNT = 4;

   private Object value;
   private VisualFrame frame;
   private VLabel vlabel;
   private double minW = 0;
   private double minH = 0;
   private double preferW = 0;
   private double preferH = 0;
   private double maxW = 0;
   private double maxH = 0;
   private Color symbolClr = SYMBOL_COLOR;
   private double alpha = 1;
   private boolean modernSpacing = false;
   private int topPadding = TOP_PADDING;
   private int bottomPadding = BOTTOM_PADDING;
   private double before = 0; // room in the bounds before the symbol
   private double after = 0; // room in the bounds after the label
}
