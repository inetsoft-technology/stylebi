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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.dialog.VSConditionDialogService;
import inetsoft.web.composer.model.condition.*;
import inetsoft.web.composer.model.vs.VSConditionDialogModel;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.uql.XCondition;
import inetsoft.uql.ConditionList;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.MessageException;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.viewsheet.internal.DataVSAssemblyInfo;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@MockitoSettings(strictness = Strictness.LENIENT)
@Tag("core")
class VSConditionDialogServiceTest {

   @BeforeEach
   void setup() throws Exception {
      service = new VSConditionDialogService(dataRefModelFactoryService, vsAssemblyInfoHandler, viewsheetEngine, dataSourceRegistry,
                                             mock(QueryManagerService.class));
   }

   @Test
   void outputVSAssemblyGetModelWorks() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);

      TextVSAssemblyInfo infoSpy = spy(new TextVSAssemblyInfo());
      TextVSAssembly textVSAssembly = spy(new TextVSAssembly());
      when(textVSAssembly.getVSAssemblyInfo()).thenReturn(infoSpy);
      when(infoSpy.getBindingInfo()).thenReturn(bindingInfo);
      when(bindingInfo.getTableName()).thenReturn("TableName");

      when(viewsheet.getAssembly(anyString())).thenReturn(textVSAssembly);
      when(viewsheet.getBaseWorksheet()).thenReturn(null);

      service.getModel("Viewsheet1", "TextAssembly", null);

      verify(infoSpy).getPreConditionList();
   }

   @Test
   void whenBindingInfoNull() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);

      TextVSAssemblyInfo infoSpy = spy(new TextVSAssemblyInfo());
      TextVSAssembly textVSAssembly = spy(new TextVSAssembly());
      when(textVSAssembly.getVSAssemblyInfo()).thenReturn(infoSpy);
      when(infoSpy.getBindingInfo()).thenReturn(null);

      when(viewsheet.getAssembly(anyString())).thenReturn(textVSAssembly);
      when(viewsheet.getBaseWorksheet()).thenReturn(null);

      service.getModel("Viewsheet1", "TextAssembly", null);

      verify(infoSpy).getPreConditionList();
   }

   // Bug #82270: the viewsheet condition dialog refuses a text operator on a number column,
   // and carries an already stored one through
   @Test
   void setModelRefusesTextOperatorOnNumberColumn() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      TableVSAssembly table = new TableVSAssembly();
      when(viewsheet.getAssembly(anyString())).thenReturn(table);

      ColumnRef col = new ColumnRef(new AttributeRef(null, "PRICE"));
      col.setDataType(XSchema.DOUBLE);
      ConditionModel condition = new ConditionModel();
      condition.setField(new ColumnRefModel(col));
      condition.setOperation(XCondition.STARTING_WITH);
      ConditionValueModel value = new ConditionValueModel();
      value.setType(ConditionValueModel.VALUE);
      value.setValue("1");
      condition.setValues(new ConditionValueModel[] { value });
      VSConditionDialogModel model = new VSConditionDialogModel();
      model.setConditionList(new Object[] { condition });

      assertThrows(MessageException.class, () ->
         service.setModel("Viewsheet1", "Table1", model, null, null, null));
      verify(vsAssemblyInfoHandler, never()).apply(
         any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
         any(), any(), any(), any(), any());

      // the same condition already stored on the table is carried through
      ConditionList stored = ConditionUtil.fromModelToConditionList(
         model.getConditionList(), null, null, null);
      ((DataVSAssemblyInfo) table.getVSAssemblyInfo()).setPreConditionList(stored);
      service.setModel("Viewsheet1", "Table1", model, null, null, null);
      verify(vsAssemblyInfoHandler).apply(
         any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
         any(), any(), any(), any(), any());
   }

   // Bug #82270: a legacy item (kept as text in the stored xml, e.g. "1" or a {ts ...}
   // literal) must still pass when the dialog sends its model back, whose value is converted
   // to the column type, also next to an unrelated added item; a changed or new item is refused
   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "double|1", "double|1.50", "timeInstant|{ts '2001-01-01 00:00:00'}",
      "date|{d '2001-01-01'}", "time|{t '13:45:30'}", "integer|1"
   })
   void setModelCarriesLegacyTextOperatorThrough(String type, String storedText)
      throws Exception
   {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      TableVSAssembly table = new TableVSAssembly();
      when(viewsheet.getAssembly(anyString())).thenReturn(table);

      // the stored legacy condition: the value is text, as in the imported xml
      AssetCondition legacy = new AssetCondition();
      legacy.setValues(new ArrayList<>(List.of(storedText)));
      legacy.setOperation(XCondition.STARTING_WITH);
      legacy.setType(type);
      ConditionList stored = new ConditionList();
      stored.append(new ConditionItem(new AttributeRef(null, "COL"), legacy, 0));
      ((DataVSAssemblyInfo) table.getVSAssemblyInfo()).setPreConditionList(stored);

      ConditionModel legacyModel = legacyModel(type, storedText);
      VSConditionDialogModel unchanged = new VSConditionDialogModel();
      unchanged.setConditionList(new Object[] { legacyModel });
      service.setModel("Viewsheet1", "Table1", unchanged, null, null, null);
      verify(vsAssemblyInfoHandler, times(1)).apply(
         any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
         any(), any(), any(), any(), any());

      // plus an unrelated item
      ColumnRef id = new ColumnRef(new AttributeRef(null, "ORDER_ID"));
      id.setDataType(XSchema.INTEGER);
      ConditionModel idModel = new ConditionModel();
      idModel.setField(new ColumnRefModel(id));
      idModel.setOperation(XCondition.GREATER_THAN);
      ConditionValueModel zero = new ConditionValueModel();
      zero.setType(ConditionValueModel.VALUE);
      zero.setValue("0");
      idModel.setValues(new ConditionValueModel[] { zero });
      JunctionOperatorModel and = new JunctionOperatorModel();
      and.setType(JunctionOperator.AND);
      VSConditionDialogModel plus = new VSConditionDialogModel();
      plus.setConditionList(new Object[] { legacyModel, and, idModel });
      service.setModel("Viewsheet1", "Table1", plus, null, null, null);
      verify(vsAssemblyInfoHandler, times(2)).apply(
         any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
         any(), any(), any(), any(), any());

      // a changed value is refused
      String other = "date".equals(type) ? "{d '2020-05-05'}" :
         "time".equals(type) ? "{t '01:02:03'}" :
         "timeInstant".equals(type) ? "{ts '2020-05-05 00:00:00'}" : "7";
      VSConditionDialogModel changed = new VSConditionDialogModel();
      changed.setConditionList(new Object[] { legacyModel(type, other) });
      assertThrows(MessageException.class, () ->
         service.setModel("Viewsheet1", "Table1", changed, null, null, null));

      // a new item on another column is refused
      ConditionModel added = legacyModel(type, storedText);
      ColumnRef other2 = new ColumnRef(new AttributeRef(null, "OTHER"));
      other2.setDataType(type);
      added.setField(new ColumnRefModel(other2));
      VSConditionDialogModel withNew = new VSConditionDialogModel();
      withNew.setConditionList(new Object[] { legacyModel, and, added });
      assertThrows(MessageException.class, () ->
         service.setModel("Viewsheet1", "Table1", withNew, null, null, null));
      verify(vsAssemblyInfoHandler, times(2)).apply(
         any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
         any(), any(), any(), any(), any());
   }

   private static ConditionModel legacyModel(String type, String text) {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "COL"));
      col.setDataType(type);
      ConditionModel model = new ConditionModel();
      model.setField(new ColumnRefModel(col));
      model.setOperation(XCondition.STARTING_WITH);
      ConditionValueModel value = new ConditionValueModel();
      value.setType(ConditionValueModel.VALUE);
      value.setValue(text);
      model.setValues(new ConditionValueModel[] { value });
      return model;
   }

   @Test
   void readSideAttachesTheCurrentWriteRevision() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getWriteRevision()).thenReturn(7);
      when(viewsheet.getAssembly(anyString())).thenReturn(spy(new TextVSAssembly()));

      inetsoft.web.composer.model.vs.VSConditionDialogModel result =
         service.getModel("Viewsheet1", "TextAssembly", null);

      assertEquals(7, result.getRevision());
   }

   /**
    * {@code Viewsheet.getAssembly} returns null, not an exception, when the name doesn't match —
    * documented on the method itself. Dereferencing that null unchecked used to NPE here; callers
    * (browse_condition_values, get_condition, set_condition) deserve a named, actionable error
    * instead of an unhandled NPE that surfaces as a raw 500.
    */
   @Test
   void getModelThrowsNamedErrorWhenAssemblyNotFound() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(null);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.getModel("Viewsheet1", "NoSuchAssembly", null));
      assertTrue(ex.getMessage().contains("NoSuchAssembly"));
   }

   /**
    * Write coordination (2026-08-17-write-coordination-design.md / -implementation.md): a stale
    * commit must be refused before the sandbox is even touched, not silently applied over
    * whatever changed the viewsheet in between.
    */
   @Test
   void refusesAStaleCommitAndNeverTouchesTheSandbox() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getWriteRevision()).thenReturn(5);

      inetsoft.web.composer.model.vs.VSConditionDialogModel model =
         new inetsoft.web.composer.model.vs.VSConditionDialogModel();
      model.setRevision(4);

      service.setModel("Viewsheet1", "TextAssembly", model, "", null, commandDispatcher);

      verify(rvs, never()).getViewsheetSandbox();
      verify(vsAssemblyInfoHandler, never()).apply(
         any(RuntimeViewsheet.class), any(), any(), anyBoolean(), anyBoolean(), anyBoolean(),
         anyBoolean(), any(), any(), any(), any(), any());
      verify(commandDispatcher).sendCommand(argThat(cmd ->
         cmd instanceof inetsoft.web.viewsheet.command.MessageCommand mc &&
         mc.getType() == inetsoft.web.viewsheet.command.MessageCommand.Type.ERROR &&
         mc.getMessage().contains("TextAssembly")));
   }

   @Test
   void proceedsPastTheCheckWhenTheRevisionMatches() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getWriteRevision()).thenReturn(5);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());

      inetsoft.web.composer.model.vs.VSConditionDialogModel model =
         new inetsoft.web.composer.model.vs.VSConditionDialogModel();
      model.setRevision(5);

      service.setModel("Viewsheet1", "TextAssembly", model, "", null, commandDispatcher);

      verify(rvs).getViewsheetSandbox();
      verify(commandDispatcher, never()).sendCommand(any());
   }

   @Test
   void proceedsPastTheCheckWhenNoRevisionIsSupplied() throws Exception {
      when(viewsheetEngine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());

      inetsoft.web.composer.model.vs.VSConditionDialogModel model =
         new inetsoft.web.composer.model.vs.VSConditionDialogModel();

      service.setModel("Viewsheet1", "TextAssembly", model, "", null, commandDispatcher);

      verify(rvs).getViewsheetSandbox();
      verify(commandDispatcher, never()).sendCommand(any());
   }

   @Mock DataRefModelFactoryService dataRefModelFactoryService;
   @Mock VSAssemblyInfoHandler vsAssemblyInfoHandler;
   @Mock RuntimeViewsheetRef runtimeViewsheetRef;
   @Mock ViewsheetService viewsheetEngine;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock BindingInfo bindingInfo;
   @Mock DataSourceRegistry dataSourceRegistry;
   @Mock inetsoft.web.viewsheet.service.CommandDispatcher commandDispatcher;
   private VSConditionDialogService service;
}
