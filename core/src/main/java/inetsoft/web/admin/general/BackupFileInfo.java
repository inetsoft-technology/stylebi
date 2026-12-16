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

/**
 * A backup file in external storage, as listed by {@link DataSpaceSettingsService#listBackups}.
 *
 * @param path      the full external-storage path of the backup, e.g.
 *                  {@code "backup/data-20260101120000.zip"}.
 * @param timestamp the {@code yyyyMMddHHmmss} timestamp in the file name, as a long, or -1 if the
 *                  name has none.
 */
public record BackupFileInfo(String path, long timestamp) {
}
