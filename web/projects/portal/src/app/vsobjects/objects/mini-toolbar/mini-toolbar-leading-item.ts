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

import { ActiveStateModel } from "../../interaction-states";

/**
 * A state icon the anchored (title lane) mini-toolbar draws to the left of the strip, always
 * visible: the Date Comparison and drill filter tips, which a chart or crosstab otherwise draws as
 * bare icons at its top right and which collide with the strip there.
 */
export interface MiniToolbarLeadingItem {
   id: string;
   /** The icon class, without the size class. */
   icon: string;
   tooltip: string;
   /** Text shown beside the icon, which turns the item into a chip. */
   label?: string;
   /** Draws the item in the warning colour (Date Comparison defined but not applied). */
   warning?: boolean;
   /**
    * Draws the item right of the strip, at the end of the lane nearest the card's edge, instead of
    * left of it. Only the way back from max mode is placed so.
    */
   trailing?: boolean;
   /** The action id emitted on click; the item is not clickable when absent. */
   actionId?: string;
   /**
    * Makes the item the state marker: a click opens a popover listing these states, each with a
    * clear control, and Clear all.
    */
   states?: ActiveStateModel[];
}
