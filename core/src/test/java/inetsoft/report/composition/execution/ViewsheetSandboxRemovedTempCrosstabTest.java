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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85265: a freehand table query adds a temporary crosstab to the live viewsheet, caches a
 * script object for it and removes it without an event. A refresh that listed the assemblies
 * while the crosstab existed then clears that stale script object, which has no assembly info.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {
   BaseTestConfiguration.class, SwapperTestConfiguration.class,
   ViewsheetSandboxRemovedTempCrosstabTest.TestConfig.class
}, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetSandboxRemovedTempCrosstabTest {
   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }
   }

   private Principal savedPrincipal;
   private ViewsheetSandbox box;

   @BeforeEach
   void savePrincipal() {
      savedPrincipal = ThreadContext.getContextPrincipal();
   }

   @AfterEach
   void cleanup() {
      if(box != null) {
         box.dispose();
         box = null;
      }

      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @Test
   void resetSkipsPropertiesOfRemovedTempCrosstab() throws Exception {
      String name = CalcTableVSAQuery.getTempCrosstabName("Calc1", 1, 0);
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new CrosstabVSAssembly(vs, "Crosstab1"));
      box = createSandbox(vs);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);

      // the same steps as CalcTableVSAQuery, with the refresh's assembly list taken in between
      CrosstabVSAssembly temp = new CrosstabVSAssembly(vs, name);
      vs.addAssembly(temp, false, false);
      box.updateAssembly(temp);
      Assembly[] snapshot = vs.getAssemblies();
      vs.removeAssembly(name, false);

      assertNotNull(box.getScope().getVSAScriptable(name),
                    "the stale script object must still be cached");
      assertDoesNotThrow(() -> box.reset(
         null, snapshot, new ChangedAssemblyList(), true, true, null));
   }

   private static ViewsheetSandbox createSandbox(Viewsheet vs) throws Exception {
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, new Worksheet());
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         "test/ViewsheetSandboxRemovedTempCrosstabTest", null,
         Organization.getDefaultOrganizationID());
      vs.setEntry(entry);
      return new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
   }
}
