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
import { Sheet } from "../../../data/sheet";

/**
 * Command sent instead of saving when the stored sheet was saved by someone else after this tab
 * opened (or last saved) it.
 */
export interface SheetModifiedCommand {
   /** HTML message that says who saved the sheet and when. */
   message: string;
   close: boolean;
   updateDepend: boolean;
}

/**
 * What the user chose in the dialog of a {@link SheetModifiedCommand}. Cancel is not emitted.
 */
export interface SheetModifiedChoice {
   sheet: Sheet;
   choice: "saveAs" | "overwrite";
   close: boolean;
   updateDepend: boolean;
}

/**
 * Asks the user how to go on with a save that would overwrite another version of the sheet.
 * Resolves to the choice, or to null if the user cancelled.
 */
export const SHEET_MODIFIED_OPTIONS = {
   "saveAs": "_#(js:Save As)",
   "overwrite": "_#(js:Overwrite)",
   "cancel": "_#(js:Cancel)"
};
