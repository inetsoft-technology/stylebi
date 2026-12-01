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
import { Injectable, signal } from "@angular/core";

/**
 * Tells the texture pickers below the aesthetic pane which patterns to show. A modern (marked)
 * chart draws the upright patterns; a classic chart keeps the classic diagonal ones, so the picker
 * must show what the chart will draw. The aesthetic pane provides one instance and sets it from
 * the chart's own mark. Without a provider, or before the mark is known, the picker is classic.
 */
@Injectable()
export class TexturePatternContext {
   /** True if the chart the pickers edit is marked modern. */
   readonly modern = signal(false);
}
