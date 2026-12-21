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
package inetsoft.web.admin.presentation;

/*
 * Test strategy
 *
 * PresentationSettingsController.applySettings() passes globalSettings=false for an org admin
 * in a multi-tenant deployment. LookAndFeelService.setModel() used to ignore that flag for the
 * report list type, auto-expand, the user font files under sree.home/portal/font and the
 * dataspace-root userformat.xml, so an org admin's save changed them for every organization
 * (Bug #77054). The EM hides those controls from org admins, but the endpoint did not enforce it.
 *
 * Behavioral guarantees covered:
 *
 * [G1] An org-scoped save does not touch the global report list type, auto-expand, user font
 *      faces/files or font style, even when the payload asks for the default fonts.
 * [G2] An org-scoped save does not write the global userformat.xml.
 * [G3] An org-scoped save still writes the org-scoped repository.tree.sort property.
 * [G4] A global save still writes all of the above.
 *
 * Portal and composer appearance (PR22, #80673): shellDefaultAppearance and shellAllowUsersChoose
 * say exactly what is stored in the save's scope; "site" means the organization has no value of
 * its own. The tests run against an in-memory property store that keys values the way
 * PropertiesEngine does (lower case, inetsoft.org.<org>. prefix for org scope, defaults.properties
 * underneath), so ShellDarkMode's own reads see what the service wrote.
 *
 * [S1] roundTripOrg: an org save of Dark and Not allowed writes the two org keys, and GET reads
 *      them back.
 * [S2] globalWritesSiteKey: a global save writes the site keys only.
 * [S3] siteRemovesOrgKey: "site" at org scope removes the org key.
 * [S4] refusedSaveWritesNothing: "site" at global scope, or a value outside the set, is refused
 *      before anything (tree sort, Modern Visualization included) is written.
 * [S5] unrelatedSaveWritesNothing: an org without a value of its own, saved with only another
 *      setting changed, still has no org key.
 * [S6] echoWritesSameState: GET then save the same model adds and removes no key.
 * [S7] nullFieldsWriteNothing: null fields write nothing, and the stored state reads back.
 * [S8] dashboardDarkModeUnchanged (guard, green at BASE by design): viewsheet.darkMode is written
 *      exactly as at BASE for both values, whatever the new fields hold.
 * [S9] freshSiteDefaults: with no keys, GET shows Light and "yes" (defaults.properties:151-152).
 * [S10] siteWithoutPrincipalKeepsSiteKeys: with no principal on the thread, "site" at org scope
 *      still removes the current org's key and leaves the site keys alone. The store mirrors
 *      PropertiesEngine's scoped writes, which fall back to the bare site key with no principal.
 * [S11] orgWriteWithoutPrincipalUsesOrgKey: with no principal on the thread, an org save of
 *      Dark and "site" writes the current org's appearance key and removes the current org's lock
 *      key, and leaves both site keys alone.
 */

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.FontFaceModel;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.util.DataSpace;
import inetsoft.util.MessageException;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.css.CSSDictionary;
import inetsoft.web.admin.model.FileData;
import inetsoft.web.admin.presentation.model.LookAndFeelSettingsModel;
import inetsoft.web.notifications.NotificationService;
import inetsoft.web.portal.ShellDarkMode;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
class LookAndFeelServiceTest {
   private LookAndFeelService service;
   private PortalThemesManager manager;
   private DataSpace dataSpace;
   private Principal principal;
   private MockedStatic<SreeEnv> sreeEnvStatic;
   private MockedStatic<OrganizationManager> orgManagerStatic;
   private MockedStatic<CSSDictionary> cssStatic;
   private MockedStatic<SUtil> sutilStatic;
   private MockedStatic<Audit> auditStatic;
   private final Map<String, String> store = new HashMap<>();
   private final Properties defaults = new Properties();
   private OrganizationManager orgManager;
   // whether ThreadContext has a principal, which PropertiesEngine's scoped writes depend on
   private boolean principalOnThread = true;

