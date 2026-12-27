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
package inetsoft.uql.viewsheet.internal;

import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.util.*;
import org.thymeleaf.util.StringUtils;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.PrintWriter;
import java.sql.Timestamp;
import java.text.Format;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Common class for drill filter related implementations.
 *
 * @version 13.3
 * @author InetSoft Technology Corp
 */
public class DrillFilterInfo implements Cloneable {
   /**
    * Drill Action Condition
    */
   public ConditionList getDrillFilterConditionList(String field) {
      return drillConds.stream().filter(d -> field.equals(d.field)).map(d -> d.conditions)
         .findFirst().orElse(null);
   }

   /**
    * Set Drill Action Condition. This is accumulative. If more than one setDrillFilterConditionList
    * is called on a field, a subsequent call of setDrillFilterConditionList() with null will only
    * remove the latest one. All the conditions of a field apply, since each drill down selects
    * from the rows kept by the earlier ones.
    * @param field the name of the drill down field. For example, if drill from state to city,
    *              the field will be city, and condition will be something like (state = 'NJ').
    * @param drillCondition add a drill condition or remove if condition is null or empty.
    */
   public void setDrillFilterConditionList(String field, ConditionList drillCondition) {
      allConds = null;

      if(drillCondition == null || drillCondition.isEmpty()) {
         for(int i = 0; i < drillConds.size(); i++) {
            if(field.equals(drillConds.get(i).field)) {
               DrillCondition removed = drillConds.remove(i);
               removeJointSiblings(removed);
               break;
            }
         }
      }
      else {
         drillConds.add(0, new DrillCondition(field, drillCondition));
      }
   }

   /**
    * Check if a drill condition constrains more than one field. This is the condition of a
    * selection whose points are not the cartesian product of the values of the fields (bug
    * #84131), e.g. (Year=2001 and v='') or (Year=2004 and v='abc'). Such a condition can't be
    * split per field without selecting other rows, so it is kept whole.
    *
    * It is stored as a copy under the key of every field that it constrains, so the format is
    * the plain per-field one and every code that works on one key per field still finds it.
    * Removing it under one key (drill up of a field, a change of a dimension) also removes the
    * copies under the other keys, see {@link #removeJointSiblings}.
    */
   public static boolean isJointCondition(ConditionList conds) {
      if(conds == null) {
         return false;
      }

      Set<String> names = new HashSet<>();

      for(int i = 0; i < conds.getSize(); i++) {
         ConditionItem item = conds.getConditionItem(i);

         if(item != null && item.getAttribute() != null) {
            names.add(item.getAttribute().getName());
         }
      }

      return names.size() > 1;
   }

   /**
    * Undo the latest drill of each of the fields, for the drill up of a selection. One drill
    * down writes one condition per field (or copies of one joint condition), so the latest
    * condition of each field is removed, newest first. A condition is kept if it, or a copy of
    * it, is under a field of a newer drill, so that a joint condition doesn't make the fields
    * remove an older drill too (bug #84131).
    */
   public void removeLatestConditions(Collection<String> fields) {
      synchronized(drillConds) {
         Set<String> found = new HashSet<>();
         List<DrillCondition> latest = drillConds.stream()
            .filter(d -> fields.contains(d.field) && found.add(d.field))
            .collect(Collectors.toList());
         Set<String> blocked = new HashSet<>();
         List<String> removed = new ArrayList<>();

         // decide before anything is removed, the copies of a condition are needed
         for(DrillCondition drill : latest) {
            Set<String> keys = new HashSet<>();
            keys.add(drill.field);

            if(isJointCondition(drill.conditions)) {
               drillConds.stream()
                  .filter(d -> drill.conditions.equals(d.conditions))
                  .forEach(d -> keys.add(d.field));
            }

            if(Collections.disjoint(blocked, keys)) {
               removed.add(drill.field);
            }

            blocked.addAll(keys);
         }

         removed.forEach(field -> setDrillFilterConditionList(field, null));
      }
   }

   /**
    * Remove, with all of their copies, the joint conditions that match the filter, however old.
    * A crosstab path condition also constrains several fields, but has no copies and is kept.
    */
   public void removeJointConditions(Predicate<ConditionList> filter) {
      synchronized(drillConds) {
         List<ConditionList> joints = drillConds.stream()
            .filter(d -> isJointCondition(d.conditions) && drillConds.stream()
               .anyMatch(o -> !o.field.equals(d.field) && d.conditions.equals(o.conditions)))
            .map(d -> d.conditions)
            .filter(filter)
            .collect(Collectors.toList());

         if(drillConds.removeIf(d -> joints.contains(d.conditions))) {
            allConds = null;
         }
      }
   }

   /**
    * Remove the copies of a removed joint condition that are stored under the other fields.
    */
   private void removeJointSiblings(DrillCondition removed) {
      if(removed == null || !isJointCondition(removed.conditions)) {
         return;
      }

      Set<String> done = new HashSet<>();
      done.add(removed.field);

      for(int i = 0; i < drillConds.size(); i++) {
         DrillCondition other = drillConds.get(i);

         if(!done.contains(other.field) && removed.conditions.equals(other.conditions)) {
            done.add(other.field);
            drillConds.remove(i--);
         }
      }
   }

