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
import { LibraryAsset } from "./library-asset";

export const DATASOURCES_TAB_ID = "datasources-manager";

/**
 * The asset of the Data Sources manager workspace tab. There is at most one. It is never
 * modified (no star), never asks before closing and is not kept across a reload.
 */
export class DatasourcesAsset implements LibraryAsset {
   readonly type = "datasources";
   readonly id = DATASOURCES_TAB_ID;
   readonly newAsset = false;
   readonly isModified = false;
   isFocused = false;

   constructor(public label: string = "_#(js:Data Sources)") {
   }
}
