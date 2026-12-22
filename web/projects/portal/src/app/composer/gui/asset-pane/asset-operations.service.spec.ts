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
 * Bug #84831 step 2: the shared rename / delete / move / confirm service of the tree pane and the
 * root pages: refused rename, tab closing on delete, the server confirmation round trip and the
 * path test on folder boundaries.
 */
import { TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of, Subject } from "rxjs";
import { vi } from "vitest";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { ComponentTool } from "../../../common/util/component-tool";
import { ModelService } from "../../../widget/services/model.service";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { ComposerTabModel } from "../composer-tab-model";
import {
   AssetOperationsContext, AssetOperationsService, pathInside
} from "./asset-operations.service";

function entry(type: AssetType, path: string, folder = false): AssetEntry {
   const id = { WORKSHEET: 2, FOLDER: 1, SCRIPT: 1 }[type as string] ?? 2;
   return { scope: 1, type, path, user: null, alias: null, organization: "host-org",
      identifier: "1^" + id + "^__NULL__^" + path + "^host-org", properties: {}, folder };
}

function tab(type: string, path: string): ComposerTabModel {
   return new ComposerTabModel(<any> "worksheet", <any> { id: "1^" + type + "^__NULL__^" + path + "^host-org" });
}

describe("AssetOperationsService", () => {
   let service: AssetOperationsService;
   let model: { sendModel: ReturnType<typeof vi.fn> };
   let editors: { closeInfoFor: ReturnType<typeof vi.fn> };
   let message: any;
   let closed: ComposerTabModel[];
   let tabs: ComposerTabModel[];
   let ctx: AssetOperationsContext;

   beforeEach(() => {
      model = { sendModel: vi.fn().mockReturnValue(of({ body: null })) };
      editors = { closeInfoFor: vi.fn() };
      message = vi.fn();
      closed = [];
      tabs = [];
      TestBed.configureTestingModule({
         providers: [
            { provide: ModelService, useValue: model },
            { provide: NgbModal, useValue: { open: vi.fn() } },
            { provide: DatasourceEditorService, useValue: editors }
         ]
      });
      service = TestBed.inject(AssetOperationsService);
      ctx = { openTabs: () => tabs, closeTab: t => closed.push(t), message };
   });

   afterEach(() => vi.restoreAllMocks());

   describe("path test on folder boundaries", () => {
      it("should match the folder itself and what is inside it only", () => {
         expect(pathInside("Examples", "Examples")).toBe(true);
         expect(pathInside("Examples/ws", "Examples")).toBe(true);
         expect(pathInside("Examples2/ws", "Examples")).toBe(false);
         expect(pathInside("Examples2", "Examples")).toBe(false);
         expect(pathInside("Example", "Examples")).toBe(false);
         expect(pathInside(null, "Examples")).toBe(false);
      });

      it("should find the open tabs of a folder, not those of a sibling with the same prefix", () => {
         tabs = [tab("2", "Examples/ws"), tab("2", "Examples2/ws")];
         const found = service.containsOpenedLibraryAssets(entry(AssetType.FOLDER, "Examples", true), ctx);
         expect(found).toEqual([tabs[0]]);
         expect(service.isAssetOpened(entry(AssetType.FOLDER, "Example", true), ctx)).toBe(false);
      });

      it("should match an item only by its own scope, type and path", () => {
         tabs = [tab("2", "Examples/ws")];
         expect(service.isAssetOpened(entry(AssetType.WORKSHEET, "Examples/ws"), ctx)).toBe(true);
         expect(service.isAssetOpened(entry(AssetType.WORKSHEET, "Examples/ws2"), ctx)).toBe(false);
         // a dashboard (type 128) at the same path is not the worksheet
         tabs = [tab("128", "Examples/ws")];
         expect(service.isAssetOpened(entry(AssetType.WORKSHEET, "Examples/ws"), ctx)).toBe(false);
      });

      it("should use the tree's own answer when the context gives one", () => {
         const isOpened = vi.fn().mockReturnValue(true);
         expect(service.isAssetOpened(entry(AssetType.WORKSHEET, "x"), { ...ctx, isOpened })).toBe(true);
         expect(isOpened).toHaveBeenCalled();
      });
   });

   describe("the kind of a folder (step 3 review I2)", () => {
      const dashFolder = () => ({ ...entry(AssetType.REPOSITORY_FOLDER, "Examples", true),
         identifier: "1^4097^__NULL__^Examples^host-org" });

      it("should not reach an open worksheet from a dashboard folder, in isAssetOpened and the finder", () => {
         tabs = [tab("2", "Examples/ws1")];
         expect(service.isAssetOpened(dashFolder(), ctx)).toBe(false);
         expect(service.containsOpenedLibraryAssets(dashFolder(), ctx)).toEqual([]);
      });

      it("should not reach an open dashboard from a worksheet folder", () => {
         tabs = [tab("128", "Examples/db1")];
         expect(service.isAssetOpened(entry(AssetType.FOLDER, "Examples", true), ctx)).toBe(false);
         expect(service.containsOpenedLibraryAssets(entry(AssetType.FOLDER, "Examples", true), ctx))
            .toEqual([]);
      });

      it("should still reach the open dashboards of a dashboard folder and the worksheets of a worksheet folder", () => {
         tabs = [tab("128", "Examples/db1"), tab("2", "Examples/ws1")];
         expect(service.containsOpenedLibraryAssets(dashFolder(), ctx)).toEqual([tabs[0]]);
         expect(service.containsOpenedLibraryAssets(entry(AssetType.FOLDER, "Examples", true), ctx))
            .toEqual([tabs[1]]);
      });

      it("should not refuse the rename of a dashboard folder for an open worksheet of that name", () => {
         tabs = [tab("2", "Examples/ws1")];
         expect(service.renameAsset(dashFolder(), "x", ctx)).toBe(true);
         expect(message).not.toHaveBeenCalled();
         tabs = [tab("128", "Examples/db1")];
         expect(service.renameAsset(dashFolder(), "x", ctx)).toBe(false);
      });

      it("should not close an open worksheet when a dashboard folder is deleted, and the reverse", async () => {
         vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         tabs = [tab("2", "Examples/ws1"), tab("128", "Examples/db1")];
         service.deleteAssets([dashFolder()], ctx);
         await vi.waitFor(() => expect(model.sendModel).toHaveBeenCalledTimes(1));
         expect(closed).toEqual([tabs[1]]);
         closed.length = 0;
         service.deleteAssets([entry(AssetType.FOLDER, "Examples", true)], ctx);
         await vi.waitFor(() => expect(model.sendModel).toHaveBeenCalledTimes(2));
         expect(closed).toEqual([tabs[0]]);
      });
   });

   describe("rename", () => {
      it("should refuse an open worksheet or a folder with one in the message line, sending nothing", () => {
         tabs = [tab("2", "Examples/ws")];

         expect(service.renameAsset(entry(AssetType.WORKSHEET, "Examples/ws"), "x", ctx)).toBe(false);
         expect(message).toHaveBeenLastCalledWith("_#(js:common.tree.renameForbidden)");
         expect(service.renameAsset(entry(AssetType.FOLDER, "Examples", true), "x", ctx)).toBe(false);
         expect(message).toHaveBeenCalledTimes(2);
         expect(model.sendModel).not.toHaveBeenCalled();
      });

      it("should refuse an open script with its own text", () => {
         tabs = [tab("2", "lib/script")];
         const script = entry(<AssetType> "SCRIPT", "lib/script");
         script.identifier = tabs[0].asset.id;
         service.renameAsset(script, "x", ctx);
         expect(message).toHaveBeenCalledWith("_#(js:repository.tree.renameForbidden)");
      });

      it("should send the rename and close the Info tab of a worksheet that was renamed", () => {
         const started = vi.fn();
         const done = vi.fn();
         const ws = entry(AssetType.WORKSHEET, "Examples/ws");

         expect(service.renameAsset(ws, "new", ctx, { start: started, done })).toBe(true);
         expect(started).toHaveBeenCalled();
         expect(model.sendModel).toHaveBeenCalledTimes(1);
         expect(model.sendModel.mock.calls[0][0]).toBe("../api/composer/asset-tree/rename-asset");
         expect(editors.closeInfoFor).toHaveBeenCalledWith("Examples/ws");
         expect(done).toHaveBeenCalled();
      });

      it("should show the server's text and report a failure", () => {
         model.sendModel.mockReturnValue(of({ body: { type: "ERROR", message: "no way" } }));
         const failed = vi.fn();
         service.renameAsset(entry(AssetType.WORKSHEET, "ws"), "x", ctx, { failed });
         expect(message).toHaveBeenCalledWith("no way");
         expect(failed).toHaveBeenCalled();
      });
   });

   describe("delete", () => {
      it("should ask the one-row text, close the tabs of the deleted items, then ask the server", async () => {
         tabs = [tab("2", "Examples/ws"), tab("2", "other")];
         const confirm = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         const order: string[] = [];
         ctx.closeTab = t => { closed.push(t); order.push("close"); };
         model.sendModel.mockImplementation(() => { order.push("send"); return of({ body: null }); });

         service.deleteAssets([entry(AssetType.WORKSHEET, "Examples/ws")], ctx);
         await vi.waitFor(() => expect(model.sendModel).toHaveBeenCalled());

         expect(confirm.mock.calls[0][2]).toBe("_#(js:common.tree.deleteSelected)");
         expect(closed).toEqual([tabs[0]]);
         expect(order).toEqual(["close", "send"]);
         expect(model.sendModel.mock.calls[0][0]).toBe("../api/composer/asset-tree/remove-asset");
         expect(editors.closeInfoFor).toHaveBeenCalledWith("Examples/ws");
      });

      it("should ask the folder text when a folder is deleted", async () => {
         const confirm = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("cancel");
         service.deleteAssets([entry(AssetType.FOLDER, "Examples", true)], ctx);
         await vi.waitFor(() => expect(confirm).toHaveBeenCalled());
         expect(confirm.mock.calls[0][2]).toBe("_#(js:common.tree.removeFolder)");
      });

      it("should change nothing on Cancel", async () => {
         tabs = [tab("2", "ws")];
         const confirm = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("cancel");
         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx);
         await vi.waitFor(() => expect(confirm).toHaveBeenCalled());
         await Promise.resolve();
         expect(closed).toEqual([]);
         expect(model.sendModel).not.toHaveBeenCalled();
         expect(editors.closeInfoFor).not.toHaveBeenCalled();
      });

      it("should show the server's confirmation and delete only on OK", async () => {
         const confirm = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         model.sendModel.mockImplementation((_uri: string, event: any) =>
            of({ body: event.confirmed ? null : { type: "CONFIRM", message: "used by other assets" } }));

         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx);
         await vi.waitFor(() => expect(model.sendModel).toHaveBeenCalledTimes(2));

         // the first box is the delete question, the second the server's text
         expect(confirm.mock.calls[1][2]).toBe("used by other assets");
         expect((<any> model.sendModel.mock.calls[1][1]).confirmed).toBe(true);
         expect((<any> model.sendModel.mock.calls[0][1]).confirmed).toBe(false);
      });

      it("should not delete when the server's confirmation is cancelled", async () => {
         const confirm = vi.spyOn(ComponentTool, "showMessageDialog")
            .mockResolvedValueOnce("ok").mockResolvedValue("cancel");
         model.sendModel.mockReturnValue(of({ body: { type: "CONFIRM", message: "used" } }));

         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx);
         await vi.waitFor(() => expect(confirm).toHaveBeenCalledTimes(2));
         await Promise.resolve();
         expect(model.sendModel).toHaveBeenCalledTimes(1);
      });
   });

   describe("delete answers (I3)", () => {
      it("should report deleted only after the server answered with no message", async () => {
         vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         const answer = new Subject<any>();
         model.sendModel.mockReturnValue(answer);
         const after = vi.fn();

         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx, after);
         await vi.waitFor(() => expect(model.sendModel).toHaveBeenCalled());
         expect(after).not.toHaveBeenCalled();

         answer.next({ body: null });
         expect(after).toHaveBeenCalledTimes(1);
         expect(after).toHaveBeenCalledWith(true);
      });

      it("should report not deleted when the server refuses, and show its text", async () => {
         vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         model.sendModel.mockReturnValue(of({ body: { type: "ERROR", message: "no way" } }));
         const after = vi.fn();

         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx, after);
         await vi.waitFor(() => expect(after).toHaveBeenCalled());
         expect(after).toHaveBeenCalledWith(false);
         expect(message).toHaveBeenCalledWith("no way");
      });

      it("should report not deleted when the user cancels the server's confirmation", async () => {
         vi.spyOn(ComponentTool, "showMessageDialog")
            .mockResolvedValueOnce("ok").mockResolvedValue("cancel");
         model.sendModel.mockReturnValue(of({ body: { type: "CONFIRM", message: "used" } }));
         const after = vi.fn();

         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx, after);
         await vi.waitFor(() => expect(after).toHaveBeenCalled());
         expect(after).toHaveBeenCalledTimes(1);
         expect(after).toHaveBeenCalledWith(false);
      });

      it("should report deleted after the confirmation is accepted and the second request passes", async () => {
         vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         model.sendModel.mockReturnValueOnce(of({ body: { type: "CONFIRM", message: "used" } }))
            .mockReturnValue(of({ body: null }));
         const after = vi.fn();

         service.deleteAssets([entry(AssetType.WORKSHEET, "ws")], ctx, after);
         await vi.waitFor(() => expect(after).toHaveBeenCalled());
         expect(after).toHaveBeenCalledTimes(1);
         expect(after).toHaveBeenCalledWith(true);
      });

      it("should wait for every request and report once", async () => {
         vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
         const a = new Subject<any>();
         const b = new Subject<any>();
         model.sendModel.mockReturnValueOnce(a).mockReturnValueOnce(b);
         const after = vi.fn();

         service.deleteAssets([entry(AssetType.WORKSHEET, "a"), entry(AssetType.WORKSHEET, "b")], ctx,
            after);
         await vi.waitFor(() => expect(model.sendModel).toHaveBeenCalledTimes(2));
         a.next({ body: { type: "ERROR", message: "no" } });
         expect(after).not.toHaveBeenCalled();
         b.next({ body: null });
         expect(after).toHaveBeenCalledTimes(1);
         expect(after).toHaveBeenCalledWith(true);
      });
   });

   describe("add folder and move", () => {
      it("should send the tree's add-folder call", () => {
         service.sendAddFolderEvent(entry(AssetType.FOLDER, "/", true), "New", ctx);
         expect(model.sendModel.mock.calls[0][0]).toBe("../api/composer/asset-tree/add-folder");
      });

      it("should send the change-asset call and report the answer", () => {
         const answered = vi.fn();
         service.dispatchChangeAssetEvent(entry(AssetType.FOLDER, "Target", true),
            [entry(AssetType.WORKSHEET, "ws")], ctx, { answered });
         expect(model.sendModel.mock.calls[0][0]).toBe("../api/composer/asset-tree/change-asset");
         expect(answered).toHaveBeenCalled();
      });
   });

   describe("the Library rows of step 4 (T7)", () => {
      function scriptTab(path: string, label: string): ComposerTabModel {
         return new ComposerTabModel(<any> "script",
            <any> { id: "16^1048576^__NULL__^" + path + "^host-org", label });
      }

      it("F4 should rewrite the id of a script tab that lacks the folder, once", () => {
         const bare = scriptTab("f1", "f1");
         const done = scriptTab("Script Function/f2", "f2");
         const other = new ComposerTabModel(<any> "worksheet", <any> { id: "1^2^__NULL__^f1^host-org", label: "f1" });
         tabs = [bare, done, other];

         service.rewriteScriptTabIds(ctx);
         service.rewriteScriptTabIds(ctx);

         expect(bare.asset.id).toBe("16^1048576^__NULL__^Script Function/f1^host-org");
         expect(done.asset.id).toBe("16^1048576^__NULL__^Script Function/f2^host-org");
         expect(other.asset.id).toBe("1^2^__NULL__^f1^host-org");
      });

      it("E1 should leave a script id with the listing's folder (Scripts/x) alone and find the script open", () => {
         const listed = scriptTab("Scripts/f1", "f1");
         tabs = [listed];
         service.rewriteScriptTabIds(ctx);
         expect(listed.asset.id).toBe("16^1048576^__NULL__^Scripts/f1^host-org");

         // the entry as the server lists it, the tab under either folder
         const script: AssetEntry = { ...entry(<AssetType> "SCRIPT", "Scripts/f1"), scope: 16,
            identifier: "16^1048576^__NULL__^Scripts/f1^host-org" };
         expect(service.isAssetOpened(script, ctx)).toBe(true);
         tabs = [scriptTab("Script Function/f1", "f1")];
         expect(service.isAssetOpened(script, ctx)).toBe(true);
         tabs = [scriptTab("Script Function/f2", "f2")];
         expect(service.isAssetOpened(script, ctx)).toBe(false);
      });

      it("F4 should not fail when the context lists no tabs", () => {
         expect(() => service.rewriteScriptTabIds({ ...ctx, openTabs: () => null })).not.toThrow();
      });

      it("F1 should refuse an open style with the common text and an open script with its own", () => {
         const style: AssetEntry = { ...entry(AssetType.WORKSHEET, "Table Style/Blue/s1"),
            scope: 16, type: <AssetType> "TABLE_STYLE",
            identifier: "16^524288^__NULL__^Table Style/Blue/s1^host-org" };
         tabs = [new ComposerTabModel(<any> "tableStyle", <any> { id: style.identifier, label: "s1" })];
         expect(service.renameRefusal(style, ctx)).toBe("_#(js:common.tree.renameForbidden)");

         const script: AssetEntry = { ...style, type: <AssetType> "SCRIPT",
            path: "Script Function/f1", identifier: "16^1048576^__NULL__^Script Function/f1^host-org" };
         tabs = [scriptTab("Script Function/f1", "f1")];
         expect(service.renameRefusal(script, ctx)).toBe("_#(js:repository.tree.renameForbidden)");
         tabs = [];
         expect(service.renameRefusal(script, ctx)).toBeNull();
      });

      it("F2 should find the open styles of the folder Blue and not those of Blue2", () => {
         const folder: AssetEntry = { ...entry(AssetType.FOLDER, "Table Style/Blue", true), scope: 16,
            type: <AssetType> "TABLE_STYLE_FOLDER",
            identifier: "16^524289^__NULL__^Table Style/Blue^host-org" };
         const inside = new ComposerTabModel(<any> "tableStyle",
            <any> { id: "16^524288^__NULL__^Table Style/Blue/s1^host-org", label: "s1" });
         const beside = new ComposerTabModel(<any> "tableStyle",
            <any> { id: "16^524288^__NULL__^Table Style/Blue2/s2^host-org", label: "s2" });
         tabs = [inside, beside];

         expect(service.containsOpenedLibraryAssets(folder, ctx)).toEqual([inside]);
         expect(service.isAssetOpened(folder, ctx)).toBe(true);
         tabs = [beside];
         expect(service.isAssetOpened(folder, ctx)).toBe(false);
      });

      it("E5 should send the new folder under the parent as listed, with its properties", () => {
         const parent: AssetEntry = { ...entry(AssetType.FOLDER, "Table Style/Blue", true), scope: 16,
            type: <AssetType> "TABLE_STYLE_FOLDER", properties: { folder: "Blue" },
            identifier: "16^524289^__NULL__^Table Style/Blue^host-org" };

         service.sendAddFolderEvent(parent, "Inner", ctx);

         const event = model.sendModel.mock.calls[0][1];
         expect(event.name).toBe("Inner");
         expect(event.parent.properties).toEqual({ folder: "Blue" });
         expect(event.parent.identifier).toBe(parent.identifier);
      });
   });
});
