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
package inetsoft.uql.asset;

import inetsoft.sree.security.ResourceAction;
import inetsoft.util.log.LogLevel;
import inetsoft.util.MessageException;

/**
 * An asset repository operation refused because the principal lacks READ, WRITE or DELETE on an
 * entry. It is a {@link MessageException} with the same message the repository always gave, so
 * existing callers behave as before; the action and the entry let a caller that wants to say what
 * is missing (the external-service endpoints) do so without parsing the message.
 */
public class AssetPermissionException extends MessageException {
   public AssetPermissionException(String message, ResourceAction action, AssetEntry entry) {
      super(message, LogLevel.INFO, false);
      this.action = action;
      this.entry = entry;
   }

   /** The action that was refused. */
   public ResourceAction getAction() {
      return action;
   }

   /** The entry the action was refused on. */
   public AssetEntry getEntry() {
      return entry;
   }

   private final ResourceAction action;
   private final AssetEntry entry;
}
