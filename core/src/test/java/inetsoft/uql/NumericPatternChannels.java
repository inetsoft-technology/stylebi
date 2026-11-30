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
package inetsoft.uql;

import inetsoft.report.composition.execution.PreAssetQuery;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.util.CoreTool;
import inetsoft.web.binding.drm.AttributeRefModel;
import inetsoft.web.composer.model.condition.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Bug #82491: builds a like, starting with or contains condition the way each entry channel
 * does - the condition dialog, a javascript expression value and a variable entered in the
 * prompt - so a test can check what the stored condition matches in sql, in memory and in
 * the mv.
 */
public final class NumericPatternChannels {
   private NumericPatternChannels() {
   }

   /**
    * The condition dialog OK: the value model goes through
    * {@link ConditionUtil#fromModelToConditionList}, as in the viewsheet condition dialog,
    * highlight and named group dialogs.
    */
   public static AssetCondition dialog(String type, int op, String value) throws Exception {
      return dialog(type, op, ConditionValueModel.VALUE, value);
   }

   /**
    * The condition dialog OK with a value model of the given type (VALUE or VARIABLE).
    */
   public static AssetCondition dialog(String type, int op, String valueType, Object value)
      throws Exception
   {
      AttributeRef ref = new AttributeRef(null, "col");
      ref.setDataType(type);
      AttributeRefModel field = new AttributeRefModel(ref);
      field.setDataType(type);

      ConditionValueModel valueModel = new ConditionValueModel();
      valueModel.setType(valueType);
      valueModel.setValue(value);

      ConditionModel model = new ConditionModel();
      model.setField(field);
      model.setOperation(op);
      model.setValues(new ConditionValueModel[] { valueModel });

      ConditionList list =
         ConditionUtil.fromModelToConditionList(new Object[] { model }, null, null, null);
      return (AssetCondition) list.getConditionItem(0).getXCondition();
   }

   /**
    * A javascript expression value whose script returns the result: the result is converted
    * by {@link PreAssetQuery#getScriptValue(Object, Condition)} and stored in the condition,
    * as for a pre-condition pushed to sql, a viewsheet condition and an mv condition.
    */
   public static AssetCondition expression(String type, int op, Object result) {
      AssetCondition cond = expressionCondition(type, op, "'" + result + "'");
      cond.setDynamicValue(0, PreAssetQuery.getScriptValue(result, cond), false);
      return cond;
   }

   /**
    * A condition whose value is the javascript expression, not evaluated yet.
    */
   public static AssetCondition expressionCondition(String type, int op, String script) {
      ExpressionValue eval = new ExpressionValue();
      eval.setExpression(script);
      eval.setType(ExpressionValue.JAVASCRIPT);
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();
      vals.add(eval);
      cond.setValues(vals);
      cond.setOperation(op);
      cond.setType(type);
      return cond;
   }

   /**
    * A variable $(p) the user did not declare, entered as text in the variable prompt: the
    * prompt converts the text with the variable type given by
    * {@link Condition#getAllVariables()} (as VariableInputDialogService does), and the
    * condition replaces the variable with the converted value.
    * @param dialogForm <code>true</code> for the user variable the condition dialog creates,
    *                   <code>false</code> for a "$(p)" string value.
    */
   public static Condition variable(String type, int op, String entered, boolean dialogForm)
      throws Exception
   {
      Condition cond;

      if(dialogForm) {
         cond = dialog(type, op, ConditionValueModel.VARIABLE, "$(p)");
      }
      else {
         cond = new AssetCondition();
         cond.setOperation(op);
         cond.setType(type);
         cond.addValue("$(p)");
      }

      VariableTable vars = new VariableTable();
      vars.put("p", CoreTool.getData(variableType(cond), entered, true));
      cond.replaceVariable(vars);
      return cond;
   }

   /**
    * The type of the variable p of the condition, used by the prompt to convert the text.
    */
   public static String variableType(Condition cond) {
      for(UserVariable var : cond.getAllVariables()) {
         if("p".equals(var.getName())) {
            return var.getTypeNode().getType();
         }
      }

      throw new IllegalStateException("no variable p in " + cond);
   }
}
