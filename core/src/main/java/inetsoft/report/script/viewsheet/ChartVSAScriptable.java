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
package inetsoft.report.script.viewsheet;

import inetsoft.graph.EGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.execution.BoundTableNotFoundException;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.*;
import inetsoft.report.lens.DataSetTable;
import inetsoft.report.script.*;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonExpressions;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.log.LogManager;
import inetsoft.util.script.*;
import inetsoft.util.script.graal.ScriptCallGuard;
import inetsoft.util.script.graal.ScriptFunction;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * The chart assembly scriptable in viewsheet scope.
 *
 * @version 10.3
 * @author InetSoft Technology Corp
 */
public class ChartVSAScriptable extends VSAScriptable
   implements CommonChartScriptable, ScriptCallGuard
{
   /**
    * Create a chart viewsheet assembly scriptable.
    */
   public ChartVSAScriptable(ViewsheetSandbox box) {
      super(box);
      addFunctions();
      data = new TableArray2();

      // default creator to avoid np exception if a chart is not visible
      // but script is executed
      creator = new GraphCreator() {
         public EGraph createGraph() {
            return new EGraph();
         }

         public DataSet getGraphDataSet() {
            return null;
         }
      };
   }

   /**
    * Get the name of the set of objects implemented by this Java class.
    */
   @Override
   public String getClassName() {
      return "ChartVSA";
   }

   /**
    * Set the creator for EGraph.
    */
   public void setGraphCreator(GraphCreator creator) {
      creatorReady = true;
      this.creator = creator;
   }

   /**
    * Add user defined functions to the scope.
    */
   private void addFunctions() {
      try {
         addFunctionProperty(getClass(), "setHyperlink", int.class, Object.class);
         addFunctionProperty(getClass(), "titleRun", Object.class);
         // objects, so a missing or bad position isn't turned into 0
         addFunctionProperty(getClass(), "titleCell", Object.class, Object.class);
      }
      catch(Exception ex) {
         LOG.warn("Failed to register chart assembly functions", ex);
      }
   }

   private EGraph getGraph() {
      try {
         return creator.getGraph();
      }
      catch(ColumnNotFoundException | ScriptException messageException) {
         LOG.warn("Failed to create graph: {}", messageException.getMessage());
         Tool.addUserMessage(messageException.getMessage());
         return null;
      }
      catch(Exception ex) {
         // fix Bug #22878, make sure the chart properties dialog can be opened
         // even the graph cannot be generate rightly becauseof the wrong script,
         // to let the user the modify the wrong script.
         LOG.warn("Failed to create graph.", ex);
         Tool.addUserWarning(ex.getMessage());
         return null;
      }
   }

   /**
    * Get a named property from the object.
    */
   @Override
   public Object getMember(String name) {
      if(!(getVSAssemblyInfo() instanceof ChartVSAssemblyInfo)) {
         return null;
      }

      if(creator != null) {
         if(name.equals("graph")) {
            return getGraph();
         }
         else if(name.equals("dataset")) {
            if(creator.getDataSet() == null) {
               creator.setDataSet(getDataSet());
            }

            return creator.getDataSet();
         }
      }

      VSChartInfo vinfo = getChartInfo();

      if(vinfo != null) {
         return getPropertyValue(name, vinfo);
      }

      return super.getMember(name);
   }

   /**
    * Sets a named property in this object.
    */
   @Override
   public void putMember(String name, Object value) {
      if(DateComparisonExpressions.NAME.equals(name)) {
         // noted as a write that sets nothing, and dropped
         super.putMember(name, value);
         getVarMap().remove(name);
         return;
      }

      guardInfoWrite(() -> {
         putMember0(name, value);
         return null;
      });
   }

   /**
    * Run a script function call of this chart, or of its bindingInfo, so that an in-place
    * edit of the chart's binding invalidates the sandbox's cached results. A getter, named
    * {@code get*}, {@code is*} or {@code has*} by the convention of every function registered
    * on the chart and its bindingInfo, does not edit anything and runs unguarded, so reading
    * costs no more than before; every other function is treated as a writer.
    */
   @Override
   public Object guardCall(String function, Supplier<Object> call) {
      return isGetter(function) ? call.get() : guardInfoWrite(call);
   }

   private static boolean isGetter(String function) {
      return function != null &&
         (function.startsWith("get") || function.startsWith("is") || function.startsWith("has") ||
            // these only look up a part of the title
            function.equals("titleRun") || function.equals("titleCell"));
   }

   /**
    * A script edits the chart's binding in place, which neither the sandbox's cached chart
    * data nor its cached graph detects: both are keyed by the live chart info, so they always
    * compare equal to it. Run the edit and compare the binding with a snapshot taken before
    * it: a change to what produces the data resets the chart's data and graph, a change
    * to how the chart is drawn resets the graph only, and an edit that leaves the binding as
    * it was, e.g. a script writing the same value on every refresh, keeps both, so the next
    * read, in this script or after it, re-queries only when it must (Bug #76862, #78759).
    * The comparison runs even when the edit throws part way, as the part written stays.
    */
   <T> T guardInfoWrite(Supplier<T> write) {
      VSChartInfo info = getChartInfo();
      String name = getAssembly();

      if(info == null || box == null || name == null) {
         return write.get();
      }

      SourceInfo source = ((ChartVSAssemblyInfo) getVSAssemblyInfo()).getSourceInfo();
      VSChartInfo before = info.clone();
      boolean[] ranking = queryRanking();
      T result;

      try {
         result = write.get();
      }
      catch(RuntimeException | Error ex) {
         try {
            invalidateIfChanged(name, source, before, ranking);
         }
         catch(RuntimeException | Error ex2) {
            // keep the writer's own failure as the one that surfaces
            ex.addSuppressed(ex2);
         }

         throw ex;
      }

      invalidateIfChanged(name, source, before, ranking);
      return result;
   }

   /**
    * Get the descriptor properties the chart query reads, {@code rankPerGroup} and
    * {@code sortOthersLast} (see ChartVSAQuery), which a script writes on the runtime
    * descriptor and which the binding snapshot does not contain.
    */
   private boolean[] queryRanking() {
      ChartDescriptor desc = getRTChartDescriptor();
      return desc == null ? null : new boolean[] { desc.isRankPerGroup(), desc.isSortOthersLast() };
   }

   private void invalidateIfChanged(String name, SourceInfo source, VSChartInfo before,
                                    boolean[] ranking)
   {
      ChartInfoDiff.Change change = ChartInfoDiff.diff(before, getChartInfo());
      SourceInfo nsource = ((ChartVSAssemblyInfo) getVSAssemblyInfo()).getSourceInfo();

      if(!Tool.equals(source, nsource) || !Arrays.equals(ranking, queryRanking())) {
         change = ChartInfoDiff.Change.DATA;
      }

      if(change == ChartInfoDiff.Change.DATA) {
         box.resetDataMap(name);
      }

      if(change != ChartInfoDiff.Change.NONE) {
         box.removeGraph(name);
      }
   }

   private void putMember0(String name, Object value) {
      // graph/data/query are applied here; a value that was applied is kept in the var map like
      // the base class does, but is not reported as an unrecognized write (#78583)
      boolean applied = false;

      if(name.equals("graph") && creator != null) {
         value = JavaScriptEngine.unwrap(value);

         if(value instanceof EGraph) {
            creator.setGraph((EGraph) value);
            applied = true;
         }
      }
      else if(name.equals("chartStyle")) {
         value = JavaScriptEngine.unwrap(value);
         // under GraalJS every JS number unwraps to a Double (ScriptValueConverter
         // .toHost), so a hard (Integer) cast throws ClassCastException. Coerce via
         // Number so both the Rhino Integer and GraalJS Double forms work. (#75679)
         getInfo().setChartStyle(((Number) value).intValue());
         return;
      }
      // support: data = runQuery(...) in the same way as in reports
      else if(name.equals("data")) {
         value = JavaScriptEngine.unwrap(value);

         if(value instanceof TableArray2) {
            data = (TableArray2) value;
         }

         DataSet nset = PropertyDescriptor.createDataSet(value);

         if(nset != null) {
            if(creator != null) {
               creator.setDataSet(nset);
            }
            else {
               super.putMember("dataset", nset);
            }

            data.table = new DataSetTable(nset);
            applied = true;
         }
      }
      else if(name.equals("dataset")) {
         // under GraalJS a script-created DataSet arrives unwrapped, so it is
         // already 'instanceof DataSet' here; createDataSet() returns it as-is,
         // while non-DataSet values (arrays/tables) are converted. Either way
         // the result must be set on the creator so the script dataset reaches
         // the graph. (Bug #75580)
         value = JavaScriptEngine.unwrap(value);
         DataSet nset = PropertyDescriptor.createDataSet(value);

         if(creator != null) {
            creator.setDataSet(nset);
         }
         else {
            super.putMember("dataset", nset);
         }

         return;
      }
      else if(name.equals("query")) {
         if(value instanceof String) {
            getChartInfo().removeFields();
            Viewsheet vs = box.getViewsheet();
            String source = (String) value;

            if(vs != null) {
               SourceInfo sinfo = new SourceInfo();
               sinfo.setType(SourceInfo.ASSET);
               // use cube:: to separate the viewsheet source and cube source
               sinfo.setSource(source.startsWith("cube::") ?
                  Assembly.CUBE_VS + source.substring(6) : source);
               getInfo().setSourceInfo(sinfo);
               applied = true;
            }
         }
      }

      if(applied) {
         getVarMap().put(name, value);
         return;
      }

      super.putMember(name, value);
   }

   /**
    * Get the value of the specific property.
    * @param name the name of the property.
    * @param vinfo binding info of the chart.
    * @return the value of the sepecific property.
    */
   private Object getPropertyValue(String name, VSChartInfo vinfo) {
      ChartBindable bindable = this.bindable;

      if(bindable == null) {
         bindable = this.bindable = ChartProcessor.getChartBindable(vinfo, null);
      }

      if("xFields".equals(name)) {
         return getFieldNames(vinfo.getRTXFields());
      }
      else if("yFields".equals(name)) {
         return getFieldNames(vinfo.getRTYFields());
      }
      else if("geoFields".equals(name)) {
         return vinfo instanceof VSMapInfo
            ? getFieldNames(((VSMapInfo) vinfo).getRTGeoFields())
            : new String[0];
      }
      else if("colorField".equals(name)) {
         return getFieldName(bindable.getRTColorField());
      }
      else if("shapeField".equals(name)) {
         return getFieldName(bindable.getRTShapeField());
      }
      else if("sizeField".equals(name)) {
         return getFieldName(bindable.getRTSizeField());
      }
      else if("textField".equals(name)) {
         return getFieldName(bindable.getRTTextField());
      }
      else if("data".equals(name) || "table".equals(name)) {
         return data;
      }
      else if("query".equals(name)) {
         if(getInfo().getSourceInfo() != null) {
            return getInfo().getSourceInfo().getSource();
         }

         return null;
      }
      else if("dataConditions".equals(name)) {
         return getTipConditions();
      }

      return super.getMember(name);
   }

   /**
    * Get the dataSet object.
    * @return the dataSet object.
    */
   @Override
   public DataSet getDataSet() {
      if(!(getVSAssemblyInfo() instanceof ChartVSAssemblyInfo)) {
         return null;
      }

      try {
         return (DataSet) box.getData(assembly);
      }
      catch(BoundTableNotFoundException tableNotFoundException) {
         LOG.debug("Failed to get chart data", tableNotFoundException);
      }
      catch(ScriptException scriptException) {
         // ScriptException should be logged at appropriate level when created
      }
      catch(Exception ex) {
         // a lock stall or a lost swap file is not a missing dataset: rethrow it so the
         // script fails instead of reading an empty one (#77123, #77910, #78099)
         DataUnavailable.rethrow(ex);
         // nor is chart data that failed to load for a reader that has to fail, e.g. a
         // scheduled run (#78083)
         TableLoadException.rethrow(ex);
         LOG.error("Failed to get chart data", ex);
      }

      return null;
   }

   /**
    * Add the assembly properties.
    */
   @Override
   protected void addProperties() {
      super.addProperties();

      final VSChartInfo vinfo = getChartInfo();
      createRTAxisDescriptor(vinfo);
      ChartDescriptor desc = getRTChartDescriptor();
      ChartVSAssemblyInfo cinfo = (ChartVSAssemblyInfo) getVSAssemblyInfo();

      processor = new ChartProcessor(this);
      processor.addProperties(vinfo, desc);
      processor.addFunctions(vinfo, desc);

      addProperty("combinedTooltip", "isCombinedToolTip", "setCombinedToolTip",
                  boolean.class, VSChartInfo.class, vinfo);

      // the Gantt's "Show Critical Path" option, so a dashboard control can switch it
      if(vinfo instanceof GanttVSChartInfo) {
         addProperty("showCriticalPath", "isShowCriticalPath", "setShowCriticalPath",
                     boolean.class, GanttVSChartInfo.class, vinfo);
      }

      addProperty("tipView", "getTipView", "setTipView", String.class,
                  getClass(), this);
      addProperty("tipAlpha", "getAlpha", "setAlpha", String.class,
                  ChartVSAssemblyInfo.class, cinfo);
      addProperty("flyoverViews", "getFlyoverViews", "setFlyoverViews",
                  String[].class, ChartVSAssemblyInfo.class, cinfo);
      addProperty("flyOnClick", "isFlyOnClick", "setFlyOnClick",
                  boolean.class, ChartVSAssemblyInfo.class, cinfo);
      addProperty("tipOnClick", "isTipOnClick", "setTipOnClick",
                  boolean.class, ChartVSAssemblyInfo.class, cinfo);
      addProperty("separatedStyle", "getChartStyle", "setChartStyle",
                  int.class, ChartVSAssemblyInfo.class, cinfo);
      addProperty("drillEnabled", "isDrillEnabled", "setDrillEnabled",
                  boolean.class, ChartVSAssemblyInfo.class, cinfo);
      addProperty("padding", "getPadding", "setPadding",
                  Insets.class, ChartVSAssemblyInfo.class, cinfo);
      addProperty("mapType", "getMapType", "setMapType", String.class,
         ChartVSAssemblyInfo.class, cinfo);
      addProperty("xAxis", new AxisScriptable(vinfo, vinfo.getRTAxisDescriptor(), true));
      addProperty("yAxis", new AxisScriptable(vinfo, vinfo.getRTAxisDescriptor()));
      addProperty("y2Axis", new AxisScriptable(vinfo, vinfo.getRTAxisDescriptor2(), false, true));
      addProperty("axis", new ChartArray("Axis", Object.class) {
         @Override
         public AbstractChartInfo getInfo() {
            return vinfo;
         }
      });
      addProperty("titleVisible", "isTitleVisible", "setTitleVisible", boolean.class,
         ChartVSAssemblyInfo.class, cinfo);

      addProperty("bindingInfo", bindingInfo = new VSChartBindingScriptable(this));
      addProperty("data", data);
      // "table" is an alias for "data" resolved in getPropertyValue; it must be
      // registered so hasMember("table") is true (GraalJS gates getMember on hasMember).
      addProperty("table", data);
      addProperty("dataset", null);
      addProperty("graph", null);
      addProperty("query", null);
      addProperty("shapeField", null);
      addProperty("colorField", null);
      addProperty("sizeField", null);
      addProperty("textField", null);
      addProperty("xFields", null);
      addProperty("yFields", null);
      addProperty("geoFields", null);
      addProperty("dataConditions", null);

      addProperty("singleStyle", new VSChartArray("ChartType", int.class) {
         @Override
         public AbstractChartInfo getInfo() {
            return getChartInfo();
         }
      });

      addProperty("chartStyle", new ChartArrayImpl("ChartType", int.class));
      addProperty("title", "getScriptTitle", "setTitle", String.class, cinfo.getClass(), cinfo);
      addProperty("titleAltText", "getTitleAltText", "setTitleAltText", Object.class,
         ChartVSAScriptable.class, this);
      addProperty("dateComparisonEnabled", "isDateComparisonEnabled", "setDateComparisonEnabled",
         boolean.class, ChartVSAssemblyInfo.class, cinfo);
      addProperty(DateComparisonExpressions.NAME, dateComparison);
   }

   /**
    * Get the script object of a run of the rich title.
    * @param name the name of the run.
    * @return the run, or null when no run has the name or the title is plain text.
    */
   public ScriptScope titleRun(Object name) {
      return titleHost.titleRun(name);
   }

   /**
    * Get the script object of a cell of the rich title.
    * @param row the row the cell starts in, from 0.
    * @param col the column the cell starts in, from 0.
    * @return the cell, or null when none starts there or the title is plain text.
    */
   public ScriptScope titleCell(Object row, Object col) {
      return titleHost.titleCell(row, col);
   }

   /**
    * Get what a screen reader says for the title.
    */
   public Object getTitleAltText() {
      return getInfo().getScriptSpokenTitle();
   }

   /**
    * Set what a screen reader says for a rich title at runtime; null goes back to the design.
    */
   public void setTitleAltText(Object value) {
      ChartVSAssemblyInfo info = getInfo();

      if(!info.isRichTitleActive()) {
         titleHost.report("ignores titleAltText, its title is not a rich title");
         return;
      }

      Object text = RichTitleValues.toModel(TitleProperty.ALT_TEXT, value, false, titleHost);

      if(text == RichTitleValues.INVALID || !info.getRichTitle().overrideAltText(text)) {
         titleHost.report("ignores the value " + RichTitleValues.describe(value) +
                             " of titleAltText");
      }
   }

   // the key of a series by its name, from the binding, which every run of the script sees
   private SeriesKey getSeriesKey(String name) {
      VSChartInfo info = getChartInfo();

      if(info == null || name.isBlank()) {
         return null;
      }

      for(VSAggregateRef ref : SeriesNames.designAggregates(info)) {
         if(name.equals(SeriesNames.keyName(ref)) || name.equals(ref.getFullName())) {
            return SeriesKey.measure(SeriesNames.keyName(ref));
         }
      }

      AestheticRef color = null;

      // as authored, not as date comparison draws it
      if(info.isMultiStyles(true)) {
         color = SeriesNames.designAggregates(info).stream()
            .filter(ref -> ref instanceof ChartAggregateRef)
            .map(ref -> ((ChartAggregateRef) ref).getColorField())
            .filter(ref -> ref != null)
            .findFirst().orElse(null);
      }

      color = color == null ? info.getColorField() : color;
      return color == null || color.isRuntime() || color.isMeasure() ? null :
         SeriesKey.value(color.getFullName(), name);
   }

   /**
    * Set the foreground.
    * @param foreground the specified foreground.
    */
   @Override
   public void setForeground(Color foreground) {
      super.setForeground(foreground);

      getChartFormat().forEach(fmt -> {
            if(fmt != null) {
               fmt.setColor(foreground);
            }
         });
   }

   /**
    * Set the font to the chart.
    * @param font the specific font
    */
   @Override
   public void setFont(Font font) {
      super.setFont(font);

      getChartFormat().forEach(fmt -> {
         if(fmt != null) {
            fmt.setFont(font);
         }
      });
   }

   /**
    * Get chart format from the descriptors.
    */
   private List<CompositeTextFormat> getChartFormat() {
      List<CompositeTextFormat> list = new ArrayList<>();
      GraphFormatUtil.getChartFormat(getChartInfo(), getRTChartDescriptor(),
                               rAxisDesc, list);

      return list;
   }

   /**
    * Get the binding info of the chart.
    * @return the chart binding scriptable.
    */
   public VSChartBindingScriptable getBindingInfo() {
      return bindingInfo;
   }

   public void setTipView(String tipView) {
      getInfo().setTipOption(ChartVSAssemblyInfo.VIEWTIP_OPTION);
      getInfo().setTipView(tipView);
   }

   public void setTipViewValue(String tipView) {
      getInfo().setTipOptionValue(ChartVSAssemblyInfo.VIEWTIP_OPTION);
      getInfo().setTipViewValue(tipView);
   }

   public String getTipView() {
      return getInfo().getTipView();
   }

   /**
    * Get the field names.
    */
   private String[] getFieldNames(VSDataRef[] refs) {
      if(refs == null) {
         return new String[0];
      }

      String[] arr = new String[refs.length];

      for(int i = 0; i < arr.length; i++) {
         arr[i] = getFieldName(refs[i]);
      }

      return arr;
   }

   /**
    * Get the field name.
    */
   private String getFieldName(DataRef ref) {
      return (ref == null) ? null : ref.getName();
   }

   /**
    * Set a hyperlink on a cell.
    */
   public void setHyperlink(int col, Object link) {
      ChartProcessor.setHyperlink(col, link, getDataSet());
      hasHyperlink = true;
   }

   private LegendsDescriptor getLegendsDescriptor() {
      if(!(getVSAssemblyInfo() instanceof ChartVSAssemblyInfo)) {
         return null;
      }

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) getVSAssemblyInfo();
      ChartDescriptor desc = getRTChartDescriptor();
      LegendsDescriptor legends = desc.getLegendsDescriptor();

      return legends;
   }

   /**
    * Set the visibility of the specific action.
    * @param name the name of the specific action.
    * @param visible the visibility of the action.
    */
   @Override
   public void setActionVisible(String name, boolean visible) {
      super.setActionVisible(name, visible);

      LegendDescriptor legend = null;
      boolean runtime = box.getMode() != Viewsheet.SHEET_DESIGN_MODE;

      if(runtime) {
         if("Color Legend".equals(name)) {
            legend = getLegendsDescriptor().getColorLegendDescriptor();
         }
         else if("Shape Legend".equals(name)) {
            legend = getLegendsDescriptor().getShapeLegendDescriptor();
         }
         else if("Size Legend".equals(name)) {
            legend = getLegendsDescriptor().getSizeLegendDescriptor();
         }

         if(legend != null) {
            // a seeded hidden legend also has max mode off; an author's hide stays
            if(visible && !legend.isUserVisible() && !legend.isMaxModeVisible()) {
               legend.setMaxModeVisible(true);
            }

            legend.setAuthorVisible(visible);
         }
      }
   }

   /**
    * Get chart info.
    */
   protected VSChartInfo getChartInfo() {
      if(!(getVSAssemblyInfo() instanceof ChartVSAssemblyInfo)) {
         return null;
      }

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) getVSAssemblyInfo();

      return info == null ? null : info.getVSChartInfo();
   }

   protected ChartVSAssembly getChartAssembly() {
      VSAssembly vsAssembly = getVSAssembly();

      if(!(vsAssembly instanceof ChartVSAssembly)) {
         return null;
      }

      return ((ChartVSAssembly) vsAssembly);
   }

   /**
    * Get the suffix of a property, may be "", [] or ().
    * @param prop the property.
    */
   @Override
   public String getSuffix(Object prop) {
      // optimization, no need to retrieve value if get is expensive.
      if("highlighted".equals(prop) || "webMapStyle".equals(prop)) {
         return "";
      }
      else if("xFields".equals(prop) || "yFields".equals(prop) ||
         "geoFields".equals(prop) || "axis".equals(prop) ||
         "singleStyle".equals(prop) ||
         getMember(prop + "") instanceof ArrayObject)
      {
         return "[]";
      }
      else if(getMember(prop + "") instanceof ScriptFunction) {
         return "()";
      }

      return super.getSuffix(prop);
   }

   /**
    * Get the ids of Axis.
    */
   public Object[] getAxisIds() {
      if(axisScript == null) {
         axisScript = new AxisScriptable(getChartInfo(), new AxisDescriptor());
      }

      return axisScript.getMemberKeys();
   }

   /**
    * Get the ids of field Axis.
    */
   public Object[] getFieldAxisIds() {
      if(fieldAxisScript == null) {
         fieldAxisScript =
            new AxisScriptable(getChartInfo(), new AxisDescriptor());
         fieldAxisScript.setFieldAxis(true);
      }

      return fieldAxisScript.getMemberKeys();
   }

   /**
    * Get the ids of legend.
    */
   public Object[] getLegendIds() {
      if(legendScript == null) {
         legendScript = new LegendScriptable(new LegendDescriptor());
      }

      return legendScript.getMemberKeys();
   }

   /**
    * Get the ids of title.
    */
   public Object[] getTitleIds() {
      if(titleScript == null) {
         titleScript = new TitleScriptable(new TitleDescriptor());
      }

      return titleScript.getMemberKeys();
   }

   /**
    * Get the ids of value formats.
    */
   public Object[] getValueFormatIds() {
      if(valueScript == null) {
         valueScript = new TextFormatScriptable(new CompositeTextFormat());
      }

      return valueScript.getMemberKeys();
   }

   /**
    * Get the ids of graph.
    */
   public Object[] getEGraphIds() {
      if(graphScript == null) {
         graphScript = new VSEGraphScriptable();
      }

      return graphScript.getMemberKeys();
   }

   /**
    * Check whether already executed hyperlink.
    */
   public boolean hasHyperlink() {
      return hasHyperlink;
   }

   /**
    * Get the runtime chart descriptor.
    * @return the chart desciptor.
    */
   private void createRTAxisDescriptor(VSChartInfo vinfo) {
      if(vinfo == null) {
         return;
      }

      if(vinfo instanceof MergedVSChartInfo || vinfo instanceof DefaultVSChartInfo) {
         if(rAxisDesc == null) {
            // @by stephenwebster, For Bug #747
            // Check the existence of the runtime descriptors prior to
            // design time to ensure any changes made through script are not
            // overwritten.
            rAxisDesc = vinfo.getRTAxisDescriptor();

            if(rAxisDesc == null) {
               rAxisDesc = vinfo.getAxisDescriptor() == null ?
                  new AxisDescriptor() :
                  (AxisDescriptor) vinfo.getAxisDescriptor().clone();

               vinfo.setRTAxisDescriptor(rAxisDesc);
            }


            AxisDescriptor rAxisDesc2 = vinfo.getRTAxisDescriptor2();

            if(rAxisDesc2 == null) {
               rAxisDesc2 = vinfo.getAxisDescriptor2() == null ?
                  new AxisDescriptor() :
                  (AxisDescriptor) vinfo.getAxisDescriptor2().clone();

               vinfo.setRTAxisDescriptor2(rAxisDesc2);
            }
         }
      }

      ChartRef[][] narrs = {vinfo.getRTXFields(), vinfo.getRTYFields(),
         vinfo.getRTGroupFields()};

      for(ChartRef[] arr : narrs) {
         for(ChartRef ref : arr) {
            if(ref instanceof VSChartRef) {
                VSChartRef cref = (VSChartRef) ref;

               if(cref.getRTAxisDescriptor() == null) {
                  AxisDescriptor rAxisDesc = cref.getAxisDescriptor() == null ?
                     new AxisDescriptor() :
                     (AxisDescriptor) cref.getAxisDescriptor().clone();
                  cref.setRTAxisDescriptor(rAxisDesc);
               }
            }
         }
      }
   }

   /**
    * Get the runtime chart descriptor.
    * @return the chart desciptor.
    */
   @Override
   public ChartDescriptor getRTChartDescriptor() {
      if(!(getVSAssemblyInfo() instanceof ChartVSAssemblyInfo)) {
         return null;
      }

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) getVSAssemblyInfo();

      if(info.getRTChartDescriptor() == null) {
         ChartDescriptor rdesc = info.getChartDescriptor() == null ?
            new ChartDescriptor() : (ChartDescriptor) info.getChartDescriptor().clone();
         info.setRTChartDescriptor(rdesc);
      }

      return info.getRTChartDescriptor();
   }

   /**
    * Get the assembly info of current chart.
    */
   private ChartVSAssemblyInfo getInfo() {
      if(getVSAssemblyInfo() instanceof ChartVSAssemblyInfo) {
         return (ChartVSAssemblyInfo) getVSAssemblyInfo();
      }

      return new ChartVSAssemblyInfo();
   }

   /**
    * Hide properties included for backward compatibility.
    */
   @Override
   protected boolean isPublicProperty(Object name) {
      return ChartProcessor.isPublicProperty(name);
   }


   /**
    * Add a line target
    */
   public void addTargetLine(Object field, Object clrs, Object values, Object options) {
      addGraphTarget(field, ChartProcessor.TargetType.LINE, clrs, values, options);
   }

   /**
    * Add a Band target (identical to line target)
    */
   public void addTargetBand(Object field, Object clrs, Object values, Object options) {
      addTargetLine(field, clrs, values, options);
   }

   /**
    * Add a Percentage target
    */
   public void addPercentageTarget(Object field, Object clrs, Object values, Object options) {
      addGraphTarget(field, ChartProcessor.TargetType.PERCENTAGE, clrs, values, options);
   }

   /**
    * Add a Percentile target
    */
   public void addPercentileTarget(Object field, Object clrs, Object values, Object options) {
      addGraphTarget(field, ChartProcessor.TargetType.PERCENTILE, clrs, values, options);
   }

   /**
    * Add a Confidence Interval target
    */
   public void addConfidenceIntervalTarget(Object field, Object clrs,
                                           Object values, Object options)
   {
      addGraphTarget(field, ChartProcessor.TargetType.CONFIDENCE_INTERVAL, clrs,
         values, options);
   }

   /**
    * Add a Quantile target
    */
   public void addQuantileTarget(Object field, Object clrs, Object values, Object options) {
      addGraphTarget(field, ChartProcessor.TargetType.QUANTILE, clrs, values, options);
   }

   /**
    * Add a Standard Deviation target
    */
   public void addStandardDeviationTarget(Object field, Object clrs,
                                          Object values, Object options)
   {
      addGraphTarget(field, ChartProcessor.TargetType.STANDARD_DEVIATION, clrs, values, options);
   }

   /**
    * Add a target line to the chart.  This was named "addGraphTarget" to
    * differentiate it from the old "addTarget" function
    */
   private void addGraphTarget(Object field, ChartProcessor.TargetType type,
                               Object clr, Object values, Object optional)
   {
      processor.addTarget(field, type, clr, values, optional);
   }

   public void clearTargets() {
      processor.clearTargets();
   }

   public void setTrendLineExcludedMeasures(Object measures) {
      processor.setTrendLineExcludedMeasures(measures);
   }

   /**
    * Add a target line to the chart.  This is the original(old) function,
    * from <= 11.4, maintained here for backwards compatibility.
    */
   public void addTarget(String value, String label, Object style, Object clr, Object measure) {
      processor.addBCTarget(value, label, style, clr, measure);
   }

   /**
    * Set the label alias for the color legend descriptor.
    */
   public void setLabelAliasOfColorLegend(String label, String alias) {
      processor.setLabelAliasOfColorLegend(label, alias);
   }

   /**
    * Set the label alias for the shape legend descriptor.
    */
   public void setLabelAliasOfShapeLegend(String label, String alias) {
      processor.setLabelAliasOfShapeLegend(label, alias);
   }

   /**
    * Set the label alias for the size legend descriptor.
    */
   public void setLabelAliasOfSizeLegend(String label, String alias) {
      processor.setLabelAliasOfSizeLegend(label, alias);
   }

   /**
    * Get the graph object in the chart.
    */
   @Override
   public EGraph getEGraph() {
      if(creator != null && creatorReady) {
         return getGraph();
      }

      if(getDataSet() == null) {
         return null;
      }

      ChartVSAssemblyInfo ainfo = (ChartVSAssemblyInfo) getVSAssemblyInfo();
      Assembly boundTable = box.getViewsheet()
              .getBaseWorksheet().getAssembly(ainfo.getTableName() + "_O");
      int sourceType = XSourceInfo.NONE;

      if(boundTable instanceof BoundTableAssembly) {
         sourceType = ((BoundTableAssembly) boundTable).getSourceInfo().getType();
      }

      GraphGenerator gen = GraphGenerator.getGenerator(
         ainfo, null, getDataSet(), box.getAllVariables(), null, sourceType, null);

      try {
         return gen.createEGraph();
      }
      catch(ColumnNotFoundException colNotFoundException) {
         ColumnNotFoundException thrown = LOG.isDebugEnabled() ? colNotFoundException : null;
         LogManager.getInstance().logException(
            LOG, colNotFoundException.getLogLevel(), colNotFoundException.getMessage(), thrown);
         Tool.addUserWarning(colNotFoundException.getMessage());
         return null;
      }
      catch(MessageException messageException) {
         MessageException thrown = messageException.isDumpStack() ? messageException : null;
         LogManager.getInstance().logException(
            LOG, messageException.getLogLevel(),
            "Failed to generate graph: " + messageException.getMessage(), thrown);
         Tool.addUserWarning(messageException.getMessage());
         return null;
      }
      catch(Exception ex) {
         LOG.warn("Failed to generate graph.", ex);
         Tool.addUserWarning(ex.getMessage());
         return null;
      }
   }

   /**
    * Lets end users query a dataset object.
    */
   private class TableArray2 extends TableArray {
      public TableArray2() {
         super(null);
      }

      @Override
      public XTable getTable() {
         try {
            DataSet dataset = getDataSet();

            if(table == null || dataset != odataset) {
               if(dataset instanceof VSDataSet) {
                  table = ((VSDataSet) dataset).getTable();
               }
               else {
                  table = new DataSetTable(dataset);
               }

               // if dataset changed, clear the cached data so the
               // new dataset will be used
               clearCache();
               odataset = dataset;
            }
         }
         catch(Exception ex) {
            // a lock stall or a lost swap file is not a missing table: rethrow it so the
            // script fails instead of reading an empty one (#77123, #77910, #78099)
            DataUnavailable.rethrow(ex);
            // nor is chart data that failed to load for a reader that has to fail (#78083)
            TableLoadException.rethrow(ex);
            LOG.error("Failed to get chart data table", ex);
            return null;
         }

         return table;
      }

      private XTable table;
      private DataSet odataset = null;
   }

   /**
    * Clear cached data, assuming the data in component has changed.
    */
   @Override
   public void clearCache() {
      // re-calculated highlight
      creatorReady = false;
      addProperty("highlighted", new ChartHighlightedArray(this));
   }

   @Override
   public void clearCache(int type) {
      clearCache();
   }

   // Signature to avoid error from chart processor
   public void setTextID(String title, String textID) {
      throw new RuntimeException("setTextID() is not supported in viewsheet");
   }

   public String getTextID(String title) {
      return null;
   }

   public ViewsheetSandbox getViewsheetSandbox() {
      return box;
   }

   private class ChartArrayImpl extends VSChartArray {
      public ChartArrayImpl(String property, Class pType) {
         super(property, pType);
      }

      @Override
      public String getClassName() {
         return "ChartArrayImpl";
      }

      @Override
      public AbstractChartInfo getInfo() {
         return ChartVSAScriptable.this.getChartInfo();
      }

      // NOTE (Feature #75423): kept as a plain accessor (Rhino Wrapper.unwrap and
      // getDefaultValue scalar-coercion are removed; the chart style value is
      // available via this method).
      public Object unwrap() {
         return ChartVSAScriptable.this.getInfo().getChartStyle();
      }
   }

   private TableArray2 data;
   private AxisDescriptor rAxisDesc;
   private AxisScriptable axisScript;
   private AxisScriptable fieldAxisScript;
   private LegendScriptable legendScript;
   private TitleScriptable titleScript;
   private TextFormatScriptable valueScript;
   private VSEGraphScriptable graphScript;
   private VSChartBindingScriptable bindingInfo;
   private ChartProcessor processor;
   private boolean hasHyperlink;
   private GraphCreator creator;
   private boolean creatorReady = false;
   private transient ChartBindable bindable;
   private final ChartDateComparisonScriptable dateComparison =
      new ChartDateComparisonScriptable(this);
   private final RichTitleHost titleHost = new RichTitleHost() {
      @Override
      protected RichTitle getRichTitle() {
         return getVSAssemblyInfo() instanceof ChartVSAssemblyInfo info ? info.getRichTitle() : null;
      }

      @Override
      protected String getName() {
         return getAssembly();
      }

      @Override
      protected RunColor seriesColor(String name) {
         SeriesKey key = SeriesKey.parse(name);
         return RunColor.series(key == null ? getSeriesKey(name) : key);
      }

      @Override
      protected String seriesName(SeriesKey series) {
         String name = series.isMeasure() ? series.getAggregate() : series.getValue();
         return SeriesKey.parse(name) == null && series.equals(getSeriesKey(name)) ? name : null;
      }
   };
   private static final Logger LOG = LoggerFactory.getLogger(ChartVSAScriptable.class);
}
