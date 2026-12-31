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
package inetsoft.report.composition;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.*;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Undo and redo bring back each step of a KPI card, and a copy is a card of its own.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardCheckpointTest {
   @Test
   void eachStepComesBack() {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      TextVSAssembly text = new TextVSAssembly(rvs.getViewsheet(), "Card");
      text.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();
      rvs.getViewsheet().addAssembly(text);
      String plain = checkpoint(rvs);

      TextVSAssemblyInfo info = info(rvs, "Card");
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      info.seedCardChrome();
      String turned = checkpoint(rvs);

      info = info(rvs, "Card");
      info.getKpiCard().setStripes(List.of(KpiCard.Side.LEFT));
      KpiCardLayouts.removePiece(info.getRichTitle(), "label");
      String edited = checkpoint(rvs);
      assertNotEquals(turned, edited);

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals(turned, xml(rvs));
      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals(plain, xml(rvs));
      assertFalse(info(rvs, "Card").isCard());
      assertTrue(rvs.redo(new ChangedAssemblyList()));
      assertEquals(turned, xml(rvs));
      assertTrue(rvs.redo(new ChangedAssemblyList()));
      assertEquals(edited, xml(rvs));
      assertTrue(info(rvs, "Card").isCard());
   }

   /** Undo and a restored session bring back the settings only, and the card reads its data. */
   @Test
   void theDataComesBackToo() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      rvs.getViewsheet().getViewsheetInfo().setMetadata(false);
      ChartVSAssembly chart = (ChartVSAssembly) rvs.getViewsheet().getAssembly("Chart1");
      TextVSAssembly text = new TextVSAssembly(rvs.getViewsheet(), "Card");
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setType(SourceInfo.ASSET);
      binding.setTableName(chart.getTableName());
      binding.setColumnValue(chart.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      text.setScalarBindingInfo(binding);
      text.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();
      KpiCard card = new KpiCard();
      card.setTargetValue("50");
      rvs.getViewsheet().addAssembly(text);
      info(rvs, "Card").setKpiCard(card);
      info(rvs, "Card").setRichTitle(KpiCardLayouts.build(card));
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      KpiCardData first = view(rvs);
      assertEquals(50d, first.target());
      assertInstanceOf(Number.class, first.value());

      info(rvs, "Card").getKpiCard().setTargetValue("80");
      rvs.getViewsheetSandbox().orElseThrow().resetDataMap("Card");
      assertEquals(80d, view(rvs).target());
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      reset(rvs);
      assertEquals(first, view(rvs));
      assertTrue(info(rvs, "Card").getText().endsWith("of target 50"));
      assertTrue(rvs.redo(new ChangedAssemblyList()));
      reset(rvs);
      assertEquals(80d, view(rvs).target());

      ObjectMapper mapper = RuntimeSheetCache.createObjectMapper();
      RuntimeViewsheet restored = new RuntimeViewsheet(rvs.saveState(mapper), mapper);
      assertNull(info(restored, "Card").getCardData(), "premise: not saved");
      assertEquals(info(rvs, "Card").getCardData(), view(restored));
      assertEquals(info(rvs, "Card").getText(), info(restored, "Card").getText());
   }

   private static void reset(RuntimeViewsheet rvs) {
      rvs.getViewsheetSandbox().orElseThrow().reset(
         null, rvs.getViewsheet().getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   private static KpiCardData view(RuntimeViewsheet rvs) throws Exception {
      rvs.getViewsheetSandbox().orElseThrow().executeView("Card", true);
      return info(rvs, "Card").getCardData();
   }

   @Test
   void aCopyIsItsOwnCard() {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      TextVSAssembly text = new TextVSAssembly(rvs.getViewsheet(), "Card");
      rvs.getViewsheet().addAssembly(text);
      TextVSAssemblyInfo info = info(rvs, "Card");
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      String before = xml(rvs);
      rvs.getViewsheet().addAssembly(text.copyAssembly("Card2"));
      TextVSAssemblyInfo copy = info(rvs, "Card2");
      assertEquals(card, copy.getKpiCard());
      assertEquals(info.getRichTitle(), copy.getRichTitle());
      copy.getKpiCard().setTinted(true);
      copy.getRichTitle().getRun("label").setBreakBefore(true);
      assertEquals(before, xml(rvs));
   }

   private static String checkpoint(RuntimeViewsheet rvs) {
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      return xml(rvs);
   }

   // as a loaded card saves it, since the first load completes a new text's format
   private static String xml(RuntimeViewsheet rvs) {
      String xml = write(info(rvs, "Card"));

      try {
         for(int i = 0; i < 2; i++) {
            TextVSAssemblyInfo loaded = new TextVSAssemblyInfo();
            loaded.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
            xml = write(loaded);
         }
      }
      catch(Exception ex) {
         throw new IllegalStateException(ex);
      }

      return xml;
   }

   private static String write(TextVSAssemblyInfo info) {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         info.writeXML(writer);
      }

      return buffer.toString();
   }

   private static TextVSAssemblyInfo info(RuntimeViewsheet rvs, String name) {
      return (TextVSAssemblyInfo) rvs.getViewsheet().getAssembly(name).getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(open());

   private static OpenViewsheetEvent open() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(false);
      return event;
   }
}
