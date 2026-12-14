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
import inetsoft.graph.AxisSpec;
import inetsoft.graph.EGraph;
import inetsoft.graph.GGraph;
import inetsoft.graph.aesthetic.GLine;
import inetsoft.graph.aesthetic.SizeFrame;
import inetsoft.graph.aesthetic.VisualModel;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.SortedDataSet;
import inetsoft.graph.data.SumDataSet;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.geometry.Pie3DGeometry;
import inetsoft.graph.guide.form.BridgeLineForm;
import inetsoft.graph.guide.form.GraphForm;
import inetsoft.graph.guide.form.LineForm;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.OKLab;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.Scale;

import java.awt.Color;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * An interval element is used to add bar or range visualization to a graph.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
@TernClass(url = "#cshid=IntervalElement")
public class IntervalElement extends StackableElement {
   /**
    * Create an empty element. Dims and vars must be added explicitly.
    */
   public IntervalElement() {
   }

   /**
    * Create an interval element for a single column (1d).
    */
   public IntervalElement(String field1) {
      // super() can't be called since 'bases' has not been init'ed
      addVar(field1);
   }

   /**
    * Create an interval element for two columns (2d).
    */
   public IntervalElement(String field1, String field2) {
      // super() can't be called since 'bases' has not been init'ed
      addDim(field1);
      addVar(field2);
   }

   /**
    * Create an interval element for three columns (3d).
    */
   @TernConstructor
   public IntervalElement(String field1, String field2, String field3) {
      // super() can't be called since 'bases' has not been init'ed
      addDim(field1);
      addDim(field2);
      addVar(field3);
   }

   // set dodge so bars don't overlap
   {
      setCollisionModifier(DODGE_SYMMETRIC);
   }

   /**
    * Add a variable to be plotted using this element.
    * @param col the variable identifier.
    */
   @Override
   @TernMethod
   public void addVar(String col) {
      addInterval(null, col);
   }

   /**
    * Remove the variable at the specified index.
    * @param idx the dim index.
    */
   @Override
   @TernMethod
   public void removeVar(int idx) {
      super.removeVar(idx);
      bases.remove(idx);
   }

   /**
    * Set the variable for the base of the interval.
    */
   @TernMethod
   public void setBaseVar(String base) {
      for(int i = 0; i < bases.size(); i++) {
         bases.set(i, base);
      }
   }

   /**
    * Get the interval base variable.
    */
   @TernMethod
   public String getBaseVar(int i) {
      return i < bases.size() ? bases.get(i) : null;
   }

   /**
    * Add an interval to this element.
    * @param col1 the lower bound of the interval.
    * @param col2 the upper bound of the interval.
    */
   @TernMethod
   public void addInterval(String col1, String col2) {
      super.addVar(col2);

      if(col2 != null) {
         bases.add(col1);
      }
   }

   /**
    * Remove all variables.
    */
   @TernMethod
   @Override
   public void clearVars() {
      super.clearVars();
      bases.clear();
   }

   /**
    * Get all the variables.
    */
   @TernMethod
   @Override
   public String[] getVars() {
      List<String> list = new ArrayList();

      for(int i = 0; i < getVarCount(); i++) {
         list.add(getVar(i));
      }

      for(String obj : bases) {
         if(obj != null) {
            list.add(obj);
         }
      }

      return list.toArray(new String[list.size()]);
   }