   private static final String ORG_PREFIX = "inetsoft.org.orga.";
   private static final String SITE_APPEARANCE = "portal.shelldark";
   private static final String SITE_LOCK = "portal.shelldark.locked";
   private static final String ORG_APPEARANCE = ORG_PREFIX + SITE_APPEARANCE;
   private static final String ORG_LOCK = ORG_PREFIX + SITE_LOCK;

   @BeforeEach
   void setUp() throws Exception {
      manager = mock(PortalThemesManager.class);
      // the update runs its mutation against the manager, as the real one does
      doAnswer(inv -> {
         inv.<PortalThemesManager.Mutation>getArgument(0).apply(manager);
         return null;
      }).when(manager).updateChecked(any());
      dataSpace = mock(DataSpace.class);
      principal = mock(Principal.class);

      FontFaceModel fontFace = mock(FontFaceModel.class);
      when(fontFace.getFileNamePrefix()).thenReturn("GlobalFont");
      when(manager.getUserFontFaces()).thenReturn(List.of(fontFace));
      when(dataSpace.exists(anyString(), anyString())).thenReturn(true);

      when(manager.getCssEntries()).thenReturn(new HashMap<>());
      when(manager.getLogoEntries()).thenReturn(new HashMap<>());
      when(manager.getFaviconEntries()).thenReturn(new HashMap<>());

      sreeEnvStatic = mockStatic(SreeEnv.class, withSettings().lenient());
      sreeEnvStatic.when(() -> SreeEnv.getProperty("sree.home")).thenReturn("/home");
      installPropertyStore();

      orgManager = mock(OrganizationManager.class);
      when(orgManager.getCurrentOrgID()).thenReturn("orgA");
      orgManagerStatic = mockStatic(OrganizationManager.class);
      orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(orgManager);

      cssStatic = mockStatic(CSSDictionary.class);
      sutilStatic = mockStatic(SUtil.class);
      sutilStatic.when(() -> SUtil.getActionRecord(any(Principal.class), any(), any(), any()))
         .thenReturn(mock(ActionRecord.class));
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(mock(Audit.class));

      service = new LookAndFeelService();
      inject("portalThemesManager", manager);
      inject("dataSpace", dataSpace);
      inject("notificationService", mock(NotificationService.class));
   }

   @AfterEach
   void tearDown() {
      auditStatic.close();
      sutilStatic.close();
      cssStatic.close();
      orgManagerStatic.close();
      sreeEnvStatic.close();
   }

   @Test
   void orgScopedSaveDoesNotChangeGlobalFontsOrPortalThemeSettings() throws Exception {
      service.setModel(model(true), principal, false);

      verify(manager, never()).setReportListType(anyInt());
      verify(manager, never()).setAutoExpand(anyBoolean());
      verify(manager, never()).setUserFontFaces(any());
      verify(manager, never()).setFontStyle(anyBoolean());
      verify(dataSpace, never()).delete(eq("/home/portal/font"), anyString());
   }

   @Test
   void orgScopedSaveWithCustomFontsDoesNotWriteGlobalFontFiles() throws Exception {
      LookAndFeelSettingsModel model = LookAndFeelSettingsModel.builder()
         .from(model(false))
         .userFonts(List.of("OrgFont"))
         .deleteFontFaces(List.of(manager.getUserFontFaces().get(0)))
         .build();

      service.setModel(model, principal, false);

      verify(dataSpace, never()).beginTransaction();
      verify(dataSpace, never()).delete(eq("/home/portal/font"), anyString());
      verify(manager, never()).setUserFontFaces(any());
      verify(manager, never()).setFontStyle(anyBoolean());
   }

   @Test
   void orgScopedSaveDoesNotWriteGlobalUserFormatFile() throws Exception {
      service.setModel(model(true), principal, false);

      verify(dataSpace, never()).withOutputStream(isNull(), eq("userformat.xml"), any());
   }

   @Test
   void orgScopedSaveStillWritesOrgScopedSortProperty() throws Exception {
      service.setModel(model(true), principal, false);

      sreeEnvStatic.verify(() -> SreeEnv.setProperty("repository.tree.sort", "Ascending", true));
   }

