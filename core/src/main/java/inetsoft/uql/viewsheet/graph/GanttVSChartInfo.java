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
package inetsoft.uql.viewsheet.graph;

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.erm.AbstractDataRef;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.aesthetic.SizeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.awt.Color;
import java.io.PrintWriter;
import java.util.*;

/**
 * TreeVSChartInfo maintains binding info of tree chart.
 *
 * @version 10.1
 * @author InetSoft Technology Corp
 */
public class GanttVSChartInfo extends MergedVSChartInfo implements GanttChartInfo {
   /**
    * Constructor.
    */
   public GanttVSChartInfo() {
      super();
   }

   /**
    * Set the start field.
    */
   @Override
   public void setStartField(ChartRef field) {
      this.startField = (VSChartRef) field;
      updateChartTypes();
   }

   /**
    * Set the end field.
    */
   @Override
   public void setEndField(ChartRef field) {
      this.endField = (VSChartRef) field;
   }

   /**
    * Set the milestone field.
    */
   @Override
   public void setMilestoneField(ChartRef field) {
      this.milestoneField = (VSChartRef) field;
      updateChartTypes();
   }

   /**
    * Set the progress field. Does not call updateChartTypes(), progress has no
    * chart type of its own.
    */
   @Override
   public void setProgressField(ChartRef field) {
      this.progressField = (VSChartRef) field;
   }

   /**
    * Get the start field.
    */
   @Override
   public ChartRef getStartField() {
      return this.startField;
   }

   /**
    * Get the end field.
    */
   @Override
   public ChartRef getEndField() {
      return this.endField;
   }

   /**
    * Get the milestone field.
    */
   @Override
   public ChartRef getMilestoneField() {
      return this.milestoneField;
   }

   /**
    * Get the progress field.
    */
   @Override
   public ChartRef getProgressField() {
      return this.progressField;
   }

   /**
    * Set the baseline start field. Does not call updateChartTypes(), the baseline has no chart
    * type of its own.
    */
   @Override
   public void setBaselineStartField(ChartRef field) {
      this.baselineStartField = (VSChartRef) field;
   }

   /**
    * Get the baseline start field.
    */
   @Override
   public ChartRef getBaselineStartField() {
      return this.baselineStartField;
   }

   /**
    * Set the baseline end field. Does not call updateChartTypes().
    */
   @Override
   public void setBaselineEndField(ChartRef field) {
      this.baselineEndField = (VSChartRef) field;
   }

   /**
    * Get the baseline end field.
    */
   @Override
   public ChartRef getBaselineEndField() {
      return this.baselineEndField;
   }

   /**
    * Set the task id field. Does not call updateChartTypes(), the dependency fields have no
    * chart type of their own.
    */
   @Override
   public void setTaskIdField(ChartRef field) {
      this.taskIdField = (VSChartRef) field;
   }

   /**
    * Get the task id field.
    */
   @Override
   public ChartRef getTaskIdField() {
      return this.taskIdField;
   }

   /**
    * Set the predecessor field. Does not call updateChartTypes().
    */
   @Override
   public void setPredecessorField(ChartRef field) {
      this.predecessorField = (VSChartRef) field;
   }

   /**
    * Get the predecessor field.
    */
   @Override
   public ChartRef getPredecessorField() {
      return this.predecessorField;
   }

   /**
    * Set the link type field. Does not call updateChartTypes().
    */
   @Override
   public void setLinkTypeField(ChartRef field) {
      this.linkTypeField = (VSChartRef) field;
   }

   /**
    * Get the link type field.
    */
   @Override
   public ChartRef getLinkTypeField() {
      return this.linkTypeField;
   }

   /**
    * Set the lag field. Does not call updateChartTypes().
    */
   @Override
   public void setLagField(ChartRef field) {
      this.lagField = (VSChartRef) field;
   }

   /**
    * Get the lag field.
    */
   @Override
   public ChartRef getLagField() {
      return this.lagField;
   }

   /**
    * Get the baseline strip color, null for the default gray.
    */
   @Override
   public Color getBaselineColor() {
      return baselineColor;
   }

