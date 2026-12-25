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
package inetsoft.web.wiz.service;

import inetsoft.report.composition.execution.VSAQuery;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.AbstractTableAssembly;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.wiz.model.*;
import inetsoft.web.wiz.model.VisualizationConditionModel.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83905: a filter that carries aggregate conditions is pushed to the base worksheet by
 * pushAggregationToWorksheet instead of applyConditionModel, and that path never evaluated the
 * EXPRESSION operands of its base leaves. A script that does not compile was applied with the call
 * reporting "Filter applied", and one evaluating to NaN gave no warning. The aggregate path must
 * refuse and warn exactly like the base-only path.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceFilterAggregateExpressionCheckTest {
   private static ColumnSelection cols() {
      ColumnSelection sel = new ColumnSelection();
      add(sel, "PRODUCT_NAME", XSchema.STRING);
      add(sel, "NUMBER_INSTOCK", XSchema.INTEGER);
      add(sel, "PRICE", XSchema.DOUBLE);
      return sel;
   }

   private static void add(ColumnSelection sel, String name, String type) {
      ColumnRef col = new ColumnRef(new AttributeRef(null, name));
      col.setDataType(type);
      sel.addAttribute(col);
   }

   private static VisualizationConditionModel model(String expression) {
      ConditionNode base = new ConditionLeaf(null, new ConditionSpec("NUMBER_INSTOCK", null, null,
         null, null, false, "GREATER_THAN", null,
         List.of(new ValueSpec("EXPRESSION", expression, null))));
      ConditionNode aggregate = new ConditionLeaf(null, new ConditionSpec("PRICE", "Sum", null,
         null, null, false, "GREATER_THAN", null, List.of(new ValueSpec("VALUE", 10, null))));
      VisualizationConditionModel model = new VisualizationConditionModel();
      model.setBaseConditions(List.of(base));
      model.setAggregateConditions(List.of(aggregate));
      return model;
   }

   private static CreateViewsheetResult.FlatBinding binding() {
      MeasureFieldInfo measure = new MeasureFieldInfo();
      measure.setField("PRICE");
      measure.setAggregateFormula("Sum");
      return new CreateViewsheetResult.FlatBinding(List.of(), List.of(measure), null);
   }

   private static AbstractTableAssembly table() {
      AbstractTableAssembly table = Mockito.mock(AbstractTableAssembly.class);
      ColumnSelection sel = cols();
      when(table.getColumnSelection(false)).thenReturn(sel);
      return table;
   }

   private static WizVsService service() {
      return new WizVsService(null, null, null, null, null, null);
   }

   private static ViewsheetSandbox box() {
      return Mockito.mock(ViewsheetSandbox.class, Mockito.RETURNS_DEEP_STUBS);
   }

   @Test
   void expressionThatDoesNotCompileIsRefusedBeforeTheTableChanges() {
      AbstractTableAssembly table = table();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service().pushAggregationToWorksheet(binding(), model("1 +* 2"), table,
            new ArrayList<>(), box(), (exp, b) -> {
               throw new Exception("Script error: unexpected token");
            }));

      assertTrue(e.getMessage().contains("NUMBER_INSTOCK"), e.getMessage());
      assertTrue(e.getMessage().contains("1 +* 2"), e.getMessage());
      assertTrue(e.getMessage().contains("does not compile"), e.getMessage());
      verify(table, never()).setAggregateInfo(any());
      verify(table, never()).setAggregate(anyBoolean());
      verify(table, never()).setColumnSelection(any(), anyBoolean());
      verify(table, never()).setPreConditionList(any());
      verify(table, never()).setPostConditionList(any());
   }

   @Test
   void expressionThatEvaluatesToNaNIsAWarning() {
      List<ApplyWarning> warnings = new ArrayList<>();
      AbstractTableAssembly table = table();

      service().pushAggregationToWorksheet(binding(), model("NaN"), table, warnings, box(),
         // The script engine hands NaN back as null, the shape the base-path test uses too.
         (exp, b) -> new VSAQuery.ExpressionResult(null, null));

      assertEquals(1, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).getReason().contains("NUMBER_INSTOCK"));
      assertTrue(warnings.get(0).getReason().contains("NaN"));
      assertTrue(warnings.get(0).getReason().contains("no value"));
      verify(table).setPreConditionList(any());
      verify(table).setPostConditionList(any());
   }

   @Test
   void expressionThatEvaluatesIsAppliedSilently() {
      List<ApplyWarning> warnings = new ArrayList<>();
      AbstractTableAssembly table = table();

      service().pushAggregationToWorksheet(binding(), model("10 + 5"), table, warnings, box(),
         (exp, b) -> new VSAQuery.ExpressionResult(null, 15));

      assertTrue(warnings.isEmpty(), warnings.toString());
      verify(table).setPreConditionList(argThat(list -> list != null && !list.isEmpty()));
      verify(table).setPostConditionList(argThat(list -> list != null && !list.isEmpty()));
   }
}