   @Test
   void globalSaveStillWritesGlobalSettings() throws Exception {
      service.setModel(model(true), principal, true);

      verify(manager).setReportListType(0);
      verify(manager).setAutoExpand(true);
      verify(manager).setUserFontFaces(Collections.emptyMap());
      verify(manager).setFontStyle(false);
      verify(dataSpace).delete("/home/portal/font", "GlobalFont.ttf");
      verify(dataSpace).withOutputStream(isNull(), eq("userformat.xml"), any());
      sreeEnvStatic.verify(() -> SreeEnv.setProperty("repository.tree.sort", "Ascending", false));
   }

   @Test
   void orgScopedReadListsOnlyCurrentOrgCssEntry() {
      Map<String, String> entries = new LinkedHashMap<>();
      entries.put("orgA", "orgA/a.css");
      entries.put("orgB", "orgB/b.css");
      when(manager.getCssEntries()).thenReturn(entries);

      LookAndFeelSettingsModel result = service.getModel(principal, false);

      assertEquals(1, result.viewsheetCSSEntries().size());
      assertEquals("orgA", result.viewsheetCSSEntries().get(0).identityName());
      assertEquals("orgA/a.css", result.viewsheetCSSEntries().get(0).fileName());
   }

   @Test
   void orgScopedReadWithoutOwnCssEntryListsNothing() {
      when(manager.getCssEntries()).thenReturn(Map.of("orgB", "orgB/b.css"));

      LookAndFeelSettingsModel result = service.getModel(principal, false);

      assertTrue(result.viewsheetCSSEntries().isEmpty());
   }

   @Test
   void globalReadStillListsAllCssEntries() {
      Map<String, String> entries = new LinkedHashMap<>();
      entries.put("orgA", "orgA/a.css");
      entries.put("orgB", "orgB/b.css");
      when(manager.getCssEntries()).thenReturn(entries);

      LookAndFeelSettingsModel result = service.getModel(principal, true);

      assertEquals(2, result.viewsheetCSSEntries().size());
   }