   /**
    * Set the baseline strip color, null for the default gray.
    */
   @Override
   public void setBaselineColor(Color color) {
      this.baselineColor = color;
   }

   /**
    * Check if the baseline strip follows the bar color.
    */
   @Override
   public boolean isBaselineFollowsBar() {
      return baselineFollowsBar;
   }

   /**
    * Set whether the baseline strip follows the bar color.
    */
   @Override
   public void setBaselineFollowsBar(boolean follows) {
      this.baselineFollowsBar = follows;
   }

   /**
    * Check if the critical path of the tasks is shown.
    */
   @Override
   public boolean isShowCriticalPath() {
      return showCriticalPath;
   }

   /**
    * Set whether the critical path of the tasks is shown.
    */
   @Override
   public void setShowCriticalPath(boolean show) {
      this.showCriticalPath = show;
   }

   /**
    * Get all the binding refs.
    * @param runtime if viewsheet in run time mode.
    */
   @Override
   public ChartRef[] getBindingRefs(boolean runtime) {
      ChartRef[] refs = super.getBindingRefs(runtime);
      List<ChartRef> list = new ArrayList<>();
      list.addAll(Arrays.asList(refs));

      ChartRef start = runtime ? getRTStartField() : getStartField();

      if(start != null) {
         list.add(start);
      }

      ChartRef end = runtime ? getRTEndField() : getEndField();

      if(end != null) {
         list.add(end);
      }

      ChartRef milestone = runtime ? getRTMilestoneField() : getMilestoneField();

      if(milestone != null) {
         list.add(milestone);
      }

      ChartRef progress = runtime ? getRTProgressField() : getProgressField();

      if(progress != null) {
         list.add(progress);
      }

      ChartRef baselineStart = runtime ? getRTBaselineStartField() : getBaselineStartField();

      if(baselineStart != null) {
         list.add(baselineStart);
      }

      ChartRef baselineEnd = runtime ? getRTBaselineEndField() : getBaselineEndField();

      if(baselineEnd != null) {
         list.add(baselineEnd);
      }

      ChartRef[] links = runtime ?
         new ChartRef[] { getRTTaskIdField(), getRTPredecessorField(), getRTLinkTypeField(),
                          getRTLagField() } :
         new ChartRef[] { getTaskIdField(), getPredecessorField(), getLinkTypeField(),
                          getLagField() };

      for(ChartRef link : links) {
         if(link != null) {
            list.add(link);
         }
      }

      return list.toArray(new ChartRef[0]);
   }

   /**
    * Get all fields, including x, y and aesthetic fields.
    */
   @Override
   public VSDataRef[] getFields() {
      VSDataRef[] refs = super.getFields();
      List<VSDataRef> list = new ArrayList(Arrays.asList(refs));

      if(startField != null) {
         list.add(startField);
      }

      if(endField != null) {
         list.add(endField);
      }

      if(milestoneField != null) {
         list.add(milestoneField);
      }

      if(progressField != null) {
         list.add(progressField);
      }

      if(baselineStartField != null) {
         list.add(baselineStartField);
      }

      if(baselineEndField != null) {
         list.add(baselineEndField);
      }

      for(VSChartRef link : new VSChartRef[] { taskIdField, predecessorField, linkTypeField,
                                               lagField })
      {
         if(link != null) {
            list.add(link);
         }
      }

      return list.toArray(new VSDataRef[0]);
   }

   /**
    * Remove the chart binding fields.
    */
   @Override
   public void removeFields() {
      super.removeFields();

      startField = null;
      endField = null;
      milestoneField = null;
      progressField = null;
      baselineStartField = null;
      baselineEndField = null;
      baselineColor = null;
      baselineFollowsBar = false;
      showCriticalPath = false;
      taskIdField = null;
      predecessorField = null;
      linkTypeField = null;
      lagField = null;
   }

   /**
    * Create size model map, for no size aesthetic ref.
    */
   public Map getSizeFrameMap() {
      HashMap sizeMap = new HashMap();

      if(getSizeFrameWrapper() == null) {
         setSizeFrameWrapper(new StaticSizeFrameWrapper());
      }

      sizeMap.put("key", getSizeFrameWrapper());

      return sizeMap;
   }

