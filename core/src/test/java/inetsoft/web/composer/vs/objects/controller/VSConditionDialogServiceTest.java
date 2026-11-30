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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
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

   @Mock DataRefModelFactoryService dataRefModelFactoryService;
   @Mock VSAssemblyInfoHandler vsAssemblyInfoHandler;
   @Mock RuntimeViewsheetRef runtimeViewsheetRef;
   @Mock ViewsheetService viewsheetEngine;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock BindingInfo bindingInfo;
   @Mock DataSourceRegistry dataSourceRegistry;
   private VSConditionDialogService service;
}
