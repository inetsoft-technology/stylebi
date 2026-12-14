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

import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * A folder of external storage, other than the default backup folder, that a backup is written
 * to, together with the number of backups that the folder keeps.
 *
 * @param folder      the top-level folder, without a trailing separator.
 * @param retainCount supplies the number of backups to keep in the folder. It is called after each
 *                    backup written to the folder; a value below 1 keeps every backup.
 */
public record BackupTarget(String folder, IntSupplier retainCount) {
   public BackupTarget {
      Objects.requireNonNull(folder, "folder");
      Objects.requireNonNull(retainCount, "retainCount");
   }
}
