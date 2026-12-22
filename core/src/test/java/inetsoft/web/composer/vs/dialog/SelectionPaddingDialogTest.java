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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.AssemblyInfo;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

/**
 * Drives the real list dialog service, with its collaborators mocked, to check the two padding
 * panes on the shared selection general pane.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@ExtendWith(MockitoExtension.class)
@Tag("core")
class SelectionPaddingDialogTest {
   @BeforeEach
   void setup() {
      service = new SelectionListPropertyDialogService(
         vsObjectPropertyService, vsOutputService, engine, trapService, dialogService,
         selectionDialogService, assemblyInfoHandler, dataRefService, dataSourceRegistry,
         queryManagerService);
   }

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void theLoadSideShowsTheSeededValuesAndTheCheckbox() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");

      SelectionListPropertyDialogModel model = load(info);
      PaddingPaneModel pane = model.getSelectionGeneralPaneModel().getPaddingPaneModel();

      assertEquals(info.getPadding().top, pane.getTop(), "the pane shows the seeded card inset");
      assertEquals(Boolean.TRUE, pane.getFollowsDefault(), "seeded means it is following the default");
      PaddingPaneModel cellPane = model.getSelectionGeneralPaneModel().getCellPaddingPaneModel();
      assertEquals(6, cellPane.getTop());
      assertEquals(8, cellPane.getLeft());
      assertEquals(Boolean.TRUE, cellPane.getFollowsDefault());
   }

   @Test
   void anUnmarkedSelectionHidesTheCheckbox() throws Exception {
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();

      SelectionListPropertyDialogModel model = load(info);

      assertNull(model.getSelectionGeneralPaneModel().getPaddingPaneModel().getFollowsDefault(),
                 "null hides it: an unmarked selection has no default to follow");
      assertNull(model.getSelectionGeneralPaneModel().getCellPaddingPaneModel().getFollowsDefault());
   }

   @Test
   void checkingTheBoxClearsTheOpinionRatherThanPinningTheTier() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      info.setCellPadding(new Insets(9, 9, 9, 9), CompositeValue.Type.USER);

      SelectionListVSAssemblyInfo saved =
         writeCellPadding(info, new Insets(9, 9, 9, 9), Boolean.TRUE);

      assertFalse(saved.isUserCellPadding());
      assertEquals(new Insets(6, 8, 6, 8), saved.getCellPadding());
   }

   @Test
   void clearingTheBoxStoresTheEditedValue() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");

      SelectionListVSAssemblyInfo saved =
         writeCellPadding(info, new Insets(9, 9, 9, 9), Boolean.FALSE);

      assertTrue(saved.isUserCellPadding());
      assertEquals(new Insets(9, 9, 9, 9), saved.getCellPadding());
   }

   @Test
   void tickingTheCardInsetBoxClearsTheOpinion() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      Insets seeded = info.getPadding();
      info.setUserPadding(true);
      info.setPadding(new Insets(3, 3, 3, 3));

      SelectionListPropertyDialogModel model = load(info);
      PaddingPaneModel pane = model.getSelectionGeneralPaneModel().getPaddingPaneModel();
      assertEquals(Boolean.FALSE, pane.getFollowsDefault());
      pane.setFollowsDefault(true);
      SelectionListVSAssemblyInfo saved = write(info, model);

      assertFalse(saved.isUserPadding());
      assertEquals(seeded, saved.getPadding());
   }

   @Test
   void anUnmarkedSelectionKeepsZeroCellPaddingUnpinned() throws Exception {
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();

      SelectionListVSAssemblyInfo saved = write(info, load(info));

      assertFalse(saved.isUserCellPadding(), "all zeros with no checkbox means none, not a pinned 0");
   }

   // never sized: the List box is the tier box, and the dropdown keeps its own six rows
   @ParameterizedTest
   @CsvSource({ "comfortable, 208, 28", "compact, 176, 24", "dense, 144, 20" })
   void aFreshMarkedListSwitchedToListTakesItsTierBox(String density, int height, int row)
      throws Exception
   {
      SelectionListVSAssemblyInfo saved = switchedToList(seededList(density));

      assertEquals(height, saved.getPixelSize().height);
      assertEquals(6, saved.getListHeight());
      assertEquals(6 * row, saved.getListHeight() * saved.getEffectiveCellHeight(),
                   "the dropdown popup");
   }

   // dragged to 236 at comfortable: the author's box, holding six rows, comes back as dragged
   @Test
   void anAuthorDraggedMarkedListSwitchedToListKeepsItsBox() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      info.setPixelSize(new Dimension(132, 236));
      info.setUserSize(true);
      info.setListHeight(6);

      assertEquals(236, switchedToList(info).getPixelSize().height);
   }

   // a Height typed in Dropdown mode sizes the popup, not a box nobody sized
   @Test
   void aHeightTypedOnANeverSizedDropdownDoesNotSizeItsListBox() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      info.setListHeight(10);

      SelectionListVSAssemblyInfo saved = switchedToList(info);

      assertEquals(208, saved.getPixelSize().height);
      assertEquals(10, saved.getListHeight());
   }

   // unmarked: a 20px title and six 20px rows, with no inset, exactly as before
   @Test
   void switchingAnUnmarkedListToListKeepsTheLegacyHeight() throws Exception {
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();

      assertEquals(20 + 6 * 20, switchedToList(info).getPixelSize().height);
   }

   @Test
   void switchingAnUnmarkedListWithTenRowsToListKeepsTheLegacyHeight() throws Exception {
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();
      info.setListHeight(10);

      assertEquals(20 + 10 * 20, switchedToList(info).getPixelSize().height);
   }

   // unticked and widened in Size & Position: the untick sticks through the width, and the box
   // stays the tier box a switch from Dropdown rebuilds
   @Test
   void aWidthTypedInSizeAndPositionLeavesTheBoxNeverSized() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      SelectionListPropertyDialogModel model = loadWritingSizes(info);
      SizePositionPaneModel size = model.getSelectionGeneralPaneModel().getSizePositionPaneModel();
      assertEquals(Boolean.TRUE, size.getSizeFollowsDensity());
      size.setSizeFollowsDensity(false);
      size.setWidth(200);

      SelectionListVSAssemblyInfo saved = submit(model);

      assertFalse(saved.isUserSize());
      assertEquals(new Dimension(200, 208), saved.getPixelSize());
      assertEquals(6, saved.getListHeight(), "a new width refits no row");

      Mockito.reset(dialogService, viewsheet);
      clearInvocations(vsObjectPropertyService);
      SelectionListVSAssemblyInfo listed = switchedToList(saved);

      assertEquals(208, listed.getPixelSize().height);
      assertEquals(6, listed.getListHeight());
   }

   // a typed height refits the rows as a drag does: 300 - 36 holds nine whole 28px rows (an author-sized box takes no vertical inset, #79565), so
   // the box comes back from Dropdown at 36 + 9 x 28 = 288, not the 300 typed
   @Test
   void aHeightTypedInSizeAndPositionRefitsTheRows() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      SelectionListPropertyDialogModel model = loadWritingSizes(info);
      SizePositionPaneModel size = model.getSelectionGeneralPaneModel().getSizePositionPaneModel();
      size.setSizeFollowsDensity(false);
      size.setHeight(300);

      SelectionListVSAssemblyInfo saved = submit(model);

      assertTrue(saved.isUserSize());
      assertEquals(new Dimension(132, 300), saved.getPixelSize());
      assertEquals(9, saved.getListHeight());

      Mockito.reset(dialogService, viewsheet);
      clearInvocations(vsObjectPropertyService);
      SelectionListVSAssemblyInfo listed = switchedToList(saved);

      assertEquals(288, listed.getPixelSize().height);
      assertEquals(9, listed.getListHeight());
   }

   // unmarked: the dialog never refit the rows, and still does not
   @Test
   void anUnmarkedListsTypedHeightLeavesItsRows() throws Exception {
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();
      info.setPixelSize(new Dimension(100, 120));
      SelectionListPropertyDialogModel model = loadWritingSizes(info);
      SizePositionPaneModel size = model.getSelectionGeneralPaneModel().getSizePositionPaneModel();
      assertNull(size.getSizeFollowsDensity());
      size.setHeight(300);

      SelectionListVSAssemblyInfo saved = submit(model);

      assertEquals(new Dimension(100, 300), saved.getPixelSize());
      assertEquals(6, saved.getListHeight());
   }

   // a dropdown offers no size box; a width typed as it becomes a list claims nothing
   @Test
   void aDropdownWidenedAsItSwitchesToListTakesItsTierBox() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      info.setShowTypeValue(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      info.setPixelSize(new Dimension(132, info.getTitleHeight()));
      SelectionListPropertyDialogModel model = loadWritingSizes(info);
      SizePositionPaneModel size = model.getSelectionGeneralPaneModel().getSizePositionPaneModel();
      assertNull(size.getSizeFollowsDensity());
      size.setWidth(200);
      model.getSelectionGeneralPaneModel().setShowType(SelectionVSAssemblyInfo.LIST_SHOW_TYPE);

      SelectionListVSAssemblyInfo saved = submit(model);

      assertFalse(saved.isUserSize());
      assertEquals(new Dimension(200, 208), saved.getPixelSize());
   }

   // the real size reads and writes, so the dialog records what the author typed
   private SelectionListPropertyDialogModel loadWritingSizes(SelectionListVSAssemblyInfo info)
      throws Exception
   {
      wire(info);
      lenient().when(viewsheet.getPixelSize(any()))
         .thenAnswer(inv -> ((AssemblyInfo) inv.getArgument(0)).getPixelSize());
      lenient().when(dialogService.getAssemblySize(any(), any()))
         .thenAnswer(inv -> ((AssemblyInfo) inv.getArgument(0)).getPixelSize());
      lenient().doAnswer(inv -> {
         SizePositionPaneModel typed = inv.getArgument(1);
         ((VSAssemblyInfo) inv.getArgument(0))
            .setPixelSize(new Dimension(typed.getWidth(), typed.getHeight()));
         return null;
      }).when(dialogService).setAssemblySize(any(VSAssemblyInfo.class), any(SizePositionPaneModel.class));
      return service.getSelectionListPropertyModel("Viewsheet1", "SelectionList1", null);
   }

   private SelectionListVSAssemblyInfo seededList(String density) {
      SreeEnv.setProperty("viewsheet.density", density);
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      VizModernizeUtil.reseedAfterRestore(info);
      return info;
   }

   private void wire(SelectionListVSAssemblyInfo info) throws Exception {
      lenient().when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      lenient().when(rvs.getViewsheet()).thenReturn(viewsheet);
      lenient().when(viewsheet.getAssembly(anyString())).thenReturn(selectionListAssembly);
      lenient().when(viewsheet.getAssemblies()).thenReturn(new Assembly[0]);
      lenient().when(viewsheet.getPixelSize(any())).thenReturn(new Dimension(200, 140));
      lenient().when(selectionListAssembly.getVSAssemblyInfo()).thenReturn(info);
      lenient().when(dialogService.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      lenient().when(dialogService.getAssemblySize(any(), any())).thenReturn(new Dimension(200, 140));
   }

   private SelectionListPropertyDialogModel load(SelectionListVSAssemblyInfo info)
      throws Exception
   {
      wire(info);
      return service.getSelectionListPropertyModel("Viewsheet1", "SelectionList1", null);
   }

   /** The service edits a clone, so the saved state is what reaches editObjectProperty. */
   private SelectionListVSAssemblyInfo write(SelectionListVSAssemblyInfo info,
                                             SelectionListPropertyDialogModel model)
      throws Exception
   {
      wire(info);
      return submit(model);
   }

   // a dropdown, its box its title lane, switched to a list with the rows it has. The real
   // getPixelSize hands back the info's own size, which is what the show-type transition resizes
   // in place
   private SelectionListVSAssemblyInfo switchedToList(SelectionListVSAssemblyInfo info)
      throws Exception
   {
      info.setShowTypeValue(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      info.setPixelSize(new Dimension(info.getPixelSize().width, info.getTitleHeight()));
      SelectionListPropertyDialogModel model = load(info);
      model.getSelectionGeneralPaneModel().setShowType(SelectionVSAssemblyInfo.LIST_SHOW_TYPE);
      wire(info);
      lenient().when(viewsheet.getPixelSize(any()))
         .thenAnswer(inv -> ((AssemblyInfo) inv.getArgument(0)).getPixelSize());
      return submit(model);
   }

   private SelectionListVSAssemblyInfo submit(SelectionListPropertyDialogModel model)
      throws Exception
   {
      model.getSelectionGeneralPaneModel().getGeneralPropPaneModel().getBasicGeneralPaneModel()
         .setName("SelectionList1");
      service.setSelectionListPropertyModel("Viewsheet1", "SelectionList1", model, "", null,
                                            commandDispatcher);
      ArgumentCaptor<SelectionListVSAssemblyInfo> captor =
         ArgumentCaptor.forClass(SelectionListVSAssemblyInfo.class);
      verify(vsObjectPropertyService).editObjectProperty(
         any(RuntimeViewsheet.class), captor.capture(), any(), any(), any(),
         nullable(Principal.class), any(CommandDispatcher.class), eq(true),
         nullable(Integer.class));
      return captor.getValue();
   }

   private SelectionListVSAssemblyInfo writeCellPadding(SelectionListVSAssemblyInfo info,
                                                        Insets insets, Boolean followsDefault)
      throws Exception
   {
      SelectionListPropertyDialogModel model = load(info);
      PaddingPaneModel pane = model.getSelectionGeneralPaneModel().getCellPaddingPaneModel();
      pane.setTop(insets.top);
      pane.setLeft(insets.left);
      pane.setBottom(insets.bottom);
      pane.setRight(insets.right);
      pane.setFollowsDefault(followsDefault);
      return write(info, model);
   }

   // dragged to 236 (six rows), then Follow the default density ticked: the box goes back to 208
   // and the rows stay the dropdown's; the box is no longer the author's, so it opens to 208
   @Test
   void followingTheDensitySizeLeavesTheRowsAlone() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");
      info.setPixelSize(new Dimension(132, 236));
      info.setUserSize(true);
      info.setListHeight(6);

      SelectionListPropertyDialogModel model = load(info);
      model.getSelectionGeneralPaneModel().getSizePositionPaneModel().setSizeFollowsDensity(true);
      SelectionListVSAssemblyInfo saved = write(info, model);

      assertEquals(new Dimension(132, 208), saved.getPixelSize());
      assertEquals(6, saved.getListHeight());
      assertEquals(208, saved.getContainedListHeight());
   }

   // an untouched list arrives with the size box ticked; made a dropdown with a Height of 10 in
   // the same visit, the Height is the author's
   @Test
   void aListMadeADropdownKeepsItsHeightWhileTheSizeBoxIsTicked() throws Exception {
      SelectionListVSAssemblyInfo info = seededList("comfortable");

      SelectionListPropertyDialogModel model = load(info);
      SelectionGeneralPaneModel pane = model.getSelectionGeneralPaneModel();
      assertEquals(Boolean.TRUE, pane.getSizePositionPaneModel().getSizeFollowsDensity());
      pane.setShowType(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      pane.setListHeight(10);
      SelectionListVSAssemblyInfo saved = write(info, model);

      assertEquals(10, saved.getListHeight());
   }

   // switching to Dropdown writes the title lane, a data row plus 8, not the control height
   @ParameterizedTest
   @CsvSource({ "comfortable, 36", "compact, 32", "dense, 28" })
   void aListMadeADropdownTakesTheTitleLane(String density, int lane) throws Exception {
      SelectionListVSAssemblyInfo info = seededList(density);

      SelectionListPropertyDialogModel model = load(info);
      model.getSelectionGeneralPaneModel().setShowType(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      wire(info);
      lenient().when(viewsheet.getPixelSize(any()))
         .thenAnswer(inv -> ((AssemblyInfo) inv.getArgument(0)).getPixelSize());
      SelectionListVSAssemblyInfo saved = submit(model);

      assertEquals(lane, saved.getPixelSize().height);
      assertEquals(saved.getTitleHeight(), saved.getPixelSize().height, "the title lane");
   }

   @Mock VSOutputService vsOutputService;
   @Mock CommandDispatcher commandDispatcher;
   @Mock RuntimeViewsheet rvs;
   @Mock ViewsheetService engine;
   @Mock VSObjectPropertyService vsObjectPropertyService;
   @Mock VSTrapService trapService;
   @Mock SelectionListVSAssembly selectionListAssembly;
   @Mock VSDialogService dialogService;
   @Mock SelectionDialogService selectionDialogService;
   @Mock VSAssemblyInfoHandler assemblyInfoHandler;
   @Mock DataRefModelFactoryService dataRefService;
   @Mock DataSourceRegistry dataSourceRegistry;
   @Mock QueryManagerService queryManagerService;
   @Mock(answer = Answers.RETURNS_DEEP_STUBS)
   private Viewsheet viewsheet;
   private SelectionListPropertyDialogService service;
}
