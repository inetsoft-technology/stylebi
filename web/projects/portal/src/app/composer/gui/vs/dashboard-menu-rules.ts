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
import { Viewsheet } from "../../data/vs/viewsheet";

/**
 * Bug #84644: the one rule source for the dashboard-level commands. The canvas right-click menu
 * (viewsheet-pane.component.ts) and the Dashboard menu of the top bar (composer-toolbar) both
 * read these, so the two can never disagree about which entries are shown.
 */
export namespace DashboardMenuRules {
   export function optionsVisible(deployed: boolean): boolean {
      return !deployed;
   }

   export function modernizeVisible(vs: Viewsheet, deployed: boolean): boolean {
      return !!vs && vs.modernizeAvailable && !deployed &&
         (vs.modernizable || !vs.newSheet);
   }

   export function revertVisible(vs: Viewsheet, deployed: boolean): boolean {
      return !!vs && vs.revertable && !deployed;
   }
}
