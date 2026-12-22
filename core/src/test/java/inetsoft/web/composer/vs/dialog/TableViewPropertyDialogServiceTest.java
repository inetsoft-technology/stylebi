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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SortRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.composer.model.vs.PaddingPaneModel;
import inetsoft.web.composer.model.vs.TableViewPropertyDialogModel;
import inetsoft.web.composer.model.vs.VSAssemblyScriptPaneModel;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSDialogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Insets;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Write-coordination wiring (2026-08-17-write-coordination-implementation.md, Phase 2): the
 * second full example beyond Gauge, chosen for structural diversity (embedded-table branching,
 * form/tip/flyover fields). The refusal logic itself is
 * {@link inetsoft.web.composer.vs.objects.controller.VSObjectPropertyServiceTest}'s job.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith(MockitoExtension.class)
@Tag("core")
class TableViewPropertyDialogServiceTest {
   @BeforeEach
   void setup() {
      service = new TableViewPropertyDialogService(vsObjectPropertyService, dialogService, engine);
   }

   @Test
   void forwardsTheModelsRevisionToEditObjectProperty() throws Exception {
      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
      when(tableAssembly.getVSAssemblyInfo()).thenReturn(new TableVSAssemblyInfo());

      TableViewPropertyDialogModel model = new TableViewPropertyDialogModel();
      model.setRevision(42);
      model.setVsAssemblyScriptPaneModel(
         VSAssemblyScriptPaneModel.builder().scriptEnabled(false).expression("").build());

      service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

      verify(vsObjectPropertyService).editObjectProperty(
         any(RuntimeViewsheet.class), any(TableVSAssemblyInfo.class), eq("Table1"),
         nullable(String.class), any(String.class), nullable(Principal.class),
         any(CommandDispatcher.class), eq(true), eq(42));
   }

   @Test
   void readSideAttachesTheCurrentWriteRevision() throws Exception {
      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(java.util.Optional.of(sandbox));
      when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
      when(tableAssembly.getVSAssemblyInfo()).thenReturn(new TableVSAssemblyInfo());
      when(rvs.getWriteRevision()).thenReturn(7);
      when(dialogService.getAssemblyPosition(any(), any())).thenReturn(new java.awt.Point(0, 0));
      when(dialogService.getAssemblySize(any(), any()))
         .thenReturn(new java.awt.Dimension(100, 100));

      TableViewPropertyDialogModel result =
         service.getTableViewPropertyDialogModel("Viewsheet1", "Table1", null);

      assertEquals(7, result.getRevision());
   }

   // ── maxRows / form+enableAdhoc validation (parity audit L7) ────────────────

   @Test
   void refusesANegativeMaxRows() throws Exception {
      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
      when(tableAssembly.getVSAssemblyInfo()).thenReturn(new TableVSAssemblyInfo());

      TableViewPropertyDialogModel model = new TableViewPropertyDialogModel();
      model.getTableViewGeneralPaneModel().setMaxRows(-1);
      model.setVsAssemblyScriptPaneModel(
         VSAssemblyScriptPaneModel.builder().scriptEnabled(false).expression("").build());

      Exception thrown = org.junit.jupiter.api.Assertions.assertThrows(
         IllegalArgumentException.class,
         () -> service.setTablePropertyModel(
            "Viewsheet1", "Table1", model, "", null, commandDispatcher));

      assertTrue(thrown.getMessage().contains("maxRows"));
      org.mockito.Mockito.verifyNoInteractions(vsObjectPropertyService);
   }

   @Test
   void refusesFormAndEnableAdhocBothTrue() throws Exception {
      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
      when(tableAssembly.getVSAssemblyInfo()).thenReturn(new TableVSAssemblyInfo());

      TableViewPropertyDialogModel model = new TableViewPropertyDialogModel();
      model.getTableAdvancedPaneModel().setForm(true);
      model.getTableAdvancedPaneModel().setEnableAdhoc(true);
      model.setVsAssemblyScriptPaneModel(
         VSAssemblyScriptPaneModel.builder().scriptEnabled(false).expression("").build());

      Exception thrown = org.junit.jupiter.api.Assertions.assertThrows(
         IllegalArgumentException.class,
         () -> service.setTablePropertyModel(
            "Viewsheet1", "Table1", model, "", null, commandDispatcher));

      assertTrue(thrown.getMessage().contains("form"));
      assertTrue(thrown.getMessage().contains("enableAdhoc"));
      org.mockito.Mockito.verifyNoInteractions(vsObjectPropertyService);
   }

   @Test
   void acceptsFormAloneWithoutEnableAdhoc() throws Exception {
      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
      when(tableAssembly.getVSAssemblyInfo()).thenReturn(new TableVSAssemblyInfo());

      TableViewPropertyDialogModel model = new TableViewPropertyDialogModel();
      model.getTableAdvancedPaneModel().setForm(true);
      model.getTableAdvancedPaneModel().setEnableAdhoc(false);
      model.setVsAssemblyScriptPaneModel(
         VSAssemblyScriptPaneModel.builder().scriptEnabled(false).expression("").build());

      service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

      verify(vsObjectPropertyService).editObjectProperty(
         any(RuntimeViewsheet.class), any(TableVSAssemblyInfo.class), eq("Table1"),
         nullable(String.class), any(String.class), nullable(Principal.class),
         any(CommandDispatcher.class), eq(true), any());
   }

