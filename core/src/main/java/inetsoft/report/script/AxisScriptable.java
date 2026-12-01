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
package inetsoft.report.script;

import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.graph.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;

/**
 * This class represents an AxisDescriptor in the Javascript environment.
 *
 * @version 10.1
 * @author InetSoft Technology Corp
 */
public class AxisScriptable extends PropertyScriptable {
   /**
    * Create an axis descriptor javascript object.
    * @param field the field name of a chart aggregate ref
    */
   public AxisScriptable(ChartInfo cinfo, String field) {
      this.info = cinfo;
      this.field = field;
      isFieldAxis = true;
   }

   /**
    * Create a scriptable for a specific axis descriptor.
    */
   public AxisScriptable(ChartInfo cinfo, AxisDescriptor axis) {
      this.info = cinfo;
      this.axis = axis;
   }

   /**
    * Create a scriptable for a specific axis descriptor.
    * @param isXAxis the axis is xAxis or x2Axis if true.
    */
   public AxisScriptable(ChartInfo cinfo, AxisDescriptor axis, boolean isXAxis) {
      this.info = cinfo;
      this.axis = axis;
      this.isXAxis = isXAxis;
   }

   /**
    * Create a scriptable for a specific axis descriptor.
    * @param isXAxis the axis is xAxis or x2Axis if true.
    * @param isY2Axis the axis is the secondary Y axis if true.
    */
   public AxisScriptable(ChartInfo cinfo, AxisDescriptor axis, boolean isXAxis, boolean isY2Axis) {
      this.info = cinfo;
      this.axis = axis;
      this.isXAxis = isXAxis;
      this.isY2Axis = isY2Axis;
   }

   /**
    * Get the name of the set of objects implemented by this Java class.
    */
   public String getClassName() {
      return "AxisDescriptor";
   }

   /**
    * Set the axis if is field axis.
    */
   public void setFieldAxis(boolean isFieldAxis) {
      this.isFieldAxis = isFieldAxis;
   }

   /**
    * Initialize the object.
    */
   private void init() {
      if(inited) {
         return;
      }

      inited = true;

      // Global axis scriptables (yAxis, xAxis, y2Axis) are constructed before RT
      // descriptors exist, so axis may be null at construction time. Refresh from the
      // current RT or base descriptor now that createRTAxisDescriptor() has run.
      if(field == null && axis == null) {
         if(info instanceof VSChartInfo) {
            VSChartInfo vsInfo = (VSChartInfo) info;
            axis = isY2Axis ? vsInfo.getRTAxisDescriptor2() : vsInfo.getRTAxisDescriptor();
         }

         if(axis == null) {
            axis = info.getAxisDescriptor();
         }
      }

      ChartRef ref = ChartProcessor.getRuntimeField(info, field);
      boolean radarParallel = "Parallel_Label".equals(field) &&
         (info instanceof RadarChartInfo);

      if(ref != null || radarParallel) {
         if(radarParallel) {
            axis = ((RadarChartInfo) info).getLabelAxisDescriptor();
         }
         else if(info.isSeparatedGraph() &&
            !(info instanceof StockChartInfo) &&
            !(info instanceof CandleChartInfo))
         {
            axis = getAxisDescriptor(ref);
         }
         else if(ref instanceof ChartDimensionRef) {
            axis = getAxisDescriptor(ref);
         }
         else if(ref instanceof VSChartAggregateRef) {
            if(((VSChartAggregateRef) ref).isSecondaryY()) {
               axis = ((VSChartInfo) info).getRTAxisDescriptor2();
            }
            else {
               axis = ((VSChartInfo) info).getRTAxisDescriptor();
            }
         }
         else {
            // if inseparate graph or candle, stock chart, get dimension
            // descriptor from ref, get shared measure descriptor from info
            axis = info.getAxisDescriptor();
         }
      }

      if(axis != null) {
         try {
            if(ref == null) {
               addMeasureProperties();

               //bug1365675721026, the script "axis" need add dim.
               if(isFieldAxis) {
                  addDimensionProperties();
               }
            }
            else if(ref.isMeasure()) {
               addMeasureProperties();
            }
            else {
               addDimensionProperties();
            }

            addProperty("ticksVisible", "isTicksVisible", "setTicksVisible",
                        boolean.class, AxisDescriptor.class);
            addProperty("lineVisible", "isLineVisible", "setAuthorLineVisible",
                        boolean.class, AxisDescriptor.class);
            addProperty("labelVisible", "isLabelVisible",
                        "setLabelVisible", boolean.class,
                        AxisDescriptor.class);
            addProperty("labelGap", "getLabelGap", "setLabelGap", int.class,
                        AxisDescriptor.class);
            addProperty("labelOnSecondaryAxis", "isLabelOnSecondaryAxis",
                        "setLabelOnSecondaryAxis", boolean.class,
                        AxisDescriptor.class);
            addProperty("lineColor", "getLineColor", "setLineColor",
                        Color.class, AxisDescriptor.class);
            addProperty("labelColor", "getColor", "setColor", Color.class,
                        CompositeTextFormat.class);
            addProperty("font", "getFont", "setFont", Font.class,
                        CompositeTextFormat.class);
            addProperty("rotation", "getRotation", "setRotation", Number.class,
                        CompositeTextFormat.class);
            addProperty("format", "getFormat", "setFormat", XFormatInfo.class,
                        CompositeTextFormat.class);
         }
         catch(Exception ex) {
            LOG.error("Failed to register axis properties", ex);
         }
      }
   }

