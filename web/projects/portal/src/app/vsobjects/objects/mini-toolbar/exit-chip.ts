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
import { GuiTool } from "../../../common/util/gui-tool";

/** The label of the way back from an enlarged component to its dashboard. */
export const EXIT_MAX_MODE_LABEL = "_#(js:Back to dashboard)";

// the labelled chip on a rich lane (mini-toolbar.component.scss): 8 px body padding each side,
// an 18 px icon, a 4 px gap, and the backdrop's 1 px border each side
export const EXIT_CHIP_CHROME = 8 + 18 + 4 + 8 + 2;
// between the end of the title's top row and the chip
export const EXIT_CHIP_GAP = 8;
// the chip text's size
const EXIT_CHIP_FONT_SIZE = "12px";

/**
 * The width an enlarged chart's rich title keeps clear at the right end of its top row, where
 * the strip draws the labelled way back at rest: the chip as drawn, in the user's language and
 * the font it inherits, and a gap before it.
 *
 * @param fontFamily the font family the chip text inherits.
 */
export function exitChipLead(fontFamily: string): number {
   const text = GuiTool.measureText(EXIT_MAX_MODE_LABEL, EXIT_CHIP_FONT_SIZE + " " + fontFamily);
   return EXIT_CHIP_CHROME + text + EXIT_CHIP_GAP;
}
