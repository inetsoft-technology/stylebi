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
package inetsoft.web.security;

import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;

/**
 * The refusal {@link SecuredAspect} throws when a {@link Secured} check fails. It is a plain
 * {@link java.lang.SecurityException} with the same message as before, so every handler that
 * takes that type keeps working. It additionally says which permission was refused, for a caller
 * that wants to report what is missing instead of the message (which names the principal).
 *
 * <p>The detail is set only when it is unambiguous: the annotation holds a single permission,
 * the resource is the one a {@link PermissionPath} parameter named, and the action that failed
 * is known. Otherwise {@link #getResourceType()} and {@link #getAction()} are {@code null}.
 *
 * @since 14.0
 */
public class SecuredAccessDeniedException extends java.lang.SecurityException {
   public SecuredAccessDeniedException(String message) {
      this(message, null, null, null);
   }

   public SecuredAccessDeniedException(String message, ResourceType resourceType,
                                       ResourceAction action, String permissionPath)
   {
      super(message);
      this.resourceType = resourceType;
      this.action = action;
      this.permissionPath = permissionPath;
   }

   /**
    * Gets the type of the refused resource.
    *
    * @return the type, or {@code null} when the refusal carries no detail.
    */
   public ResourceType getResourceType() {
      return resourceType;
   }

   /**
    * Gets the action that was refused.
    *
    * @return the action, or {@code null} when the refusal carries no detail.
    */
   public ResourceAction getAction() {
      return action;
   }

   /**
    * Gets the value of the {@link PermissionPath} parameter as the caller sent it, before the
    * aspect mapped it to a registry resource name.
    *
    * @return the path, or {@code null} when the refusal carries no detail.
    */
   public String getPermissionPath() {
      return permissionPath;
   }

   private final transient ResourceType resourceType;
   private final transient ResourceAction action;
   private final transient String permissionPath;
}