   private void addMeasureProperties() {
      addProperty("minimum", "getMinimum", "setMinimum", Number.class,
                  AxisDescriptor.class);
      addProperty("maximum", "getMaximum", "setMaximum", Number.class,
                  AxisDescriptor.class);
      addProperty("increment", "getIncrement", "setIncrement",
                  Number.class, AxisDescriptor.class);
      addProperty("minorIncrement", "getMinorIncrement",
                  "setMinorIncrement", Number.class,
                  AxisDescriptor.class);
      addProperty("logarithmic", "isLogarithmicScale",
                  "setLogarithmicScale", boolean.class,
                  AxisDescriptor.class);
      addProperty("reversed", "isReversed",
                  "setReversed", boolean.class,
                  AxisDescriptor.class);
      addProperty("sharedRange", "isSharedRange",
                  "setAuthorSharedRange", boolean.class,
                  AxisDescriptor.class);
   }

   private void addDimensionProperties() throws Exception {
      Class[] ssparams = {String.class, String.class};
      addFunctionProperty(getClass(), "setLabelAlias", ssparams);
      addProperty("noNull", "isNoNull",
                  "setNoNull", boolean.class,
                  AxisDescriptor.class, axis);
      addProperty("truncate", "isTruncate",
                  "setTruncate", boolean.class,
                  AxisDescriptor.class, axis);
   }

   /**
    * Set the label alias for the dimension axis descriptor.
    */
   public void setLabelAlias(String label, String alias) {
      if(axis != null && label != null) {
         axis.setLabelAlias(label, alias);
      }
   }

   /**
    * Get the object for getting and setting properties.
    */
   @Override
   protected Object getObject() {
      init();

      return getReadAxis();
   }

   /**
    * Get a named property from the object.
    */
   @Override
   public Object getMember(String name) {
      init();

      // @by gregm format properties require a CompositeTextFormat object,
      // not an AxisDescriptor.
      if(isFormatProperty(name)) {
         try {
            Object val = propmap.get(name);

            if(val instanceof PropertyDescriptor) {
               PropertyDescriptor desc = (PropertyDescriptor) val;
               return desc.get(getReadAxis().getAxisLabelTextFormat());
            }
         }
         catch(Exception e) {
            LOG.error("Failed to get axis property: " + name, e);
         }
      }

      return super.getMember(name);
   }

   /**
    * Indicates whether or not a named property is defined in an object.
    */
   @Override
   public boolean hasMember(String name) {
      init();
      return super.hasMember(name);
   }

   /**
    * Sets a named property in this object.
    */
   @Override
   public void putMember(String name, Object value) {
      init();

      try {
         Object val = propmap.get(name);

         if(val instanceof PropertyDescriptor) {
            PropertyDescriptor desc = (PropertyDescriptor) val;

            // @by gregm 2012-04-24
            // fix bug1335152670042, allows certain global axis properties
            // to work even if the chart is a separateGraph and has an axis
            // associated with each field.
            if(isGlobalAxisScriptable()) {
               ChartRef[] refs = isXAxis ? info.getRTXFields() : info.getRTYFields();

               boolean y2 = isY2Axis && !isXAxis;
               boolean ownAxisWritten = false;

               for(int i = 0; i < refs.length; i++) {
                  boolean dim = GraphUtil.isDimension(refs[i]);

                  if(y2) {
                     // y2Axis only owns the secondary measures (and its own axis).
                     // Dimensions and primary measures belong to the primary side.
                     if(dim) {
                        continue;
                     }

                     if(info.isSeparatedGraph()) {
                        if(!isSecondaryMeasure(refs[i])) {
                           continue;
                        }

                        if(!ownAxisWritten) {
                           put(name, value, desc, axis);
                           ownAxisWritten = true;
                        }
                     }
                  }

                  put(name, value, desc, getTargetAxis(refs[i]));
               }
            }
            else {
               put(name, value, desc, axis);
            }
         }
         else if(val != null) {
            propmap.put(name, val);
         }
      }
      catch(Exception e) {
         LOG.error("Failed to set axis property: " + name + "=" + value, e);
      }
   }

