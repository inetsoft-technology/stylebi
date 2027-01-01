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
package inetsoft.web.composer.model;

import inetsoft.uql.asset.AssetEntry;

import java.util.List;

/**
 * Bug #86431: a search of the worksheet Insert tab below one of its levels.
 *
 * @param entry       the open level, <tt>null</tt> at the top.
 * @param parent      the level the open level was stepped into from.
 * @param query       the text to look for in the displayed names.
 * @param worksheetId the open worksheet, which is never a result.
 * @param tables      <tt>true</tt> to connect to the databases whose table names are not held.
 * @param shown       the keys of the hits already shown.
 */
public record WorksheetSearchRequest(AssetEntry entry, AssetEntry parent, String query,
                                     String worksheetId, boolean tables, List<String> shown)
{
}
