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

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84488: the Pinboard (the portal tab and the user's set of Pins) must not be called
 * "Dashboard" in the UI. A repository dashboard (viewsheet) keeps the word Dashboard.
 * <p>
 * The catalog test cannot see a string that is hard-coded in a template, or a template that
 * points at a shared "Dashboard" key. This test scans the templates and components that
 * show the Pinboard, resolves every {@code _#(...)} token (and every {@code title:"..."}
 * literal) through srinter.properties and fails if the shown text names a dashboard.
 * <p>
 * A token that really means a repository dashboard goes on {@link #ALLOWED} with the reason.
 * Add a new Pinboard source file to {@link #FILES}; this list only names files that exist
 * on this branch, and the test fails if one of them has moved.
 */
@Tag("core")
class PinboardWordingSourceScanTest {
   private static final String PORTAL = "../web/projects/portal/src/app/portal/";
   private static final String EM = "../web/projects/em/src/app/settings/";

   private static final List<String> FILES = List.of(
      PORTAL + "dashboard/dashboard-tab.component.html",
      PORTAL + "dashboard/landing/dashboard-landing.component.html",
      PORTAL + "dashboard/dashboard-tab.component.ts",
      PORTAL + "dialog/arrange-dashboard-dialog.component.html",
      PORTAL + "dialog/arrange-dashboard-dialog.component.ts",
      PORTAL + "dialog/edit-dashboard-dialog.component.html",
      PORTAL + "dialog/edit-dashboard-dialog.component.ts",
      EM + "presentation/presentation-dashboard-settings-view/" +
         "presentation-dashboard-settings-view.component.html",
      EM + "presentation/presentation-dashboard-settings-view/" +
         "presentation-dashboard-settings-view.component.ts",
      EM + "content/repository/dashboard/repository-dashboard-settings-view/" +
         "repository-dashboard-settings-view.component.html",
      EM + "content/repository/dashboard/repository-dashboard-settings-view/" +
         "repository-dashboard-settings-view.component.ts",
      EM + "content/repository/dashboard/repository-dashboard-settings-page/" +
         "repository-dashboard-settings-page.component.html",
      EM + "content/repository/dashboard/repository-dashboard-folder-settings-view/" +
         "repository-folder-dashboard-settings-view.component.html",
      EM + "content/repository/dashboard/repository-dashboard-folder-settings-page/" +
         "repository-folder-dashboard-settings-page.component.html",
      "../web/projects/shared/data/repository-entry-helper.ts");

   /** (file name suffix, key) mapped to the reason the text may keep the word Dashboard. */
   private static final Map<String, String> ALLOWED = Map.of(
      "presentation-dashboard-settings-view.component.html|Dashboard",
      "card title; the card also holds Drill Tabs Top, a viewer dashboard option (Bug #84488 D1)",
      "presentation-dashboard-settings-view.component.ts|Dashboard",
      "@Searchable title of the same card, matches the nav link Dashboard Settings (D1)",
      "repository-dashboard-settings-view.component.html|Select Viewsheet",
      "the repository dashboard a Pin points at",
      "repository-dashboard-settings-view.component.html|viewer.viewsheet.nameEmpty",
      "required message of the target-dashboard select, a repository dashboard",
      "dashboard-landing.component.html|Keep your favored dashboards here",
      "empty-state headline: the dashboards are the repository dashboards being pinned",
      "dashboard-landing.component.html|Pin dashboards you return to often so your Pinboard " +
         "becomes your quick access area for everyday analysis.",
      "the dashboards are the repository dashboards being pinned",
      "dashboard-landing.component.html|Use Settings to add dashboards to your Pinboard and " +
         "arrange the ones you want to keep close at hand.",
      "the dashboards are the repository dashboards being pinned",
      "repository-entry-helper.ts|Viewsheets",
      "meta label of the VIEWSHEET entry type, a repository dashboard (DASHBOARD is Pins)");

   private static final Pattern DASHBOARD_WORD =
      Pattern.compile("\\bdashboards?\\b", Pattern.CASE_INSENSITIVE);
   private static final Pattern TITLE = Pattern.compile("title\\s*:\\s*([\"'])(.*?)\\1");

   private static final Properties props = new Properties();

   @BeforeAll
   static void load() throws Exception {
      try(InputStream in = PinboardWordingSourceScanTest.class
         .getResourceAsStream("/inetsoft/util/srinter.properties");
         InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
      {
         props.load(reader);
      }
   }

   @Test
   void everyListedFileExists() {
      for(String file : FILES) {
         assertTrue(Files.isRegularFile(resolve(file)), "Pinboard source file not found: " + file);
      }
   }

   @Test
   void pinboardTemplatesDoNotNameADashboard() throws Exception {
      List<String> failures = new ArrayList<>();
      Set<String> used = new HashSet<>();

      for(String file : FILES) {
         String name = Path.of(file).getFileName().toString();
         String source = Files.readString(resolve(file), StandardCharsets.UTF_8);

         for(String key : keys(source)) {
            String shown = props.getProperty(key, key);

            if(!DASHBOARD_WORD.matcher(shown).find()) {
               continue;
            }

            String id = name + "|" + key;

            if(ALLOWED.containsKey(id)) {
               used.add(id);
            }
            else {
               failures.add(file + ": \"" + key + "\" shows \"" + shown + "\"");
            }
         }
      }

      assertTrue(failures.isEmpty(),
                 "Pinboard strings must say Pinboard or Pin (see the glossary in " +
                    "claude/angular-ui.md), or be allowed with a reason:\n" +
                    String.join("\n", failures));
      // a stale allow-list entry hides a later regression of the same key
      Set<String> stale = new TreeSet<>(ALLOWED.keySet());
      stale.removeAll(used);
      assertTrue(stale.isEmpty(), "allow-list entries no longer needed: " + stale);
   }

   @Test
   void welcomePageCardNamesThePinboard() throws Exception {
      // epic only: the welcome page also holds viewsheet strings, so only its Pinboard card is checked
      String source = Files.readString(resolve(PORTAL + "report/welcome/welcome-page.component.html"),
                                       StandardCharsets.UTF_8);
      int start = source.indexOf("navigateToPinboard()");
      int end = source.indexOf("_#(js:Open Pinboard)");
      assertTrue(start > 0 && end > start, "Pinboard card not found on the welcome page");
      String card = source.substring(start, end);
      assertTrue(card.contains("_#(js:Pinboard)"), card);
      assertFalse(card.contains("personal set of dashboards"), card);
      assertTrue(card.contains("to your Pinboard"), card);
   }

   @Test
   void parserFindsTokensWithParentheses() {
      List<String> keys = keys(
         "<a>_#(Plain)</a> <b title=\"_#(js:No tables (yet))\"></b> _#(Dashboard) {title: \"X\"}");
      assertEquals(List.of("Plain", "No tables (yet)", "Dashboard", "X"), keys);
   }

   /** The catalog keys of the source: every _#(...) token, "js:" stripped, and title literals. */
   static List<String> keys(String source) {
      List<String> keys = new ArrayList<>();
      int from = 0;

      while(true) {
         int start = source.indexOf("_#(", from);

         if(start < 0) {
            break;
         }

         int depth = 1;
         int i = start + 3;

         while(i < source.length() && depth > 0) {
            char c = source.charAt(i);

            if(c == '(') {
               depth++;
            }
            else if(c == ')') {
               depth--;
            }

            i++;
         }

         assertEquals(0, depth, "unbalanced _#( token at offset " + start);
         String key = source.substring(start + 3, i - 1);
         keys.add(key.startsWith("js:") ? key.substring(3) : key);
         from = i;
      }

      Matcher m = TITLE.matcher(source);

      while(m.find()) {
         keys.add(m.group(2));
      }

      return keys;
   }

   private static Path resolve(String relativePath) {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      return Path.of(basedir).resolve(relativePath).normalize();
   }
}
