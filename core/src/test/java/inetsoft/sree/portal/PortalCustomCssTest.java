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
package inetsoft.sree.portal;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import inetsoft.web.portal.CustomCssSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static inetsoft.web.portal.CustomCssSource.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What counts as Custom CSS. Every case starts and ends with a site that has none, so an answer that
 * never changes is seen.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PortalCustomCssTest {
   private static final String ORG = "org1";
   private static final String MIXED_CASE_ORG = "Org2";

   private PortalCustomCss customCss;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);
      customCss = new PortalCustomCss(DataSpace.getDataSpace());
      assertPresent(false);
   }

   @AfterEach
   void tearDown() {
      CustomCssSource.removeAll(ORG, MIXED_CASE_ORG);
      SreeEnv.setProperty("portal.additional.scripts", null);

      for(String path : List.of("portal/format.css", "portal/a.css", "theme", "web-assets2")) {
         DataSpace.getDataSpace().delete(null, path);
      }

      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void eachSourceCountsUntilItIsRemoved(CustomCssSource source) {
      source.add();
      assertPresent(true);

      CustomCssSource.removeAll();
      assertPresent(false);
   }

   @Test
   void theBeanIsTheSharedCheck() {
      assertFalse(PortalCustomCss.getInstance().isPresent());
      CUSTOM_CSS.add();
      assertTrue(PortalCustomCss.getInstance().isPresent());
   }

   // ---- the properties ----

   @ParameterizedTest
   @ValueSource(strings = { "", " ", "   ", "\t\r\n" })
   void blankCustomCssDoesNotCount(String value) {
      SreeEnv.setProperty(CUSTOM_CSS_PROPERTY, value);
      assertPresent(false);
      assertNull(customCss.getContent().customCss());

      SreeEnv.setProperty(CUSTOM_CSS_PROPERTY, value + "a.css");
      assertPresent(true);
   }

   @ParameterizedTest
   @ValueSource(strings = { "", " ", ",", " , ,, " })
   void blankStylesDoNotCount(String value) {
      SreeEnv.setProperty(STYLES_PROPERTY, value);
      assertPresent(false);

      SreeEnv.setProperty(STYLES_PROPERTY, value + ", a.css, ");
      assertPresent(true);
      assertEquals(List.of("a.css"), customCss.getContent().styles());
   }

   // ---- the web-assets folder ----

   @Test
   void folderWithoutFilesDoesNotCount() {
      DataSpace.getDataSpace().makeDirectories("web-assets");
      assertPresent(false);
      DataSpace.getDataSpace().makeDirectories("web-assets/x.css/empty");
      assertTrue(DataSpace.getDataSpace().isDirectory("web-assets/x.css"), "premise");
      assertPresent(false);

      addFile("web-assets/x.css", "real.css");
      assertPresent(true);
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "a.js", "sub/deep/b.js", "a.css.map", "css", "acss", "a.css.bak", "a.scss", "readme.txt",
      "logo.png", "x.css/readme.txt"
   })
   void otherFilesDoNotCount(String path) {
      addAsset(path);
      assertEquals(List.of(path), customCss.getContent().webAssets(), "premise");
      assertPresent(false);

      addFile("web-assets", "a.css");
      assertPresent(true);
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "a.css", "A.CSS", "a.Css", ".css", "x.css/real.css", "1/2/3/4/5/deep.css", "format.css"
   })
   void styleSheetsCountAtAnyDepth(String path) {
      addAsset("a.js");
      assertPresent(false);
      addAsset(path);
      assertPresent(true);
   }

   @Test
   void otherSettingsAndFoldersDoNotCount() {
      SreeEnv.setProperty("portal.additional.scripts", "a.js,b.css");
      addFile("portal", "format.css");
      addFile("portal", "a.css");
      addFile("theme", "a.css");
      addFile("web-assets2", "a.css");
      assertPresent(false);
   }

   // ---- the folder before and after the page controller is created ----

   @Test
   void folderCreatedAfterItWasRecordedDoesNotCount() {
      customCss.recordWebAssets();
      WEB_ASSETS.add();
      assertPresent(false);

      // a restart
      customCss.recordWebAssets();
      assertPresent(true);
   }

   @Test
   void recordedFolderIsStillListedEachTime() {
      addAsset("a.js");
      customCss.recordWebAssets();
      assertPresent(false);

      addAsset("sub/a.css");
      assertPresent(true);

      DataSpace.getDataSpace().delete(null, "web-assets");
      assertPresent(false);

      WEB_ASSETS.add();
      assertPresent(true);
   }

   // ---- organizations ----

   @ParameterizedTest
   @ValueSource(strings = { ORG, MIXED_CASE_ORG })
   void organizationValue(String org) {
      for(String property : new String[] { CUSTOM_CSS_PROPERTY, STYLES_PROPERTY }) {
         SreeEnv.setProperty(orgProperty(org, property), "a.css");
         assertPresent(org, true);
         assertPresent("other", false);
         assertPresent(false);

         // a blank value hides the site's, as for any other property
         SreeEnv.setProperty(orgProperty(org, property), " ");
         SreeEnv.setProperty(property, "site.css");
         assertPresent(org, false);
         assertPresent("other", true);
         assertPresent(true);

         SreeEnv.setProperty(orgProperty(org, property), null);
         assertPresent(org, true);
         SreeEnv.setProperty(property, null);
         assertPresent(org, false);
      }
   }

   @Test
   void theFolderIsTheWholeSites() {
      SreeEnv.setProperty(orgProperty(ORG, CUSTOM_CSS_PROPERTY), "");
      WEB_ASSETS.add();
      assertPresent(ORG, true);
      assertPresent("other", true);
      assertPresent(true);
   }

   private static void addAsset(String path) {
      int index = path.lastIndexOf('/');
      addFile(index < 0 ? "web-assets" : "web-assets/" + path.substring(0, index),
              path.substring(index + 1));
   }

   /** Without a principal on the thread, which is the site value. */
   private void assertPresent(boolean present) {
      assertNull(ThreadContext.getContextPrincipal());
      assertEquals(present, customCss.isPresent((String) null), "site");
      assertEquals(present, customCss.isPresent(), "thread");
      assertEquals(present, customCss.getContent().isPresent(), "content");
   }

   /** For an explicit organization, and for the same one through the thread's principal. */
   private void assertPresent(String org, boolean present) {
      assertEquals(present, customCss.isPresent(org), "organization " + org);
      ThreadContext.setContextPrincipal(new SRPrincipal(
         new IdentityID("alice", org), new IdentityID[0], new String[0], org, 1L));

      try {
         assertEquals(present, customCss.isPresent(), "thread of " + org);
         assertEquals(present, customCss.getContent().isPresent(), "content of " + org);
      }
      finally {
         ThreadContext.setContextPrincipal(null);
      }
   }
}
