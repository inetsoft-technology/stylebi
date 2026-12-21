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

import inetsoft.test.*;
import inetsoft.web.service.LocalizationService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;

/**
 * The default catalog looks up the bundles of the {@link CatalogBundleContributor} services
 * (here {@link CatalogBundleContributorTestService}) after its own bundles, so they add strings
 * but never replace one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CatalogBundleContributorTest {
   private static final String ADDED = "catalog.contributor.test.added";
   private static final String LOCALIZED = "catalog.contributor.test.localized";
   private static final String USER = "catalog.contributor.test.user";
   private static final String SPACE = "catalog.contributor.test.with space";
   private static final String SHADOWED = "em.common.clearAll";

   @Test
   void aStringMissingFromTheDefaultBundleComesFromTheContributedBundle() {
      Catalog catalog = defaultCatalog(Locale.ENGLISH);

      assertEquals("Added text", catalog.getString(ADDED));
      assertEquals("Added text", catalog.getString(ADDED, false));
      assertEquals("Added text", catalog.getIDString(ADDED));
      assertEquals("Text of a key with a space", catalog.getString(SPACE));
   }

   @Test
   void theDefaultBundleWinsOverTheContributedBundle() {
      Catalog catalog = defaultCatalog(Locale.ENGLISH);
      String expected = ResourceBundle.getBundle(Catalog.DEFAULT_RESOURCE, Locale.ENGLISH)
         .getString(SHADOWED);

      assertNotEquals("Contributed text that the main bundle shadows", expected);
      assertEquals(expected, catalog.getString(SHADOWED));
      assertEquals(expected, catalog.getStrings("em.common.*").get(SHADOWED));
   }

   @Test
   void aUserBundleWinsOverTheContributedBundle() {
      Catalog catalog = Catalog.getResCatalog(
         "inetsoft/util/CatalogContributorUserBundle", Catalog.DEFAULT_RESOURCE, Locale.ENGLISH);

      assertEquals("User text", catalog.getString(USER));
      assertEquals("Added text", catalog.getString(ADDED));
   }

   @Test
   void theContributedBundleFollowsTheLocaleFallback() {
      assumeFalse("zh".equals(Locale.getDefault().getLanguage()),
                  "the fallback to the base bundle needs a default locale without a variant");

      assertEquals("Chinese text", defaultCatalog(Locale.SIMPLIFIED_CHINESE).getString(LOCALIZED));
      assertEquals("Chinese text", defaultCatalog(Locale.CHINESE).getString(LOCALIZED));
      assertEquals("Base text", defaultCatalog(Locale.GERMAN).getString(LOCALIZED));
      // the strings that the locale variant does not have come from the base bundle
      assertEquals("Added text", defaultCatalog(Locale.SIMPLIFIED_CHINESE).getString(ADDED));
   }

   @Test
   void getStringsAddsTheContributedStringsWithoutReplacingAny() {
      Map<String, String> strings = defaultCatalog(Locale.ENGLISH)
         .getStrings("catalog.contributor.test.*");

      assertEquals(Map.of(ADDED, "Added text", LOCALIZED, "Base text",
                          USER, "Contributed text", SPACE, "Text of a key with a space"),
                   strings);

      Map<String, String> userStrings = Catalog.getResCatalog(
         "inetsoft/util/CatalogContributorUserBundle", Catalog.DEFAULT_RESOURCE, Locale.ENGLISH)
         .getStrings("catalog.contributor.test.*");
      assertEquals("User text", userStrings.get(USER));
      assertEquals("Added text", userStrings.get(ADDED));
   }

   @Test
   void theContributedStringsAreStillFoundAfterAReload() {
      Catalog catalog = defaultCatalog(Locale.ENGLISH);

      Catalog.reloadAll();
      assertEquals("Added text", catalog.getString(ADDED));

      catalog.reloadUserBundle();
      assertEquals("Added text", catalog.getString(ADDED));
      assertEquals("Added text", defaultCatalog(Locale.ENGLISH).getString(ADDED));
   }

   // like the cached bundles of the catalog itself, the cached contributed bundles are cleared
   // only when the catalog has its own bundle
   @Test
   void reloadUserBundleClearsTheContributedBundlesOnlyWhenTheCatalogHasABundle() {
      ClassLoader loader = CatalogBundleContributorTestService.class.getClassLoader();
      String name = "inetsoft/util/CatalogContributorTestBundle";
      Catalog withoutBundle = Catalog.getResCatalog(
         "inetsoft/util/NoSuchCatalogBundle", Catalog.DEFAULT_RESOURCE, Locale.ENGLISH);
      ResourceBundle cached = ResourceBundle.getBundle(name, Locale.ENGLISH, loader);

      withoutBundle.reloadUserBundle();

      assertSame(cached, ResourceBundle.getBundle(name, Locale.ENGLISH, loader));
      assertEquals("Added text", withoutBundle.getString(ADDED));

      defaultCatalog(Locale.ENGLISH).reloadUserBundle();

      assertNotSame(cached, ResourceBundle.getBundle(name, Locale.ENGLISH, loader));
      assertEquals("Added text", defaultCatalog(Locale.ENGLISH).getString(ADDED));
   }

   @Test
   void everyStringOfTheDefaultBundleIsUnchanged() {
      Catalog catalog = defaultCatalog(Locale.ENGLISH);
      ResourceBundle bundle = ResourceBundle.getBundle(Catalog.DEFAULT_RESOURCE, Locale.ENGLISH);
      int checked = 0;

      for(String key : bundle.keySet()) {
         if("em.datasource.cloudError".equals(key)) {
            continue;
         }

         String expected = bundle.getString(key);
         int idx = expected.indexOf("^--^");
         expected = idx == -1 ? expected : expected.substring(0, idx);
         assertEquals(expected, catalog.getString(key, false), key);
         checked++;
      }

      assertTrue(checked > 1000, "checked " + checked);
      // a string that no bundle has is still reported as missing
      assertNull(catalog.getIDString("catalog.contributor.test.missing"));
      assertEquals("catalog.contributor.test.missing",
                   catalog.getString("catalog.contributor.test.missing"));
   }

   @Test
   void aCatalogOfAnotherResourceDoesNotGetTheContributedBundles() {
      Catalog catalog = Catalog.getResCatalog("inetsoft/util/Catalog81025Bundle", Locale.ENGLISH);

      assertNull(catalog.getIDString(ADDED));
      assertTrue(catalog.getStrings("catalog.contributor.test.*").isEmpty());
   }

   @Test
   void webResourcesAreLocalizedWithTheContributedStrings() throws Exception {
      LocalizationService service = new LocalizationService(mock(FileSystemService.class));
      StringWriter writer = new StringWriter();

      service.localize(new StringReader("a _#(" + ADDED + ") b _#(js:" + SPACE + ")"), writer,
                       service.getCatalog(Locale.ENGLISH));

      assertEquals("a Added text b Text of a key with a space", writer.toString());
   }

   private static Catalog defaultCatalog(Locale locale) {
      return Catalog.getResCatalog(Catalog.DEFAULT_RESOURCE, Catalog.DEFAULT_RESOURCE, locale);
   }
}
