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
import { EventEmitter } from "@angular/core";
import { of } from "rxjs";
import { AssemblyActionEvent } from "../../../../common/action/assembly-action-event";
import { Tool } from "../../../../../../../shared/util/tool";
import {
   CHART_FOOTER, CHART_TITLE, TABLE_TITLE
} from "../../../../vsobjects/dialog/rich-title/rich-title-capabilities";
import { CalcTableActionHandlerDirective } from "./calc-table-action-handler.directive";
import { ChartActionHandlerDirective } from "./chart-action-handler.directive";
import { CrosstabActionHandlerDirective } from "./crosstab-action-handler.directive";
import { TableActionHandlerDirective } from "./table-action-handler.directive";

describe("Rich Title... in the composer's action handlers", () => {
   const context: any = { composer: true, viewer: false, preview: false };
   const draft = {
      columns: [{ width: "AUTO", align: "START" }], rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [], runIdMark: 0
   };
   let instance: any;
   let commit: (value: any) => void;
   let dialogService: any;
   let modelService: any;
   let socket: any;

   beforeEach(() => {
      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      const result = new Promise<any>(resolve => commit = resolve);
      dialogService = {
         open: vi.fn(() => ({
            componentInstance: instance, result, close: vi.fn(), dismiss: vi.fn()
         })),
         objectChange: vi.fn()
      };
      modelService = {
         getModel: vi.fn((uri: string) =>
            of(uri.indexOf("/rich-title/") >= 0 ? { draft, rich: false } : {}))
      };
      socket = { sendEvent: vi.fn() };
   });

   const HANDLERS: [string, string, () => any][] = [
      ["table", "table", () => new TableActionHandlerDirective(
         modelService, dialogService, {} as any, {} as any, context)],
      ["embedded table", "table", () => new TableActionHandlerDirective(
         modelService, dialogService, {} as any, {} as any, context)],
      ["crosstab", "crosstab", () => new CrosstabActionHandlerDirective(
         modelService, dialogService, {} as any, {} as any, context)],
      ["freehand table", "calc-table", () => new CalcTableActionHandlerDirective(
         modelService, dialogService, {} as any, context)]
   ];

   function fire(handler: any, prefix: string, model: any): void {
      const actions = { onAssemblyActionEvent: new EventEmitter<any>() };
      handler.model = model;
      handler.vsInfo = {
         runtimeId: "rt/1", socketConnection: socket, vsObjects: [], variableNames: []
      };
      handler.actions = actions;
      actions.onAssemblyActionEvent.emit(
         new AssemblyActionEvent(prefix + " rich-title", model, null));
   }

   it.each(HANDLERS)("opens the table dialog for a %s and sends its result",
      async (_name, prefix, create) => {
         const model: any = { absoluteName: "Table 1", vizModern: true };
         fire(create(), prefix, model);

         expect(modelService.getModel.mock.calls[0][0]).toBe(
            "../api/composer/vs/rich-title/model/" + Tool.encodeURIPath("Table 1") + "/" +
            Tool.byteEncode("rt/1"));
         expect(dialogService.open).toHaveBeenCalledTimes(1);
         expect(instance.caps).toBe(TABLE_TITLE);
         expect(instance.objectId).toBe("Table 1");
         expect(instance.runtimeId).toBe("rt/1");
         expect(socket.sendEvent).not.toHaveBeenCalled();

         // a rename while the dialog is open doesn't redirect the result
         model.absoluteName = "Renamed";
         commit({ draft, toPlain: false, plainValue: null, flatText: null });
         await Promise.resolve();
         await Promise.resolve();
         expect(socket.sendEvent).toHaveBeenCalledTimes(1);
         const [uri, event] = socket.sendEvent.mock.calls[0];
         expect(uri).toBe("/events/composer/viewsheet/objects/changeRichTitle");
         expect(JSON.parse(JSON.stringify(event)))
            .toEqual({ name: "Table 1", draft, toPlain: false, hideColorLegend: false });
      });

   it("still opens a chart's dialog as a chart's", () => {
      const proto: any = Object.create(ChartActionHandlerDirective.prototype);
      proto.modelService = modelService;
      proto.modalService = dialogService;
      proto._viewsheet = { runtimeId: "rt/1", vsObjects: [] };
      proto.model = { absoluteName: "Chart1" };
      proto.showRichTitleDialog();
      expect(dialogService.open).toHaveBeenCalledTimes(1);
      expect(instance.caps).toBe(CHART_TITLE);
   });

   it("opens a chart's footer dialog and sends its result", async () => {
      const handler = new ChartActionHandlerDirective(
         modelService, dialogService, socket, { get: vi.fn() } as any, {} as any, context);
      const model: any = { absoluteName: "Chart 1", vizModern: true };
      const actions = { onAssemblyActionEvent: new EventEmitter<any>() };
      handler.model = model;
      handler.vsInfo = { runtimeId: "rt/1", socketConnection: socket, vsObjects: [] } as any;
      handler.actions = actions as any;
      actions.onAssemblyActionEvent.emit(new AssemblyActionEvent("chart footer", model, null));

      expect(modelService.getModel.mock.calls[0][0]).toBe(
         "../api/composer/vs/rich-title/footer-model/" + Tool.encodeURIPath("Chart 1") + "/" +
         Tool.byteEncode("rt/1"));
      expect(instance.caps).toBe(CHART_FOOTER);
      model.absoluteName = "Renamed";
      commit({ draft: null, toPlain: false, plainValue: null, flatText: null });
      await Promise.resolve();
      await Promise.resolve();
      expect(socket.sendEvent.mock.calls.map((c: any[]) => [c[0], { ...c[1] }])).toEqual(
         [["/events/composer/viewsheet/objects/changeChartFooter",
           { name: "Chart 1", draft: null }]]);
   });
});
