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
package inetsoft.web.admin.general;

import inetsoft.util.ConfigurationContext;

import java.util.Map;

/**
 * Chooses the folder that a backup requested through the Enterprise Manager is written to, from
 * the extra properties of the request.
 */
public interface BackupTargetResolver {
   /**
    * Gets the folder that a backup is written to.
    *
    * @param properties the extra properties of the backup request, never null or empty. A value
    *                   may be null.
    *
    * @return the folder, or null to write the backup to the default backup folder.
    */
   BackupTarget getTarget(Map<String, Object> properties);

   /**
    * The default used when no bean is available: every backup goes to the default folder.
    */
   BackupTargetResolver DEFAULT = properties -> null;

   /**
    * Gets the resolver bean, or the default resolver when no bean is available.
    */
   static BackupTargetResolver get() {
      BackupTargetResolver bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(BackupTargetResolver.class);
      return bean != null ? bean : DEFAULT;
   }
}
