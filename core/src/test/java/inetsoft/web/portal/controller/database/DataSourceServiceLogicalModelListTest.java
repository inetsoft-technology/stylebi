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
package inetsoft.web.portal.controller.database;

import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.erm.XLogicalModel;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.portal.model.database.LogicalModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85614: listing the logical models must not fail when a model named in the data model is
 * deleted or rewritten by another session before the listing reads it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceServiceLogicalModelListTest {
   @Test
   void modelRemovedWhileListingIsLeftOut() throws Exception {
      XRepository repository = mock(XRepository.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      XDataModel dataModel = mock(XDataModel.class);

      when(repository.getDataModel(DATABASE)).thenReturn(dataModel);
      when(securityEngine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      when(dataModel.getLogicalModelNames())
         .thenReturn(new String[] { "goneObject", "goneEntry", "kept" });
      // "goneObject" no longer has a stored model, "goneEntry" no longer has an asset entry
      XLogicalModel goneEntry = mock(XLogicalModel.class);
      XLogicalModel kept = mock(XLogicalModel.class);
      when(dataModel.getLogicalModel("goneEntry")).thenReturn(goneEntry);
      when(dataModel.getLogicalModel("kept")).thenReturn(kept);
      AssetEntry keptEntry = new AssetEntry(AssetRepository.QUERY_SCOPE,
         AssetEntry.Type.LOGIC_MODEL, DATABASE + "/kept", null);
      when(registry.getEntries(DATABASE, AssetEntry.Type.LOGIC_MODEL))
         .thenReturn(new AssetEntry[] { keptEntry });

      DataSourceService service = new DataSourceService(
         mock(AssetRepository.class), securityEngine, repository, registry);
      List<LogicalModel> models =
         service.getLogicalModels(DATABASE, null, mock(Principal.class), false);

      assertEquals(List.of("kept"), models.stream().map(LogicalModel::getName).toList());
   }

   private static final String DATABASE = "db";
}