   /**
    * Create the geometry objects for the chartLens.
    * @hidden
    * @param data the chartLens to plot using this element.
    * @param graph the containing graph.
    */
   @Override
   public void createGeometry(DataSet data, GGraph graph) {
      Coordinate coord = graph.getCoordinate();

      if(is3DPie(coord)) {
         create3DPie(data, graph);
         return;
      }

      boolean stackGroup = isStackGroup();
      boolean stack = isStack();

      // sort data to paint bar from left to right. This is required to
      // paint 3d bar and stack bar properly
      SortedDataSet sdata = sortData(data, graph);

      if(sdata != null) {
         data = sdata;
      }

      VisualModel vmodel = createVisualModel(data);
      double top = Double.NaN, negtop = 0;
      double groupIdx = 0;
      Vector geoms = new Vector(); // geometry objects
      int max = getEndRow(data);
      boolean negGrp = isStackNegative();
      boolean first = true; // first bar on a stack
      IntervalGeometry lastPositive = null; // last positive segment added to the current bar's stack
      IntervalGeometry lastNegative = null; // last negative segment added to the current bar's stack
      IntervalGeometry firstPositive = null; // first positive segment added to the current bar's stack
      IntervalGeometry firstNegative = null; // first negative segment added to the current bar's stack
      double posIntervalSum = 0; // cumulative interval for positive stack
      double negIntervalSum = 0; // cumulative interval for negative stack
      // Bridge lines are a waterfall-only feature. setBridgeLine() is a script-callable
      // (@TernMethod) API on IntervalElement, which is shared by regular bar charts and
      // waterfall charts; guard on the waterfall flag so a script enabling bridge lines on
      // a non-waterfall bar chart is a no-op. (75628)
      double[] prevBridgeX = (bridgeLineStyle != null && waterfall) ? new double[getVarCount()] : null;
      // Half-width (in category-slot units) of the bar at prevBridgeX, so a bridge
      // can inset each end by its own bar's width. (75626)
      double[] prevBridgeHalf = (bridgeLineStyle != null && waterfall) ? new double[getVarCount()] : null;
      List<IntervalGeometry> posStackGeoms = new ArrayList<>();
      List<IntervalGeometry> negStackGeoms = new ArrayList<>();
      // the bars carry their row's progress (a Gantt Progress field)
      boolean progressCol = progressVar != null && data.indexOfHeader(progressVar) >= 0;
      // the bars carry their row's task id (a Gantt Task ID field), for the links
      boolean taskCol = taskVar != null && data.indexOfHeader(taskVar) >= 0;
      // the bars carry their row's baseline dates (the Gantt Baseline Start and End fields)
      boolean baselineCols = baselineStartVar != null && baselineEndVar != null &&
         data.indexOfHeader(baselineStartVar) >= 0 && data.indexOfHeader(baselineEndVar) >= 0;
      // the tasks (with their baseline) that draw a bar, when no data selector leaves out the
      // rows a bar's strip stands for
      Set<List<Object>> barTasks = baselineCols && getGraphDataSelector() == null ?
         getBaselineBarTasks(data, max) : null;
      // the Gantt critical path of the rows (of a facet cell, in a facet), once per call. empty
      // when the view is off, and when the links have a cycle or there are none: the bars are
      // then drawn as they are
      GanttCriticalPath.Result critical = criticalColumns == null ? GanttCriticalPath.Result.EMPTY
         : GanttCriticalPathRows.compute(data, criticalColumns);
      // each task's latest End: the bar that ends its task carries the slack hatch
      Map<String, LocalDate> taskEnds = critical.isEmpty() ? null
         : GanttCriticalPathRows.taskEnds(data, criticalColumns);

      if(!critical.isEmpty()) {
         setCriticalLabels(data, graph, critical);
      }

      if(prevBridgeX != null) {
         Arrays.fill(prevBridgeX, Double.NaN);
      }

      for(int i = getStartRow(data); i < max; i++) {
         if(!isAccepted(data, i)) {
            continue;
         }

         // a Gantt row with both baseline dates and no bar to draw keeps one segment for its
         // strip, plotted from the baseline dates so it sits where a bar of its task would.
         // not when its task has a bar with the same baseline (the row draws as before, that
         // bar's strip stands for it); a data selector has already left such rows out
         boolean stripOnly = baselineCols && isStripOnlyRow(data, i) &&
            (barTasks == null || !barTasks.contains(baselineTaskKey(data, i)));

         for(int v = 0; v < getVarCount(); v++) {
            double[] tuple = stripOnly ? scaleStripOnly(data, i, v, graph)
               : scale(data, i, v, graph);

            if(tuple == null) {
               // scale() returns null when the measure value is null. For waterfall charts
               // the sum (total) row has a null regular measure, so draw the bridge to it
               // here before skipping.
               if(prevBridgeX != null && !Double.isNaN(prevBridgeX[v]) &&
                  !Double.isNaN(top) && getDimCount() > 0)
               {
                  String vname0 = getVar(v);
                  // Use the innermost dimension (the bar x axis), not getDim(0): in a facet
                  // the outer/facet dimension(s) come first, so getDim(0) is the facet
                  // dimension and would map the total to the wrong x (its facet index),
                  // yielding a negative step so no bridge is drawn. The last dim is the
                  // plot x axis, and equals getDim(0) when there is no facet. (75624)
                  String xdim = getDim(getDimCount() - 1);
                  Object xVal = data.getData(xdim, i);
                  Scale xscale = graph.getScale(xdim);
                  Scale yscale = graph.getScale(vname0);

                  if(xVal != null && xscale != null && yscale != null && data.getData(vname0, i) == null) {
                     // xscale.map() is used instead of coord.getValue(tuple, 0) because
                     // tuple is null in this branch (that is why we are here); they produce
                     // the same scaled value in practice.
                     double sumX = xscale.map(xVal);
                     double bridgeY = getBase(yscale, top);
                     double step = sumX - prevBridgeX[v];

                     if(step > 0) {
                        // The total is drawn by a separate element, so its geometry is
                        // not available here; use the nominal bar half-width for that end.
                        addBridgeForm(graph, prevBridgeX[v], prevBridgeHalf[v],
                                      sumX, bridgeBarHalfWidth(coord),
                                      isTotalWidthClamp(graph, vname0), bridgeY);
                     }
                     // NaN suppresses any bridge drawn from the total bar to subsequent bars.
                     prevBridgeX[v] = Double.NaN;
                  }
               }
               continue;
            }

            String vname = getVar(v);
            Scale scale = getOrCreateScale(graph, vname, data);
            String basename = bases.get(v);
            IntervalGeometry gobj = null;
            double interval = 0;
            double[] vtuple;
            double base = Math.max(0, scale.getMin());

            // min of max for reversed scale for reversed scale
            if(scale.getMin() > scale.getMax()) {
               base = Math.min(base, Math.max(0, scale.getMax()));
            }

            // top is the current base for stacking
            if(Double.isNaN(top)) {
               top = base;
               first = true;
            }

            if(basename != null) {
               base = scale.map(data.getData(stripOnly ? baselineEndVar : basename, i));
               // if base is specified, it should always be used regardless
               // whether stacking negative values
               top = negtop = base;
               first = true;

               if(stack) {
                  finalizeStackGeoms(posStackGeoms, posIntervalSum);
                  finalizeStackGeoms(negStackGeoms, negIntervalSum);
                  lastPositive = markAndReset(lastPositive);
                  lastNegative = markAndReset(lastNegative);
                  firstPositive = markInnermostAndReset(firstPositive);
                  firstNegative = markInnermostAndReset(firstNegative);
                  posIntervalSum = 0;
                  negIntervalSum = 0;
               }

               addGeometries(graph, geoms);

               if(prevBridgeX != null) {
                  Arrays.fill(prevBridgeX, Double.NaN);
               }
            }

            double interval2;
            double from;

            switch(coord.getDimCount()) {
            case 1:
               // 1D coords (OneVarParallelCoord, MekkoCoord) do not produce multi-category
               // stacked bars, so no group-boundary detection for outermost/innermost is needed here.
               interval = coord.getValue(tuple, 0);
               from = (interval < base && negGrp) ? negtop : top;
               vtuple = new double[] {getBase(scale, from)};
               interval2 = getInterval(scale, from, interval, base, first);
               gobj = new IntervalGeometry(this, graph, vname, i, vmodel, vtuple, interval2);
               break;
            case 2:
               if(stackGroup && groupIdx != coord.getValue(tuple, 0)) {
                  if(negGrp) {
                     if(base < 0) {
                        negtop = base;
                        top = 0;
                     }
                     else {
                        top = base;
                        negtop = 0;
                     }
                  }
                  else {
                     top = base;
                  }

                  if(stack) {
                     finalizeStackGeoms(posStackGeoms, posIntervalSum);
                     finalizeStackGeoms(negStackGeoms, negIntervalSum);
                     lastPositive = markAndReset(lastPositive);
                     lastNegative = markAndReset(lastNegative);
                     firstPositive = markInnermostAndReset(firstPositive);
                     firstNegative = markInnermostAndReset(firstNegative);
                     posIntervalSum = 0;
                     negIntervalSum = 0;
                  }

                  addGeometries(graph, geoms);

                  if(prevBridgeX != null) {
                     Arrays.fill(prevBridgeX, Double.NaN);
                  }

                  groupIdx = coord.getValue(tuple, 0);
                  first = true;
               }
               else if(stack && !stackGroup && groupIdx != coord.getValue(tuple, 0)) {
                  // non-stackGroup: detect category boundary for outermost/innermost tracking;
                  // geoms are not flushed here — all categories share one addGeometries pass
                  finalizeStackGeoms(posStackGeoms, posIntervalSum);
                  finalizeStackGeoms(negStackGeoms, negIntervalSum);
                  lastPositive = markAndReset(lastPositive);
                  lastNegative = markAndReset(lastNegative);
                  firstPositive = markInnermostAndReset(firstPositive);
                  firstNegative = markInnermostAndReset(firstNegative);
                  posIntervalSum = 0;
                  negIntervalSum = 0;
                  groupIdx = coord.getValue(tuple, 0);
               }

               interval = coord.getValue(tuple, 1);
               from = (interval < base && negGrp) ? negtop : top;
               vtuple = new double[] {coord.getValue(tuple, 0), getBase(scale, from)};
               interval2 = getInterval(scale, from, interval, base, first);
               // Build the geometry before the bridge so its rendered width (which
               // depends on this bar's size aesthetic) is available for the endpoint. (75626)
               gobj = new IntervalGeometry(this, graph, vname, i, vmodel, vtuple, interval2);

               if(prevBridgeX != null) {
                  double curHalf = bridgeBarHalfWidth(coord, gobj);

                  if(!Double.isNaN(prevBridgeX[v]) && vtuple[0] - prevBridgeX[v] > 0) {
                     addBridgeForm(graph, prevBridgeX[v], prevBridgeHalf[v],
                                   vtuple[0], curHalf, widthClamp, vtuple[1]);
                  }

                  prevBridgeX[v] = vtuple[0];
                  prevBridgeHalf[v] = curHalf;
               }

               break;
            case 3:
               // No per-group boundary detection here: Bar3DVO is always excluded from
               // rounded corners, so outermost/innermost flags are never consulted for 3D bars.
               interval = coord.getValue(tuple, 2);
               from = (interval < base && negGrp) ? negtop : top;
               interval2 = getInterval(scale, from, interval, base, first);

               vtuple = new double[] {
                  coord.getValue(tuple, 0),
                  coord.getValue(tuple, 1),
                  getBase(scale, from),
               };
               gobj = new IntervalGeometry(this, graph, vname, i, vmodel, vtuple, interval2);
               break;
            default:
               throw new RuntimeException(
                  "Unsupported number of dimensions: " + tuple.length);
            }

            if(stack) {
               if(interval < base && negGrp) {
                  //negtop = scale.add(negtop, interval2);
                  negtop = negtop + interval2;
                  negIntervalSum += Math.abs(interval2);
                  gobj.setCumulativeStackInterval(negIntervalSum);
                  negStackGeoms.add(gobj);
               }
               else {
                  // we shouldn't need to use scale.add() here. The value for
                  // top and interval2 are the actual distance on the plot,
                  // after the values are already mapped in scale. using
                  // scale.add() cause the result to be wrong. This is because
                  // the add() assumes interval is the value from the base, but
                  // the interval here is actually the value from the previous
                  // top.
                  //top = scale.add(top, interval2);
                  top = top + interval2;
                  posIntervalSum += interval2;
                  gobj.setCumulativeStackInterval(posIntervalSum);
                  posStackGeoms.add(gobj);
               }
            }

            int ridx = sdata == null ? i : sdata.getBaseRow(i);
            gobj.setSubRowIndex(ridx);
            gobj.setRowIndex(getRootRowIndex(data, i));
            gobj.setColIndex(getRootColIndex(data, vname));

            if(progressCol) {
               gobj.setProgress(progressFraction(data.getData(progressVar, i)));
            }

            if(taskCol) {
               gobj.setTaskId(GanttLinkParser.idKey(data.getData(taskVar, i)));
            }

            gobj.setSummary(summary, summaryColor);

            // mapped through the bar's own scale, so the strip and the bar share the axis
            if(baselineCols) {
               gobj.setBaseline(mapBaseline(scale, data.getData(baselineStartVar, i)),
                                mapBaseline(scale, data.getData(baselineEndVar, i)));
               gobj.setStripOnly(stripOnly);
            }

            if(!critical.isEmpty()) {
               setCriticalState(gobj, data, i, scale, critical, taskEnds);
            }

            if(stack) {
               first = false;
            }

            if(interval < base && negGrp) {
               geoms.add(0, gobj);

               if(stack) {
                  lastNegative = gobj;

                  if(firstNegative == null) {
                     firstNegative = gobj;
                  }
               }
            }
            else {
               geoms.add(gobj);

               if(stack) {
                  lastPositive = gobj;

                  if(firstPositive == null) {
                     firstPositive = gobj;
                  }
               }
            }
         }
      }

      if(stack) {
         // Final flush after all rows — no reassignment needed since the variables are unused.
         finalizeStackGeoms(posStackGeoms, posIntervalSum);
         finalizeStackGeoms(negStackGeoms, negIntervalSum);
         markAndReset(lastPositive);
         markAndReset(lastNegative);
         markInnermostAndReset(firstPositive);
         markInnermostAndReset(firstNegative);
      }

      addGeometries(graph, geoms);
   }

