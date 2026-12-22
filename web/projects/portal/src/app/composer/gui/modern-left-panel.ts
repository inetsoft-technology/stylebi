/*!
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
import { GuiTool } from "../../common/util/gui-tool";

/**
 * Bug #84837: the modern look of the Composer left panel (tab bar on top, Insert tab, Components and
 * Data headings, tab semantics, new hint). Same condition as the SCSS gate and as the compact
 * Composer band (modernBand in composer-toolbar.component.ts): body.viz-shell without
 * html.custom-theme. Classic and custom-theme pages keep the old panel.
 *
 * viz-shell arrives late (when the portal model arrives), custom-theme is on the root element from
 * the first paint, so callers read this from a getter on every change detection, never once.
 */
export function isModernLeftPanel(): boolean {
   return GuiTool.isVizShell() && !document.documentElement.classList.contains("custom-theme");
}
