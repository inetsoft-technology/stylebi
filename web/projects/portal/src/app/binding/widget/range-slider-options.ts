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
import { GuiTool } from "../../common/util/gui-tool";

export class RangeSliderOptions {
   // the modern track is 264px, so its end caps fit the 288px pop-up row; main's is 270px
   width: number = GuiTool.isVizShell() ? 264 : 270;
   min: number = 1;
   max: number = 30;
   selectStart: number = 1;
   selectEnd: number = 30;
}