   /**
    * Set totalStackInterval on all geometries in a stack, then clear the list.
    */
   private static void finalizeStackGeoms(List<IntervalGeometry> geoms,
                                          double totalInterval)
   {
      for(IntervalGeometry g : geoms) {
         g.setTotalStackInterval(totalInterval);
      }

      geoms.clear();
   }

   /**
    * Mark geometry as stack outermost (if non-null) and return null,
    * for use when flushing per-bar outermost tracking state.
    */
   private static IntervalGeometry markAndReset(IntervalGeometry geom) {
      if(geom != null) {
         geom.setStackOutermost(true);
      }

      return null;
   }

   /**
    * Mark geometry as stack innermost (if non-null) and return null,
    * for use when flushing per-bar innermost tracking state.
    */
   private static IntervalGeometry markInnermostAndReset(IntervalGeometry geom) {
      if(geom != null) {
         geom.setStackInnermost(true);
      }

      return null;
   }

   /**
    * Add geometry objects to ggraph.
    */
   private void addGeometries(GGraph graph, Vector geoms) {
      // add shape from the bottom to top (for 3D bar painting)
      for(int k = 0; k < geoms.size(); k++) {
         IntervalGeometry gobj = (IntervalGeometry) geoms.get(k);
         graph.addGeometry(gobj);
      }

      geoms.clear();
   }

