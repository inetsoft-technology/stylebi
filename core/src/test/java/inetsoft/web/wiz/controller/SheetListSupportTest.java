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

package inetsoft.web.wiz.controller;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.web.admin.sheet.Sheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Pins what {@code SheetListSupport} lists: a viewsheet is listed exactly when the repository's
 * single READ decision for it ({@code checkAssetPermission}, the one {@code open_viewsheet}
 * makes) allows it, independent of the READ state of its parent folders. Worksheets keep the
 * ASSET READ walk and private sheets the private-tree check.
 */
@Tag("core")
class SheetListSupportTest {
   @Test
   void listsAViewsheetWithAnExplicitGrantEvenWhenItsFolderIsNotReadable() throws Exception {
      Fixture f = new Fixture(Set.of("Examples/Census"));
      Sheet census = global(AssetEntry.Type.VIEWSHEET, "Examples/Census");
      Sheet other = global(AssetEntry.Type.VIEWSHEET, "Examples/Sales Summary");

      try(MockedStatic<SreeEnv> env = secured(); MockedStatic<SecurityEngine> sec = folderDenied()) {
         List<String> r = f.list(census, other);
         assertEquals(List.of("Examples/Census"), r);
      }
   }

   @Test
   void dropsAViewsheetWhoseOnlyGrantIsAnAssetGrant() throws Exception {
      // the engine's viewsheet decision is REPORT; an ASSET-only grant does not open it
      Fixture f = new Fixture(Set.of());
      Sheet vs = global(AssetEntry.Type.VIEWSHEET, "Examples/Census");

      try(MockedStatic<SreeEnv> env = secured(); MockedStatic<SecurityEngine> sec = allowAll()) {
         assertTrue(f.list(vs).isEmpty());
      }
   }

   @Test
   void dropsEveryViewsheetWhenNothingIsGranted() throws Exception {
      Fixture f = new Fixture(Set.of());

      try(MockedStatic<SreeEnv> env = secured(); MockedStatic<SecurityEngine> sec = allowAll()) {
         assertTrue(f.list(global(AssetEntry.Type.VIEWSHEET, "Examples/Census"),
                           global(AssetEntry.Type.VIEWSHEET, "Examples/Sales Summary")).isEmpty());
      }
   }

   @Test
   void viewsheetDecisionDoesNotConsultTheAssetWalk() throws Exception {
      Fixture f = new Fixture(Set.of("Examples/Census"));

      try(MockedStatic<SreeEnv> env = secured();
          MockedStatic<SecurityEngine> sec = mockStatic(SecurityEngine.class))
      {
         SecurityEngine engine = mock(SecurityEngine.class);
         sec.when(SecurityEngine::getSecurity).thenReturn(engine);
         assertEquals(List.of("Examples/Census"),
                      f.list(global(AssetEntry.Type.VIEWSHEET, "Examples/Census")));
         verifyNoInteractions(engine);
      }
   }

   @Test
   void worksheetsKeepTheAssetWalkOverParentFolders() throws Exception {
      Fixture f = new Fixture(Set.of("Locked/WS", "Open/WS"));
      Sheet locked = global(AssetEntry.Type.WORKSHEET, "Locked/WS");
      Sheet open = global(AssetEntry.Type.WORKSHEET, "Open/WS");

      try(MockedStatic<SreeEnv> env = secured();
          MockedStatic<SecurityEngine> sec = mockStatic(SecurityEngine.class))
      {
         SecurityEngine engine = mock(SecurityEngine.class);
         sec.when(SecurityEngine::getSecurity).thenReturn(engine);
         when(engine.checkPermission(any(), eq(ResourceType.ASSET), anyString(), any()))
            .thenReturn(true);
         when(engine.checkPermission(any(), eq(ResourceType.ASSET), eq("Locked"), any()))
            .thenReturn(false);

         assertEquals(List.of("Open/WS"), f.list(locked, open));
         verify(f.repository, never())
            .checkAssetPermission(any(), any(AssetEntry.class), any(ResourceAction.class));
      }
   }

   @Test
   void privateViewsheetsStillUseThePrivateTreeCheck() throws Exception {
      Fixture f = new Fixture(Set.of());
      IdentityID id = new IdentityID("bob", "org1");
      AssetEntry e = new AssetEntry(
         AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET, "Mine/VS1", id);
      Sheet mine = new Sheet(e.toIdentifier(), "Mine/VS1", e.toView(), false, id, null);

      try(MockedStatic<SreeEnv> env = secured(); MockedStatic<SecurityEngine> sec = allowAll()) {
         assertEquals(List.of("Mine/VS1"), f.list(mine));
         verify(f.repository).checkAssetPermission(
            any(), any(AssetEntry.class), eq(ResourceAction.READ), eq(true));

         doThrow(new RuntimeException("denied")).when(f.repository)
            .checkAssetPermission(any(), any(AssetEntry.class), eq(ResourceAction.READ), eq(true));
         assertTrue(f.list(mine).isEmpty());
      }
   }

   private static MockedStatic<SreeEnv> secured() {
      MockedStatic<SreeEnv> env = mockStatic(SreeEnv.class);
      env.when(() -> SreeEnv.getProperty("security.provider")).thenReturn("custom");
      return env;
   }

   private static MockedStatic<SecurityEngine> allowAll() throws Exception {
      MockedStatic<SecurityEngine> sec = mockStatic(SecurityEngine.class);
      SecurityEngine engine = mock(SecurityEngine.class);
      sec.when(SecurityEngine::getSecurity).thenReturn(engine);
      when(engine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      return sec;
   }

   /** Every resource is readable except the Examples folder, under either resource type. */
   private static MockedStatic<SecurityEngine> folderDenied() throws Exception {
      MockedStatic<SecurityEngine> sec = mockStatic(SecurityEngine.class);
      SecurityEngine engine = mock(SecurityEngine.class);
      sec.when(SecurityEngine::getSecurity).thenReturn(engine);
      when(engine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      when(engine.checkPermission(any(), any(ResourceType.class), eq("Examples"), any()))
         .thenReturn(false);
      return sec;
   }

   private static Sheet global(AssetEntry.Type type, String path) {
      AssetEntry e = new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null);
      return new Sheet(e.toIdentifier(), path, e.toView(), true, null, null);
   }

   /** A repository whose READ decision is one grant per exact entry path, as the engine's is. */
   private static final class Fixture {
      final AssetRepository repository = mock(AssetRepository.class);
      final Principal principal = mock(Principal.class);

      Fixture(Set<String> granted) throws Exception {
         doAnswer(inv -> {
            AssetEntry entry = inv.getArgument(1);

            if(!granted.contains(entry.getPath())) {
               throw new SecurityException("denied " + entry.getPath());
            }

            return null;
         }).when(repository).checkAssetPermission(
            any(), any(AssetEntry.class), eq(ResourceAction.READ));
      }

      List<String> list(Sheet... sheets) {
         List<String> paths = new ArrayList<>();
         SheetListSupport.list(List.of(sheets), principal, repository,
                               (path, label, scope, owner) -> path)
            .forEach(paths::add);
         return paths;
      }
   }
}
