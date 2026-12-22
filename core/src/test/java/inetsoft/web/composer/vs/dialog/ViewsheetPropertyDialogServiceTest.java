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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.internal.DimensionD;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.ViewsheetVSAssemblyInfo;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.security.Principal;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@Tag("core")
public class ViewsheetPropertyDialogServiceTest {
   @BeforeEach
   public void setup() throws Exception {
      service = new ViewsheetPropertyDialogService(coreLifecycleService, viewsheetService,
                                                   layoutService, viewsheetSettingsService,
                                                   vsAssemblyInfoHandler, null,
                                                   null, null, null);
   }

   // Bug #16756 Update layout info if it has same id as incoming layout
   @Test
   public void layoutIsUpdated() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(viewsheetSandbox));
      ViewsheetInfo viewsheetInfo = new ViewsheetInfo();
      when(viewsheet.getViewsheetInfo()).thenReturn(viewsheetInfo);
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());
      when(viewsheet.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);
      LayoutInfo layoutInfo = new LayoutInfo();
      List<ViewsheetLayout> viewsheetLayoutList = new ArrayList<>();
      ViewsheetLayout viewsheetLayout = new ViewsheetLayout();
      viewsheetLayout.setID("VSLayout001");
      List<VSAssemblyLayout> assemblyLayouts = new ArrayList<>();
      assemblyLayouts.add(new VSAssemblyLayout(
         "Bar001", new Point(0, 0), new Dimension(0, 0)));
      viewsheetLayout.setVSAssemblyLayouts(assemblyLayouts);
      viewsheetLayoutList.add(viewsheetLayout);
      layoutInfo.setViewsheetLayouts(viewsheetLayoutList);
      when(viewsheet.getLayoutInfo()).thenReturn(layoutInfo);

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().build();
      ScreensPaneModel screensPaneModel = model.screensPane();
      FiltersPaneModel filtersPaneModel = model.filtersPane();
      List<VSDeviceLayoutDialogModel> deviceLayouts = screensPaneModel.getDeviceLayouts();
      VSDeviceLayoutDialogModel deviceLayout = new VSDeviceLayoutDialogModel();
      deviceLayout.setId("VSLayout001");
      deviceLayout.setName("Foo001");
      deviceLayout.setSelectedDevices(new ArrayList<>());
      deviceLayouts.add(deviceLayout);
      model.vsOptionsPane().getViewsheetParametersDialogModel().setDisabledParameters(new String[0]);
      filtersPaneModel.setSharedFilters(new ArrayList<>());
      filtersPaneModel.setFilters(new ArrayList<>());
      screensPaneModel.setDevices(new ArrayList<>());

      if(model.localizationPane() != null) {
         model.localizationPane().setLocalized(new ArrayList<>());
      }

      service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null);
      viewsheetLayoutList = layoutInfo.getViewsheetLayouts();
      assertEquals(1, viewsheetLayoutList.size());
      viewsheetLayout = viewsheetLayoutList.get(0);
      assertEquals("VSLayout001", viewsheetLayout.getID());
      assertEquals("Foo001", viewsheetLayout.getName());
      assertNotNull(viewsheetLayout.getVSAssemblyLayout("Bar001"));
   }

   /**
    * Bug #76325 item 2: set_viewsheet_properties (SheetPropertyService.set) never patches the
    * print layout at all, but setViewsheetInfo unconditionally recomputes the print layout's
    * page size whenever one exists. A viewsheet whose print layout was persisted with a null
    * unit -- left over from before requireUsableUnits existed, or from any path that never runs
    * it -- must not take down an unrelated write. The persisted PrintInfo (read here via
    * oldPageSize) and the incoming dialog model are two independent objects: guarding only the
    * incoming model (as PrintDeviceLayoutPropertyService's own call-site guard does) would still
    * let this NPE through for a caller, like SheetPropertyService, that has no access to the
    * persisted LayoutInfo to repair it itself.
    */
   @Test
   public void aPersistedNullUnitsPrintLayoutIsRepairedRatherThanCrashingAnUnrelatedWrite()
      throws Exception
   {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(viewsheetSandbox));
      ViewsheetInfo viewsheetInfo = new ViewsheetInfo();
      when(viewsheet.getViewsheetInfo()).thenReturn(viewsheetInfo);
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());
      when(viewsheet.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);

      PrintInfo persistedInfo =
         new PrintInfo("Letter", new DimensionD(8.5, 11), 1f, 1f, 1f, 1f, null);
      PrintLayout persistedLayout = new PrintLayout();
      persistedLayout.setPrintInfo(persistedInfo);
      LayoutInfo layoutInfo = new LayoutInfo();
      layoutInfo.setPrintLayout(persistedLayout);
      when(viewsheet.getLayoutInfo()).thenReturn(layoutInfo);

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().build();
      ScreensPaneModel screensPaneModel = model.screensPane();
      VSPrintLayoutDialogModel vsPrintLayoutDialog = new VSPrintLayoutDialogModel();
      vsPrintLayoutDialog.setPaperSize("Letter");
      vsPrintLayoutDialog.setScaleFont(1.0f);
      screensPaneModel.setPrintLayout(vsPrintLayoutDialog);
      screensPaneModel.setDevices(new ArrayList<>());
      FiltersPaneModel filtersPaneModel = model.filtersPane();
      filtersPaneModel.setSharedFilters(new ArrayList<>());
      filtersPaneModel.setFilters(new ArrayList<>());
      model.vsOptionsPane().getViewsheetParametersDialogModel().setDisabledParameters(new String[0]);
      model.vsOptionsPane().setDesc("new description");

      if(model.localizationPane() != null) {
         model.localizationPane().setLocalized(new ArrayList<>());
      }

      // Must not throw -- this is the reported false 500.
      service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null);

      assertEquals("new description", viewsheetInfo.getDescription());
      assertEquals("inches", persistedInfo.getUnit());
   }

   /**
    * Bug 77045 NEW-1: a persisted device layout whose id is null (legacy data, or one created
    * before every caller that constructs a VSDeviceLayoutDialogModel started assigning an id)
    * must not NPE every later write. ViewsheetLayout.getID().equals(...) used to throw
    * unconditionally on a null receiver rather than simply comparing unequal -- and since the
    * predicate runs once per oldLayouts entry for EVERY incoming layout, a single null-id entry
    * anywhere in oldLayouts took down every write on the viewsheet, not just one involving it.
    */
   @Test
   public void aPersistedDeviceLayoutWithANullIdDoesNotNpeOnANewWrite() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(viewsheetSandbox));
      ViewsheetInfo viewsheetInfo = new ViewsheetInfo();
      when(viewsheet.getViewsheetInfo()).thenReturn(viewsheetInfo);
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());
      when(viewsheet.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);

      LayoutInfo layoutInfo = new LayoutInfo();
      ViewsheetLayout poisoned = new ViewsheetLayout(); // id left null -- the pre-existing state
      poisoned.setName("Phone");
      poisoned.setVSAssemblyLayouts(new ArrayList<>());
      layoutInfo.setViewsheetLayouts(new ArrayList<>(List.of(poisoned)));
      when(viewsheet.getLayoutInfo()).thenReturn(layoutInfo);

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().build();
      ScreensPaneModel screensPaneModel = model.screensPane();
      // A DIFFERENT, brand-new device layout with its own real id -- must not NPE against, or
      // silently collide with, the poisoned entry above.
      VSDeviceLayoutDialogModel newLayout = new VSDeviceLayoutDialogModel();
      newLayout.setId("ViewsheetLayout-real-id");
      newLayout.setName("Tablet");
      newLayout.setSelectedDevices(new ArrayList<>());
      screensPaneModel.getDeviceLayouts().add(newLayout);
      model.vsOptionsPane().getViewsheetParametersDialogModel().setDisabledParameters(new String[0]);
      model.filtersPane().setSharedFilters(new ArrayList<>());
      model.filtersPane().setFilters(new ArrayList<>());
      screensPaneModel.setDevices(new ArrayList<>());

      if(model.localizationPane() != null) {
         model.localizationPane().setLocalized(new ArrayList<>());
      }

      // Must not throw -- this is the reported NPE (getID() null -> String.equals NPE).
      assertDoesNotThrow(() ->
         service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null));

      List<ViewsheetLayout> written = layoutInfo.getViewsheetLayouts();
      assertEquals(1, written.size());
      assertEquals("Tablet", written.get(0).getName());
      assertEquals("ViewsheetLayout-real-id", written.get(0).getID());
   }

   /**
    * Write coordination (2026-08-17-write-coordination-design.md / -implementation.md): this
    * dialog has no defensive clone at all -- it mutates ViewsheetInfo live -- so the revision
    * check matters even more here than in dialogs that at least clone before patching. A stale
    * commit must be refused before the live ViewsheetInfo is even read.
    */
   @Test
   public void refusesAStaleCommitBeforeTouchingTheLiveInfo() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getWriteRevision()).thenReturn(5);

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().revision(4).build();

      String result = service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null);

      org.junit.jupiter.api.Assertions.assertNull(result);
      org.mockito.Mockito.verify(rvs, org.mockito.Mockito.never()).getViewsheet();
      org.mockito.Mockito.verify(commandDispatcher).sendCommand(
         org.mockito.ArgumentMatchers.argThat(cmd ->
            cmd instanceof inetsoft.web.viewsheet.command.MessageCommand mc &&
            mc.getType() == inetsoft.web.viewsheet.command.MessageCommand.Type.ERROR));
   }

   @Test
   public void readSideAttachesTheCurrentWriteRevision() throws Exception {
      ViewsheetPropertyDialogService readService = new ViewsheetPropertyDialogService(
         coreLifecycleService, viewsheetService, layoutService, viewsheetSettingsService,
         vsAssemblyInfoHandler, securityEngine, null, deviceRegistry,
         mock(QueryManagerService.class));

      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getWriteRevision()).thenReturn(7);
      when(viewsheet.getViewsheetInfo()).thenReturn(new ViewsheetInfo());
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());
      when(viewsheet.getAssemblies()).thenReturn(new inetsoft.uql.asset.Assembly[0]);
      when(viewsheet.getLayoutInfo()).thenReturn(new LayoutInfo());
      when(viewsheetService.getAssetRepository()).thenReturn(assetRepository);
      when(deviceRegistry.getDevices()).thenReturn(new DeviceInfo[0]);

      ViewsheetPropertyDialogModel result = readService.getViewsheetInfo("Viewsheet1", null);

      assertEquals(7, result.revision());
   }

   /**
    * The reported bug: a print layout whose {@code PrintInfo} was never given a size (e.g.
    * persisted before {@link PrintInfo}'s no-arg constructor started defaulting one, or built via
    * the multi-arg constructor with a null {@code size}) must not 500 the read that every
    * {@code set_print_layout} call starts with -- it must read back with a sensible default
    * instead.
    */
   @Test
   public void readSideToleratesAPrintLayoutWithNoStoredSize() throws Exception {
      ViewsheetPropertyDialogService readService = new ViewsheetPropertyDialogService(
         coreLifecycleService, viewsheetService, layoutService, viewsheetSettingsService,
         vsAssemblyInfoHandler, securityEngine, null, deviceRegistry,
         mock(QueryManagerService.class));

      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getViewsheetInfo()).thenReturn(new ViewsheetInfo());
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());
      when(viewsheet.getAssemblies()).thenReturn(new inetsoft.uql.asset.Assembly[0]);

      PrintInfo persistedInfo = new PrintInfo("Letter", null, 1f, 1f, 1f, 1f, "inches");
      PrintLayout persistedLayout = new PrintLayout();
      persistedLayout.setPrintInfo(persistedInfo);
      LayoutInfo layoutInfo = new LayoutInfo();
      layoutInfo.setPrintLayout(persistedLayout);
      when(viewsheet.getLayoutInfo()).thenReturn(layoutInfo);
      when(viewsheetService.getAssetRepository()).thenReturn(assetRepository);
      when(deviceRegistry.getDevices()).thenReturn(new DeviceInfo[0]);

      // Must not throw -- this is the reported set_print_layout 500.
      ViewsheetPropertyDialogModel result = readService.getViewsheetInfo("Viewsheet1", null);

      assertEquals("Letter", result.screensPane().getPrintLayout().getPaperSize());
      assertEquals(8.5, result.screensPane().getPrintLayout().getCustomWidth(), 1e-9);
      assertEquals(11.0, result.screensPane().getPrintLayout().getCustomHeight(), 1e-9);
   }

   // ── snapGrid validation (parity audit L7) ───────────────────────────────────
   //
   // A non-positive or non-multiple-of-5 snapGrid divides into the Composer's own live canvas
   // drag math and produces NaN/Infinity assembly positions -- the one validation in this batch
   // with a confirmed corruption hazard if skipped. The accepting case is already covered by
   // layoutIsUpdated() above, which exercises the full write path at VSOptionsPaneModel's
   // default snapGrid of 20 (a legal multiple of 5) without hitting this check.

   @Test
   public void refusesAZeroSnapGrid() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getViewsheetInfo()).thenReturn(new ViewsheetInfo());

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().build();
      model.vsOptionsPane().setSnapGrid(0);

      Exception thrown = org.junit.jupiter.api.Assertions.assertThrows(
         IllegalArgumentException.class,
         () -> service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null));

      org.junit.jupiter.api.Assertions.assertTrue(thrown.getMessage().contains("snapGrid"));
   }

   @Test
   public void refusesASnapGridThatIsNotAMultipleOfFive() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getViewsheetInfo()).thenReturn(new ViewsheetInfo());

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().build();
      model.vsOptionsPane().setSnapGrid(7);

      Exception thrown = org.junit.jupiter.api.Assertions.assertThrows(
         IllegalArgumentException.class,
         () -> service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null));

      org.junit.jupiter.api.Assertions.assertTrue(thrown.getMessage().contains("snapGrid"));
   }

   /**
    * This service has no defensive clone (it mutates ViewsheetInfo live), so an illegal snapGrid
    * arriving alongside other legal fields must be caught before any of those other fields are
    * applied -- otherwise a refused patch would still leave a silent partial write behind.
    */
   @Test
   public void refusesASnapGridBeforeMutatingAnyOtherField() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      ViewsheetInfo info = new ViewsheetInfo();
      when(viewsheet.getViewsheetInfo()).thenReturn(info);

      ViewsheetPropertyDialogModel model = ViewsheetPropertyDialogModel.builder().build();
      model.vsOptionsPane().setSnapGrid(7);
      model.vsOptionsPane().setDesc("a distinctive description that must not be written");

      org.junit.jupiter.api.Assertions.assertThrows(
         IllegalArgumentException.class,
         () -> service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null));

      org.junit.jupiter.api.Assertions.assertNotEquals(
         "a distinctive description that must not be written", info.getDescription(),
         "snapGrid validation must run before other fields are mutated");
   }

   // Bug: a PrintLayout whose PrintInfo.size was never populated (legacy/otherwise-constructed
   // data, not created via the setViewsheetInfo write path) crashed getViewsheetInfo() with an
   // unconditional NPE from PrintInfo.getSize(), which set_print_layout/manage_device_layout hit
   // on every call since it reads the current state first.
   @Test
   public void getViewsheetInfo_printLayoutWithNullSize_doesNotThrow() throws Exception {
      DeviceRegistry deviceRegistry = mock(DeviceRegistry.class);
      when(deviceRegistry.getDevices()).thenReturn(new DeviceInfo[0]);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.isSecurityEnabled()).thenReturn(true);
      AssetRepository assetRepository = mock(AssetRepository.class);

      ViewsheetPropertyDialogService service = new ViewsheetPropertyDialogService(
         coreLifecycleService, viewsheetService, layoutService, viewsheetSettingsService,
         vsAssemblyInfoHandler, securityEngine, null, deviceRegistry, null);

      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(viewsheetService.getAssetRepository()).thenReturn(assetRepository);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getViewsheetInfo()).thenReturn(new ViewsheetInfo());
      when(viewsheet.getAssemblies()).thenReturn(new Assembly[0]);
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());

      LayoutInfo layoutInfo = new LayoutInfo();
      layoutInfo.setViewsheetLayouts(new ArrayList<>());
      PrintLayout printLayout = new PrintLayout();
      PrintInfo printInfo = new PrintInfo();
      printInfo.setSize(null); // simulate a print layout whose size was never populated
      printLayout.setPrintInfo(printInfo);
      layoutInfo.setPrintLayout(printLayout);
      when(viewsheet.getLayoutInfo()).thenReturn(layoutInfo);

      try(MockedStatic<LicenseManager> license = mockStatic(LicenseManager.class);
          MockedStatic<OrganizationManager> orgManagerStatic = mockStatic(OrganizationManager.class);
          MockedStatic<SUtil> sutil = mockStatic(SUtil.class))
      {
         license.when(LicenseManager::isEnterprise).thenReturn(false);
         OrganizationManager orgManager = mock(OrganizationManager.class);
         orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(orgManager);
         when(orgManager.isSiteAdmin(nullable(Principal.class))).thenReturn(false);
         sutil.when(SUtil::isMultiTenant).thenReturn(true);

         ViewsheetPropertyDialogModel model = assertDoesNotThrow(
            () -> service.getViewsheetInfo("Viewsheet1", null));

         assertNotNull(model.screensPane().getPrintLayout());
      }
   }

   // the read side leaves the pane out for a user who is not shown the Localization tab
   @Test
   public void aWriteWithoutTheLocalizationPaneKeepsTheTextIds() throws Exception {
      ViewsheetInfo info = stubWritableViewsheet();
      info.setLocalID("Text1", "text.one");
      info.setLocalID("Chart1^_^Title", "chart.title");

      ViewsheetPropertyDialogModel model = writeModel(null);
      model.vsOptionsPane().setDesc("changed description");

      service.setViewsheetInfo("Viewsheet1", model, null, commandDispatcher, null, null);

      assertEquals("changed description", info.getDescription());
      assertEquals(Map.of("Text1", "text.one", "Chart1^_^Title", "chart.title"), localIds(info));
   }

   @Test
   public void anEmptyLocalizationPaneClearsTheTextIds() throws Exception {
      ViewsheetInfo info = stubWritableViewsheet();
      info.setLocalID("Text1", "text.one");
      info.setLocalID("Chart1^_^Title", "chart.title");

      service.setViewsheetInfo("Viewsheet1", writeModel(localizationPane()), null,
                               commandDispatcher, null, null);

      assertEquals(Map.of(), localIds(info));
   }

   @Test
   public void aLocalizationPaneReplacesTheTextIds() throws Exception {
      ViewsheetInfo info = stubWritableViewsheet();
      info.setLocalID("Text1", "text.one");
      info.setLocalID("Text2", "text.two");

      service.setViewsheetInfo(
         "Viewsheet1",
         writeModel(localizationPane("Text1", "text.one.renamed", "Text3", "text.three")),
         null, commandDispatcher, null, null);

      assertEquals(Map.of("Text1", "text.one.renamed", "Text3", "text.three"), localIds(info));
   }

   private ViewsheetInfo stubWritableViewsheet() throws Exception {
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(viewsheetSandbox));
      ViewsheetInfo info = new ViewsheetInfo();
      when(viewsheet.getViewsheetInfo()).thenReturn(info);
      when(viewsheet.getVSAssemblyInfo()).thenReturn(new ViewsheetVSAssemblyInfo());
      when(viewsheet.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);
      when(viewsheet.getLayoutInfo()).thenReturn(new LayoutInfo());
      return info;
   }

   private static ViewsheetPropertyDialogModel writeModel(LocalizationPaneModel localizationPane) {
      ViewsheetPropertyDialogModel model =
         ViewsheetPropertyDialogModel.builder().localizationPane(localizationPane).build();
      model.vsOptionsPane().getViewsheetParametersDialogModel().setDisabledParameters(new String[0]);
      model.filtersPane().setSharedFilters(new ArrayList<>());
      model.filtersPane().setFilters(new ArrayList<>());
      model.screensPane().setDevices(new ArrayList<>());
      return model;
   }

   // pairs of component name and text id
   private static LocalizationPaneModel localizationPane(String... nameAndTextIds) {
      List<LocalizationComponent> localized = new ArrayList<>();

      for(int i = 0; i < nameAndTextIds.length; i += 2) {
         LocalizationComponent component = new LocalizationComponent();
         component.setName(nameAndTextIds[i]);
         component.setTextId(nameAndTextIds[i + 1]);
         localized.add(component);
      }

      LocalizationPaneModel pane = new LocalizationPaneModel();
      pane.setLocalized(localized);
      return pane;
   }

   private static Map<String, String> localIds(ViewsheetInfo info) {
      Map<String, String> ids = new HashMap<>();

      for(String component : info.getLocalComponents()) {
         ids.put(component, info.getLocalID(component));
      }

      return ids;
   }

   @Mock ViewsheetService viewsheetService;
   @Mock ViewsheetSettingsService viewsheetSettingsService;
   @Mock CoreLifecycleService coreLifecycleService;
   @Mock VSLayoutService layoutService;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock ViewsheetSandbox viewsheetSandbox;
   @Mock CommandDispatcher commandDispatcher;
   @Mock VSAssemblyInfoHandler vsAssemblyInfoHandler;
   @Mock inetsoft.sree.security.SecurityEngine securityEngine;
   @Mock DeviceRegistry deviceRegistry;
   @Mock inetsoft.uql.asset.AssetRepository assetRepository;
   private ViewsheetPropertyDialogService service;
}
