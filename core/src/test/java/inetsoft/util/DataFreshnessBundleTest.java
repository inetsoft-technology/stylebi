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

import java.io.*;
import java.nio.file.*;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83868 criteria 18 and C6: the resource bundle values. Expected strings are the ones of
 * the issue text. Reads the property files directly, no Catalog and no Spring bean.
 */
@Tag("core")
class DataFreshnessBundleTest {
   private static Properties load(Path path) throws IOException {
      Properties props = new Properties();

      try(InputStream in = Files.newInputStream(path)) {
         props.load(in);
      }

      return props;
   }

   private static Properties core() throws IOException {
      Properties props = new Properties();

      try(InputStream in = DataFreshnessBundleTest.class
         .getResourceAsStream("/inetsoft/util/srinter.properties"))
      {
         props.load(in);
      }

      return props;
   }

   private static void assertNew(Properties p) {
      assertEquals("Refresh data", p.getProperty("Refresh Viewsheet"));
      assertEquals("Data is ready. Refresh data?", p.getProperty("vs.mv.complete"));
      assertEquals("Refresh data - Run all queries again for the latest data",
                   p.getProperty("viewer.refresh.tooltip"));
      assertEquals("Reload - data comes from a materialized view, updated on its own schedule",
                   p.getProperty("viewer.refresh.tooltip.mv"));
      assertEquals("Data as of {0}", p.getProperty("viewer.dataStamp.asOf"));
      assertEquals("MV data", p.getProperty("viewer.dataStamp.mv"));
   }

   @Test
   void coreBundle() throws IOException {
      Properties p = core();
      assertNew(p);
      assertEquals("Refresh Dashboard", p.getProperty("Refresh Viewsheet (embed)"));
      assertEquals("Refresh Dashboard after Submit", p.getProperty("Refresh Viewsheet after Submit"));
   }

   @Test
   void localizedBundles() throws IOException {
      Path dir = Paths.get("..", "community-examples", "localize");

      if(!Files.isDirectory(dir)) {
         dir = Paths.get("community-examples", "localize");
      }

      if(!Files.isDirectory(dir)) {
         return;
      }

      for(String locale : new String[] { "en_US", "fr_FR", "ja_JP", "zh_CN" }) {
         Properties p = load(dir.resolve("srinter_" + locale + ".properties"));
         assertEquals("Refresh data", p.getProperty("Refresh Viewsheet"), locale);
         assertEquals("Data is ready. Refresh data?", p.getProperty("vs.mv.complete"), locale);
         assertEquals("Data as of {0}", p.getProperty("viewer.dataStamp.asOf"), locale);
         assertEquals("MV data", p.getProperty("viewer.dataStamp.mv"), locale);
         assertEquals("Refresh data - Run all queries again for the latest data",
                      p.getProperty("viewer.refresh.tooltip"), locale);
         assertEquals("Reload - data comes from a materialized view, updated on its own schedule",
                      p.getProperty("viewer.refresh.tooltip.mv"), locale);
      }

      assertEquals("Refresh Dashboard",
                   load(dir.resolve("srinter_en_US.properties")).getProperty("Refresh Viewsheet (embed)"));
      assertEquals("\u30c0\u30c3\u30b7\u30e5\u30dc\u30fc\u30c9\u3092\u66f4\u65b0",
                   load(dir.resolve("srinter_ja_JP.properties")).getProperty("Refresh Viewsheet (embed)"));
      assertEquals("\u5237\u65b0\u4eea\u8868\u677f",
                   load(dir.resolve("srinter_zh_CN.properties")).getProperty("Refresh Viewsheet (embed)"));
      assertEquals("Rafra\u00eechir le Tableau de Bord",
                   load(dir.resolve("srinter_fr_FR.properties")).getProperty("Refresh Viewsheet (embed)"));
   }
}