   /**
    * Create the geometry objects for the chartLens.
    * @param data the chartLens to plot using this element.
    * @param graph the containing graph.
    */
   private void create3DPie(DataSet data, GGraph graph) {
      VisualModel vmodel = createVisualModel(data);
      SortedDataSet sdata = sortData(data, graph);
      data = getSortedDataSetInRange(data, sdata);

      boolean stack = isStack();
      Coordinate coord = graph.getCoordinate();
      double top = 0;
      Pie3DGeometry[] pieobjs = new Pie3DGeometry[getVarCount()];
      Vector<Integer>[] rowsv = new Vector[pieobjs.length];

      for(int v = 0; v < getVarCount(); v++) {
         pieobjs[v] = new Pie3DGeometry(this, graph, getVar(v), vmodel);
         rowsv[v] = new Vector();
      }

      int max = getEndRow(data);

      for(int i = getStartRow(data); i < max; i++) {
         if(!isAccepted(data, i)) {
            continue;
         }

         for(int v = 0; v < getVarCount(); v++) {
            double[] tuple = scale(data, i, v, graph);

            if(tuple == null) {
               continue;
            }

            String basename = bases.get(v);
            String vname = getVar(v);
            Scale scale = getOrCreateScale(graph.getEGraph(), vname, data);
            double base = Math.max(0, scale.getMin());

            if(basename != null) {
               base = scale.map(data.getData(basename, i));
               top = base;
            }

            switch(coord.getDimCount()) {
            case 1:
               pieobjs[v].addTuple(new double[] {getBase(scale, top)});
               pieobjs[v].addInterval(coord.getValue(tuple, 0) - base);
               break;
            case 2:
               pieobjs[v].addTuple(new double[] {coord.getValue(tuple, 0),
                                                 getBase(scale, top)});
               pieobjs[v].addInterval(coord.getValue(tuple, 1) - base);
               break;
            case 3:
               pieobjs[v].addTuple(new double[] {coord.getValue(tuple, 0),
                                                 coord.getValue(tuple, 1)});
               pieobjs[v].addInterval(coord.getValue(tuple, 2) - base);
               break;
            default:
               throw new RuntimeException(
                  "Unsupported number of dimensions: " + tuple.length);
            }

            if(stack) {
               top = scale.add(top, pieobjs[v].getInterval(pieobjs[v].getTupleCount() - 1));
            }

            rowsv[v].add(i);
         }
      }

      for(int i = 0; i < getVarCount(); i++) {
         int[] srows = new int[rowsv[i].size()];
         int[] rows = new int[rowsv[i].size()];

         for(int k = 0; k < rows.length; k++) {
            rows[k] = rowsv[i].get(k);
            srows[k] = sdata == null ? rows[k] :  sdata.getBaseRow(rows[k]);
         }

         pieobjs[i].setSubRowIndexes(srows); // sub row
         pieobjs[i].setRowIndexes(getRootRowIndexes(data, rows)); // root row
         pieobjs[i].setColIndex(getRootColIndex(data, pieobjs[i].getVar()));
         graph.addGeometry(pieobjs[i]);
      }
   }

   /**
    * Check if this is a 3d pie.
    */
   private boolean is3DPie(Coordinate coord) {
      if(!(coord instanceof PolarCoord)) {
         return false;
      }

      return ((PolarCoord) coord).getCoordinate() instanceof Rect25Coord;
   }

   /**
    * Get the base of the interval.
    * @param base the specified start point.
    */
   private double getBase(Scale scale, double base) {
      double min = scale.getMin();
      double max = scale.getMax();

      // for reversed scale
      if(min > max) {
         base = Math.max(base, max);
      }
      else {
         base = min > 0 ? Math.max(base, min) : base;
      }

      return base;
   }

   /**
    * Get the interval value. It will be fixed with offset and scale.
    * @param from the specified start point.
    * @param interval the specified interval.
    * @param first true if the first bar on a stack.
    * @return the interval value.
    */
   static double getInterval(Scale scale, double from, double interval,
                             double base, boolean first)
   {
      // the position on the scale (mapped value) of the top of the interval
      double sd = 0;

      // the first bar on a stack should subtract base (if min is not 0)
      if(first) {
         sd = interval - base + from;
      }
      else {
         // for mapping from 2nd scale, when min is set to none-0
         if(scale instanceof LinearScale) {
            interval -= scale.map(0);
         }

         sd = scale.add(from, interval);
      }

      // @by larryl, in case of 2nd y axis, base value of 0 may map to a
      // non-zero value on y2, so the value for base may be different
      // from the actual 'from'
      return sd - scale.add(from, 0);
   }

   @Override
   @TernMethod
   public boolean supportsOverlay() {
      return true;
   }

   /**
    * Get the minimum height of bars.
    */
   @TernMethod
   public int getZeroHeight() {
      return zeroHeight;
   }

   /**
    * Set the minimum height of bars.
    * @param zeroHeight height for interval if actual interval is zero.
    */
   @TernMethod
   public void setZeroHeight(int zeroHeight) {
      this.zeroHeight = zeroHeight;
   }

   /**
    * Get the corner radius fraction for bar rounding (0 = disabled, 0.5 = maximum).
    */
   @TernMethod
   public double getCornerRadius() {
      return cornerRadius;
   }

   /**
    * Set the corner radius fraction for bar rounding.
    * @param cornerRadius fraction in [0, 0.5]; 0 disables rounding.
    */
   @TernMethod
   public void setCornerRadius(double cornerRadius) {
      this.cornerRadius = cornerRadius;
   }

   /**
    * Check whether all four corners of bars should be rounded.
    * When {@code false} (default), only the open (value) end is rounded.
    * When {@code true}, all four corners are rounded equally.
    */
   @TernMethod
   public boolean isRoundAllCorners() {
      return roundAllCorners;
   }

   /**
    * Set whether all four corners of bars should be rounded.
    * @param roundAllCorners {@code true} to round all corners; {@code false} for open-end only.
    */
   @TernMethod
   public void setRoundAllCorners(boolean roundAllCorners) {
      this.roundAllCorners = roundAllCorners;
   }

   /**
    * Check whether a rounded bar's corner is kept at least 2px (or a quarter of a thinner bar).
    */
   public boolean isCornerFloor() {
      return cornerFloor;
   }

   /**
    * Set whether a rounded bar's corner is kept at least 2px (or a quarter of a thinner bar).
    */
   public void setCornerFloor(boolean cornerFloor) {
      this.cornerFloor = cornerFloor;
   }

   /**
    * Check whether a bar's thickness is kept between 3 and 32 screen pixels.
    */
   public boolean isWidthClamp() {
      return widthClamp;
   }

   /**
    * Set whether a bar's thickness is kept between 3 and 32 screen pixels.
    */
   public void setWidthClamp(boolean widthClamp) {
      this.widthClamp = widthClamp;
   }

   /**
    * Check whether a brushed funnel stage draws as the middle of the stage it overlays, centred
    * on the funnel.
    */
   public boolean isStageOverlay() {
      return stageOverlay;
   }

   /**
    * Set whether a brushed funnel stage draws as the middle of the stage it overlays, centred
    * on the funnel and scaled toward its centre line by the brushed share of the stage.
    */
   public void setStageOverlay(boolean stageOverlay) {
      this.stageOverlay = stageOverlay;
   }

   /**
    * Check whether the series of each dodged cluster are placed in reverse order.
    */
   public boolean isDodgeReversed() {
      return dodgeReversed;
   }

   /**
    * Set whether the series of each dodged cluster are placed in reverse order.
    */
   public void setDodgeReversed(boolean dodgeReversed) {
      this.dodgeReversed = dodgeReversed;
   }

   /**
    * Get the shortest a bar with a non-zero interval draws along the value axis, in screen
    * pixels. 0 turns the minimum off.
    */
   public double getMinStepPx() {
      return minStepPx;
   }

   /**
    * Set the shortest a bar with a non-zero interval draws along the value axis, in screen
    * pixels. A shorter bar grows from its base toward its value. 0 turns the minimum off.
    */
   public void setMinStepPx(double minStepPx) {
      this.minStepPx = minStepPx;
   }

   /**
    * Get the column holding each bar's progress, null for none.
    */
   public String getProgressVar() {
      return progressVar;
   }

