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
package inetsoft.uql.viewsheet.internal;

import inetsoft.sree.SreeEnv;
import inetsoft.test.dc.DcShape;
import inetsoft.util.Catalog;
import inetsoft.util.DataCacheSweeper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static inetsoft.uql.viewsheet.internal.DateComparisonPairTest.custom;
import static inetsoft.uql.viewsheet.internal.DateComparisonPairTest.date;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The labels under the locale provider the Docker image and the scheduler run with. Java reads
 * the option at its start only, so they are made in a JVM of their own.
 */
@Tag("core")
class DateComparisonLabelProviderTest {
   @Test
   void theLabelsAreTheSameWithBothProviders(@TempDir Path dir) throws Exception {
      assumeTrue(Runtime.version().feature() < 23, "JDK 23 removed the COMPAT locale provider");
      List<String> standard = run(dir, "CLDR,COMPAT");
      List<String> compat = run(dir, "COMPAT,SPI");

      assertEquals("templates: true", standard.remove(0));
      assertEquals("templates: false", compat.remove(0), "the option has no effect");
      assertEquals(4 * (12 * 4 + 1), standard.size());
      assertEquals(standard, compat);
      assertTrue(compat.containsAll(List.of(
         "en_US vs 2020", "en_US vs Sep", "en_US vs Dec 2020", "en_US vs week of Jul 25",
         "en_US vs week of Dec 27, 2020",
         "en_US vs Aug 1, 2020 \u2013 Aug 17, 2020", "fr_FR vs ao\u00fbt")), compat::toString);
   }

   private static List<String> run(Path dir, String providers) throws Exception {
      Path result = dir.resolve("labels.txt");
      Path log = dir.resolve("log.txt");
      Files.deleteIfExists(result);
      // the class path can be longer than a Windows command line
      Path classPath = dir.resolve("classpath.args");
      Files.writeString(
         classPath, "-cp \"" + System.getProperty("java.class.path").replace("\\", "\\\\") + "\"",
         Charset.forName(System.getProperty("native.encoding")));
      Process process = new ProcessBuilder(
         Path.of(System.getProperty("java.home"), "bin", "java").toString(),
         "-Djava.locale.providers=" + providers, "-Duser.language=en", "-Duser.country=US",
         "-Duser.timezone=America/New_York", "-Djava.awt.headless=true",
         "-Dbasedir=" + System.getProperty("basedir"),
         "@" + classPath, Labels.class.getName(), result.toString())
         .redirectErrorStream(true).redirectOutput(log.toFile()).directory(dir.toFile()).start();

      try {
         assertTrue(process.waitFor(2, TimeUnit.MINUTES), "timed out");
         assertEquals(0, process.exitValue(), () -> read(log.toFile()));
      }
      finally {
         process.destroyForcibly();
      }

      return new ArrayList<>(Files.readAllLines(result));
   }

   private static String read(File log) {
      try {
         return Files.readString(log.toPath());
      }
      catch(Exception ex) {
         return ex.toString();
      }
   }

   static class Labels {
      public static void main(String[] args) throws Exception {
         List<String> lines = new ArrayList<>();
         lines.add("templates: " + hasTemplates());

         // in place of a Spring context, which takes longer than the labels
         try(MockedStatic<SreeEnv> env = Mockito.mockStatic(SreeEnv.class);
             MockedStatic<DataCacheSweeper> sweeper =
                Mockito.mockStatic(DataCacheSweeper.class, Mockito.RETURNS_MOCKS))
         {
            for(Locale locale : new Locale[] { Locale.US, Locale.FRANCE, Locale.JAPAN,
                                               Locale.CHINA })
            {
               Catalog catalog = DateComparisonLabelTest.catalog(locale.toString());

               for(int month = 1; month <= 12; month++) {
                  for(String shape : new String[] { "Y-all-gM", "Q-all-gM", "M-all-gD",
                                                    "W-all-gD" })
                  {
                     DateComparisonInfo dc = DcShape.byId(shape).toInfo(
                        String.format("2021-%02d-03", month), false, true,
                        DateComparisonInfo.VALUE, 2, true);
                     lines.add(locale + " " + label(dc, catalog, locale));
                  }
               }

               lines.add(locale + " " + label(custom(new String[][] {
                  { "2020-08-01", "2020-08-17" }, { "2021-08-01", "2021-08-17" } }),
                  catalog, locale));
            }
         }

         Files.write(Path.of(args[0]), lines);
         System.exit(0);
      }

      private static String label(DateComparisonInfo dc, Catalog catalog, Locale locale) {
         return DateComparisonLabel.getLabel(dc, catalog, locale, date("2026-12-22"));
      }

      private static boolean hasTemplates() {
         try {
            DateTimeFormatter.ofLocalizedPattern("MMM").format(LocalDate.of(2020, 8, 1));
            return true;
         }
         catch(Exception ex) {
            return false;
         }
      }
   }
}
