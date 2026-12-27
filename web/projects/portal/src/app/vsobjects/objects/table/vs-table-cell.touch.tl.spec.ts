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
/**
 * The touch events a phone sends, dispatched on the cell's element. A header tap sorts the column
 * in vs-table and vs-crosstab only for the "touchstart" event the cell hands on, so the cell must
 * hand it on for a short press and for nothing else.
 */
import { TestBed } from "@angular/core/testing";
import { BehaviorSubject } from "rxjs";
import { ContextProvider } from "../../context-provider.service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { VSTableCell } from "./vs-table-cell.component";

describe("VSTableCell real touch events", () => {
   const setup = () => {
      TestBed.configureTestingModule({
         imports: [VSTableCell],
         providers: [
            {provide: FixedDropdownService, useValue: {}},
            {provide: ViewsheetClientService, useValue: {}},
            {provide: DataTipService, useValue: {isFrozen: () => false}},
            {provide: ContextProvider, useValue: {viewer: true}},
            {provide: DebounceService, useValue: {}},
            {provide: PopComponentService, useValue: {}},
            {provide: ScaleService,
             useValue: {getScale: () => new BehaviorSubject(1), getCurrentScale: () => 1}}
         ]
      });
      const fixture = TestBed.createComponent(VSTableCell);
      const comp = fixture.componentInstance;
      comp.cell = {cellLabel: "Sales", row: 0, col: 0, hyperlinks: []} as any;
      comp.table = {} as any;
      vi.spyOn(comp as any, "updateCellType").mockImplementation(() => {});
      const selected: string[] = [];
      comp.onSelectCell.subscribe((e: Event) => selected.push(e.type));
      const touch = (type: string, x: number, y: number) => {
         const event = new Event(type, {bubbles: true});
         const points = [{clientX: x, clientY: y}];
         Object.defineProperty(event, "touches", {value: type === "touchend" ? [] : points});
         Object.defineProperty(event, "changedTouches", {value: points});
         fixture.nativeElement.dispatchEvent(event);
      };

      return {selected, touch};
   };

   it("hands on the touchstart once, when a short tap ends", () => {
      const {selected, touch} = setup();

      touch("touchstart", 10, 10);
      expect(selected).toEqual([]);
      touch("touchend", 12, 11);

      expect(selected).toEqual(["touchstart"]);
   });

   it("hands on nothing when the finger moved, as to scroll the table", () => {
      const {selected, touch} = setup();

      touch("touchstart", 10, 10);
      touch("touchmove", 10, 60);
      touch("touchend", 10, 60);

      expect(selected).toEqual([]);
   });

   it("hands on nothing for a long press", () => {
      const now = vi.spyOn(Date, "now").mockReturnValue(1000);
      const {selected, touch} = setup();

      touch("touchstart", 10, 10);
      now.mockReturnValue(1800);
      touch("touchend", 10, 10);
      now.mockRestore();

      expect(selected).toEqual([]);
   });
});
