/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.richtitle;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The progress run's catalog strings in the five catalog files.
 */
@Tag("core")
class RichTitleProgressCatalogTest {
   @Test
   void everyKeyIsInEveryCatalog() throws Exception {
      List<String> failures = new ArrayList<>();

      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);

         for(String key : KEYS) {
            if(!bundle.containsKey(key)) {
               failures.add(file + ": " + key);
            }
         }
      }

      assertTrue(failures.isEmpty(), "missing keys:\n  " + String.join("\n  ", failures));
   }

   @Test
   void theEnglishValueIsTheKey() throws Exception {
      for(String file : List.of(CORE, EN)) {
         PropertyResourceBundle bundle = load(file);

         for(String key : KEYS) {
            assertEquals(key, value(bundle, file, key), file);
         }
      }
   }

   @Test
   void everyKeyIsTranslated() throws Exception {
      for(String file : List.of(FR, JA, ZH)) {
         PropertyResourceBundle bundle = load(file);

         for(String key : KEYS) {
            String value = value(bundle, file, key);
            assertFalse(value.isBlank(), file + ": " + key);
            assertNotEquals(key, value, file + " leaves it in English: " + key);
         }
      }
   }

   @Test
   void theSpokenPhraseFormatsWithItsNumber() throws Exception {
      assertEquals("72% of target", format(CORE, Locale.ENGLISH, 72L));
      assertEquals("72% of target", format(EN, Locale.US, 72L));
      assertEquals("72 % de l'objectif", format(FR, Locale.FRENCH, 72L));
      assertEquals("\u76ee\u6a19\u306e 72%", format(JA, Locale.JAPANESE, 72L));
      assertEquals("\u76ee\u6807\u7684 72%", format(ZH, Locale.SIMPLIFIED_CHINESE, 72L));
   }

   @Test
   void theSpokenPhraseKeepsItsNumberAtEveryValue() throws Exception {
      for(String file : FILES) {
         for(long n : new long[] { 0, 100, 118, -15 }) {
            String spoken = format(file, Locale.ROOT, n);
            assertTrue(spoken.contains(Long.toString(n)), file + ": " + spoken);
            assertFalse(spoken.contains("{"), file + ": " + spoken);
         }
      }
   }

   @Test
   void webStringsKeepTheirApostrophesSingle() throws Exception {
      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);

         for(String key : KEYS) {
            if(!key.equals(SPOKEN)) {
               assertFalse(value(bundle, file, key).contains("''"), file + ": " + key);
            }
         }
      }
   }

   @Test
   void theRunListNamesTheBarAsItsButtonDoes() throws Exception {
      Map<String, String> words = Map.of(CORE, "Progress", EN, "Progress", FR, "Progression",
                                         JA, "\u9032\u6357", ZH, "\u8fdb\u5ea6");

      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);
         assertEquals(words.get(file), value(bundle, file, "richTitle.run.progress"), file);
         assertEquals("+ " + words.get(file), value(bundle, file, "+ Progress"), file);
      }
   }

   // the Gantt tooltip and binding pane use these
   @Test
   void theChartsProgressKeyIsLeftAlone() throws Exception {
      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);
         assertEquals("Progress", value(bundle, file, "Progress"), file);
         assertEquals("Numeric Measure (0 to 1)", value(bundle, file, "Progress Measure"), file);
      }
   }

   @Test
   void theMissingTextTipSaysABlankIsADash() throws Exception {
      Map<String, String> dashes = Map.of(CORE, "dash", EN, "dash", FR, "tiret",
                                          JA, "\u30c0\u30c3\u30b7\u30e5",
                                          ZH, "\u7834\u6298\u53f7");
      String was = "Screen readers say this when the value or the target is missing, or the " +
         "target is zero or negative. The bar then shows its track only.";

      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);
         String dash = dashes.get(file);
         assertTrue(value(bundle, file, was + " Leave blank to say a dash.").contains(dash), file);
         // the same word as the text run's tip
         assertTrue(value(bundle, file, "Shown in place of a missing value. Leave blank to show " +
            "a dash.").contains(dash), file);
         assertFalse(bundle.containsKey(was), file);
      }
   }

   @Test
   void noKeyEndsAWebTagEarly() {
      for(String key : KEYS) {
         assertFalse(key.contains(")"), key);
      }
   }

   private static String format(String file, Locale locale, long n) throws Exception {
      PropertyResourceBundle bundle = load(file);
      return new MessageFormat(value(bundle, file, SPOKEN), locale).format(new Object[] { n });
   }

   private static String value(PropertyResourceBundle bundle, String file, String key) {
      assertTrue(bundle.containsKey(key), file + " has no " + key);
      return bundle.getString(key);
   }

   private static PropertyResourceBundle load(String relativePath) throws Exception {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      Path file = Path.of(basedir).resolve(relativePath).normalize();
      assertTrue(Files.isRegularFile(file), "Catalog bundle not found: " + file);

      try(InputStream in = Files.newInputStream(file)) {
         return new PropertyResourceBundle(in);
      }
   }

   private static final String CORE = "src/main/resources/inetsoft/util/srinter.properties";
   private static final String LOCALIZE = "../community-examples/localize/srinter_";
   private static final String EN = LOCALIZE + "en_US.properties";
   private static final String FR = LOCALIZE + "fr_FR.properties";
   private static final String JA = LOCALIZE + "ja_JP.properties";
   private static final String ZH = LOCALIZE + "zh_CN.properties";
   private static final List<String> FILES = List.of(CORE, EN, FR, JA, ZH);

   private static final String SPOKEN = "{0}% of target";

   private static final List<String> KEYS = List.of(
      SPOKEN,
      "+ Progress",
      "Fixed",
      "Track",
      "Width in pixels",
      "If the value or target is missing, screen readers say",
      "Screen readers say this when the value or the target is missing, or the target is " +
         "zero or negative. The bar then shows its track only. Leave blank to say a dash.",
      "Driver: the ratio of value to target",
      "Empty: the ratio",
      "Hide when the value or target is missing",
      "In an Auto column the bar stays at 40 px unless another cell makes the column wider.",
      "From 2 to 16 px.",
      "From 16 to 1000 px.",
      "Highlight rules read this number.",
      "The number that highlight rules check. Leave it empty to use the ratio of value to " +
         "target.",
      "Missing means the value or the target is empty, NaN, infinite or not a number, or the " +
         "target is zero or negative. A line or cell left empty takes no space.");
}
