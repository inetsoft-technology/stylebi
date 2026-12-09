/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
 * The box an enlarged chart takes in the Portal viewer: its size and its offset from the
 * viewer canvas origin. Computed once per enlarge and once per window resize by the chart
 * component (GuiTool.getChartMaxBox) and held on the client chart model; the chart events,
 * the tile urls and the chart position all read it and nothing measures the page again.
 */
export interface ChartMaxBox {
   width: number;
   height: number;
   left: number;
   top: number;
   // The last box (size and offset) whose offset was written to an arriving enlarged model.
   // A model of any other size (the server re-applies the old stored size on a browser
   // resize refresh) keeps this offset instead of receiving the new one.
   applied?: ChartMaxBoxShown;
}

export interface ChartMaxBoxShown {
   width: number;
   height: number;
   left: number;
   top: number;
}