   public Set<String> getFields() {
      return drillConds.stream().map(d -> d.field).collect(Collectors.toSet());
   }

   /**
    * Get a text description of current drills suitable for using as tooltip.
    */
   public String getDrillDescription() {
      Map<String, Map<String, HashSet<Object>>> nameValues = new LinkedHashMap<>();
      Set<String> added = new HashSet<>();

      for(DrillCondition drill : drillConds) {
         ConditionList conds = drill.conditions;

         if(added.contains(drill.field)) {
            continue;
         }

         added.add(drill.field);
         conds.stream().filter(item -> item instanceof ConditionItem)
            .forEach(a -> {
               ConditionItem item = (ConditionItem) a;
               String dtype = item.getAttribute().getDataType();
               boolean isDate = XSchema.isDateType(dtype);
               String field = item.getAttribute().getAttribute();
               int dateLevel = 0;
               DataRef ref = item.getAttribute();

               if(ref instanceof VSDimensionRef) {
                  ref = ((VSDimensionRef) ref).getDataRef();
               }

               if(ref instanceof ColumnRef) {
                  ref = ((ColumnRef) ref).getDataRef();
               }

               if(ref instanceof DateRangeRef) {
                  DateRangeRef dref = (DateRangeRef) ((ColumnRef) item.getAttribute()).getDataRef();
                  String otype = dref.getOriginalType();
                  dateLevel = dref.getDateOption();

                  // group of time is time. (49956)
                  if(XSchema.TIME.equals(otype)) {
                     dtype = otype;
                  }
               }

               List<Object> values = item.getCondition().getValues();
               List<Object> vals = values.size() == 0 ? new ArrayList() : (List<Object>) Tool.clone(values);

               if(isDate) {
                  for(int i = 0; i < values.size(); i++) {
                     Object v = values.get(i);
                     Format fmt = XUtil.getDefaultDateFormat(dateLevel, dtype);
                     final long DAY = 60000 * 60 * 24;

                     if(v instanceof Timestamp && ((Timestamp) v).getTime() < DAY) {
                        vals.set(i, CoreTool.formatTime((Timestamp) v));
                     }
                     else if(fmt != null) {
                        vals.set(i, fmt.format(v));
                     }
                     else {
                        vals.set(i, CoreTool.toString(v));
                     }
                  }
               }

               Map<String, HashSet<Object>> map = nameValues.computeIfAbsent(field, k -> new HashMap<>());
               XCondition cond = item.getXCondition();

               if(cond.isNegated()) {
                  map.computeIfAbsent("negatedValues", k -> new HashSet<>()).addAll(vals);
               }
               else {
                  map.computeIfAbsent("values", k -> new HashSet<>()).addAll(vals);
               }
            });
      }

      String tip = nameValues.entrySet().stream().map(entry -> {
         String field = entry.getKey();
         Map<String, HashSet<Object>> map = entry.getValue();
         String condValues = null;

         if(map.containsKey("values")) {
            ArrayList values = new ArrayList(map.get("values"));
            condValues = (String) values.stream().filter(a -> a != null)
               .map(a -> a.toString())
               .collect(Collectors.joining(","));
         }

         if(map.containsKey("negatedValues")) {
            ArrayList negatedValues = new ArrayList(map.get("negatedValues"));

            if(!StringUtils.isEmpty(condValues)) {
               condValues += " <i><b>or not</b></i> ";
            }
            else {
               condValues = "<i><b>not</b></i> ";
            }

            condValues += (String) negatedValues.stream().filter(a -> a != null)
               .map(a -> a.toString())
               .collect(Collectors.joining(","));
         }

         if(condValues.length() > 60) {
            condValues = condValues.substring(0, 57) + "...";
         }

         return "<p><b>" + field + "</b>: " + condValues + "</p>";
      }).collect(Collectors.joining(""));

      return tip.isEmpty() ? null :
         "<p><b><u>" + Catalog.getCatalog().getString("Drill Filter") + "</u></b></p><p>" + tip +
         "<p><i>" + Catalog.getCatalog().getString("viewer.viewsheet.drillFilterTip") + "</i><p>";
   }

   /**
    * Get all drill filter conditions merged into one condition list.
    */
   public ConditionList getAllDrillFilterConditions() {
      if(allConds != null) {
         return allConds;
      }

      ConditionList conds = new ConditionList();
      List<ConditionList> applied = new ArrayList<>();
      List<DrillCondition> drills;

      synchronized(drillConds) {
         drills = new ArrayList<>(drillConds);
      }

      // every drill applies, not only the latest one of a field: a later selection that lacks
      // a field of an older joint condition doesn't repeat its restriction (bug #84131)
      for(DrillCondition drill : drills) {
         // a joint condition is stored under each of its fields, apply it once
         if(applied.contains(drill.conditions)) {
            continue;
         }

         applied.add(drill.conditions);
         // the merge changes the levels of the items
         ConditionList filter = drill.conditions.clone();

         if(conds.isEmpty()) {
            conds = filter;
         }
         else {
            conds = mergeConditionList(conds, filter);
         }
      }

      return allConds = conds;
   }