   /**
    * Set the column holding each bar's progress (a Gantt Progress field). The column is not a
    * var of the element: it takes no part in the scales, it only gives each bar the share
    * that is done, see {@link IntervalGeometry#getProgress()}.
    * @param column the column, null for none.
    */
   public void setProgressVar(String column) {
      this.progressVar = column;
   }

   /**
    * Get the column holding each bar's task id, null for none.
    */
   public String getTaskVar() {
      return taskVar;
   }

   /**
    * Set the column holding each bar's task id (a Gantt Task ID field). The column is not a var
    * of the element: it only names the task each bar draws, so the links of a
    * {@link LinkElement} find their bars, see {@link IntervalGeometry#getTaskId()}.
    * @param column the column, null for none.
    */
   public void setTaskVar(String column) {
      this.taskVar = column;
   }

   /**
    * Get the column holding each bar's baseline start, null for none.
    */
   public String getBaselineStartVar() {
      return baselineStartVar;
   }

   /**
    * Get the column holding each bar's baseline end, null for none.
    */
   public String getBaselineEndVar() {
      return baselineEndVar;
   }

   /**
    * Set the columns holding each bar's baseline dates (the Gantt Baseline Start and End
    * fields). The columns are not vars of the element: each bar reads its row's two dates
    * through its own interval scale, see {@link IntervalGeometry#getBaselineFrom()}.
    * @param start the baseline start column, null for none.
    * @param end the baseline end column, null for none.
    */
   public void setBaselineVars(String start, String end) {
      this.baselineStartVar = start;
      this.baselineEndVar = end;
   }

   /**
    * Get the baseline strip color, null for the default gray.
    */
   public Color getBaselineColor() {
      return baselineColor;
   }

   /**
    * Set the baseline strip color, null for the default gray.
    */
   public void setBaselineColor(Color color) {
      this.baselineColor = color;
   }

   /**
    * Check if the baseline strip follows the bar's color.
    */
   public boolean isBaselineFollowsBar() {
      return baselineFollowsBar;
   }

   /**
    * Set whether the baseline strip follows the bar's color.
    */
   public void setBaselineFollowsBar(boolean follows) {
      this.baselineFollowsBar = follows;
   }

   /**
    * Check if the bars are drawn as summary bars (a collapsed Gantt group's roll-up): in the
    * plain bars in the summary color.
    */
   public boolean isSummary() {
      return summary;
   }

   /**
    * Set whether the bars are drawn as summary bars.
    */
   public void setSummary(boolean summary) {
      this.summary = summary;
   }

   /**
    * Get the color summary bars are drawn in, null for the bar's own color.
    */
   public Color getSummaryColor() {
      return summaryColor;
   }

   /**
    * Set the color summary bars are drawn in.
    */
   public void setSummaryColor(Color color) {
      this.summaryColor = color;
   }

   /**
    * Set the Gantt critical path view: each bar of a task on the critical path is drawn in the
    * critical color with a dashed halo, every other bar in the muted colors, and a bar of a task
    * with slack gets a hatch after its End as long as the slack. The path is computed from the
    * rows of each facet cell, see {@link GanttCriticalPathRows#compute}; a cell whose links have
    * a cycle, or that has no links, is drawn as it is.
    * @param cols the columns of the tasks and their links. Start and End are the columns the
    *             bars plot (the var and the base); null turns the view off.
    * The halo's fill alpha follows the muted color's luminance: 16% when it is dark (a dark
    * theme), else 14%.
    * @param critical the fill of a critical bar and the color of its halo.
    * @param criticalEdge the edge of a critical bar.
    * @param muted the fill of every other bar.
    * @param mutedEdge the edge of every other bar.
    * @param hatch the color of the slack hatch.
    */
   @TernMethod
   public void setCriticalPath(GanttCriticalPathRows.Columns cols, Color critical,
                               Color criticalEdge, Color muted, Color mutedEdge, Color hatch)
   {
      this.criticalColumns = cols;
      this.criticalColor = critical == null ? DEFAULT_CRITICAL : critical;
      this.criticalEdgeColor = criticalEdge == null ? DEFAULT_CRITICAL_EDGE : criticalEdge;
      this.mutedColor = muted == null ? DEFAULT_MUTED : muted;
      this.mutedEdgeColor = mutedEdge == null ? DEFAULT_MUTED_EDGE : mutedEdge;
      this.hatchColor = hatch == null ? DEFAULT_HATCH : hatch;
   }

   /**
    * Get the columns of the Gantt critical path view, null when the view is off.
    */
   @TernMethod
   public GanttCriticalPathRows.Columns getCriticalColumns() {
      return criticalColumns;
   }

   /**
    * Get the color of a bar on the Gantt critical path and of its halo.
    */
   @TernMethod
   public Color getCriticalColor() {
      return criticalColor;
   }

   /**
    * Get the edge color of a bar on the Gantt critical path.
    */
   @TernMethod
   public Color getCriticalEdgeColor() {
      return criticalEdgeColor;
   }

   /**
    * Get the fill of a bar that is not on the Gantt critical path.
    */
   @TernMethod
   public Color getMutedColor() {
      return mutedColor;
   }

   /**
    * Get the edge of a bar that is not on the Gantt critical path.
    */
   @TernMethod
   public Color getMutedEdgeColor() {
      return mutedEdgeColor;
   }

   /**
    * Get the color of the Gantt slack hatch.
    */
   @TernMethod
   public Color getHatchColor() {
      return hatchColor;
   }

   // a baseline date mapped through the scale, NaN for a missing value
   private static double mapBaseline(Scale scale, Object value) {
      return value == null ? Double.NaN : scale.map(value);
   }

   /**
    * Set how the Gantt critical path draws a bar: critical, else muted (a task outside the link
    * network too). The bar that ends a task with slack gets the hatch, from its End for the
    * calendar days of the slack's working days, mapped through the bar's own scale as the
    * baseline is.
    * @param ends the latest End of each task.
    */
   private void setCriticalState(IntervalGeometry gobj, DataSet data, int row, Scale scale,
                                 GanttCriticalPath.Result result, Map<String, LocalDate> ends)
   {
      String id = GanttLinkParser.idKey(data.getData(criticalColumns.task(), row));

      if(id != null && result.criticalTasks().contains(id)) {
         gobj.setCriticalState(IntervalGeometry.CRITICAL, Double.NaN, Double.NaN);
         gobj.setSlackDays(0);
         return;
      }

      Integer slack = id == null ? null : result.taskSlack().get(id);
      double from = Double.NaN;
      double to = Double.NaN;

      if(slack != null && slack > 0) {
         String endVar = criticalColumns.end() != null ? criticalColumns.end()
            : criticalColumns.start();
         Object endValue = data.getData(endVar, row);
         LocalDate end = GanttCriticalPathRows.toDate(endValue);

         // an earlier bar of a task of several bars has no hatch
         if(end != null && end.equals(ends.get(id))) {
            // a weekend End counts from the next working day
            LocalDate until = GanttWorkCalendar.addWorkingDays(end, slack);
            Object later = plusDays(endValue, ChronoUnit.DAYS.between(end, until));

            if(later != null) {
               from = scale.map(endValue);
               to = scale.map(later);
            }
         }
      }

      gobj.setCriticalState(IntervalGeometry.MUTED, from, to);
      gobj.setSlackDays(slack == null ? -1 : slack);
   }

