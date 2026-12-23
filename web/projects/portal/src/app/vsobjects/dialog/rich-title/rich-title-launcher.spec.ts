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
import { of, Subject } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { loadingScriptTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { RichTitleDialogModel } from "./rich-title-draft";
import { CHART_FOOTER, CHART_TITLE } from "./rich-title-capabilities";
import {
   openChartFooterDialog, openRichTitleDialog, sendChartFooter, sendRichTitle
} from "./rich-title-launcher";

const draft = () => ({
   columns: [{ width: "AUTO" as const, align: "START" as const }],
   rows: [{ height: 0, vAlign: "BASELINE" as const }],
   cells: [],
   runIdMark: 0
});

describe("rich title launcher", () => {
   let instance: any;
   let modal: any;
   let rejectResult: (v?: any) => void;
   let resolveResult: (v?: any) => void;
   let dialogService: any;
   let modelService: any;
   const scriptTree = { label: "tree", loaded: true };

   beforeEach(() => {
      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      const result = new Promise<any>((resolve, reject) => {
         resolveResult = resolve;
         rejectResult = reject;
      });
      modal = { componentInstance: instance, result, close: vi.fn(), dismiss: vi.fn() };
      dialogService = { open: vi.fn(() => modal), objectChange: vi.fn() };
      modelService = {
         getModel: vi.fn((uri: string) =>
            of(uri.indexOf("scriptTree") >= 0 ? scriptTree : { draft: draft(), rich: true }))
      };
   });

   afterEach(() => {
      vi.useRealTimers();
   });

   it("opens nothing when the server returns no model", () => {
      modelService.getModel = vi.fn(() => of(null));
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(dialogService.open).not.toHaveBeenCalled();
   });

   it("fetches the model by object id and encoded runtime id", () => {
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "a b/c", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(modelService.getModel.mock.calls[0][0]).toBe(
         "../api/composer/vs/rich-title/model/Chart1/" + Tool.byteEncode("a b/c"));
   });

   it("opens the dialog on the fetched draft", () => {
      const overrides = { width: 300 };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: ["v1"],
                            overrides }, vi.fn());

      expect(dialogService.open).toHaveBeenCalledTimes(1);
      expect(dialogService.open.mock.calls[0][1]).toMatchObject({
         windowClass: "rich-title-dialog-window", popup: true, objectId: "Chart1",
         limitResize: false
      });
      expect(instance.draft).toEqual(draft());
      expect(instance.rich).toBe(true);
      expect(instance.runtimeId).toBe("rt1");
      expect(instance.objectId).toBe("Chart1");
      expect(instance.overrides).toBe(overrides);
      expect(instance.variableValues).toEqual(["v1"]);
      expect(instance.scriptTreeModel).toBe(scriptTree);
      const scriptCall = modelService.getModel.mock.calls
         .find((c: any[]) => c[0] === "../api/vsscriptable/scriptTree");
      expect(scriptCall[1].get("vsId")).toBe("rt1");
      expect(scriptCall[1].get("assemblyName")).toBe("Chart1");
   });

   it("shows the loading script tree until the tree arrives", () => {
      modelService.getModel = vi.fn((uri: string) =>
         uri.indexOf("scriptTree") >= 0 ? new Subject<any>() :
            of({ draft: draft(), rich: false }));
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(instance.scriptTreeModel).toBe(loadingScriptTreeModel);
   });

   it("uses the seed and skips the fetch", () => {
      const seed: RichTitleDialogModel = { draft: draft(), rich: false };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed },
                          vi.fn());
      expect(modelService.getModel.mock.calls.every(
         (c: any[]) => c[0] === "../api/vsscriptable/scriptTree")).toBe(true);
      expect(instance.draft).toEqual(seed.draft);
      expect(instance.rich).toBe(false);
   });

   it("opens the dialog with the script flag from the seed or the fetched model", () => {
      const seed: RichTitleDialogModel = { draft: draft(), rich: true, scriptSetsTitle: true };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed },
                          vi.fn());
      expect(instance.scriptSetsTitle).toBe(true);

      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      modal.componentInstance = instance;
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(instance.scriptSetsTitle).toBe(false);

      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      modal.componentInstance = instance;
      modelService.getModel = vi.fn((uri: string) =>
         of(uri.indexOf("scriptTree") >= 0 ? scriptTree :
            { draft: draft(), rich: true, scriptSetsTitle: true }));
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(instance.scriptSetsTitle).toBe(true);
   });

   it("opens the dialog with the host's pending Hide legend", () => {
      const seed: RichTitleDialogModel = { draft: draft(), rich: true };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed,
                            hideColorLegend: true }, vi.fn());
      expect(instance.hideColorLegend).toBe(true);

      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      modal.componentInstance = instance;
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed },
                          vi.fn());
      expect(instance.hideColorLegend).toBe(false);
   });

   it("argsLegendSymbolsSeedTheDialog", () => {
      const seed: RichTitleDialogModel = { draft: draft(), rich: true };
      const legendSymbols = {
         legends: [{ type: "color", field: "R", targets: ["C"], node: false, dimension: true }],
         symbolSize: 20
      };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed,
                            legendSymbols }, vi.fn());
      expect(instance.legendSymbols).toBe(legendSymbols);

      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      modal.componentInstance = instance;
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed },
                          vi.fn());
      expect(instance.legendSymbols).toBeNull();
   });

   it("sendRichTitleSendsLegendSymbols", () => {
      const client: any = { sendEvent: vi.fn() };
      const legendSymbols = {
         legends: [{ type: "color", field: "R", targets: ["C"], node: false, dimension: true }],
         symbolSize: 20
      };
      sendRichTitle(client, "Chart1", { draft: draft(), toPlain: false, plainValue: null,
                                        flatText: null, legendSymbols });
      expect(JSON.parse(JSON.stringify(client.sendEvent.mock.calls[0][1])).legendSymbols)
         .toEqual(legendSymbols);

      sendRichTitle(client, "Chart1",
                    { draft: draft(), toPlain: false, plainValue: null, flatText: null });
      expect("legendSymbols" in JSON.parse(JSON.stringify(client.sendEvent.mock.calls[1][1])))
         .toBe(false);
   });

   it("leaves the object id off a seeded window, whose host dialog owns the change", () => {
      const seed: RichTitleDialogModel = { draft: draft(), rich: true };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed },
                          vi.fn());
      expect(dialogService.open).toHaveBeenCalledTimes(1);
      expect(dialogService.open.mock.calls[0][1].objectId).toBeUndefined();
      expect(instance.objectId).toBe("Chart1");
   });

   it("calls onResult once when the dialog commits", async () => {
      vi.useFakeTimers();
      const onResult = vi.fn();
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, onResult);
      const value = { draft: draft(), toPlain: false, plainValue: null, flatText: null };
      modal.close = vi.fn((v: any) => resolveResult(v));
      instance.onCommit.emit(value);
      vi.runAllTimers();
      vi.useRealTimers();
      await modal.result;
      await Promise.resolve();

      expect(modal.close).toHaveBeenCalledTimes(1);
      expect(onResult).toHaveBeenCalledTimes(1);
      expect(onResult).toHaveBeenCalledWith(value);
   });

   it("closes without a result when the dialog cancels", async () => {
      vi.useFakeTimers();
      const onResult = vi.fn();
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, onResult);
      modal.dismiss = vi.fn((v: any) => rejectResult(v));
      instance.onCancel.emit();
      vi.runAllTimers();
      vi.useRealTimers();
      await modal.result.catch(() => null);
      await Promise.resolve();

      expect(modal.dismiss).toHaveBeenCalledTimes(1);
      expect(modal.close).not.toHaveBeenCalled();
      expect(onResult).not.toHaveBeenCalled();
   });

   it("gives no result when the window is dismissed by Escape or the backdrop", async () => {
      const onResult = vi.fn();
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, onResult);
      rejectResult("ESC");
      await modal.result.catch(() => null);
      await Promise.resolve();

      expect(onResult).not.toHaveBeenCalled();
   });

   it("sendRichTitle sends one changeRichTitle event", () => {
      const client: any = { sendEvent: vi.fn() };
      const d = draft();
      sendRichTitle(client, "Chart1",
                    { draft: d, toPlain: false, plainValue: null, flatText: null });

      expect(client.sendEvent).toHaveBeenCalledTimes(1);
      const [uri, event] = client.sendEvent.mock.calls[0];
      expect(uri).toBe("/events/composer/viewsheet/objects/changeRichTitle");
      expect(JSON.parse(JSON.stringify(event)))
         .toEqual({ name: "Chart1", draft: d, toPlain: false, hideColorLegend: false });
   });

   it("opens the footer dialog on the footer's own model or on the host's draft", () => {
      const args = { runtimeId: "a b/c", objectId: "Chart1", variableValues: ["v1"] };
      openChartFooterDialog({ modelService, dialogService }, args, vi.fn());
      expect(modelService.getModel.mock.calls[0][0]).toBe(
         "../api/composer/vs/rich-title/footer-model/Chart1/" + Tool.byteEncode("a b/c"));
      expect(instance.caps).toBe(CHART_FOOTER);
      expect(instance.rich).toBe(true);
      expect(dialogService.open.mock.calls[0][1].objectId).toBe("Chart1");

      const seed: RichTitleDialogModel = { draft: draft(), rich: false };
      modelService.getModel.mockClear();
      openChartFooterDialog({ modelService, dialogService }, { ...args, seed }, vi.fn());
      expect(modelService.getModel.mock.calls.length).toBe(1);
      expect(instance.caps).toBe(CHART_FOOTER);
      expect(instance.draft).toBe(seed.draft);

      openRichTitleDialog({ modelService, dialogService }, args, vi.fn());
      expect(instance.caps).toBe(CHART_TITLE);
   });

   it("opens no footer dialog when the server returns no model", () => {
      modelService.getModel = vi.fn(() => of(null));
      openChartFooterDialog({ modelService, dialogService },
                            { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(dialogService.open).not.toHaveBeenCalled();
   });

   it("sendChartFooter sends the draft, or none to remove the footer", () => {
      const client: any = { sendEvent: vi.fn() };
      const d = draft();
      const result = { draft: d, toPlain: false, plainValue: null as string, flatText: "x" };
      sendChartFooter(client, "Chart1", result);
      sendChartFooter(client, "Chart1", { ...result, draft: null });

      expect(client.sendEvent.mock.calls.map((c: any[]) => c[0])).toEqual(
         Array(2).fill("/events/composer/viewsheet/objects/changeChartFooter"));
      expect(JSON.parse(JSON.stringify(client.sendEvent.mock.calls[0][1])))
         .toEqual({ name: "Chart1", draft: d });
      expect(JSON.parse(JSON.stringify(client.sendEvent.mock.calls[1][1])))
         .toEqual({ name: "Chart1", draft: null });
   });

   it("sendRichTitle sends hideColorLegend", () => {
      const client: any = { sendEvent: vi.fn() };
      sendRichTitle(client, "Chart1", { draft: draft(), toPlain: false, plainValue: null,
                                        flatText: null, hideColorLegend: true });

      expect(client.sendEvent.mock.calls[0][1].hideColorLegend).toBe(true);
   });

   it("opens the dialog with the script's run names from the seed or the fetched model", () => {
      const seed: RichTitleDialogModel = {
         draft: draft(), rich: true, scriptRunNames: ["delta"]
      };
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [], seed },
                          vi.fn());
      expect(instance.scriptRunNames).toEqual(["delta"]);

      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      modal.componentInstance = instance;
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(instance.scriptRunNames).toEqual([]);

      instance = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<void>() };
      modal.componentInstance = instance;
      modelService.getModel = vi.fn((uri: string) =>
         of(uri.indexOf("scriptTree") >= 0 ? scriptTree :
            { draft: draft(), rich: true, scriptRunNames: ["goal"] }));
      openRichTitleDialog({ modelService, dialogService },
                          { runtimeId: "rt1", objectId: "Chart1", variableValues: [] }, vi.fn());
      expect(instance.scriptRunNames).toEqual(["goal"]);
   });
});