   // ── hidden columns survive property writes (Bug #79013) ────────────────────

   @Test
   void nonFormWriteKeepsHiddenColumns() throws Exception {
      TableVSAssemblyInfo written = writeWith(false, false);

      assertEquals(1, written.getHiddenColumns().getAttributeCount());
      assertEquals("Company", written.getHiddenColumns().getAttribute(0).getName());
      assertEquals(1, written.getColumnSelection().getAttributeCount());
   }

   @Test
   void formToNonFormWriteStillClearsHiddenColumns() throws Exception {
      TableVSAssemblyInfo written = writeWith(true, false);

      assertEquals(0, written.getHiddenColumns().getAttributeCount());
   }

   @Test
   void formToFormWriteKeepsHiddenColumns() throws Exception {
      TableVSAssemblyInfo written = writeWith(true, true);

      assertEquals(1, written.getHiddenColumns().getAttributeCount());
   }

   @Test
   void formToNonFormWriteDropsSortOnClearedHiddenColumnOnly() throws Exception {
      TableVSAssemblyInfo written = writeWith(true, false);

      assertEquals(1, written.getSortInfo().getSortCount());
      assertEquals("Category", written.getSortInfo().getSort(0).getName());
   }

   @Test
   void nonFormWriteKeepsSortOnHiddenColumn() throws Exception {
      TableVSAssemblyInfo written = writeWith(false, false);

      assertEquals(2, written.getSortInfo().getSortCount());
   }

   private TableVSAssemblyInfo writeWith(boolean oldForm, boolean newForm) throws Exception {
      TableVSAssemblyInfo info = new TableVSAssemblyInfo();
      info.setFormValue(oldForm);
      ColumnSelection shown = new ColumnSelection();
      shown.addAttribute(new ColumnRef(new AttributeRef(null, "Category")));
      info.setColumnSelection(shown);
      ColumnSelection hidden = new ColumnSelection();
      hidden.addAttribute(new ColumnRef(new AttributeRef(null, "Company")));
      info.setHiddenColumns(hidden);
      info.getSortInfo().addSort(new SortRef(new AttributeRef(null, "Company")));
      info.getSortInfo().addSort(new SortRef(new AttributeRef(null, "Category")));

      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
      when(tableAssembly.getVSAssemblyInfo()).thenReturn(info);

      TableViewPropertyDialogModel model = new TableViewPropertyDialogModel();
      model.getTableAdvancedPaneModel().setForm(newForm);
      model.setVsAssemblyScriptPaneModel(
         VSAssemblyScriptPaneModel.builder().scriptEnabled(false).expression("").build());

      service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

      org.mockito.ArgumentCaptor<TableVSAssemblyInfo> captor =
         org.mockito.ArgumentCaptor.forClass(TableVSAssemblyInfo.class);
      verify(vsObjectPropertyService).editObjectProperty(
         any(RuntimeViewsheet.class), captor.capture(), eq("Table1"),
         nullable(String.class), any(String.class), nullable(Principal.class),
         any(CommandDispatcher.class), eq(true), any());
      return captor.getValue();
   }

   /**
    * Fix-round regression coverage for the cell-padding apply guard in
    * {@link TableViewPropertyDialogService#setTablePropertyModel}. An unmarked table has no stored
    * cell padding (getCellPadding() == null), but the pane always round-trips 0/0/0/0 for an
    * untouched stepper group; the guard must treat that as "no edit" rather than pinning the USER
    * tier on every save.
    */
   @Nested
   class CellPaddingApplyGuard {
      @BeforeEach
      void stubTable() throws Exception {
         when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
         when(rvs.getViewsheet()).thenReturn(viewsheet);
         when(viewsheet.getAssembly(anyString())).thenReturn(tableAssembly);
         when(tableAssembly.getVSAssemblyInfo()).thenReturn(tableVSAssemblyInfoSpy);
      }

      // Case 1: an unmarked table (no stored cell padding), pane left at 0/0/0/0. Before the fix,
      // Insets(0,0,0,0).equals(null) is false, so the guard always saw "changed" and pinned the
      // USER tier on every save, even when the author never touched a padding field.
      @Test
      public void unmarkedTableWithUntouchedPaneStaysUnopinionated() throws Exception {
         assertNull(tableVSAssemblyInfoSpy.getCellPadding(), "precondition: unmarked table has no stored padding");

         TableViewPropertyDialogModel model = modelWithCellPadding(0, 0, 0, 0, null);
         service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

         TableVSAssemblyInfo applied = captureAppliedInfo();
         assertFalse(applied.isUserCellPadding(), "an untouched pane must not pin the USER tier");
         assertNull(applied.getCellPadding());
      }

