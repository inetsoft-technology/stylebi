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

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.schedule.TimeRange;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.util.Catalog;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskActionService;
import inetsoft.web.admin.schedule.ScheduleTaskActionServiceProxy;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.ScheduleTaskService.ActionFeatures;
import inetsoft.web.admin.schedule.ScheduleTaskService.ExecuteAsChoices;
import inetsoft.web.admin.schedule.ScheduleTaskService.LocaleOption;
import inetsoft.web.admin.schedule.model.ScheduleAlertModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskNamesModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.portal.data.TaskFolderBrowserModel;
import inetsoft.web.admin.schedule.model.UsersModel;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.wiz.service.WizScheduleOptionsService.BookmarkView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.ChainableTask;
import inetsoft.web.wiz.service.WizScheduleOptionsService.ExecuteAsView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.FolderView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.FormatsView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.HighlightView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.LocaleView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.LocationPath;
import inetsoft.web.wiz.service.WizScheduleOptionsService.Permissions;
import inetsoft.web.wiz.service.WizScheduleOptionsService.RecipientsView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.TimeRangeView;
import inetsoft.web.wiz.service.WizScheduleOptionsService.Unavailable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563: the lookups the Schedule page's dropdowns and pickers offer the signed-in user.
 * Each list comes from the service behind the portal's own dropdown and is evaluated on the real
 * user, a section the user may not use says so instead of being empty, an unknown section or a
 * dashboard section without a dashboard is refused by name, and the runtime dashboard that
 * the dashboard sections open is always closed.
 */
@Tag("core")
class WizScheduleOptionsServiceTest {
   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final String RUNTIME = "rt-1";

   private MockedStatic<XSessionService> sessionStatic;
   private MockedStatic<Catalog> catalogStatic;
   private MockedStatic<SreeEnv> sreeEnvStatic;
   private final WizDashboardAccess access = mock(WizDashboardAccess.class);
   private final ScheduleTaskService tasks = mock(ScheduleTaskService.class);
   private final ScheduleService scheduleService = mock(ScheduleService.class);
   private final ScheduleTaskFolderService folders = mock(ScheduleTaskFolderService.class);
   private final ScheduleTaskActionService actions = mock(ScheduleTaskActionService.class);
   private final ScheduleTaskActionServiceProxy proxy = mock(ScheduleTaskActionServiceProxy.class);
   private final ViewsheetService viewsheets = mock(ViewsheetService.class);
   private final WizScheduleOptionsService service = new WizScheduleOptionsService(
      access, tasks, scheduleService, folders, actions, proxy, viewsheets);
   private SRPrincipal wiz;