   /**
    * Color the names of the critical tasks on the task axis: the label colors of the scale of
    * the task name (the innermost dimension) in the cell's coordinate, which its axis is made
    * from after the geometry. The names of the cell's tasks are noted there, see
    * {@link GanttCriticalLabels}.
    */
   private void setCriticalLabels(DataSet data, GGraph graph,
                                  GanttCriticalPath.Result result)
   {
      String nameVar = getDimCount() > 0 ? getDim(getDimCount() - 1) : null;
      Coordinate coord = graph.getCoordinate();

      if(nameVar == null || coord == null || data.indexOfHeader(nameVar) < 0) {
         return;
      }

      for(Scale scale : coord.getScales()) {
         if(scale == null || !Arrays.asList(scale.getFields()).contains(nameVar)) {
            continue;
         }

         AxisSpec spec = scale.getAxisSpec();
         GanttCriticalLabels labels;

         // the frame of an earlier cell that shares the axis, or of an earlier layout pass
         if(spec.getColorFrame() instanceof GanttCriticalLabels frame) {
            labels = frame;
            labels.setCriticalColor(criticalColor);
         }
         else {
            labels = new GanttCriticalLabels(spec.getColorFrame(), criticalColor);
            spec.setColorFrame(labels);
         }

         for(int r = 0; r < data.getRowCount(); r++) {
            String id = GanttLinkParser.idKey(data.getData(criticalColumns.task(), r));
            labels.add(data.getData(nameVar, r),
                       id != null && result.criticalTasks().contains(id));
         }
      }
   }

   /**
    * Get a date value some calendar days later, of the value's own class (the time of day is
    * kept), null for a value that is not a date.
    */
   private static Object plusDays(Object value, long days) {
      if(value instanceof java.sql.Timestamp timestamp) {
         return java.sql.Timestamp.valueOf(timestamp.toLocalDateTime().plusDays(days));
      }

      if(value instanceof java.sql.Date date) {
         return java.sql.Date.valueOf(date.toLocalDate().plusDays(days));
      }

      if(value instanceof java.sql.Time) {
         return null;
      }

      if(value instanceof Date date) {
         return Date.from(date.toInstant().atZone(ZoneId.systemDefault()).plusDays(days)
                             .toInstant());
      }

      if(value instanceof LocalDate date) {
         return date.plusDays(days);
      }

      if(value instanceof LocalDateTime date) {
         return date.plusDays(days);
      }

      if(value instanceof ZonedDateTime date) {
         return date.plusDays(days);
      }

      if(value instanceof OffsetDateTime date) {
         return date.plusDays(days);
      }

      if(value instanceof Instant instant) {
         return instant.atZone(ZoneId.systemDefault()).plusDays(days).toInstant();
      }

      return null;
   }

   /**
    * Check if a row draws only its baseline strip: it has both baseline dates and no bar,
    * either no Start (a var) or End (its base), or a row the data selector keeps only for its
    * strip (a Start = End milestone row).
    */
   private boolean isStripOnlyRow(DataSet data, int row) {
      if(data.getData(baselineStartVar, row) == null ||
         data.getData(baselineEndVar, row) == null)
      {
         return false;
      }

      GraphtDataSelector selector = getGraphDataSelector();

      if(selector != null && selector.isStripOnly(data, row)) {
         return true;
      }

      for(int v = 0; v < getVarCount(); v++) {
         String base = getBaseVar(v);

         if(data.getData(getVar(v), row) == null ||
            base != null && data.getData(base, row) == null)
         {
            return true;
         }
      }

      return false;
   }

   /**
    * The tasks that draw a bar, each with its baseline: the keys (see baselineTaskKey) of the
    * rows with every var and base value.
    */
   private Set<List<Object>> getBaselineBarTasks(DataSet data, int max) {
      Set<List<Object>> tasks = new HashSet<>();

      rows:
      for(int i = getStartRow(data); i < max; i++) {
         for(int v = 0; v < getVarCount(); v++) {
            String base = getBaseVar(v);

            if(data.getData(getVar(v), i) == null ||
               base != null && data.getData(base, i) == null)
            {
               continue rows;
            }
         }

         tasks.add(baselineTaskKey(data, i));
      }

      return tasks;
   }

   // a row's task (its dimension values) and its two baseline dates
   private List<Object> baselineTaskKey(DataSet data, int row) {
      List<Object> key = new ArrayList<>();

      for(int d = 0; d < getDimCount(); d++) {
         String dim = getDim(d);
         key.add(dim == null ? null : data.getData(dim, row));
      }

      key.add(data.getData(baselineStartVar, row));
      key.add(data.getData(baselineEndVar, row));
      return key;
   }

   /**
    * The tuple of a strip-only row, so the segment takes the lane of an ordinary bar of its
    * task. It mirrors GraphElement.scale() for the dimensions and puts the Baseline Start in
    * place of the var. Unlike scale(), a missing scale maps to NaN (the row is skipped)
    * instead of throwing scaleNotfound.
    */
   private double[] scaleStripOnly(DataSet data, int row, int vidx, GGraph graph) {
      double[] tuple = new double[getDimCount() + 1];

      for(int d = 0; d < getDimCount(); d++) {
         String dim = getDim(d);

         if(dim == null) {
            tuple[d] = Double.NaN;
            continue;
         }

         Scale scale = graph.getScale(dim);
         tuple[d] = scale == null ? Double.NaN : scale.map(data.getData(dim, row));

         if(Double.isNaN(tuple[d]) && !isIncludeNull(data, row, dim)) {
            return null;
         }
      }

      Scale scale = graph.getScale(getVar(vidx));
      tuple[tuple.length - 1] = scale == null ? Double.NaN
         : scale.map(data.getData(baselineStartVar, row));
      return Double.isNaN(tuple[tuple.length - 1]) ? null : tuple;
   }

   /**
    * The share of a bar that is done for a progress value: the value read as a fraction 0 to 1,
    * clamped to [0, 1].
    * @param value the progress value.
    * @return the share, NaN for a null, non-numeric or NaN value.
    */
   public static double progressFraction(Object value) {
      if(!(value instanceof Number number)) {
         return Double.NaN;
      }

      double fraction = number.doubleValue();

      if(Double.isNaN(fraction)) {
         return Double.NaN;
      }

      return Math.max(0, Math.min(1, fraction));
   }

   /**
    * Set the colour a funnel's stages step down from, and the card colour each lower stage is
    * mixed toward.
    * @param base the funnel's own colour, null for no steps.
    * @param card the card colour.
    */
   public void setStageStep(Color base, Color card) {
      this.stageStepBase = base;
      this.stageStepCard = card;
   }

