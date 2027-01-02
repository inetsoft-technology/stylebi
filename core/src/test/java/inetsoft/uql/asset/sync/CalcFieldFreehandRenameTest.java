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
package inetsoft.uql.asset.sync;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.ThreadContext;
import inetsoft.web.binding.controller.*;
import inetsoft.web.binding.drm.CalculateRefModel;
import inetsoft.web.binding.event.ModifyCalculateFieldEvent;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.ComposerVSTableService;
import inetsoft.web.composer.vs.objects.event.ConvertToFreehandTableEvent;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.controller.VSRefreshController;
import inetsoft.web.viewsheet.handler.crosstab.CrosstabDrillHandler;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #86287: a freehand table converted from a crosstab holds a summary of a calculated field as
 * Sum(CF) in the value of its cell, or CF in the formula for the second column of an aggregate,
 * and a rename of the calculated field must reach both.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class CalcFieldFreehandRenameTest extends RenameTestSupport {
   @Autowired
   private ViewsheetService viewsheetService;
   private Principal oldPrincipal;
   private Principal principal;

   @BeforeEach
   void setUpPrincipal() {
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(new IdentityID(XPrincipal.SYSTEM, ORG), null, false);
      ThreadContext.setPrincipal(principal);
   }

   @AfterEach
   void restorePrincipal() {
      ThreadContext.setPrincipal(oldPrincipal);
   }

   // the event names the calc table or not, as the two passes of the rename differ by it
   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "CF     |     | Sum         | Sum(CFnew)/Sum",
      "CF     |     | Max         | Max(CFnew)/Max",
      "amount | CF  | Correlation | amount/Correlation(CFnew)",
      "CF     | qty | Correlation | CFnew/Correlation(qty)",
      "CF     | CF  | Covariance  | CFnew/Covariance(CFnew)" })
   void convertedCrosstabKeepsValues(String column, String second, String formula,
                                     String expected) throws Exception
   {
      for(boolean named : new boolean[] { true, false }) {
         for(boolean totals : new boolean[] { false, true }) {
            Viewsheet vs = crosstab(worksheet("ws", "T"), "region", column, formula, second);
            VSCrosstabInfo info = ((CrosstabVSAssembly) vs.getAssembly("X")).getVSCrosstabInfo();
            info.setRowTotalVisibleValue(totals + "");
            info.setColTotalVisibleValue(totals + "");

            run(vs, layout -> {}, (rvs, vsId, box) -> {
               String before = data(box);
               rename(rvs, vsId, "CFnew", false, named);

               assertTrue(cells(rvs).contains(expected), cells(rvs)::toString);
               assertFalse(cells(rvs).stream().anyMatch(
                  cell -> cell.matches(".*\\bCF\\b.*")), cells(rvs)::toString);
               assertEquals(before, data(box));
            });
         }
      }
   }

   @Test
   void percentageFormula() throws Exception {
      Viewsheet vs = crosstab(worksheet("ws", "T"), "region", "CF", "Sum", null);

      run(vs, layout -> summary(layout, "Sum(CF)").setFormula("Sum<4>"), (rvs, vsId, box) -> {
         String before = data(box);
         rename(rvs, vsId, "CFnew", false, true);

         assertTrue(cells(rvs).contains("Sum(CFnew)/Sum<4>"), cells(rvs)::toString);
         assertEquals(before, data(box));
      });
   }

   // the new name looks like the aggregate cell, which must not be wrapped a second time
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void renamedToAggregateOfOldName(boolean named) throws Exception {
      Viewsheet vs = crosstab(worksheet("ws", "T"), "CF", "amount", "Sum", null);

      run(vs, layout -> {}, (rvs, vsId, box) -> {
         String before = data(box);
         rename(rvs, vsId, "Sum(CF)", false, named);

         assertTrue(cells(rvs).contains("Sum(CF)/null"), cells(rvs)::toString);
         assertFalse(cells(rvs).toString().contains("Sum(Sum(CF))"), cells(rvs)::toString);
         assertEquals(before, data(box));
      });
   }

   // a real column of the name of the cell is read first
   @Test
   void realColumnIsKept() throws Exception {
      AssetEntry ws = worksheet("ws", new Object[][] { { "region", "amount", "Sum(CF)" },
                                                       { "E", 1, 100 }, { "E", 7, 200 },
                                                       { "W", 10, 5 } }, "T");
      Viewsheet vs = new Viewsheet(ws);
      addCalc(vs, "CF", "field['amount'] * 2", true);
      addCalcTable(vs, "X", table("T"), "Sum(CF)", "Sum");

      run(vs, null, (rvs, vsId, box) -> {
         String before = data(box);
         rename(rvs, vsId, "CFnew", false, true);

         assertTrue(cells(rvs).contains("Sum(CF)/Sum"), cells(rvs)::toString);
         assertEquals(before, data(box));
      });
   }

   // the calc type change drops the cells that still have the old name, so they are renamed first
   @Test
   void renamedAndCalcTypeChanged() throws Exception {
      Viewsheet vs = crosstab(worksheet("ws", "T"), "CF", "amount", "Sum", null);

      run(vs, layout -> {}, (rvs, vsId, box) -> {
         rename(rvs, vsId, "CFnew", true, true);

         assertTrue(cells(rvs).contains("CFnew/null"), cells(rvs)::toString);
      });
   }

   private interface Check {
      void run(RuntimeViewsheet rvs, String vsId, ViewsheetSandbox box) throws Exception;
   }

   /**
    * Open the dashboard, convert the crosstab to a freehand table if there is a change of its
    * layout, and check it.
    */
   private void run(Viewsheet vs, java.util.function.Consumer<TableLayout> change, Check check)
      throws Exception
   {
      AssetEntry entry = viewsheet("vs", vs);
      String vsId = viewsheetService.openViewsheet(entry, principal, false);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();

         if(change != null) {
            box.getData("X");
            ConvertToFreehandTableEvent event = new ConvertToFreehandTableEvent();
            event.setName("X");
            new ComposerVSTableService(
               mock(CoreLifecycleService.class), mock(VSObjectTreeService.class),
               mock(VSObjectModelFactoryService.class), mock(VSBindingService.class), repository,
               viewsheetService, mock(CrosstabDrillHandler.class),
               mock(VSAssemblyInfoHandler.class))
               .convertToFreehandTable(vsId, event, principal, "", mock(CommandDispatcher.class));
            change.accept(((CalcTableVSAssembly) rvs.getViewsheet().getAssembly("X"))
                             .getTableLayout());
         }

         check.run(rvs, vsId, box);
      }
      finally {
         viewsheetService.closeViewsheet(vsId, principal);
      }
   }

   private void rename(RuntimeViewsheet rvs, String vsId, String name, boolean toAggregate,
                       boolean named) throws Exception
   {
      String expression = toAggregate ? "field['Sum(amount)'] * 2" : "field['amount'] * 2";
      CalculateRefModel model = mock(CalculateRefModel.class);
      when(model.createDataRef()).thenReturn(calc(name, expression, !toAggregate));
      ModifyCalculateFieldEvent event = mock(ModifyCalculateFieldEvent.class);
      when(event.calculateRef()).thenReturn(model);
      when(event.tableName()).thenReturn("T");
      when(event.refName()).thenReturn("CF");
      when(event.name()).thenReturn(named ? "X" : null);
      new ModifyCalculateFieldService(
         mock(VSBindingService.class), mock(VSBindingTreeControllerServiceProxy.class),
         mock(VSChartHandler.class), mock(XRepository.class), mock(VSWizardBindingHandler.class),
         mock(VSRefreshController.class), viewsheetService, mock(VSAssemblyInfoHandler.class),
         mock(DataSourceRegistry.class), mock(QueryManagerService.class))
         .modifyCalculateField(vsId, event, principal, mock(CommandDispatcher.class), "");
   }

   private static CalculateRef calc(String name, String expression, boolean detail) {
      ExpressionRef ref = new ExpressionRef(null, name);
      ref.setExpression(expression);
      ref.setDataType(XSchema.DOUBLE);
      CalculateRef calc = new CalculateRef(detail);
      calc.setDataRef(ref);
      calc.setName(name);
      calc.setSQL(false);
      return calc;
   }

   private static void addCalc(Viewsheet vs, String name, String expression, boolean detail) {
      vs.addCalcField("T", calc(name, expression, detail));
   }

   private static Viewsheet crosstab(AssetEntry ws, String row, String column, String formula,
                                     String second)
   {
      Viewsheet vs = new Viewsheet(ws);
      addCalc(vs, "CF", "field['amount'] * 2", true);
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "X");
      crosstab.setSourceInfo(table("T"));
      VSDimensionRef dimension = new VSDimensionRef(new ColumnRef(new AttributeRef(null, row)));
      dimension.setGroupColumnValue(row);
      VSAggregateRef aggregate = new VSAggregateRef();
      aggregate.setColumnValue(column);
      aggregate.setFormulaValue(formula);

      if(second != null) {
         aggregate.setSecondaryColumnValue(second);
      }

      crosstab.getVSCrosstabInfo().setDesignRowHeaders(new DataRef[] { dimension });
      crosstab.getVSCrosstabInfo().setDesignAggregates(new DataRef[] { aggregate });
      vs.addAssembly(crosstab);
      return vs;
   }

   private static TableCellBinding summary(TableLayout layout, String value) {
      return inetsoft.report.LayoutTool.getTableCellBindings(layout, 0).stream()
         .filter(cell -> value.equals(cell.getValue()))
         .findFirst().orElseThrow();
   }

   // the value and formula of every cell bound to a column
   private static List<String> cells(RuntimeViewsheet rvs) {
      CalcTableVSAssembly calc = (CalcTableVSAssembly) rvs.getViewsheet().getAssembly("X");
      return inetsoft.report.LayoutTool.getTableCellBindings(calc.getTableLayout(), 0).stream()
         .map(cell -> cell.getValue() + "/" + cell.getFormula())
         .toList();
   }

   private static String data(ViewsheetSandbox box) throws Exception {
      box.resetDataMap("X");
      TableLens lens = (TableLens) box.getData("X");
      lens.moreRows(Integer.MAX_VALUE);
      StringBuilder data = new StringBuilder();

      for(int r = 0; r < lens.getRowCount(); r++) {
         for(int c = 0; c < lens.getColCount(); c++) {
            data.append(lens.getObject(r, c)).append('|');
         }

         data.append("; ");
      }

      return data.toString();
   }
}
