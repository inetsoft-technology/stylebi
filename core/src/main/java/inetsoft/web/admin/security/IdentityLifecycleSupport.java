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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

/**
 * The calls of {@link IdentityService} into the {@link IdentityLifecycleObserver}: guarded so
 * that no observer can break an operation, and the decisions that settle an operation from the
 * state the provider is left in.
 */
final class IdentityLifecycleSupport {
   private IdentityLifecycleSupport() {
   }

   /**
    * The result of reading an identity from a provider after an operation.
    */
   enum Presence {
      EXISTS, GONE, UNKNOWN
   }

   /**
    * A delete that was announced, with the members an organization had before it.
    */
   record PendingDelete(IdentityLifecycleObserver.Handle handle, IdentityID id, int type,
                        List<IdentityID> members, List<IdentityID> groups,
                        List<IdentityID> roles)
   {
   }

   /**
    * A user rename that was announced.
    *
    * @param newExisted {@code true} if the new id was already taken, which makes the state after
    *                   the operation say nothing about it.
    */
   record PendingRename(IdentityLifecycleObserver.Handle handle, boolean newExisted) {
   }

   /**
    * Reads a user or an organization from the provider. Unlike a null check on the provider, a
    * failed read is {@link Presence#UNKNOWN}, not an answer either way. An organization is read
    * by the organization id of the identity id.
    */
   static Presence read(AuthenticationProvider provider, IdentityID id, int type) {
      try {
         if(type == Identity.USER) {
            return provider.getUser(id) != null ? Presence.EXISTS : Presence.GONE;
         }

         if(type == Identity.ORGANIZATION) {
            return provider.getOrganization(id.orgID) != null ? Presence.EXISTS : Presence.GONE;
         }

         return Presence.UNKNOWN;
      }
      catch(Exception e) {
         LOG.debug("Failed to read the identity {}", id, e);
         return Presence.UNKNOWN;
      }
   }

   /**
    * Checks that the failure is not a timeout, after which the write may still land.
    */
   static boolean mayAbort(Throwable failure) {
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
      return mayAbort(failure, seen);
   }

