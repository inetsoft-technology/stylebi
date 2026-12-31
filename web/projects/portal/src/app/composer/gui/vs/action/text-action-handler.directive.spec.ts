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
import { ComponentTool } from "../../../../common/util/component-tool";
import { TextActionHandlerDirective } from "./text-action-handler.directive";

describe("TextActionHandlerDirective card mode", () => {
   const URI = "/events/composer/viewsheet/vsText/changeCardMode";
   const context: any = { composer: true, viewer: false, preview: false };
   const modal: any = {};
   let socket: any;
   let model: any;
   let confirm: any;

   function fire(id: string): void {
      const actions: any = { onAssemblyActionEvent: new EventEmitter<any>() };
      const handler = new TextActionHandlerDirective({} as any, {} as any, context, modal);
      handler.model = model;
      handler.vsInfo = { runtimeId: "rt1", socketConnection: socket, vsObjects: [] } as any;
      handler.actions = actions;
      actions.onAssemblyActionEvent.emit(new AssemblyActionEvent(id, model, null));
   }

   const settle = () => new Promise(resolve => setTimeout(resolve));

   beforeEach(() => {
      socket = { sendEvent: vi.fn() };
      model = { absoluteName: "Text1" };
      confirm = vi.spyOn(ComponentTool, "showConfirmDialog");
   });

   afterEach(() => confirm.mockRestore());

   it("should turn a text into a card without asking", () => {
      fire("text turn-into-card");

      expect(confirm).not.toHaveBeenCalled();
      expect(socket.sendEvent.mock.calls).toEqual([[URI, { name: "Text1", card: true }]]);
   });

   it("should ask before it turns a card into plain text", async () => {
      let answer: (button: string) => void;
      confirm.mockReturnValue(new Promise<any>(resolve => answer = resolve));
      fire("text turn-into-plain-text");

      expect(confirm).toHaveBeenCalledTimes(1);
      expect(confirm.mock.calls[0][0]).toBe(modal);
      expect(confirm.mock.calls[0][2]).toBe("_#(js:composer.vs.kpiCard.toPlainConfirm)");
      expect(socket.sendEvent).not.toHaveBeenCalled();

      // the question was about this card
      model.absoluteName = "Renamed";
      answer("ok");
      await settle();
      expect(socket.sendEvent.mock.calls).toEqual([[URI, { name: "Text1", card: false }]]);
   });

   it("should change nothing on Cancel or when the question is dismissed", async () => {
      confirm.mockResolvedValueOnce("cancel");
      fire("text turn-into-plain-text");
      await settle();
      confirm.mockRejectedValueOnce("esc");
      fire("text turn-into-plain-text");
      await settle();

      expect(confirm).toHaveBeenCalledTimes(2);
      expect(socket.sendEvent).not.toHaveBeenCalled();
   });
});

describe("TextActionHandlerDirective properties", () => {
   function open(id: string, event: any, kpiCard: boolean): { dialog: any, options: any } {
      const dialog: any = {};
      const data = kpiCard ? { cardPaneModel: {} } : {};
      const service: any = { getModel: vi.fn(() => of(data)) };
      const show = vi.spyOn(ComponentTool, "showDialog").mockReturnValue(dialog);
      const actions: any = { onAssemblyActionEvent: new EventEmitter<any>() };
      const handler = new TextActionHandlerDirective(
         service, {} as any, { composer: true } as any, {} as any);
      const model: any = { absoluteName: "Text1", kpiCard };
      handler.model = model;
      handler.vsInfo = { runtimeId: "rt1", socketConnection: {}, vsObjects: [], variableNames: [] } as any;
      handler.actions = actions;
      actions.onAssemblyActionEvent.emit(new AssemblyActionEvent(id, model, event));
      return { dialog, options: show.mock.calls.at(-1)[3] };
   }

   const double = { type: "dblclick" };
   const click = { type: "click" };

   it("should open the Card tab with a double click on a card only", () => {
      expect(open("text properties", double, true).dialog.openToCard).toBe(true);
      expect(open("text properties", click, true).dialog.openToCard).toBe(false);
      expect(open("text properties", null, true).dialog.openToCard).toBe(false);
      expect(open("text properties", double, false).dialog.openToCard).toBe(false);
      expect(open("text edit-script", double, true).dialog).toMatchObject({ openToCard: false, openToScript: true });
   });

   it("should give a card's dialog room for the preview", () => {
      expect(open("text properties", click, true).options.windowClass)
         .toBe("property-dialog-window kpi-card-dialog-window");
      expect(open("text properties", click, false).options.windowClass).toBe("property-dialog-window");
   });
});
