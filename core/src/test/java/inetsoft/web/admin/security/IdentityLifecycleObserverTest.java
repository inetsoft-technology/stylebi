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
package inetsoft.web.admin.security;

import inetsoft.sree.security.*;
import inetsoft.uql.util.Identity;
import inetsoft.web.admin.security.IdentityLifecycleObserver.*;
import inetsoft.web.admin.security.IdentityLifecycleSupport.Presence;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The {@link IdentityLifecycleObserver} contract and the helpers {@link IdentityService} uses to
 * call it: the no-op default, the guard around an observer that throws, the three-valued read of
 * the provider, the abort rule and the dropped users of an organization id change.
 */
@Tag("core")
class IdentityLifecycleObserverTest {
   private static final IdentityID BOB = new IdentityID("bob", "orgA");

   @Test
   void defaultObserver_isNoOp() {
      Intent intent = Intent.of(Kind.DELETE, Type.USER, BOB.convertToKey(), null);

      Handle handle = IdentityLifecycleObserver.DEFAULT.begin(intent);

      assertNotNull(handle);
      assertNull(handle.eventId());
      assertSame(intent, handle.intent());
      assertDoesNotThrow(() -> IdentityLifecycleObserver.DEFAULT.commit(handle, k -> true));
      assertDoesNotThrow(() -> IdentityLifecycleObserver.DEFAULT.abort(handle));
   }

   @Test
   void intent_batchIdDefaultsToNull() {
      assertNull(Intent.of(Kind.DELETE, Type.USER, "k", null).batchId());
      assertEquals("b1", Intent.of(Kind.DELETE, Type.USER, "k", null, "b1").batchId());
      assertNull(new Intent(Kind.DELETE, Type.USER, "k", null, null, List.of(), false, false)
                    .batchId());
   }

   @Test
   void get_withoutSpringBean_returnsDefault() {
      assertSame(IdentityLifecycleObserver.DEFAULT, IdentityLifecycleObserver.get());
   }

   @Test
   void intent_copiesDroppedUsersAndAcceptsNull() {
      List<String> dropped = new ArrayList<>(List.of("a"));
      Intent intent = new Intent(Kind.RENAME, Type.ORGANIZATION, "o1", "o2", "op", dropped,
                                 false, false);
      dropped.add("b");

      assertEquals(List.of("a"), intent.droppedUsers());
      assertEquals(List.of(), Intent.of(Kind.DELETE, Type.USER, "k", null).droppedUsers());
   }

   @Test
   void begin_observerThrows_returnsNoOpHandle() {
      IdentityLifecycleObserver observer = mock(IdentityLifecycleObserver.class);
      when(observer.begin(any())).thenThrow(new IllegalStateException("boom"));
      Intent intent = Intent.of(Kind.DELETE, Type.USER, "k", null);

      Handle handle = IdentityLifecycleSupport.begin(observer, intent);

      assertNotNull(handle);
      assertNull(handle.eventId());
      assertSame(intent, handle.intent());
   }

   @Test
   void begin_observerReturnsNull_returnsNoOpHandle() {
      IdentityLifecycleObserver observer = mock(IdentityLifecycleObserver.class);

      assertNotNull(IdentityLifecycleSupport.begin(
         observer, Intent.of(Kind.DELETE, Type.USER, "k", null)));
   }

   @Test
   void commitAndAbort_observerThrows_swallowed() {
      IdentityLifecycleObserver observer = mock(IdentityLifecycleObserver.class);
      doThrow(new IllegalStateException("boom")).when(observer).commit(any(), any());
      doThrow(new IllegalStateException("boom")).when(observer).abort(any());
      Handle handle = new NoopHandle(Intent.of(Kind.DELETE, Type.USER, "k", null));

      assertDoesNotThrow(() -> IdentityLifecycleSupport.commit(observer, handle, null));
      assertDoesNotThrow(() -> IdentityLifecycleSupport.abort(observer, handle));
      verify(observer).commit(eq(handle), any());
      verify(observer).abort(handle);
   }

   @Test
   void commit_withoutPredicate_passesOneThatAnswersNo() {
      IdentityLifecycleObserver observer = mock(IdentityLifecycleObserver.class);
      Handle handle = new NoopHandle(Intent.of(Kind.DELETE, Type.USER, "k", null));

      IdentityLifecycleSupport.commit(observer, handle, null);

      verify(observer).commit(eq(handle), argThat(p -> !p.test("anything")));
   }

   // ---- the three-valued read ----

   @Test
   void read_user_existsGoneAndUnknown() {
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      when(provider.getUser(BOB)).thenReturn(new FSUser(BOB));
      IdentityID gone = new IdentityID("gone", "orgA");
      IdentityID broken = new IdentityID("broken", "orgA");
      when(provider.getUser(broken)).thenThrow(new IllegalStateException("read failed"));

      assertEquals(Presence.EXISTS, IdentityLifecycleSupport.read(provider, BOB, Identity.USER));
      assertEquals(Presence.GONE, IdentityLifecycleSupport.read(provider, gone, Identity.USER));
      assertEquals(Presence.UNKNOWN,
                   IdentityLifecycleSupport.read(provider, broken, Identity.USER));
   }

   @Test
   void read_organization_usesTheOrganizationId() {
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      when(provider.getOrganization("orgA")).thenReturn(new FSOrganization("orgA"));
      when(provider.getOrganization("orgBad")).thenThrow(new IllegalStateException("read failed"));

      assertEquals(Presence.EXISTS, IdentityLifecycleSupport.read(
         provider, new IdentityID("orgA", "orgA"), Identity.ORGANIZATION));
      assertEquals(Presence.GONE, IdentityLifecycleSupport.read(
         provider, new IdentityID("x", "orgB"), Identity.ORGANIZATION));
      assertEquals(Presence.UNKNOWN, IdentityLifecycleSupport.read(
         provider, new IdentityID("x", "orgBad"), Identity.ORGANIZATION));
   }

