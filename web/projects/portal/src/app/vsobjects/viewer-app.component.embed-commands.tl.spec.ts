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
 * Bug #84110: a saved table opened through the embed viewer (inetsoft-viewer, scale="true") was
 * blank.
 *
 * processAddVSObjectCommand only adds the model; the assembly component (vs-table, vs-chart, ...)
 * is created by the next change detection. The assembly's own commands (LoadTableDataCommand,
 * SetChartAreasCommand) reach it only through the CommandProcessor subscription it makes when it
 * is created, and the server sends them right after the AddVSObjectCommand. The embed viewer has
 * no zone based change detection (Angular 21), so the viewer-app itself must have the component
 * created before the next command is processed.
 *
 * Real ViewerAppComponent and CommandProcessor; the object container is replaced by one that, like
 * vs-object-container, creates the assembly components lazily from vsInfo.vsObjects.
 */
import { Component, inject, Input, NgZone } from "@angular/core";
import { Subject } from "rxjs";
import { CommandProcessor } from "../common/viewsheet-client/command-processor";
import { ViewsheetClientService } from "../common/viewsheet-client/viewsheet-client.service";
import {
   renderComponent, resetMocks, VS_CLIENT_MOCK
} from "./viewer-app.test-fixtures";

const received: string[] = [];

/** Stands for vs-table / vs-crosstab / vs-calctable (BaseTable). */
@Component({ selector: "probe-table", template: "", standalone: true })
class ProbeTable extends CommandProcessor {
   @Input() name: string;

   constructor() {
      super(inject(ViewsheetClientService), inject(NgZone));
   }

   getAssemblyName(): string {
      return this.name;
   }

   processLoadTableDataCommand(command: any): void {
      received.push("LoadTableDataCommand:" + this.name);
   }
}

/** Stands for vs-chart. */
@Component({ selector: "probe-chart", template: "", standalone: true })
class ProbeChart extends CommandProcessor {
   @Input() name: string;

   constructor() {
      super(inject(ViewsheetClientService), inject(NgZone));
   }

   getAssemblyName(): string {
      return this.name;
   }

   processSetChartAreasCommand(command: any): void {
      received.push("SetChartAreasCommand:" + this.name);
   }
}

@Component({
   selector: "vs-object-container",
   template: `
      @for(obj of vsInfo?.vsObjects; track obj.absoluteName) {
         @if(obj.objectType == "VSTable") {
            <probe-table [name]="obj.absoluteName"></probe-table>
         }
         @else {
            <probe-chart [name]="obj.absoluteName"></probe-chart>
         }
      }`,
   imports: [ProbeTable, ProbeChart],
   standalone: true
})
class LazyObjectContainer {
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

function model(name: string, objectType: string): any {
   return {
      absoluteName: name, objectType, genTime: 1, sheetMaxMode: false, dataTip: null,
      popComponent: null, container: null, containerType: null,
      objectFormat: { top: 0, left: 0, width: 100, height: 100 }
   };
}

async function render(embedViewer: boolean) {
   return renderComponent({
      container: LazyObjectContainer,
      inputs: { embedViewer }
   } as any);
}

/** The AddVSObjectCommand and the assembly's follow-up, with no change detection in between. */
function deliver(name: string, objectType: string, followUp: string) {
   commands.next({
      type: "AddVSObjectCommand", assembly: null,
      command: { name, model: model(name, objectType) }
   });
   commands.next({ type: followUp, assembly: name, command: {} });
}

// The fixtures' command subject is module state. CI runs with isolate off, so viewer-apps that
// other spec files leave subscribed to it would also process the AddVSObjectCommands sent here
// (and fail on their stubbed selectedActions). This spec talks to its own subject instead.
const sharedCommands = VS_CLIENT_MOCK.commands;
let commands: Subject<any>;

beforeEach(() => {
   commands = new Subject<any>();
   VS_CLIENT_MOCK.commands = commands;
   resetMocks();
   received.length = 0;
});

afterEach(() => {
   VS_CLIENT_MOCK.commands = sharedCommands;
});

describe("ViewerAppComponent - assembly commands right after AddVSObjectCommand (Bug #84110)", () => {
   it("delivers LoadTableDataCommand to a table in the embed viewer", async () => {
      await render(true);
      deliver("Table1", "VSTable", "LoadTableDataCommand");
      expect(received).toEqual(["LoadTableDataCommand:Table1"]);
   });

   it("delivers SetChartAreasCommand to a chart in the embed viewer", async () => {
      await render(true);
      deliver("Chart1", "VSChart", "SetChartAreasCommand");
      expect(received).toEqual(["SetChartAreasCommand:Chart1"]);
   });

   it("does not run an extra change detection per added assembly outside the embed", async () => {
      // the portal viewer is zone based: its change detection batches the added assemblies
      const { comp } = await render(false);
      const detect = vi.spyOn((comp as any).changeDetectorRef, "detectChanges");
      deliver("Table1", "VSTable", "LoadTableDataCommand");
      expect(detect).not.toHaveBeenCalled();
   });
});
