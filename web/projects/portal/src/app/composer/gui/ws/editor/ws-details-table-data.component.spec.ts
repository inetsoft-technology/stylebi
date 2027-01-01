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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { UntypedFormControl } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EMPTY } from "rxjs";
import { Range } from "../../../../common/data/range";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { DomService } from "../../../../widget/dom-service/dom.service";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../../widget/services/debounce.service";
import { DragService } from "../../../../widget/services/drag.service";
import { ModelService } from "../../../../widget/services/model.service";
import { ResizeHandlerService } from "../../resize-handler.service";
import { WSDetailsTableDataComponent } from "./ws-details-table-data.component";
import { WSHeaderCell } from "./ws-header-cell.component";

// #86386 criteria 18a, 19b, 19c, G4, G6: the selected row's accent bar is drawn on the cell marked here
describe("WSDetailsTableDataComponent first column marker", () => {
   const MARKER = ".table-data__cell--first-column";
   let fixture: ComponentFixture<WSDetailsTableDataComponent>;

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [WSDetailsTableDataComponent],
         providers: [
            { provide: ViewsheetClientService, useValue: { commands: EMPTY, sendEvent: vi.fn() } },
            { provide: ResizeHandlerService, useValue: { anyResizeSubject: EMPTY } },
            { provide: DragService, useValue: { currentDraggingObservable: EMPTY } },
            ...[DomService, FixedDropdownService, NgbModal,
               ModelService, DebounceService].map(provide => ({ provide, useValue: {} })),
         ],
      });
      TestBed.overrideComponent(WSDetailsTableDataComponent, {
         remove: { imports: [WSHeaderCell] },
         add: { schemas: [NO_ERRORS_SCHEMA] },
      });

      fixture = TestBed.createComponent(WSDetailsTableDataComponent);
   });

   // the component renders only the columns in view
   const render = (firstColumn: number, lastColumn: number) => {
      const component = fixture.componentInstance;
      component.table = { colCount: 3, colInfos: [0, 1, 2].map(() => ({ width: 100, ref: {} })),
         clearFocusedAttribute: () => {} } as any;
      component.worksheet = { isFocused: false, focused: EMPTY } as any;
      component.searchMatches = [];
      component.searchIndices = [];
      component.editHeaderControl = new UntypedFormControl("");
      fixture.detectChanges();
      component.tableData = { startRow: 0, loadedRows: [["a0", "a1", "a2"], ["b0", "b1", "b2"]] } as any;
      component.rowIndexRange = new Range(0, 1);
      component.columnIndexRange = new Range(firstColumn, lastColumn);
      component.selectedRowIndex = 1;
      (component as any).cd.markForCheck();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   };

   const marked = (element: HTMLElement) =>
      Array.from(element.querySelectorAll(MARKER)).map(cell => cell.textContent.trim());

   it("marks the cell of column 0 in each row", () => {
      const element = render(0, 2);

      expect(marked(element)).toEqual(["a0", "b0"]);
      expect(element.querySelector(`.table-data__row.highlighted > ${MARKER}`).textContent.trim()).toBe("b0");
   });

   it("marks no cell while column 0 is out of view, and marks it again on return", () => {
      expect(marked(render(1, 2))).toEqual([]);
      expect(fixture.nativeElement.querySelectorAll(".table-data__cell")).toHaveLength(4);
      expect(marked(render(0, 2))).toEqual(["a0", "b0"]);
   });
});
