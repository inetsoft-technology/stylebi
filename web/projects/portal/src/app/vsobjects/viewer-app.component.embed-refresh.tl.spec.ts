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
 * Bug #84226: after a window resize the crosstab in the embed viewer kept the column widths of
 * the previous size in its row header and header regions while the body used the new ones.
 *
 * The server sends LoadTableDataCommand (the new colWidths) and then RefreshVSObjectCommand for
 * the table. The table applies the load in a setTimeout(0) onto the model it holds at that time,
 * and the refresh replaces the model copying the old colWidths into it. The portal gets a change
 * detection between the two; the zoneless embed viewer does not, so the refreshed model must be
 * attached by the viewer itself before the timer fires.
 *
 * Real ViewerAppComponent, CommandProcessor, VSUtil.replaceObject and VSCrosstab. Only the object
 * container is replaced by one that, like vs-object-container, creates a component per assembly
 * from vsInfo.vsObjects and hands it the current model on change detection; that component
 * delegates to a real VSCrosstab, doing what BaseTable.ngOnChanges does when the model changes.
 */
import { Component, inject, Input, NgZone } from "@angular/core";
import { Subject } from "rxjs";
import { CommandProcessor } from "../common/viewsheet-client/command-processor";
import { ViewsheetClientService } from "../common/viewsheet-client/viewsheet-client.service";
import {
   renderComponent, resetMocks, VS_CLIENT_MOCK
} from "./viewer-app.test-fixtures";
import {
   createCrosstabComponent, makeLoadTableDataCommand, makeMockCrosstabModel
} from "./objects/table/vs-crosstab.component.test-helpers";
import { VSCrosstab } from "./objects/table/vs-crosstab.component";

let real: VSCrosstab;

@Component({ selector: "probe-crosstab", template: "", standalone: true })
class ProbeCrosstab extends CommandProcessor {
   @Input() name: string;
   private current: any;

   @Input() set model(model: any) {
      if(model !== this.current) {
         this.current = model;
         real.model = model;
         real.updateDisplayColumnWidth();
      }
   }

   constructor() {
      super(inject(ViewsheetClientService), inject(NgZone));
   }

   getAssemblyName(): string {
      return this.name;
   }

   processLoadTableDataCommand(command: any): void {
      (real as any).processLoadTableDataCommand(command);
   }
}

@Component({
   selector: "vs-object-container",
   template: `
      @for(obj of vsInfo?.vsObjects; track obj.absoluteName) {
         <probe-crosstab [name]="obj.absoluteName" [model]="obj"></probe-crosstab>
      }`,
   imports: [ProbeCrosstab],
   standalone: true
})
class CrosstabContainer {
   @Input() vsInfo: any;
   @Input() touchDevice: any;
   @Input() containerRef: any;
   @Input() vsObjectActions: any;
   @Input() selectedAssemblies: any;
   @Input() scaleToScreen: any;
   @Input() appSize: any;
   @Input() allAssemblyBounds: any;
   @Input() submitted: any;
   @Input() keyNavigation: any;
   @Input() focusedObject: any;
   @Input() guideType: any;
   @Input() hideMiniToolbar: any;
   @Input() globalLoadingIndicator: any;
   @Input() viewsheetLoading: any;
   @Input() virtualScrolling: any;
   @Input() scrollViewport: any;
}

const NAME = "Crosstab1";

function model(width: number): any {
   const base = makeMockCrosstabModel();
   // the server sends no widths with the model, they travel in LoadTableDataCommand
   return makeMockCrosstabModel({
      absoluteName: NAME, objectType: "VSCrosstab", colWidths: [], colCount: 0, cells: [],
      objectFormat: { ...base.objectFormat, width } as any
   } as any);
}

function load(widths: number[]): any {
   return {
      type: "LoadTableDataCommand", assembly: NAME,
      command: makeLoadTableDataCommand({ colWidths: widths })
   };
}

const sharedCommands = VS_CLIENT_MOCK.commands;
let commands: Subject<any>;

beforeEach(() => {
   commands = new Subject<any>();
   VS_CLIENT_MOCK.commands = commands;
   resetMocks();

   real = createCrosstabComponent().comp;
   const wrapper = () => ({
      nativeElement: { scrollTop: 0, scrollLeft: 0, style: {}, firstElementChild: { style: {} } }
   });
   (real as any).verticalScrollWrapper = wrapper();
   (real as any).horizontalScrollWrapper = wrapper();
   (real as any).cells = { changes: { subscribe: vi.fn() } };
});

afterEach(() => {
   VS_CLIENT_MOCK.commands = sharedCommands;
});

const tick = () => new Promise<void>(resolve => setTimeout(resolve, 20));

/** Add the crosstab and load it at the first widths. */
async function open(embedViewer: boolean, widths: number[]) {
   const result = await renderComponent({
      container: CrosstabContainer, inputs: { embedViewer }
   } as any);
   commands.next({ type: "AddVSObjectCommand", assembly: null, command: { name: NAME, model: model(600) } });
   result.fixture.detectChanges();
   commands.next(load(widths));
   await tick();
   result.fixture.detectChanges();
   return result;
}

/** What a resize sends for the crosstab: the load first, then the refresh (initTable order). */
async function resize(result: any, widths: number[]) {
   commands.next(load(widths));
   commands.next({ type: "RefreshVSObjectCommand", assembly: null, command: { info: model(400) } });
   await tick();
   // the next change detection, whatever triggers it
   result.fixture.detectChanges();
}

function expectWidths(widths: number[]) {
   expect(real.model.objectFormat.width).toBe(400);
   expect(real.displayColWidths).toEqual(widths);
   expect(real.model.colWidths).toEqual(widths);
   expect(real.getCellWidth(real.ltTable[0][0], 0)).toBe(widths[0]);
   expect(real.getCellWidth(real.lbTable[0][0], 0)).toBe(widths[0]);
   expect(real.getCellWidth(real.rtTable[0][0], 1)).toBe(widths[1]);
   expect(real.getCellWidth(real.table[0][1], 1)).toBe(widths[1]);
}

describe("ViewerAppComponent - crosstab widths after a resize refresh (Bug #84226)", () => {
   it("uses the new widths in every region when the viewport shrinks in the embed viewer", async () => {
      const result = await open(true, [281, 282, 290]);
      await resize(result, [147, 148, 290]);
      expectWidths([147, 148, 290]);
   });

   it("uses the new widths in every region when the viewport grows in the embed viewer", async () => {
      const result = await open(true, [147, 148, 290]);
      await resize(result, [281, 282, 290]);
      expectWidths([281, 282, 290]);
   });

   it("attaches the refreshed model with a change detection only in the embed viewer", async () => {
      const result = await open(false, [147, 148, 290]);
      const detect = vi.spyOn((result.fixture.componentInstance as any).changeDetectorRef,
                              "detectChanges");
      commands.next({ type: "RefreshVSObjectCommand", assembly: null, command: { info: model(400) } });
      expect(detect).not.toHaveBeenCalled();
   });
});
