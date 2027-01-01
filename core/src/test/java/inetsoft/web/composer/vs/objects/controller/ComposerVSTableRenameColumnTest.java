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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.web.binding.handler.SetTableHeaderAliasHandler;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ChangeVSObjectTextEvent;
import inetsoft.web.viewsheet.handler.crosstab.CrosstabDrillHandler;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Renaming a plain table's column from its header cell. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComposerVSTableRenameColumnTest {
   /** A header text override (Bug #86256) must not keep showing over the new name. */
   @Test
   void renameDropsTheHeaderTextOverride() throws Exception {
      Viewsheet vs = new Viewsheet();
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef(null, "deal_value")));
      table.setColumnSelection(columns);
      vs.addAssembly(table);
      SetTableHeaderAliasHandler.setAlias(header("deal_value"), table.getFormatInfo(), "Revenue");

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));
      ViewsheetService viewsheets = mock(ViewsheetService.class);
      when(viewsheets.getViewsheet(eq("vs1"), any())).thenReturn(rvs);
      ComposerVSTableService service = new ComposerVSTableService(
         mock(CoreLifecycleService.class), mock(VSObjectTreeService.class),
         mock(VSObjectModelFactoryService.class), mock(VSBindingService.class),
         mock(AssetRepository.class), viewsheets, mock(CrosstabDrillHandler.class),
         mock(VSAssemblyInfoHandler.class));
      ChangeVSObjectTextEvent event = mock(ChangeVSObjectTextEvent.class);
      when(event.getName()).thenReturn("Table1");
      when(event.getText()).thenReturn("Sales");

      service.changeColumnTitle("vs1", 0, 0, event, mock(Principal.class),
                                mock(CommandDispatcher.class), "");

      assertEquals("Sales", ((ColumnRef) table.getColumnSelection().getAttribute(0)).getAlias());
      VSCompositeFormat renamed = table.getFormatInfo().getFormat(header("Sales"));
      assertTrue(renamed == null || renamed.getUserDefinedFormat().getFormatValue() == null);
      assertNull(table.getFormatInfo().getFormat(header("deal_value")));
   }

   private static TableDataPath header(String column) {
      return new TableDataPath(-1, TableDataPath.HEADER, XSchema.STRING, new String[] { column });
   }
}
