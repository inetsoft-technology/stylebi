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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #83753: {@code createUserWorksheetRoot} called the 13-argument {@code getNodes} overload
 * with the 12-argument list plus a stray {@code false}, which shifted every flag after
 * {@code includeLibrary} by one slot. The nested expansion of the User Worksheet root then ran
 * with {@code physical=false}, {@code readOnly=physical}, and {@code includeModel=
 * reportRepositoryEnabled}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssetTreeServiceUserWorksheetRootTest {
   private AssetTreeService service;
   private AssetRepository repository;
   private XPrincipal principal;
   private IdentityID user;
   private final Map<String, AssetEntry.Selector> selectors = new HashMap<>();

   @BeforeEach
   void setUp() throws Exception {
      repository = mock(AssetRepository.class);
      when(repository.getEntries(any(), any(), any(), any())).thenAnswer(inv -> {
         AssetEntry parent = inv.getArgument(0);
         selectors.put(parent.getScope() + ":" + parent.getPath(), inv.getArgument(3));
         return new AssetEntry[0];
      });
      service = new AssetTreeService(
         mock(ViewsheetService.class), repository, mock(XRepository.class),
         mock(SecurityEngine.class), mock(QueryManagerService.class));
      user = new IdentityID("bob", Organization.getDefaultOrganizationID());
      principal = new XPrincipal(user);
   }

   private void expandGlobalRoot(boolean physical, boolean readOnly, boolean includeModel,
                                 boolean reportRepositoryEnabled) throws Exception
   {
      AssetEntry userWSRoot =
         new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.FOLDER, "/", user);
      LoadAssetTreeNodesEvent nested =
         LoadAssetTreeNodesEvent.builder().targetEntry(userWSRoot).build();
      LoadAssetTreeNodesEvent event = LoadAssetTreeNodesEvent.builder()
         .targetEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                     "/", null))
         .expandedDescendants(List.of(nested))
         .build();

      try(MockedStatic<MVManager> manager = mockStatic(MVManager.class)) {
         manager.when(MVManager::getManager).thenReturn(mock(MVManager.class));
         service.getNodes(false, false, true, false, false, false, false, includeModel,
                          reportRepositoryEnabled, readOnly, physical, event, principal);
      }
   }

   @Test
   void userWorksheetExpansionKeepsPhysicalFlag() throws Exception {
      expandGlobalRoot(true, false, false, false);
      AssetEntry.Selector top = selectors.get(AssetRepository.GLOBAL_SCOPE + ":/");
      AssetEntry.Selector nested = selectors.get(AssetRepository.USER_SCOPE + ":/");
      assertNotNull(top, selectors.toString());
      assertNotNull(nested, selectors.toString());
      assertTrue(top.matches(AssetEntry.Type.PHYSICAL));
      assertTrue(nested.matches(AssetEntry.Type.PHYSICAL),
                 "physical=true must reach the User Worksheet expansion");
   }

   @Test
   void userWorksheetExpansionKeepsIncludeModelFlag() throws Exception {
      expandGlobalRoot(true, false, false, true);
      AssetEntry.Selector nested = selectors.get(AssetRepository.USER_SCOPE + ":/");
      assertNotNull(nested, selectors.toString());
      assertTrue(nested.excluded(AssetEntry.Type.LOGIC_MODEL),
                 "includeModel=false must not be replaced by reportRepositoryEnabled");
   }
}
