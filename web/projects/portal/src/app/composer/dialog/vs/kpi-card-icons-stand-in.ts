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
// Stand-in with the exports of the title dialog's rich-title-icons.ts: delete it once that file is
// here and point the icon picker's import at it.

/** The icons' stored names in the server's order. */
export const ICON_NAMES: string[] = [];

/** What the dialog calls an icon; one it doesn't know goes by its stored name. */
export function iconLabel(name: string | null | undefined): string {
   return name ?? "";
}
