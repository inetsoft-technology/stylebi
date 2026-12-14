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

import { Injectable } from "@angular/core";
import { Observable, Subject } from "rxjs";

/**
 * Tells the charts that the viewer stepped through its interaction history (Undo or Redo), so each
 * clears its own selection outline: the view returns to the state before the gesture, not only the
 * data. Without it a brushed mark stays outlined after the brush is undone.
 */
@Injectable({ providedIn: "root" })
export class HistorySelectionService {
   private readonly steps = new Subject<void>();

   get historyStep(): Observable<void> {
      return this.steps.asObservable();
   }

   stepped(): void {
      this.steps.next();
   }
}
