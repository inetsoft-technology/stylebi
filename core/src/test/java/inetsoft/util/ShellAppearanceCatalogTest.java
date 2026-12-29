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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85037: the strings of the shell dark mode Appearance settings (Feature #80673)
 * in the base catalog and the four locale catalogs.
 */
@Tag("core")
class ShellAppearanceCatalogTest {
   // a bundle silently keeps the last of two equal keys, so this counts the raw lines
   @Test
   void everyKeyIsInEveryCatalogOnce() throws Exception {
      List<String> failures = new ArrayList<>();

      for(String file : FILES) {
         for(String key : KEYS) {
            int count = rawLines(file, key).size();

            if(count != 1) {
               failures.add(file + ": " + key + " is there " + count + " times");
            }
         }
      }

      assertNoFailures(failures);
   }

   @Test
   void englishMatchesTheBase() throws Exception {
      PropertyResourceBundle base = load(CORE);
      PropertyResourceBundle english = load(EN);

      for(String key : KEYS) {
         assertEquals(value(base, CORE, key), value(english, EN, key), key);
      }
   }

   @Test
   void everyKeyIsTranslated() throws Exception {
      PropertyResourceBundle base = load(CORE);
      List<String> failures = new ArrayList<>();

      for(String file : List.of(FR, JA, ZH)) {
         PropertyResourceBundle bundle = load(file);

         for(String key : KEYS) {
            String value = bundle.containsKey(key) ? bundle.getString(key) : "";

            if(value.isBlank() || value.equals(value(base, CORE, key))) {
               failures.add(file + ": " + key + " = '" + value + "'");
            }
         }
      }

      assertNoFailures(failures);
   }

   // a text that names an option or a control uses the word the screen shows for it
   @Test
   void optionWordsMatch() throws Exception {
      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);

         for(String key : DARK_KEYS) {
            assertContains(bundle, file, key, value(bundle, file, "Dark"));
         }

         for(String key : LIGHT_KEYS) {
            assertContains(bundle, file, key, value(bundle, file, "Light"));
         }

         assertEndsWithOption(bundle, file, SHELL + "siteSettingAllowed", SHELL + "allowed");
         assertEndsWithOption(bundle, file, SHELL + "siteSettingNotAllowed", SHELL + "notAllowed");
         assertContains(bundle, file, LOOK_AND_FEEL + "dashboardDarkMode.hint",
                        value(bundle, file, SHELL + "heading"));

         String preferences = value(bundle, file, "Preferences");
         // ja uses the same word for Settings, so the quotes mark it as the dialog's name
         assertContains(bundle, file, SHELL + "hint",
                        file.equals(JA) ? "\u300c" + preferences + "\u300d" : preferences);
      }
   }

   // Bug #85713: a dashboard set to Follow portal does not keep its own colors
   @Test
   void dashboardColorTextMentionsFollowPortal() throws Exception {
      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);
         // the English sentence uses the option as a verb, the translations quote its label
         String follow = file.equals(CORE) || file.equals(EN) ?
            "follow the portal" : value(bundle, file, "Follow portal");

         assertContains(bundle, file, PREFERENCES + "help", follow);
         assertContains(bundle, file, SHELL + "scope", follow);
      }
   }

   // these strings are shown as they are, without MessageFormat
   @Test
   void textIsPlain() throws Exception {
      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);

         for(String key : KEYS) {
            String value = value(bundle, file, key);
            assertFalse(value.contains("''"), file + " doubles an apostrophe: " + key);
            assertFalse(value.contains("{"), file + " has a placeholder: " + key);
            assertFalse(value.contains("\\"), file + " shows a backslash: " + key);

            for(String line : rawLines(file, key)) {
               assertTrue(line.chars().allMatch(c -> c < 128), file + " is not ASCII: " + key);
            }
         }
      }
   }

   private static void assertNoFailures(List<String> failures) {
      assertTrue(failures.isEmpty(),
                 failures.size() + " failures:\n  " + String.join("\n  ", failures));
   }

   private static void assertContains(PropertyResourceBundle bundle, String file, String key,
                                      String word)
   {
      String value = value(bundle, file, key);
      assertTrue(value.contains(word),
                 file + ": " + key + " should contain '" + word + "': " + value);
   }

   private static void assertEndsWithOption(PropertyResourceBundle bundle, String file, String key,
                                            String optionKey)
   {
      String value = value(bundle, file, key);
      String option = "(" + value(bundle, file, optionKey) + ")";
      assertTrue(value.endsWith(option),
                 file + ": " + key + " should end with '" + option + "': " + value);
   }

   private static String value(PropertyResourceBundle bundle, String file, String key) {
      assertTrue(bundle.containsKey(key), file + " has no " + key);
      return bundle.getString(key);
   }

   private static List<String> rawLines(String file, String key) throws Exception {
      // Latin-1 keeps each byte as one character
      return Files.readAllLines(resolve(file), StandardCharsets.ISO_8859_1).stream()
         .filter(line -> line.indexOf('=') > 0)
         .filter(line -> line.substring(0, line.indexOf('=')).trim().equals(key))
         .toList();
   }

   private static PropertyResourceBundle load(String relativePath) throws Exception {
      try(InputStream in = Files.newInputStream(resolve(relativePath))) {
         return new PropertyResourceBundle(in);
      }
   }

   private static Path resolve(String relativePath) {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      Path file = Path.of(basedir).resolve(relativePath).normalize();
      assertTrue(Files.isRegularFile(file), "Catalog bundle not found: " + file);
      return file;
   }

   private static final String CORE = "src/main/resources/inetsoft/util/srinter.properties";
   private static final String LOCALIZE = "../community-examples/localize/srinter_";
   private static final String EN = LOCALIZE + "en_US.properties";
   private static final String FR = LOCALIZE + "fr_FR.properties";
   private static final String JA = LOCALIZE + "ja_JP.properties";
   private static final String ZH = LOCALIZE + "zh_CN.properties";
   private static final List<String> FILES = List.of(CORE, EN, FR, JA, ZH);

   private static final String LOOK_AND_FEEL = "em.presentation.lookAndFeel.";
   private static final String SHELL = LOOK_AND_FEEL + "shell.";
   private static final String PREFERENCES = "portal.preferences.appearance.";

   private static final List<String> KEYS = List.of(
      "Appearance",
      LOOK_AND_FEEL + "dashboardDarkMode",
      LOOK_AND_FEEL + "dashboardDarkMode.hint",
      SHELL + "allowUsers",
      SHELL + "allowed",
      SHELL + "defaultAppearance",
      SHELL + "everyoneDark",
      SHELL + "everyoneDarkMultiTenant",
      SHELL + "everyoneLight",
      SHELL + "everyoneLightMultiTenant",
      SHELL + "heading",
      SHELL + "hint",
      SHELL + "keptChoices",
      SHELL + "notAllowed",
      SHELL + "orgEveryoneDark",
      SHELL + "orgEveryoneLight",
      SHELL + "scope",
      SHELL + "siteSettingAllowed",
      SHELL + "siteSettingDark",
      SHELL + "siteSettingLight",
      SHELL + "siteSettingNotAllowed",
      "em.settings.appearance",
      "em.settings.dark",
      PREFERENCES + "defaultDark",
      PREFERENCES + "defaultLight",
      PREFERENCES + "help",
      PREFERENCES + "locked",
      PREFERENCES + "reload");

   private static final List<String> DARK_KEYS = List.of(
      SHELL + "everyoneDark",
      SHELL + "everyoneDarkMultiTenant",
      SHELL + "orgEveryoneDark",
      SHELL + "siteSettingDark",
      PREFERENCES + "defaultDark");

   private static final List<String> LIGHT_KEYS = List.of(
      SHELL + "everyoneLight",
      SHELL + "everyoneLightMultiTenant",
      SHELL + "orgEveryoneLight",
      SHELL + "siteSettingLight",
      PREFERENCES + "defaultLight");
}
