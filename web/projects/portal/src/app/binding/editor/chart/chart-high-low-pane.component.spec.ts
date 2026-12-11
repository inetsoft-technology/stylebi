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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { DataRefType } from "../../../common/data/data-ref-type";
import { DndService } from "../../../common/dnd/dnd.service";
import { GraphTypes } from "../../../common/graph-types";
import { TestUtils } from "../../../common/test/test-utils";
import { ChartBindingModel } from "../../data/chart/chart-binding-model";
import { BindingService } from "../../services/binding.service";
import { ChartEditorService } from "../../services/chart/chart-editor.service";
import { VSChartEditorService } from "../../services/chart/vs-chart-editor.service";
import { ChartHighLowPane } from "./chart-high-low-pane.component";

// the browser's normalized form of a border declaration
function normalized(border: string): string {
   const probe = document.createElement("div");
   probe.style.border = border;
   return probe.style.border;
}

// a binding-tree column entry as the drag transfer carries it
function treeColumn(name: string, refType: DataRefType): any {
   return { path: `Prices/${name}`, properties: { refType: `${refType}` } };
}

describe("ChartHighLowPane drop highlight", () => {
   let ACTIVE: string;
   let IDLE: string;
   const SLOTS = ["high", "close", "open", "low"];
   let fixture: ComponentFixture<ChartHighLowPane>;
   let transfer: any;
   let dndService: any;

   beforeEach(() => {
      // the active border is the composer overlay stroke, with the old green as its fallback
      ACTIVE = normalized("2px solid var(--inet-composer-overlay-stroke, #66DD66)");
      IDLE = normalized("2px solid transparent");
      transfer = {};
      dndService = {
         getTransfer: () => transfer,
         setDragOverStyle: (event: any, accept: boolean) => {
            event.dataTransfer.dropEffect = accept ? "move" : "none";
         },
         processOnDrop: vi.fn()
      };
      const bindingService: any = { assemblyName: "Candle", objectType: "VSChart" };

      TestBed.configureTestingModule({
         imports: [ChartHighLowPane],
         providers: [
            { provide: BindingService, useValue: bindingService },
            { provide: DndService, useValue: dndService },
            {
               provide: ChartEditorService,
               useFactory: () => new VSChartEditorService(bindingService, null, null, null)
            }
         ]
      });

      const model: ChartBindingModel = TestUtils.createMockChartBindingModel();
      model.chartType = GraphTypes.CHART_CANDLE;
      fixture = TestBed.createComponent(ChartHighLowPane);
      fixture.componentInstance.bindingModel = model;
      fixture.detectChanges();
   });

   function slotHost(index: number): HTMLElement {
      return fixture.nativeElement.querySelectorAll("field-pane")[index];
   }

   function dragEvent(type: string): Event {
      const event = new Event(type, { bubbles: true, cancelable: true });
      Object.defineProperty(event, "dataTransfer", {
         value: { dropEffect: "move", getData: () => JSON.stringify({ column: transfer.column }) }
      });
      return event;
   }

   // dispatched on the slot's inner pane, as the browser targets it, so it bubbles to the host
   function dragOver(index: number): Event {
      const event = dragEvent("dragover");
      slotHost(index).querySelector(".field-pane").dispatchEvent(event);
      return event;
   }

   it("renders the four candle slots with the drop highlight idle", () => {
      expect(fixture.nativeElement.querySelectorAll("field-pane").length).toBe(4);
      SLOTS.forEach((_, i) => expect(slotHost(i).style.border).toBe(IDLE));
   });

   it("does not highlight a slot for a dimension it refuses", () => {
      transfer.column = [treeColumn("Category", DataRefType.DIMENSION)];

      SLOTS.forEach((slot, i) => {
         const event: any = dragOver(i);

         expect(event.dataTransfer.dropEffect, slot).toBe("none");
         expect(slotHost(i).style.border, slot).toBe(IDLE);
      });
   });

   it("highlights a slot for a measure it accepts", () => {
      transfer.column = [treeColumn("High Price", DataRefType.MEASURE)];

      SLOTS.forEach((slot, i) => {
         const event: any = dragOver(i);

         expect(event.dataTransfer.dropEffect, slot).toBe("move");
         expect(slotHost(i).style.border, slot).toBe(ACTIVE);
      });
   });

   it("follows the dragged field across drags without change detection", () => {
      transfer.column = [treeColumn("High Price", DataRefType.MEASURE)];
      dragOver(0);
      expect(slotHost(0).style.border).toBe(ACTIVE);

      slotHost(0).dispatchEvent(dragEvent("dragleave"));
      transfer.column = [treeColumn("Category", DataRefType.DIMENSION)];
      dragOver(0);
      expect(slotHost(0).style.border).toBe(IDLE);
   });

   it("keeps the drop a no-op for a refused field and binds an accepted one", () => {
      transfer.column = [treeColumn("Category", DataRefType.DIMENSION)];
      slotHost(0).dispatchEvent(dragEvent("drop"));
      expect(dndService.processOnDrop).not.toHaveBeenCalled();

      transfer.column = [treeColumn("High Price", DataRefType.MEASURE)];
      slotHost(0).dispatchEvent(dragEvent("drop"));
      expect(dndService.processOnDrop).toHaveBeenCalledTimes(1);
      expect(slotHost(0).style.border).toBe(IDLE);
   });
});