   /**
    * Set the size model map, for no size aesthetic ref.
    */
   public void setSizeFrameMap(Map map) {
      super.setSizeFrameWrapper((SizeFrameWrapper) map.values().toArray()[0]);
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(startField != null) {
         writer.println("<start>");
         startField.writeXML(writer);
         writer.println("</start>");
      }

      if(endField != null) {
         writer.println("<end>");
         endField.writeXML(writer);
         writer.println("</end>");
      }

      if(milestoneField != null) {
         writer.println("<milestone>");
         milestoneField.writeXML(writer);
         writer.println("</milestone>");
      }

      if(progressField != null) {
         writer.println("<progress>");
         progressField.writeXML(writer);
         writer.println("</progress>");
      }

      if(baselineStartField != null) {
         writer.println("<baselineStart>");
         baselineStartField.writeXML(writer);
         writer.println("</baselineStart>");
      }

      if(baselineEndField != null) {
         writer.println("<baselineEnd>");
         baselineEndField.writeXML(writer);
         writer.println("</baselineEnd>");
      }

      if(taskIdField != null) {
         writer.println("<taskId>");
         taskIdField.writeXML(writer);
         writer.println("</taskId>");
      }

      if(predecessorField != null) {
         writer.println("<predecessor>");
         predecessorField.writeXML(writer);
         writer.println("</predecessor>");
      }

      if(linkTypeField != null) {
         writer.println("<linkType>");
         linkTypeField.writeXML(writer);
         writer.println("</linkType>");
      }

      if(lagField != null) {
         writer.println("<lag>");
         lagField.writeXML(writer);
         writer.println("</lag>");
      }

      if(baselineColor != null || baselineFollowsBar) {
         writer.print("<baselineStyle");

         if(baselineFollowsBar) {
            writer.print(" follow=\"true\"");
         }

         if(baselineColor != null) {
            writer.print(String.format(" color=\"#%06x\"", baselineColor.getRGB() & 0xFFFFFF));
         }

         writer.println("/>");
      }

      if(showCriticalPath) {
         writer.println("<criticalPath show=\"true\"/>");
      }

      if(rstartField != null) {
         writer.println("<rstart>");
         rstartField.writeXML(writer);
         writer.println("</rstart>");
      }

      if(rendField != null) {
         writer.println("<rend>");
         rendField.writeXML(writer);
         writer.println("</rend>");
      }

      if(rmilestoneField != null) {
         writer.println("<rmilestone>");
         rmilestoneField.writeXML(writer);
         writer.println("</rmilestone>");
      }

      if(rprogressField != null) {
         writer.println("<rprogress>");
         rprogressField.writeXML(writer);
         writer.println("</rprogress>");
      }

      if(rbaselineStartField != null) {
         writer.println("<rbaselineStart>");
         rbaselineStartField.writeXML(writer);
         writer.println("</rbaselineStart>");
      }

      if(rbaselineEndField != null) {
         writer.println("<rbaselineEnd>");
         rbaselineEndField.writeXML(writer);
         writer.println("</rbaselineEnd>");
      }

      if(rtaskIdField != null) {
         writer.println("<rtaskId>");
         rtaskIdField.writeXML(writer);
         writer.println("</rtaskId>");
      }

      if(rpredecessorField != null) {
         writer.println("<rpredecessor>");
         rpredecessorField.writeXML(writer);
         writer.println("</rpredecessor>");
      }

      if(rlinkTypeField != null) {
         writer.println("<rlinkType>");
         rlinkTypeField.writeXML(writer);
         writer.println("</rlinkType>");
      }

      if(rlagField != null) {
         writer.println("<rlag>");
         rlagField.writeXML(writer);
         writer.println("</rlag>");
      }
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseContents(Element elem) throws Exception {
      super.parseContents(elem);

      Element startNode = Tool.getChildNodeByTagName(elem, "start");

      if(startNode != null) {
         setStartField((ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(startNode)));
      }

      Element endNode = Tool.getChildNodeByTagName(elem, "end");

      if(endNode != null) {
         setEndField((ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(endNode)));
      }

      Element milestoneNode = Tool.getChildNodeByTagName(elem, "milestone");

      if(milestoneNode != null) {
         setMilestoneField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(milestoneNode)));
      }

