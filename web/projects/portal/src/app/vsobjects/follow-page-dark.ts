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
 * The page-level dark class of a page that shows a dashboard. The portal and the composer shells
 * set it from the org's dark setting. A dashboard that follows the portal shows the theme it was
 * opened with, which the server sends as the dashboard's own darkMode; any other dashboard leaves
 * the org's value in place, so showing one after a Follow dashboard (or leaving it) puts the org
 * value back.
 *
 * @param body        the page body.
 * @param modern      the org's modern visualization switch.
 * @param follow      whether the dashboard follows the portal.
 * @param darkMode    the dashboard's page theme (the effective theme of a Follow dashboard).
 * @param orgDarkMode the org's dark setting.
 */
export function applyFollowPageDark(body: HTMLElement, modern: boolean, follow: boolean,
                                    darkMode: boolean, orgDarkMode: boolean): void
{
   body.classList.toggle("viz-shell-dark", modern && (follow ? darkMode : orgDarkMode));
}
