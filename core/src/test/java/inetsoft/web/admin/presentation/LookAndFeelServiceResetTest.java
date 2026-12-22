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
 * LookAndFeelService.setModel() writes repository.tree.sort org-scoped for an org admin
 * (globalSettings=false), but resetSettings() only reset it inside the global branch, so an
 * org admin's Reset left the org's sort order in place (Bug #77267).
 *
 * Behavioral guarantees covered:
 *
 * [G1] An org-scoped reset removes the org-scoped repository.tree.sort, so the org falls back
 *      to the global value, and does not write the global property.
 * [G2] A global reset still sets the global repository.tree.sort to its default.
 *
 * Portal and composer appearance (PR22, #80673), against an in-memory property store keyed the
 * way PropertiesEngine stores values, defaults.properties' two keys underneath:
 *
 * [S1] orgResetRemovesKeys: an org reset removes the org's portal.shellDark and
 *      portal.shellDark.locked, so the org follows the site again; the site keys are untouched.
 * [S2] globalResetRemovesSiteValues: a global reset removes the site's own keys, so the
 *      defaults.properties values apply again (light, users may choose); org keys are untouched.
 * [S3] orgResetWithoutPrincipalKeepsSiteKeys: with no principal on the thread, an org reset still
 *      removes the current org's keys and leaves the site keys alone. The store mirrors
 *      PropertiesEngine's scoped writes, which fall back to the bare site key with no principal.
 */

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.util.DataSpace;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.css.CSSDictionary;
import inetsoft.web.notifications.NotificationService;
import inetsoft.web.portal.ShellDarkMode;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
class LookAndFeelServiceResetTest {
   private LookAndFeelService service;
   private MockedStatic<SreeEnv> sreeEnvStatic;
   private MockedStatic<OrganizationManager> orgManagerStatic;
   private MockedStatic<CSSDictionary> cssStatic;
   private MockedStatic<SUtil> sutilStatic;
   private MockedStatic<Audit> auditStatic;
   private final Map<String, String> store = new HashMap<>();
   private final Properties defaults = new Properties();
   // whether ThreadContext has a principal, which PropertiesEngine's scoped writes depend on
   private boolean principalOnThread = true;

   private static final String ORG_PREFIX = "inetsoft.org.orga.";
   private static final String SITE_APPEARANCE = "portal.shelldark";
   private static final String SITE_LOCK = "portal.shelldark.locked";
   private static final String ORG_APPEARANCE = ORG_PREFIX + SITE_APPEARANCE;
   private static final String ORG_LOCK = ORG_PREFIX + SITE_LOCK;

   @BeforeEach
   void setUp() throws Exception {
      sreeEnvStatic = mockStatic(SreeEnv.class, withSettings().lenient());
      sreeEnvStatic.when(() -> SreeEnv.getProperty("sree.home")).thenReturn("/home");
      sreeEnvStatic.when(() -> SreeEnv.resetProperty(anyString(), anyBoolean()))
         .thenCallRealMethod();
      defaults.setProperty("repository.tree.sort", "Ascending");
      Properties fileDefaults = new Properties();

      try(InputStream in = getClass().getResourceAsStream("/inetsoft/report/defaults.properties")) {
         fileDefaults.load(in);
      }

      defaults.setProperty(SITE_APPEARANCE, fileDefaults.getProperty(SITE_APPEARANCE));
      defaults.setProperty(SITE_LOCK, fileDefaults.getProperty(SITE_LOCK));
      sreeEnvStatic.when(SreeEnv::getDefaultProperties).thenReturn(defaults);
      installPropertyStore();

      OrganizationManager orgManager = mock(OrganizationManager.class);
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
      PortalThemesManager manager = mock(PortalThemesManager.class);
      // the update runs its mutation against the manager, as the real one does
      doAnswer(inv -> {
         inv.<PortalThemesManager.Mutation>getArgument(0).apply(manager);
         return null;
      }).when(manager).updateChecked(any());
      inject("portalThemesManager", manager);
      inject("dataSpace", mock(DataSpace.class));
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
   void orgScopedResetRemovesOrgScopedRepositoryTreeSort() throws Exception {
      service.resetSettings(mock(Principal.class), false);

      sreeEnvStatic.verify(() -> SreeEnv.remove("repository.tree.sort", true));
      sreeEnvStatic.verify(
         () -> SreeEnv.setProperty(eq("repository.tree.sort"), any(), eq(false)), never());
   }

   @Test
   void globalResetSetsGlobalRepositoryTreeSortToDefault() throws Exception {
      try {
         service.resetSettings(mock(Principal.class), true);
      }
      catch(Exception ignore) {
         // font/userformat cleanup needs more of the environment; the property is written first
      }

      sreeEnvStatic.verify(() -> SreeEnv.setProperty("repository.tree.sort", "Ascending", false));
   }

   // [S1]
   @Test
   void orgResetRemovesKeys() throws Exception {
      store.put(SITE_APPEARANCE, "true");
      store.put(SITE_LOCK, "true");
      store.put(ORG_APPEARANCE, "false");
      store.put(ORG_LOCK, "false");

      service.resetSettings(mock(Principal.class), false);

      sreeEnvStatic.verify(() -> SreeEnv.remove("inetsoft.org.orga." + ShellDarkMode.PROPERTY));
      sreeEnvStatic.verify(
         () -> SreeEnv.remove("inetsoft.org.orga." + ShellDarkMode.LOCK_PROPERTY));
      sreeEnvStatic.verify(() -> SreeEnv.remove(contains("portal.shellDark"), anyBoolean()), never());
      assertFalse(store.containsKey(ORG_APPEARANCE));
      assertFalse(store.containsKey(ORG_LOCK));
      assertEquals("true", store.get(SITE_APPEARANCE));
      assertEquals("true", store.get(SITE_LOCK));
      // the org follows the site again
      assertTrue(ShellDarkMode.isDefaultDark("orgA"));
      assertTrue(ShellDarkMode.isLocked("orgA"));
   }

   // [S2]
   @Test
   void globalResetRemovesSiteValues() throws Exception {
      assertEquals("false", defaults.getProperty(SITE_APPEARANCE));
      assertEquals("false", defaults.getProperty(SITE_LOCK));
      store.put(SITE_APPEARANCE, "true");
      store.put(SITE_LOCK, "true");
      store.put(ORG_APPEARANCE, "true");
      store.put(ORG_LOCK, "true");

      service.resetSettings(mock(Principal.class), true);

      // the site's own values are gone, not rewritten
      assertFalse(store.containsKey(SITE_APPEARANCE));
      assertFalse(store.containsKey(SITE_LOCK));
      assertFalse(ShellDarkMode.isDefaultDark(null));
      assertFalse(ShellDarkMode.isLocked(null));
      assertEquals(new LookAndFeelService.ShellSiteSettings("light", "yes"),
                   service.getShellSiteSettings());
      // a global reset doesn't touch the organizations' own values
      assertEquals("true", store.get(ORG_APPEARANCE));
      assertEquals("true", store.get(ORG_LOCK));
   }

   // [S3]
   @Test
   void orgResetWithoutPrincipalKeepsSiteKeys() throws Exception {
      principalOnThread = false;
      store.put(SITE_APPEARANCE, "true");
      store.put(SITE_LOCK, "true");
      store.put(ORG_APPEARANCE, "false");
      store.put(ORG_LOCK, "false");

      service.resetSettings(mock(Principal.class), false);

      assertFalse(store.containsKey(ORG_APPEARANCE));
      assertFalse(store.containsKey(ORG_LOCK));
      assertEquals("true", store.get(SITE_APPEARANCE));
      assertEquals("true", store.get(SITE_LOCK));
   }

   /**
    * Backs SreeEnv's property reads and writes with {@link #store}, keyed the way PropertiesEngine
    * stores them, with {@link #defaults} underneath.
    */
   private void installPropertyStore() {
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
      sreeEnvStatic.when(() -> SreeEnv.remove(anyString(), anyBoolean()))
         .thenAnswer(inv -> store.remove(writeKey(inv.getArgument(0), inv.getArgument(1))));
      sreeEnvStatic.when(() -> SreeEnv.remove(anyString()))
         .thenAnswer(inv -> store.remove(storeKey(inv.getArgument(0), false)));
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

   private void inject(String name, Object value) throws Exception {
      Field field = LookAndFeelService.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(service, value);
   }
}
