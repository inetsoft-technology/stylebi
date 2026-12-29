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
import { Point } from "../../common/data/point";

export interface DropdownOptions {
   position: Point;
   container?: Element;
   contextmenu?: boolean;
   autoClose?: boolean;
   closeOnOutsideClick?: boolean;
   closeOnWindowResize?: boolean;
   // opt-in: close while open when an ancestor of the anchor scrolls (the anchor moves away from
   // the menu); the menu's own scroll and unrelated elements are ignored
   closeOnAncestorScroll?: boolean;
   // opt-in (Bug #84351): Esc closes the dropdown and focus returns to the anchor (modern look)
   returnFocusOnEsc?: boolean;
   // opt-in: keep the pane inside the viewport (cap its height, shift it up on a user expand)
   fitViewport?: boolean;
   // the element the dropdown belongs to (the trigger); focus returns to it on a scroll close
   anchor?: Element;
   zIndex?: number;
   // opt-in (Bug #84086): when the pane does not fit below its position but fits above the anchor,
   // open it above, flipAnchorTop - flipGap - height from the top; else today's viewport clamp
   flip?: boolean;
   flipAnchorTop?: number;
   flipGap?: number;
   // opt-in: while open, the pane moves with this element when the layout moves it
   followAnchor?: Element;
   // opt-in (Bug #85747): put the pane's right edge at this x once its width is known
   alignRightEdge?: number;
}
