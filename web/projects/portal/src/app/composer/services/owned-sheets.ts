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

/**
 * The runtime sheets that a composer tab had open when its page went away.
 *
 * The session storage belongs to the tab and survives a reload, so the reloaded page can tell the
 * server which sheets are its own. The server then does not mistake them for sheets that are open
 * in another composer window when it decides which auto save files to offer for restore.
 */
const OWNED_SHEETS_KEY = "inetsoft.composer.ownedRuntimeIds";

export function saveOwnedSheets(runtimeIds: string[]): void {
   try {
      window.sessionStorage.setItem(OWNED_SHEETS_KEY, JSON.stringify(runtimeIds));
   }
   catch(e) {
      // storage not available, the server falls back to its heartbeat check
   }
}

export function readOwnedSheets(): string[] {
   try {
      const value = JSON.parse(window.sessionStorage.getItem(OWNED_SHEETS_KEY));
      return Array.isArray(value) ? value.filter(id => typeof id === "string") : [];
   }
   catch(e) {
      return [];
   }
}