   @Test
   void read_otherTypes_areUnknown() {
      assertEquals(Presence.UNKNOWN, IdentityLifecycleSupport.read(
         mock(AuthenticationProvider.class), BOB, Identity.GROUP));
   }

   // ---- the abort rule ----

   @Test
   void mayAbort_refusesTimeoutsAnywhereInTheChain() {
      assertTrue(IdentityLifecycleSupport.mayAbort(null));
      assertTrue(IdentityLifecycleSupport.mayAbort(new IOException("disk")));
      assertFalse(IdentityLifecycleSupport.mayAbort(new TimeoutException()));
      assertFalse(IdentityLifecycleSupport.mayAbort(
         new RuntimeException("wrapper", new TimeoutException())));
      assertFalse(IdentityLifecycleSupport.mayAbort(
         new RuntimeException("wrapper", new InterruptedException())));

      Exception suppressed = new RuntimeException("first");
      suppressed.addSuppressed(new TimeoutException());
      assertFalse(IdentityLifecycleSupport.mayAbort(suppressed));
   }

   @Test
   void mayAbort_cyclicCauseTerminates() {
      Exception a = new RuntimeException("a");
      Exception b = new RuntimeException("b", a);
      a.addSuppressed(b);

      assertTrue(IdentityLifecycleSupport.mayAbort(a));
   }

   // ---- the dropped users of an organization id change ----

   @Test
   void organizationRenameIntent_listsUsersOfTheOldOrgNotKeptAndNotTheRequester() {
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      IdentityID kept = new IdentityID("kept", "orgA");
      IdentityID dropped = new IdentityID("dropped", "orgA");
      IdentityID requester = new IdentityID("admin", "orgA");
      IdentityID otherOrg = new IdentityID("dropped", "orgB");
      when(provider.getUsers()).thenReturn(new IdentityID[] { kept, dropped, requester, otherOrg });

      Intent intent = IdentityLifecycleSupport.organizationRenameIntent(
         provider, "orgA", "orgA2", "op1", List.of("kept"), requester);

      assertEquals(Kind.RENAME, intent.kind());
      assertEquals(Type.ORGANIZATION, intent.type());
      assertEquals("orgA", intent.oldId());
      assertEquals("orgA2", intent.newId());
      assertEquals("op1", intent.opId());
      assertEquals(List.of(dropped.convertToKey()), intent.droppedUsers());
      assertFalse(intent.droppedUnknown());
      assertFalse(intent.droppedTruncated());
   }

   @Test
   void organizationRenameIntent_keptNameMatchesAcrossGroupsAndRoles() {
      // the kept names are one list for users, groups and roles
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      IdentityID sameAsGroup = new IdentityID("ops", "orgA");
      when(provider.getUsers()).thenReturn(new IdentityID[] { sameAsGroup });

      Intent intent = IdentityLifecycleSupport.organizationRenameIntent(
         provider, "orgA", "orgA2", "op1", List.of("ops"), null);

      assertEquals(List.of(), intent.droppedUsers());
   }

   @Test
   void organizationRenameIntent_truncatesAtTheLimit() {
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      int count = IdentityLifecycleSupport.MAX_DROPPED_USERS + 3;
      IdentityID[] users = new IdentityID[count];

      for(int i = 0; i < count; i++) {
         users[i] = new IdentityID("u" + i, "orgA");
      }

      when(provider.getUsers()).thenReturn(users);

      Intent intent = IdentityLifecycleSupport.organizationRenameIntent(
         provider, "orgA", "orgA2", "op1", List.of(), null);

      assertEquals(IdentityLifecycleSupport.MAX_DROPPED_USERS, intent.droppedUsers().size());
      assertTrue(intent.droppedTruncated());
   }

   @Test
   void organizationRenameIntent_providerFails_droppedUnknown() {
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      when(provider.getUsers()).thenThrow(new IllegalStateException("read failed"));

      Intent intent = IdentityLifecycleSupport.organizationRenameIntent(
         provider, "orgA", "orgA2", "op1", List.of(), null);

      assertTrue(intent.droppedUnknown());
      assertEquals("op1", intent.opId());
   }

   @Test
   void commitOrganizationRename_predicateAsksForTheNewOrganization() {
      AuthenticationProvider provider = mock(AuthenticationProvider.class);
      IdentityID copied = new IdentityID("copied", "orgA");
      IdentityID gone = new IdentityID("gone", "orgA");
      IdentityID unreadable = new IdentityID("unreadable", "orgA");
      when(provider.getUser(new IdentityID("copied", "orgA2"))).thenReturn(new FSUser(copied));
      when(provider.getUser(new IdentityID("unreadable", "orgA2")))
         .thenThrow(new IllegalStateException("read failed"));
      IdentityLifecycleObserver observer = mock(IdentityLifecycleObserver.class);
      Handle handle = new NoopHandle(Intent.of(Kind.RENAME, Type.ORGANIZATION, "orgA", "orgA2"));

      IdentityLifecycleSupport.commitOrganizationRename(observer, provider, handle, "orgA2");

      @SuppressWarnings("unchecked")
      org.mockito.ArgumentCaptor<Predicate<String>> captor =
         org.mockito.ArgumentCaptor.forClass(Predicate.class);
      verify(observer).commit(eq(handle), captor.capture());
      Predicate<String> exists = captor.getValue();
      assertTrue(exists.test(copied.convertToKey()), "a drop that failed was copied");
      assertFalse(exists.test(gone.convertToKey()));
      assertTrue(exists.test(unreadable.convertToKey()), "an unreadable user is not purged");
   }
}
