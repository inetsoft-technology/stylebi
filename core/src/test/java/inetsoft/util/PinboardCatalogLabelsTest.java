/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.PropertyResourceBundle;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #80984: the Pinned/Portal Dashboard feature is called Pinboard. The pinboard labels
 * must have their own catalog keys so the shared "Dashboard" strings (audit bookmark
 * history, schedule dashboard action, viewsheet pickers) keep their wording.
 * <p>
 * Bug #84060: the portal tab label, the landing card and the messages the tab raises use
 * the same wording. The portal tab sites use the existing "Pinboard" key; the messages
 * keep their keys and only change their values, in all five catalog files.
 */
@Tag("core")
class PinboardCatalogLabelsTest {
   private static final Properties props = new Properties();

   @BeforeAll
   static void load() throws Exception {
      try(InputStream in = PinboardCatalogLabelsTest.class
         .getResourceAsStream("/inetsoft/util/srinter.properties");
         InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
      {
         props.load(reader);
      }
   }

   @Test
   void pinboardLabelsUsePinboardWording() {
      assertEquals("Pinboard Tab", props.getProperty("Pinboard Tab"));
      assertEquals("User Pinboard Tab", props.getProperty("User Pinboard Tab"));
      assertEquals("Pinboard", props.getProperty("Pinboard"));
      assertEquals("Pinboard Configuration", props.getProperty("Pinboard Configuration"));
      assertEquals("Arrange Pinboard", props.getProperty("Arrange Pinboard"));
      assertEquals("Pin", props.getProperty("Pin"));
      assertEquals("Pin Name", props.getProperty("Pin Name"));
      assertEquals("Edit Pin", props.getProperty("Edit Pin"));
      assertEquals("Select Pin", props.getProperty("Select Pin"));
      assertEquals("New Pin", props.getProperty("New Pin"));
   }

   @Test
   void oldPinboardOnlyKeysAreRemoved() {
      assertNull(props.getProperty("Portal Dashboard Tab"));
      assertNull(props.getProperty("User Portal Dashboard Tab"));
      assertNull(props.getProperty("Dashboard Configuration"));
      assertNull(props.getProperty("Arrange Dashboards"));
      assertNull(props.getProperty("Edit Dashboard"));
   }

   @Test
   void sharedDashboardLabelsAreUnchanged() {
      assertEquals("Dashboard", props.getProperty("Dashboard"));
      assertEquals("Dashboard Name", props.getProperty("Dashboard Name"));
      assertEquals("Select Dashboard", props.getProperty("Select Dashboard"));
      assertEquals("Select Dashboard", props.getProperty("Select Viewsheet"));
   }

   /** Messages raised by the Pinboard tab; the item is a "Pin". */
   private static final List<String> PIN_MESSAGE_KEYS = List.of(
      "viewer.portalDashBoardDes", "em.common.dashboardDelete",
      "viewer.dashboardDeleteError", "viewer.dashboard.nameValid");

   /** The permission message names the page, so it uses the "Pinboard" term. */
   private static final String PINBOARD_PAGE_KEY = "em.security.permit.dashboard";

   @Test
   void portalDashboardsKeyIsRemoved() {
      assertNull(props.getProperty("Portal Dashboards"));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("bundles")
   void tabMessagesUsePinWording(String relativePath, String dashboard, List<String> oldTerms)
      throws Exception
   {
      PropertyResourceBundle bundle = load(resolve(relativePath));
      assertFalse(bundle.containsKey("Portal Dashboards"), "Portal Dashboards must be removed");
      assertEquals(dashboard, bundle.getString("Dashboard"),
                   "the shared Dashboard key must keep its (viewsheet) wording");

      String pin = bundle.getString("Pin").toLowerCase(Locale.ROOT);
      String pinboard = bundle.getString("Pinboard").toLowerCase(Locale.ROOT);
      assertNotEquals(dashboard.toLowerCase(Locale.ROOT), pin);

      for(String key : PIN_MESSAGE_KEYS) {
         assertTermUsage(bundle, key, pin, oldTerms);
      }

      assertTermUsage(bundle, PINBOARD_PAGE_KEY, pinboard, oldTerms);
   }

   private static void assertTermUsage(PropertyResourceBundle bundle, String key, String term,
                                       List<String> oldTerms)
   {
      String value = bundle.getString(key).toLowerCase(Locale.ROOT);
      assertTrue(value.contains(term), key + " should contain '" + term + "': " + value);

      for(String old : oldTerms) {
         assertFalse(value.contains(old.toLowerCase(Locale.ROOT)),
                     key + " still contains '" + old + "': " + value);
      }
   }

   static Stream<Arguments> bundles() {
      String loc = "../community-examples/localize/srinter_";
      return Stream.of(
         Arguments.of("src/main/resources/inetsoft/util/srinter.properties", "Dashboard",
                      List.of("Dashboard")),
         Arguments.of(loc + "en_US.properties", "Dashboard", List.of("Dashboard")),
         Arguments.of(loc + "fr_FR.properties", "Tableau de bord", List.of("tableau de bord")),
         Arguments.of(loc + "ja_JP.properties", "\u30c0\u30c3\u30b7\u30e5\u30dc\u30fc\u30c9",
                      List.of("\u30c0\u30c3\u30b7\u30e5\u30dc\u30fc\u30c9")),
         Arguments.of(loc + "zh_CN.properties", "\u4eea\u8868\u76d8",
                      List.of("\u4eea\u8868\u76d8", "\u4eea\u8868\u677f")));
   }

   private static PropertyResourceBundle load(Path file) throws Exception {
      assertTrue(Files.isRegularFile(file), "Catalog bundle not found: " + file);

      try(InputStream in = Files.newInputStream(file)) {
         return new PropertyResourceBundle(in);
      }
   }

   private static Path resolve(String relativePath) {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      return Path.of(basedir).resolve(relativePath).normalize();
   }
}
