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
 * The page background of the dashboard a gauge sits on, from the gauge's mark (Feature #80673,
 * PR14). The dark shell lays each face thumbnail on it (face-pane.component.scss).
 */
export type DashboardPaper = "classic" | "light" | "dark";

export function dashboardPaper(model: { vizModern: boolean; vizDark: boolean }): DashboardPaper {
   if(!model.vizModern) {
      return "classic";
   }

   return model.vizDark ? "dark" : "light";
}