   /**
    * Get the colour a funnel's stages step down from, null for no steps.
    */
   public Color getStageStepBase() {
      return stageStepBase;
   }

   /**
    * Get the card colour lower funnel stages are mixed toward.
    */
   public Color getStageStepCard() {
      return stageStepCard;
   }

   /**
    * Get the colour a funnel stage draws. A stage that draws the step base colour is mixed
    * toward the card in OKLab, 13% for each stage below the top, the step shrinking so the last
    * stage goes at most 30% of the way. Any other colour, such as a highlight or brushing
    * colour, draws as is. The alpha is kept.
    * @param color the stage's colour.
    * @param stage the stage's place from the top, 0 for the top stage.
    * @param count the number of stages.
    */
   public Color getStageColor(Color color, int stage, int count) {
      if(stageStepBase == null || stageStepCard == null || color == null || stage <= 0 ||
         count < 2 || (color.getRGB() & 0xFFFFFF) != (stageStepBase.getRGB() & 0xFFFFFF))
      {
         return color;
      }

      double step = Math.min(STAGE_STEP, STAGE_FLOOR / (count - 1));
      return OKLab.mix(color, stageStepCard, Math.min(stage, count - 1) * step);
   }

   /**
    * Set whether the intervals are visually stacked. A bar may be stacked in value but
    * not visually stacked (e.g. waterfall).
    */
   @TernMethod
   public void setVisualStacked(Boolean stack) {
      this.visualStacked = stack;
   }

   /**
    * Check if the intervals are visually stacked.
    */
   @TernMethod
   public Boolean isVisualStacked() {
      return visualStacked;
   }

   @Override
   public SortedDataSet sortData(DataSet data, GGraph graph) {
      SortedDataSet sorted = super.sortData(data, graph);

      if(sorted != null) {
         // fill-with-zero may cause bar width to change. (53697)
         sorted.setIgnoreZeroCalc(true);
      }

      return sorted;
   }

   @Override
   public boolean equalsContent(Object obj) {
      if(!super.equalsContent(obj)) {
         return false;
      }

      if(obj instanceof IntervalElement) {
         IntervalElement elem = (IntervalElement) obj;
         return bases.equals(elem.bases) && zeroHeight == elem.zeroHeight &&
            Objects.equals(visualStacked, elem.visualStacked) &&
            cornerRadius == elem.cornerRadius && roundAllCorners == elem.roundAllCorners &&
            cornerFloor == elem.cornerFloor && widthClamp == elem.widthClamp &&
            stageOverlay == elem.stageOverlay &&
            dodgeReversed == elem.dodgeReversed &&
            minStepPx == elem.minStepPx &&
            Objects.equals(progressVar, elem.progressVar) &&
            Objects.equals(taskVar, elem.taskVar) &&
            Objects.equals(baselineStartVar, elem.baselineStartVar) &&
            Objects.equals(baselineEndVar, elem.baselineEndVar) &&
            Objects.equals(baselineColor, elem.baselineColor) &&
            baselineFollowsBar == elem.baselineFollowsBar &&
            summary == elem.summary && Objects.equals(summaryColor, elem.summaryColor) &&
            Objects.equals(criticalColumns, elem.criticalColumns) &&
            Objects.equals(criticalColor, elem.criticalColor) &&
            Objects.equals(criticalEdgeColor, elem.criticalEdgeColor) &&
            Objects.equals(mutedColor, elem.mutedColor) &&
            Objects.equals(mutedEdgeColor, elem.mutedEdgeColor) &&
            Objects.equals(hatchColor, elem.hatchColor) &&
            Objects.equals(stageStepBase, elem.stageStepBase) &&
            Objects.equals(stageStepCard, elem.stageStepCard) &&
            Objects.equals(bridgeLineColor, elem.bridgeLineColor) &&
            Objects.equals(bridgeLineStyle, elem.bridgeLineStyle) &&
            waterfall == elem.waterfall;
      }

      return false;
   }

   /**
    * Get the bridge connector line color, or {@code null} if using the default color.
    */
   @TernMethod
   public Color getBridgeLineColor() {
      return bridgeLineColor;
   }

   /**
    * Get the bridge connector line style, or {@code null} if bridge lines are disabled.
    */
   @TernMethod
   public GLine getBridgeLineStyle() {
      return bridgeLineStyle;
   }

   /**
    * Set bridge connector lines between adjacent waterfall bars.
    * Only has effect on 2D coordinates; no-op for 1D and 3D.
    * Bridge lines are not drawn on charts with a reversed x-axis.
    * @param lineColor line color, or {@code null} to use the default line color.
    * @param lineStyle line style, or {@code null} to disable bridge lines.
    */
   @TernMethod
   public void setBridgeLine(Color lineColor, GLine lineStyle) {
      this.bridgeLineColor = lineColor;
      this.bridgeLineStyle = lineStyle;
   }

   /**
    * Check whether this interval element belongs to a waterfall chart. Bridge lines are
    * only drawn for waterfall charts.
    */
   @TernMethod
   public boolean isWaterfall() {
      return waterfall;
   }

   /**
    * Mark this interval element as belonging to a waterfall chart. Set automatically by
    * the graph generator for waterfall charts built from a binding; a script building an
    * element from scratch can call this explicitly to opt into waterfall-only behavior
    * such as bridge lines. (75628, 76817)
    */
   @TernMethod
   public void setWaterfall(boolean waterfall) {
      this.waterfall = waterfall;
   }

   // Each bridge endpoint is inset from its bar's center by that bar's own half-width
   // plus a gap, so the line adapts to different-size bars: a narrower bar leaves a
   // wider gap and a longer line, and the two bars a bridge connects are inset
   // independently (fromHalf/toHalf), so one end can clear a wide bar while the other
   // hugs a narrow one. The inset must NOT scale with the distance between the two
   // bars: when the bridge spans a gap of missing categories (fromX/toX more than one
   // unit apart) the endpoints must still land just outside each bar rather than
   // shrinking to a stub in the middle. (75624, 75626)
   // toClamp: whether the bar it ends at is width-clamped (the start bar is this element's)
   private void addBridgeForm(GGraph graph, double fromX, double fromHalf,
                              double toX, double toHalf, boolean toClamp, double bridgeY)
   {
      double left = fromX + bridgeInset(fromHalf);
      double right = toX - bridgeInset(toHalf);

      // If the two insets leave no forward room, the bars are wide enough to touch
      // and there is no gap to bridge — skip rather than draw a reversed/degenerate
      // line. Normal (half-slot) bars always have room. (75626)
      if(left >= right) {
         return;
      }

      // In a facet, createGeometry runs once per facet cell and each cell adds its
      // own bridge forms to the shared EGraph. A form is only scoped to a single
      // sub-coordinate when its tuple length matches the full scale count; with a
      // bare [x, y] tuple the facet-matching check is skipped and the bridge is
      // replicated across every facet cell. Prepend the cell's facet nesting
      // indices so the bridge is drawn only in its own sub-coordinate. (75624)
      double[] nest = GraphForm.getNestTuple(graph.getCoordinate());
      double[] from = bridgePoint(nest, left, bridgeY);
      double[] to = bridgePoint(nest, right, bridgeY);
      // a clamped bar's end moves on screen with the bar's edge
      LineForm bridge = widthClamp || toClamp
         ? new BridgeLineForm(from, to, fromX, toX, fromHalf, toHalf, widthClamp, toClamp)
         : new LineForm(from, to);
      bridge.setColor(bridgeLineColor != null ? bridgeLineColor : GDefaults.DEFAULT_LINE_COLOR);
      bridge.setLine(bridgeLineStyle.getStyle());
      bridge.setZIndex(GDefaults.GRIDLINE_Z_INDEX + 1);
      bridge.setInPlot(true);
      graph.getEGraph().addForm(bridge);
   }