   /**
    * Sets a named property on an AxisDescriptor object
    */
   private void put(String name, Object value, PropertyDescriptor desc,
                    AxisDescriptor aDesc) throws Exception {
      // @by gregm format properties require a CompositeTextFormat object,
      // not an AxisDescriptor
      if(isFormatProperty(name)) {
         if(field != null) {
            CompositeTextFormat fmt = aDesc.getColumnLabelTextFormat(field);

            if(fmt == null) {
               fmt = aDesc.getAxisLabelTextFormat();
            }

            desc.set(fmt, value);
         }
         else {
            desc.set(aDesc.getAxisLabelTextFormat(), value);
         }
      }
      else if("lineVisible".equals(name)) {
         // assigning the current line stamps nothing
         if(!Boolean.valueOf(aDesc.isLineVisible()).equals(desc.convert(value))) {
            desc.set(aDesc, value);
         }
      }
      else if("sharedRange".equals(name)) {
         // assigning the current range stamps nothing
         if(!Boolean.valueOf(aDesc.isSharedRange()).equals(desc.convert(value))) {
            desc.set(aDesc, value);
         }
      }
      else {
         desc.set(aDesc, value);
      }
   }

   /**
    * Get an array of property ids.
    */
   @Override
   public Object[] getMemberKeys() {
      init();
      return super.getMemberKeys();
   }

   /**
    * Get the type of a named property from the object.
    */
   @Override
   public Class getType(String name) {
      init();
      return super.getType(name);
   }

   private static boolean isSecondaryMeasure(ChartRef ref) {
      return ref instanceof ChartAggregateRef && ((ChartAggregateRef) ref).isSecondaryY();
   }

   /**
    * Get the descriptor a write for the specified field goes to.
    */
   private AxisDescriptor getTargetAxis(ChartRef ref) {
      boolean dim = GraphUtil.isDimension(ref);
      return !dim && !info.isSeparatedGraph() ? axis : getAxisDescriptor(ref);
   }

   /**
    * Get the descriptor to read from. For the global xAxis/yAxis this is the
    * descriptor writes go to for the first dimension on the axis, so reads see
    * what writes stored.
    */
   private AxisDescriptor getReadAxis() {
      if(!isGlobalAxisScriptable() || isY2Axis) {
         return axis;
      }

      ChartRef[] refs = isXAxis ? info.getRTXFields() : info.getRTYFields();

      for(int i = 0; refs != null && i < refs.length; i++) {
         if(GraphUtil.isDimension(refs[i])) {
            AxisDescriptor target = getTargetAxis(refs[i]);
            return target != null ? target : axis;
         }
      }

      return axis;
   }

   /**
    * Determines whether this scriptable is for a global axis property
    * e.g: (yAxis, yAxis2)
    */
   private boolean isGlobalAxisScriptable() {
      return field == null;
   }

   /**
    * Determines if the specified property is linked to the CompositeTextFormat
    * class. When setting properties with put, one should use
    * AxisDescriptor.getAxisLabelTextFormat() as the target object.
    * @param name Property name
    */
   private boolean isFormatProperty(String name) {
      return name.equals("font") || name.equals("labelColor") ||
             name.equals("format") || name.equals("rotation");
   }

   /**
    * Get the axis descriptor for descriptable.
    */
   private AxisDescriptor getAxisDescriptor(ChartRef ref) {
      AxisDescriptor axis = null;

      if(ref instanceof VSChartRef) {
         axis = ((VSChartRef) ref).getRTAxisDescriptor();
      }

      if(axis == null) {
         axis = ref.getAxisDescriptor();
      }

      return axis;
   }

   private AxisDescriptor axis;
   private String field;
   private ChartInfo info;
   private boolean inited = false;
   private boolean isXAxis = false;
   private boolean isY2Axis = false;
   private boolean isFieldAxis = false;

   private static final Logger LOG =
      LoggerFactory.getLogger(AxisScriptable.class);
}
