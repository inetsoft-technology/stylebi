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
package inetsoft.report.composition.graph;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.*;
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.form.*;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.*;
import inetsoft.report.*;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ChartDataTime;
import inetsoft.report.composition.execution.ChartVSAQuery;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.VSAQuery;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.region.*;
import inetsoft.report.filter.DefaultComparer;
import inetsoft.report.gui.viewsheet.VSChart;
import inetsoft.report.internal.table.CancellableTableLens;
import inetsoft.report.script.viewsheet.*;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.BrushingColor;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.DataTime;
import inetsoft.uql.viewsheet.internal.richtitle.TitleScript;
import inetsoft.util.*;
import inetsoft.util.audit.ExecutionBreakDownRecord;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.util.log.LogLevel;
import inetsoft.util.profile.ProfileUtils;
import inetsoft.util.script.BindingFieldShelfException;
import inetsoft.util.script.ScriptException;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * VGraphPair, contains two visual graphs, one for real size and
 * one for expanded size.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class VGraphPair {
   /**
    * Constructor.
    */
   public VGraphPair() throws Exception {
      super();
   }

   /**
    * Get the number that identifies this pair in this JVM. The tooltips that are left out of
    * the chart areas of a large chart are requested from the pair the areas were created from,
    * and the version tells if the pair has been replaced since.
    */
   public long getVersion() {
      return version;
   }

   /**
    * Create an area that produces the tooltips of the visual objects of this pair on demand,
    * for the tip keys in the chart areas that were created from this pair.
    */
   public PlotArea createTooltipArea(ChartInfo cinfo, String chartName) {
      return PlotArea.createTooltipArea(vgraph, getExpandedVGraph(), egraph, cinfo, chartName);
   }

   /**
    * Get the tooltip text of the visual object with the specified tip key.
    *
    * @param cinfo    the chart info the chart areas were created with.
    * @param chartName the name of the chart.
    * @param tipKey   the tip key of the region.
    * @param tipSub   the index of the value label of the visual object, or -1 for the visual
    *                 object itself.
    *
    * @return the tooltip text, or null if there is no such visual object.
    */
   public String getLazyToolTip(ChartInfo cinfo, String chartName, int tipKey, int tipSub) {
      if(!isCompleted() || cancelled || failure != null || vgraph == null) {
         return null;
      }

      PlotArea area = createTooltipArea(cinfo, chartName);
      PlotArea.TipIndex index;

      // the index is the same for all tooltips and expensive for a large chart. it is kept
      // with this pair, so it goes away when the pair is replaced.
      synchronized(tipLock) {
         index = tipIndex == null ? null : tipIndex.get();

         if(index == null) {
            index = area.createTipIndex();
            tipIndex = new SoftReference<>(index);
         }
      }

      return area.getLazyToolTip(index, tipKey, tipSub);
   }

   /**
    * Get the content size of the chart.
    */
   public Dimension getContentSize() {
      return size;
   }

   /**
    * Cancel the graph pair.
    */
   public void cancel() {
      synchronized(completed) {
         if(completed.get()) {
            return;
         }

         cancelled = true;
         completed.notifyAll();
      }

      VGraph vgraph = this.vgraph;
      VGraph evgraph = this.evgraph;
      Plotter plotter1 = this.plotter1;
      Plotter plotter2 = this.plotter2;

      if(vgraph != null) {
         vgraph.cancel();
      }

      if(evgraph != null) {
         evgraph.cancel();
      }

      if(plotter1 != null) {
         plotter1.cancel();
      }

      if(plotter2 != null) {
         plotter2.cancel();
      }
      DataSet data = this.data;

      if(data instanceof DataSetFilter) {
         data = ((DataSetFilter) data).getRootDataSet();
      }

      if(data instanceof VSDataSet) {
         TableLens table = ((VSDataSet) data).getTable();

         while(!(table instanceof CancellableTableLens) && table instanceof TableFilter) {
            table = ((TableFilter) table).getTable();
         }

         if(table instanceof CancellableTableLens) {
            ((CancellableTableLens) table).cancel();
         }
      }
   }

   /**
    * Check if processing has been cancelled.
    */
   public boolean isCancelled() {
      return cancelled;
   }

   /**
    * Check if this VGraphPair has completed process.
    */
   public boolean isCompleted() {
      return completed.get();
   }

   /**
    * Check if the initialization failed with an exception. A failed pair is also completed
    * (see {@link #isCompleted()}), but it holds no graph and must not be reused. (78220)
    */
   public boolean isFailed() {
      return failure != null;
   }

   /**
    * Get the exception the initialization failed with, or <tt>null</tt> if it did not fail.
    */
   public Throwable getFailure() {
      return failure;
   }

   /**
    * Get the query failure that this finished pair lacks data for, or <tt>null</tt> if there is
    * none. The pair is not failed (see {@link #isFailed()}): the query failed for an earlier
    * reader and was not run again.
    */
   public Exception getDataFailure() {
      if(!isCompleted() || cancelled) {
         return null;
      }

      // without the all-data of a brushed chart only the brushed part is plotted. Without the
      // chart data a script may still plot its own
      return zoomFailure != null ? zoomFailure : isPlotted() ? null : normalFailure;
   }

   /**
    * Check whether any data this pair was built from may have been cut short by a cancel of the
    * chart assembly's own QueryManager (#78033) -- e.g. a sibling query of the same brushed chart
    * cancelling the fetch or its one retry. A pair for which this is {@code true} still finishes
    * and is marked {@link #isCompleted()}, but should not be trusted as a reusable, correctly
    * rendered result; {@link ViewsheetSandbox#getVGraphPair} rebuilds such a pair instead of
    * reusing it.
    */
   public boolean isDataCut() {
      return dataCut;
   }

   /**
    * Check if graph was plotted. The graph may not be plotted if data is null (for whatever
    * reason), or if the graph definition is empty.
    */
   public boolean isPlotted() {
      return vgraph != null;
   }

   /**
    * Intialize visual graphs.
    */
   public void initGraph(ViewsheetSandbox box, String cname, Dimension maxsize,
                         boolean export, double scaleFont)
      throws Exception
   {
      initGraph(box, cname, maxsize, export, scaleFont, false);
   }

   /**
    * Intialize visual graphs.
    */
   public void initGraph(ViewsheetSandbox box, String cname, Dimension maxsize,
                         boolean export, double scaleFont, boolean forceExpand)
      throws Exception
   {
      // for Feature #26586, add ui processing time record when init the graph.

      ProfileUtils.addExecutionBreakDownRecord(box.getID(),
                                               ExecutionBreakDownRecord.UI_PROCESSING_CYCLE, args -> {
            try {
               legendRecount = false;
               initGraph0(box, cname, maxsize, export, scaleFont, forceExpand);

               // the legend count moved the legend; draw again from the saved position
               if(legendRecount) {
                  initGraph0(box, cname, maxsize, export, scaleFont, forceExpand);
               }
            }
            catch(MessageException messageException) {
               failure = messageException;
               throw messageException;
            }
            catch(DynamicColumnNotFoundException de) {
               failure = de;
               throw de;
            }
            catch(Exception e) {
               if(LOG.isDebugEnabled()) {
                  LOG.debug("init graph error: cancel={}", this.cancelled, e);
               }
               else {
                  LOG.warn("init graph error: cancel={}, {}", this.cancelled, e.getMessage());
               }

               failure = e;
               throw e;
            }
            catch(Error e) {
               failure = e;
               throw e;
            }
            finally {
               try {
                  recordDataTime(box, cname);
               }
               finally {
                  synchronized(completed) {
                     completed.set(true);
                     completed.notifyAll();
                  }
               }
            }
         });

      //initGraph0(box, cname, maxsize, export, scaleFont);
   }

   // also without a graph; a chart whose data can't be read keeps the time it was last read
   private void recordDataTime(ViewsheetSandbox box, String cname) {
      try {
         if(dataTime == null) {
            dataTime = box.getChartDataTime(cname);
         }

         if(box.getViewsheet().getAssembly(cname) instanceof ChartVSAssembly chart) {
            ChartDataTime.record(this, chart.getChartInfo());
         }
      }
      // the chart draws without its time
      catch(RuntimeException ex) {
         LOG.debug("Failed to find when the data of {} was read", cname, ex);
      }
   }

   /**
    * Get when the data of this graph was read.
    * @return the time, or null before the data is there.
    */
   public DataTime getDataTime() {
      return dataTime;
   }

   /**
    * Set the size of this graph.
    */
   public void initSize(ViewsheetSandbox box, String cname, Dimension maxsize, boolean export) {
      Viewsheet vs = box.getViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(cname);

      // the chart could have been remove by the time get-chart-areas is processed
      if(chart != null) {
         this.size = export && maxsize != null ?
            maxsize : VSUtil.getContentSize(chart, maxsize, export);
      }
   }

   /**
    * The space kept between a visible title lane and the plot of a marked chart.
    */
   static int titleGap(ChartVSAssemblyInfo ainfo) {
      return hasTitleBand(ainfo) ? ainfo.getPadding().top : 0;
   }

   /**
    * The least distance between the graph top and the row of y titles when the row shares the
    * space under a visible chart title, 0 when there is no such space.
    */
   static double titleLaneTopGap(ChartVSAssemblyInfo ainfo) {
      return hasTitleBand(ainfo) ? VGraph.LANE_TITLE_MIN_GAP : 0;
   }

   // check if a marked chart with a visible title keeps a band between the title and the plot
   private static boolean hasTitleBand(ChartVSAssemblyInfo ainfo) {
      if(!VizContext.of(ainfo).modern || !ainfo.isTitleVisible()) {
         return false;
      }

      VSChartInfo cinfo = ainfo.getVSChartInfo();
      return !(cinfo != null && GraphTypes.isMapContour(cinfo.getRTChartType()));
   }

   /**
    * Fold an author's stored resize percent into the unit ratios. The width keeps its size
    * relative to the plot, so a resize survives a container of another width (a mobile
    * layout). The height of a chart other than a relation chart keeps the unit ratio the
    * author set, which is a multiple of the minimum plot height: that minimum follows the
    * number of rows, so a filter that leaves fewer rows shrinks the plot with them. A percent
    * of the plot height would hold the plot at the same height for any number of rows.
    */
   static void applyResizePercent(VSChartInfo info, EGraph egraph, double initialWidthRatio,
                                  double initialHeightRatio)
   {
      boolean relation = egraph != null && egraph.getElementCount() > 0 &&
         egraph.getElement(0) instanceof RelationElement;

      // a relation chart's percent is of the initial ratio 1 it reports, so its size holds
      if(relation) {
         initialWidthRatio = 1;
         initialHeightRatio = 1;

         // the slider starts from the stored ratio, so an axis not resized keeps none
         if(!info.isWidthResized()) {
            info.setUnitWidthRatio(1);
         }

         if(!info.isHeightResized()) {
            info.setUnitHeightRatio(1);
         }
      }

      // a percent left behind by Reset Size applies to no axis
      if(info.isWidthResized() && info.getUnitWidthRatioPercent() >= 1) {
         info.setUnitWidthRatio(initialWidthRatio * info.getUnitWidthRatioPercent());
      }

      if(relation && info.isHeightResized() && info.getUnitHeightRatioPercent() >= 1) {
         info.setUnitHeightRatio(initialHeightRatio * info.getUnitHeightRatioPercent());
      }
   }

   /**
    * Intialize visual graphs.
    */
   private void initGraph0(ViewsheetSandbox box, String cname, Dimension maxsize,
                           boolean export, double scaleFont, boolean forceExpand)
      throws Exception
   {
      boolean[] cut = { false };
      DataSet data = (DataSet) box.getData(cname, true, DataMap.NORMAL, cut);
      dataCut = dataCut || cut[0];
      normalFailure = data == null ? box.getDataFailure(cname, DataMap.NORMAL) : null;

      if(data != null) {
         LOG.debug("Chart {} finished processing: {} row(s)", cname, data.getRowCount() + 1);
      }

      this.vbox = box;

      if(cancelled) {
         return;
      }

      cut[0] = false;
      DataSet adata = (DataSet) box.getData(cname, true, DataMap.ZOOM, cut);
      dataCut = dataCut || cut[0];
      zoomFailure = adata == null ? box.getDataFailure(cname, DataMap.ZOOM) : null;
      dataTime = box.getChartDataTime(cname);

      if(cancelled) {
         return;
      }

      Viewsheet vs = box.getViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(cname);
      int index = cname.lastIndexOf(".");

      if(index >= 0) {
         box = box.getSandbox(cname.substring(0, index));
         cname = cname.substring(index + 1);
         vs = box.getViewsheet();
      }

      if(chart == null) {
         // a chart may have been removed (in wizard) before the image is generated.
         // don't throw an exception since the chart will be refreshed with the new
         // recommended chart.
         //throw new RuntimeException("Chart not found: " + cname);
         return;
      }

      if(cancelled) {
         return;
      }

      initSize(box, cname, maxsize, export);
      final ChartVSAssemblyInfo ainfo = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      fixChartFormat(ainfo);
      this.assemblyInfo = ainfo;
      this.vsrc = GraphUtil.getVisualSource(ainfo);
      VariableTable vars = box.getAllVariables();
      this.modern = VizContext.of(ainfo).modern;
      Insets layoutPadding = ainfo.getLayoutPadding();
      this.topPadding = layoutPadding.top;
      this.leftPadding = layoutPadding.left;
      this.bottomPadding = layoutPadding.bottom;
      this.rightPadding = layoutPadding.right;

      // create vgraph
      cinfo = ainfo.getVSChartInfo();

      ((AbstractChartInfo) cinfo).fixTimeSeries();

      ChartDescriptor cdesc = ainfo.getChartDescriptor();
      odesc = (ChartDescriptor) cdesc.clone();

      if(cinfo instanceof VSChartInfo) {
         ((VSChartInfo) cinfo).setLinkVarTable(box.getAllVariables());
         ((VSChartInfo) cinfo).setLinkSelections(box.getSelections());
         cinfo.setChartDescriptor(odesc);
      }

      // write sco file for debug
      /*
      if("true".equals(SreeEnv.getProperty("graph.dump"))) {
         String dir = Tool.getCacheDirectory();
         File file = new File(Tool.convertUserFileName(dir), "graph.sco");
         SCOHelper helper = SCOHelper.createWHelper(file);
         LOG.debug("write sco file to: " + file.getAbsolutePath());
         helper.write(ainfo, adata, data, vars);
      }
      */

      if(cancelled) {
         return;
      }

      Creator creator = null;
      Creator creator2 = null;
      DataSet vdata = null;
      VSChartInfo info = chart.getVSChartInfo();

      if(data != null) {
         vdata = getVisualDataSet(box, ainfo);

         if(info.isNeedResetShape()) {
            try(CategoricalColorFrameContext.Scope scope =
                   CategoricalColorFrameContext.bind(box.getViewsheet())) {
               GraphUtil.fixVisualFrame(info.getShapeField(),
                  ChartConstants.AESTHETIC_SHAPE, info.getRTChartType(), info,
                  VizContext.of(ainfo));
            }
            info.setNeedResetShape(false);
         }

         if(cancelled) {
            return;
         }

         // dataset may be changed in script, don't modified the cached copy
         if(data instanceof VSDataSet) {
            data = (DataSet) data.clone();
         }
         else if(data instanceof ExpandableDataSet) {
            data = (DataSet) data.clone();
         }
      }

      synchronized(info) {
         try {
            creator = new Creator(ainfo, vbox, data, adata, vdata, vars, this.size);
            creator2 = new Creator(ainfo, vbox, data, adata, vdata, vars, this.size);
         }
         catch(Exception ex) {
            if(cancelled) {
               return;
            }

            throw ex;
         }
      }

      EGraph egraph2 = null;
      String script = ainfo.getScript();

      if(!Tool.isEmptyString(script) && ainfo.isScriptEnabled()) {
         ViewsheetScope scope = vbox.getScope();
         double osize = 0;
         vbox.lockWrite();

         try {
            // execute on egraph
            scope.resetChartScriptable(chart);
            ChartVSAScriptable cscriptable = (ChartVSAScriptable) scope.getVSAScriptable(cname);

            // delay the creation of graph so changes to the binding will
            // be reflected in the graph
            cscriptable.setGraphCreator(this.creator = creator);

            // since we are executing the script here, clear out runtime info
            // so changes don't accummulate
            if(ainfo.getRTChartDescriptor() != null && ainfo.getChartDescriptor() != null) {
               ainfo.setRTChartDescriptor((ChartDescriptor) ainfo.getChartDescriptor().clone());
            }

            Throwable scriptError = executeOwnScript(box, chart, scope, script, cname, true);
            creator.setScriptExecuted(true);

            // an export builds the graph once, and this run ignores the failure; without this the
            // failure of the chart's own script is lost, and the external-service Console cannot show it
            // (Bug #82316). It is recorded only when this thread has a list: the external-service console
            // scope installs one, and so do a few sandbox sites on any thread.
            if(export && scriptError instanceof ScriptException) {
               List<Exception> exceptions = WorksheetService.ASSET_EXCEPTIONS.get();

               if(exceptions != null) {
                  exceptions.add((Exception) scriptError);
               }
            }

            EGraph oegraph = null;
            DataSet nset = null;
            boolean isChanged = false;

            try {
               egraph = creator.getGraph();
               oegraph = creator.getCreatedGraph();
               this.data = creator.getGraphDataSet();
               VSChartInfo oinfo = creator.getChartInfo();
               osize = creator.getLegendSize();

               // support script created dataset
               // when put the dataset script, we will convert the value to
               // dataset, so here it must be dataset when get dataset
               nset = creator.getDataSet();

               // initialize flag - changed by script in structure or not
               cscript = isChangedByScript0(nset, this.data, egraph, oegraph);
               isChanged = needGenerateNewGraph(ainfo, oinfo, cdesc);
            }
            catch(DynamicColumnNotFoundException de) {
               throw de;
            }
            catch(Exception ex) {
               // if the script changes binding (e.g. setColorField),
               // the dataset may not contain the columns for the new binding,
               // and causes a 'column not found' exception, we should
               // continue and get a new dataset and re-generate
               // the egraph in the next block
               LOG.debug("The binding has changed. The graph will be regenerated", ex);
               isChanged = true;
            }

            // descriptor change, create graph
            try {
               if(!cscript && isChanged) {
                  box.resetDataMap(cname);
                  boolean[] rcut = { false };
                  data = (DataSet) box.getData(cname, true, DataMap.NORMAL, rcut);
                  dataCut = dataCut || rcut[0];
                  normalFailure = data == null ?
                     box.getDataFailure(cname, DataMap.NORMAL) : null;
                  rcut[0] = false;
                  adata = (DataSet) box.getData(cname, true, DataMap.ZOOM, rcut);
                  dataCut = dataCut || rcut[0];
                  zoomFailure = adata == null ?
                     box.getDataFailure(cname, DataMap.ZOOM) : null;
                  dataTime = box.getChartDataTime(cname);
                  vdata = getVisualDataSet(box, ainfo);
                  VSChartInfo tinfo = ainfo.getVSChartInfo();

                  if(tinfo.isNeedResetShape()) {
                     try(CategoricalColorFrameContext.Scope scope2 =
                            CategoricalColorFrameContext.bind(vbox.getViewsheet())) {
                        GraphUtil.fixVisualFrame(tinfo.getShapeField(),
                                                 ChartConstants.AESTHETIC_SHAPE,
                                                 tinfo.getRTChartType(), tinfo,
                                                 VizContext.of(ainfo));
                     }
                     tinfo.setNeedResetShape(false);
                  }

                  creator = new Creator(ainfo, vbox, data, adata, vdata, vars, this.size);
                  cscriptable.setGraphCreator(this.creator = creator);
                  egraph = creator.getGraph();
                  this.data = creator.getGraphDataSet();
               }
            }
            catch(Exception ex) {
               throw ex;
            }

            // don't accummulate script changes
            if(!cscript && isChanged && !cscriptable.hasHyperlink()) {
               script = "";
            }

            if(!"".equals(script)) {
               // clear one of chart's alert message
               Tool.getUserMessage();
            }
            // the script is not run again to report its error, so report a bindingInfo write
            // that failed loud in the first run, which ignored it (Bug #76862). Other errors
            // of that run keep going unreported here, as before
            else if(BindingFieldShelfException.find(scriptError) != null) {
               reportScriptError(scriptError);
            }

            if(cscript && isChanged && vbox.getMode() == Viewsheet.SHEET_DESIGN_MODE) {
               CoreTool.addUserMessage(Catalog.getCatalog().getString(
                  "viewer.viewsheet.chart.bindingScriptChangeIgnored"));
            }

            // execute on egraph2
            cscriptable.setGraphCreator(this.creator = creator2);
            executeOwnScript(box, chart, scope, script, ainfo.getName(), false);

            // descriptor change, create graph
            try {
               if(!cscript && isChanged) {
                  creator2 = new Creator(ainfo, vbox, data, adata, vdata, vars, this.size);
                  cscriptable.setGraphCreator(this.creator = creator2);
                  egraph2 = creator2.getGraph();
                  this.data = creator2.getGraphDataSet();
               }
            }
            catch(Exception ex) {
               throw ex;
            }

            // script created graph
            if(egraph2 == null) {
               egraph2 = creator2.getGraph();
            }

            if(!cscript && isChanged) {
               // do nothing
            }
            else if(nset != null) {
               this.data = scriptDataSet(this.data, nset);
            }

            // for script chart, if multi-element is defined but no color frame,
            // here create one default color frame for better user experience
            if(cscript) {
               ColorFrame color = GraphUtil.getColorFrame(egraph);

               if(color == null) {
                  // the chart's own palette, so a modern script chart is not coloured from the
                  // classic list
                  List<Color> palette = Arrays.asList(
                     VSChartPaletteDefaults.seedPalette(VizContext.of(ainfo)));
                  color = GraphGenerator.createCombinedColorFrame(egraph, palette);

                  if(color != null) {
                     GraphUtil.setColorFrame(egraph, color);
                  }

                  color = GraphGenerator.createCombinedColorFrame(egraph2, palette);

                  if(color != null) {
                     GraphUtil.setColorFrame(egraph2, color);
                  }
               }
            }

            try(CategoricalColorFrameContext.Scope scope3 =
                   CategoricalColorFrameContext.bind(box.getViewsheet()))
            {
               sortFrameValues(egraph, this.data, creator.getFunnelStage());
               sortFrameValues(egraph2, this.data, creator2.getFunnelStage());
            }

            ganttLevel = creator.getGanttLevel();

            // repopulate the properties changed by script
            info = chart.getVSChartInfo();
            info.setFacet(egraph.getCoordinate() instanceof FacetCoord);

            // if the legend layout is changed, we set the preferred size from
            // the descriptor if the size has not been touched by the script.
            // this is required if the preferred width/height is set and then
            // the legend is moved to a different side.
            if(osize == egraph.getLegendPreferredSize()) {
               LegendsDescriptor legends = cdesc.getLegendsDescriptor();

               GraphUtil.setLegendSize(egraph, legends);
               GraphUtil.setLegendSize(egraph2, legends);
            }
         }
         catch(MessageException messageException) {
            throw messageException;
         }
         catch(Exception ex) {
            String linemsg = Catalog.getCatalog().getString("Script failed") + " " +
               ex.getMessage();
            throw new MessageException(linemsg, ex);
         }
         finally {
            vbox.unlockWrite();
         }
      }
      else {
         try {
            egraph = creator.getGraph();
            this.data = creator.getGraphDataSet();
            egraph2 = creator2.getGraph();
         }
         catch(Exception e) {
            if(cancelled) {
               LOG.warn("graph is canceled:", e);
               return;
            }

            throw e;
         }
      }

      // GDebug.dumpGraph(egraph, this.data);
      // GDebug.printDataSet(this.data);
      if(scaleFont != 1) {
         scaleTextSpecs(egraph, scaleFont);
         scaleTextSpecs(egraph2, scaleFont);
      }
      else {
         double sf = 1.0;

         // scale by scalar of which ever axis has become the smallest proportionally to the
         // original size, but do not scale upwards in size
         if(ainfo != null && ainfo.getLayoutSize() != null && ainfo.getPixelSize() != null) {
            // avoid scaling unless extremely small
            sf = ainfo.getLayoutSize().getHeight() * 2.5 / ainfo.getPixelSize().getHeight();
            sf = Math.min(1.0f, sf);
         }

         if(sf < 1) {
            scaleTextSpecs(egraph, sf);
            scaleTextSpecs(egraph2, sf);
         }
      }

      // the upright texture patterns are only for a modern chart; a classic chart keeps the
      // classic ones (Bug #82588). Set on the final graphs, after the script has run.
      if(modern) {
         GraphUtil.setModernTextures(egraph);
         GraphUtil.setModernTextures(egraph2);
      }

      if(this.data == null) {
         LOG.debug("Data is null in VGraphPair: {}", cname);
         return;
      }

      if(!GraphTypeUtil.supportShapeFrame(egraph)) {
         LOG.debug("Chart does not support shape frame.");
      }

      // empty chart, don't plot
      if(egraph.getElementCount() == 0) {
         ainfo.setNoData(true);
         return;
      }

      if(cancelled) {
         return;
      }

      // a composer draw of real rows takes a requested count; a moved legend re-runs the creators.
      // Rows a cancel may have cut short leave it pending for the redraw
      if(!legendRecount && !dataCut && box.getMode() == Viewsheet.SHEET_DESIGN_MODE &&
         !vs.getViewsheetInfo().isMetadata() && ainfo.needsLegendCount())
      {
         int count = LegendEntryCount.count(egraph);
         boolean moved = false;

         // the view's filters don't narrow the count; no legend drawn stays pending
         if(count > 0 && ChartVSAQuery.isViewFiltered(box, chart)) {
            count = countBindingLegend(box, cname, ainfo, vars);
         }

         if(count > 0) {
            vbox.lockWrite();

            try {
               moved = ainfo.applyLegendCount(count > LegendEntryCount.CROWDED_ABOVE);
            }
            finally {
               vbox.unlockWrite();
            }
         }

         if(moved) {
            legendRecount = true;
            return;
         }
      }

      int gap = titleGap(ainfo);
      egraph.setTopInset(gap);
      double laneGap = titleLaneTopGap(ainfo);
      egraph.setYTitleLaneTopGap(laneGap);

      if(egraph2 != null) {
         egraph2.setTopInset(gap);
         egraph2.setYTitleLaneTopGap(laneGap);
      }

      // get size
      width = ewidth = (int) size.getWidth();
      height = eheight = (int) size.getHeight();
      int width2 = width - leftPadding - rightPadding;
      int height2 = height - topPadding - bottomPadding;
      boolean evgraphNeeded = false;

      // make sure the evgraph legend has same size as vgraph
      if(egraph != null && egraph.getCoordinate() != null) {
         egraph.getCoordinate().setLayoutSize(new DimensionD(width2, height2));
      }

      if(evgraph != null && evgraph.getCoordinate() != null) {
         egraph2.getCoordinate().setLayoutSize(new DimensionD(width2, height2));
      }

      try {
         plotter1 = Plotter.getPlotter(egraph);
         vgraph = plotter1.plotAndLayout(this.data, 0, 0, width2, height2);

         if(box.getMode() == Viewsheet.SHEET_DESIGN_MODE && ainfo.getVSChartInfo() != null) {
            ainfo.getVSChartInfo().setDivergingColorFields(DivergingRamps.drawnFields(egraph));
         }
         plotter1 = null;

         if(cancelled) {
            return;
         }

         // after the cancel check, a cancelled pair's plot is stale
         ChartSeriesTable.record(this, ainfo);
         DateComparisonUtil.checkGraphValidity(ainfo, vgraph);
         final boolean scrollable = GraphUtil.isScrollable(vgraph, info);
         evgraph = null;
         evgraphNeeded = scrollable && !forceExpand;
      }
      catch(MessageException messageException) {
         throw messageException;
      }
      catch(Throwable ex) {
         if(!isCancelled()) {
            LOG.error("Failed to generate chart: " + ex, ex);
         }

         throw new MessageException(ex, LogLevel.DEBUG, false);
      }

      if(cancelled) {
         return;
      }

      // underline for hyperlink text
      if(box.getMode() == Viewsheet.SHEET_RUNTIME_MODE) {
         GraphUtil.processHyperlink(chart.getVSChartInfo(), getExpandedVGraph(), data, modern);
      }

      if(cancelled) {
         return;
      }

      final Rectangle2D graphBounds = vgraph.getBounds();
      final double graphWidth = graphBounds.getWidth();
      final double graphHeight = graphBounds.getHeight();
      final Rectangle2D plotBounds = vgraph.getPlotBounds();
      final double plotWidth = plotBounds.getWidth();
      final double plotHeight = plotBounds.getHeight();
      final double sideW = graphWidth - plotWidth;
      final double sideH = graphHeight - plotHeight;
      double minPlotWidth = Math.min(vgraph.getMinPlotWidth(), 1000000);
      double minPlotHeight = Math.min(vgraph.getMinPlotHeight(), 1000000);

      // for wordcloud, the ratio is the multiple of the graph plot size.
      if(GraphTypeUtil.isWordCloud(info) || GraphTypeUtil.isDotPlot(info)) {
         minPlotWidth = plotWidth;
         minPlotHeight = plotHeight;
      }

      double initialWidthRatio = plotWidth / minPlotWidth;
      double initialHeightRatio = plotHeight / minPlotHeight;
      double effectiveWidthRatio = initialWidthRatio;
      double effectiveHeightRatio = initialHeightRatio;

      // remove the label after the getMinPlotWidth/Height have been called so the
      // label size is included (same as export) (47827).
      // do this before the isVScrollable/isHScrollable so the scrollable is same
      // as before 13.3 (47874).
      if(!export && evgraphNeeded) {
         // if evgraph exists, axis is not used on the gui, so we can remove the labels to
         // reduce memory usage
         for(Axis axis : vgraph.getCoordinate().getAxes(true)) {
            axis.removeAllLabels();
         }
      }

      // tree/network scaling is applied by setting width/height ratio (in GraphGenerator).
      // we get that ratio directly instead of computing it from the current sizes.
      // for tree/network the ratio is an absolute node scale, so the base must be 1 before
      // the percent is converted to the unit ratio below, not plot/min (80095).
      if(vgraph.getEGraph().getElementCount() > 0 &&
         vgraph.getEGraph().getElement(0) instanceof RelationElement)
      {
         RelationElement elem = (RelationElement) vgraph.getEGraph().getElement(0);
         effectiveWidthRatio = elem.getWidthRatio();
         effectiveHeightRatio = elem.getHeightRatio();
         initialWidthRatio = 1;
         initialHeightRatio = 1;
      }

      applyResizePercent(info, vgraph.getEGraph(), initialWidthRatio, initialHeightRatio);

      double widthRatio = info.getUnitWidthRatio();
      double heightRatio = info.getUnitHeightRatio();
      boolean scrollable = GraphUtil.isScrollable(vgraph, info);
      boolean vScrollable = GraphUtil.isVScrollable(vgraph, info);
      boolean hScrollable = GraphUtil.isHScrollable(vgraph, info);
      final boolean singlePoint = isSinglePoint(egraph);
      final boolean invertedGraph = info.isInvertedGraph();

      info.setInitialHeightRatio(initialHeightRatio);
      info.setInitialWidthRatio(initialWidthRatio);
      info.setEffectiveWidthRatio(effectiveWidthRatio);
      info.setEffectiveHeightRatio(effectiveHeightRatio);

      if(scrollable) {
         // limit the size of a faceted chart to 1/3rd of the size of the actual chart
         if(info.isWidthResized()) {
            // resize ratio is applied to vertex width for relation graph, which would
            // change the preferred/min width for its calculation, so it should not be
            // scaled again.
            if(!(info instanceof RelationChartInfo)) {
               minPlotWidth *= widthRatio;
            }
         }
         else if(singlePoint && invertedGraph) {
            minPlotWidth /= 3;
            widthRatio /= 3;
            hScrollable = true;
         }

         if(info.isHeightResized()) {
            // see above
            if(!(info instanceof RelationChartInfo)) {
               minPlotHeight *= heightRatio;
            }
         }
         else if(singlePoint && !invertedGraph) {
            minPlotHeight /= 3;
            heightRatio /= 3;
            vScrollable = true;
         }
         else if(cdesc.isSparkline()) {
            minPlotHeight /= 5;
            heightRatio /= 5;
         }

         // if min size is smaller than the actual size then use the actual size
         if(minPlotWidth < plotWidth) {
            ewidth = (int) (plotWidth + sideW);
         }
         else if(hScrollable) {
            ewidth = (int) (minPlotWidth + sideW);
            info.setEffectiveWidthRatio(widthRatio);
         }
         else {
            ewidth = ewidth - leftPadding - rightPadding;
         }

         if(minPlotHeight < plotHeight) {
            eheight = (int) (plotHeight + sideH);
         }
         else if(vScrollable) {
            eheight = (int) (minPlotHeight + sideH);
            info.setEffectiveHeightRatio(heightRatio);
         }
         else {
            eheight = eheight - topPadding - bottomPadding;
         }
      }
      else {
         ewidth = ewidth - leftPadding - rightPadding;
         eheight = eheight - topPadding - bottomPadding;
      }

      if(evgraphNeeded) {
         createEVGraph(egraph2, ewidth, eheight);

         if(evgraph != null && evgraph.getCoordinate().requiresReplot()) {
            createEVGraph(egraph2, ewidth, eheight);
         }

         if(evgraph != null && box.getMode() == Viewsheet.SHEET_RUNTIME_MODE) {
            GraphUtil.processHyperlink(chart.getVSChartInfo(), getExpandedVGraph(), data, modern);
         }
      }

      //GDebug.snap(evgraph != null ? evgraph : vgraph, "/tmp/graph.png");

      if(cancelled) {
         return;
      }

      //==========================================================================
      // if graph is scrollable,
      //   vgraph - contains title, legend, but no vo or axes
      //   evgraph - contains no title
      // otherwise, evgraph is null and vgraph contains everything
      //==========================================================================

      // @by arrowz to fix bug1254216371337
      // If there are multiple cities in one state or country, multiple polygon
      // vos are created for one state or country.In brush source map some are
      // gray, some are red. Red ones should be always on the top of gray ones.
      info = chart.getVSChartInfo();
      ConditionList bconds = chart.getBrushConditionList(null, true);

      if(info instanceof VSMapInfo && bconds != null && !bconds.isEmpty()) {
         int cnt = getExpandedVGraph().getVisualCount();
         List<Visualizable> povos = new Vector<>(); // polygon
         List<Visualizable> ptvos = new Vector<>(); // point

         for(int i = cnt - 1; i >= 0; i--) {
            Visualizable visual = getExpandedVGraph().getVisual(i);

            if(visual instanceof PolygonVO) {
               PolygonVO vo = (PolygonVO) visual;
               Color color = ((ElementGeometry) vo.getGeometry()).getColor(0);

               if(color.equals(brushHLColor)) {
                  getExpandedVGraph().removeVisual(visual);
                  povos.add(visual);
               }
            }
            else if(visual instanceof PointVO) {
               getExpandedVGraph().removeVisual(visual);
               ptvos.add(visual);
            }
         }

         for(int i = povos.size() - 1; i >= 0; i--) {
            getExpandedVGraph().addVisual(povos.get(i));
         }

         for(int i = ptvos.size() - 1; i >= 0; i--) {
            getExpandedVGraph().addVisual(ptvos.get(i));
         }
      }

      // clear the runtime infos, when the graph has been created
      // @by larryl, clearing runtime information after each graph init is problematic
      // since the graph pair may be requested multiple times (for chart model and
      // change image). it seems we should make sure the runtime info is up-to-date
      // through other means. this feels like a hack at some point to make sure
      // runtime info is updated on each graph generation.
      // clearRuntimeInfos(ainfo);
   }

   private void createEVGraph(EGraph egraph2, int ewidth, int eheight) {
      plotter2 = Plotter.getPlotter(egraph2);
      evgraph = plotter2.plot(this.data);
      plotter2 = null;

      if(evgraph == null) {
         return;
      }

      LegendGroup vlegends = vgraph.getLegendGroup();
      LegendGroup evlegends = evgraph.getLegendGroup();

      // use the legend size of vgraph layout in evgraph to force the evgraph legend
      // to match vgraph.
      if(vlegends != null && evlegends != null) {
         // vgraph and evgraph are built from independently generated EGraphs, so a
         // shared-color legend may resolve to a different legend count in each. Only
         // sync sizes for legends that exist in both to avoid an NPE (bug#75696).
         for(int i = 0; i < vlegends.getLegendCount() && i < evlegends.getLegendCount(); i++) {
            Legend vlegend = vlegends.getLegend(i);
            Legend evlegend = evlegends.getLegend(i);
            Rectangle2D vbounds = vlegend.getBounds();
            DimensionD psize = new DimensionD(vbounds.getWidth(), vbounds.getHeight());
            LegendSpec spec = evlegend.getVisualFrame().getLegendSpec();
            spec.setPreferredSize(psize);
         }
      }

      // For facet charts the expanded graph will be created even though there's no scrolling.
      // If that's the case then the scaled size will be smaller than the design size so we
      // will want to use the design size instead.
      evgraph.followTitles(vgraph);
      evgraph.layout(0, 0, ewidth, eheight);
   }

   /**
    * Wait for init to complete (or cancelled).
    */
   public void waitInit() {
      synchronized(completed) {
         while(!completed.get() && !cancelled) {
            try {
               completed.wait(2000);
            }
            catch(InterruptedException e) {
            }
         }
      }
   }

   // the chart's own script, whose title writes replace those of its last run
   private Throwable executeOwnScript(ViewsheetSandbox box, ChartVSAssembly chart,
                                      ViewsheetScope scope, String script, String cname,
                                      boolean ignoreError)
   {
      // an emptied second run keeps what the first one wrote to the title
      if(Tool.isEmptyString(script)) {
         return null;
      }

      TitleScript titleScript = box.beginTitleScript(chart);

      try {
         return executeScript(scope, script, cname, ignoreError);
      }
      finally {
         box.endTitleScript(titleScript);
      }
   }

   // Execute script and report error. Returns the error, reported or not.
   private Throwable executeScript(ViewsheetScope scope, String script, String cname,
                                   boolean ignoreError)
   {
      try {
         scope.execute(script, cname);
         return null;
      }
      catch(Throwable ex) {
         // a lock stall or a lost swap file is not a script failure to swallow and render
         // past: rethrow it so the chart fails with the swap error instead of rendering
         // silently wrong/empty data, regardless of ignoreError (#77123, #77910, #78099)
         DataUnavailable.rethrow(ex);
         // nor is a table the script read that failed to load for a reader that has to fail,
         // e.g. a scheduled run: rendering past it would export the chart without what the
         // script sets (#78083)
         TableLoadException.rethrow(ex);

         if(!ignoreError) {
            reportScriptError(ex);
            // allow chart to be rendered when script fails
         }

         return ex;
      }
   }

   private static void reportScriptError(Throwable ex) {
      LOG.debug("Script failed", ex);

      String linemsg = Catalog.getCatalog().getString("Script failed") + ex.getMessage();
      Tool.addUserMessage(linemsg);
   }

   /**
    * Scale all the text spec font size with scale ratio.
    */
   private void scaleTextSpecs(EGraph graph, double scaleFont) {
      for(int i = 0; i < graph.getElementCount(); i++) {
         scaleGraphElementFont(graph.getElement(i), scaleFont);
      }

      scaleTextSpecFont(graph.getXTitleSpec().getTextSpec(), scaleFont);
      scaleTextSpecFont(graph.getYTitleSpec().getTextSpec(), scaleFont);
      scaleTextSpecFont(graph.getX2TitleSpec().getTextSpec(), scaleFont);
      scaleTextSpecFont(graph.getY2TitleSpec().getTextSpec(), scaleFont);

      Collection<Scale> scales = GraphUtil.getAllScales(graph.getCoordinate());

      for(Scale scale : scales) {
         AxisSpec aspec = scale.getAxisSpec();
         scaleTextSpecFont(aspec.getTextSpec(), scaleFont);
         aspec.setAxisSize(aspec.getAxisSize() * scaleFont);
      }

      VisualFrame[] frames = graph.getVisualFrames();

      for(VisualFrame frame : frames) {
         LegendSpec legendSpec = frame.getLegendSpec();

         if(legendSpec != null) {
            scaleTextSpecFont(legendSpec.getTextSpec(), scaleFont);
            scaleTextSpecFont(legendSpec.getTitleTextSpec(), scaleFont);
         }
      }

      for(int i = 0; i < graph.getFormCount(); i++) {
         GraphForm form = graph.getForm(i);

         if(form instanceof LabelForm) {
            scaleTextSpecFont(((LabelForm) form).getTextSpec(), scaleFont);
         }
         else if(form instanceof TargetForm) {
            scaleTextSpecFont(((TargetForm) form).getTextSpec(), scaleFont);
         }
      }
   }

   private void scaleGraphElementFont(GraphElement elem, double scaleFont) {
      if(elem == null) {
         return;
      }

      scaleTextSpecFont(elem.getTextSpec(), scaleFont);

      if(elem instanceof TreemapElement) {
         TreemapElement telem = (TreemapElement) elem;

         for(int j = 0; j < telem.getTreeDimCount(); j++) {
            String dim = telem.getTreeDim(j);
            scaleTextSpecFont(telem.getLabelTextSpec(dim), scaleFont);
         }
      }
   }

   /**
    * Scale the text spect font size with the scale ratio.
    */
   private void scaleTextSpecFont(TextSpec spec, double scaleFont) {
      Font font = spec.getFont();
      float scaledSize = (float) (font.getSize() * scaleFont);

      if(font.getSize() < 18 && scaledSize > 18) {
         scaledSize = 18;
      }

      if(font.getSize() >= 10 && scaledSize < 10) {
         scaledSize = 10;
      }

      font = font.deriveFont(scaledSize);
      spec.setFont(font);
   }

   private void fixChartFormat(ChartVSAssemblyInfo info) {
      ChartFormatDefaults.fix(info);
   }

   /**
    * Sort the categorical scale values if the comparator is changed by script.
    *
    * @param funnelStage the stage a marked funnel orders its colours by, or null.
    */
   private void sortFrameValues(EGraph egraph, DataSet data, XDimensionRef funnelStage) {
      if(data != null) {
         VisualFrame[] frames = egraph.getVisualFrames();

         for(VisualFrame frame : frames) {
            if(frame.getField() != null) {
               Comparator comp = data.getComparator(frame.getField());

               if(comp != null && !(comp instanceof DefaultComparer)) {
                  VSFrameVisitor.syncCategoricalFrame(frame, data);
                  FunnelColorOrder.relist(egraph, frame, funnelStage, data);
               }
            }
         }
      }
   }

   /**
    * Count the legend drawn from the chart's own bound data. Zero when that data is not
    * available, which leaves the count pending.
    */
   private int countBindingLegend(ViewsheetSandbox box, String cname,
                                  ChartVSAssemblyInfo ainfo, VariableTable vars)
   {
      boolean[] cut = { false };
      Boolean qcancel = VSAQuery.Q_CANCEL.get();

      try {
         // leave the chart's other queries running
         VSAQuery.Q_CANCEL.set(Boolean.FALSE);
         DataSet data = (DataSet) box.getData(cname, true, DataMap.BINDING, cut);

         if(data == null || cut[0] || cancelled) {
            return 0;
         }

         // the creator may change the data set, keep the cached copy
         data = (DataSet) data.clone();
         Creator creator;

         synchronized(ainfo.getVSChartInfo()) {
            creator = new Creator(ainfo, vbox, data, null, null, vars, size);
         }

         return LegendEntryCount.count(creator.createGraph());
      }
      catch(LockRestoreException ex) {
         throw ex;
      }
      catch(Exception ex) {
         LOG.debug("Failed to count the legend of {} on its bound data", cname, ex);
         return 0;
      }
      finally {
         // the full data isn't kept for the next draw
         box.removeBindingData(cname);

         if(qcancel == null) {
            VSAQuery.Q_CANCEL.remove();
         }
         else {
            VSAQuery.Q_CANCEL.set(qcancel);
         }
      }
   }

   /**
    * Get visual data set.
    */
   private DataSet getVisualDataSet(ViewsheetSandbox box,
                                    ChartVSAssemblyInfo ainfo) throws Exception
   {
      /*
      boolean consistent = "true".equals(
         SreeEnv.getProperty("graph.visual.consistency.viewsheet"));

      if(!consistent) {
         return null;
      }

      VSChartInfo cinfo = ainfo.getVSChartInfo();

      if(cinfo != null &&
         cinfo.getRTFields(false, true, true, false).length <= 0)
      {
         return null;
      }

      return (DataSet) box.getData(ainfo.getAbsoluteName(), true,
                                   DataMap.NO_FILTER);
      */
      return null;
   }

   /**
    * The data set a chart is plotted with when its script set or read the chart's data set.
    * @param graphData the data set of the generated graph.
    * @param nset      the script's data set.
    */
   static DataSet scriptDataSet(DataSet graphData, DataSet nset) {
      // make sure added dimensions and measures are not lost. (73088)
      if(graphData instanceof ExpandableDataSet) {
         return ((ExpandableDataSet) graphData).create(nset);
      }

      // a collapsed Gantt draws its summary bars from rows appended to the task rows
      if(graphData instanceof GanttSummaryDataSet summary) {
         return summary.create(nset);
      }

      return nset;
   }

   /**
    * Check if chart is changed by script.
    */
   private boolean needGenerateNewGraph(ChartVSAssemblyInfo ainfo,
      VSChartInfo oinfo, ChartDescriptor desc)
   {
      ChartDescriptor rdesc = ainfo.getRTChartDescriptor();
      VSChartInfo ninfo = ainfo.getVSChartInfo();

      if(ninfo == null) {
         return false;
      }

      if(!ninfo.equalsContent(oinfo)) {
         return true;
      }

      if(ninfo.getRTChartType() != oinfo.getRTChartType()) {
         return true;
      }

      if(rdesc == null) {
         return false;
      }

      if(!rdesc.equalsContent(desc)) {
         return true;
      }

      if(ninfo.getRTAxisDescriptor() != null &&
         !ninfo.getRTAxisDescriptor().equalsContent(oinfo.getAxisDescriptor()))
      {
         return true;
      }

      if(ninfo.getRTAxisDescriptor2() != null &&
         !ninfo.getRTAxisDescriptor2().equalsContent(oinfo.getAxisDescriptor2()))
      {
         return true;
      }

      ChartRef[][] nrefs = {ninfo.getRTXFields(), ninfo.getRTYFields()};
      ChartRef[][] orefs = {oinfo.getRTXFields(), oinfo.getRTYFields()};

      // if axis descriptors changed in script and not included in egraph
      for(int i = 0; i < nrefs.length; i++) {
         for(int j = 0; j < nrefs[i].length; j++) {
            VSChartRef nref = (VSChartRef) nrefs[i][j];
            VSChartRef oref = (VSChartRef) orefs[i][j];

            // ChartScriptable creates RTAxisDescriptor so if the
            // original ref has a null rt axis descriptor, we
            // shouldn't treat it as changed by script
            if(oref.getRTAxisDescriptor() != null &&
               !nref.getRTAxisDescriptor().
               equalsContent(oref.getRTAxisDescriptor()))
            {
               return true;
            }
         }
      }

      return isMapInfoChanged(oinfo, ninfo);
   }

   /**
    * Check whethere map info is changed.
    */
   private boolean isMapInfoChanged(VSChartInfo oinfo, VSChartInfo ninfo) {
      if(!(ninfo instanceof VSMapInfo) || !(oinfo instanceof VSMapInfo)) {
         return false;
      }

      VSMapInfo mapInfo0 = (VSMapInfo) oinfo;
      VSMapInfo mapInfo1 = (VSMapInfo) ninfo;
      ChartRef[] refs0 = mapInfo0.getRTGeoFields();
      ChartRef[] refs1 = mapInfo1.getRTGeoFields();

      if(refs0.length != refs1.length) {
         return true;
      }

      for(int i = 0; i < refs0.length; i++) {
         if(!refs0[i].equals(refs1[i])) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if chart is changed by script in structure or not.
    */
   private boolean isChangedByScript0(DataSet ndata, DataSet data,
                                      EGraph ngraph, EGraph graph) {
      if(ndata != null && ndata != data) {
         isStructureChanged = true;
         return true;
      }

      if(ngraph == graph) {
         return false;
      }

      if(graph == null || ngraph == null) {
         isStructureChanged = true;
         return true;
      }

      isStructureChanged = isStructureChanged(ngraph, graph);
      int cnt = graph.getElementCount();

      if(cnt != ngraph.getElementCount()) {
         return true;
      }

      for(int i = 0; i < cnt; i++) {
         GraphElement elem = graph.getElement(i);
         GraphElement nelem = ngraph.getElement(i);

         if(!elem.equalsContent(nelem)) {
            return true;
         }
      }

      cnt = graph.getFormCount();

      if(cnt != ngraph.getFormCount()) {
         return true;
      }

      for(int i = 0; i < cnt; i++) {
         GraphForm form = graph.getForm(i);
         GraphForm nform = ngraph.getForm(i);

         if(!form.equalsContent(nform)) {
            return true;
         }
      }

      return isCoordChanged(ngraph, graph);
   }

   /**
    * Check if the ngraph's binding structure is changed or not, to determine
    * if we should support interactions such as brush\showDetail etc
    */
   private boolean isStructureChanged(EGraph ngraph, EGraph graph) {
      String[] ndims = collectDims(ngraph);
      String[] dims = collectDims(graph);

      // The key point for interactions are the dims, which will be used
      // to generate filter, so if dims is changed, structure changed
      if(!Arrays.equals(ndims, dims)) {
         return true;
      }

      return false;
   }

   /**
    * Check if the coords of two EGraph is the same
    */
   private boolean isCoordChanged(EGraph ngraph, EGraph graph) {
      Coordinate coord = graph.getCoordinate();
      Coordinate ncoord = ngraph.getCoordinate();

      if(coord == ncoord) {
         return false;
      }
      else if(coord == null || ncoord == null) {
         return true;
      }

      return !ncoord.equalsContent(coord);
   }

   /**
    * Collect the dims used in a EGraph
    */
   private String[] collectDims(EGraph graph) {
      Vector<String> vec = new Vector<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         for(int j = 0; j < elem.getDimCount(); j++) {
            String dim = elem.getDim(j);

            if(dim != null && !vec.contains(dim)) {
               vec.add(dim);
            }
         }
      }

      VisualFrame[] frames = graph.getVisualFrames();

      for(int i = 0; i < frames.length; i++) {
         VisualFrame frame = frames[i];

         if(frame != null && frame instanceof CategoricalFrame) {
            String field = frame.getField();

            if(field != null && !vec.contains(field)) {
               vec.add(field);
            }
         }
      }

      String[] dims = new String[0];
      dims = vec.toArray(dims);
      Arrays.sort(dims);

      return dims;
   }

   /**
    * Get data set.
    */
   public DataSet getData() {
      return data;
   }

   /**
    * Get the image for plot.
    */
   public BufferedImage getPlotImage(int row, int col) {
      final VGraph vgraph = getExpandedVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, getRealSizeVGraph(), cinfo);
      // Radar charts render PolarAxis (spokes/rings) inside the plot tile, so paintAxes must
      // be true for them. All other types suppress axes to prevent label bleed into plot tiles.
      return getFlipYSubimage(vgraph, gbounds.getPlotBounds(), row, col, true,
         getPlotContext(vgraph));
   }

   /**
    * Get the (map) plot background image.
    */
   public BufferedImage getPlotBackgroundImage() {
      try {
         return (BufferedImage) getExpandedVGraph().getOrCreatePlotBackground();
      }
      catch(IOException e) {
         LOG.warn("Failed to load plot background image", e);
         return null;
      }
   }

   /**
    * Get the image for top x axis.
    */
   public BufferedImage getTopXImage(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds egbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D ebounds  = egbounds.getAxisBounds(Coordinate.TOP_AXIS);

      if(ebounds == null || ebounds.getWidth() < 0 || ebounds.getHeight() < 0) {
         return null;
      }

      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      Rectangle2D bounds  = gbounds.getAxisBounds(Coordinate.TOP_AXIS);

      // @by arrowz to fix bug1224820846406. If top x axis's expanded height is
      // larger than real height, axis will be out of chart, so real height is
      // used.
      if(bounds != null && ebounds.getHeight() > bounds.getHeight()) {
         ebounds = new Rectangle2D.Double(ebounds.getX(), ebounds.getY(),
            ebounds.getWidth(), bounds.getHeight());
      }

      return getFlipYSubimage(evgraph, ebounds, row, col, true, getEVGraphContext(true));
   }

   /**
    * Get the image for bottom x axis. Like getBottomXGraphic, the first tile row of a modern
    * chart includes the row above the axis bounds, where the axis line is painted.
    */
   public BufferedImage getBottomXImage(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      GraphBounds egbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D ebounds = egbounds.getAxisBounds(Coordinate.BOTTOM_AXIS);

      if(ebounds == null || ebounds.getWidth() < 0 || ebounds.getHeight() < 0) {
         return null;
      }

      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      Rectangle2D bounds = gbounds.getAxisBounds(Coordinate.BOTTOM_AXIS);

      if(bounds != null && ebounds.getHeight() > bounds.getHeight()) {
         ebounds = new Rectangle2D.Double(ebounds.getX(), ebounds.getY(),
            ebounds.getWidth(), bounds.getHeight());
      }

      return getSubimage(evgraph, getFlipYBounds(evgraph, ebounds), row, col, true,
                         getEVGraphContext(true), getBottomXTopRows(row));
   }

   /**
    * Get the image for left y axis.
    */
   public BufferedImage getLeftYImage(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds egbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D ebounds = egbounds.getAxisBounds(Coordinate.LEFT_AXIS);

      if(ebounds == null || ebounds.getWidth() < 0 || ebounds.getHeight() < 0) {
         return null;
      }

      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      Rectangle2D bounds = gbounds.getAxisBounds(Coordinate.LEFT_AXIS);

      if(bounds != null && ebounds.getWidth() > bounds.getWidth()) {
         ebounds = new Rectangle2D.Double(ebounds.getX(), ebounds.getY(),
            bounds.getWidth(), ebounds.getHeight());
      }

      return getFlipYSubimage(evgraph, ebounds, row, col, true, getEVGraphContext(true));
   }

   /**
    * Get the image for right y axis.
    */
   public BufferedImage getRightYImage(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D bounds = gbounds.getAxisBounds(Coordinate.RIGHT_AXIS);

      if(bounds == null || bounds.getWidth() < 0 || bounds.getHeight() < 0) {
         return null;
      }

      return getFlipYSubimage(evgraph, bounds, row, col, true, getEVGraphContext(true));
   }

   /**
    * Get the image for x title.
    */
   public BufferedImage getXTitleImage(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubimage(vgraph, gbounds.getXTitleBounds(), row, col, false,
         getEVGraphContext(true));
   }

   /**
    * Get the image for x2 title.
    */
   public BufferedImage getX2TitleImage(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubimage(vgraph, gbounds.getX2TitleBounds(), row, col, false,
         getEVGraphContext(true));
   }

   /**
    * Get the image for y title.
    */
   public BufferedImage getYTitleImage(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubimage(vgraph, gbounds.getYTitleBounds(), row, col, false,
         getEVGraphContext(true));
   }

   /**
    * Get the image for 2nd y title.
    */
   public BufferedImage getY2TitleImage(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubimage(vgraph, gbounds.getY2TitleBounds(), row, col, false,
         getEVGraphContext(true));
   }

   /**
    * Get the image for facet corner.
    */
   public BufferedImage getFacetTLImage() {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      final GraphPaintContext ctx = paintBuilder()
         .paintLegends(false)
         .paintVOVisuals(evgraph == null)
         .build();
      return getFlipYSubimage(vgraph, gbounds.getFacetTLBounds(), 0, 0, false, ctx);
   }

   /**
    * Get the image for facet corner.
    */
   public BufferedImage getFacetTRImage() {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      final GraphPaintContext ctx = paintBuilder()
         .paintLegends(false)
         .paintVOVisuals(evgraph == null)
         .build();
      return getFlipYSubimage(vgraph, gbounds.getFacetTRBounds(), 0, 0, false, ctx);
   }

   /**
    * Get the image for facet corner.
    */
   public BufferedImage getFacetBLImage() {
      final VGraph vgraph = getRealSizeVGraph();

      // use evgraph to avoid the label being clipped at the bottom-left
      // corner when it's rotated 45 degrees
      final GraphBounds gbounds = new GraphBounds(evgraph, vgraph, cinfo);
      // @by stephenwebster, For Bug #1148
      // This is sort of a stop-gap solution.  There is logic above to
      // satisfy a requirement to not cut the first label when it is
      // rotated.  However, when scrolling it doesn't really work.
      // For now, when scrolling, ignore this requirement, cut the subbounds
      // based on the evgraph.
      return getFlipYSubimage(evgraph, gbounds.getFacetBLBounds(), 0, 0, false,
                              getEVGraphContext(true));
   }

   /**
    * Get the image for facet corner.
    */
   public BufferedImage getFacetBRImage() {
      final VGraph vgraph = getRealSizeVGraph();
      GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      // don't hide label, otherwise the right label at bottom x axis
      // may be clipped when there is a 2nd y axis on the right
      boolean noScroll = evgraph == null || vgraph.getBounds().equals(evgraph.getBounds());
      return getFlipYSubimage(evgraph, gbounds.getFacetBRBounds(), 0, 0, false,
                              getEVGraphContext(noScroll));
   }

   /**
    * Get the image for the specified legend.
    * @param idx legend index.
    */
   public BufferedImage getLegendTitleImage(int idx, int row, int col) {
      return getLegendImage(idx, true, row, col);
   }

   /**
    * Get the image for the specified legend.
    * @param idx legend index.
    */
   public BufferedImage getLegendContentImage(int idx, int row, int col) {
      return getLegendImage(idx, false, row, col);
   }

   /**
    * Get the image for the specified legend.
    * @param isTitle true if paint title.
    */
   private BufferedImage getLegendImage(int idx, boolean isTitle, int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      // use the real size legend to paint
      final Legend legend = vgraph.getLegendGroup() == null ?
         null : vgraph.getLegendGroup().getLegend(idx);

      if(legend == null) {
         return null;
      }

      Rectangle2D bounds = isTitle ? legend.getTitleBounds() :
                                     legend.getContentPreferredBounds();

      if(bounds == null) {
         return null;
      }

      Rectangle2D fbounds = getFlipYBounds(vgraph, bounds);
      int biw = (int) (fbounds.getX() + fbounds.getWidth());
      int bih = (int) (fbounds.getY() + fbounds.getHeight());

      if(biw <= 0 || bih <= 0) {
         return null;
      }

      BufferedImage bi = new BufferedImage(biw, bih,
                                           BufferedImage.TYPE_INT_ARGB);
      double height = vgraph.getSize().getHeight();
      Graphics2D g = (Graphics2D) bi.getGraphics();
      LegendSpec spec = legend.getVisualFrame().getLegendSpec();

      // background for legend is drawn in gui instead of in image. force it to
      // not draw in legend so semi-transparent colors aren't on top of each other
      legend.setPaintBackground(false);

      if(spec.getBackground() != null) {
         g.setColor(spec.getBackground());
      }
      else {
         g.setColor(new Color(255, 255, 255, 0));
      }

      g.fill(new Rectangle2D.Double(0, 0, biw, bih));

      g.translate(0, height);
      g.transform(GDefaults.FLIPY);

      if(isTitle) {
         legend.paintTitle(g);
      }
      else {
         legend.paintContent(g);
      }

      g.dispose();
      legend.setPaintBackground(true);

      return getSubimage(bi, vgraph, fbounds, row, col);
   }

   /**
    * Get filp y sub image of a BufferedImage.
    * @param bounds the sub image bounds.
    */
   private BufferedImage getFlipYSubimage(VGraph graph, Rectangle2D bounds,
                                          int row, int col, boolean restrict, GraphPaintContext ctx)
   {
      return getSubimage(graph, getFlipYBounds(graph, bounds), row, col, restrict, ctx);
   }

   /**
    * Get sub image of a graph.
    * @param bounds the sub image bounds.
    */
   private BufferedImage getSubimage(VGraph graph, Rectangle2D bounds,
                                     int row, int col, boolean restrict, GraphPaintContext ctx)
   {
      return getSubimage(graph, bounds, row, col, restrict, ctx, 0);
   }

   /**
    * Get sub image of a graph.
    * @param bounds the sub image bounds.
    * @param topRows the rows to paint above the sub image bounds.
    */
   private BufferedImage getSubimage(VGraph graph, Rectangle2D bounds, int row, int col,
                                     boolean restrict, GraphPaintContext ctx, int topRows)
   {
      Rectangle subox = getSubBounds(graph, bounds, row, col, restrict);

      if(subox == null) {
         return null;
      }

      subox = addTopRows(subox, topRows);
      int w = (int) subox.getWidth();
      int h = (int) subox.getHeight();
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = (Graphics2D) img.getGraphics();

      g.clipRect(0, 0, w + 1, h + 1);
      g.translate(-subox.getX(), -subox.getY());
      graph.paintGraph(g, ctx);
      g.dispose();

      return img;
   }

   /**
    * Get sub image of a BufferedImage.
    * @param bi the source buffered image.
    * @param bounds the sub image bounds.
    */
   private BufferedImage getSubimage(BufferedImage bi, VGraph graph,
                                     Rectangle2D bounds, int row, int col)
   {
      Rectangle box = getSubBounds(graph, bounds, row, col, false);

      if(box == null) {
         return null;
      }

      return bi.getSubimage(box.x, box.y, box.width, box.height);
   }

   /**
    * Get image.
    */
   public synchronized void paintChart(Graphics2D g, boolean matchLayout) {
      VGraph graph = matchLayout ? vgraph : getExpandedVGraph();
      paint(g, graph, matchLayout, null);
   }

   /**
    * Get the image for plot.
    */
   public Graphics2D getPlotGraphic(int row, int col) {
      return getPlotGraphic(row, col, true);
   }

   /**
    * Get the image for plot.
    * @param animate when false, no entrance-animation is applied to the SVG. Hover-dim CSS is
    * still injected so hover highlighting works. Used to suppress animation in design-time
    * surfaces (composer canvas, binding editor, wizard editing).
    */
   public Graphics2D getPlotGraphic(int row, int col, boolean animate) {
      final VGraph vgraph = getExpandedVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, getRealSizeVGraph(), cinfo);
      // Radar charts render PolarAxis (spokes/rings) inside the plot tile, so paintAxes must
      // be true for them. All other types suppress axes to prevent label bleed into plot tiles.
      // applyHint: only the plot tile carries the animation/hover hint; title and axis tiles
      // have no hover annotations and must not receive it. Only a chart delivered as inline SVG
      // gets it: a classic chart shows the plot in an <img>, where the injected hover CSS has no
      // effect and the entrance animation and area ghost fills would change its rendering.
      return getFlipYSubGraphic(vgraph, gbounds.getPlotBounds(), row, col, true, getPlotContext(vgraph), animate, isInlineSvg());
   }

   /**
    * Whether this chart's plot tile is delivered as inline SVG. Resolved with the same rule as
    * the ChartModel flag the client reads, so the markup the server injects is exactly the markup
    * the client puts in the page. A pair no viewsheet chart owns reads as classic.
    */
   private boolean isInlineSvg() {
      return VSChartInteractionDefaults.isInlineSvg(
         assemblyInfo == null ? VizContext.LEGACY : VizContext.of(assemblyInfo));
   }

   /**
    * Get the image for top x axis.
    */
   public Graphics2D getTopXGraphic(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds egbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D ebounds  = egbounds.getAxisBounds(Coordinate.TOP_AXIS);

      if(ebounds == null || ebounds.getWidth() < 0 || ebounds.getHeight() < 0) {
         return null;
      }

      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      Rectangle2D bounds  = gbounds.getAxisBounds(Coordinate.TOP_AXIS);

      // @by arrowz to fix bug1224820846406. If top x axis's expanded height is
      // larger than real height, axis will be out of chart, so real height is
      // used.
      if(bounds != null && ebounds.getHeight() > bounds.getHeight()) {
         ebounds = new Rectangle2D.Double(ebounds.getX(), ebounds.getY(),
                                          ebounds.getWidth(), bounds.getHeight());
      }

      // single pixel line may be missing in browser for unknow reasion, just use image
      if(ebounds.getHeight() < 3) {
         return null;
      }

      return getFlipYSubGraphic(evgraph, ebounds, row, col, true, getEVGraphContext(true));
   }

   /**
    * Get the image for bottom x axis.
    */
   public Graphics2D getBottomXGraphic(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds egbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D ebounds = egbounds.getAxisBounds(Coordinate.BOTTOM_AXIS);

      if(ebounds == null || ebounds.getWidth() < 0 || ebounds.getHeight() < 0) {
         return null;
      }

      final GraphBounds gbounds = new GraphBounds(vgraph, getRealSizeVGraph(), cinfo);
      Rectangle2D bounds = gbounds.getAxisBounds(Coordinate.BOTTOM_AXIS);

      if(bounds != null && ebounds.getHeight() > bounds.getHeight()) {
         ebounds = new Rectangle2D.Double(ebounds.getX(), ebounds.getY(),
                                          ebounds.getWidth(), bounds.getHeight());
      }

      // single pixel line may be missing in browser for unknown reason, just use image
      if(ebounds.getHeight() < 3) {
         return null;
      }

      return getBottomXSubGraphic(evgraph, ebounds, row, col, getEVGraphContext(true));
   }

   /**
    * Get the image for left y axis.
    */
   public Graphics2D getLeftYGraphic(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds egbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D ebounds = egbounds.getAxisBounds(Coordinate.LEFT_AXIS);

      if(ebounds == null || ebounds.getWidth() < 0 || ebounds.getHeight() < 0) {
         return null;
      }

      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      Rectangle2D bounds = gbounds.getAxisBounds(Coordinate.LEFT_AXIS);

      if(bounds != null && ebounds.getWidth() > bounds.getWidth()) {
         ebounds = new Rectangle2D.Double(ebounds.getX(), ebounds.getY(),
                                          bounds.getWidth(), ebounds.getHeight());
      }

      return getFlipYSubGraphic(evgraph, ebounds, row, col, true, getEVGraphContext(true));
   }

   /**
    * Get the image for right y axis.
    */
   public Graphics2D getRightYGraphic(int row, int col) {
      final VGraph evgraph = getExpandedVGraph();
      final VGraph vgraph = getRealSizeVGraph();
      GraphBounds gbounds = new GraphBounds(evgraph, vgraph, cinfo);
      Rectangle2D bounds = gbounds.getAxisBounds(Coordinate.RIGHT_AXIS);

      if(bounds == null || bounds.getWidth() < 0 || bounds.getHeight() < 0) {
         return null;
      }

      return getFlipYSubGraphic(evgraph, bounds, row, col, true, getEVGraphContext(true));
   }

   /**
    * Get the image for x title.
    */
   public Graphics2D getXTitleGraphic(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubGraphic(vgraph, gbounds.getXTitleBounds(), row, col, false,
         getVGraphContext());
   }

   /**
    * Get the image for x2 title.
    */
   public Graphics2D getX2TitleGraphic(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      Rectangle2D bounds = gbounds.getX2TitleBounds();

      // see comments in x2 axis
      if(bounds.getHeight() < 3) {
         return null;
      }

      return getFlipYSubGraphic(vgraph, bounds, row, col, false, getVGraphContext());
   }

   /**
    * Get the image for y title.
    */
   public Graphics2D getYTitleGraphic(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubGraphic(vgraph, gbounds.getYTitleBounds(), row, col, false,
         getVGraphContext());
   }

   /**
    * Get the image for 2nd y title.
    */
   public Graphics2D getY2TitleGraphic(int row, int col) {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      return getFlipYSubGraphic(vgraph, gbounds.getY2TitleBounds(), row, col, false,
         getVGraphContext());
   }

   /**
    * Get the image for facet corner.
    */
   public Graphics2D getFacetTLGraphic() {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      final GraphPaintContext ctx = paintBuilder()
         .paintLegends(false)
         .paintVOVisuals(evgraph == null)
         .build();
      final Rectangle2D facetTLBounds = gbounds.getFacetTLBounds();
      return getFlipYSubGraphic(vgraph, facetTLBounds, 0, 0, false, ctx);
   }

   /**
    * Get the image for facet corner.
    */
   public Graphics2D getFacetTRGraphic() {
      final VGraph vgraph = getRealSizeVGraph();

      GraphBounds gbounds = new GraphBounds(vgraph, vgraph, cinfo);
      final GraphPaintContext ctx = paintBuilder()
         .paintLegends(false)
         .paintVOVisuals(evgraph == null)
         .build();
      return getFlipYSubGraphic(vgraph, gbounds.getFacetTRBounds(), 0, 0, false, ctx);
   }

   /**
    * Get the image for facet corner.
    */
   public Graphics2D getFacetBLGraphic() {
      final VGraph vgraph = getRealSizeVGraph();

      // use evgraph to avoid the label being clipped at the bottom-left
      // corner when it's rotated 45 degrees
      final GraphBounds gbounds = new GraphBounds(evgraph, vgraph, cinfo);
      // @by stephenwebster, For Bug #1148
      // This is sort of a stop-gap solution.  There is logic above to
      // satisfy a requirement to not cut the first label when it is
      // rotated.  However, when scrolling it doesn't really work.
      // For now, when scrolling, ignore this requirement, cut the subbounds
      // based on the evgraph.
      return getFlipYSubGraphic(evgraph, gbounds.getFacetBLBounds(), 0, 0, false,
                                getEVGraphContext(true));
   }

   /**
    * Get the image for facet corner.
    */
   public Graphics2D getFacetBRGraphic() {
      final VGraph vgraph = getRealSizeVGraph();
      final GraphBounds gbounds = new GraphBounds(evgraph, vgraph, cinfo);
      // don't hide label, otherwise the right label at bottom x axis
      // may be clipped when there is a 2nd y axis on the right.
      // changed to use evgraph instead of vgraph to make sure the rightmost label
      // is not clipped. (52070)
      // if scroll, don't display partial label on the right edge or it will be
      // 'detached' from the axis when scrolled. (52868)
      boolean noScroll = evgraph == null || vgraph.getBounds().equals(evgraph.getBounds());
      return getFlipYSubGraphic(evgraph, gbounds.getFacetBRBounds(), 0, 0, false,
                                getEVGraphContext(noScroll));
   }

   /**
    * Get the image for the specified legend.
    * @param idx legend index.
    */
   public Graphics2D getLegendTitleGraphic(int idx, int row, int col) {
      return getLegendGraphic(idx, true, row, col, 0);
   }

   /**
    * Get the image for the specified legend.
    * @param idx legend index.
    */
   public Graphics2D getLegendContentGraphic(int idx, int row, int col, double height) {
      return getLegendGraphic(idx, false, row, col, height);
   }

   /**
    * Get the image for the specified legend.
    * @param isTitle true if paint title.
    */
   private Graphics2D getLegendGraphic(int idx, boolean isTitle, int row, int col, double tileHeight) {
      final VGraph vgraph = this.vgraph;
      // use the real size legend to paint
      final Legend legend = vgraph.getLegendGroup() == null ?
         null : vgraph.getLegendGroup().getLegend(idx);

      if(legend == null) {
         return null;
      }

      Rectangle2D bounds = isTitle ? legend.getTitleBounds() :
         legend.getContentPreferredBounds();

      if(bounds == null) {
         return null;
      }

      Rectangle2D fbounds = getFlipYBounds(vgraph, bounds);
      int biw = (int) (fbounds.getX() + fbounds.getWidth());
      int bih = (int) (fbounds.getY() + fbounds.getHeight());

      if(biw <= 0 || bih <= 0) {
         return null;
      }

      double height = vgraph.getSize().getHeight();
      final Graphics2D g = SVGSupport.getInstance().createSVGGraphics();
      LegendSpec spec = legend.getVisualFrame().getLegendSpec();

      double gheight = tileHeight > 0 ? Math.min(tileHeight, 1024) : bounds.getHeight();

      SVGSupport.getInstance().setCanvasSize(
         g, new Dimension((int) bounds.getWidth(), (int) gheight));
      // background for legend is drawn in gui instead of in image. force it to
      // not draw in legend so semi-transparent colors aren't on top of each other
      legend.setPaintBackground(false);

      if(spec.getBackground() != null) {
         g.setColor(spec.getBackground());
      }
      else {
         g.setColor(new Color(255, 255, 255, 0));
      }

      g.fill(new Rectangle2D.Double(0, 0, biw, bih));
      g.translate(0, height);

      // position the legend to the top-left corner of the graphic. with SVG clipping is rendered
      // on the frontend so even though we clip at the correct position, the actual position of the
      // legend is 2x farther than it should be. Here we undo that positioning so the legend lines
      // up with the container
      g.translate(-bounds.getX(), -fbounds.getY());
      g.transform(GDefaults.FLIPY);

      final Rectangle box = getSubBounds(vgraph, fbounds, row, col, false);

      if(box != null) {
         g.translate(-(box.x - bounds.getX()), box.y - fbounds.getY());
      }

      if(isTitle) {
         legend.paintTitle(g);
      }
      else {
         legend.paintContent(g);
      }

      g.dispose();
      legend.setPaintBackground(true);
      return g;
   }

   /**
    * Get filp y sub image of a BufferedImage.
    * @param bounds the sub image bounds.
    */
   private Graphics2D getFlipYSubGraphic(VGraph graph, Rectangle2D bounds,
                                         int row, int col, boolean restrict, GraphPaintContext ctx)
   {
      // Title/axis/facet-corner tiles: no animation and no hover hint (applyHint=false).
      return getFlipYSubGraphic(graph, bounds, row, col, restrict, ctx, false, false);
   }

   private Graphics2D getFlipYSubGraphic(VGraph graph, Rectangle2D bounds,
                                         int row, int col, boolean restrict, GraphPaintContext ctx,
                                         boolean animate, boolean applyHint)
   {
      return getSubGraphic(graph, getFlipYBounds(graph, bounds), row, col, restrict, ctx, animate,
                           applyHint);
   }

   private Graphics2D getBottomXSubGraphic(VGraph graph, Rectangle2D bounds,
                                           int row, int col, GraphPaintContext ctx)
   {
      // Bottom-axis tile: no animation and no hover hint (applyHint=false).
      return getSubGraphic(graph, getFlipYBounds(graph, bounds), row, col, true, ctx, false,
         false, getBottomXTopRows(row));
   }

   /**
    * Get the rows a bottom x axis tile paints above its bounds. Unless the chart scrolls, the
    * axis line lies on the plot's last row, just above the axis bounds. A modern plot tile
    * paints no axes, so the first tile row of a modern chart takes that row too, and the client
    * places that tile one row higher, so it keeps the frame of every other tile. A classic plot
    * tile paints the line itself.
    */
   private int getBottomXTopRows(int row) {
      return modern && row == 0 ? 1 : 0;
   }

   /**
    * Get sub image of a graph.
    * @param bounds the sub image bounds.
    */
   private Graphics2D getSubGraphic(VGraph graph, Rectangle2D bounds,
                                    int row, int col, boolean restrict, GraphPaintContext ctx,
                                    boolean animate, boolean applyHint)
   {
      return getSubGraphic(graph, bounds, row, col, restrict, ctx, animate, applyHint, 0);
   }

   /**
    * Get sub image of a graph.
    * @param topRows the rows to paint above the sub image bounds.
    */
   private Graphics2D getSubGraphic(VGraph graph, Rectangle2D bounds,
                                    int row, int col, boolean restrict, GraphPaintContext ctx,
                                    boolean animate, boolean applyHint, int topRows)
   {
      Rectangle subox = getSubBounds(graph, bounds, row, col, restrict);

      if(subox == null || subox.isEmpty()) {
         return null;
      }

      subox = addTopRows(subox, topRows);

      // need to add 1 (0.5) to avoid clipping half of a line off in case the line is
      // at the edge of the image. for example, a vertical line would have a width of 1px.
      // if drawing at 0, half of the line will be clipped.
      int w = (int) subox.getWidth() + 1;
      int h = (int) subox.getHeight() + 1;
      SVGSupport svgSupport = SVGSupport.getInstance();
      final Graphics2D g = svgSupport.createSVGGraphics();
      svgSupport.setCanvasSize(g, new Dimension(w, h));
      g.clipRect(0, 0, w, h);
      // shift by GDefaults.SVG_TILE_TRANSLATE to avoid clipping half of line. see above.
      g.translate(-subox.getX() + GDefaults.SVG_TILE_TRANSLATE,
                  -subox.getY() + GDefaults.SVG_TILE_TRANSLATE);
      graph.paintGraph(g, ctx);

      // Only the plot tile (applyHint=true) carries the animation/hover hint; title, axis and
      // facet-corner tiles have no hover annotations and must not receive it.
      // applyAnimationHint inspects the painted VGraph to choose the right hint type,
      // so it must run after paintGraph. It is called before dispose() so the hint is
      // stored in the Graphics2D context before Batik finalises the SVG DOM.
      // With Batik's SVGGraphics2D, rendering hints are metadata on the graphics object
      // and survive dispose() — they remain readable when writeSVG is called by the caller.
      // The hint is applied even when animate=false so the hover-dim CSS is injected;
      // a false animate only appends the noanim flag, which suppresses the entrance animation.
      if(applyHint) {
         applyAnimationHint(g, graph, animate);
      }

      g.dispose();

      return g;
   }

   private void applyAnimationHint(Graphics2D g, VGraph graph, boolean animate) {
      SVGSupport svgSupport = SVGSupport.getInstance();

      if(!svgSupport.isSVGGraphics(g)) {
         return;
      }

      // Map charts (GeoCoord) do not support animation — the geographic lines and polygons
      // are not chart series in the usual sense and the line-draw animation produces
      // unwanted artefacts on map overlays.
      if(graph.getCoordinate() instanceof GeoCoord) {
         return;
      }

      // Compute the base hint for the chart type; the hint is set once at the end so the noanim
      // flag can be appended uniformly. A null hint means no animation/hover is applicable
      // (e.g. 3D bar) and nothing is set.
      String hint = null;

      // Pie/donut charts use BarVO on a PolarCoord; 3D pie uses Pie3DVO.
      // Check for pie first — polar BarVO must not receive bar grow/fade animation.
      // Radar is checked immediately after pie: both use PolarCoord, but radar wraps
      // ParallelCoord while pie wraps RectCoord, so the hasPieVO guard above is sufficient
      // to distinguish them. Radar must be checked before hasLineVO because radar LineVOs
      // would otherwise trigger the line animation.
      if(hasPieVO(graph)) {
         hint = SVGSupport.ANIMATION_PIE;
      }
      else if(hasRadarCoord(graph)) {
         hint = SVGSupport.ANIMATION_RADAR;
      }
      else if(hasSunburstVO(graph)) {
         hint = SVGSupport.ANIMATION_SUNBURST;
      }
      else if(hasIcicleVO(graph)) {
         hint = SVGSupport.ANIMATION_ICICLE;
      }
      // hasCirclePackingVO and hasTreemapVO both delegate to hasTreemapVOOfType with different
      // TreemapElement.Type values (CIRCLE vs TREEMAP), so they are mutually exclusive.
      else if(hasCirclePackingVO(graph)) {
         hint = SVGSupport.ANIMATION_CIRCLE_PACKING;
      }
      else if(hasTreemapVO(graph)) {
         hint = SVGSupport.ANIMATION_TREEMAP;
      }
      else if(hasMekkoVO(graph)) {
         hint = SVGSupport.ANIMATION_MEKKO;
      }
      else if(hasRelationVO(graph)) {
         hint = SVGSupport.ANIMATION_RELATION;
      }
      else if(hasBarVO(graph)) {
         // 3D bar is deprecated — skip animation and hover entirely.
         if(!has3DBarVO(graph)) {
            hint = SVGSupport.ANIMATION_GROW;
            if(hasStackedBarVO(graph)) hint += ":" + SVGSupport.ANIMATION_FLAG_STACKED;

            // Gantt bars are an IntervalElement; the milestone marker is a separate PointElement.
            // The bar branch is selected before hasPointVO, so flag gantt to fade the milestone
            // marker and its label after the bars. Keyed on the milestone element so the flag and
            // the label tagging in PointVO derive from the same signal.
            if(hasGanttMilestoneVO(graph)) {
               hint += ":" + SVGSupport.ANIMATION_FLAG_GANTT;
            }

            // Gantt link arrows fade in after the bars they join
            if(hasLinkVO(graph)) {
               hint += ":" + SVGSupport.ANIMATION_FLAG_LINKS;
            }
         }
      }
      else if(hasLineVO(graph)) {
         hint = SVGSupport.ANIMATION_LINE;
      }
      // Candle and box are checked before point: a candlestick/stock chart with a separate
      // point-marker overlay series contains both SchemaVO and PointVO.  Checking schema first
      // ensures the correct animation type is selected; point-only charts reach hasPointVO.
      else if(hasCandleSchemaVO(graph)) {
         hint = SVGSupport.ANIMATION_CANDLE;
      }
      else if(hasBoxSchemaVO(graph)) {
         hint = SVGSupport.ANIMATION_BOX;
      }
      else if(hasPointVO(graph)) {
         hint = SVGSupport.ANIMATION_POINT;
      }

      if(hint != null) {
         // Design-time surfaces (animate=false): append the noanim flag so the injector still
         // injects hover-dim CSS but skips the entrance animation.
         if(!animate) {
            hint += ":" + SVGSupport.ANIMATION_FLAG_NOANIM;
         }

         g.setRenderingHint(SVGSupport.ANIMATION_KEY, hint);
      }
   }

   private static boolean hasCirclePackingVO(VGraph graph) {
      return hasTreemapVOOfType(graph, TreemapElement.Type.CIRCLE);
   }

   private static boolean hasTreemapVO(VGraph graph) {
      return hasTreemapVOOfType(graph, TreemapElement.Type.TREEMAP);
   }

   private static boolean hasSunburstVO(VGraph graph) {
      return hasTreemapVOOfType(graph, TreemapElement.Type.SUNBURST);
   }

   private static boolean hasIcicleVO(VGraph graph) {
      return hasTreemapVOOfType(graph, TreemapElement.Type.ICICLE);
   }

   private static boolean hasTreemapVOOfType(VGraph graph, TreemapElement.Type type) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);

         if(v instanceof TreemapVO) {
            ElementGeometry geom = (ElementGeometry) ((TreemapVO) v).getGeometry();

            if(geom.getElement() instanceof TreemapElement te && te.getMapType() == type) {
               return true;
            }
         }

         if(v instanceof GraphVO && hasTreemapVOOfType(((GraphVO) v).getVGraph(), type)) {
            return true;
         }
      }

      return false;
   }

   private static boolean hasMekkoVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof MekkoVO) return true;
         if(v instanceof GraphVO && hasMekkoVO(((GraphVO) v).getVGraph())) return true;
      }

      return false;
   }

   private static boolean hasRelationVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof RelationVO) return true;
         if(v instanceof GraphVO && hasRelationVO(((GraphVO) v).getVGraph())) return true;
      }

      return false;
   }

   private static boolean hasPieVO(VGraph graph) {
      // Regular pie/donut: BarVO on a PolarCoord.
      if(graph.getCoordinate() instanceof PolarCoord && hasBarVO(graph)) {
         return true;
      }

      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);

         // 3D pie is deprecated — skip animation and hover entirely.
         if(v instanceof Pie3DVO) {
            continue;
         }

         // Facet charts: recurse into nested VGraphs.
         if(v instanceof GraphVO) {
            if(hasPieVO(((GraphVO) v).getVGraph())) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Returns {@code true} if the graph uses a radar (spider) coordinate system.
    * Radar charts use a {@link PolarCoord} wrapping a {@link ParallelCoord} or
    * {@link OneVarParallelCoord}, which distinguishes them from pie charts
    * (PolarCoord wrapping RectCoord).
    */
   private static boolean hasRadarCoord(VGraph graph) {
      Coordinate coord = graph.getCoordinate();

      if(coord instanceof PolarCoord) {
         Coordinate inner = ((PolarCoord) coord).getCoordinate();
         return inner instanceof ParallelCoord || inner instanceof OneVarParallelCoord;
      }

      // Facet radar: recurse into nested VGraphs.
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof GraphVO && hasRadarCoord(((GraphVO) v).getVGraph())) {
            return true;
         }
      }

      return false;
   }

   private static boolean has3DBarVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof Bar3DVO) return true;
         if(v instanceof GraphVO && has3DBarVO(((GraphVO) v).getVGraph())) return true;
      }
      return false;
   }

   private static boolean hasStackedBarVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);

         if(v instanceof BarVO && !(v instanceof Bar3DVO)) {
            ElementGeometry geom = (ElementGeometry) ((BarVO) v).getGeometry();
            if(geom != null && geom.getElement().isStack()) return true;
         }

         if(v instanceof GraphVO && hasStackedBarVO(((GraphVO) v).getVGraph())) return true;
      }
      return false;
   }

   private static boolean hasLineVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);

         if(v instanceof LineVO || v instanceof AreaVO) {
            return true;
         }

         if(v instanceof GraphVO) {
            if(hasLineVO(((GraphVO) v).getVGraph())) {
               return true;
            }
         }
      }

      return false;
   }

   private static boolean hasPointVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof PointVO) return true;
         if(v instanceof GraphVO && hasPointVO(((GraphVO) v).getVGraph())) return true;
      }
      return false;
   }

   private static boolean hasGanttMilestoneVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);

         if(v instanceof PointVO pvo) {
            // PointGeometry extends ElementGeometry, so the cast is always safe.
            GraphElement elem = ((ElementGeometry) pvo.getGeometry()).getElement();

            if("true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE))) {
               return true;
            }
         }

         if(v instanceof GraphVO && hasGanttMilestoneVO(((GraphVO) v).getVGraph())) return true;
      }
      return false;
   }

   private static boolean hasLinkVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof LinkVO) return true;
         if(v instanceof GraphVO && hasLinkVO(((GraphVO) v).getVGraph())) return true;
      }
      return false;
   }

   private static boolean hasCandleSchemaVO(VGraph graph) {
      return hasSchemaVO(graph, false);
   }

   private static boolean hasBoxSchemaVO(VGraph graph) {
      return hasSchemaVO(graph, true);
   }

   private static boolean hasSchemaVO(VGraph graph, boolean boxPlot) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);
         if(v instanceof SchemaVO && ((SchemaVO) v).isBoxPlot() == boxPlot) return true;
         if(v instanceof GraphVO && hasSchemaVO(((GraphVO) v).getVGraph(), boxPlot)) return true;
      }
      return false;
   }

   private static boolean hasBarVO(VGraph graph) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable v = graph.getVisual(i);

         if(v instanceof BarVO) {
            return true;
         }

         // Facet charts: top-level visuals are GraphVO containers wrapping nested VGraphs.
         if(v instanceof GraphVO) {
            if(hasBarVO(((GraphVO) v).getVGraph())) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Get the bounds of the sub-image.
    */
   private Rectangle getSubBounds(VGraph graph, Rectangle2D bounds,
                                  int row, int col, boolean restrict)
   {
      int x = (int) (bounds.getX() + col * ChartArea.MAX_IMAGE_SIZE);
      int y = (int) (bounds.getY() + row * ChartArea.MAX_IMAGE_SIZE);
      int width = (int) calculateSize(bounds.getWidth(), col);
      int height = (int) calculateSize(bounds.getHeight(), row);

      // fix error here
      if(restrict) {
         int iwidth = (graph == getExpandedVGraph()) ? ewidth : width;
         int iheight = (graph == getExpandedVGraph()) ? eheight : height;

         x = Math.min(x, iwidth - 1);
         x = Math.max(0, x);
         y = Math.min(y, iheight - 1);
         y = Math.max(0, y);
         width = width + x > iwidth ? iwidth - x : width;
         height = height + y > iheight ? iheight - y : height;
      }

      if(width <= 0 || height <= 0 || x < 0 || y < 0) {
         return null;
      }

      return new Rectangle(x, y, width, height);
   }

   /**
    * Grow sub-image bounds upward by the given rows, keeping the graph-to-tile mapping.
    */
   private static Rectangle addTopRows(Rectangle subox, int topRows) {
      return topRows == 0 ? subox : new Rectangle(subox.x, subox.y - topRows, subox.width,
                                                  subox.height + topRows);
   }

   /**
    * Caculate the real index image width or height.
    */
   private double calculateSize(double size, int index) {
      int mindex = (int) Math.ceil(size / ChartArea.MAX_IMAGE_SIZE);

      if(index < mindex - 1) {
         return ChartArea.MAX_IMAGE_SIZE;
      }
      else {
         return size - index * ChartArea.MAX_IMAGE_SIZE;
      }
   }

   /**
    * Get filp y bounds.
    * @param bounds the sub image bounds.
    */
   private Rectangle2D getFlipYBounds(VGraph graph, Rectangle2D bounds) {
      if(graph == null) {
         return new Rectangle2D.Double(0, 0, 0, 0);
      }

      double height = graph.getSize().getHeight();
      Point2D posi = graph.getPosition();
      double w = Math.ceil(bounds.getWidth());
      double h = Math.ceil(bounds.getHeight());
      double x = bounds.getX() + posi.getX();
      double y = (int) (posi.getY() + height - (bounds.getY() + h));

      return new Rectangle2D.Double(x, y, w, h);
   }

   /**
    * Get expanded visual graph.
    * @return expanded visual graph.
    */
   public VGraph getExpandedVGraph() {
      return evgraph == null ? getRealSizeVGraph() : evgraph;
   }

   private GraphPaintContext getEVGraphContext(boolean axes) {
      return getEVGraphContext(axes, false);
   }

   /**
    * A paint context builder with the paint rule of the chart's look.
    */
   private GraphPaintContextImpl.Builder paintBuilder() {
      return new GraphPaintContextImpl.Builder().classicPaint(!modern);
   }

   /**
    * The paint context of the plot tile. The modern look leaves the axes to the axis tiles
    * (a radar draws its own inside the plot, and so does a panel join); the classic look paints
    * them in the plot tile too.
    */
   private GraphPaintContext getPlotContext(VGraph vgraph) {
      return modern ? getEVGraphContext(hasRadarCoord(vgraph), true, getPanelJoinAxes(vgraph))
         : getEVGraphContext(true);
   }

   /**
    * The label-less bottom axes of the stacked panels above the lowest, where the panels meet.
    */
   private static Set<Axis> getPanelJoinAxes(VGraph vgraph) {
      Set<Axis> axes = Collections.newSetFromMap(new IdentityHashMap<>());
      addPanelJoinAxes(vgraph.getCoordinate(), axes);
      return axes;
   }

   private static void addPanelJoinAxes(Coordinate coord, Set<Axis> axes) {
      if(!(coord instanceof FacetCoord facet) || facet.getTileCoords() == null) {
         return;
      }

      for(TileCoord[] row : facet.getTileCoords()) {
         for(TileCoord tile : row) {
            // panels from the bottom up
            Coordinate[] panels = tile.getCoordinates();

            for(int i = 0; i < panels.length; i++) {
               if(panels[i] instanceof FacetCoord) {
                  addPanelJoinAxes(panels[i], axes);
               }
               else if(i > 0 && facet.isVertical() && panels[i] instanceof RectCoord rect) {
                  DefaultAxis axis = rect.getAxisAt(Coordinate.BOTTOM_AXIS);

                  if(axis != null && !axis.isLabelVisible()) {
                     axes.add(axis);
                  }
               }
            }
         }
      }
   }

   private GraphPaintContext getEVGraphContext(boolean axes, boolean paintVOVisuals) {
      return getEVGraphContext(axes, paintVOVisuals, Collections.emptySet());
   }

   private GraphPaintContext getEVGraphContext(boolean axes, boolean paintVOVisuals,
                                               Set<Axis> joinAxes)
   {
      if(!modern) {
         // classic: as before the modern tile guards, the tile shows what the whole graph has
         if(evgraph != null) {
            return paintBuilder()
               .paintLegends(false)
               .paintTitles(false)
               .paintAxes(axes)
               .build();
         }

         return getVGraphContext();
      }

      if(evgraph != null) {
         // paintBackground mirrors paintVOVisuals: plot tiles need both; axis tiles
         // need neither (suppressing the background prevents plot fill from bleeding
         // into the axis tile image).
         return paintBuilder()
            .paintLegends(false)
            .paintTitles(false)
            .paintAxes(axes)
            .paintJoinAxes(joinAxes)
            .paintVOVisuals(paintVOVisuals)
            .paintBackground(paintVOVisuals)
            .build();
      }
      else {
         // Non-scrollable chart: vgraph has everything. Suppress data visuals in axis
         // tiles to prevent boundary bleed, but keep paintBackground=true (default) so
         // facet chart header backgrounds and labels still render.
         return paintBuilder()
            .paintLegends(false)
            .paintAxes(axes)
            .paintJoinAxes(joinAxes)
            .paintVOVisuals(paintVOVisuals)
            .build();
      }
   }

   private GraphPaintContext getVGraphContext() {
      return paintBuilder()
         .paintLegends(false)
         .paintAxes(evgraph == null)
         .paintVOVisuals(evgraph == null)
         .build();
   }

   /**
    * Get real size visual graph.
    * @return real size visual graph.
    */
   public VGraph getRealSizeVGraph() {
      return vgraph;
   }

   /**
    * Get element graph.
    * @return element graph.
    */
   public EGraph getEGraph() {
      return egraph;
   }

   /**
    * Get image.
    */
   public synchronized BufferedImage getImage(boolean matchLayout, int dpi) {
      Rectangle2D bounds = matchLayout ? vgraph.getBounds()
         : getExpandedVGraph().getBounds();
      double w = bounds.getWidth();
      double h = bounds.getHeight();
      double scale = dpi / 72.0;
      BufferedImage img = new BufferedImage((int) (w * scale), (int) (h * scale),
                                            BufferedImage.TYPE_INT_ARGB);
      VGraph graph = matchLayout ? vgraph : getExpandedVGraph();
      Graphics2D g = (Graphics2D) img.getGraphics();

      g.scale(scale, scale);
      paint(g, graph, matchLayout, null);
      g.dispose();

      return img;
   }

   /**
    * Get a piece image of the chart.
    * @param match identify if is to match the layout.
    * @param start the start point of the piece image.
    * @param size the size of the piece image.
    * @return the piece image.
    */
   public synchronized BufferedImage getImage(
      boolean match, Point start, Dimension size, VSChart chart) {
      return getImage(match, start, size, chart, Double.NaN);
   }

   /**
    * Get a piece image of the chart whose graph stops at a line, as above an info footnote.
    * The chart's box is painted whole.
    * @param match identify if is to match the layout.
    * @param start the start point of the piece image.
    * @param size the size of the piece image.
    * @param graphBottom the y in the chart the graph stops at, or NaN for none.
    * @return the piece image.
    */
   public synchronized BufferedImage getImage(
      boolean match, Point start, Dimension size, VSChart chart, double graphBottom)
   {
      VGraph graph = match ? vgraph : getExpandedVGraph();
      Rectangle2D sbounds = new Rectangle2D.Double(start.x, start.y,
                                                   size.width, size.height);
      int w = (int) sbounds.getWidth();
      int h = (int) sbounds.getHeight();
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = (Graphics2D) img.getGraphics();

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getAssemblyInfo();
      int titleHeight = 0;

      // the title the export draws, which leaves out info symbols
      if(info.isTitleVisible()) {
         titleHeight = info.getExportTitleHeight();
      }

      g.clipRect(0, 0, w + 1, h + 1);
      g.translate(-sbounds.getX(), -sbounds.getY());

      // draw borders and background
      chart.paint(g);

      // translate by padding and title height
      Insets layoutPadding = info.getLayoutPadding();
      g.translate(layoutPadding.left, layoutPadding.top + titleHeight);
      // the line in the graph's space; only what lies below it is cut
      double far = 100000;
      Shape cut = Double.isNaN(graphBottom) ? null : new Rectangle2D.Double(
         -far, -far, 2 * far, far + graphBottom - layoutPadding.top - titleHeight);

      // draw the graph
      paint(g, graph, match, cut);
      g.dispose();

      return img;
   }

   /**
    * Paint the graph.
    * @param cut the area the graph stays in, or null for no limit.
    */
   private void paint(Graphics2D g, VGraph graph, boolean matchLayout, Shape cut) {
      final GraphPaintContextImpl.Builder builder = paintBuilder()
         .paintLegends(false);

      if(!matchLayout && evgraph == null && GraphUtil.isScrollable(vgraph, getChartInfo())) {
         builder.paintAxes(false).paintVOVisuals(false);
      }

      g.setClip(getContentClipBounds(graph));

      if(cut != null) {
         g.clip(cut);
      }

      graph.paintGraph(g, builder.build());
      g.setClip(cut);

      LegendGroup legends = graph.getLegendGroup();
      double height = graph.getSize().getHeight();

      g.translate(0, height);
      g.transform(GDefaults.FLIPY);

      for(int i = 0; legends != null && i < legends.getLegendCount(); i++) {
         legends.getLegend(i).paint(g);
      }

      g.dispose();
   }

   /**
    * Get content clip bounds.
    */
   private Rectangle2D getContentClipBounds(VGraph graph) {
      int legendLayout = graph.getEGraph().getLegendLayout();
      Rectangle2D cbounds = graph.getContentBounds();
      double x = cbounds.getX();
      double y = cbounds.getY();
      double w = cbounds.getWidth();
      double h = cbounds.getHeight();

      if(legendLayout == GraphConstants.TOP) {
         // the graph.getBounds().getHeight() need minus 1,
         // because the height minus 1 when VGraph layout
         y = graph.getBounds().getHeight() - 1 - h;
      }
      else if(legendLayout == GraphConstants.BOTTOM) {
         y = 0;
      }

      return new Rectangle2D.Double(x, y, w + 1, h + 1);
   }

   /**
    * Check if the chart is produced with a fake value (no measure binding)
    * where only a single point/text is displayed per row. Don't treat as single point
    * if size frame is assigned a measure or dimension since the size of the point
    * will vary like regular point charts.
    */
   private boolean isSinglePoint(EGraph egraph) {
      for(int i = 0; i < egraph.getElementCount(); i++) {
         GraphElement elem = egraph.getElement(i);

         // assume word cloud has multiple labels
         if(elem instanceof PointElement && ((PointElement) elem).isWordCloud()) {
            continue;
         }

         if("true".equals(egraph.getElement(i).getHint("_fake_")) &&
            elem.getSizeFrame() instanceof StaticSizeFrame)
         {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if the chart is of the modern look.
    */
   public boolean isModern() {
      return modern;
   }

   /**
    * Check if the chart is changed by script (element, data, etc).
    */
   public boolean isChangedByScript() {
      // fix customer bug1365805534414
      // read without a call-site default so the graph.script.action.support line in
      // defaults.properties is the single source of the shipped default. DefaultProperties
      // .getProperty(key, def) returns the caller's default without consulting the defaults
      // layer, so passing one here would make that declaration unreachable at runtime.
      return isStructureChanged &&
         !"true".equals(SreeEnv.getProperty("graph.script.action.support"));
   }

   /**
    * Check if the chart is changed by script.
    */
   public boolean isChangedByScript0() {
      return cscript;
   }

   /**
    * Check if this is the same descriptor used for this VGraphPair.
    */
   public boolean isSameDescriptor(ChartDescriptor desc) {
      return desc.equalsContent(odesc);
   }

   public GraphCreator getGraphCreator() {
      return creator;
   }

   private static class Creator extends GraphCreator {
      public Creator(ChartVSAssemblyInfo ainfo, ViewsheetSandbox vbox, DataSet data,
                     DataSet adata, DataSet vdata, VariableTable vars, Dimension size)
      {
         this.ainfo = ainfo;
         this.vbox = vbox;
         this.data = data;
         this.adata = adata;
         this.vdata = vdata;
         this.vars = vars;
         this.size = size;
         oinfo = ainfo.getVSChartInfo().clone();
      }

      @Override
      public EGraph createGraph() {
         EGraph graph = null;

         if(data == null) {
            graphdata = new DefaultDataSet(new Object[][] {
                        {"Dim", "M"}, {"D", 0}});
            graph = new EGraph();
         }
         else {
            addScriptables();

            // @by ChrisSpagnoli bug1422843580389 2015-2-3
            // @by ChrisSpagnoli bug1422602265526 2015-2-5
            if(data instanceof AbstractDataSet && ainfo != null) {
               VSChartInfo cinfo = ainfo.getVSChartInfo();

               if(cinfo != null) {
                  if(cinfo.canProjectForward(DateComparisonUtil.isDateComparisonApplicable(ainfo))) {
                     ChartDescriptor desc = ainfo.getRTChartDescriptor() == null ?
                        ainfo.getChartDescriptor() : ainfo.getRTChartDescriptor();

                     if(desc != null) {
                        PlotDescriptor plotdesc = desc.getPlotDescriptor();

                        if(plotdesc != null && plotdesc.getTrendline() != 0) {
                           ChartRef primaryDim = cinfo.getPrimaryDimension(true);
                           ((AbstractDataSet) data).setRowsProjectedForward(
                              plotdesc.getProjectTrendLineForward());
                           ((AbstractDataSet) data).setProjectColumn(
                              primaryDim != null ? primaryDim.getFullName() : null);
                        }
                        else {
                           ((AbstractDataSet) data).setRowsProjectedForward(0);
                        }
                     }
                  }
                  // @by ChrisSpagnoli bug1427783978948 2015-4-1
                  else {
                     ((AbstractDataSet) data).setRowsProjectedForward(0);
                  }
               }
            }

            Assembly boundTable = vbox.getViewsheet()
                    .getBaseWorksheet().getAssembly(ainfo.getTableName() + "_O");
            int sourceType = XSourceInfo.NONE;

            if(boundTable instanceof BoundTableAssembly) {
               sourceType = ((BoundTableAssembly) boundTable).getSourceInfo().getType();
            }

            GraphGenerator gen = GraphGenerator.getGenerator(ainfo, adata, data, vars, vdata,
                                                             sourceType, size);

            graph = gen.createEGraph();
            graphdata = gen.getData();
            funnelStage = gen.getFunnelStage();
            ganttLevel = gen.getGanttLevel();
         }

         // if the EGraph is generated, we take a snapshot of the ChartInfo
         // so if the info is modified by script after graph is created, we
         // will re-generate the graph later
         if(!isScriptExecuted()) {
            oinfo = (VSChartInfo) ainfo.getVSChartInfo().clone();
         }

         legendSize = graph.getLegendPreferredSize();
         return graph;
      }

      @Override
      public DataSet getGraphDataSet() {
         if(graphdata == null) {
            getGraph();
         }

         return (graphdata != null) ? graphdata : data;
      }

      /**
       * Get the chart info used at the time of creating the EGraph.
       */
      public VSChartInfo getChartInfo() {
         return oinfo;
      }

      public DataSet getData() {
         return data;
      }

      public double getLegendSize() {
         return legendSize;
      }

      /**
       * The stage the generated graph's funnel orders its colours by, or null.
       */
      public XDimensionRef getFunnelStage() {
         return funnelStage;
      }

      /**
       * The deepest Y level of a Gantt whose axis has level controls, -1 if it has none.
       */
      int getGanttLevel() {
         return ganttLevel;
      }

      private void addScriptables() {
         if(vbox == null || vars == null || ainfo == null) {
            return;
         }

         vars.put("querySandbox", vbox.getConditionAssetQuerySandbox(
                     ainfo.getViewsheet()));
      }

      private ViewsheetSandbox vbox;
      private ChartVSAssemblyInfo ainfo;
      private VSChartInfo oinfo;
      private DataSet graphdata;
      private DataSet data;
      private DataSet adata;
      private DataSet vdata;
      private VariableTable vars;
      private double legendSize;
      private Dimension size;
      private XDimensionRef funnelStage;
      private int ganttLevel = -1;
   }

   public ChartInfo getChartInfo() {
      return cinfo;
   }

   /**
    * Get the deepest Y level of a Gantt whose axis has the level controls: modern, not brushed,
    * and able to collapse. -1 for any other chart.
    */
   public int getGanttLevel() {
      return ganttLevel;
   }

   private int leftPadding = 0;
   private int rightPadding = 0;
   private int topPadding = 0;
   private int bottomPadding = 0;
   private EGraph egraph; // element graph
   private VGraph vgraph; // real size vgraph
   private VGraph evgraph; // expanded size vgraph
   private int width, ewidth, height, eheight; // vgraph/evgraph sizes
   private Dimension size; // content size
   private DataSet data; // data set
   private boolean cancelled = false;
   // Bug #78033: true if any box.getData(...) call this pair's initGraph0() made was flagged by
   // ViewsheetSandbox as possibly cut short by a cancel of the chart assembly's own QueryManager
   // (its own retry included). A pair built from such data still reaches initGraph()'s finally
   // and is marked completed, so getVGraphPair() needs this flag to know not to reuse it as-is.
   private boolean dataCut = false;
   private final AtomicBoolean completed = new AtomicBoolean(false);
   // identifies this pair, see getVersion()
   private final long version = VERSIONS.incrementAndGet();
   private final Object tipLock = new Object();
   // see getTipIndex()
   private SoftReference<PlotArea.TipIndex> tipIndex;
   private static final AtomicLong VERSIONS = new AtomicLong();
   // set before completed, so a thread that sees completed also sees the failure
   private volatile Throwable failure;
   // see getDataFailure()
   private volatile Exception normalFailure;
   private volatile Exception zoomFailure;
   private volatile DataTime dataTime;
   private boolean cscript = false;
   // set when a legend count changed the saved layout, so initGraph draws once more
   private boolean legendRecount = false;
   // the chart is marked modern; the classic look paints its tiles exactly as before (Bug #82505)
   private volatile boolean modern = false;
   // the deepest Y level of a Gantt with level controls on its axis, -1 if none
   private volatile int ganttLevel = -1;
   private boolean isStructureChanged = false;
   private ViewsheetSandbox vbox;
   private String vsrc;
   // the owning chart's info, read at plot-request time to decide whether the plot tile is
   // delivered as inline SVG; null for a pair no viewsheet chart owns
   private ChartVSAssemblyInfo assemblyInfo;
   private ChartDescriptor odesc; // descriptor used for initGraph
   private Color brushHLColor = BrushingColor.getHighlightColor();
   private ChartInfo cinfo;
   private Plotter plotter1, plotter2;
   private GraphCreator creator;

   private static final Logger LOG = LoggerFactory.getLogger(VGraphPair.class);
}
