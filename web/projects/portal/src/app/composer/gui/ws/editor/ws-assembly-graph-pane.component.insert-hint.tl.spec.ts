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
 * Bug #86265: the hint of an empty worksheet names the way to add that is on the page.
 */
import { CUSTOM_ELEMENTS_SCHEMA, NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { NgClass } from "@angular/common";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EMPTY } from "rxjs";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { DragService } from "../../../../widget/services/drag.service";
import { ModelService } from "../../../../widget/services/model.service";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { Worksheet } from "../../../data/ws/worksheet";
import { WSAssemblyGraphPaneComponent } from "./ws-assembly-graph-pane.component";

describe("WSAssemblyGraphPaneComponent empty worksheet hint (Bug #86265)", () => {
   function setup() {
      TestBed.configureTestingModule({
         imports: [WSAssemblyGraphPaneComponent],
         providers: [
            {provide: ViewsheetClientService, useValue: {commands: EMPTY, sendEvent: vi.fn()}},
            {provide: DragService, useValue: {get: vi.fn(), put: vi.fn()}},
            {provide: FixedDropdownService, useValue: {}},
            {provide: NgbModal, useValue: {}},
            {provide: ModelService, useValue: {}}
         ]
      });
      TestBed.overrideComponent(WSAssemblyGraphPaneComponent, {
         set: {imports: [NgClass], schemas: [CUSTOM_ELEMENTS_SCHEMA, NO_ERRORS_SCHEMA]}
      });
      const fixture = TestBed.createComponent(WSAssemblyGraphPaneComponent);
      const worksheet = new Worksheet();
      worksheet.tables = [];
      worksheet.variables = [];
      worksheet.groupings = [];
      fixture.componentRef.setInput("worksheet", worksheet);
      fixture.detectChanges();
      const hint = () => fixture.nativeElement.querySelectorAll(".intro li")[1] as HTMLElement;
      return {fixture, hint};
   }

   it("points at the Insert tab while it is the way to add", () => {
      const {fixture, hint} = setup();
      fixture.componentRef.setInput("addFromInsertTab", true);
      fixture.detectChanges();

      expect(hint().textContent.trim()).toBe("_#(common.useInsertTabNewQuery)");
      expect(hint().querySelector(".new-objects-icon")).toBeNull();
   });

   it("keeps the Add icon text while the toolbar has the Add button", () => {
      const {hint} = setup();

      expect(hint().textContent).toContain("_#(common.useObjectIcon)");
      expect(hint().textContent).toContain("_#(common.topToolbarNewQuery)");
      expect(hint().querySelector(".new-objects-icon")).not.toBeNull();
   });
});
