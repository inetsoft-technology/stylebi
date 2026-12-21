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
package inetsoft.web.composer.vs.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.DefaultSheetExtensionSupport;
import inetsoft.uql.viewsheet.SheetExtensionSupport;
import inetsoft.web.composer.vs.event.NewViewsheetEvent;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@code composer/viewsheet/new} passes the extension attributes of the request to the sheet
 * extension support: a prepared sheet is opened with the prepared data and no base source, after
 * the prepared sources were checked; otherwise the first data source is the base source.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ComposerViewsheetControllerSheetExtensionTest.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComposerViewsheetControllerSheetExtensionTest {
   @BeforeEach
   void setUp() throws Exception {
      reset(support);
      when(securityEngine.checkPermission(any(), eq(ResourceType.VIEWSHEET), eq("*"),
                                          eq(ResourceAction.ACCESS))).thenReturn(true);
      when(viewsheetService.getAssetRepository()).thenReturn(repository);
      when(viewsheetService.openTemporaryViewsheet(any(), any(), any(), any())).thenReturn("rt-new");
      when(viewsheetService.getViewsheet("rt-new", principal)).thenReturn(rvs);
      controller = new ComposerViewsheetController(
         runtimeViewsheetRef, viewsheetService, composerViewsheetService, securityEngine,
         queryManagerService);
   }

   @Test
   void theExtensionIsTheMockBean() {
      assertSame(support, SheetExtensionSupport.get());
   }

   @Test
   void aPreparedSheetIsOpenedWithThePreparedDataAfterItsSourcesAreChecked() throws Exception {
      NewViewsheetEvent event = event();
      Map<String, Object> data = new HashMap<>(Map.of("key", "value"));
      List<AssetEntry> checked = List.of(source("a"), source("b"));
      when(support.prepareNewSheet(event.getExtensionAttributes(), event.getDataSources(),
                                   principal))
         .thenReturn(new SheetExtensionSupport.NewSheetSetup(data, checked));

      controller.newViewsheet(event, principal, dispatcher, "/app/");

      InOrder order = inOrder(support, queryManagerService, viewsheetService,
                              composerViewsheetService);
      order.verify(support).prepareNewSheet(event.getExtensionAttributes(),
                                            event.getDataSources(), principal);
      order.verify(queryManagerService).checkViewsheetBaseEntryPermission(null, repository,
                                                                          principal);
      order.verify(queryManagerService).checkViewsheetBaseEntryPermission(checked.get(0),
                                                                          repository, principal);
      order.verify(queryManagerService).checkViewsheetBaseEntryPermission(checked.get(1),
                                                                          repository, principal);
      order.verify(viewsheetService).openTemporaryViewsheet(null, null, principal, data);
      order.verify(support).afterNewSheet(rvs, event.getExtensionAttributes());
      order.verify(composerViewsheetService).newViewsheet("rt-new", event, principal, dispatcher,
                                                          "/app/");
      verifyNoMoreInteractions(queryManagerService);
   }

   @Test
   void preparedSourcesAreNotCheckedWithoutSheetData() throws Exception {
      NewViewsheetEvent event = event();
      when(support.prepareNewSheet(any(), any(), any()))
         .thenReturn(new SheetExtensionSupport.NewSheetSetup(null, List.of(source("a"))));

      controller.newViewsheet(event, principal, dispatcher, "/app/");

      verify(queryManagerService).checkViewsheetBaseEntryPermission(null, repository, principal);
      verifyNoMoreInteractions(queryManagerService);
      verify(viewsheetService).openTemporaryViewsheet(null, null, principal, null);
   }

   @Test
   void withoutAPreparedSheetTheFirstDataSourceIsTheBaseSource() throws Exception {
      NewViewsheetEvent event = event();

      controller.newViewsheet(event, principal, dispatcher, "/app/");

      AssetEntry first = event.getDataSources().get(0);
      verify(queryManagerService).checkViewsheetBaseEntryPermission(first, repository, principal);
      verifyNoMoreInteractions(queryManagerService);
      verify(viewsheetService).openTemporaryViewsheet(null, first, principal, null);
      verify(support).afterNewSheet(rvs, event.getExtensionAttributes());
   }

   @Test
   void aFailedPreparationOpensNothing() throws Exception {
      NewViewsheetEvent event = event();
      IllegalArgumentException failure = new IllegalArgumentException("no host");
      when(support.prepareNewSheet(any(), any(), any())).thenThrow(failure);

      assertSame(failure, assertThrows(IllegalArgumentException.class,
         () -> controller.newViewsheet(event, principal, dispatcher, "/app/")));

      verifyNoInteractions(queryManagerService, composerViewsheetService);
      verify(viewsheetService, never()).openTemporaryViewsheet(any(), any(), any(), any());
   }

   @Test
   void theExtensionIsNotCalledAfterwardsWhenTheSheetIsMissing() throws Exception {
      when(viewsheetService.getViewsheet("rt-new", principal)).thenReturn(null);

      controller.newViewsheet(event(), principal, dispatcher, "/app/");

      verify(support, never()).afterNewSheet(any(), any());
   }

   @Test
   void theDefaultSupportPreparesNothing() {
      DefaultSheetExtensionSupport defaults = new DefaultSheetExtensionSupport();
      NewViewsheetEvent event = event();

      assertNull(defaults.prepareNewSheet(event.getExtensionAttributes(), event.getDataSources(),
                                          principal));
   }

   private static NewViewsheetEvent event() {
      NewViewsheetEvent event = new NewViewsheetEvent();
      event.setDataSources(List.of(source("first"), source("second")));
      event.setExtensionAttribute("linked", true);
      event.setExtensionAttribute("hostRuntimeId", "rt-host");
      return event;
   }

   private static AssetEntry source(String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, name, null);
   }

   @Autowired
   private SheetExtensionSupport support;
   private final RuntimeViewsheetRef runtimeViewsheetRef = mock(RuntimeViewsheetRef.class);
   private final ViewsheetService viewsheetService = mock(ViewsheetService.class);
   private final ComposerViewsheetServiceProxy composerViewsheetService =
      mock(ComposerViewsheetServiceProxy.class);
   private final SecurityEngine securityEngine = mock(SecurityEngine.class);
   private final QueryManagerService queryManagerService = mock(QueryManagerService.class);
   private final AssetRepository repository = mock(AssetRepository.class);
   private final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
   private final Principal principal = mock(Principal.class);
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private ComposerViewsheetController controller;

   @Configuration
   static class Config {
      @Bean
      SheetExtensionSupport defaultSheetExtensionSupport() {
         return new DefaultSheetExtensionSupport();
      }

      @Bean
      @Primary
      SheetExtensionSupport mockSheetExtensionSupport() {
         return mock(SheetExtensionSupport.class);
      }
   }
}