      Element progressNode = Tool.getChildNodeByTagName(elem, "progress");

      if(progressNode != null) {
         setProgressField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(progressNode)));
      }

      Element baselineStartNode = Tool.getChildNodeByTagName(elem, "baselineStart");

      if(baselineStartNode != null) {
         setBaselineStartField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(baselineStartNode)));
      }

      Element baselineEndNode = Tool.getChildNodeByTagName(elem, "baselineEnd");

      if(baselineEndNode != null) {
         setBaselineEndField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(baselineEndNode)));
      }

      Element taskIdNode = Tool.getChildNodeByTagName(elem, "taskId");

      if(taskIdNode != null) {
         setTaskIdField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(taskIdNode)));
      }

      Element predecessorNode = Tool.getChildNodeByTagName(elem, "predecessor");

      if(predecessorNode != null) {
         setPredecessorField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(predecessorNode)));
      }

      Element linkTypeNode = Tool.getChildNodeByTagName(elem, "linkType");

      if(linkTypeNode != null) {
         setLinkTypeField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(linkTypeNode)));
      }

      Element lagNode = Tool.getChildNodeByTagName(elem, "lag");

      if(lagNode != null) {
         setLagField(
            (ChartRef) AbstractDataRef.createDataRef(Tool.getFirstChildNode(lagNode)));
      }

      Element styleNode = Tool.getChildNodeByTagName(elem, "baselineStyle");

      if(styleNode != null) {
         String color = styleNode.getAttribute("color");
         baselineColor = null;

         // a malformed color loads as the default gray
         if(color != null && !color.isEmpty()) {
            try {
               baselineColor = Color.decode(color);
            }
            catch(NumberFormatException ex) {
               LOG.warn("Invalid Gantt baseline color: {}", color);
            }
         }

         baselineFollowsBar = "true".equals(styleNode.getAttribute("follow"));
      }

      Element pathNode = Tool.getChildNodeByTagName(elem, "criticalPath");
      showCriticalPath = pathNode != null && "true".equals(pathNode.getAttribute("show"));
   }

   /**
    * Clone this object.
    * @return the cloned object.
    */
   @Override
   public VSChartInfo clone() {
       try {
         GanttVSChartInfo obj = (GanttVSChartInfo) super.clone();

         if(obj == null) {
            return null;
         }

         if(startField != null) {
            obj.startField = (VSChartRef) startField.clone();
         }

         if(endField != null) {
            obj.endField = (VSChartRef) endField.clone();
         }

         if(milestoneField != null) {
            obj.milestoneField = (VSChartRef) milestoneField.clone();
         }

         if(progressField != null) {
            obj.progressField = (VSChartRef) progressField.clone();
         }

         if(baselineStartField != null) {
            obj.baselineStartField = (VSChartRef) baselineStartField.clone();
         }

         if(baselineEndField != null) {
            obj.baselineEndField = (VSChartRef) baselineEndField.clone();
         }

         if(taskIdField != null) {
            obj.taskIdField = (VSChartRef) taskIdField.clone();
         }

         if(predecessorField != null) {
            obj.predecessorField = (VSChartRef) predecessorField.clone();
         }

         if(linkTypeField != null) {
            obj.linkTypeField = (VSChartRef) linkTypeField.clone();
         }

         if(lagField != null) {
            obj.lagField = (VSChartRef) lagField.clone();
         }

         return obj;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone GanttVSChartInfo", ex);
         return null;
      }
   }

   /**
    * Check if equals another object in content.
    * @param obj the specified object.
    * @return <tt>true</tt> if equals the object in content, <tt>false</tt>
    * otherwise.
    */
   @Override
   public boolean equalsContent(Object obj) {
      if(!super.equalsContent(obj)) {
         return false;
      }

      if(!(obj instanceof GanttVSChartInfo)) {
         return false;
      }

      GanttVSChartInfo chartInfo = (GanttVSChartInfo) obj;

      VSChartRef startField2 = chartInfo.startField;

      if(!Tool.equalsContent(startField, startField2)) {
         return false;
      }

      VSChartRef endField2 = chartInfo.endField;

      if(!Tool.equalsContent(endField, endField2)) {
         return false;
      }

      VSChartRef milestoneField2 = chartInfo.milestoneField;

      if(!Tool.equalsContent(milestoneField, milestoneField2)) {
         return false;
      }

      VSChartRef progressField2 = chartInfo.progressField;

      if(!Tool.equalsContent(progressField, progressField2)) {
         return false;
      }

      if(!Tool.equalsContent(baselineStartField, chartInfo.baselineStartField) ||
         !Tool.equalsContent(baselineEndField, chartInfo.baselineEndField) ||
         !Objects.equals(baselineColor, chartInfo.baselineColor) ||
         baselineFollowsBar != chartInfo.baselineFollowsBar ||
         showCriticalPath != chartInfo.showCriticalPath ||
         !Tool.equalsContent(taskIdField, chartInfo.taskIdField) ||
         !Tool.equalsContent(predecessorField, chartInfo.predecessorField) ||
         !Tool.equalsContent(linkTypeField, chartInfo.linkTypeField) ||
         !Tool.equalsContent(lagField, chartInfo.lagField))
      {
         return false;
      }

      return true;
   }

   @Override
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      super.renameDepended(oname, nname, vs);

      if(startField != null) {
         startField.renameDepended(oname, nname, vs);
      }

      if(endField != null) {
         endField.renameDepended(oname, nname, vs);
      }

      if(milestoneField != null) {
         milestoneField.renameDepended(oname, nname, vs);
      }

      if(progressField != null) {
         progressField.renameDepended(oname, nname, vs);
      }

      if(baselineStartField != null) {
         baselineStartField.renameDepended(oname, nname, vs);
      }

      if(baselineEndField != null) {
         baselineEndField.renameDepended(oname, nname, vs);
      }

      if(taskIdField != null) {
         taskIdField.renameDepended(oname, nname, vs);
      }

      if(predecessorField != null) {
         predecessorField.renameDepended(oname, nname, vs);
      }

      if(linkTypeField != null) {
         linkTypeField.renameDepended(oname, nname, vs);
      }

      if(lagField != null) {
         lagField.renameDepended(oname, nname, vs);
      }
   }

   @Override
   public List getDynamicValues() {
      List list = super.getDynamicValues();

      if(startField != null) {
         list.addAll(startField.getDynamicValues());
      }

      if(endField != null) {
         list.addAll(endField.getDynamicValues());
      }

      if(milestoneField != null) {
         list.addAll(milestoneField.getDynamicValues());
      }

      if(progressField != null) {
         list.addAll(progressField.getDynamicValues());
      }

      if(baselineStartField != null) {
         list.addAll(baselineStartField.getDynamicValues());
      }

      if(baselineEndField != null) {
         list.addAll(baselineEndField.getDynamicValues());
      }

      if(taskIdField != null) {
         list.addAll(taskIdField.getDynamicValues());
      }

      if(predecessorField != null) {
         list.addAll(predecessorField.getDynamicValues());
      }

      if(linkTypeField != null) {
         list.addAll(linkTypeField.getDynamicValues());
      }

      if(lagField != null) {
         list.addAll(lagField.getDynamicValues());
      }

      return list;
   }

   @Override
   public synchronized void update(Viewsheet vs, ColumnSelection columns,
                                   boolean sep, VSChartDimensionRef pdim,
                                   String source, DateComparisonInfo dcInfo)
   {
      // first to update runtime fields, or statement getRTFields() in
      // MergedVSChartInfo.update() will get the wrong runtime fields
      rstartField = null;
      rendField = null;
      rmilestoneField = null;
      rprogressField = null;
      rbaselineStartField = null;
      rbaselineEndField = null;
      rtaskIdField = null;
      rpredecessorField = null;
      rlinkTypeField = null;
      rlagField = null;

      if(startField != null) {
         List list = startField.update(vs, columns);

         if(list.size() > 0) {
            rstartField = (VSChartRef) list.get(0);
         }
      }

      if(endField != null) {
         List list = endField.update(vs, columns);

         if(list.size() > 0) {
            rendField = (VSChartRef) list.get(0);
         }
      }

      if(milestoneField != null) {
         List list = milestoneField.update(vs, columns);

         if(list.size() > 0) {
            rmilestoneField = (VSChartRef) list.get(0);
         }
      }

      if(progressField != null) {
         List list = progressField.update(vs, columns);

         if(list.size() > 0) {
            rprogressField = (VSChartRef) list.get(0);
         }
      }

      if(baselineStartField != null) {
         List list = baselineStartField.update(vs, columns);

         if(list.size() > 0) {
            rbaselineStartField = (VSChartRef) list.get(0);
         }
      }

      if(baselineEndField != null) {
         List list = baselineEndField.update(vs, columns);

         if(list.size() > 0) {
            rbaselineEndField = (VSChartRef) list.get(0);
         }
      }

      if(taskIdField != null) {
         List list = taskIdField.update(vs, columns);

         if(list.size() > 0) {
            rtaskIdField = (VSChartRef) list.get(0);
         }
      }

      if(predecessorField != null) {
         List list = predecessorField.update(vs, columns);

         if(list.size() > 0) {
            rpredecessorField = (VSChartRef) list.get(0);
         }
      }

      if(linkTypeField != null) {
         List list = linkTypeField.update(vs, columns);

         if(list.size() > 0) {
            rlinkTypeField = (VSChartRef) list.get(0);
         }
      }

      if(lagField != null) {
         List list = lagField.update(vs, columns);

         if(list.size() > 0) {
            rlagField = (VSChartRef) list.get(0);
         }
      }

      super.update(vs, columns, sep, pdim, source, dcInfo);
   }

   /**
    * Set the runtime end field.
    * @param field the specified runtime end field.
    */
   public void setRTEndField(VSChartRef field) {
      this.rendField = field;
   }

   /**
    * Set the runtime start field.
    * @param field the specified runtime start field.
    */
   public void setRTStartField(VSChartRef field) {
      this.rstartField = field;
   }

   /**
    * Set the runtime milestone field.
    * @param field the specified runtime milestone field.
    */
   public void setRTMilestoneField(VSChartRef field) {
      this.rmilestoneField = field;
   }

   /**
    * Get the runtime start field.
    * @return the runtime start field.
    */
   @Override
   public synchronized ChartRef getRTStartField() {
      return rstartField;
   }

   /**
    * Get the runtime end field.
    * @return the runtime end field.
    */
   @Override
   public synchronized ChartRef getRTEndField() {
      return rendField;
   }

   /**
    * Get the runtime milestone field.
    * @return the runtime milestone field.
    */
   @Override
   public synchronized ChartRef getRTMilestoneField() {
      return rmilestoneField;
   }

   /**
    * Set the runtime progress field.
    * @param field the specified runtime progress field.
    */
   public void setRTProgressField(VSChartRef field) {
      this.rprogressField = field;
   }

   /**
    * Get the runtime progress field.
    * @return the runtime progress field.
    */
   @Override
   public synchronized ChartRef getRTProgressField() {
      return rprogressField;
   }

   /**
    * Set the runtime baseline start field.
    * @param field the specified runtime baseline start field.
    */
   public void setRTBaselineStartField(VSChartRef field) {
      this.rbaselineStartField = field;
   }

   /**
    * Get the runtime baseline start field.
    * @return the runtime baseline start field.
    */
   @Override
   public synchronized ChartRef getRTBaselineStartField() {
      return rbaselineStartField;
   }

   /**
    * Set the runtime baseline end field.
    * @param field the specified runtime baseline end field.
    */
   public void setRTBaselineEndField(VSChartRef field) {
      this.rbaselineEndField = field;
   }

   /**
    * Get the runtime baseline end field.
    * @return the runtime baseline end field.
    */
   @Override
   public synchronized ChartRef getRTBaselineEndField() {
      return rbaselineEndField;
   }

   /**
    * Set the runtime task id field.
    * @param field the specified runtime task id field.
    */
   public void setRTTaskIdField(VSChartRef field) {
      this.rtaskIdField = field;
   }

   /**
    * Get the runtime task id field.
    * @return the runtime task id field.
    */
   @Override
   public synchronized ChartRef getRTTaskIdField() {
      return rtaskIdField;
   }

   /**
    * Set the runtime predecessor field.
    * @param field the specified runtime predecessor field.
    */
   public void setRTPredecessorField(VSChartRef field) {
      this.rpredecessorField = field;
   }

   /**
    * Get the runtime predecessor field.
    * @return the runtime predecessor field.
    */
   @Override
   public synchronized ChartRef getRTPredecessorField() {
      return rpredecessorField;
   }

   /**
    * Set the runtime link type field.
    * @param field the specified runtime link type field.
    */
   public void setRTLinkTypeField(VSChartRef field) {
      this.rlinkTypeField = field;
   }

   /**
    * Get the runtime link type field.
    * @return the runtime link type field.
    */
   @Override
   public synchronized ChartRef getRTLinkTypeField() {
      return rlinkTypeField;
   }

   /**
    * Set the runtime lag field.
    * @param field the specified runtime lag field.
    */
   public void setRTLagField(VSChartRef field) {
      this.rlagField = field;
   }

   /**
    * Get the runtime lag field.
    * @return the runtime lag field.
    */
   @Override
   public synchronized ChartRef getRTLagField() {
      return rlagField;
   }

   /**
    * Get merge info special fields, not including x, y and aesthetic fields.
    */
   @Override
   public VSDataRef[] getMergedRTFields() {
      List list = new ArrayList();

      if(rstartField != null) {
         list.add(rstartField);
      }

      if(rendField != null) {
         list.add(rendField);
      }

      if(rmilestoneField != null) {
         list.add(rmilestoneField);
      }

      if(rprogressField != null) {
         list.add(rprogressField);
      }

      if(rbaselineStartField != null) {
         list.add(rbaselineStartField);
      }

      if(rbaselineEndField != null) {
         list.add(rbaselineEndField);
      }

      for(VSChartRef link : new VSChartRef[] { rtaskIdField, rpredecessorField, rlinkTypeField,
                                               rlagField })
      {
         if(link != null) {
            list.add(link);
         }
      }

      VSDataRef[] arr = new VSDataRef[list.size()];
      list.toArray(arr);

      return arr;
   }

   /**
    * Get the default measure.
    */
   @Override
   public String getDefaultMeasure() {
      ChartRef dm = startField != null ? startField : endField;
      return dm == null ? null : dm.getFullName();
   }

   /**
    * Get the field by a name.
    * @param name the specified field name.
    * @return the field.
    */
   @Override
   public ChartRef getFieldByName(String name, boolean rt) {
      ChartRef[] refs = rt ?
         new ChartRef[] {rstartField, rendField, rmilestoneField, rprogressField,
                         rbaselineStartField, rbaselineEndField, rtaskIdField,
                         rpredecessorField, rlinkTypeField, rlagField} :
         new ChartRef[] {startField, endField, milestoneField, progressField,
                         baselineStartField, baselineEndField, taskIdField,
                         predecessorField, linkTypeField, lagField};

      for(int i = 0; i < refs.length; i++) {
         if(refs[i] != null && refs[i].getFullName().equals(name)) {
            return refs[i];
         }
      }

      return super.getFieldByName(name, rt);
   }

   @Override
   public ChartRef getFieldByName(String name, boolean rt, boolean ignoreDataGroup) {
      ChartRef[] refs = rt ?
         new ChartRef[] {rstartField, rendField, rmilestoneField, rprogressField,
                         rbaselineStartField, rbaselineEndField, rtaskIdField,
                         rpredecessorField, rlinkTypeField, rlagField} :
         new ChartRef[] {startField, endField, milestoneField, progressField,
                         baselineStartField, baselineEndField, taskIdField,
                         predecessorField, linkTypeField, lagField};

      for(int i = 0; i < refs.length; i++) {
         if(isSameField(refs[i], name, ignoreDataGroup)) {
            return refs[i];
         }
      }

      return super.getFieldByName(name, rt, ignoreDataGroup);
   }

   @Override
   public boolean replaceField(ChartRef oldFiled, ChartRef newFiled) {
      if(!(oldFiled instanceof VSChartRef) || !(newFiled instanceof VSChartRef)) {
         return false;
      }

      if(startField != null && Tool.equals(startField.getFullName(), oldFiled.getFullName())) {
         startField = (VSChartRef) newFiled;

         return true;
      }

      if(endField != null && Tool.equals(endField.getFullName(), oldFiled.getFullName())) {
         endField = (VSChartRef) newFiled;

         return true;
      }

      if(milestoneField != null && Tool.equals(milestoneField.getFullName(), oldFiled.getFullName())) {
         milestoneField = (VSChartRef) newFiled;

         return true;
      }

      if(progressField != null && Tool.equals(progressField.getFullName(), oldFiled.getFullName())) {
         progressField = (VSChartRef) newFiled;

         return true;
      }

      if(baselineStartField != null &&
         Tool.equals(baselineStartField.getFullName(), oldFiled.getFullName()))
      {
         baselineStartField = (VSChartRef) newFiled;

         return true;
      }

      if(baselineEndField != null &&
         Tool.equals(baselineEndField.getFullName(), oldFiled.getFullName()))
      {
         baselineEndField = (VSChartRef) newFiled;

         return true;
      }

      if(taskIdField != null && Tool.equals(taskIdField.getFullName(), oldFiled.getFullName())) {
         taskIdField = (VSChartRef) newFiled;

         return true;
      }

      if(predecessorField != null &&
         Tool.equals(predecessorField.getFullName(), oldFiled.getFullName()))
      {
         predecessorField = (VSChartRef) newFiled;

         return true;
      }

      if(linkTypeField != null &&
         Tool.equals(linkTypeField.getFullName(), oldFiled.getFullName()))
      {
         linkTypeField = (VSChartRef) newFiled;

         return true;
      }

      if(lagField != null && Tool.equals(lagField.getFullName(), oldFiled.getFullName())) {
         lagField = (VSChartRef) newFiled;

         return true;
      }

      return super.replaceField(oldFiled, newFiled);
   }

   /**
    * Gantt is always inverted.
    */
   @Override
   public boolean isInvertedGraph() {
      return true;
   }

   @Override
   public boolean supportsColorFieldFrame() {
      return true;
   }

   @Override
   public boolean supportsShapeFieldFrame() {
      return true;
   }

   @Override
   public boolean supportsSizeFieldFrame() {
      return true;
   }

   @Override
   public List<ChartAggregateRef> getAestheticAggregateRefs(boolean runtime) {
      List<ChartAggregateRef> list = super.getAestheticAggregateRefs(runtime);
      list.addAll(getGanttFields(runtime, false));
      return list;
   }

   @Override
   public boolean isMultiAesthetic() {
      return true;
   }

   @Override
   public boolean supportUpdateChartType() {
      return rstartField != null || rendField != null || rmilestoneField != null;
   }

   private VSChartRef startField;
   private VSChartRef endField;
   private VSChartRef milestoneField;
   private VSChartRef rstartField;
   private VSChartRef rendField;
   private VSChartRef rmilestoneField;
   private VSChartRef baselineStartField;
   private VSChartRef baselineEndField;
   private VSChartRef rbaselineStartField;
   private VSChartRef rbaselineEndField;
   private Color baselineColor;
   private boolean baselineFollowsBar;
   private boolean showCriticalPath;
   private VSChartRef progressField;
   private VSChartRef rprogressField;
   // the dependency fields: dimensions, never aggregates or aesthetic carriers
   private VSChartRef taskIdField;
   private VSChartRef predecessorField;
   private VSChartRef linkTypeField;
   private VSChartRef lagField;
   private VSChartRef rtaskIdField;
   private VSChartRef rpredecessorField;
   private VSChartRef rlinkTypeField;
   private VSChartRef rlagField;

   private static final Logger LOG = LoggerFactory.getLogger(GanttVSChartInfo.class);
}
