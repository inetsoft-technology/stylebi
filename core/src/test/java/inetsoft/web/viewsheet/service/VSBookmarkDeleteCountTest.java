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
package inetsoft.web.viewsheet.service;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.util.InvalidUserException;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.event.ImmutableVSDeletedMatchedBookmarksEvent;
import inetsoft.web.viewsheet.model.BookmarkDeleteCount;
import inetsoft.web.viewsheet.model.RemoveAnnotationsCondition;
import inetsoft.web.viewsheet.model.RemoveAnnotationsCondition.AnnotationFilterOption;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #84351, criteria H1 to H3: the Delete Bookmarks count endpoint. The expected values come
 * from the criteria: only the caller's own bookmarks, never (Home) or the initial state, strictly
 * before the filter time (created time for "older than", last accessed time for "not accessed
 * since"), the filter time is the date as midnight in the server time zone (the same parse the
 * delete uses), a bookmark used by a scheduled task is kept and counted apart, a null or
 * unparsable date counts 0 and 0, a principal without access is refused and a null principal is
 * refused without a NullPointerException. The count equals what the delete event removes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSBookmarkDeleteCountTest {
   private static final String ORG = "host";
   private static final IdentityID ADMIN = new IdentityID("admin", ORG);
   private static final IdentityID MARIA = new IdentityID("maria", ORG);
   private static final String DATE = "2026-03-10";
   private static final String VS_ID = "1^128^__NULL__^Census";

   private final ScheduleManager scheduleManager = mock(ScheduleManager.class);
   private final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
   private VSObjectService objectService;
   private VSBookmarkService service;
   private SRPrincipal admin;
   private TimeZone savedZone;
   private Principal savedPrincipal;
   private long midnight;

   @BeforeEach
   void setUp() throws Exception {
      savedZone = TimeZone.getDefault();
      savedPrincipal = inetsoft.util.ThreadContext.getContextPrincipal();
      // the zone the endpoint parses in is the JVM default zone (the parse caches the zone it saw
      // when the formatter class loaded), so the boundary is measured with the very same parse
      TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"));
      midnight = Tool.parseDate(DATE).getTime();

      objectService = mock(VSObjectService.class);
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.isSecurityEnabled()).thenReturn(true);
      when(objectService.getRuntimeViewsheet(anyString(), any())).thenReturn(rvs);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.toIdentifier()).thenReturn(VS_ID);
      when(rvs.getEntry()).thenReturn(entry);
      when(scheduleManager.getScheduleTasks()).thenReturn(new Vector<>());
      service = new VSBookmarkService(
         objectService, null, security, scheduleManager, null, null);
      admin = new SRPrincipal(ADMIN);
   }

   @AfterEach
   void tearDown() {
      TimeZone.setDefault(savedZone);
      inetsoft.util.ThreadContext.setContextPrincipal(savedPrincipal);
   }

   private static VSBookmarkInfo bookmark(String name, IdentityID owner, long created,
                                          long accessed)
   {
      return new VSBookmarkInfo(name, VSBookmarkInfo.PRIVATE, owner, false, created, accessed,
                                created);
   }

   private static RemoveAnnotationsCondition condition(AnnotationFilterOption option,
                                                       String time)
   {
      RemoveAnnotationsCondition condition = new RemoveAnnotationsCondition();
      condition.setFilterOption(option);
      condition.setFilterTime(time);
      return condition;
   }

   private BookmarkDeleteCount count(AnnotationFilterOption option, String time)
      throws Exception
   {
      return service.countMatchedBookmarks("rid", condition(option, time), admin);
   }

   private void bookmarks(VSBookmarkInfo... infos) {
      when(rvs.getBookmarks(ADMIN)).thenReturn(Arrays.asList(infos));
   }

   // H1b: own versus other users' bookmarks
   @Test
   void h1bOnlyTheCallersOwnBookmarksAreCounted() throws Exception {
      bookmarks(bookmark("mine", ADMIN, 1L, 1L), bookmark("theirs", MARIA, 1L, 1L));
      BookmarkDeleteCount result = count(AnnotationFilterOption.OLDER_THAN, DATE);
      assertEquals(1, result.getCount());
      assertEquals(0, result.getSkippedInSchedule());
   }

   // H1c: (Home) and the initial state never count
   @Test
   void h1cHomeAndInitialStateAreExcluded() throws Exception {
      bookmarks(bookmark(VSBookmark.HOME_BOOKMARK, ADMIN, 1L, 1L),
                bookmark(VSBookmark.INITIAL_STATE, ADMIN, 1L, 1L),
                bookmark("mine", ADMIN, 1L, 1L));
      assertEquals(1, count(AnnotationFilterOption.OLDER_THAN, DATE).getCount());
      assertEquals(1, count(AnnotationFilterOption.NOT_ACCESSED, DATE).getCount());
   }

   // H1d: strictly before the filter time: at the time not counted, one millisecond before counted
   @Test
   void h1dOlderThanIsStrictlyBeforeMidnightOfTheDate() throws Exception {
      bookmarks(bookmark("at", ADMIN, midnight, midnight + 5),
                bookmark("before", ADMIN, midnight - 1, midnight + 5));
      assertEquals(1, count(AnnotationFilterOption.OLDER_THAN, DATE).getCount());
   }

   @Test
   void h1dNotAccessedSinceIsStrictlyBeforeMidnightOfTheDate() throws Exception {
      bookmarks(bookmark("at", ADMIN, midnight - 10, midnight),
                bookmark("before", ADMIN, midnight - 10, midnight - 1));
      assertEquals(1, count(AnnotationFilterOption.NOT_ACCESSED, DATE).getCount());
   }

   // H1g: the boundary is the midnight from Tool.parseDate, the same parse the endpoint uses. This
   // does not prove the zone matters: CoreTool caches the zone at class load, so setDefault does not
   // move the parse; it checks the strict boundary rows against the parse of the date.
   @Test
   void h1gBoundaryFollowsTheServerParseOfTheDate() throws Exception {
      TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
      long other = Tool.parseDate(DATE).getTime();
      bookmarks(bookmark("before", ADMIN, other - 1, 0L), bookmark("at", ADMIN, other, 0L));
      assertEquals(1, count(AnnotationFilterOption.OLDER_THAN, DATE).getCount());
   }

   // H1e: a bookmark used by a scheduled task is kept and counted apart
   @Test
   void h1eScheduledBookmarkIsSkippedNotCounted() throws Exception {
      ViewsheetAction action = mock(ViewsheetAction.class);
      when(action.getBookmarks()).thenReturn(new String[] { "scheduled" });
      when(action.getBookmarkUsers()).thenReturn(new IdentityID[] { ADMIN });
      when(action.getViewsheetName()).thenReturn(VS_ID);
      ScheduleTask task = mock(ScheduleTask.class);
      when(task.getActionCount()).thenReturn(1);
      when(task.getAction(0)).thenReturn(action);
      when(scheduleManager.getScheduleTasks()).thenReturn(new Vector<>(List.of(task)));
      bookmarks(bookmark("scheduled", ADMIN, 1L, 1L), bookmark("free", ADMIN, 1L, 1L));

      BookmarkDeleteCount result = count(AnnotationFilterOption.OLDER_THAN, DATE);
      assertEquals(1, result.getCount());
      assertEquals(1, result.getSkippedInSchedule());
   }

   // H1f: unparsable and null dates count nothing
   @Test
   void h1fUnparsableAndNullDatesCountZero() throws Exception {
      bookmarks(bookmark("mine", ADMIN, 1L, 1L));

      for(String time : new String[] { "abc", "", "xx-yy-zz", null }) {
         BookmarkDeleteCount result = count(AnnotationFilterOption.OLDER_THAN, time);
         assertEquals(0, result.getCount(), String.valueOf(time));
         assertEquals(0, result.getSkippedInSchedule(), String.valueOf(time));
      }
   }

   // H2: the count equals what the delete event removes for the same input
   @Test
   void h2CountEqualsWhatTheDeleteEventRemoves() throws Exception {
      for(AnnotationFilterOption option : AnnotationFilterOption.values()) {
         clearInvocations(rvs);
         bookmarks(bookmark("a", ADMIN, midnight - 1, midnight - 1),
                   bookmark("b", ADMIN, midnight - 99, midnight - 99),
                   bookmark("c", ADMIN, midnight, midnight),
                   bookmark("d", MARIA, 1L, 1L),
                   bookmark(VSBookmark.HOME_BOOKMARK, ADMIN, 1L, 1L));
         BookmarkDeleteCount result = count(option, DATE);
         assertEquals(2, result.getCount());

         CommandDispatcher dispatcher = mock(CommandDispatcher.class);
         service.deleteMatchedBookmarks(
            "rid", ImmutableVSDeletedMatchedBookmarksEvent.builder()
               .condition(condition(option, DATE)).confirmed(false).build(),
            admin, dispatcher, null);
         ArgumentCaptor<List<String>> removed = ArgumentCaptor.forClass(List.class);
         verify(rvs).removeBookmarks(removed.capture(), eq(ADMIN));
         assertEquals(result.getCount(), removed.getValue().size());
      }
   }

   // H3a: a principal without access to the runtime id is refused
   @Test
   void h3aPrincipalWithoutAccessIsRefused() throws Exception {
      when(objectService.getRuntimeViewsheet(anyString(), any()))
         .thenThrow(new InvalidUserException("no access", admin));
      assertThrows(InvalidUserException.class,
                   () -> count(AnnotationFilterOption.OLDER_THAN, DATE));
   }

   // H3b: a null principal is refused, not a NullPointerException
   @Test
   void h3bNullPrincipalIsRefusedWithoutNullPointer() {
      assertThrows(InvalidUserException.class, () -> service.countMatchedBookmarks(
         "rid", condition(AnnotationFilterOption.OLDER_THAN, DATE), null));
   }

   // H3c: counting changes no stored data
   @Test
   void h3cCountingChangesNothing() throws Exception {
      VSBookmarkInfo info = bookmark("mine", ADMIN, 1L, 777L);
      bookmarks(info);
      count(AnnotationFilterOption.NOT_ACCESSED, DATE);
      assertEquals(777L, info.getLastAccessed());
      verify(rvs, never()).removeBookmarks(anyList(), any(IdentityID.class));
      verify(rvs, never()).removeBookmark(anyString(), any(IdentityID.class));
   }
}
