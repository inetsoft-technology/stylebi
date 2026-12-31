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
package inetsoft.uql.viewsheet.internal.richtitle;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The strings of the icon and trend runs in the five catalog files.
 */
@Tag("core")
class IconTrendCatalogTest {
   @Test
   void everyKeyIsInEveryCatalog() throws Exception {
      List<String> failures = new ArrayList<>();

      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);

         for(String key : keys()) {
            if(!bundle.containsKey(key) || bundle.getString(key).isBlank()) {
               failures.add(file + ": " + key);
            }
         }
      }

      assertTrue(failures.isEmpty(), "missing:\n  " + String.join("\n  ", failures));
      assertEquals(40 + 7 + 8, keys().size());
   }

   @Test
   void theEnglishFilesAgree() throws Exception {
      PropertyResourceBundle base = load(CORE);
      PropertyResourceBundle english = load(EN);

      for(String key : keys()) {
         assertEquals(base.getString(key), english.getString(key), key);

         if(!key.startsWith("richTitle.")) {
            assertEquals(key, base.getString(key));
         }
      }
   }

   @Test
   void everyKeyIsTranslated() throws Exception {
      PropertyResourceBundle base = load(CORE);

      for(String file : List.of(FR, JA, ZH)) {
         PropertyResourceBundle bundle = load(file);

         for(String key : keys()) {
            // the same word in French
            if(!file.equals(FR) || !SAME_IN_FRENCH.contains(key)) {
               assertNotEquals(base.getString(key), bundle.getString(key), file + ": " + key);
            }
         }
      }
   }

   // two icons of one name can't be told apart in the list
   @Test
   void noTwoIconsShareALabel() throws Exception {
      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);
         Set<String> labels = new HashSet<>();

         for(IconShape icon : IconShape.values()) {
            String label = bundle.getString("richTitle.icon." + icon.getName());
            assertTrue(labels.add(label), file + ": " + label);
         }
      }
   }

   @Test
   void theSpokenPhraseNamesBothValues() throws Exception {
      Map<String, String> said = Map.of(
         CORE, "trend from $30 to $41", EN, "trend from $30 to $41",
         FR, "tendance de $30 \u00e0 $41",
         JA, "\u30c8\u30ec\u30f3\u30c9 $30 \u304b\u3089 $41",
         ZH, "\u8d8b\u52bf\u4ece $30 \u5230 $41");

      for(String file : FILES) {
         assertEquals(said.get(file), new MessageFormat(load(file).getString(SPOKEN))
            .format(new Object[] { "$30", "$41" }), file);
      }
   }

   @Test
   void noKeyEndsAWebTagEarly() {
      keys().forEach(key -> assertFalse(key.contains(")"), key));
   }

   private static List<String> keys() {
      return Stream.concat(KEYS.stream(), Arrays.stream(IconShape.values())
         .map(icon -> "richTitle.icon." + icon.getName())).toList();
   }

   private static PropertyResourceBundle load(String relativePath) throws Exception {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      Path file = Path.of(basedir).resolve(relativePath).normalize();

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

   private static final String SPOKEN = "trend from {0} to {1}";
   private static final List<String> KEYS = List.of(
      SPOKEN,
      "+ Icon",
      "+ Trend",
      "From 8 to 64 px.",
      "From 12 to 200 px.",
      "From 24 to 1000 px.",
      "In an Auto column the trend stays at 40 px unless another cell makes the column wider.",
      "The number that highlight rules check, so the run can react to a value it doesn't show.",
      "richTitle.run.icon",
      "richTitle.run.trend",
      "richTitle.trend.line",
      "richTitle.trend.area",
      "richTitle.trend.bars",
      "richTitle.endDot",
      "richTitle.inCircle");
   private static final Set<String> SAME_IN_FRENCH = Set.of(
      "richTitle.icon.message", "richTitle.icon.currency-dollar", "richTitle.icon.world",
      "richTitle.icon.file-text");
}
