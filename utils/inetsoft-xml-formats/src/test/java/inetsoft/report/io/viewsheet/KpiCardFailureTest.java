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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.PdfContent;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.excel.SheetMaxRowsException;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.RichTitleAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.stall.LockStallException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A KPI card that fails costs only itself; what ends an export still ends it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardFailureTest {
   @Test
   void aCardThatCannotBeWorkedOutLeavesTheOthers() throws Exception {
      cards();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      List<ILoggingEvent> log = export(new HTMLVSExporter(out) {
         @Override
         protected KpiCardDrawing getCardDrawing(TextVSAssembly card, VariableTable vars) {
            if("Bad".equals(card.getAbsoluteName())) {
               throw new IllegalStateException("worked out");
            }

            return super.getCardDrawing(card, vars);
         }
      });
      String html = out.toString(StandardCharsets.UTF_8);

      assertFalse(html.contains("id='Bad'"), "nothing of it is left");
      assertFalse(html.contains("richTitle_Bad"));
      assertTrue(html.contains("id='Good'") && html.contains("richTitle_Good"));
      assertLogged(log);
   }

   @Test
   void aCardThatFailsMidwayLeavesTheOthers() throws Exception {
      cards();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      List<ILoggingEvent> log = export(new HTMLVSExporter(out) {
         @Override
         protected void drawRichTitle(
            RichTitleAssemblyInfo info, TextVSAssembly box, ResolvedRichTitle rich, Insets insets,
            String alt)
         {
            if("Bad".equals(info.getAbsoluteName())) {
               throw new IllegalStateException("drawn");
            }

            super.drawRichTitle(info, box, rich, insets, alt);
         }
      });
      String html = out.toString(StandardCharsets.UTF_8);

      assertTrue(html.contains("richTitle_Good"));
      assertEquals(html.split("<div", -1).length, html.split("</div>", -1).length, "whole");
      assertLogged(log);
   }

   // the pieces break after none, one, or all of their cells
   @ParameterizedTest
   @ValueSource(ints = { 0, 1, 99 })
   void aPdfStaysWholeWhereverACardBreaks(int whole) throws Exception {
      cards();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      String compress = SreeEnv.getProperty("pdf.compress.text");
      SreeEnv.setProperty("pdf.compress.text", "false");
      SreeEnv.setProperty("accessibility.enabled", "true");
      List<ILoggingEvent> log;

      try {
         log = export(new PDFVSExporter(
            LibManagerProvider.getInstance(), Cluster.getInstance(),
            FileSystemService.getInstance(), DataSpace.getDataSpace(), out)
         {
            @Override
            protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                         ResolvedRichTitle rich, Insets insets, String alt)
            {
               super.drawRichTitle(info, box, "Bad".equals(info.getAbsoluteName()) ?
                  broken(rich, whole) : rich, insets, alt);
            }
         });
      }
      finally {
         SreeEnv.setProperty("pdf.compress.text", compress);
         SreeEnv.setProperty("accessibility.enabled", "false");
      }

      // reading fails on unbalanced states, texts or marked content
      PdfContent pdf = new PdfContent(out.toString(StandardCharsets.ISO_8859_1));
      assertEquals(whole == 0 ? 1 : 2, pdf.text().split("New MRR", -1).length - 1);
      Rectangle clip = pdf.texts().get(pdf.texts().size() - 1).clip().getBounds();
      assertEquals(313, clip.x, "the good card has its own clip");
      assertEquals(194, clip.width);
      assertLogged(log);
   }

   // a badge without its parts, after some whole cells
   private static ResolvedRichTitle broken(ResolvedRichTitle rich, int whole) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 100, 20);
      cell.getLines().add(new ResolvedLine(0, 0, 100, 20, 14, List.of(ResolvedRun.badge(
         "x", new Font("Dialog", Font.PLAIN, 12), Color.RED, 0, 0, 70, 20, 12, null))));
      List<ResolvedCell> cells = new ArrayList<>(
         rich.getCells().subList(0, Math.min(whole, rich.getCells().size())));
      cells.add(cell);
      ResolvedRichTitle broken = new ResolvedRichTitle(
         rich.getWidth(), new int[] { rich.getWidth() }, new int[] { 20 }, cells);
      broken.setLaneHeight(rich.getLaneHeight());
      return broken;
   }

   @Test
   void whatEndsAnExportIsNotSwallowed() throws Exception {
      cards();
      ScriptException stopped = new ScriptException("stopped");
      stopped.setStopped(true);
      CancelledException cancelled = new CancelledException("cancelled");
      LockRestoreException lock = new LockRestoreException("lock");
      LockStallException stall = new LockStallException("site", "thread", 1, null);

      for(RuntimeException failure : new RuntimeException[] {
         new CancellationException(), new SheetMaxRowsException(5), stopped, cancelled, lock,
         new ConfirmException("wait"), stall,
         tableFailure() })
      {
         assertSame(failure, assertThrows(
            RuntimeException.class, () -> KpiCardDrawing.rethrowStop(failure)));
      }

      for(RuntimeException failure : new RuntimeException[] {
         new CancellationException(), cancelled, lock, stall, tableFailure() })
      {
         assertSame(failure, assertThrows(
            RuntimeException.class,
            () -> KpiCardDrawing.rethrowStop(new IllegalStateException(failure))), "wrapped");
      }

      assertDoesNotThrow(() -> KpiCardDrawing.rethrowStop(new IllegalStateException("other")));
      AbstractVSExporter exporter = new HTMLVSExporter(new ByteArrayOutputStream()) {
         @Override
         protected void drawCard(KpiCardDrawing card) {
            throw cancelled;
         }
      };
      assertSame(cancelled, assertThrows(CancelledException.class, () -> export(exporter)));
   }

   private static TableLoadException tableFailure() {
      return new TableLoadException("Query1", new RuntimeException("down"));
   }

   private TextVSAssembly cards() throws Exception {
      TextVSAssembly bad =
         sheet.full("Bad", new Rectangle(40, 60, 220, 160), VizMark.MODERN_LIGHT, card -> {});
      sheet.full("Good", new Rectangle(300, 60, 220, 160), VizMark.MODERN_LIGHT, card -> {});
      return bad;
   }

   private static void assertLogged(List<ILoggingEvent> log) {
      List<String> errors = log.stream().filter(e -> e.getLevel() == Level.ERROR)
         .map(ILoggingEvent::getFormattedMessage).toList();
      assertEquals(List.of("Failed to write the card Bad"), errors);
   }

   private List<ILoggingEvent> export(AbstractVSExporter exporter) throws Exception {
      ListAppender<ILoggingEvent> log = new ListAppender<>();
      Logger logger = (Logger) LoggerFactory.getLogger(AbstractVSExporter.class);
      log.start();
      logger.addAppender(log);

      try {
         sheet.write(exporter);
      }
      finally {
         logger.detachAppender(log);
      }

      return log.list;
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
}
