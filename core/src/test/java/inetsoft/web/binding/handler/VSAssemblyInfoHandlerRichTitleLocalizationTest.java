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
package inetsoft.web.binding.handler;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.composer.model.vs.LocalizationComponent;
import inetsoft.web.composer.model.vs.ViewsheetPropertyDialogModel;
import inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService;
import inetsoft.web.composer.vs.dialog.ViewsheetSettingsService;
import inetsoft.uql.viewsheet.vslayout.DeviceInfo;
import inetsoft.uql.viewsheet.vslayout.DeviceRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSAssemblyInfoHandlerRichTitleLocalizationTest {
   private static final String[] FIXED = {
      "Title", "X Axis Title", "Y Axis Title", "Secondary X Axis Title",
      "Secondary Y Axis Title", "Color Legend Axis Title", "Shape Legend Axis Title",
      "Size Legend Axis Title" };

   @BeforeEach
   void setUp() {
      handler = new VSAssemblyInfoHandler(null, null, null, null, null);
      vs = new Viewsheet();
   }

   @Test
   void aMarkedRichChartListsItsRows() {
      ChartVSAssembly chart = chart("Chart1", true, richTitle());

      List<String> expected = new ArrayList<>(Arrays.asList(FIXED));
      expected.add("Run.a");
      assertEquals(expected, Arrays.asList(handler.getLocalizationComponents(chart)));
      assertEquals(List.of("Run.a"), new ArrayList<>(handler.getLocalizationRows(chart).keySet()));
   }

   @Test
   void unmarkedRichAndPlainChartsListTheEightFixedChildren() {
      ChartVSAssembly unmarked = chart("Chart1", false, richTitle());
      ChartVSAssembly plain = chart("Chart2", true, null);

      assertArrayEquals(FIXED, handler.getLocalizationComponents(unmarked));
      assertArrayEquals(FIXED, handler.getLocalizationComponents(plain));
      assertTrue(handler.getLocalizationRows(unmarked).isEmpty());
      assertTrue(handler.getLocalizationRows(plain).isEmpty());
   }

   @Test
   void aFootersRowsFollowTheTitlesAndNeedOnlyTheMark() {
      ChartVSAssembly rich = chart("Chart1", true, richTitle());
      rich.getChartInfo().setFooter(richTitle());
      ChartVSAssembly plain = chart("Chart2", true, null);
      plain.getChartInfo().setFooter(richTitle());
      ChartVSAssembly unmarked = chart("Chart3", false, null);
      unmarked.getChartInfo().setFooter(richTitle());

      assertEquals(List.of("Run.a", "Footer.Run.a"),
                   new ArrayList<>(handler.getLocalizationRows(rich).keySet()));
      assertEquals(List.of("Footer.Run.a"),
                   new ArrayList<>(handler.getLocalizationRows(plain).keySet()));
      assertEquals("Footer: Title: vs Q2",
                   handler.getLocalizationRows(plain).get("Footer.Run.a").label());
      assertTrue(handler.getLocalizationRows(unmarked).isEmpty());
      assertTrue(Arrays.asList(handler.getLocalizationComponents(plain)).contains("Footer.Run.a"));
   }

   @Test
   void aRunWithAnEmbeddedVariableHasNoRow() {
      ChartVSAssembly chart = chart("Chart1", true, richTitle());

      assertFalse(Arrays.asList(handler.getLocalizationComponents(chart)).contains("Run.f"));
   }

   @Test
   void treeAndListCarryTheLabelsThroughTheDialog() throws Exception {
      chart("Chart1", true, richTitle());
      vs.getViewsheetInfo().setLocalID("Chart1^_^Run.a", "vs Q2");
      vs.getViewsheetInfo().setLocalID("Chart1^_^Title", "Heading");
      vs.getViewsheetInfo().setLocalID("Chart1^_^Run.gone", "old");

      ViewsheetPropertyDialogModel model = service().getViewsheetInfo("Viewsheet1", null);

      TreeNodeModel chartNode = model.localizationPane().getComponents().children().stream()
         .filter(n -> "Chart1".equals(n.label())).findFirst().orElseThrow();
      TreeNodeModel rich = node(chartNode, "Chart1^_^Run.a");
      assertEquals("Title: vs Q2", rich.label());
      assertEquals("vs Q2", rich.dataLabel());

      TreeNodeModel fixed = node(chartNode, "Chart1^_^Title");
      assertEquals("Title", fixed.label());
      assertNull(fixed.dataLabel());

      assertEquals("Chart1.Title: vs Q2", localized(model, "Chart1^_^Run.a").getLabel());
      assertNull(localized(model, "Chart1^_^Title").getLabel());
      assertNull(localized(model, "Chart1^_^Run.gone").getLabel());
   }

   private ViewsheetPropertyDialogService service() throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      DeviceRegistry deviceRegistry = mock(DeviceRegistry.class);
      AssetRepository assetRepository = mock(AssetRepository.class);
      when(deviceRegistry.getDevices()).thenReturn(new DeviceInfo[0]);
      when(securityEngine.isSecurityEnabled()).thenReturn(false);
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(viewsheetService.getAssetRepository()).thenReturn(assetRepository);
      when(rvs.getViewsheet()).thenReturn(vs);
      return new ViewsheetPropertyDialogService(null, viewsheetService, null,
                                                mock(ViewsheetSettingsService.class), handler,
                                                securityEngine, null, deviceRegistry, null);
   }

   private static TreeNodeModel node(TreeNodeModel parent, String data) {
      return parent.children().stream().filter(n -> data.equals(n.data())).findFirst()
         .orElseThrow();
   }

   private static LocalizationComponent localized(ViewsheetPropertyDialogModel model, String name) {
      return model.localizationPane().getLocalized().stream()
         .filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
   }

   private ChartVSAssembly chart(String name, boolean marked, RichTitle title) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();

      info.setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      info.setRichTitle(title);
      vs.addAssembly(chart);
      return chart;
   }

   private static RichTitle richTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(Arrays.asList(
         new TextRun("a", " vs Q2"), new TextRun("f", "Revenue in $(Year)"),
         new TextRun("title", "Revenue")));
      title.getCells().add(cell);
      return title;
   }

   private VSAssemblyInfoHandler handler;
   private Viewsheet vs;
}
