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

import inetsoft.report.internal.Util;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.schedule.ScheduleAlert;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.IntegrationTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.util.Tool;
import inetsoft.web.admin.deploy.DeployService;
import inetsoft.web.admin.schedule.ScheduleConditionService;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.wiz.service.WizScheduleService.ActionSpec;
import inetsoft.web.wiz.service.WizScheduleService.AlertSpec;
import inetsoft.web.wiz.service.WizScheduleService.HighlightSpec;
import inetsoft.web.wiz.service.WizScheduleService.NotificationSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveCsvSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveFileSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveToDiskSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Redmine #82563, the Save to Disk, Notification of Task Status and Alert sections of a dashboard
 * action as the Schedule tab's save stores and reads them, with no stand-in for the save: the
 * models the request builds go through the portal's own {@link ScheduleService#getActionFromModel}
 * (the server location's password lookup, the password kept only for the same login, the CSV
 * tables, the alerts), the action is written to and parsed from its XML as a stored task is, and
 * read back by the portal's {@link ScheduleService#getActionModel}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizScheduleDeliveryStoredTest {
   private static final String LOCATIONS = "server.save.locations";
   private static final String LOC_PWD = "S3cretAdminPwd";
   private static final String HOST = "ftp://files.corp.example";
   private static final String LOCATION = HOST + "/reports|Reports|svc|" + LOC_PWD;
   private static final String SHEET = "1^128^__NULL__^Examples/Census^org1";
   private static final String PLACEHOLDER = Util.PLACEHOLDER_PASSWORD;
   private static final int PDF = FileFormatInfo.EXPORT_TYPE_PDF;
   private static final int CSV = FileFormatInfo.EXPORT_TYPE_CSV;

   private ScheduleService service;
   private Principal principal;

   @BeforeEach
   void setUp() {
      SreeEnv.setProperty(LOCATIONS, LOCATION);
      service = new ScheduleService(null, null, null, new ScheduleConditionService(), null,
                                    mock(DeployService.class), null, null, null, null, null, null,
                                    null);
      principal = mock(Principal.class);
      when(principal.getName()).thenReturn("oa~;~org1");
   }

   @AfterEach
   void tearDown() {
      SreeEnv.setProperty(LOCATIONS, null);
   }

   @Test
   void aFileInAServerLocationLogsInWithTheLocationsStoredPassword() throws Exception {
      ViewsheetAction action = save(null, new SaveFileSpec(
         "PDF", "Reports", "q1/sales.pdf", null, null, null));

      ServerPathInfo info = action.getFilePathInfo(PDF);
      assertEquals(HOST + "/reports/q1/sales.pdf", info.getPath());
      assertTrue(info.isFTP());
      assertEquals("svc", info.getUsername());
      assertEquals(LOC_PWD, info.getPassword(), "resolved from the location, not the placeholder");
      ServerPathInfo stored = roundTrip(action).getFilePathInfo(PDF);
      assertEquals(LOC_PWD, stored.getPassword());
   }

   @Test
   void aFreePathStoresTheTypedLoginAndTheXmlNeverHoldsAPlaceholder() throws Exception {
      SreeEnv.setProperty(LOCATIONS, null);

      ViewsheetAction action = save(null, new SaveFileSpec(
         "PDF", null, HOST + "/out/a.pdf", "bob", "BobPwd", null));

      ServerPathInfo info = roundTrip(action).getFilePathInfo(PDF);
      assertEquals(HOST + "/out/a.pdf", info.getPath());
      assertEquals("bob", info.getUsername());
      assertEquals("BobPwd", info.getPassword());
   }

   @Test
   void aPlaceholderKeepsTheStoredPasswordOnlyForTheSameLogin() throws Exception {
      SreeEnv.setProperty(LOCATIONS, null);
      ViewsheetAction old = new ViewsheetAction();
      old.setViewsheet(SHEET);
      old.setFilePath(PDF, new ServerPathInfo(HOST + "/x/a.pdf", "bob", "BobPwd"));

      // the same user: the file may move, the password stays
      ViewsheetAction same = save(old, new SaveFileSpec(
         "PDF", null, HOST + "/y/b.pdf", "bob", PLACEHOLDER, null));
      assertEquals("BobPwd", same.getFilePathInfo(PDF).getPassword());

      // another user never gets bob's password: the real save drops it ...
      ViewsheetAction other = saveModel(old, ServerPathInfoModel.builder()
         .path(HOST + "/x/a.pdf").ftp(true).username("mallory").password(PLACEHOLDER)
         .oldFormat(PDF).build());
      assertTrue(Tool.isEmptyString(other.getFilePathInfo(PDF).getPassword()),
                 other.getFilePathInfo(PDF).getPassword());

      // ... so the request is refused before the save, and says why (the user has the option;
      // the stored password is not carried to another login), as the real save would drop it
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleDelivery.files(
            List.of(new SaveFileSpec("PDF", null, HOST + "/x/a.pdf", "mallory", PLACEHOLDER,
                                     null)), 0, old, List.of(), saveNames(), false));
      assertTrue(e.getMessage().contains("not kept for another server or user"), e.getMessage());
      assertFalse(e.getMessage().contains("BobPwd"), e.getMessage());
   }

   @Test
   void aStoredFtpFileOutsideEveryLocationIsReadAndTheRealSaveKeepsItsPasswordWhenSentBack()
      throws Exception
   {
      // a task made before the server had locations (or by an administrator): its file is in
      // none of them, and the server now has one
      String path = "ftp://other.example/archive/a.pdf";
      ViewsheetAction old = new ViewsheetAction();
      old.setViewsheet(SHEET);
      old.setFilePath(PDF, new ServerPathInfo(path, "bob", "BobPwd"));

      GeneralActionModel read = (GeneralActionModel) service.getActionModel(
         old, principal, true);
      ActionSpec spec = WizScheduleActions.specOf(read, old, "Examples/Census", "global",
                                                  locations());
      SaveFileSpec shown = spec.saveToDisk().files().get(0);
      assertNull(shown.location());
      assertEquals(path, shown.path());
      assertEquals("bob", shown.username());
      assertEquals(PLACEHOLDER, shown.password());

      // the read, sent back as a write, is accepted and the real save keeps the stored password
      ViewsheetAction again = save(old, shown);
      ServerPathInfo info = again.getFilePathInfo(PDF);
      assertEquals(path, info.getPath());
      assertEquals("bob", info.getUsername());
      assertEquals("BobPwd", info.getPassword());
   }

   @Test
   void severalFormatsTheLayoutAndTheCsvTablesAreStored() throws Exception {
      SaveFileSpec pdf = new SaveFileSpec("PDF", "Reports", "a.pdf", null, null, null);
      SaveFileSpec csv = new SaveFileSpec("CSV", "Reports", "a.csv", null, null, null);
      WizScheduleDelivery.SaveFiles files = WizScheduleDelivery.files(
         List.of(pdf, csv), 0, null, locations(), saveNames(), false);
      CSVLists lists = new CSVLists();
      ViewsheetAction want = new ViewsheetAction();
      want.setSaveCSVConfig(WizScheduleDelivery.csv(
         new SaveCsvSpec(";", "'", false, null, List.of("Table1")), true, 0, null, lists.lists()));

      GeneralActionModel model = base()
         .saveToServerEnabled(true)
         .saveFormats(files.formats().stream().map(String::valueOf).toArray(String[]::new))
         .filePaths(files.infos().stream().map(ServerPathInfo::getPath).toList())
         .serverFilePaths(files.models())
         .saveMatchLayout(false)
         .saveExpandSelections(true)
         .saveExportAllTabbedTables(true)
         .csvSaveModel(inetsoft.web.portal.model.CSVConfigModel.builder()
                          .from(want.getSaveCSVConfig()).build())
         .build();

      ViewsheetAction action = roundTrip((ViewsheetAction) service.getActionFromModel(
         model, null, principal, "http://host/"));

      assertEquals(2, action.getSaveFormats().length);
      assertEquals(HOST + "/reports/a.pdf", action.getFilePath(PDF));
      assertEquals(HOST + "/reports/a.csv", action.getFilePath(CSV));
      assertFalse(action.isSaveToServerMatch());
      assertTrue(action.isSaveToServerExpandSelections());
      assertTrue(action.isSaveExportAllTabbedTables());
      assertEquals(List.of("Table1"), action.getSaveCSVConfig().getExportAssemblies());
      assertEquals(";", action.getSaveCSVConfig().getDelimiter());
      assertFalse(action.getSaveCSVConfig().isKeepHeader());
   }

   @Test
   void theNotificationAndTheAlertAreStored() throws Exception {
      ScheduleAlert one = new ScheduleAlert();
      one.setElementId("Chart1");
      one.setHighlightName("High");
      ViewsheetAction want = new ViewsheetAction();
      want.setAlerts(new ScheduleAlert[] { one });
      GeneralActionModel model = base()
         .notificationEnabled(true)
         .notifications("ops@x.com,dev@x.com")
         .notifyIfFailed(true)
         .link(true)
         .highlightsSelected(true)
         .highlightAssemblies(List.of("Chart1"))
         .highlightNames(List.of("High"))
         .build();

      ViewsheetAction action = roundTrip((ViewsheetAction) service.getActionFromModel(
         model, null, principal, "http://host/"));

      assertEquals("ops@x.com,dev@x.com", action.getNotifications());
      assertTrue(action.isNotifyError());
      assertTrue(action.isLink());
      assertEquals(1, action.getAlerts().length);
      assertEquals("Chart1", action.getAlerts()[0].getElementId());
      assertEquals("High", action.getAlerts()[0].getHighlightName());
      assertEquals(WizScheduleDelivery.alertSignature(want.getAlerts()),
                   WizScheduleDelivery.alertSignature(action.getAlerts()));
   }

   @Test
   void whatTheSavedActionReadsBackAsIsWhatAWriteTakesAndStoresTheSame() throws Exception {
      ViewsheetAction action = save(null,
         new SaveFileSpec("PDF", "Reports", "q1/sales.pdf", null, null, null),
         new SaveFileSpec("Excel", "Reports", "q1/sales.xlsx", null, null, null));
      action.setNotifications("ops@x.com");
      action.setNotifyError(true);
      action.setLink(false);
      ScheduleAlert alert = new ScheduleAlert();
      alert.setElementId("Chart1");
      alert.setHighlightName("High");
      action.setAlerts(new ScheduleAlert[] { alert });

      GeneralActionModel read = (GeneralActionModel) service.getActionModel(
         action, principal, true);
      ActionSpec spec = WizScheduleActions.specOf(read, action, "Examples/Census", "global",
                                                  locations());

      SaveToDiskSpec saved = spec.saveToDisk();
      assertEquals(2, saved.files().size());
      assertEquals(new SaveFileSpec("Excel", "Reports", "q1/sales.xlsx", null, null, null),
                   saved.files().get(0));
      assertEquals(new SaveFileSpec("PDF", "Reports", "q1/sales.pdf", null, null, null),
                   saved.files().get(1));
      assertEquals(new NotificationSpec(List.of("ops@x.com"), true, false), spec.notification());
      assertEquals(new AlertSpec(List.of(new HighlightSpec("Chart1", "High"))), spec.alert());

      // the read, sent back as a write, stores the same files
      ViewsheetAction again = save(null, saved.files().toArray(new SaveFileSpec[0]));
      assertEquals(action.getFilePath(PDF), again.getFilePath(PDF));
      assertEquals(action.getFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL),
                   again.getFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL));
   }

   @Test
   void aStoredPasswordIsNeverInTheReadOnlyAPlaceholder() throws Exception {
      SreeEnv.setProperty(LOCATIONS, null);
      ViewsheetAction action = save(null, new SaveFileSpec(
         "PDF", null, HOST + "/out/a.pdf", "bob", "BobPwd", null));

      GeneralActionModel read = (GeneralActionModel) service.getActionModel(
         action, principal, true);
      ActionSpec spec = WizScheduleActions.specOf(read, action, "Examples/Census", "global",
                                                  List.of());

      SaveFileSpec file = spec.saveToDisk().files().get(0);
      assertEquals("bob", file.username());
      assertEquals(PLACEHOLDER, file.password());
      assertFalse(spec.toString().contains("BobPwd"), spec.toString());
   }

   /**
    * Saves the files the entries name through the real {@code getActionFromModel}, as an action
    * that replaces {@code old}.
    */
   private ViewsheetAction save(ViewsheetAction old, SaveFileSpec... entries) throws Exception {
      WizScheduleDelivery.SaveFiles files = WizScheduleDelivery.files(
         List.of(entries), 0, old, SreeEnv.getProperty(LOCATIONS) == null ? List.of() :
            locations(), saveNames(), false);
      GeneralActionModel model = base()
         .saveToServerEnabled(!files.formats().isEmpty())
         .saveFormats(files.formats().stream().map(String::valueOf).toArray(String[]::new))
         .filePaths(files.infos().stream().map(ServerPathInfo::getPath).toList())
         .serverFilePaths(files.models())
         .build();
      return roundTrip((ViewsheetAction) service.getActionFromModel(
         model, old, principal, "http://host/"));
   }

   /**
    * Saves one file model as it stands, with no check of the request in front of it: what the real
    * {@code getActionFromModel} makes of it, as an action that replaces {@code old}.
    */
   private ViewsheetAction saveModel(ViewsheetAction old, ServerPathInfoModel file)
      throws Exception
   {
      GeneralActionModel model = base()
         .saveToServerEnabled(true)
         .saveFormats(String.valueOf(PDF))
         .filePaths(List.of(file.path()))
         .serverFilePaths(List.of(file))
         .build();
      return roundTrip((ViewsheetAction) service.getActionFromModel(
         model, old, principal, "http://host/"));
   }

   private static GeneralActionModel.Builder base() {
      return GeneralActionModel.builder()
         .actionType("ViewsheetAction")
         .actionClass("GeneralActionModel")
         .label("Dashboard")
         .sheet(SHEET);
   }

   /** The server locations as the Save to Disk action offers them: a placeholder password. */
   private static List<ServerLocation> locations() {
      return SUtil_locations().stream()
         .<ServerLocation>map(l -> ServerLocation.builder()
            .path(l.path())
            .label(l.label())
            .pathInfoModel(ServerPathInfoModel.builder().from(l.pathInfoModel())
                              .password(PLACEHOLDER).build())
            .build())
         .toList();
   }

   private static List<ServerLocation> SUtil_locations() {
      return inetsoft.sree.internal.SUtil.getServerLocations();
   }

   private static List<String> saveNames() {
      return List.of("Excel", "PowerPoint", "PDF", "HTML", "PNG", "CSV");
   }

   /** A list source that offers the dashboard's tables. */
   private static final class CSVLists {
      WizScheduleDelivery.Lists lists() {
         return new WizScheduleDelivery.Lists(
            () -> new WizScheduleOptionsService.DashboardLists(List.of(),
                                                               List.of("Table1", "Table2")));
      }
   }

   /** The action is stored with its XML and loaded again before it runs. */
   private static ViewsheetAction roundTrip(ViewsheetAction action) throws Exception {
      StringWriter xml = new StringWriter();

      try(PrintWriter writer = new PrintWriter(xml)) {
         action.writeXML(writer);
      }

      assertFalse(xml.toString().contains(PLACEHOLDER), xml.toString());
      ViewsheetAction loaded = new ViewsheetAction();
      Element root = Tool.parseXML(new StringReader(xml.toString())).getDocumentElement();
      loaded.parseXML(root);
      return loaded;
   }
}
