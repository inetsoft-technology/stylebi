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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The composer's strings for KPI cards, in the base catalog and the four locale catalogs.
 */
@Tag("core")
class KpiCardCatalogTest {
   @Test
   void everyKeyIsInEveryCatalogOnceAndTranslated() throws Exception {
      PropertyResourceBundle base = load(CORE);

      for(String file : FILES) {
         PropertyResourceBundle bundle = load(file);

         for(String key : keys()) {
            // a bundle silently keeps the last of two equal keys
            String raw = key.replace(" ", "\\ ") + "=";
            assertEquals(1, Files.readAllLines(path(file)).stream()
               .filter(line -> line.startsWith(raw)).count(), file + ": " + key);
            assertFalse(bundle.getString(key).isBlank(), file + ": " + key);
            assertFalse(key.contains(")"), "a key in a page ends at the first parenthesis");
            assertEquals(file.equals(CORE) || file.equals(EN),
                         base.getString(key).equals(bundle.getString(key)), file + ": " + key);
         }
      }
   }

   // those of the card's form are read from its pages
   private static Set<String> keys() throws Exception {
      Set<String> keys = new TreeSet<>(KEYS);

      for(String folder : FORM) {
         try(Stream<Path> files = Files.walk(path(folder))) {
            for(Path file : files.toList()) {
               Matcher key = KEY.matcher(!file.toString().matches(".*(?<!spec)[.](ts|html)") ?
                                            "" : Files.readString(file));

               while(key.find()) {
                  keys.add(key.group(1));
               }
            }
         }
      }

      load(CORE).keySet().stream().filter(key -> key.startsWith("composer.vs.kpiCard."))
         .forEach(keys::add);

      assertTrue(keys.size() > 100, "the form's keys are found: " + keys.size());
      return keys;
   }

   private static PropertyResourceBundle load(String file) throws Exception {
      try(InputStream input = Files.newInputStream(path(file))) {
         return new PropertyResourceBundle(input);
      }
   }

   private static Path path(String file) {
      return Path.of(System.getProperty("basedir")).resolve(file);
   }

   private static final Pattern KEY =
      Pattern.compile("_#\\((?:js:)?(composer[.]vs[.]kpiCard[.][\\w.]+)[)]");
   private static final List<String> FORM = List.of(
      "../web/projects/portal/src/app/composer/dialog/vs",
      "../web/projects/portal/src/app/vsobjects/dialog/rich-title");
   private static final String CORE = "src/main/resources/inetsoft/util/srinter.properties";
   private static final String LOCALES = "../community-examples/localize/srinter_";
   private static final String EN = LOCALES + "en_US.properties";
   private static final List<String> FILES = List.of(
      CORE, EN, LOCALES + "fr_FR.properties", LOCALES + "ja_JP.properties",
      LOCALES + "zh_CN.properties");
   private static final List<String> KEYS = List.of(
      "KPI Card", "Turn into a card", "Turn into plain text", "composer.vs.followContent",
      "composer.vs.kpiCard.toPlainConfirm", "composer.vs.kpiCard.parameterText",
      "composer.vs.kpiCard.expressionText", "{0} pts");
}
