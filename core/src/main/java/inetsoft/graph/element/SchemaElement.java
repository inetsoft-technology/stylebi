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

import com.inetsoft.build.tern.*;
import inetsoft.graph.GGraph;
import inetsoft.graph.aesthetic.CategoricalFrame;
import inetsoft.graph.aesthetic.CompositeVisualFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.aesthetic.VisualModel;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.SortedDataSet;
import inetsoft.graph.geometry.SchemaGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.schema.SchemaPainter;

import java.awt.Color;
import java.util.*;

/**
 * A schema element is used to add schema visualization to a graph. Schemas
 * are user defined drawing. New schemas can be created by implementing the
 * SchemaPainter.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
@TernClass(url = "#cshid=SchemaElement")
public class SchemaElement extends GraphElement {
   /**
    * Create an empty element. Dims and vars must be added explicitly.
    */
   public SchemaElement() {
      super();
   }

   /**
    * Create a schema element with painter. Dims and vars must be added
    * explicitly.
    * @param painter the specified schema painter.
    */
   @TernConstructor
   public SchemaElement(SchemaPainter painter) {
      this();

      setPainter(painter);
   }

   // set dodge so bars don't overlap
   {
      setCollisionModifier(DODGE_SYMMETRIC);
   }

   /**
    * Get the schema painter.
    */
   @TernMethod
   public SchemaPainter getPainter() {
      return painter;
   }

   /**
    * Set the schema painter. The individual visualization of data points are
    * painted by the schema painter.
    */
   @TernMethod
   public void setPainter(SchemaPainter painter) {
      this.painter = painter;
   }

   /**
    * Get a box plot box's corner radius as a fraction of its short side. A negative value
    * keeps the painter's own corner.
    */
   public double getBoxCornerRadius() {
      return boxCornerRadius;
   }

   /**
    * Set a box plot box's corner radius as a fraction of its short side. The corner is kept at
    * least 2px (or a quarter of a thinner box), and 0 draws square corners. A negative value
    * keeps the painter's own corner.
    */
   public void setBoxCornerRadius(double boxCornerRadius) {
      this.boxCornerRadius = boxCornerRadius;
   }

   /**
    * Check whether a box plot box is 30% of its slot and 6 to 28 screen pixels wide.
    */
   public boolean isBoxWidthRule() {
      return boxWidthRule;
   }

   /**
    * Set whether a box plot box is 30% of its slot and 6 to 28 screen pixels wide.
    */
   public void setBoxWidthRule(boolean boxWidthRule) {
      this.boxWidthRule = boxWidthRule;
   }

   /**
    * Check whether a box plot box is at least 2 screen pixels tall.
    */
   public boolean isBoxHeightFloor() {
      return boxHeightFloor;
   }

   /**
    * Set whether a box plot box is at least 2 screen pixels tall, so identical quartiles draw
    * a thin box rather than a hairline.
    */
   public void setBoxHeightFloor(boolean boxHeightFloor) {
      this.boxHeightFloor = boxHeightFloor;
   }

   /**
    * Check whether a candle body or a stock tick keeps a minimum screen width.
    */
   public boolean isWidthFloor() {
      return widthFloor;
   }

   /**
    * Set whether a candle body is at least 3 screen pixels wide and a stock tick at least 3
    * long, or their share of a slot too narrow for that.
    */
   public void setWidthFloor(boolean widthFloor) {
      this.widthFloor = widthFloor;
   }

   /**
    * Set the card colour a candle body's mask falls back to. The mask takes the colour painted
    * behind the plot, or this card colour where the plot paints none.
    * @param card the card colour, null to draw the mask white.
    */
   public void setMaskFallback(Color card) {
      this.maskFallback = card;
   }

   /**
    * Get the card colour a candle body's mask falls back to, null for a white mask.
    */
   public Color getMaskFallback() {
      return maskFallback;
   }

   /**
    * Check whether the dodged marks of a category run in the order of their legend.
    */
   public boolean isSeriesInLegendOrder() {
      return seriesInLegendOrder;
   }

   /**
    * Set whether the dodged marks of a category run in the order of their legend. The rows are
    * sorted by the aesthetic fields before the marks are created, so the order no longer depends
    * on the order of the rows.
    */
   public void setSeriesInLegendOrder(boolean seriesInLegendOrder) {
      this.seriesInLegendOrder = seriesInLegendOrder;
   }

   /**
    * Add a variable to be plotted using this element.
    * @param col the variable identifier.
    */
   @Override
   @TernMethod
   public void addVar(String col) {
      throw new RuntimeException("Use addSchema to add variables.");
   }

   /**
    * Remove the variable at the specified index.
    * @param idx the dim index.
    */
   @Override
   @TernMethod
   public void removeVar(int idx) {
      super.removeVar(idx);
      schemas.remove(idx);
   }

   /**
    * Add a schema columns binding to this element. Check the schema painter to
    * see what columns are required.
    * @param cols the columns to plot on a schema painter.
    */
   @TernMethod
   public void addSchema(String... cols) {
      super.addVar((cols.length > 0) ? cols[0] : null);
      schemas.add(cols);
   }

   /**
    * Remove all variables.
    */
   @Override
   @TernMethod
   public void clearVars() {
      super.clearVars();
      schemas.clear();
   }

   /**
    * Get all the variables.
    */
   @Override
   @TernMethod
   public String[] getVars() {
      List<String> list = new ArrayList<>();

      for(String[] schema : schemas) {
         list.addAll(Arrays.asList(schema));
      }

      return list.toArray(new String[0]);
   }

   /**
    * Check if the aesthetic frame is supported.
    */
   @Override
   public boolean supportsFrame(VisualFrame frame) {
      return super.supportsFrame(frame) && painter.supportsFrame(frame);
   }

   /**
    * Create the geometry objects for the chartLens.
    * @hidden
    * @param data the chartLens to plot using this element.
    * @param graph the containing graph.
    */
   @Override
   public void createGeometry(DataSet data, GGraph graph) {
      SortedDataSet sdata = sortData(data, graph);
      data = getSortedDataSetInRange(data, sdata);

      VisualModel vmodel = createVisualModel(data);
      int max = getEndRow(data);

      for(int i = getStartRow(data); i < max; i++) {
         if(!isAccepted(data, i)) {
            continue;
         }

         for(String[] vars : schemas) {
            double[] tuple = scale(data, i, vars, graph);

            if(tuple == null || vars.length == 0) {
               continue;
            }

            SchemaGeometry gobj = new SchemaGeometry(this, graph, vars, i, vmodel, tuple);
            gobj.setSubRowIndex(sdata == null ? i : sdata.getBaseRow(i));
            gobj.setRowIndex(getRootRowIndex(data, i));
            gobj.setColIndex(getRootColIndex(data, vars[0]));
            graph.addGeometry(gobj);
         }
      }
   }

   /**
    * Sort the rows by the aesthetic fields so the dodged marks of a category run in the order
    * of their legend.
    * @return the sorted dataset, or null if the series are not put in legend order.
    */
   @Override
   public SortedDataSet sortData(DataSet data, GGraph graph) {
      if(!seriesInLegendOrder) {
         return null;
      }

      SortedDataSet sdata = null;
      // the category itself is placed by its scale
      Set<String> sorted = new HashSet<>(Arrays.asList(getDims()));
      List<VisualFrame> frames = new ArrayList<>();

      for(VisualFrame frame : getVisualFrames()) {
         if(frame instanceof CompositeVisualFrame) {
            CompositeVisualFrame cframe = (CompositeVisualFrame) frame;

            for(int i = 0; i < cframe.getFrameCount(); i++) {
               frames.add(cframe.getFrame(i));
            }
         }
         else if(frame != null) {
            frames.add(frame);
         }
      }

      // categorical frames first, then any other frame on a dimension
      frames.sort(Comparator.comparing((VisualFrame f) -> !(f instanceof CategoricalFrame)));

      for(VisualFrame frame : frames) {
         String field = frame.getField();

         if(field == null || data.indexOfHeader(field) < 0 || data.isMeasure(field) ||
            !sorted.add(field))
         {
            continue;
         }

         Comparator comp = getLegendOrder(frame, data.getComparator(field));

         if(comp == null) {
            continue;
         }

         if(sdata == null) {
            sdata = createSortedDataSet(data, field);
         }
         else {
            sdata.addSortColumn(field, false);
         }

         sdata.setComparator(field, comp);
      }

      return sdata;
   }

   // the order of a categorical frame's legend, else the field's own order
   private static Comparator getLegendOrder(VisualFrame frame, Comparator dataOrder) {
      Scale scale = frame.getScale();

      if(frame instanceof CategoricalFrame && scale instanceof CategoricalScale) {
         // a value missing from the legend sorts last
         return (v1, v2) -> Double.compare(scale.map(v1), scale.map(v2));
      }

      return dataOrder;
   }

   /**
    * Scale the specified tuple using scales defined in the graph.
    * @param data the specified data set.
    * @param r the specified row index.
    * @param graph the specified graph.
    * @return the new tuple as the result.
    */
   private double[] scale(DataSet data, int r, String[] vars, GGraph graph) {
      int dcnt = getDimCount();
      int vcnt = vars.length;
      double[] tuple = new double[dcnt + vcnt];

      for(int i = 0; i < dcnt; i++) {
         String col = getDim(i);
         Scale scale = getOrCreateScale(graph, col, data);
         tuple[i] = scale.map(data.getData(col, r));

         if(Double.isNaN(tuple[i])) {
            return null;
         }
      }

      for(int i = 0; i < vcnt; i++) {
         String col = vars[i];
         Scale scale = getOrCreateScale(graph, col, data);
         Object value = data.getData(col, r);

         if(value == null) {
            return null;
         }

         tuple[dcnt + i] = scale.map(value);

         if(Double.isNaN(tuple[dcnt + i])) {
            return null;
         }
      }

      return tuple;
   }

   @Override
   public boolean equalsContent(Object obj) {
      if(!super.equalsContent(obj)) {
         return false;
      }

      if(obj instanceof SchemaElement) {
         SchemaElement elem = (SchemaElement) obj;
         return schemas.equals(elem.schemas) && Objects.equals(painter, elem.painter) &&
            boxCornerRadius == elem.boxCornerRadius && boxWidthRule == elem.boxWidthRule &&
            boxHeightFloor == elem.boxHeightFloor && widthFloor == elem.widthFloor &&
            Objects.equals(maskFallback, elem.maskFallback) &&
            seriesInLegendOrder == elem.seriesInLegendOrder;
      }

      return false;
   }

   private SchemaPainter painter;
   private List<String[]> schemas = new Vector<>(); // schema columns
   private double boxCornerRadius = -1;
   private boolean boxWidthRule;
   private boolean boxHeightFloor;
   private boolean widthFloor;
   private Color maskFallback;
   private boolean seriesInLegendOrder;
   private static final long serialVersionUID = 1L;
}
