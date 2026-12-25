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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #85409 (criteria 2, 5, 6): a runtime of a Follow dashboard that is kept and given back shows
 * the appearance of its user as of now. A session restore (saveState, then the restoring
 * constructor) and the stamp of a parked runtime (stampFollow) move the live sheet and the original
 * sheet that Home is rebuilt from; an embed keeps what its host decided; nothing else about the
 * sheet changes. Expected values: the part-1 stamp of the same sheet (FollowPortal.stamp) and the
 * issue's criteria, not the code under test.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  FollowRestampTest.ThemesConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = { "EmbeddedVS1.zip" })
@Tag("core")
@Tag("integration")
class FollowRestampTest {
   /** No custom theme applied, so the real resolve reaches the organization default. */
   @org.springframework.context.annotation.Configuration
   static class ThemesConfiguration {
      @org.springframework.context.annotation.Bean
      inetsoft.sree.portal.CustomThemesManager customThemesManager() {
         return mock(inetsoft.sree.portal.CustomThemesManager.class);
      }
   }

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
   }

   // ---- criterion 2a: session restore ----

   // the user's appearance is what part 1 resolves (FollowPortal.effectiveMark); fixed here so the
   // restore rule is tested apart from the resolve rule
   private static MockedStatic<FollowPortal> userShows(VizMark mark) {
      MockedStatic<FollowPortal> portal = mockStatic(FollowPortal.class, CALLS_REAL_METHODS);
      portal.when(() -> FollowPortal.effectiveMark(any(Principal.class))).thenReturn(mark);
      return portal;
   }

   private RuntimeViewsheet restore(RuntimeViewsheet rvs) {
      ObjectMapper mapper = RuntimeSheetCache.createObjectMapper();
      return new RuntimeViewsheet(rvs.saveState(mapper), mapper);
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aRestoredFollowRuntimeShowsTheUsersAppearanceNow(boolean userIsDark) throws Exception {
      RuntimeViewsheet rvs = follow(userIsDark ? VizMark.MODERN_LIGHT : VizMark.MODERN_DARK);
      VizMark now = userIsDark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      // what part 1 does at an open for this user: the reference
      Viewsheet reference = rvs.getOriginalViewsheet();
      FollowPortal.stamp(reference, now);

      RuntimeViewsheet restored;

      try(MockedStatic<FollowPortal> portal = userShows(now)) {
         restored = restore(rvs);
      }

      assertEquals(now, restored.getViewsheet().getVSAssemblyInfo().getVizMark());
      assertEquals(now, markOf(restored.getViewsheet(), "Text1"));
      assertEquals(now, markOf(restored.getOriginalViewsheet(), "Text1"), "the Home sheet");
      assertNull(markOf(restored.getViewsheet(), "Classic"), "a classic assembly stays classic");
      // criterion 6: only the mark and what the seed derives from it move, as the open does
      assertXml(xml(reference), xml(restored.getOriginalViewsheet()));
   }

   @Test
   void aRestoreToTheAppearanceInForceChangesNothing() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_DARK);
      RuntimeViewsheet baseline;
      RuntimeViewsheet restored;

      // a restore that resolves no appearance stamps nothing: what a restore does by itself
      try(MockedStatic<FollowPortal> portal = userShows(null)) {
         baseline = restore(rvs);
      }

      try(MockedStatic<FollowPortal> portal = userShows(VizMark.MODERN_DARK)) {
         restored = restore(rvs);
      }

      assertEquals(VizMark.MODERN_DARK, markOf(restored.getViewsheet(), "Text1"));
      assertXml(xml(baseline.getViewsheet()), xml(restored.getViewsheet()), "6c live");
      assertXml(xml(baseline.getOriginalViewsheet()), xml(restored.getOriginalViewsheet()),
                "6c original");
      assertEquals(0, restored.stampFollow(VizMark.MODERN_DARK), "6c: nothing touched");
   }

   @ParameterizedTest
   @ValueSource(strings = { "dark", "light" })
   void aRestoredRuntimeOfAFixedDashboardIsNotRestamped(String setting) throws Exception {
      VizMark shown = "dark".equals(setting) ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      VizMark user = "dark".equals(setting) ? VizMark.MODERN_LIGHT : VizMark.MODERN_DARK;
      RuntimeViewsheet rvs = follow(shown);
      setTheme(rvs, null);

      RuntimeViewsheet restored;

      try(MockedStatic<FollowPortal> portal = userShows(user)) {
         restored = restore(rvs);
      }

      assertEquals(shown, markOf(restored.getViewsheet(), "Text1"),
                   "Always light and Always dark keep their look");
   }

   // review I2a: an export, schedule or mail open is a viewer runtime too, and was not stamped
   // by an open for the user's appearance; a restore must not do it either
   @Test
   void aRestoredRuntimeThatNoInteractiveOpenStampedIsNotRestamped() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      rvs.setFollowMark(null);

      RuntimeViewsheet restored;

      try(MockedStatic<FollowPortal> portal = userShows(VizMark.MODERN_DARK)) {
         restored = restore(rvs);
      }

      assertNull(restored.getFollowMark());
      assertEquals(VizMark.MODERN_LIGHT, markOf(restored.getViewsheet(), "Text1"));
      assertEquals(VizMark.MODERN_LIGHT, markOf(restored.getOriginalViewsheet(), "Text1"));
   }

   // review I2b: the real resolve (nothing mocked) of the organization default
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aRestoreResolvesTheOrganizationDefaultItself(boolean orgDark) throws Exception {
      RuntimeViewsheet rvs = follow(orgDark ? VizMark.MODERN_LIGHT : VizMark.MODERN_DARK);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, orgDark ? "true" : "false");

      RuntimeViewsheet restored = restore(rvs);

      VizMark want = orgDark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      assertEquals(want, markOf(restored.getViewsheet(), "Text1"));
      assertEquals(want, markOf(restored.getOriginalViewsheet(), "Text1"));
      assertEquals(want, restored.getFollowMark());
   }

   // review I2b: the user's organization decides, not the thread that happens to run the restore
   @Test
   void theAppearanceIsResolvedWithTheUserAsTheThreadPrincipal() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      Principal user = rvs.getUser();
      Principal other = new inetsoft.sree.security.SRPrincipal(
         new inetsoft.sree.security.IdentityID("other", "other-org"));
      Principal previous = inetsoft.util.ThreadContext.getContextPrincipal();
      inetsoft.util.ThreadContext.setContextPrincipal(other);
      List<Principal> seen = new ArrayList<>();

      try(MockedStatic<FollowPortal> portal = mockStatic(FollowPortal.class, CALLS_REAL_METHODS)) {
         portal.when(() -> FollowPortal.effectiveMark(any(Principal.class))).thenAnswer(inv -> {
            seen.add(inetsoft.util.ThreadContext.getContextPrincipal());
            return VizMark.MODERN_LIGHT;
         });
         FollowPortal.effectiveMarkOfUser(user);
      }
      finally {
         inetsoft.util.ThreadContext.setContextPrincipal(previous);
      }

      assertEquals(List.of(user), seen);
   }

   // review F2 of #85409 (#85434): the restore itself resolves the appearance as the user, in the
   // user's organization, whatever thread runs it
   @Test
   void aRestoreResolvesTheAppearanceAsTheUser() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      Principal user = rvs.getUser();
      Principal other = new inetsoft.sree.security.SRPrincipal(
         new inetsoft.sree.security.IdentityID("other", "other-org"));
      Principal previous = inetsoft.util.ThreadContext.getContextPrincipal();
      inetsoft.util.ThreadContext.setContextPrincipal(other);
      List<Principal> seen = new ArrayList<>();

      try(MockedStatic<FollowPortal> portal = mockStatic(FollowPortal.class, CALLS_REAL_METHODS)) {
         portal.when(() -> FollowPortal.effectiveMark(any(Principal.class))).thenAnswer(inv -> {
            seen.add(inetsoft.util.ThreadContext.getContextPrincipal());
            return VizMark.MODERN_LIGHT;
         });
         restore(rvs);
      }
      finally {
         inetsoft.util.ThreadContext.setContextPrincipal(previous);
      }

      assertEquals(List.of(user), seen);
   }

   // review I1: undo and redo install a checkpoint taken under the other appearance
   @Test
   void aCheckpointOfTheOtherAppearanceShowsTheCurrentOneAfterUndo() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_DARK);
      // the checkpoint a selection made while the runtime showed dark
      Viewsheet darkCheckpoint = (Viewsheet) rvs.getViewsheet().clone();

      assertTrue(rvs.stampFollow(VizMark.MODERN_LIGHT) > 0);
      assertEquals(VizMark.MODERN_LIGHT, markOf(rvs.getViewsheet(), "Text1"));

      // what restoreCheckpoint does with the checkpoint
      rvs.setViewsheet((Viewsheet) darkCheckpoint.clone());
      assertEquals(VizMark.MODERN_LIGHT, markOf(rvs.getViewsheet(), "Text1"), "undo");

      rvs.stampFollow(VizMark.MODERN_DARK);
      Viewsheet lightCheckpoint = (Viewsheet) rvs.getViewsheet().clone();
      FollowPortal.stamp(lightCheckpoint, VizMark.MODERN_LIGHT);
      rvs.setViewsheet(lightCheckpoint);
      assertEquals(VizMark.MODERN_DARK, markOf(rvs.getViewsheet(), "Text1"), "redo");
      assertNull(markOf(rvs.getViewsheet(), "Classic"), "a classic assembly stays classic");
   }

   // review I1 through RuntimeViewsheet.undo and redo, the calls UndoRedoService makes, with the
   // checkpoints a selection leaves, and on the runtime as the cache hands it back after a swap
   @ParameterizedTest
   @ValueSource(strings = { "live", "swapped" })
   void undoAndRedoShowTheCurrentAppearance(String kind) throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_DARK);
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());

      assertTrue(rvs.stampFollow(VizMark.MODERN_LIGHT) > 0);

      if("swapped".equals(kind)) {
         try(MockedStatic<FollowPortal> portal = userShows(VizMark.MODERN_LIGHT)) {
            rvs = restore(rvs);
         }
      }

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals(VizMark.MODERN_LIGHT, markOf(rvs.getViewsheet(), "Text1"), "undo");
      assertTrue(rvs.redo(new ChangedAssemblyList()));
      assertEquals(VizMark.MODERN_LIGHT, markOf(rvs.getViewsheet(), "Text1"), "redo");
      assertNull(markOf(rvs.getViewsheet(), "Classic"), "a classic assembly stays classic");
   }

   // ---- criterion 5g: the embed rule survives a restore ----

   @ParameterizedTest
   @ValueSource(strings = { "dark", "light", "" })
   void anEmbedKeepsTheHostsThemeAcrossARestore(String host) throws Exception {
      VizMark mark = VizModernizeUtil.markForTheme(host);
      // no valid attribute: a Follow dashboard embeds canonical light
      VizMark shown = mark == null ? VizMark.MODERN_LIGHT : mark;
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      rvs.setEmbed(true);
      rvs.setEmbedTheme(mark);

      if(mark != null) {
         VizModernizeUtil.applyMarkToMarked(rvs.getViewsheet(), mark);
      }

      // the viewer's own appearance is the other one: the host wins
      VizMark viewer = shown == VizMark.MODERN_DARK ? VizMark.MODERN_LIGHT : VizMark.MODERN_DARK;
      RuntimeViewsheet restored;

      try(MockedStatic<FollowPortal> portal = userShows(viewer)) {
         restored = restore(rvs);
         assertEquals(0, restored.stampFollow(viewer), "an embed is never re-stamped");
      }

      assertTrue(restored.isEmbed());
      assertEquals(mark, restored.getEmbedTheme());
      assertEquals(shown, markOf(restored.getViewsheet(), "Text1"),
                   "no re-stamp for the user: the host decides, and no valid attribute means " +
                      "the canonical light state");
      assertEquals(VizMark.MODERN_LIGHT, markOf(restored.getOriginalViewsheet(), "Text1"),
                   "the saved original is the unstamped one");
   }

   @Test
   void aRuntimeThatIsNotAnEmbedIsNotMarkedAsOne() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);

      RuntimeViewsheet restored = restore(rvs);

      assertFalse(restored.isEmbed());
      assertNull(restored.getEmbedTheme());
   }

   // ---- criterion 2c: a parked runtime given back ----

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aGivenBackRuntimeMovesBothSheetsAndHome(boolean toDark) throws Exception {
      VizMark from = toDark ? VizMark.MODERN_LIGHT : VizMark.MODERN_DARK;
      VizMark to = toDark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      RuntimeViewsheet rvs = follow(from);
      Viewsheet reference = rvs.getOriginalViewsheet();
      FollowPortal.stamp(reference, to);
      Viewsheet liveReference = (Viewsheet) rvs.getViewsheet().clone();
      FollowPortal.stamp(liveReference, to);

      assertTrue(rvs.stampFollow(to) > 0);

      assertEquals(to, markOf(rvs.getViewsheet(), "Text1"));
      assertEquals(to, markOf(rvs.getOriginalViewsheet(), "Text1"));
      assertXml(xml(reference), xml(rvs.getOriginalViewsheet()), "6: only the stamp moved");
      assertXml(xml(liveReference), xml(rvs.getViewsheet()));
      assertEquals(0, rvs.stampFollow(to), "6c: the theme in force changes nothing");
      assertEquals(0, rvs.stampFollow(null));
   }

   @Test
   void aGivenBackDesignRuntimeIsNotStamped() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      java.lang.reflect.Field viewer = RuntimeViewsheet.class.getDeclaredField("viewer");
      viewer.setAccessible(true);
      viewer.set(rvs, false);
      String before = xml(rvs.getViewsheet());

      assertEquals(0, rvs.stampFollow(VizMark.MODERN_DARK), "a Composer runtime keeps the stored state");
      assertXml(before, xml(rvs.getViewsheet()));
   }

   @Test
   void aGivenBackRuntimeOfADashboardThatIsNotFollowIsNotStamped() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      setTheme(rvs, null);
      String before = xml(rvs.getViewsheet());

      assertEquals(0, rvs.stampFollow(VizMark.MODERN_DARK));
      assertXml(before, xml(rvs.getViewsheet()));
   }

   // the service call that gives a parked runtime back: the mark the open resolved is applied
   // before the bookmark is, which is rebuilt from the sheet; an embed and an open that resolved
   // no appearance leave the runtime alone
   @ParameterizedTest
   @CsvSource({ "dark,false,dark", "light,false,light", "dark,true,light", ",false,light" })
   void theReturnedOpenStampsBeforeTheBookmarkAndNeverForAnEmbed(
      String followMark, boolean embed, String expected) throws Exception
   {
      // the runtime shows light, except for the row that expects dark
      RuntimeViewsheet rvs = follow(VizMark.MODERN_LIGHT);
      ViewsheetService service = mock(ViewsheetService.class);
      when(service.getViewsheet(eq("rid"), any())).thenReturn(rvs);
      VSBookmarkService bookmarks = mock(VSBookmarkService.class);
      List<VizMark> atBookmark = new ArrayList<>();
      doAnswer(inv -> atBookmark.add(markOf(rvs.getOriginalViewsheet(), "Text1")))
         .when(bookmarks).processBookmark(any(), any(), any(), any(), any(), any(), any(), any());
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEmbed(embed);

      new VSLifecycleControllerService(service, mock(CoreLifecycleService.class), bookmarks)
         .openReturnedViewsheet("rid", null, null, event, mock(CommandDispatcher.class),
                                followMark);

      VizMark want = "dark".equals(expected) ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      assertEquals(List.of(want), atBookmark, "the sheet the bookmark is rebuilt from");
      assertEquals(want, markOf(rvs.getViewsheet(), "Text1"));
   }

   // 3a, the snapshot: written in the canonical light state, the open runtime not touched
   @Test
   void aSnapshotOfAFollowRuntimeIsWrittenLight() throws Exception {
      RuntimeViewsheet rvs = follow(VizMark.MODERN_DARK);
      String before = xml(rvs.getViewsheet());
      java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();

      new inetsoft.report.io.viewsheet.snapshot.SnapshotVSExporter(rvs).write(out);

      StringBuilder all = new StringBuilder();

      try(java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
         new java.io.ByteArrayInputStream(out.toByteArray())))
      {
         while(zip.getNextEntry() != null) {
            all.append(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
         }
      }

      assertTrue(all.indexOf("vizMark=\"modern-light\"") >= 0, "premise: marks were written");
      assertEquals(-1, all.indexOf("vizMark=\"modern-dark\""));
      assertXml(before, xml(rvs.getViewsheet()));
      assertEquals(VizMark.MODERN_DARK, markOf(rvs.getViewsheet(), "Text1"));
   }

   // ---- helpers ----

   /**
    * The runtime of a viewer open, made a modern Follow dashboard stamped with the given mark, on
    * both the live sheet and the original sheet, as the open of part 1 leaves it.
    */
   private RuntimeViewsheet follow(VizMark stamped) throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      assertTrue(rvs.isViewer(), "premise: a viewer runtime");
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Viewsheet vs = rvs.getViewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new TextVSAssembly(vs, "Classic"));
      vs.getAssembly("Text1").getVSAssemblyInfo().initDefaultFormat();
      vs.getAssembly("Classic").getVSAssemblyInfo().initDefaultFormat();
      VizModernizeUtil.modernize(vs, VizMark.MODERN_LIGHT);
      vs.getAssembly("Classic").getVSAssemblyInfo().setVizMark(null);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      Viewsheet original = (Viewsheet) vs.clone();
      java.lang.reflect.Field field = RuntimeViewsheet.class.getDeclaredField("originalVs");
      field.setAccessible(true);
      field.set(rvs, original);
      FollowPortal.stamp(vs, stamped);
      FollowPortal.stamp(original, stamped);
      // the interactive open of part 1 records what it stamped
      rvs.setFollowMark(stamped);
      return rvs;
   }

   private static void setTheme(RuntimeViewsheet rvs, String theme) throws Exception {
      java.lang.reflect.Field field = RuntimeViewsheet.class.getDeclaredField("originalVs");
      field.setAccessible(true);
      rvs.getViewsheet().getViewsheetInfo().setVizTheme(theme);
      ((Viewsheet) field.get(rvs)).getViewsheetInfo().setVizTheme(theme);
   }

   private static VizMark markOf(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getVizMark();
   }

   /** Equal sheets; on a difference the message says what differs. */
   private static void assertXml(String expected, String actual) {
      assertXml(expected, actual, "");
   }

   private static void assertXml(String expected, String actual, String message) {
      if(!sorted(expected).equals(sorted(actual))) {
         fail(message + " only expected: " + diffs(expected, actual) + " only actual: " +
                 diffs(actual, expected));
      }
   }

   private static List<String> sorted(String xml) {
      List<String> parts = new ArrayList<>();

      for(String part : xml.split("<")) {
         // a set written in the order of its hash codes
         if(part.contains("^")) {
            boolean cdata = part.startsWith("![CDATA[") && part.endsWith("]]>");
            String[] items = (cdata ? part.substring(8, part.length() - 3) : part).split("\\^");
            java.util.Arrays.sort(items);
            part = (cdata ? "![CDATA[" : "") + String.join("^", items) + (cdata ? "]]>" : "");
         }

         parts.add(part);
      }

      java.util.Collections.sort(parts);
      return parts;
   }

   private static String diffs(String a, String b) {
      java.util.Set<String> sb = new java.util.HashSet<>(java.util.Arrays.asList(b.split("<")));
      List<String> out = new ArrayList<>();

      for(String s : a.split("<")) {
         if(!sb.contains(s)) {
            out.add("<" + (s.length() > 300 ? s.substring(0, 300) : s));
         }
      }

      return out.isEmpty() ? "(only order)" : out.toString();
   }

   private static String xml(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      vs.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent(String assetId) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(assetId);
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   @Order(1)
   RuntimeViewsheetExtension vs1Resource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent(VS1_ASSET_ID));

   private static final String VS1_ASSET_ID = "1^128^__NULL__^EmbeddedVS1^host-org";
}