   // [S1]
   @Test
   void roundTripOrg() throws Exception {
      service.setModel(shellModel("dark", "no"), principal, false);

      assertEquals("true", store.get(ORG_APPEARANCE));
      assertEquals("true", store.get(ORG_LOCK));
      assertNull(store.get(SITE_APPEARANCE));
      assertNull(store.get(SITE_LOCK));
      // the exact key of the current org, never a scoped write that depends on the thread
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty("inetsoft.org.orga." + ShellDarkMode.PROPERTY, "true"));
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty("inetsoft.org.orga." + ShellDarkMode.LOCK_PROPERTY, "true"));
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty(contains("portal.shellDark"), any(), anyBoolean()), never());

      LookAndFeelSettingsModel read = service.getModel(principal, false);
      assertEquals("dark", read.shellDefaultAppearance());
      assertEquals("no", read.shellAllowUsersChoose());

      service.setModel(shellModel("light", "yes"), principal, false);

      assertEquals("false", store.get(ORG_APPEARANCE));
      assertEquals("false", store.get(ORG_LOCK));
   }

   // [S2]
   @Test
   void globalWritesSiteKey() throws Exception {
      service.setModel(shellModel("dark", "no"), principal, true);

      sreeEnvStatic.verify(() -> SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true", false));
      sreeEnvStatic.verify(() -> SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true", false));
      assertEquals(Map.of(SITE_APPEARANCE, "true", SITE_LOCK, "true"), shellEntries());

      LookAndFeelSettingsModel read = service.getModel(principal, true);
      assertEquals("dark", read.shellDefaultAppearance());
      assertEquals("no", read.shellAllowUsersChoose());
   }

   // [S3]
   @Test
   void siteRemovesOrgKey() throws Exception {
      store.put(SITE_APPEARANCE, "true");
      store.put(SITE_LOCK, "true");
      store.put(ORG_APPEARANCE, "false");
      store.put(ORG_LOCK, "false");

      service.setModel(shellModel("site", "site"), principal, false);

      assertEquals(Map.of(SITE_APPEARANCE, "true", SITE_LOCK, "true"), shellEntries());
      LookAndFeelSettingsModel read = service.getModel(principal, false);
      assertEquals("site", read.shellDefaultAppearance());
      assertEquals("site", read.shellAllowUsersChoose());
      assertTrue(ShellDarkMode.isDefaultDark("orgA"));
      assertTrue(ShellDarkMode.isLocked("orgA"));
   }

   // [S4]
   @Test
   void refusedSaveWritesNothing() throws Exception {
      String[][] refused = {
         // appearance, allow users to choose, global
         { "site", null, "true" },
         { null, "site", "true" },
         { "maybe", null, "false" },
         { null, "maybe", "false" },
         { "maybe", null, "true" },
         { null, "maybe", "true" },
      };

      for(String[] values : refused) {
         boolean global = Boolean.parseBoolean(values[2]);
         // the tree sort and Modern Visualization differ from what is stored, so a write would show
         LookAndFeelSettingsModel model = LookAndFeelSettingsModel.builder()
            .from(model(true))
            .ascending(false)
            .modernVisualization(true)
            .shellDefaultAppearance(values[0])
            .shellAllowUsersChoose(values[1])
            .build();

         assertThrows(MessageException.class, () -> service.setModel(model, principal, global),
                      Arrays.toString(values));
      }

      verify(manager, never()).updateChecked(any());
      sreeEnvStatic.verify(() -> SreeEnv.setProperty(anyString(), any(), anyBoolean()), never());
      sreeEnvStatic.verify(() -> SreeEnv.setProperty(anyString(), any()), never());
      sreeEnvStatic.verify(() -> SreeEnv.remove(anyString(), anyBoolean()), never());
      sreeEnvStatic.verify(() -> SreeEnv.remove(anyString()), never());
      sreeEnvStatic.verify(() -> SreeEnv.resetProperty(anyString(), anyBoolean()), never());
      sreeEnvStatic.verify(SreeEnv::save, never());
      assertTrue(store.isEmpty(), store.toString());
   }

   // [S5]
   @Test
   void unrelatedSaveWritesNothing() throws Exception {
      store.put(SITE_APPEARANCE, "true");

      LookAndFeelSettingsModel read = service.getModel(principal, false);
      assertEquals("site", read.shellDefaultAppearance());
      assertEquals("site", read.shellAllowUsersChoose());

      LookAndFeelSettingsModel changed = LookAndFeelSettingsModel.builder()
         .from(read)
         .ascending(!read.ascending())
         .build();
      service.setModel(changed, principal, false);

      assertEquals(Map.of(SITE_APPEARANCE, "true"), shellEntries());
      assertNull(store.get(ORG_APPEARANCE));
      assertNull(store.get(ORG_LOCK));
   }

   // [S6]
   @Test
   void echoWritesSameState() throws Exception {
      // the site is dark, the org allows users to choose on its own and follows the site's default
      store.put(SITE_APPEARANCE, "true");
      store.put(SITE_LOCK, "true");
      store.put(ORG_LOCK, "false");
      Map<String, String> before = shellEntries();

      LookAndFeelSettingsModel org = service.getModel(principal, false);
      assertEquals("site", org.shellDefaultAppearance());
      assertEquals("yes", org.shellAllowUsersChoose());
      service.setModel(org, principal, false);
      assertEquals(before, shellEntries());
      assertEquals(org, service.getModel(principal, false));

      LookAndFeelSettingsModel site = service.getModel(principal, true);
      assertEquals("dark", site.shellDefaultAppearance());
      assertEquals("no", site.shellAllowUsersChoose());
      service.setModel(site, principal, true);
      assertEquals(before, shellEntries());
      assertEquals(site, service.getModel(principal, true));
   }

   // [S7]
   @Test
   void nullFieldsWriteNothing() throws Exception {
      store.put(SITE_APPEARANCE, "false");
      store.put(ORG_APPEARANCE, "true");
      store.put(ORG_LOCK, "true");
      Map<String, String> before = shellEntries();

      service.setModel(shellModel(null, null), principal, false);
      service.setModel(shellModel(null, null), principal, true);

      assertEquals(before, shellEntries());
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty(startsWith("portal.shellDark"), any(), anyBoolean()), never());
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty(contains("portal.shellDark"), any()), never());
      sreeEnvStatic.verify(
         () -> SreeEnv.resetProperty(startsWith("portal.shellDark"), anyBoolean()), never());
      sreeEnvStatic.verify(
         () -> SreeEnv.remove(startsWith("portal.shellDark"), anyBoolean()), never());
      sreeEnvStatic.verify(() -> SreeEnv.remove(contains("portal.shellDark")), never());

      LookAndFeelSettingsModel read = service.getModel(principal, false);
      assertEquals("dark", read.shellDefaultAppearance());
      assertEquals("no", read.shellAllowUsersChoose());
      LookAndFeelSettingsModel site = service.getModel(principal, true);
      assertEquals("light", site.shellDefaultAppearance());
      assertEquals("yes", site.shellAllowUsersChoose());
   }

   // [S8] guard: green at BASE by design
   @Test
   void dashboardDarkModeUnchanged() throws Exception {
      for(boolean global : new boolean[] { false, true }) {
         for(boolean darkMode : new boolean[] { false, true }) {
            sreeEnvStatic.clearInvocations();
            LookAndFeelSettingsModel model = LookAndFeelSettingsModel.builder()
               .from(model(true))
               .darkMode(darkMode)
               .shellDefaultAppearance(darkMode ? "light" : "dark")
               .shellAllowUsersChoose(darkMode ? "yes" : "no")
               .build();

            service.setModel(model, principal, global);

            String expected = Boolean.toString(darkMode);
            sreeEnvStatic.verify(
               () -> SreeEnv.setProperty("viewsheet.darkMode", expected, !global), times(1));
            sreeEnvStatic.verify(
               () -> SreeEnv.setProperty(eq("viewsheet.darkMode"), any(), anyBoolean()), times(1));
         }
      }
   }

   // [S9]
   @Test
   void freshSiteDefaults() throws Exception {
      assertEquals("false", defaults.getProperty("portal.shelldark"));
      assertEquals("false", defaults.getProperty("portal.shelldark.locked"));
      assertTrue(store.isEmpty());

      LookAndFeelSettingsModel site = service.getModel(principal, true);
      assertEquals("light", site.shellDefaultAppearance());
      assertEquals("yes", site.shellAllowUsersChoose());

      LookAndFeelSettingsModel org = service.getModel(principal, false);
      assertEquals("site", org.shellDefaultAppearance());
      assertEquals("site", org.shellAllowUsersChoose());

      assertEquals(new LookAndFeelService.ShellSiteSettings("light", "yes"),
                   service.getShellSiteSettings());
   }

   // [S10]
   @Test
   void siteWithoutPrincipalKeepsSiteKeys() throws Exception {
      principalOnThread = false;
      store.put(SITE_APPEARANCE, "true");
      store.put(SITE_LOCK, "true");
      store.put(ORG_APPEARANCE, "false");
      store.put(ORG_LOCK, "false");

      service.setModel(shellModel("site", "site"), principal, false);

      assertEquals(Map.of(SITE_APPEARANCE, "true", SITE_LOCK, "true"), shellEntries());
   }

   // [S11]
   @Test
   void orgWriteWithoutPrincipalUsesOrgKey() throws Exception {
      principalOnThread = false;
      store.put(SITE_APPEARANCE, "false");
      store.put(SITE_LOCK, "true");
      store.put(ORG_LOCK, "false");

      service.setModel(shellModel("dark", "site"), principal, false);

      assertEquals(Map.of(SITE_APPEARANCE, "false", SITE_LOCK, "true", ORG_APPEARANCE, "true"),
                   shellEntries());
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty("inetsoft.org.orga." + ShellDarkMode.PROPERTY, "true"));
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty(contains("portal.shellDark"), any(), anyBoolean()), never());
   }

   private LookAndFeelSettingsModel shellModel(String appearance, String allowUsersChoose) {
      return LookAndFeelSettingsModel.builder()
         .from(model(true))
         .shellDefaultAppearance(appearance)
         .shellAllowUsersChoose(allowUsersChoose)
         .build();
   }

   /**
    * Backs SreeEnv's property reads and writes with {@link #store}, keyed the way PropertiesEngine
    * stores them, with defaults.properties underneath.
    */
   private void installPropertyStore() throws Exception {
      try(InputStream in = getClass().getResourceAsStream("/inetsoft/report/defaults.properties")) {
         defaults.load(in);
      }

      sreeEnvStatic.when(SreeEnv::getDefaultProperties).thenReturn(defaults);
      sreeEnvStatic.when(() -> SreeEnv.getProperty(anyString(), anyBoolean(), anyBoolean()))
         .thenAnswer(inv -> read(inv.getArgument(0), inv.getArgument(2)));
      sreeEnvStatic.when(() -> SreeEnv.setProperty(anyString(), any(), anyBoolean()))
         .thenAnswer(inv -> {
            String key = writeKey(inv.getArgument(0), inv.getArgument(2));
            String value = inv.getArgument(1);

            if(value == null) {
               store.remove(key);
            }
            else {
               store.put(key, value);
            }

            return null;
         });
      sreeEnvStatic.when(() -> SreeEnv.setProperty(anyString(), any()))
         .thenAnswer(inv -> {
            String key = storeKey(inv.getArgument(0), false);
            String value = inv.getArgument(1);

            if(value == null) {
               store.remove(key);
            }
            else {
               store.put(key, value);
            }

            return null;
         });
      sreeEnvStatic.when(() -> SreeEnv.remove(anyString(), anyBoolean()))
         .thenAnswer(inv -> store.remove(writeKey(inv.getArgument(0), inv.getArgument(1))));
      sreeEnvStatic.when(() -> SreeEnv.remove(anyString()))
         .thenAnswer(inv -> store.remove(storeKey(inv.getArgument(0), false)));
      sreeEnvStatic.when(() -> SreeEnv.resetProperty(anyString(), anyBoolean()))
         .thenCallRealMethod();
   }

   /**
    * The key a scoped write or remove changes: like PropertiesEngine.setProperty(name, val, true)
    * and remove(name, true), the org prefix is added only when ThreadContext has a principal, and
    * the bare site key is changed when it has none.
    */
   private String writeKey(String name, boolean orgScope) {
      return storeKey(name, orgScope && principalOnThread);
   }

   private String read(String name, boolean orgScope) {
      String key = storeKey(name, orgScope);

      if(orgScope && !store.containsKey(key)) {
         key = storeKey(name, false);
      }

      String value = store.get(key);
      return value != null ? value : defaults.getProperty(key);
   }

   private static String storeKey(String name, boolean orgScope) {
      String key = name.toLowerCase();
      return orgScope ? ORG_PREFIX + key : key;
   }

   private Map<String, String> shellEntries() {
      return store.entrySet().stream()
         .filter(e -> e.getKey().contains("portal.shelldark"))
         .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
   }

   private LookAndFeelSettingsModel model(boolean defaultFont) {
      String userformat = Base64.getEncoder()
         .encodeToString("<userformat/>".getBytes(StandardCharsets.UTF_8));

      return LookAndFeelSettingsModel.builder()
         .ascending(true)
         .repositoryTree(true)
         .expand(true)
         .defaultLogo(true)
         .defaultFavicon(true)
         .defaultViewsheet(true)
         .defaultFont(defaultFont)
         .userFonts(new ArrayList<>())
         .fontFaces(new ArrayList<>())
         .userformatFile(FileData.builder().name("userformat.xml").content(userformat).build())
         .vsEnabled(true)
         .modernVisualization(true)
         .build();
   }

   private void inject(String name, Object value) throws Exception {
      Field field = LookAndFeelService.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(service, value);
   }
}
