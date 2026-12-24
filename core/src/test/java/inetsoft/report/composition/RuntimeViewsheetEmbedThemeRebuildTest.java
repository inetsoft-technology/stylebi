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
package inetsoft.report.composition;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.sree.SreeEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Feature #85352 (N4): the host's theme stamp is applied to the runtime copy at open. A sheet that
 * the runtime rebuilds from its original (bookmark goto, Home) must be stamped again, and the saved
 * original must never be touched.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               RuntimeViewsheetEmbedThemeRebuildTest.LockConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RuntimeViewsheetEmbedThemeRebuildTest {
   private static final IdentityID OWNER = new IdentityID("tester", "host-org");

   @Configuration
   static class LockConfiguration {
      @Bean
      BookmarkLockManager bookmarkLockManager() {
         return mock(BookmarkLockManager.class);
      }
   }

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   private static void set(Object target, Class<?> owner, String name, Object value)
      throws Exception
   {
      Field field = owner.getDeclaredField(name);
      field.setAccessible(true);
      field.set(target, value);
   }

   /** One marked text and one classic text. */
   private static Viewsheet sheet(VizMark mark) {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new TextVSAssembly(vs, "Classic1"));
      ((VSAssembly) vs.getAssembly("Text1")).getVSAssemblyInfo().setVizMark(mark);
      return vs;
   }

   private static VizMark markOf(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getVizMark();
   }

   /** A runtime whose live sheet is a stamped copy of the original, as after an embedded open. */
   private static RuntimeViewsheet runtime(Viewsheet original, Viewsheet live, VizMark theme)
      throws Exception
   {
      RuntimeViewsheet rvs = new RuntimeViewsheet();
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.toView()).thenReturn("vs1");
      when(entry.getPath()).thenReturn("examples/vs1");
      VSBookmark ibookmark = new VSBookmark();
      ibookmark.addBookmark(VSBookmark.INITIAL_STATE, original, VSBookmarkInfo.PRIVATE, false, true);
      Map<String, VSBookmark> map = new HashMap<>();
      map.put(OWNER.convertToKey(), new VSBookmark());
      set(rvs, RuntimeSheet.class, "user", new XPrincipal(OWNER));
      set(rvs, RuntimeSheet.class, "entry", entry);
      set(rvs, RuntimeViewsheet.class, "vs", live);
      set(rvs, RuntimeViewsheet.class, "originalVs", original);
      set(rvs, RuntimeViewsheet.class, "ibookmark", ibookmark);
      set(rvs, RuntimeViewsheet.class, "bookmarksMap", map);
      set(rvs, RuntimeViewsheet.class, "mode", Viewsheet.SHEET_RUNTIME_MODE);
      set(rvs, RuntimeViewsheet.class, "rep", mock(AssetRepository.class));
      set(rvs, RuntimeViewsheet.class, "box", mock(ViewsheetSandbox.class));
      rvs.setEmbedTheme(theme);
      return rvs;
   }

   @Test
   void homeBookmarkRebuildFromTheOriginalIsStampedAgain() throws Exception {
      Viewsheet original = sheet(VizMark.MODERN_LIGHT);
      Viewsheet live = (Viewsheet) original.clone();
      VizModernizeUtil.applyMarkToMarked(live, VizMark.MODERN_DARK);
      RuntimeViewsheet rvs = runtime(original, live, VizMark.MODERN_DARK);

      assertTrue(rvs.gotoBookmark(VSBookmark.HOME_BOOKMARK, OWNER, null));

      Viewsheet rebuilt = rvs.getViewsheet();
      assertNotSame(live, rebuilt);
      assertEquals(VizMark.MODERN_DARK, markOf(rebuilt, "Text1"));
      assertNull(markOf(rebuilt, "Classic1"), "a classic assembly is never modernized");
      assertEquals(VizMark.MODERN_LIGHT, markOf(original, "Text1"), "the original is not mutated");
   }

   @Test
   void withoutAThemeTheRebuiltSheetIsUntouched() throws Exception {
      Viewsheet original = sheet(VizMark.MODERN_LIGHT);
      RuntimeViewsheet rvs = runtime(original, (Viewsheet) original.clone(), null);

      assertTrue(rvs.gotoBookmark(VSBookmark.HOME_BOOKMARK, OWNER, null));

      assertEquals(VizMark.MODERN_LIGHT, markOf(rvs.getViewsheet(), "Text1"));
      assertNull(rvs.getEmbedTheme());
   }

   @Test
   void setViewsheetStampsAReplacementSheetAndLeavesItsSourceAlone() throws Exception {
      Viewsheet original = sheet(VizMark.MODERN_DARK);
      RuntimeViewsheet rvs = runtime(original, (Viewsheet) original.clone(), VizMark.MODERN_LIGHT);
      Viewsheet replacement = (Viewsheet) original.clone();

      rvs.setViewsheet(replacement);

      assertSame(replacement, rvs.getViewsheet());
      assertEquals(VizMark.MODERN_LIGHT, markOf(replacement, "Text1"));
      assertEquals(VizMark.MODERN_DARK, markOf(original, "Text1"), "the saved original is not mutated");
      assertEquals(VizMark.MODERN_DARK, markOf(rvs.getOriginalViewsheet(), "Text1"));
   }
}
