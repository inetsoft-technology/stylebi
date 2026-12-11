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

package inetsoft.web.wiz.request;

/**
 * Saves a copy of a worksheet under a caller-chosen name and folder (POST /api/wiz/ws/save).
 *
 * @param worksheetIdentifier the source worksheet's asset identifier.
 * @param name                the new worksheet's name; it becomes both the last path segment and
 *                            the alias.
 * @param folderPath          the target folder in the global worksheet tree, "/"-separated;
 *                            empty or "/" is the root. Missing folders are created.
 */
public record WizWorksheetSaveRequest(String worksheetIdentifier, String name, String folderPath) {
}
