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
package inetsoft.util;

import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.DefaultManagedFolderPolicy;
import inetsoft.uql.asset.ManagedFolderPolicy;
import inetsoft.uql.viewsheet.DefaultSheetExtensionSupport;
import inetsoft.uql.viewsheet.SheetExtensionSupport;
import inetsoft.uql.viewsheet.internal.DefaultMarkdownTextBoxPolicy;
import inetsoft.uql.viewsheet.internal.MarkdownTextBoxPolicy;
import inetsoft.web.admin.presentation.DefaultPresentationSettingsExtension;
import inetsoft.web.admin.presentation.PresentationSettingsExtension;
import inetsoft.web.binding.controller.DefaultLayoutChangeGuard;
import inetsoft.web.binding.controller.LayoutChangeGuard;
import inetsoft.web.portal.DefaultPortalEntryExtension;
import inetsoft.web.portal.PortalEntryExtension;
import inetsoft.web.security.DefaultServiceApiSecurityPolicy;
import inetsoft.web.security.ServiceApiSecurityPolicy;
import inetsoft.web.viewsheet.service.BookmarkSaveGuard;
import inetsoft.web.viewsheet.service.DefaultBookmarkSaveGuard;
import inetsoft.web.vswizard.model.recommender.DefaultTemporaryInfoExtension;
import inetsoft.web.vswizard.model.recommender.TemporaryInfoExtension;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * When the context holds both the community default and a {@code @Primary} implementation of an
 * extension interface, as a server with an extension module does, the static {@code get()} of
 * the interface returns the primary implementation.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ExtensionBeanLookupTest.ExtensionConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExtensionBeanLookupTest {
   @Autowired
   private ApplicationContext context;

   @Test
   void extensionPermissionCatalog() {
      assertPrimary(ExtensionPermissionCatalog.class, ExtensionPermissionCatalog::get);
   }

   @Test
   void sessionLogoutListener() {
      assertPrimary(SessionLogoutListener.class, SessionLogoutListener::get);
   }

   @Test
   void principalClassifier() {
      assertPrimary(PrincipalClassifier.class, PrincipalClassifier::get);
   }

   @Test
   void serviceApiSecurityPolicy() {
      assertPrimary(ServiceApiSecurityPolicy.class, ServiceApiSecurityPolicy::get);
   }

   @Test
   void portalEntryExtension() {
      assertPrimary(PortalEntryExtension.class, PortalEntryExtension::get);
   }

   @Test
   void presentationSettingsExtension() {
      assertPrimary(PresentationSettingsExtension.class, PresentationSettingsExtension::get);
   }

   @Test
   void sheetExtensionSupport() {
      assertPrimary(SheetExtensionSupport.class, SheetExtensionSupport::get);
   }

   @Test
   void temporaryInfoExtension() {
      assertPrimary(TemporaryInfoExtension.class, TemporaryInfoExtension::get);
   }

   @Test
   void managedFolderPolicy() {
      assertPrimary(ManagedFolderPolicy.class, ManagedFolderPolicy::get);
   }

   @Test
   void markdownTextBoxPolicy() {
      assertPrimary(MarkdownTextBoxPolicy.class, MarkdownTextBoxPolicy::get);
   }

   @Test
   void layoutChangeGuard() {
      assertPrimary(LayoutChangeGuard.class, LayoutChangeGuard::get);
   }

   @Test
   void bookmarkSaveGuard() {
      assertPrimary(BookmarkSaveGuard.class, BookmarkSaveGuard::get);
   }

   private <T> void assertPrimary(Class<T> type, Supplier<T> get) {
      assertEquals(2, context.getBeanNamesForType(type).length,
                   "the default and the primary bean are both defined");
      T primary = context.getBean("primary" + type.getSimpleName(), type);

      assertSame(primary, get.get());
      assertSame(primary, get.get(), "the second lookup uses the cached bean");
   }

   @Configuration
   static class ExtensionConfig {
      @Bean
      ExtensionPermissionCatalog defaultExtensionPermissionCatalog() {
         return new DefaultExtensionPermissionCatalog();
      }

      @Bean
      @Primary
      ExtensionPermissionCatalog primaryExtensionPermissionCatalog() {
         return mock(ExtensionPermissionCatalog.class);
      }

      @Bean
      SessionLogoutListener defaultSessionLogoutListener() {
         return new DefaultSessionLogoutListener();
      }

      @Bean
      @Primary
      SessionLogoutListener primarySessionLogoutListener() {
         return mock(SessionLogoutListener.class);
      }

      @Bean
      PrincipalClassifier defaultPrincipalClassifier() {
         return new DefaultPrincipalClassifier();
      }

      @Bean
      @Primary
      PrincipalClassifier primaryPrincipalClassifier() {
         return mock(PrincipalClassifier.class);
      }

      @Bean
      ServiceApiSecurityPolicy defaultServiceApiSecurityPolicy() {
         return new DefaultServiceApiSecurityPolicy();
      }

      @Bean
      @Primary
      ServiceApiSecurityPolicy primaryServiceApiSecurityPolicy() {
         return mock(ServiceApiSecurityPolicy.class);
      }

      @Bean
      PortalEntryExtension defaultPortalEntryExtension() {
         return new DefaultPortalEntryExtension();
      }

      @Bean
      @Primary
      PortalEntryExtension primaryPortalEntryExtension() {
         return mock(PortalEntryExtension.class);
      }

      @Bean
      PresentationSettingsExtension defaultPresentationSettingsExtension() {
         return new DefaultPresentationSettingsExtension();
      }

      @Bean
      @Primary
      PresentationSettingsExtension primaryPresentationSettingsExtension() {
         return mock(PresentationSettingsExtension.class);
      }

      @Bean
      SheetExtensionSupport defaultSheetExtensionSupport() {
         return new DefaultSheetExtensionSupport();
      }

      @Bean
      @Primary
      SheetExtensionSupport primarySheetExtensionSupport() {
         return mock(SheetExtensionSupport.class);
      }

      @Bean
      TemporaryInfoExtension defaultTemporaryInfoExtension() {
         return new DefaultTemporaryInfoExtension();
      }

      @Bean
      @Primary
      TemporaryInfoExtension primaryTemporaryInfoExtension() {
         return mock(TemporaryInfoExtension.class);
      }

      @Bean
      ManagedFolderPolicy defaultManagedFolderPolicy() {
         return new DefaultManagedFolderPolicy();
      }

      @Bean
      @Primary
      ManagedFolderPolicy primaryManagedFolderPolicy() {
         return mock(ManagedFolderPolicy.class);
      }

      @Bean
      MarkdownTextBoxPolicy defaultMarkdownTextBoxPolicy() {
         return new DefaultMarkdownTextBoxPolicy();
      }

      @Bean
      @Primary
      MarkdownTextBoxPolicy primaryMarkdownTextBoxPolicy() {
         return mock(MarkdownTextBoxPolicy.class);
      }

      @Bean
      LayoutChangeGuard defaultLayoutChangeGuard() {
         return new DefaultLayoutChangeGuard();
      }

      @Bean
      @Primary
      LayoutChangeGuard primaryLayoutChangeGuard() {
         return mock(LayoutChangeGuard.class);
      }

      @Bean
      BookmarkSaveGuard defaultBookmarkSaveGuard() {
         return new DefaultBookmarkSaveGuard();
      }

      @Bean
      @Primary
      BookmarkSaveGuard primaryBookmarkSaveGuard() {
         return mock(BookmarkSaveGuard.class);
      }
   }
}
