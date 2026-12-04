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

package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.web.wiz.model.HyperlinkRequest;
import inetsoft.web.wiz.viewsheet.AssemblyHyperlinkService;
import inetsoft.web.wiz.viewsheet.AssemblyHyperlinkService.Region;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82738: the runtime-keyed hyperlink entry points the viz-chat tools call. They pin how a
 * chat caller's field/target/header becomes the hyperlink dialog's region for each assembly type,
 * that the write is persisted to the durable asset (as applyHighlight is), and that every refusal
 * is an IllegalArgumentException (a 400) raised before anything is written or persisted. The link
 * validation itself is {@link AssemblyHyperlinkService}'s and is tested there.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizHyperlinkServiceTest {
   private ViewsheetService viewsheetService;
   private WizVsService wizVsService;
   private AssemblyHyperlinkService hyperlinks;
   private AssetRepository engine;
   private WizHyperlinkService service;
   private RuntimeViewsheet rvs;
   private Viewsheet vs;
   private ViewsheetSandbox box;
   private Principal user;

   @BeforeEach
   void setUp() throws Exception {
      viewsheetService = mock(ViewsheetService.class);
      wizVsService = mock(WizVsService.class);
      hyperlinks = mock(AssemblyHyperlinkService.class);
      engine = mock(AssetRepository.class);
      service = new WizHyperlinkService(viewsheetService, wizVsService, hyperlinks, engine);
      user = mock(Principal.class);
      vs = new Viewsheet();
      rvs = mock(RuntimeViewsheet.class);
      box = mock(ViewsheetSandbox.class);
      when(rvs.getID()).thenReturn("rt-1");
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(viewsheetService.getViewsheet("rt-1", user)).thenReturn(rvs);
      when(wizVsService.getValidatedViewsheet(rvs)).thenReturn(vs);
      when(hyperlinks.readOnRuntime(any(), any(), anyString(), any()))
         .thenReturn(Map.of("linkType", "web"));
      when(wizVsService.persistViewsheet(any(), anyString(), any())).thenReturn("vs-id");
   }

   private static HyperlinkRequest request(String field, String target, boolean header) {
      HyperlinkRequest r = new HyperlinkRequest();
      r.setRuntimeId("rt-1");
      r.setField(field);
      r.setTarget(target);
      r.setHeader(header);
      return r;
   }

   private Region region(VSAssembly assembly, String field, String target, boolean header)
      throws Exception
   {
      return WizHyperlinkService.region(rvs, assembly, request(field, target, header));
   }

   private IllegalArgumentException refused(VSAssembly assembly, String field, String target,
                                            boolean header)
   {
      return assertThrows(IllegalArgumentException.class,
                          () -> region(assembly, field, target, header));
   }

   // ---- chart -------------------------------------------------------------------------------

   @Test
   void aChartFieldAddressesItsDataPoints() throws Exception {
      Region r = region(new ChartVSAssembly(vs, "Chart1"), "Region", null, false);

      assertEquals("Region", r.colName());
      assertFalse(r.axis());
      assertFalse(r.titleLink());
      assertFalse(r.emptyPlotLink());
   }

   @Test
   void aChartAxisTargetAddressesTheFieldsAxisLabels() throws Exception {
      Region r = region(new ChartVSAssembly(vs, "Chart1"), "Region", "axis", false);

      assertEquals("Region", r.colName());
      assertTrue(r.axis());
   }

   @Test
   void chartTitleAndEmptyPlotTakeNoField() throws Exception {
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");

      assertTrue(region(chart, null, "title", false).titleLink());
      assertTrue(region(chart, null, "emptyPlot", false).emptyPlotLink());
      assertTrue(refused(chart, "Region", "title", false).getMessage().contains("takes no field"));
   }

   @Test
   void aChartRefusesWholeAMissingFieldAndHeader() {
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");

      assertTrue(refused(chart, null, "whole", false).getMessage().contains("no single"));
      assertTrue(refused(chart, null, null, false).getMessage().contains("field is required"));
      assertTrue(refused(chart, "Region", null, true).getMessage().contains("header applies"));
   }

   @Test
   void anUnknownTargetIsRefusedNotIgnored() {
      IllegalArgumentException e = refused(new ChartVSAssembly(vs, "Chart1"), "Region", "bars",
                                           false);

      assertTrue(e.getMessage().contains("'bars'"), e.getMessage());
   }

   // ---- table / crosstab -------------------------------------------------------------------

   private VSTableLens lens(VSAssembly assembly, int headerRows, int headerCols, int rows,
                            TableDataPath[][] paths) throws Exception
   {
      VSTableLens lens = mock(VSTableLens.class);
      when(lens.getHeaderRowCount()).thenReturn(headerRows);
      when(lens.getHeaderColCount()).thenReturn(headerCols);
      when(lens.getColCount()).thenReturn(paths[0].length);
      when(lens.moreRows(anyInt())).thenAnswer(i -> (int) i.getArgument(0) < rows);
      when(lens.getTableDataPath(anyInt(), anyInt())).thenAnswer(i -> {
         int r = i.getArgument(0);
         int c = i.getArgument(1);
         return r < paths.length ? paths[r][c] : null;
      });
      when(box.getVSTableLens(assembly.getAbsoluteName(), false)).thenReturn(lens);
      return lens;
   }

   private static TableDataPath path(int type, String... parts) {
      return new TableDataPath(-1, type, "string", parts);
   }

   private TableVSAssembly table() throws Exception {
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      lens(table, 1, 0, 3, new TableDataPath[][] {
         { path(TableDataPath.HEADER, "State"), path(TableDataPath.HEADER, "Sales") },
         { path(TableDataPath.DETAIL, "State"), path(TableDataPath.DETAIL, "Sales") },
      });
      return table;
   }

   @Test
   void aTableFieldAddressesTheColumnsFirstDataCell() throws Exception {
      Region r = region(table(), "Sales", null, false);

      assertEquals(1, r.row());
      assertEquals(1, r.col());
      assertNull(r.colName(), "the cell is resolved here, not re-resolved by header text");
   }

   @Test
   void aTableHeaderAddressesTheColumnsHeaderCell() throws Exception {
      Region r = region(table(), "Sales", null, true);

      assertEquals(0, r.row());
      assertEquals(1, r.col());
   }

   @Test
   void aTableRefusesAnUnknownColumnAChartTargetAndAMissingField() throws Exception {
      TableVSAssembly table = table();

      assertTrue(refused(table, "Profit", null, false).getMessage().contains("'Profit'"));
      assertTrue(refused(table, "Sales", "axis", false).getMessage().contains("charts only"));
      assertTrue(refused(table, null, null, false).getMessage().contains("field is required"));
   }

   private CrosstabVSAssembly crosstab() throws Exception {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      lens(crosstab, 1, 1, 3, new TableDataPath[][] {
         { path(TableDataPath.HEADER, "Region"), path(TableDataPath.HEADER, "Sum(Sales)") },
         { path(TableDataPath.GROUP_HEADER, "Region"),
           path(TableDataPath.SUMMARY, "Region", "Sum(Sales)") },
         { path(TableDataPath.GRAND_TOTAL, "Total"),
           path(TableDataPath.GRAND_TOTAL, "Sum(Sales)") },
      });
      return crosstab;
   }

   @Test
   void aCrosstabMeasureAddressesASummaryCellByAggregateOrBaseName() throws Exception {
      CrosstabVSAssembly crosstab = crosstab();

      for(String field : List.of("Sum(Sales)", "Sales")) {
         Region r = region(crosstab, field, null, false);
         assertEquals(1, r.row(), field);
         assertEquals(1, r.col(), field);
      }
   }

   @Test
   void aCrosstabDimensionAddressesItsGroupHeaderCell() throws Exception {
      Region r = region(crosstab(), "Region", null, false);

      assertEquals(1, r.row());
      assertEquals(0, r.col());
   }

   @Test
   void aCrosstabRefusesHeaderAndAFieldItDoesNotShow() throws Exception {
      CrosstabVSAssembly crosstab = crosstab();

      assertTrue(refused(crosstab, "Region", null, true).getMessage().contains("plain table"));
      assertTrue(refused(crosstab, "Profit", null, false).getMessage()
                    .contains("neither a measure nor a dimension"));
   }

   @Test
   void aCrosstabWithNoDataRowsSaysSoInsteadOfBlamingTheField() throws Exception {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      lens(crosstab, 1, 1, 1, new TableDataPath[][] {
         { path(TableDataPath.HEADER, "Region"), path(TableDataPath.HEADER, "Sum(Sales)") },
      });

      String message = refused(crosstab, "Region", null, false).getMessage();
      assertTrue(message.contains("no data rows"), message);
   }

   // ---- output ------------------------------------------------------------------------------

   @Test
   void anOutputCarriesOneWholeAssemblyLink() throws Exception {
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");

      assertEquals(Region.whole(), region(text, null, null, false));
      assertEquals(Region.whole(), region(text, null, "whole", false));
      assertTrue(refused(text, "Sales", null, false).getMessage().contains("whole object"));
      assertTrue(refused(text, null, "axis", false).getMessage().contains("whole object"));
   }

   @Test
   void anAssemblyThatCannotCarryALinkIsRefusedAsSuch() throws Exception {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "List1");

      for(String field : Arrays.asList(null, "Region")) {
         String message = refused(list, field, null, false).getMessage();
         assertTrue(message.contains("cannot carry a hyperlink"), message);
      }
   }

   /**
    * The chart is built before the stub: building it inside when(...) runs VSUtil's static
    * initializer mid-stubbing, which poisons that class for every later test in the JVM.
    */
   private ChartVSAssembly stubChart(String requestedName) throws Exception {
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      when(wizVsService.resolveTargetAssembly(vs, requestedName)).thenReturn(chart);
      return chart;
   }

   // ---- set / read --------------------------------------------------------------------------

   private HyperlinkRequest setRequest() {
      HyperlinkRequest r = request("Region", null, false);
      r.setViewsheetIdentifier("1^128^__NULL__^Wiz Visualizations/abc");
      r.setLink(new LinkedHashMap<>(Map.of("linkType", "web", "webLink", "https://x.test")));
      return r;
   }

   @Test
   void setWritesThroughTheHyperlinkServiceAndPersistsTheDurableAsset() throws Exception {
      stubChart(null);
      when(hyperlinks.setOnRuntime(any(), anyString(), any(), any(), anyString(), any(), any(),
                                   anyString())).thenReturn(List.of("w1"));
      HyperlinkRequest request = setRequest();

      Map<String, Object> out = service.setHyperlink(request, user);

      ArgumentCaptor<Region> region = ArgumentCaptor.forClass(Region.class);
      verify(hyperlinks).setOnRuntime(same(rvs), eq("rt-1"), any(), same(user), eq("Chart1"),
                                      region.capture(), eq(request.getLink()), eq(""));
      assertEquals("Region", region.getValue().colName());
      verify(wizVsService).persistViewsheet(vs, request.getViewsheetIdentifier(), user);
      assertEquals("rt-1", out.get("runtimeId"));
      assertEquals(false, out.get("restored"));
      assertEquals("Chart1", out.get("assemblyName"));
      assertEquals("Chart", out.get("visualizationType"));
      assertEquals(Map.of("linkType", "web"), out.get("hyperlink"));
      assertEquals("vs-id", out.get("viewsheetIdentifier"));
      assertEquals(List.of("w1"), out.get("warnings"));
   }

   @Test
   void setWithoutAnIdentifierWritesTheRuntimeOnly() throws Exception {
      stubChart(null);
      HyperlinkRequest request = setRequest();
      request.setViewsheetIdentifier(null);

      Map<String, Object> out = service.setHyperlink(request, user);

      verify(wizVsService, never()).persistViewsheet(any(), any(), any());
      assertFalse(out.containsKey("viewsheetIdentifier"));
   }

   @Test
   void setRefusesAMissingLinkBeforeOpeningTheRuntime() throws Exception {
      HyperlinkRequest request = setRequest();
      request.setLink(null);

      assertThrows(IllegalArgumentException.class, () -> service.setHyperlink(request, user));
      verify(viewsheetService, never()).getViewsheet(any(), any());
   }

   @Test
   void setRefusesAMissingRuntimeId() {
      HyperlinkRequest request = setRequest();
      request.setRuntimeId(null);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> service.setHyperlink(request, user));
      assertTrue(e.getMessage().contains("runtimeId"));
   }

   @Test
   void aRefusedWriteIsNotPersisted() throws Exception {
      stubChart(null);
      when(hyperlinks.setOnRuntime(any(), anyString(), any(), any(), anyString(), any(), any(),
                                   anyString()))
         .thenThrow(new IllegalArgumentException("bad link"));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> service.setHyperlink(setRequest(), user));
      assertEquals("bad link", e.getMessage());
      verify(wizVsService, never()).persistViewsheet(any(), any(), any());
   }

   @Test
   void aRefusedWriteIsRolledBackInTheLiveRuntime() throws Exception {
      ChartVSAssembly chart = stubChart(null);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      when(hyperlinks.setOnRuntime(any(), anyString(), any(), any(), anyString(), any(), any(),
                                   anyString())).thenAnswer(i -> {
         // the write mutates the live info, then a later check refuses it
         info.setTitleLinkValue(new Hyperlink("https://half-written.test", false));
         throw new IllegalArgumentException("script check failed");
      });

      assertThrows(IllegalArgumentException.class, () -> service.setHyperlink(setRequest(), user));
      assertNull(info.getTitleLinkValue());
   }

   @Test
   void aFailedPersistRollsTheRuntimeBackToTheOldLink() throws Exception {
      ChartVSAssembly chart = stubChart(null);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      Hyperlink old = new Hyperlink("https://old.test", false);
      info.setTitleLinkValue(old);
      VSChartInfo oldBinding = info.getVSChartInfo();
      when(hyperlinks.setOnRuntime(any(), anyString(), any(), any(), anyString(), any(), any(),
                                   anyString())).thenAnswer(i -> {
         info.setTitleLinkValue(new Hyperlink("https://new.test", false));
         info.setVSChartInfo(new DefaultVSChartInfo());
         return List.of();
      });
      when(wizVsService.persistViewsheet(any(), anyString(), any()))
         .thenThrow(new IllegalStateException("storage down"));

      IllegalStateException e = assertThrows(IllegalStateException.class,
                                             () -> service.setHyperlink(setRequest(), user));
      assertEquals("storage down", e.getMessage());
      assertEquals("https://old.test", info.getTitleLinkValue().getLink());
      assertNotSame(oldBinding, info.getVSChartInfo());
      assertTrue(info.getVSChartInfo().equalsContent(oldBinding));
   }

   @Test
   void aBadAddressIsRefusedBeforeAnythingIsWritten() throws Exception {
      stubChart(null);
      HyperlinkRequest request = setRequest();
      request.setTarget("whole");

      assertThrows(IllegalArgumentException.class, () -> service.setHyperlink(request, user));
      verify(hyperlinks, never()).setOnRuntime(any(), any(), any(), any(), any(), any(), any(),
                                               any());
   }

   @Test
   void aReapedRuntimeIsRestoredAndTheNewIdEchoed() throws Exception {
      RuntimeViewsheet restored = mock(RuntimeViewsheet.class);
      when(restored.getID()).thenReturn("rt-2");
      when(restored.getViewsheet()).thenReturn(vs);
      when(viewsheetService.getViewsheet("rt-1", user))
         .thenThrow(new ExpiredSheetException("rt-1", user));
      when(viewsheetService.openViewsheet(any(), eq(user), eq(false))).thenReturn("rt-2");
      when(viewsheetService.getViewsheet("rt-2", user)).thenReturn(restored);
      when(wizVsService.getValidatedViewsheet(restored)).thenReturn(vs);
      stubChart(null);

      Map<String, Object> out = service.setHyperlink(setRequest(), user);

      assertEquals("rt-2", out.get("runtimeId"));
      assertEquals(true, out.get("restored"));
   }

   @Test
   void readAddressesTheSameSpotAndWritesNothing() throws Exception {
      stubChart("Chart1");
      HyperlinkRequest request = request("Region", "axis", false);
      request.setAssemblyName("Chart1");

      Map<String, Object> out = service.readHyperlink(request, user);

      ArgumentCaptor<Region> region = ArgumentCaptor.forClass(Region.class);
      verify(hyperlinks).readOnRuntime(same(rvs), same(user), eq("Chart1"), region.capture());
      assertTrue(region.getValue().axis());
      assertEquals("Chart", out.get("visualizationType"));
      verify(hyperlinks, never()).setOnRuntime(any(), any(), any(), any(), any(), any(), any(),
                                               any());
      verify(wizVsService, never()).persistViewsheet(any(), any(), any());
   }

   // ---- targets -----------------------------------------------------------------------------

   @Test
   void targetsListOrDescribeAgainstTheRepository() throws Exception {
      service.listTargets("Reports", "detail", 20, null, user);
      verify(hyperlinks).listLinkTargets(engine, user, "Reports", "detail", 20);

      service.listTargets(null, null, null, "Reports/Detail", user);
      verify(hyperlinks).describeTarget(engine, user, "Reports/Detail", null);
   }

   @Test
   void describeRefusesListingParamsInsteadOfIgnoringThem() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.listTargets("Reports", null, null, "Reports/Detail", user));
      assertTrue(e.getMessage().contains("describe alone"), e.getMessage());
      verifyNoInteractions(hyperlinks);
   }

   @Test
   void targetsRefuseALimitOutOfRange() {
      assertThrows(IllegalArgumentException.class,
                   () -> service.listTargets(null, null, 0, null, user));
      assertThrows(IllegalArgumentException.class,
                   () -> service.listTargets(null, null, 500, null, user));
   }
}