   @BeforeEach
   void setUp() throws Exception {
      sessionStatic = mockStatic(XSessionService.class);
      sessionStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));
      Catalog catalog = mock(Catalog.class);
      when(catalog.getString(anyString())).thenAnswer(inv -> inv.getArgument(0));
      catalogStatic = mockStatic(Catalog.class);
      catalogStatic.when(() -> Catalog.getCatalog(any(Principal.class))).thenReturn(catalog);
      catalogStatic.when(Catalog::getCatalog).thenReturn(catalog);
      sreeEnvStatic = mockStatic(SreeEnv.class);
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.from.enabled", "false"))
         .thenReturn("false");
      wiz = new SRPrincipal(BOB, new IdentityID[0], new String[0], ORG, 42L);
      wiz.setProperty("wiz", "true");
      when(tasks.getActionFeatures(any())).thenReturn(new ActionFeatures(true, true, true, true));
      when(tasks.isStartTimeEnabled(any())).thenReturn(true);
      when(tasks.isTimeRangeEnabled(any())).thenReturn(true);
   }

   @AfterEach
   void tearDown() {
      sreeEnvStatic.close();
      catalogStatic.close();
      sessionStatic.close();
   }

   private AssetEntry dashboard() throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG);
      when(access.requireReadableDashboard(eq("Sales/Overview"), any(), any())).thenReturn(entry);
      return entry;
   }

   @SuppressWarnings("unchecked")
   private static <T> T section(Map<String, Object> options, String name) {
      return (T) options.get(name);
   }

   @Test
   void everySectionIsAnsweredOnTheRealUserAndNotOnTheWizPrincipal() throws Exception {
      when(scheduleService.getScheduleTaskNamesModel(any()))
         .thenReturn(ScheduleTaskNamesModel.builder().build());
      when(tasks.getExecuteAsChoices(any())).thenReturn(Optional.empty());
      when(folders.getBrowserFolder(eq("/"), eq(false), any()))
         .thenReturn(TaskFolderBrowserModel.builder().build());

      service.getOptions(null, null, null, wiz);

      ArgumentCaptor<Principal> features = ArgumentCaptor.forClass(Principal.class);
      verify(tasks).getActionFeatures(features.capture());
      assertNotNull(features.getValue());
      ArgumentCaptor<Principal> timeRange = ArgumentCaptor.forClass(Principal.class);
      verify(tasks, atLeastOnce()).isTimeRangeEnabled(timeRange.capture());
      assertNotNull(timeRange.getValue());
      ArgumentCaptor<Principal> executeAs = ArgumentCaptor.forClass(Principal.class);
      verify(tasks).getExecuteAsChoices(executeAs.capture());
      assertNotNull(executeAs.getValue());
      ArgumentCaptor<Principal> chain = ArgumentCaptor.forClass(Principal.class);
      verify(scheduleService).getScheduleTaskNamesModel(chain.capture());
      assertNotNull(chain.getValue());
      ArgumentCaptor<Principal> folder = ArgumentCaptor.forClass(Principal.class);
      verify(folders).getBrowserFolder(eq("/"), eq(false), folder.capture());
      assertNotNull(folder.getValue());
   }

   @Test
   void theScheduleTabIsRequiredBeforeAnythingIsRead() {
      doThrow(new SecurityException("no Schedule tab")).when(access).requireScheduleAccess(any());

      assertThrows(SecurityException.class, () -> service.getOptions(null, null, null, wiz));
      verifyNoInteractions(tasks, scheduleService, folders, viewsheets, proxy);
   }

   @Test
   void thePermissionsAreTheFlagsTheScheduleEditorReads() throws Exception {
      when(tasks.getActionFeatures(any())).thenReturn(new ActionFeatures(false, true, false, true));
      when(tasks.isStartTimeEnabled(any())).thenReturn(false);
      when(tasks.isTimeRangeEnabled(any())).thenReturn(true);

      Map<String, Object> options = service.getOptions(
         null, null, List.of("permissions"), wiz);

      assertEquals(new Permissions(false, true, false, true, false, true, true, false, false),
                   section(options, "permissions"));
      assertEquals(List.of("permissions"), List.copyOf(options.keySet()));
   }

   @Test
   void theFromEmailFlagFollowsTheServerSettingThatLetsAUserTypeAFromAddress() throws Exception {
      Permissions off = section(
         service.getOptions(null, null, List.of("permissions"), wiz), "permissions");
      assertFalse(off.fromEmail());

      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.from.enabled", "false"))
         .thenReturn("true");
      Permissions on = section(
         service.getOptions(null, null, List.of("permissions"), wiz), "permissions");
      assertTrue(on.fromEmail());
   }

   @Test
   void canWriteRootIsTheWriteRightOnTheRootTheFolderToolChecksNotTheRightToCreateATask()
      throws Exception
   {
      // a user without Write on the root: tasks can still be created there (the Schedule page
      // needs no folder right for that), a folder cannot be added and nothing can be moved in
      when(folders.checkFolderPermission(eq("/"), any(), eq(ResourceAction.WRITE)))
         .thenReturn(false);

      Permissions without = section(
         service.getOptions(null, null, List.of("permissions"), wiz), "permissions");

      assertTrue(without.canCreateInRoot());
      assertFalse(without.canWriteRoot());

      when(folders.checkFolderPermission(eq("/"), any(), eq(ResourceAction.WRITE)))
         .thenReturn(true);

      Permissions with = section(
         service.getOptions(null, null, List.of("permissions"), wiz), "permissions");

      assertTrue(with.canWriteRoot());

      // the right is read on the real user, not on the wiz principal
      ArgumentCaptor<Principal> principal = ArgumentCaptor.forClass(Principal.class);
      verify(folders, atLeastOnce()).checkFolderPermission(
         eq("/"), principal.capture(), eq(ResourceAction.WRITE));
      assertNotNull(principal.getValue());
   }

   @Test
   void aUserWithoutTheTimeRangeOptionIsToldSoInsteadOfGettingAnEmptyList() throws Exception {
      when(tasks.isTimeRangeEnabled(any())).thenReturn(false);

      Map<String, Object> options = service.getOptions(null, null, List.of("timeRanges"), wiz);

      Unavailable unavailable = section(options, "timeRanges");
      assertFalse(unavailable.available());
      assertTrue(unavailable.reason().contains("Time Range"));
      verify(tasks, never()).getAllowedTimeRanges(any());
   }

   @Test
   void theTimeRangesAreThoseTheUserMayUse() throws Exception {
      when(tasks.getAllowedTimeRanges(any())).thenReturn(List.of(
         new TimeRange("Overnight", "00:00", "06:00", false),
         new TimeRange("Morning", "06:00", "12:00", true)));

      Map<String, Object> options = service.getOptions(null, null, List.of("timeRanges"), wiz);

      assertEquals(List.of(new TimeRangeView("Overnight", "Overnight", "00:00", "06:00", false),
                           new TimeRangeView("Morning", "Morning", "06:00", "12:00", true)),
                   section(options, "timeRanges"));
   }

   @Test
   void theLocalesStartWithTheDefaultAndKeepTheStoredCodes() throws Exception {
      when(tasks.getLocaleOptions()).thenReturn(List.of(new LocaleOption("en_US", "English (US)")));

      Map<String, Object> options = service.getOptions(null, null, List.of("locales"), wiz);

      assertEquals(List.of(new LocaleView("default", "Default"),
                           new LocaleView("en_US", "English (US)")),
                   section(options, "locales"));
   }

   @Test
   void theTimeZonesAreTheOnesTheOptionsTabListsById() throws Exception {
      Map<String, Object> options = service.getOptions(null, null, List.of("timeZones"), wiz);

      List<String> ids = section(options, "timeZones");
      assertFalse(ids.isEmpty());
      assertTrue(ids.contains("US/Eastern"));
   }

   @Test
   void theFormatsAndSaveLocationsFollowTheSaveToDiskAndEmailDeliveryOptions() throws Exception {
      when(tasks.getVSMailFormatNames()).thenReturn(List.of("Excel", "PDF"));
      when(tasks.getVSSaveFormatNames()).thenReturn(List.of("Excel", "CSV"));
      when(tasks.getServerLocationLabels(any())).thenReturn(List.of("Reports share"));

      Map<String, Object> allowed = service.getOptions(
         null, null, List.of("formats", "serverLocations"), wiz);

      assertEquals(new FormatsView(List.of("Excel", "PDF"), List.of("Excel", "CSV")),
                   section(allowed, "formats"));
      assertEquals(List.of("Reports share"), section(allowed, "serverLocations"));

      when(tasks.getActionFeatures(any())).thenReturn(new ActionFeatures(true, false, false, true));
      Map<String, Object> refused = service.getOptions(
         null, null, List.of("formats", "serverLocations"), wiz);

      FormatsView formats = section(refused, "formats");
      assertTrue(((Unavailable) formats.email()).reason().contains("Email Delivery"));
      assertTrue(((Unavailable) formats.saveToDisk()).reason().contains("Save to Disk"));
      assertTrue(((Unavailable) section(refused, "serverLocations")).reason()
                    .contains("Save to Disk"));
   }

   @Test
   void theLocationPathsOfTheEditorToolsFollowTheSaveToDiskOption() throws Exception {
      when(tasks.getServerLocations(any())).thenReturn(List.of(
         ServerLocation.builder().label("Reports share").path("/tmp/qa-loc").build(),
         ServerLocation.builder().label("Remote").path("sftp://robot:pw@files.example.com/drop")
            .pathInfoModel(ServerPathInfoModel.builder()
               .path("sftp://robot:pw@files.example.com/drop").ftp(true).password("pw").build())
            .build()));

      Map<String, Object> allowed = service.getOptions(
         null, null, List.of("serverLocationPaths"), wiz);

      // the folder and no login, and the label list of the simple tool stays as it is
      assertEquals(List.of(new LocationPath("Reports share", "/tmp/qa-loc", false),
                           new LocationPath("Remote", "sftp://files.example.com/drop", true)),
                   section(allowed, "serverLocationPaths"));

      when(tasks.getActionFeatures(any())).thenReturn(new ActionFeatures(true, false, false, true));
      Map<String, Object> refused = service.getOptions(
         null, null, List.of("serverLocationPaths"), wiz);
      assertTrue(((Unavailable) section(refused, "serverLocationPaths")).reason()
                    .contains("Save to Disk"));
   }

   @Test
   void theLocationsAreNamedByLabelOnly() throws Exception {
      when(tasks.getServerLocationLabels(any())).thenReturn(List.of("Reports share"));

      Map<String, Object> options = service.getOptions(
         null, null, List.of("serverLocations"), wiz);

      assertEquals(List.of("Reports share"), section(options, "serverLocations"));
      verify(scheduleService, never()).getUsersModel(any());
   }

   @Test
   void theRunAfterListNamesEachTaskItsOwnerAndWhetherItIsASystemTask() throws Exception {
      when(scheduleService.getScheduleTaskNamesModel(any())).thenReturn(
         ScheduleTaskNamesModel.builder()
            .addAllTasks(NameLabelTuple.builder()
                            .name(BOB.convertToKey() + ":Nightly Load").label("Nightly Load")
                            .build())
            .addAllTasks(NameLabelTuple.builder().name("Cycle1").label("Cycle1").build())
            .build());

      Map<String, Object> options = service.getOptions(
         null, null, List.of("chainableTasks"), wiz);

      assertEquals(List.of(new ChainableTask("Nightly Load", "bob", false),
                           new ChainableTask("Cycle1", null, true)),
                   section(options, "chainableTasks"));
   }

   @Test
   void theExecuteAsPickerListsWhatThePortalPickerListsAndNothingElse() throws Exception {
      when(tasks.getExecuteAsChoices(any())).thenReturn(Optional.of(new ExecuteAsChoices(
         List.of(new IdentityID("alice", ORG), new IdentityID("carol", ORG)),
         List.of(new IdentityID("sales", ORG)))));

      Map<String, Object> options = service.getOptions(null, null, List.of("executeAs"), wiz);

      assertEquals(new ExecuteAsView(List.of("alice", "carol"), List.of("sales")),
                   section(options, "executeAs"));
      verify(tasks, never()).getExecuteAsUsers(any(), any());
      verify(tasks, never()).getExecuteAsGroups(any(), any());
   }

   @Test
   void theExecuteAsPickerIsUnavailableWhereThePortalDisablesItAndIsAskedOnTheRealUser()
      throws Exception
   {
      when(tasks.getExecuteAsChoices(any())).thenReturn(Optional.empty());

      Map<String, Object> options = service.getOptions(null, null, List.of("executeAs"), wiz);

      Unavailable unavailable = section(options, "executeAs");
      assertFalse(unavailable.available());
      assertTrue(unavailable.reason().contains("Execute As"));
      assertTrue(unavailable.reason().contains("security"));
      assertTrue(unavailable.reason().contains("administer"));
      ArgumentCaptor<Principal> asked = ArgumentCaptor.forClass(Principal.class);
      verify(tasks).getExecuteAsChoices(asked.capture());
      assertNotNull(asked.getValue());
   }

   @Test
   void theFoldersAreTheReadableOnesWithTheirWriteRightFromTheRealUser() throws Exception {
      when(folders.getBrowserFolder(eq("/"), eq(false), any())).thenReturn(browser("Reports"));
      when(folders.getBrowserFolder(eq("Reports"), eq(false), any()))
         .thenReturn(browser("Reports/Daily"));
      when(folders.getBrowserFolder(eq("Reports/Daily"), eq(false), any()))
         .thenReturn(browser());
      when(access.hasFolderRight(any(), eq("Reports"), eq(ResourceAction.WRITE))).thenReturn(true);
      when(access.hasFolderRight(any(), eq("Reports/Daily"), eq(ResourceAction.WRITE)))
         .thenReturn(false);

      Map<String, Object> options = service.getOptions(null, null, List.of("folders"), wiz);

      assertEquals(List.of(new FolderView("Reports", true), new FolderView("Reports/Daily", false)),
                   section(options, "folders"));
      ArgumentCaptor<Principal> checked = ArgumentCaptor.forClass(Principal.class);
      verify(access, atLeastOnce()).hasFolderRight(
         checked.capture(), anyString(), eq(ResourceAction.WRITE));
      assertNotNull(checked.getValue());
   }

   @Test
   void aFolderThatAppearsTwiceIsWalkedOnce() throws Exception {
      when(folders.getBrowserFolder(eq("/"), eq(false), any())).thenReturn(browser("A"));
      when(folders.getBrowserFolder(eq("A"), eq(false), any())).thenReturn(browser("A"));

      service.getOptions(null, null, List.of("folders"), wiz);

      verify(folders, times(1)).getBrowserFolder(eq("A"), eq(false), any());
   }

   @Test
   void theRecipientsAreOnlyReadWhenAskedFor() throws Exception {
      UsersModel users = mock(UsersModel.class);
      when(users.emailUsers()).thenReturn(List.of(BOB, new IdentityID("alice", ORG)));
      when(users.emailGroups()).thenReturn(List.of(new IdentityID("sales", ORG)));
      when(scheduleService.getUsersModel(any())).thenReturn(users);
      when(scheduleService.getScheduleTaskNamesModel(any()))
         .thenReturn(ScheduleTaskNamesModel.builder().build());
      when(folders.getBrowserFolder(eq("/"), eq(false), any()))
         .thenReturn(TaskFolderBrowserModel.builder().build());

      Map<String, Object> byDefault = service.getOptions(null, null, null, wiz);

      assertFalse(byDefault.containsKey("recipients"));
      verify(scheduleService, never()).getUsersModel(any());

      Map<String, Object> asked = service.getOptions(null, null, List.of("recipients"), wiz);

      assertEquals(new RecipientsView(List.of("bob", "alice"), List.of("sales")),
                   section(asked, "recipients"));
      ArgumentCaptor<Principal> real = ArgumentCaptor.forClass(Principal.class);
      verify(scheduleService).getUsersModel(real.capture());
      assertNotNull(real.getValue());
   }

   @Test
   void anUnknownSectionIsRefusedAndTheValidOnesAreNamed() {
      IllegalArgumentException e = assertThrows(
         IllegalArgumentException.class,
         () -> service.getOptions(null, null, List.of("timeranges"), wiz));

      assertTrue(e.getMessage().contains("'include'"));
      assertTrue(e.getMessage().contains("\"timeranges\""));
      assertTrue(e.getMessage().contains("timeRanges"));
   }

   @Test
   void aDashboardSectionNeedsTheDashboard() {
      IllegalArgumentException e = assertThrows(
         IllegalArgumentException.class,
         () -> service.getOptions(null, null, List.of("bookmarks"), wiz));

      assertTrue(e.getMessage().contains("'include'"));
      assertTrue(e.getMessage().contains("bookmarks"));
      assertTrue(e.getMessage().contains("'path'"));
      verifyNoInteractions(viewsheets);
   }

   @Test
   void aScopeWithoutADashboardIsRefused() {
      IllegalArgumentException e = assertThrows(
         IllegalArgumentException.class, () -> service.getOptions(null, "user", null, wiz));

      assertTrue(e.getMessage().contains("'scope'"));
      assertTrue(e.getMessage().contains("'path'"));
   }

   @Test
   void aDashboardTheUserCannotReadIsRefusedBeforeItIsOpened() throws Exception {
      when(access.requireReadableDashboard(eq("Secret/Plan"), any(), any()))
         .thenThrow(new IllegalArgumentException("No dashboard \"Secret/Plan\""));

      assertThrows(IllegalArgumentException.class,
                   () -> service.getOptions("Secret/Plan", null, List.of("parameters"), wiz));
      verifyNoInteractions(viewsheets, proxy, actions);
   }

   @Test
   void theDashboardSectionsAreReadFromOneRuntimeDashboardThatIsClosed() throws Exception {
      AssetEntry entry = dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenReturn(RUNTIME);
      when(actions.getBookmarks(eq(entry.toIdentifier()), eq(false), any())).thenReturn(List.of(
         VSBookmarkInfoModel.builder().name("Home").owner(BOB).type(VSBookmarkInfo.ALLSHARE)
            .label("Home").build(),
         VSBookmarkInfoModel.builder().name("Q4").owner(new IdentityID("alice", ORG))
            .type(VSBookmarkInfo.PRIVATE).label("Q4(alice)").build()));
      when(proxy.getViewsheetParameters(eq(RUNTIME), any())).thenReturn(List.of("region"));
      when(proxy.getViewsheetHighlights(eq(RUNTIME), any())).thenReturn(List.of(
         ScheduleAlertModel.builder().element("Chart1").highlight("High").condition("> 5")
            .count(1).build()));
      when(proxy.getViewsheetTableDataAssemblies(eq(RUNTIME), any()))
         .thenReturn(List.of("Table1"));

      Map<String, Object> options = service.getOptions("Sales/Overview", null, List.of(
         "bookmarks", "parameters", "highlights", "tableAssemblies"), wiz);

      assertEquals(List.of(new BookmarkView("Home", "bob", "all", "Home", ORG),
                           new BookmarkView("Q4", "alice", "private", "Q4(alice)", ORG)),
                   section(options, "bookmarks"));
      assertEquals(List.of("region"), section(options, "parameters"));
      assertEquals(List.of(new HighlightView("Chart1", "High")), section(options, "highlights"));
      assertEquals(List.of("Table1"), section(options, "tableAssemblies"));
      verify(viewsheets, times(1)).openViewsheet(any(AssetEntry.class), any(), anyBoolean());
      verify(proxy, times(1)).closeViewsheet(eq(RUNTIME), any());
   }

   @Test
   void byDefaultADashboardAddsItsFourSectionsToTheGeneralOnes() throws Exception {
      dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenReturn(RUNTIME);
      when(scheduleService.getScheduleTaskNamesModel(any()))
         .thenReturn(ScheduleTaskNamesModel.builder().build());
      when(folders.getBrowserFolder(eq("/"), eq(false), any()))
         .thenReturn(TaskFolderBrowserModel.builder().build());

      Map<String, Object> options = service.getOptions("Sales/Overview", null, null, wiz);

      assertEquals(List.of("permissions", "timeRanges", "timeZones", "locales", "formats",
                           "serverLocations", "serverLocationPaths", "chainableTasks", "executeAs",
                           "folders",
                           "bookmarks", "parameters", "highlights", "tableAssemblies"),
                   List.copyOf(options.keySet()));
   }

   @Test
   void onlyTheBookmarksAreReadWithoutOpeningTheDashboard() throws Exception {
      AssetEntry entry = dashboard();
      when(actions.getBookmarks(eq(entry.toIdentifier()), eq(false), any()))
         .thenReturn(List.of());

      Map<String, Object> options = service.getOptions(
         "Sales/Overview", null, List.of("bookmarks"), wiz);

      assertEquals(List.of(), section(options, "bookmarks"));
      verifyNoInteractions(viewsheets, proxy);
   }

   @Test
   void theRuntimeDashboardIsClosedWhenAReadThrowsAndTheOtherSectionsSurvive() throws Exception {
      dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenReturn(RUNTIME);
      when(proxy.getViewsheetParameters(eq(RUNTIME), any()))
         .thenThrow(new IllegalStateException("variables failed"));
      when(proxy.getViewsheetTableDataAssemblies(eq(RUNTIME), any()))
         .thenReturn(List.of("Table1"));

      Map<String, Object> options = service.getOptions(
         "Sales/Overview", null, List.of("parameters", "tableAssemblies"), wiz);

      Unavailable parameters = section(options, "parameters");
      assertFalse(parameters.available());
      assertTrue(parameters.reason().contains("parameters"));
      assertTrue(parameters.reason().contains("variables failed"));
      assertEquals(List.of("Table1"), section(options, "tableAssemblies"));
      verify(proxy).closeViewsheet(eq(RUNTIME), any());
   }

   @Test
   void aBookmarkOfTheGlobalOrganizationReportsANullOwnerOrganization() throws Exception {
      AssetEntry entry = dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenReturn(RUNTIME);
      when(actions.getBookmarks(eq(entry.toIdentifier()), eq(false), any())).thenReturn(List.of(
         VSBookmarkInfoModel.builder().name("Shared").owner(new IdentityID("root", null))
            .type(VSBookmarkInfo.GROUPSHARE).label("Shared(root)").build()));

      Map<String, Object> options = service.getOptions(
         "Sales/Overview", null, List.of("bookmarks"), wiz);

      assertEquals(List.of(new BookmarkView("Shared", "root", "group", "Shared(root)", null)),
                   section(options, "bookmarks"));
   }

   @Test
   void theOwnerOrganizationIsWrittenEvenWhenNullSoItIsNotMistakenForAMissingField()
      throws Exception
   {
      ObjectMapper mapper = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);

      String json = mapper.writeValueAsString(
         new BookmarkView("Shared", "root", "group", "Shared(root)", null));

      assertTrue(json.contains("\"ownerOrgId\":null"), json);
      assertTrue(mapper.writeValueAsString(new TimeRangeView("A", "A", "00:00", "01:00", true))
                    .contains("\"defaultRange\":true"));
   }

   @Test
   void aDashboardThatCannotBeOpenedLosesOnlyTheSectionsThatNeedIt() throws Exception {
      AssetEntry entry = dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenThrow(new IllegalStateException("cannot open"));
      when(actions.getBookmarks(eq(entry.toIdentifier()), eq(false), any())).thenReturn(List.of(
         VSBookmarkInfoModel.builder().name("Home").owner(BOB).type(VSBookmarkInfo.ALLSHARE)
            .label("Home").build()));

      Map<String, Object> options = service.getOptions("Sales/Overview", null, List.of(
         "permissions", "bookmarks", "parameters", "highlights", "tableAssemblies"), wiz);

      assertTrue(section(options, "permissions") instanceof Permissions);
      assertEquals(List.of(new BookmarkView("Home", "bob", "all", "Home", ORG)),
                   section(options, "bookmarks"));

      for(String name : List.of("parameters", "highlights", "tableAssemblies")) {
         Unavailable unavailable = section(options, name);
         assertFalse(unavailable.available());
         assertTrue(unavailable.reason().contains(name));
         assertTrue(unavailable.reason().contains("cannot open"));
      }

      verify(proxy, never()).closeViewsheet(any(), any());
      verifyNoInteractions(proxy);
   }

   @Test
   void theDashboardIsReadAsTheWizPrincipalAfterTheRealUsersReadCheck() throws Exception {
      AssetEntry entry = dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenReturn(RUNTIME);
      when(actions.getBookmarks(eq(entry.toIdentifier()), eq(false), any())).thenReturn(List.of());

      service.getOptions("Sales/Overview", null, List.of(
         "bookmarks", "parameters", "highlights", "tableAssemblies"), wiz);

      verify(access).requireReadableDashboard(eq("Sales/Overview"), any(), same(wiz));
      verify(actions).getBookmarks(eq(entry.toIdentifier()), eq(false), same(wiz));
      verify(viewsheets).openViewsheet(any(AssetEntry.class), same(wiz), eq(false));
      verify(proxy).getViewsheetParameters(eq(RUNTIME), same(wiz));
      verify(proxy).getViewsheetHighlights(eq(RUNTIME), same(wiz));
      verify(proxy).getViewsheetTableDataAssemblies(eq(RUNTIME), same(wiz));
      verify(proxy).closeViewsheet(eq(RUNTIME), same(wiz));
   }

   @Test
   void aFailedCloseDoesNotLoseTheSections() throws Exception {
      dashboard();
      when(viewsheets.openViewsheet(any(AssetEntry.class), any(), anyBoolean()))
         .thenReturn(RUNTIME);
      when(proxy.getViewsheetTableDataAssemblies(eq(RUNTIME), any()))
         .thenReturn(List.of("Table1"));
      when(proxy.closeViewsheet(eq(RUNTIME), any())).thenThrow(new IllegalStateException("x"));

      Map<String, Object> options = service.getOptions(
         "Sales/Overview", null, List.of("tableAssemblies"), wiz);

      assertEquals(List.of("Table1"), section(options, "tableAssemblies"));
   }

   private static TaskFolderBrowserModel browser(String... paths) {
      TaskFolderBrowserModel.Builder builder = TaskFolderBrowserModel.builder();

      for(String path : paths) {
         builder.addFolderList(TreeNodeModel.builder()
            .data(new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                 AssetEntry.Type.SCHEDULE_TASK_FOLDER, path, null))
            .build());
      }

      return builder.build();
   }
}
