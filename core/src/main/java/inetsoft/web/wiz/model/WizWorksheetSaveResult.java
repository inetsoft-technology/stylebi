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

package inetsoft.web.wiz.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The outcome of saving a worksheet copy under a chosen name.
 *
 * @param identifier    the new worksheet's asset identifier.
 * @param path          its repository path ({@code folderPath/label}).
 * @param label         the name it was saved under (its alias).
 * @param folderPath    the folder it was saved into, "" for the root.
 * @param folderCreated true when at least one folder of {@code folderPath} had to be created.
 * @param renamedFrom   the requested name, set only when it was taken and a suffixed name was
 *                      used instead.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WizWorksheetSaveResult(String identifier, String path, String label,
                                     String folderPath, boolean folderCreated,
                                     String renamedFrom)
{
}