   public void writeXML(PrintWriter writer) {
      writer.println("<drill_filters>");

      for(DrillCondition drill : drillConds) {
         ConditionList cond = drill.conditions;

         if(cond != null && !cond.isEmpty()) {
            writer.println("<drill_filter>");
            writer.println("<field><![CDATA[" + drill.field + "]]></field>");
            cond.writeXML(writer);
            writer.println("</drill_filter>");
         }
      }

      writer.println("</drill_filters>");
   }

   public void parseXML(Element node) throws Exception {
      Element filters = Tool.getChildNodeByTagName(node, "drill_filters");
      drillConds.clear();

      if(filters != null) {
         NodeList drills = Tool.getChildNodesByTagName(filters, "drill_filter");

         // written newest first, and each one is added in front of the earlier ones
         for(int i = drills.getLength() - 1; i >= 0; i--) {
            Element drill = (Element) drills.item(i);
            ConditionList condList = new ConditionList();

            Element conds = Tool.getChildNodeByTagName(drill, "conditions");
            condList.parseXML(conds);
            Element field = Tool.getChildNodeByTagName(drill, "field");

            setDrillFilterConditionList(Tool.getValue(field), condList);
         }
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(this == obj) {
         return true;
      }

      if(!(obj instanceof DrillFilterInfo)) {
         return false;
      }

      DrillFilterInfo info = (DrillFilterInfo) obj;

      // snapshot the other list under its own lock so the two locks are never held together,
      // which could deadlock when a.equals(b) and b.equals(a) run at the same time
      List<DrillCondition> other;

      synchronized(info.drillConds) {
         other = new ArrayList<>(info.drillConds);
      }

      synchronized(drillConds) {
         return drillConds.equals(other);
      }
   }

   @Override
   public int hashCode() {
      synchronized(drillConds) {
         return drillConds.hashCode();
      }
   }

   /**
    * Get the component's binding as it was just before the first drill of this drill session, or
    * null when it was not recorded. A VSChartInfo for a chart, a VSCrosstabInfo for a crosstab.
    * Runtime only: never persisted, and lost when the state is restored from XML (undo).
    */
   public Object getBaseBinding() {
      return baseBinding;
   }

   /**
    * Record the binding to return to when the drill is cleared. The caller passes a private copy.
    */
   public void setBaseBinding(Object baseBinding) {
      this.baseBinding = baseBinding;
   }

   /**
    * True on the component the user drilled on (as opposed to the ones that followed it). Runtime
    * only. It decides which component's state marker is labelled.
    */
   public boolean isDrillTarget() {
      return drillTarget;
   }

   public void setDrillTarget(boolean drillTarget) {
      this.drillTarget = drillTarget;
   }

   /**
    * The drill filter info of a chart or crosstab, null for any other assembly.
    */
   public static DrillFilterInfo of(Assembly assembly) {
      if(assembly instanceof ChartVSAssembly) {
         return ((ChartVSAssembly) assembly).getChartInfo().getDrillFilterInfo();
      }

      if(assembly instanceof CrosstabVSAssembly) {
         return ((CrosstabVSAssemblyInfo) ((CrosstabVSAssembly) assembly).getInfo())
            .getDrillFilterInfo();
      }

      return null;
   }

   public DrillFilterInfo clone() {
      try {
         DrillFilterInfo obj = (DrillFilterInfo) super.clone();
         obj.drillConds = Tool.deepCloneSynchronizedList(drillConds, new ArrayList<>());
         obj.allConds = null;
         return obj;
      }
      catch(CloneNotSupportedException e) {
         return this;
      }
   }

   private class DrillCondition {
      String field;
      ConditionList conditions;

      public DrillCondition(String field, ConditionList conditions) {
         this.field = field;
         this.conditions = conditions;
      }

      @Override
      public boolean equals(Object obj) {
         if(this == obj) {
            return true;
         }

         if(!(obj instanceof DrillCondition)) {
            return false;
         }

         DrillCondition drill = (DrillCondition) obj;
         return Objects.equals(field, drill.field) && Objects.equals(conditions, drill.conditions);
      }

      @Override
      public int hashCode() {
         // ConditionList does not override hashCode, so use only its size to stay consistent
         // with its equals
         return Objects.hash(field, conditions == null ? 0 : conditions.getSize());
      }
   }

   /**
    * Merge two condition list to single.
    * @param cond1 @{link ConditionList} or <tt>null</tt>
    * @param cond2 @{link ConditionList} or <tt>null</tt>
    */
   private static ConditionList mergeConditionList(ConditionList cond1, ConditionList cond2) {
      List<ConditionList> list = new ArrayList<>();
      list.add(cond1);
      list.add(cond2);

      return ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
   }

   private List<DrillCondition> drillConds = Collections.synchronizedList(new ArrayList<>());
   private transient ConditionList allConds;
   private transient Object baseBinding;
   private transient boolean drillTarget;
}