   // the clamp of the Total's own element, or this element's without one
   private boolean isTotalWidthClamp(GGraph graph, String var) {
      EGraph egraph = graph.getEGraph();
      String total = SumDataSet.SUM_HEADER_PREFIX + var;

      for(int i = 0; i < egraph.getElementCount(); i++) {
         if(egraph.getElement(i) instanceof IntervalElement elem &&
            Arrays.asList(elem.getVars()).contains(total))
         {
            return elem.isWidthClamp();
         }
      }

      return widthClamp;
   }

   // How far a bridge endpoint sits from its bar's center, given that bar's half-width
   // (in category-slot units). The endpoint stays OUTSIDE the bar's full-width
   // silhouette so the line never touches the bar (75626): a rounded bar is still
   // barHalfWidth wide at its mid height even though its top/bottom taper to a
   // narrower cap, and the horizontal bridge would graze that cap if placed inside the
   // silhouette. So the endpoint sits a constant gap BEYOND the bar edge and only
   // eases in a little as the corner radius grows; the BRIDGE_MIN_GAP floor keeps it
   // strictly outside the silhouette at every radius.
   private double bridgeInset(double barHalfWidth) {
      double inset = barHalfWidth + BRIDGE_GAP - BRIDGE_RADIUS_EASE * cornerRadius;
      return Math.max(barHalfWidth + BRIDGE_MIN_GAP, inset);
   }

   // The nominal bar half-width as a fraction of one category slot, used when no bar
   // geometry is available (e.g. the total bar, drawn by a separate element). (75626)
   private double bridgeBarHalfWidth(Coordinate coord) {
      return bridgeBarHalfWidth(coord, null);
   }

   // The half-width of a specific bar as a fraction of one category slot (the unit the
   // bridge x coordinates use, adjacent categories being one unit apart), mirroring
   // the width BarVO renders it at (BarVO.getBarSize): half the slot by default, or a
   // size-aesthetic-scaled width when a varying SizeFrame is bound. (75626)
   private double bridgeBarHalfWidth(Coordinate coord, IntervalGeometry geom) {
      double maxbar = coord.getMaxWidth();

      if(maxbar <= 0) {
         return 0.25;
      }

      double barWidth = Math.max(1, maxbar / 2);
      SizeFrame frame = getSizeFrame();

      if(geom != null && frame != null && frame.getMax() != 0 &&
         frame.getLargest() != frame.getSmallest())
      {
         double minwidth = maxbar * frame.getSmallest() / frame.getMax();
         double w = maxbar - minwidth;
         barWidth = Math.max(1, minwidth + w * geom.getSize(0) / frame.getMax());
      }

      return (barWidth / maxbar) / 2;
   }

   // Build a bridge endpoint tuple by prepending the facet nesting indices to the
   // scaled (x, y) position. In a non-faceted chart nest is empty and the tuple is
   // just {x, y}.
   private static double[] bridgePoint(double[] nest, double x, double y) {
      double[] tuple = new double[nest.length + 2];
      System.arraycopy(nest, 0, tuple, 0, nest.length);
      tuple[nest.length] = x;
      tuple[nest.length + 1] = y;
      return tuple;
   }

   private List<String> bases = new Vector<>(); // interval base columns
   private int zeroHeight = 0;
   private double cornerRadius = 0;
   private boolean roundAllCorners = false;
   private boolean cornerFloor = false;
   private boolean widthClamp = false;
   private boolean stageOverlay = false;
   private boolean dodgeReversed = false;
   private double minStepPx = 0;
   private String progressVar; // the column of each bar's progress, null for none
   private String taskVar; // the column of each bar's task id, null for none
   private String baselineStartVar; // the column of each bar's baseline start, null for none
   private String baselineEndVar; // the column of each bar's baseline end, null for none
   private Color baselineColor; // the baseline strip color, null for the default gray
   private boolean baselineFollowsBar = false;
   private boolean summary = false; // the bars are summary bars (a collapsed group's roll-up)
   private Color summaryColor; // the summary bar color, null for the bar's own color
   // the columns of the Gantt critical path view, null when it is off, and its colors
   private GanttCriticalPathRows.Columns criticalColumns;
   private Color criticalColor = DEFAULT_CRITICAL;
   private Color criticalEdgeColor = DEFAULT_CRITICAL_EDGE;
   private Color mutedColor = DEFAULT_MUTED;
   private Color mutedEdgeColor = DEFAULT_MUTED_EDGE;
   private Color hatchColor = DEFAULT_HATCH;
   private Color stageStepBase;
   private Color stageStepCard;
   private Boolean visualStacked;
   private Color bridgeLineColor = null;
   private GLine bridgeLineStyle = null;
   private boolean waterfall = false;
   // Bridge endpoint placement, in fractions of a category slot, measured beyond the
   // bar edge (bridgeBarHalfWidth) so the connector never touches the bar. (75626)
   // BRIDGE_GAP: the slight gap at corner radius 0. BRIDGE_RADIUS_EASE: how much the
   // endpoint eases toward the bar as radius grows (radius is in [0, 0.5]).
   // BRIDGE_MIN_GAP: floor that keeps the endpoint strictly outside the bar
   // silhouette at every radius, guaranteeing no touch.
   private static final double BRIDGE_GAP = 0.13;
   private static final double BRIDGE_RADIUS_EASE = 0.06;
   private static final double BRIDGE_MIN_GAP = 0.09;
   // a funnel stage's step toward the card, and the most the last stage is mixed
   private static final double STAGE_STEP = 0.13;
   private static final double STAGE_FLOOR = 0.30;
   // the light theme's critical path colors
   private static final Color DEFAULT_CRITICAL = new Color(0xE5383B);
   private static final Color DEFAULT_CRITICAL_EDGE = new Color(0xA61E22);
   private static final Color DEFAULT_MUTED = new Color(0x9DB2CC);
   private static final Color DEFAULT_MUTED_EDGE = new Color(0x7890AD);
   private static final Color DEFAULT_HATCH = new Color(0x8A97AA);
   private static final long serialVersionUID = 1L;
}
