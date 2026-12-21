/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.filter.ConditionGroup;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.DateCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests the highlight rules of rich title runs against their drivers. Rules are evaluated on
 * working copies, so the stored rules never change.
 */
public final class RichTitleMatch {
   private RichTitleMatch() {
   }

   /**
    * Keeps on every run and box the name of its first matching rule, or null.
    */
   public static void match(RichTitle rt, VariableTable vars, Object querySandbox) {
      if(rt == null) {
         return;
      }

      for(TitleRun run : rt.getRuns()) {
         RunHighlightGroup group = run.getHighlightGroup();
         RunHighlight rule = group == null ? null :
            firstMatch(group, run.getDriverValue(), vars, querySandbox);
         run.setMatchName(rule == null ? null : rule.getName());
      }

      for(TitleCell cell : rt.getCells()) {
         CellBox box = cell.getBox();

         if(box != null) {
            RunHighlight rule = box.getHighlightGroup() == null ? null :
               firstMatch(box.getHighlightGroup(), box.getDriverValue(cell), vars, querySandbox);
            box.setMatchName(rule == null ? null : rule.getName());
         }
      }
   }

   /**
    * @return the first rule, top to bottom, that holds for the driver, or null.
    */
   public static RunHighlight firstMatch(RunHighlightGroup group, Object driver,
                                         VariableTable vars, Object querySandbox)
   {
      if(group == null || TitleRun.isEmptyValue(driver)) {
         return null;
      }

      VariableTable table = vars == null ? new VariableTable() : vars;

      for(RunHighlight rule : group.getRules()) {
         try {
            if(matches(rule, driver, table, querySandbox)) {
               return rule;
            }
         }
         catch(Exception ex) {
            LOG.debug("Rich title rule \"{}\" could not be tested", rule.getName(), ex);
         }
      }

      return null;
   }

   /**
    * @return the type the condition dialog offers for the driver.
    */
   public static String driverType(Object driver) {
      if(isNothing(driver) || driver instanceof Number || parseDouble(driver) != null) {
         return XSchema.DOUBLE;
      }

      if(driver instanceof java.util.Date) {
         return Tool.getDataType(driver.getClass());
      }

      return XSchema.STRING;
   }

   /**
    * @return the driver as text, or null when it is empty.
    */
   public static String driverText(Object driver) {
      return isNothing(driver) ? null : Tool.toString(driver);
   }

   private static boolean matches(RunHighlight rule, Object driver, VariableTable vars,
                                  Object querySandbox)
   {
      ConditionList stored = rule.getConditionGroup();

      if(stored == null || stored.getSize() == 0) {
         return false;
      }

      ConditionList copy = stored.clone();
      copy.replaceVariables(vars);
      String type = null;

      for(int i = 0; i < copy.getSize(); i++) {
         ConditionItem item = copy.getConditionItem(i);

         if(item == null) {
            continue;
         }

         XCondition condition = item.getXCondition();

         if(!isTestable(condition, querySandbox)) {
            return false;
         }

         if(type == null) {
            type = condition.getType();
         }
      }

      // no type to read the driver as
      if(type == null) {
         return false;
      }

      Object value = readDriver(driver, type);

      if(value == null) {
         return false;
      }

      MatchGroup group = new MatchGroup(copy, querySandbox);
      return !group.failed && group.evaluate(value);
   }

   // a condition one driver value can be tested against
   private static boolean isTestable(XCondition condition, Object querySandbox) {
      if(condition instanceof DateCondition) {
         return true;
      }

      // Top N and other table-wide conditions can't judge one value
      if(!(condition instanceof Condition) || ((Condition) condition).isIgnored()) {
         return false;
      }

      // expressions only run on an asset condition with a query sandbox
      boolean runsExpressions = condition instanceof AssetCondition && querySandbox != null;

      for(Object value : ((Condition) condition).getValues()) {
         // a field, or an expression that won't run, gives no threshold
         if(value instanceof DataRef || value instanceof ExpressionValue && !runsExpressions) {
            return false;
         }
      }

      return true;
   }

   // the driver read as the rule's type, or null when it can't be
   private static Object readDriver(Object driver, String type) {
      if(XSchema.isNumericType(type)) {
         Double number = parseDouble(driver);

         if(driver instanceof Number) {
            number = ((Number) driver).doubleValue();
         }

         if(number == null || number.isNaN() || number.isInfinite()) {
            return null;
         }

         // the shared comparison orders -0.0 below 0
         return number == 0.0 ? Double.valueOf(0.0) : number;
      }

      if(XSchema.isDateType(type)) {
         if(driver instanceof java.util.Date) {
            return driver;
         }

         if(driver instanceof String) {
            Object date = Tool.getData(type, ((String) driver).trim());
            return date instanceof java.util.Date ? date : null;
         }

         return null;
      }

      return Tool.toString(driver);
   }

   private static Double parseDouble(Object driver) {
      if(!(driver instanceof String)) {
         return null;
      }

      try {
         return Double.parseDouble(((String) driver).trim());
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   // null, blank, NaN or infinite
   private static boolean isNothing(Object driver) {
      return TitleRun.isEmptyValue(driver) ||
         driver instanceof String && ((String) driver).isBlank();
   }

   /**
    * Evaluates as a highlight does, and records an expression threshold that fails or gives
    * no value.
    */
   private static final class MatchGroup extends ConditionGroup {
      MatchGroup(ConditionList list, Object querySandbox) {
         super(0, list, querySandbox);
      }

      @Override
      protected void execExpressionValues(AssetCondition acond, AssetQuerySandbox box,
                                          DataRef attr, String type)
      {
         List<Integer> slots = new ArrayList<>();

         for(int i = 0; i < acond.getValueCount(); i++) {
            if(acond.getValue(i) instanceof ExpressionValue) {
               slots.add(i);
            }
         }

         try {
            super.execExpressionValues(acond, box, attr, type);
         }
         catch(RuntimeException ex) {
            failed = true;
            throw ex;
         }

         for(int i : slots) {
            Object value = acond.getValues().get(i);

            // an unset parameter gives the field itself
            if(value == null || value instanceof DataRef) {
               failed = true;
            }
         }
      }

      // set while the super constructor runs, so no initializer
      private boolean failed;
   }

   private static final Logger LOG = LoggerFactory.getLogger(RichTitleMatch.class);
}