      // Case 2: an unmarked table, pane edited to a real value. This must still mark the USER tier -
      // the fix must not swallow genuine edits along with the false-positive zero case.
      @Test
      public void unmarkedTableWithEditedPaneMarksTheUserTier() throws Exception {
         TableViewPropertyDialogModel model = modelWithCellPadding(2, 3, 4, 5, null);
         service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

         TableVSAssemblyInfo applied = captureAppliedInfo();
         assertTrue(applied.isUserCellPadding());
         assertEquals(new Insets(2, 3, 4, 5), applied.getCellPadding());
      }

      // an unmarked table carrying an author padding, pane set back to 0/0/0/0. The load side shows 0
      // for "none", so zeros must clear the author value rather than pin a zero inset that overrides
      // the stylesheet's own cell gutter.
      @Test
      public void unmarkedTableSetBackToZeroClearsTheUserTier() throws Exception {
         tableVSAssemblyInfoSpy.setCellPadding(new Insets(2, 3, 4, 5), CompositeValue.Type.USER);

         TableViewPropertyDialogModel model = modelWithCellPadding(0, 0, 0, 0, null);
         service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

         TableVSAssemblyInfo applied = captureAppliedInfo();
         assertFalse(applied.isUserCellPadding());
         assertNull(applied.getCellPadding());
      }

      // Case 3, the regression this guard protects against, is covered separately in
      // inetsoft.uql.viewsheet.internal.TableCellPaddingApplyRegressionTest: seedChromeDefaults is
      // protected and only reachable from TableVSAssemblyInfo's own package, but its precondition -
      // an unmarked table left with no user opinion - is exactly what this case proves the apply
      // guard produces.

      // the re-tick: a marked table whose seed stood still under an author padding
      @Test
      public void followingTheDensityAgainReseedsTheCurrentTier() throws Exception {
         SreeEnv.setProperty("viewsheet.density", "comfortable");
         tableVSAssemblyInfoSpy.setVizMark(VizMark.MODERN_LIGHT);
         tableVSAssemblyInfoSpy.setCellPadding(new Insets(4, 6, 4, 6), CompositeValue.Type.DEFAULT);
         tableVSAssemblyInfoSpy.setCellPadding(new Insets(10, 6, 10, 6), CompositeValue.Type.USER);

         TableViewPropertyDialogModel model = modelWithCellPadding(10, 6, 10, 6, true);
         service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

         TableVSAssemblyInfo applied = captureAppliedInfo();
         assertFalse(applied.isUserCellPadding());
         assertEquals(new Insets(6, 8, 6, 8), applied.getCellPadding());
      }

      // OK on a table already following re-seeds it too, as the card inset does
      @Test
      public void followingTableIsReseededOnOk() throws Exception {
         SreeEnv.setProperty("viewsheet.density", "dense");
         tableVSAssemblyInfoSpy.setVizMark(VizMark.MODERN_LIGHT);
         tableVSAssemblyInfoSpy.setCellPadding(new Insets(6, 8, 6, 8), CompositeValue.Type.DEFAULT);

         TableViewPropertyDialogModel model = modelWithCellPadding(6, 8, 6, 8, true);
         service.setTablePropertyModel("Viewsheet1", "Table1", model, "", null, commandDispatcher);

         assertEquals(new Insets(3, 4, 3, 4), captureAppliedInfo().getCellPadding());
      }

      @AfterEach
      public void reset() {
         SreeEnv.setProperty("viewsheet.density", null);
      }

      private static TableViewPropertyDialogModel modelWithCellPadding(
         int top, int left, int bottom, int right, Boolean followsDefault)
      {
         TableViewPropertyDialogModel model = new TableViewPropertyDialogModel();
         PaddingPaneModel cellPaddingPaneModel =
            model.getTableViewGeneralPaneModel().getCellPaddingPaneModel();
         cellPaddingPaneModel.setTop(top);
         cellPaddingPaneModel.setLeft(left);
         cellPaddingPaneModel.setBottom(bottom);
         cellPaddingPaneModel.setRight(right);
         cellPaddingPaneModel.setFollowsDefault(followsDefault);
         return model;
      }

      private TableVSAssemblyInfo captureAppliedInfo() throws Exception {
         ArgumentCaptor<VSAssemblyInfo> infoCaptor = ArgumentCaptor.forClass(VSAssemblyInfo.class);
         verify(vsObjectPropertyService).editObjectProperty(
            any(RuntimeViewsheet.class), infoCaptor.capture(), eq("Table1"), any(),
            any(), nullable(Principal.class), any(CommandDispatcher.class), anyBoolean(),
            nullable(Integer.class));
         return (TableVSAssemblyInfo) infoCaptor.getValue();
      }

      @Spy TableVSAssemblyInfo tableVSAssemblyInfoSpy = new TableVSAssemblyInfo();
   }

   @Mock VSObjectPropertyService vsObjectPropertyService;
   @Mock VSDialogService dialogService;
   @Mock ViewsheetService engine;
   @Mock CommandDispatcher commandDispatcher;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock TableVSAssembly tableAssembly;
   @Mock inetsoft.report.composition.execution.ViewsheetSandbox sandbox;

   private TableViewPropertyDialogService service;
}
