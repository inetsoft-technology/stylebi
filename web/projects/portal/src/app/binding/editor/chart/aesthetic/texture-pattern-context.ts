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
 * the chart's own mark. Without a provider the picker is classic.
 *
 * The chart look has three states: pending (the mark is being read: no answer yet, or a re-read
 * after the chart changed), modern and classic. A reader that only tests modern() sees pending
 * as classic; the Linear picker shows a neutral placeholder while pending (Bug #83518).
 */
@Injectable()
export class TexturePatternContext {
   /** True if the chart the pickers edit is marked modern. False while pending. */
   readonly modern = signal(false);
   /** True while the chart's mark is not known. */
   readonly pending = signal(true);

   /**
    * Set the chart look: null for pending, otherwise modern or classic. While pending, modern()
    * keeps its last known value, so the Static and Categorical pickers do not flash the classic
    * tiles during a re-read; only the Linear picker reads pending().
    */
   set(modern: boolean | null): void {
      this.pending.set(modern == null);

      if(modern != null) {
         this.modern.set(modern === true);
      }
   }
}
