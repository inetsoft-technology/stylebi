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
package inetsoft.web.service;

import inetsoft.test.*;
import inetsoft.util.Catalog;
import inetsoft.util.FileSystemService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #83868 criteria 16, 18.1 and 18.3: runs the real {@link LocalizationService} substitution
 * on the real viewer sources, as the server does for the portal build. The iframe toolbar
 * definition of Refresh must come out as "Refresh Dashboard" (not the raw key), the button
 * text, the mobile label and the tooltips as the new texts.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RefreshLabelLocalizeTest {
   private static final String VIEWER = "../web/projects/portal/src/app/vsobjects/viewer-app.component.";

   @Test
   void embedDefinitionKeepsTheOldName() throws IOException {
      String out = localize(VIEWER + "ts");

      assertTrue(out.contains("name: \"Refresh Dashboard\","), "embed definition name not resolved");
      assertFalse(out.contains("Refresh Viewsheet"), "an unresolved key is left in the viewer");
      assertTrue(out.contains("label: () => \"Refresh data\""), "mobile label");
      assertTrue(out.contains("\"Refresh data - Run all queries again for the latest data\""));
      assertTrue(out.contains(
         "\"Reload - data comes from a materialized view, updated on its own schedule\""));
      assertTrue(out.contains("\"Data as of %s$0\""), "stamp template");
      assertTrue(out.contains("\"MV data\""));
   }

   @Test
   void buttonTextIsRefreshData() throws IOException {
      String out = localize(VIEWER + "html");

      assertTrue(out.contains("<span class=\"visually-hidden\">Refresh data</span>"));
      assertFalse(out.contains("Refresh Dashboard\n"), "old label still in the template");
   }

   private static String localize(String path) throws IOException {
      LocalizationService service = new LocalizationService(mock(FileSystemService.class));
      Catalog catalog = Catalog.getResCatalog(
         Catalog.DEFAULT_RESOURCE, Catalog.DEFAULT_RESOURCE, Locale.US);
      StringWriter writer = new StringWriter();
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");

      try(Reader reader = Files.newBufferedReader(
         Path.of(basedir).resolve(path).normalize(), StandardCharsets.UTF_8))
      {
         service.localize(reader, writer, catalog);
      }

      return writer.toString();
   }
}
