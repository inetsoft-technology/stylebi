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
package inetsoft.web.composer;

import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TablePreviewServiceTest {
   private static final String PATH = "Orders/TABLE/SA/CONTACTS";

   private final AssetRepository repository = mock(AssetRepository.class);
   private final SecurityEngine securityEngine = mock(SecurityEngine.class);
   private final QueryManagerService queries = mock(QueryManagerService.class);
   private final AssetQuerySandbox box = mock(AssetQuerySandbox.class);
   private final Principal principal = mock(Principal.class);
   private TablePreviewService service;

   @BeforeEach
   void setUp() throws Exception {
      service = new TablePreviewService(repository, securityEngine, queries) {
         @Override
         AssetQuerySandbox createSandbox(Worksheet ws, Principal user) {
            return box;
         }
      };
      AssetEntry folder = entry(AssetEntry.Type.PHYSICAL_FOLDER, "Orders/TABLE");
      AssetEntry schema = entry(AssetEntry.Type.PHYSICAL_FOLDER, "Orders/TABLE/SA");
      AssetEntry table = entry(AssetEntry.Type.PHYSICAL_TABLE, PATH);
      table.setProperty(XSourceInfo.SCHEMA, "SA");
      AssetEntry column = entry(AssetEntry.Type.PHYSICAL_COLUMN, PATH + "/ID");
      column.setProperty("source", "SA.CONTACTS");
      column.setProperty("type", XSourceInfo.PHYSICAL_TABLE + "");
      column.setProperty("attribute", "ID");
      column.setProperty("dtype", "integer");

      when(repository.getEntries(any(), eq(principal), eq(ResourceAction.READ)))
         .thenAnswer(call -> {
            AssetEntry parent = call.getArgument(0);

            return switch(parent.getPath()) {
               case "Orders" -> new AssetEntry[] { folder };
               case "Orders/TABLE" -> new AssetEntry[] { schema };
               case "Orders/TABLE/SA" -> new AssetEntry[] { table };
               case PATH -> new AssetEntry[] { column };
               default -> new AssetEntry[0];
            };
         });
      when(securityEngine.checkPermission(
         principal, ResourceType.WORKSHEET, "*", ResourceAction.ACCESS)).thenReturn(true);
      when(box.getAllVariables(any(VariableTable.class))).thenReturn(new UserVariable[0]);
   }

   @Test
   void returnsColumnsAndAtMostFiftyRows() throws Exception {
      Object[][] data = new Object[61][1];
      data[0][0] = "ID";

      for(int i = 1; i < data.length; i++) {
         data[i][0] = i;
      }

      when(box.getTableLens(anyString(), eq(AssetQuerySandbox.RUNTIME_MODE)))
         .thenReturn(new DefaultTableLens(data));

      TablePreviewModel preview = service.getPreview("Orders", PATH, principal);

      assertEquals("SA", preview.schema());
      assertEquals("ID", preview.columns().get(0).name());
      assertEquals(TablePreviewModel.RowsStatus.OK, preview.rowsStatus());
      assertEquals(50, preview.rows().size());
      assertEquals("ID", preview.headers().get(0));
      verify(box).dispose();
   }

   @Test
   void readsNothingWithoutPermissionForTheDataSource() throws Exception {
      doThrow(new IllegalStateException("denied"))
         .when(queries).checkSourceReadPermission(any(), eq(principal));

      assertThrows(IllegalStateException.class,
                   () -> service.getPreview("Orders", PATH, principal));
      verifyNoInteractions(repository, box);
   }

   @Test
   void returnsNothingForAPathTheUserCannotSee() throws Exception {
      assertNull(service.getPreview("Orders", "Orders/TABLE/SA/SECRET", principal));
      verifyNoInteractions(box);
   }

   @Test
   void showsNoRowsWithoutWorksheetPermission() throws Exception {
      when(securityEngine.checkPermission(
         principal, ResourceType.WORKSHEET, "*", ResourceAction.ACCESS)).thenReturn(false);

      TablePreviewModel preview = service.getPreview("Orders", PATH, principal);

      assertEquals(TablePreviewModel.RowsStatus.NOT_PERMITTED, preview.rowsStatus());
      assertEquals(1, preview.columns().size());
      verifyNoInteractions(box);
   }

   @Test
   void doesNotRunTheQueryWhileAVariableHasNoValue() throws Exception {
      when(box.getAllVariables(any(VariableTable.class)))
         .thenReturn(new UserVariable[] { new UserVariable("region") });

      TablePreviewModel preview = service.getPreview("Orders", PATH, principal);

      assertEquals(TablePreviewModel.RowsStatus.UNAVAILABLE, preview.rowsStatus());
      verify(box, never()).getTableLens(anyString(), anyInt());
   }

   @Test
   void showsNoRowsWhenTheQueryFails() throws Exception {
      when(box.getTableLens(anyString(), anyInt())).thenThrow(new RuntimeException("rejected"));

      TablePreviewModel preview = service.getPreview("Orders", PATH, principal);

      assertEquals(TablePreviewModel.RowsStatus.UNAVAILABLE, preview.rowsStatus());
      assertTrue(preview.rows().isEmpty());
      verify(box).dispose();
   }

   private static AssetEntry entry(AssetEntry.Type type, String path) {
      AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, type, path, null);
      entry.setProperty("prefix", "Orders");
      return entry;
   }
}