   private static boolean mayAbort(Throwable failure, Set<Throwable> seen) {
      for(Throwable t = failure; t != null && seen.add(t); t = t.getCause()) {
         if(t instanceof TimeoutException || t instanceof InterruptedException) {
            return false;
         }

         for(Throwable suppressed : t.getSuppressed()) {
            if(!mayAbort(suppressed, seen)) {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Checks that nobody listens, in which case nothing is read and nothing is computed.
    */
   static boolean isNoop(IdentityLifecycleObserver observer) {
      return observer == null || observer == IdentityLifecycleObserver.DEFAULT;
   }

   /**
    * Gets an id for the operations of one request, {@code null} when nobody listens.
    */
   static String newBatchId(IdentityLifecycleObserver observer) {
      return isNoop(observer) ? null : UUID.randomUUID().toString();
   }

   static IdentityLifecycleObserver.Handle begin(IdentityLifecycleObserver observer,
                                                 IdentityLifecycleObserver.Intent intent)
   {
      try {
         IdentityLifecycleObserver.Handle handle = observer.begin(intent);
         return handle != null ? handle : new IdentityLifecycleObserver.NoopHandle(intent);
      }
      catch(Throwable e) {
         LOG.warn("The identity lifecycle observer failed to begin {}", intent, e);
         return new IdentityLifecycleObserver.NoopHandle(intent);
      }
   }

   static void commit(IdentityLifecycleObserver observer, IdentityLifecycleObserver.Handle handle,
                      Predicate<String> existsUnderNewId)
   {
      if(handle == null) {
         return;
      }

      try {
         observer.commit(handle, existsUnderNewId != null ? existsUnderNewId : key -> false);
      }
      catch(Throwable e) {
         LOG.warn("The identity lifecycle observer failed to commit {}", handle.intent(), e);
      }
   }

   static void abort(IdentityLifecycleObserver observer, IdentityLifecycleObserver.Handle handle) {
      if(handle == null) {
         return;
      }

      try {
         observer.abort(handle);
      }
      catch(Throwable e) {
         LOG.warn("The identity lifecycle observer failed to abort {}", handle.intent(), e);
      }
   }

   /**
    * Announces the delete of a user or an organization, unless it does not exist. The identity is
    * read once, before the announcement.
    *
    * @return the announced delete, {@code null} if nothing was announced.
    */
   static PendingDelete beginDelete(IdentityLifecycleObserver observer,
                                    EditableAuthenticationProvider provider, IdentityID id,
                                    int type, String batchId)
   {
      try {
         if(isNoop(observer) || id == null || type != Identity.USER && type != Identity.ORGANIZATION) {
            return null;
         }

         if(read(provider, id, type) == Presence.GONE) {
            return null;
         }

         List<IdentityID> members = List.of();
         List<IdentityID> groups = List.of();
         List<IdentityID> roles = List.of();

         if(type == Identity.ORGANIZATION) {
            members = inOrg(provider.getUsers(), id.orgID);
            groups = inOrg(provider.getGroups(), id.orgID);
            roles = inOrg(provider.getRoles(), id.orgID);
         }

         IdentityLifecycleObserver.Intent intent = IdentityLifecycleObserver.Intent.of(
            IdentityLifecycleObserver.Kind.DELETE, toType(type), key(id, type), null, batchId);
         return new PendingDelete(begin(observer, intent), id, type, members, groups, roles);
      }
      catch(Throwable e) {
         LOG.warn("Failed to announce the delete of {}", id, e);
         return null;
      }
   }

   /**
    * Settles an announced delete from the state of the provider.
    *
    * @param removed {@code true} if the provider reported the removal, which settles it without
    *                a read.
    * @param failure the exception the operation ended with, {@code null} if none.
    */
   static void settleDelete(IdentityLifecycleObserver observer,
                            EditableAuthenticationProvider provider, PendingDelete pending,
                            boolean removed, Throwable failure)
   {
      if(pending == null) {
         return;
      }

      try {
         if(removed) {
            commit(observer, pending.handle(), null);
            return;
         }

         Presence presence = read(provider, pending.id(), pending.type());

         if(presence == Presence.GONE) {
            commit(observer, pending.handle(), null);
         }
         else if(presence == Presence.EXISTS && mayAbort(failure) &&
            !someMemberGone(provider, pending))
         {
            abort(observer, pending.handle());
         }
      }
      catch(Throwable e) {
         LOG.warn("Failed to settle the delete of {}", pending.id(), e);
      }
   }

   private static List<IdentityID> inOrg(IdentityID[] ids, String orgId) {
      return Arrays.stream(ids).filter(u -> Objects.equals(orgId, u.orgID)).toList();
   }

   /**
    * Checks whether a member (user, group or role) of an organization that still exists is gone,
    * or cannot be told to exist, which is a partial delete (or may be one): it is settled by the
    * recovery sweep.
    */
   private static boolean someMemberGone(AuthenticationProvider provider, PendingDelete pending) {
      try {
         for(IdentityID member : pending.members()) {
            if(read(provider, member, Identity.USER) != Presence.EXISTS) {
               return true;
            }
         }

         for(IdentityID group : pending.groups()) {
            if(provider.getGroup(group) == null) {
               return true;
            }
         }

         for(IdentityID role : pending.roles()) {
            if(provider.getRole(role) == null) {
               return true;
            }
         }

         return false;
      }
      catch(Exception e) {
         return true;
      }
   }

   /**
    * Announces the rename of a user.
    */
   static PendingRename beginUserRename(IdentityLifecycleObserver observer,
                                        AuthenticationProvider provider, IdentityID oldId,
                                        IdentityID newId)
   {
      if(isNoop(observer)) {
         return null;
      }

      try {
         boolean newExisted = read(provider, newId, Identity.USER) != Presence.GONE;
         return new PendingRename(begin(observer, IdentityLifecycleObserver.Intent.of(
            IdentityLifecycleObserver.Kind.RENAME, IdentityLifecycleObserver.Type.USER,
            oldId.convertToKey(), newId.convertToKey())), newExisted);
      }
      catch(Throwable e) {
         LOG.warn("Failed to announce the rename of {}", oldId, e);
         return null;
      }
   }

   /**
    * Settles an announced user rename: the new id exists, it took effect; only the old id exists,
    * it did not.
    */
   static void settleUserRename(IdentityLifecycleObserver observer, AuthenticationProvider provider,
                                PendingRename pending, IdentityID oldId, IdentityID newId,
                                Throwable failure)
   {
      if(pending == null) {
         return;
      }

      IdentityLifecycleObserver.Handle handle = pending.handle();

      try {
         // the new id was taken before: the provider shows nothing about this rename
         if(pending.newExisted()) {
            return;
         }

         Presence now = read(provider, newId, Identity.USER);

         if(now == Presence.EXISTS) {
            commit(observer, handle, null);
         }
         else if(now == Presence.GONE && mayAbort(failure) &&
            read(provider, oldId, Identity.USER) == Presence.EXISTS)
         {
            abort(observer, handle);
         }
      }
      catch(Throwable e) {
         LOG.warn("Failed to settle the rename of {}", oldId, e);
      }
   }

   /**
    * Lists the users of an organization that an id change drops instead of carrying over: the
    * users of the old organization whose name is not among the kept member names, except the
    * requester.
    *
    * @return the intent of the id change.
    */
   static IdentityLifecycleObserver.Handle beginOrganizationRename(
      IdentityLifecycleObserver observer, AuthenticationProvider provider, String fromId,
      String toId, String opId, List<String> keptNames, IdentityID requester)
   {
      if(isNoop(observer)) {
         return null;
      }

      return begin(observer, organizationRenameIntent(
         provider, fromId, toId, opId, keptNames, requester));
   }

   /**
    * Announces a resumed id change, whose dropped users are not known.
    */
   static IdentityLifecycleObserver.Handle beginResumedRename(
      IdentityLifecycleObserver observer, String fromId, String toId, String opId)
   {
      return isNoop(observer) ? null :
         begin(observer, resumedOrganizationRenameIntent(fromId, toId, opId));
   }

   static IdentityLifecycleObserver.Intent organizationRenameIntent(
      AuthenticationProvider provider, String fromId, String toId, String opId,
      List<String> keptNames, IdentityID requester)
   {
      try {
         Set<String> kept = new HashSet<>(keptNames);
         List<String> dropped = new ArrayList<>();
         boolean truncated = false;

         for(IdentityID user : provider.getUsers()) {
            if(!Objects.equals(fromId, user.orgID) || kept.contains(user.getName()) ||
               user.equals(requester))
            {
               continue;
            }

            if(dropped.size() >= MAX_DROPPED_USERS) {
               truncated = true;
               break;
            }

            dropped.add(user.convertToKey());
         }

         return new IdentityLifecycleObserver.Intent(
            IdentityLifecycleObserver.Kind.RENAME, IdentityLifecycleObserver.Type.ORGANIZATION,
            fromId, toId, opId, dropped, false, truncated);
      }
      catch(Throwable e) {
         LOG.warn("Failed to list the users that the id change of {} drops", fromId, e);
         return resumedOrganizationRenameIntent(fromId, toId, opId);
      }
   }

   /**
    * The intent of an id change whose dropped users are not known, as for a resumed run: an
    * observer that holds the record of the run keeps it.
    */
   static IdentityLifecycleObserver.Intent resumedOrganizationRenameIntent(String fromId,
                                                                           String toId,
                                                                           String opId)
   {
      return new IdentityLifecycleObserver.Intent(
         IdentityLifecycleObserver.Kind.RENAME, IdentityLifecycleObserver.Type.ORGANIZATION,
         fromId, toId, opId, List.of(), true, false);
   }

   /**
    * Settles a finished organization id change. A failed id change is never settled: it is rolled
    * forward later.
    *
    * @param provider the provider that holds the users.
    * @param toId     the new organization id.
    */
   static void commitOrganizationRename(IdentityLifecycleObserver observer,
                                        AuthenticationProvider provider,
                                        IdentityLifecycleObserver.Handle handle, String toId)
   {
      commit(observer, handle, key -> {
         try {
            IdentityID dropped = IdentityID.getIdentityIDFromKey(key);
            return provider.getUser(new IdentityID(dropped.name, toId)) != null;
         }
         catch(Exception e) {
            // a user that cannot be read is kept: a purge of a live user cannot be taken back
            LOG.debug("Failed to read the dropped user {} under {}", key, toId, e);
            return true;
         }
      });
   }

   static IdentityLifecycleObserver.Type toType(int type) {
      return type == Identity.USER ? IdentityLifecycleObserver.Type.USER :
         IdentityLifecycleObserver.Type.ORGANIZATION;
   }

   static String key(IdentityID id, int type) {
      return type == Identity.ORGANIZATION ? id.orgID : id.convertToKey();
   }

   /**
    * The most users an organization id change lists as dropped.
    */
   static final int MAX_DROPPED_USERS = 5000;
   private static final Logger LOG = LoggerFactory.getLogger(IdentityLifecycleSupport.class);
}
