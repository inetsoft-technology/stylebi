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
package inetsoft.uql.asset;

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * A save does not overwrite a version of the sheet that someone else saved after the composer tab
 * loaded it, and the dependency maintenance of other saves does not count as such a version.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Tag("integration")
class SheetBaselineSaveTest {
   private static final String FOLDER = "SheetBaseline84492";

   @BeforeEach
   void setUp(TestInfo info) throws Exception {
      // the test is about the stamp of the sheet, not about who may write it
      AssetRepository.IGNORE_PERM.set(true);
      org = Organization.getDefaultOrganizationID();
      alice = new XPrincipal(new IdentityID("alice", org));
      bob = new XPrincipal(new IdentityID("bob", org));
      repository = AssetUtil.getAssetRepository(false);
      AssetEntry folder = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.REPOSITORY_FOLDER, FOLDER, null, org);

      if(!repository.containsEntry(folder)) {
         repository.addFolder(folder, null);
      }

      name = FOLDER + "/" + info.getTestMethod().orElseThrow().getName();
   }

   @AfterEach
   void tearDown() {
      AssetRepository.IGNORE_PERM.set(false);
      SheetBaseline.clear();
   }

   @Test
   void saveIsRejectedWhenSomeoneElseSavedSinceTheTabLoadedTheSheet() throws Exception {
      AssetEntry entry = viewsheetEntry(name);
      repository.setSheet(entry, new Viewsheet(), alice, true);
      RuntimeSheet tab = openTab(entry, alice);

      pause();
      repository.setSheet(entry(entry), new Viewsheet(), bob, true);
      AbstractSheet stored = stored(entry);
      assertEquals("bob", stored.getLastModifiedBy());
      long storedStamp = stored.getLastModified();

      SheetBaseline.expect(tab, false);
      SheetModifiedException ex = assertThrows(
         SheetModifiedException.class,
         () -> repository.setSheet(entry(entry), new Viewsheet(), alice, true));
      SheetBaseline.clear();

      assertTrue(ex.getMessage().contains("bob"), ex.getMessage());
      // nothing was written
      assertEquals("bob", stored(entry).getLastModifiedBy());
      assertEquals(storedStamp, stored(entry).getLastModified());
   }

   @Test
   void overwriteSavesAndRefreshMovesTheBaseline() throws Exception {
      AssetEntry entry = viewsheetEntry(name);
      repository.setSheet(entry, new Viewsheet(), alice, true);
      RuntimeSheet tab = openTab(entry, alice);
      pause();
      repository.setSheet(entry(entry), new Viewsheet(), bob, true);

      // the user chose to overwrite
      pause();
      AssetEntry saved = entry(entry);
      SheetBaseline.expect(tab, true);
      repository.setSheet(saved, new Viewsheet(), alice, true);
      SheetBaseline.clear();
      SheetBaseline.refresh(tab, saved);
      assertEquals("alice", stored(entry).getLastModifiedBy());

      // the tab's next save sees its own version and goes through
      pause();
      saved = entry(entry);
      SheetBaseline.expect(tab, false);
      repository.setSheet(saved, new Viewsheet(), alice, true);
      SheetBaseline.clear();
      SheetBaseline.refresh(tab, saved);

      // and a save by someone else is detected again
      pause();
      repository.setSheet(entry(entry), new Viewsheet(), bob, true);
      SheetBaseline.expect(tab, false);
      assertThrows(SheetModifiedException.class,
                   () -> repository.setSheet(entry(entry), new Viewsheet(), alice, true));
   }

   @Test
   void newSheetIsNeverChecked() throws Exception {
      AssetEntry entry = viewsheetEntry(name);
      RuntimeSheet tab = runtimeSheet(entry, new HashMap<>());

      // a tab on a sheet that is not stored yet has no baseline
      SheetBaseline.expect(tab, false);
      repository.setSheet(entry, new Viewsheet(), alice, true);

      assertEquals("alice", stored(entry).getLastModifiedBy());
   }

   /**
    * Saving a viewsheet adds it to the outer dependencies of its worksheet and writes the
    * worksheet. That must not change the stamp, or every save of a dependent would be a conflict
    * for a tab that has the worksheet open.
    */
   @Test
   void savingADependentDoesNotChangeTheStampOfTheSheetItDependsOn() throws Exception {
      AssetEntry wsEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.WORKSHEET, name + "Ws", null, org);
      repository.setSheet(wsEntry, new Worksheet(), alice, true);
      AbstractSheet ws = stored(wsEntry);
      long stamp = ws.getLastModified();
      String by = ws.getLastModifiedBy();
      assertEquals("alice", by);
      RuntimeSheet tab = openTab(wsEntry, alice);

      pause();
      AssetEntry vsEntry = viewsheetEntry(name + "Vs");
      Viewsheet vs = new Viewsheet();
      vs.setBaseEntry(wsEntry);
      repository.setSheet(vsEntry, vs, bob, true);

      ws = stored(wsEntry);
      assertTrue(java.util.Arrays.asList(ws.getOuterDependencies()).contains(vsEntry),
                 "the worksheet was not rewritten, the test does not exercise the dependency");
      assertEquals(stamp, ws.getLastModified());
      assertEquals(by, ws.getLastModifiedBy());

      // so the tab that has the worksheet open can still save it
      pause();
      AssetEntry saved = entry(wsEntry);
      SheetBaseline.expect(tab, false);
      repository.setSheet(saved, new Worksheet(), alice, true);
   }

   private RuntimeSheet openTab(AssetEntry entry, Principal user) throws Exception {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet tab = runtimeSheet(entry, props);
      SheetBaseline.record(tab, repository.getSheet(entry(entry), user, false, AssetContent.ALL));
      assertNotNull(props.get(SheetBaseline.PROPERTY), "the loaded sheet has no baseline");
      return tab;
   }

   private AbstractSheet stored(AssetEntry entry) throws Exception {
      return repository.getSheet(entry(entry), alice, false, AssetContent.ALL);
   }

   // a fresh entry like the one the composer holds, the engine stamps the entry it is given
   private AssetEntry entry(AssetEntry entry) {
      return (AssetEntry) entry.clone();
   }

   private AssetEntry viewsheetEntry(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null,
                            org);
   }

   private static RuntimeSheet runtimeSheet(AssetEntry entry, Map<String, Object> props) {
      RuntimeSheet rs = mock(RuntimeSheet.class);
      when(rs.getEntry()).thenReturn(entry);
      doAnswer(inv -> {
         String key = inv.getArgument(0);
         Object value = inv.getArgument(1);

         if(value == null) {
            props.remove(key);
         }
         else {
            props.put(key, value);
         }

         return null;
      }).when(rs).setProperty(anyString(), any());
      when(rs.getProperty(anyString())).thenAnswer(inv -> props.get((String) inv.getArgument(0)));
      return rs;
   }

   // the stamps are in milliseconds
   private static void pause() throws InterruptedException {
      Thread.sleep(15);
   }

   private String org;
   private String name;
   private Principal alice;
   private Principal bob;
   private AssetRepository repository;
}
