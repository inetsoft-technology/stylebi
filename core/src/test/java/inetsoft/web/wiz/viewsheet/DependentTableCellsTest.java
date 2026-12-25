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
package inetsoft.web.wiz.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.viewsheet.CalculateRef;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.viewsheet.command.LoadTableDataCommand;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.wiz.pairing.WizAgentTestSupport;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82590: binding the aggregates an aggregate calc field reads on one assembly changes the
 * result of another assembly that shows the calc field, which the native edit does not load. The
 * selector names exactly those assemblies.
 */
@WizAgentTestSupport
class DependentTableCellsTest {
   private static final String TABLE = "Orders";

   private static VSAggregateRef aggregate(DataRef ref) {
      VSAggregateRef agg = new VSAggregateRef();
      agg.setDataRef(ref);
      agg.setColumnValue(ref.getName());
      agg.setFormula(AggregateFormula.SUM);
      return agg;
   }

   private static CalculateRef aggregateCalc(String name) {
      ExpressionRef expr = new ExpressionRef();
      expr.setName(name);
      expr.setExpression("field['Sum(Total)'] * 2");
      CalculateRef calc = new CalculateRef(false);
      calc.setDataRef(expr);
      return calc;
   }

   private static CrosstabVSAssembly crosstab(Viewsheet vs, String name, DataRef measure) {
      CrosstabVSAssembly cross = new CrosstabVSAssembly(vs, name);
      cross.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, TABLE));
      cross.getVSCrosstabInfo().setDesignAggregates(new DataRef[] { aggregate(measure) });
      vs.addAssembly(cross);
      return cross;
   }

   private static AttributeRef plain(String column) {
      AttributeRef attr = new AttributeRef(null, column);
      attr.setDataType("double");
      return attr;
   }

   private static List<String> dependents(Viewsheet vs, Set<String> loaded) {
      return DependentTableCells.dependents(mock(RuntimeViewsheet.class), vs, loaded);
   }

   @Test
   void namesTheTableShowingAnAggregateCalcFieldButNotOneWithPlainAggregates() {
      Viewsheet vs = new Viewsheet();
      crosstab(vs, "StepA", aggregateCalc("Ratio"));
      crosstab(vs, "StepB", plain("Total"));

      assertEquals(List.of("StepA"), dependents(vs, Set.of()));
   }

   @Test
   void aCalcFieldBasedOnDetailIsNotADependent() {
      Viewsheet vs = new Viewsheet();
      CalculateRef detail = aggregateCalc("Row");
      CalculateRef onDetail = new CalculateRef(true);
      onDetail.setDataRef(detail.getDataRef());
      crosstab(vs, "StepA", onDetail);

      assertTrue(dependents(vs, Set.of()).isEmpty());
   }

   @Test
   void skipsATableTheMutationAlreadyLoaded() {
      Viewsheet vs = new Viewsheet();
      crosstab(vs, "StepA", aggregateCalc("Ratio"));
      crosstab(vs, "StepC", aggregateCalc("Ratio2"));

      assertEquals(List.of("StepC"), dependents(vs, Set.of("StepA")));
   }

   @Test
   void skipsAHiddenTableInRuntimeMode() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.isRuntime()).thenReturn(true);
      Viewsheet vs = new Viewsheet();
      CrosstabVSAssembly hidden = crosstab(vs, "StepA", aggregateCalc("Ratio"));
      hidden.getVSAssemblyInfo().setVisible("false");

      assertTrue(DependentTableCells.dependents(rvs, vs, Set.of()).isEmpty());
   }

   @Test
   void producesNothingWithoutASandbox() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = new Viewsheet();
      crosstab(vs, "StepA", aggregateCalc("Ratio"));
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(java.util.Optional.empty());
      List<CommandDispatcher.Command> produced = new ArrayList<>();

      DependentTableCells.produce(rvs, null, produced);

      assertTrue(produced.stream().noneMatch(c -> c.getCommand() instanceof LoadTableDataCommand));
   }
}
