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
package inetsoft.sree.web.dashboard;

import inetsoft.sree.ViewsheetEntry;
import inetsoft.sree.security.OrgIdChangeGuard;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85203: a dashboard change refused during an organization id change stayed in the
 * registry's memory, where a later save of the whole registry would write it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DashboardRegistryRefusedWriteTest {
   @Autowired
   private ApplicationEventPublisher eventPublisher;

   @Autowired
   private SecurityEngine securityEngine;

   @Test
   void refusedPutIsNotKept() throws Exception {
      String orgId = "bug85203_dashboard";
      SecurityTestDataBuilder builder =
         SecurityTestDataBuilder.create().addOrg(orgId + "_name", orgId).setup();
      DashboardRegistry registry = new DashboardRegistry(orgId, eventPublisher, securityEngine);

      try {
         registry.putDashboard("kept__GLOBAL", dashboard());
         OrgIdChangeGuard.begin(orgId);

         try {
            // the thread is not part of the id change
            CompletableFuture<Void> put = CompletableFuture.runAsync(() -> {
               try {
                  registry.putDashboard("refused__GLOBAL", dashboard());
               }
               catch(Exception e) {
                  throw new IllegalStateException(e);
               }
            });
            assertThrows(Exception.class, () -> put.get(1, TimeUnit.MINUTES));
         }
         finally {
            OrgIdChangeGuard.end(orgId, false);
         }

         assertNotNull(registry.getDashboard("kept__GLOBAL"));
         assertNull(registry.getDashboard("refused__GLOBAL"));
      }
      finally {
         registry.clear();
         builder.teardown();
      }
   }

   private static VSDashboard dashboard() {
      VSDashboard dashboard = new VSDashboard();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "myvs", null, "host-org");
      ViewsheetEntry viewsheetEntry = new ViewsheetEntry("myvs", null);
      viewsheetEntry.setIdentifier(entry.toIdentifier());
      dashboard.setViewsheet(viewsheetEntry);
      return dashboard;
   }
}
