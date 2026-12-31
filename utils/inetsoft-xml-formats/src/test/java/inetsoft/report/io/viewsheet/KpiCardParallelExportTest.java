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
package inetsoft.report.io.viewsheet;

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Two different KPI cards exported at once give the files they give one after the other.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardParallelExportTest {
   @Test
   void twoExportsAtOnceDontMix() throws Exception {
      sheet.full("Card1", new Rectangle(40, 60, 220, 100), VizMark.MODERN_LIGHT, card -> {
         card.setLabel("First");
         card.setStripes(List.of(Side.TOP));
      });
      other.full("Card1", new Rectangle(40, 60, 320, 160), VizMark.MODERN_DARK, card -> {
         card.setLabel("Second");
         card.setTinted(true);
      });
      int[] types = { FileFormatInfo.EXPORT_TYPE_HTML, FileFormatInfo.EXPORT_TYPE_PDF,
                      FileFormatInfo.EXPORT_TYPE_PNG };
      List<String> alone = new ArrayList<>();

      for(int type : types) {
         alone.add(file(sheet, type));
         alone.add(file(other, type));
         assertNotEquals(alone.get(alone.size() - 2), alone.get(alone.size() - 1), "premise");
      }

      ExecutorService threads = Executors.newFixedThreadPool(2);
      Principal principal = ThreadContext.getContextPrincipal();

      try {
         for(int round = 0; round < 3; round++) {
            for(int i = 0; i < types.length; i++) {
               int type = types[i];
               CyclicBarrier start = new CyclicBarrier(2);
               List<Future<String>> files = new ArrayList<>();

               for(KpiCardExportFixture fixture : List.of(sheet, other)) {
                  files.add(threads.submit(() -> {
                     ThreadContext.setContextPrincipal(principal);
                     start.await(30, TimeUnit.SECONDS);
                     return file(fixture, type);
                  }));
               }

               assertEquals(alone.get(2 * i), files.get(0).get(60, TimeUnit.SECONDS));
               assertEquals(alone.get(2 * i + 1), files.get(1).get(60, TimeUnit.SECONDS));
            }
         }
      }
      finally {
         threads.shutdownNow();
         assertTrue(threads.awaitTermination(30, TimeUnit.SECONDS));
      }
   }

   // without the dates and the ID of a PDF
   private static String file(KpiCardExportFixture fixture, int type) throws Exception {
      return new String(fixture.export(type), StandardCharsets.ISO_8859_1)
         .replaceAll("(?s)/(CreationDate|ModDate) ?(\\(.*?\\)|<[0-9a-fA-F]*>)", "")
         .replaceAll("(?s)/ID ?\\[.*?\\]", "");
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      other = new KpiCardExportFixture(second);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      second.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   @RegisterExtension
   RuntimeViewsheetExtension composer2 = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture second = new TitleRunScriptFixture(composer2);
   private KpiCardExportFixture sheet;
   private KpiCardExportFixture other;
}
