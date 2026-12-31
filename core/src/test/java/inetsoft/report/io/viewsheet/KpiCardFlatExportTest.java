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
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static inetsoft.report.io.viewsheet.KpiCardExportFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * An exporter that doesn't draw cards gets a normal text in place of a KPI card, and a normal text
 * as it is.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardFlatExportTest {
   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void anExporterWritesTheCardAsANormalTextOnce(boolean marked) throws Exception {
      String before = TitleRunScriptFixture.xml(
         marked ? sheet.card() : sheet.unmarkedCard());

      Map<String, TextVSAssembly> written = export();

      assertEquals(List.of(LABEL + "\n" + VALUE), List.copyOf(written.keySet()));
      TextVSAssembly flat = written.values().iterator().next();
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) flat.getVSAssemblyInfo();
      assertFalse(info.isCard());
      assertNull(info.getRichTitle());
      assertNull(info.getFormat().getPresenter());
      assertFalse(info.isAutoSize());
      assertFalse(info.isUrl());
      assertEquals(LABEL + "\n" + VALUE, flat.getText());
      assertEquals(NAME, flat.getAbsoluteName());
      assertEquals(before, TitleRunScriptFixture.xml(
         (VSAssembly) chart.vs().getAssembly(NAME)), "the open card stays");
   }

   @Test
   void anExporterWritesANormalTextItself() throws Exception {
      TextVSAssembly twin = sheet.twin();
      assertSame(twin, twin.toFlatText());
      assertEquals(Set.of(LABEL + "\n" + VALUE), export().keySet());
   }

   @Test
   void aHiddenCardIsNotWritten() throws Exception {
      sheet.unmarkedCard().getVSAssemblyInfo().setVisibleValue("false");
      chart.view(NAME);
      assertEquals(Map.of(), export());
   }

   // the texts the sheet's text object is written with
   private Map<String, TextVSAssembly> export() throws Exception {
      Map<String, TextVSAssembly> written = new LinkedHashMap<>();
      AbstractVSExporter exporter = mock(
         AbstractVSExporter.class,
         withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
      doAnswer(call -> {
         if(call.getArgument(0) instanceof TextVSAssembly text &&
            NAME.equals(text.getAbsoluteName()))
         {
            assertNull(written.put(call.getArgument(1), text), "written once");
         }

         return null;
      }).when(exporter).writeText(any(VSAssembly.class), any());
      exporter.export(chart.box(), "Current View", 0, null);
      return written;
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
