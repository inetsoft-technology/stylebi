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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.DefaultSheetExtensionSupport;
import inetsoft.uql.viewsheet.SheetExtensionSupport;
import inetsoft.web.service.LicenseService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.security.Principal;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@code /open} passes the extension attributes of the request to the sheet extension support
 * before and after opening: a copy returned before opening is opened instead of the requested
 * viewsheet, and is discarded if opening fails.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  OpenViewsheetControllerSheetExtensionTest.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OpenViewsheetControllerSheetExtensionTest {
   @BeforeEach
   void setUp() throws Exception {
      reset(support);
      controller = new OpenViewsheetController(
         runtimeViewsheetRef, null, vsLifecycleService, licenseService, serviceProxy,
         viewsheetService, null);
   }

   @Test
   void theExtensionIsTheMockBean() {
      assertSame(support, SheetExtensionSupport.get());
   }

   @Test
   void aCopyReturnedBeforeOpeningIsOpenedInstead() throws Exception {
      OpenViewsheetEvent event = event();
      when(support.beforeOpen(event.getExtensionAttributes(), REQUESTED, principal))
         .thenReturn(COPY);
      AtomicReference<String> opened = new AtomicReference<>();
      when(vsLifecycleService.openViewsheet(same(event), same(principal), same(dispatcher),
                                            same(runtimeViewsheetRef), isNull(), eq("/app/"), eq(true)))
         .thenAnswer(invocation -> {
            opened.set(event.getEntryId());
            return "rt-1";
         });

      controller.openViewsheet(event, principal, dispatcher, "/app/");

      assertEquals(COPY.toIdentifier(), opened.get());
      InOrder order = inOrder(support, vsLifecycleService);
      order.verify(support).beforeOpen(event.getExtensionAttributes(), REQUESTED, principal);
      order.verify(vsLifecycleService).openViewsheet(any(), any(), any(), any(), any(), any(), eq(true));
      order.verify(support).afterOpen(event.getExtensionAttributes(), COPY.toIdentifier(),
                                      principal);
      verify(support, never()).discardOpenCopy(any(), any());
   }

   @Test
   void withoutACopyTheRequestedViewsheetIsOpened() throws Exception {
      OpenViewsheetEvent event = event();
      when(vsLifecycleService.openViewsheet(any(), any(), any(), any(), any(), any(), eq(true)))
         .thenReturn("rt-1");

      controller.openViewsheet(event, principal, dispatcher, "/app/");

      assertEquals(REQUESTED, event.getEntryId());
      verify(support).afterOpen(event.getExtensionAttributes(), REQUESTED, principal);
      verify(support, never()).discardOpenCopy(any(), any());
   }

   @Test
   void theCopyIsDiscardedWhenOpeningFails() throws Exception {
      OpenViewsheetEvent event = event();
      when(support.beforeOpen(any(), any(), any())).thenReturn(COPY);
      IOException failure = new IOException("open failed");
      when(vsLifecycleService.openViewsheet(any(), any(), any(), any(), any(), any(), eq(true)))
         .thenThrow(failure);

      assertSame(failure, assertThrows(IOException.class,
         () -> controller.openViewsheet(event, principal, dispatcher, "/app/")));

      verify(support).discardOpenCopy(COPY, principal);
      verify(support, never()).afterOpen(any(), any(), any());
   }

   @Test
   void nothingIsDiscardedWithoutACopy() throws Exception {
      OpenViewsheetEvent event = event();
      IOException failure = new IOException("open failed");
      when(vsLifecycleService.openViewsheet(any(), any(), any(), any(), any(), any(), eq(true)))
         .thenThrow(failure);

      assertThrows(IOException.class,
                   () -> controller.openViewsheet(event, principal, dispatcher, "/app/"));

      verify(support, never()).discardOpenCopy(any(), any());
   }

   @Test
   void theDefaultSupportCreatesNoCopy() throws Exception {
      OpenViewsheetEvent event = event();

      assertNull(new DefaultSheetExtensionSupport().beforeOpen(
         event.getExtensionAttributes(), REQUESTED, principal));
   }

   private static OpenViewsheetEvent event() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(REQUESTED);
      // a viewer request with a runtime id: no permission check and no object tree
      event.setViewer(true);
      event.setRuntimeViewsheetId("rt-0");
      event.setExtensionAttribute("linked", true);
      event.setExtensionAttribute("hostRuntimeId", "rt-host");
      return event;
   }

   private static final String REQUESTED = "1^128^__NULL__^folder/Sales";
   private static final AssetEntry COPY = new AssetEntry(
      AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "folder/Sales copy", null);

   @Autowired
   private SheetExtensionSupport support;
   private final RuntimeViewsheetRef runtimeViewsheetRef = mock(RuntimeViewsheetRef.class);
   private final VSLifecycleService vsLifecycleService = mock(VSLifecycleService.class);
   private final LicenseService licenseService = mock(LicenseService.class);
   private final OpenViewsheetServiceProxy serviceProxy = mock(OpenViewsheetServiceProxy.class);
   private final ViewsheetService viewsheetService = mock(ViewsheetService.class);
   private final Principal principal = mock(Principal.class);
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private OpenViewsheetController controller;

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
