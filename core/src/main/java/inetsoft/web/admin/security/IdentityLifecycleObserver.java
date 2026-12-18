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

import inetsoft.util.ConfigurationContext;

import java.util.List;
import java.util.function.Predicate;

/**
 * A single-slot extension point that is told about the identity operations of
 * {@link IdentityService} that remove or rename a user or an organization.
 * <p>
 * An operation is announced by {@link #begin(Intent)} before its first write. It is then settled
 * by exactly one of {@link #commit(Handle, Predicate)} (the operation took effect, even if a
 * later cleanup step failed) or {@link #abort(Handle)} (it did not take effect). A call site that
 * cannot tell leaves the handle unsettled. Implementations must never throw and must never
 * return {@code null}; the callers also guard against both.
 */
public interface IdentityLifecycleObserver {
   /**
    * The observer used when no bean is available. It does nothing.
    */
   IdentityLifecycleObserver DEFAULT = new IdentityLifecycleObserver() {
      @Override
      public Handle begin(Intent intent) {
         return new NoopHandle(intent);
      }

      @Override
      public void commit(Handle handle, Predicate<String> existsUnderNewId) {
      }

      @Override
      public void abort(Handle handle) {
      }
   };

   /**
    * Gets the observer bean, or {@link #DEFAULT} when no bean is available.
    */
   static IdentityLifecycleObserver get() {
      IdentityLifecycleObserver bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(IdentityLifecycleObserver.class);
      return bean != null ? bean : DEFAULT;
   }

   /**
    * Announces an operation before its first write.
    *
    * @return a handle for the operation, never {@code null}.
    */
   Handle begin(Intent intent);

   /**
    * Settles an operation that took effect.
    *
    * @param handle           the handle returned by {@link #begin(Intent)}.
    * @param existsUnderNewId tells whether a user, given by its identity key under the old
    *                         organization, exists under the new organization id. Used to reduce
    *                         {@link Intent#droppedUsers()} of an organization id change to the
    *                         users that are really gone. Never used for other operations.
    */
   void commit(Handle handle, Predicate<String> existsUnderNewId);

   /**
    * Settles an operation that did not take effect. An organization id change is never aborted.
    */
   void abort(Handle handle);

   /**
    * The kind of the operation.
    */
   enum Kind {
      DELETE, RENAME
   }

   /**
    * The type of the identity the operation is done on.
    */
   enum Type {
      USER, ORGANIZATION
   }

   /**
    * What an operation is going to do.
    *
    * @param kind             the kind of the operation.
    * @param type             the type of the identity.
    * @param oldId            the identity key of the identity before the operation (for an
    *                         organization, its id).
    * @param newId            the identity key of the identity after a rename, {@code null} for a
    *                         delete.
    * @param opId             the id of the journaled operation for an organization id change,
    *                         {@code null} otherwise.
    * @param droppedUsers     for an organization id change, the identity keys, under the old
    *                         organization, of the users that the change removes instead of
    *                         carrying over. Empty otherwise.
    * @param droppedUnknown   {@code true} if the users dropped by the organization id change
    *                         could not be determined, which is the case when a run is resumed:
    *                         an observer that already holds the record of the operation keeps it.
    * @param droppedTruncated {@code true} if the list of dropped users was cut short.
    */
   record Intent(Kind kind, Type type, String oldId, String newId, String opId,
                 List<String> droppedUsers, boolean droppedUnknown, boolean droppedTruncated)
   {
      public Intent {
         droppedUsers = droppedUsers == null ? List.of() : List.copyOf(droppedUsers);
      }

      /**
       * Creates the intent of an operation that has no dropped users.
       */
      public static Intent of(Kind kind, Type type, String oldId, String newId) {
         return new Intent(kind, type, oldId, newId, null, List.of(), false, false);
      }
   }

   /**
    * Identifies a begun operation.
    */
   interface Handle {
      /**
       * Gets the id of the event of the operation, {@code null} for a handle that records nothing.
       */
      String eventId();

      /**
       * Gets the intent of the operation, so that a late commit can rebuild what it records.
       */
      Intent intent();
   }

   /**
    * A handle that records nothing.
    */
   record NoopHandle(Intent intent) implements Handle {
      @Override
      public String eventId() {
         return null;
      }
   }
}
