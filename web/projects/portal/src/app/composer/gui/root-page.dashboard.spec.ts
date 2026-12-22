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
 * Bug #84831 step 3: the Save As folder of a new sheet opened from a root page (criteria
 * F1-F6, N1, N2), the title focus of the keyboard open (E5, B1), the Dashboard root tab and its
 * highlight (A6-A8, G2), and the message keys (J1).
 */
import { readFileSync } from "fs";
import { resolve } from "path";
import { fileURLToPath } from "url";
import { of } from "rxjs";
import { vi } from "vitest";
import { AssetEntry } from "../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../shared/data/asset-type";
import { ROOT_PAGES, RootPageAsset, rootPageId, rootPageKindOf } from "../data/root-page-asset";
import { Worksheet } from "../data/ws/worksheet";
import { VsWizardEditModes } from "../../vs-wizard/model/vs-wizard-edit-modes";
import { ComposerMainComponent } from "./composer-main.component";
import { ComposerTabModel } from "./composer-tab-model";
import { SheetTabSelectorComponent } from "./tab-selector/sheet-tab-selector.component";
import { DASHBOARD_PROFILE } from "./datasources-manager/dashboard-strategy";

const here = fileURLToPath(import.meta.url);
const source = (relative: string) => readFileSync(resolve(here, "..", relative), "utf8");
const proto = ComposerMainComponent.prototype as any;

function folder(path: string, scope = 1): AssetEntry {
   return { scope, type: AssetType.REPOSITORY_FOLDER, path, user: null, alias: null, properties: {},
      organization: null, folder: true,
      identifier: scope + "^4097^__NULL__^" + path } as AssetEntry;
}

describe("the Dashboard root page tab", () => {
   it("should have the id root-page:dashboard and the shared viewsheet icon", () => {
      const asset = new RootPageAsset("dashboard");
      expect(asset.type).toBe("rootPage");
      expect(asset.id).toBe("root-page:dashboard");
      expect(rootPageKindOf(asset.id)).toBe("dashboard");
      expect(rootPageId("dashboard")).toBe("root-page:dashboard");
      expect(asset.label).toBe("_#(js:Dashboards)");
      expect(ROOT_PAGES.dashboard.iconClass).toBe("shared-viewsheet-icon");
   });

   it("should label the tab and take its icon from the root page", () => {
      const asset = new RootPageAsset("dashboard");
      const model = new ComposerTabModel(asset.type, asset);
      const selector = SheetTabSelectorComponent.prototype as any;
      expect(selector.getTabClass.call({}, model)).toBe("rootPage");
      expect(selector.getLabel.call({}, model)).toBe("_#(js:Dashboards)");
      expect(selector.rootPageIcon.call({}, model)).toBe("shared-viewsheet-icon");
      expect(source("tab-selector/sheet-tab-selector.component.html"))
         .toContain("[class.shared-viewsheet-icon]=\"rootPageIcon(_tab) === 'shared-viewsheet-icon'\"");
   });

   it("should find the tab and focus it by id, the worksheet tab staying apart", () => {
      const dashboard = new ComposerTabModel("rootPage", new RootPageAsset("dashboard"));
      const worksheet = new ComposerTabModel("rootPage", new RootPageAsset("worksheet"));
      const self: any = { openedTabs: [worksheet, dashboard] };
      expect(proto.findRootPageTab.call(self, "dashboard")).toBe(dashboard);
      const get = Object.getOwnPropertyDescriptor(ComposerMainComponent.prototype, "focusedPageId").get;
      expect(get.call({ focusedTab: dashboard })).toBe("root-page:dashboard");
      expect(get.call({ focusedTab: worksheet })).toBe("root-page:worksheet");
   });

   it("should host the page in the composer template and ask for the title focus from the pane", () => {
      const html = source("composer-main.component.html");
      expect(html).toMatch(/<dashboard-root-page\s+\*ngIf="_tab\.type === 'rootPage' && _tab\.asset\.id === 'root-page:dashboard'"/);
      expect(html).toContain("[createAllowed]=\"viewsheetPermission !== false\"");
      expect(html).toContain("(onFocusPageHeading)=\"focusPageHeading($event)\"");
   });

   it("should highlight the Dashboard root only, under its own open-state class (G2)", () => {
      const rule = "[data-tree-node-data^=\"1^4097^__NULL__^/^\"]";
      const ids: Record<string, string> = {
         root: "1^4097^__NULL__^/^host-org", folder: "1^4097^__NULL__^Examples^host-org",
         priv: "4^4097^anonymous~;~host-org^/^host-org", worksheet: "1^1^__NULL__^/^host-org"
      };
      document.body.innerHTML = Object.entries(ids).map(([name, id]) =>
         `<div class="tree-node" id="${name}" data-tree-node-data="${id}"></div>`).join("");
      expect(Array.from(document.querySelectorAll(".tree-node" + rule)).map(e => e.id)).toEqual(["root"]);
      document.body.innerHTML = "";
      expect(source("asset-pane/asset-tree-pane.component.scss"))
         .toContain(".root-page-dashboard-open .tree-node" + rule);
      expect(source("asset-pane/asset-tree-pane.component.html"))
         .toContain("[class.root-page-dashboard-open]=\"focusedPage === 'root-page:dashboard'\"");
   });
});

describe("the Save As folder of a new sheet", () => {
   function self(exists: boolean, extra: any = {}): any {
      return { newSheetFolder: null, assetFolderService: { exists: vi.fn().mockReturnValue(of(exists)) },
         ...extra };
   }

   it("F1 should propose the folder of a new sheet while it exists and run the dialog after", () => {
      const host = self(true);
      const sheet: any = { newSheet: true, saveFolder: folder("Examples") };
      const open = vi.fn(() => expect(host.newSheetFolder.path).toBe("Examples"));
      proto.withSaveFolder.call(host, sheet, open);
      expect(host.assetFolderService.exists).toHaveBeenCalledWith(sheet.saveFolder);
      expect(open).toHaveBeenCalledTimes(1);
   });

   it("F4 should fall back to today's default when the folder was deleted", () => {
      const host = self(false);
      const open = vi.fn(() => expect(host.newSheetFolder).toBeNull());
      proto.withSaveFolder.call(host, { newSheet: true, saveFolder: folder("Gone") } as any, open);
      expect(open).toHaveBeenCalledTimes(1);
   });

   it("F3 should leave a sheet that is not new, or has no folder, to the default", () => {
      const host = self(true);
      const open = vi.fn();
      proto.withSaveFolder.call(host, { newSheet: false, saveFolder: folder("Examples") } as any, open);
      proto.withSaveFolder.call(host, { newSheet: true, saveFolder: null } as any, open);
      expect(open).toHaveBeenCalledTimes(2);
      expect(host.assetFolderService.exists).not.toHaveBeenCalled();
      expect(host.newSheetFolder).toBeNull();
   });

   it("N2 should let the folder of the sheet win over the sticky folder, and leave the sticky one alone", () => {
      const get = Object.getOwnPropertyDescriptor(ComposerMainComponent.prototype, "defaultSaveToFolder").get;
      const defaultFolder = folder("/");
      const sticky = "1^4097^__NULL__^Sticky^host-org";
      expect(get.call({ newSheetFolder: folder("Examples"), saveToFolderId: sticky, defaultFolder }).path)
         .toBe("Examples");
      expect(get.call({ newSheetFolder: null, saveToFolderId: sticky, defaultFolder }).path).toBe("Sticky");
      expect(get.call({ newSheetFolder: null, saveToFolderId: null, defaultFolder })).toBe(defaultFolder);
   });

   it("F5 should keep a sheet without an opening folder with no save folder, and copy it when copying", () => {
      expect(new Worksheet().saveFolder).toBeFalsy();
      const sheet = new Worksheet();
      sheet.saveFolder = folder("Examples");
      expect(new Worksheet(sheet).saveFolder?.path).toBe("Examples");
   });

   it("N1 should carry the folder through the wizard route to the sheet created at goToFullEditor", () => {
      const ts = source("composer-main.component.ts");
      expect(ts).toContain("this.wizardFolder = folder ?? null;");
      expect(ts).toContain("vs.saveFolder = vs.newSheet ? this.wizardFolder : null;");
   });
});

describe("the Save As dialogs of a new sheet (step 3 review I3)", () => {
   const flush = () => new Promise<void>(resolve => setTimeout(resolve));

   /** A composer-main stand-in with the members the two Save As methods use. */
   function host(exists: boolean, result: Promise<any>) {
      const seen: { folder: AssetEntry, before: boolean }[] = [];
      const open = vi.fn(() => {
         seen.push({ folder: self.defaultSaveToFolder, before: self.exists.mock.calls.length > 0 });
         return { result };
      });
      const self: any = {
         newSheetFolder: null, saveToFolderId: null, defaultFolder: folder("/"),
         exists: vi.fn().mockReturnValue(of(exists)),
         modalService: { open }, saveWorksheetDialog: {}, saveViewsheetDialog: {}, wsWizard: true,
         processSaveWorksheet: vi.fn(), closeTestDriveWorksheet: vi.fn(), gettingStartedService: {},
         modelService: { getModel: vi.fn().mockReturnValue(of({ any: "model" })) },
         designSaved: false, closeOnComplete: false
      };
      self.assetFolderService = { exists: self.exists };
      self.withSaveFolder = proto.withSaveFolder;
      Object.defineProperty(self, "defaultSaveToFolder", {
         get: Object.getOwnPropertyDescriptor(ComposerMainComponent.prototype, "defaultSaveToFolder").get
      });
      return { self, open, seen };
   }

   function newWorksheet(path: string | null): any {
      return { id: "1^2^__NULL__^Untitled-1^host-org", newSheet: true,
         saveFolder: path ? folder(path) : null, runtimeId: "r1" };
   }

   it("should open the worksheet dialog after the folder check, with the folder proposed, and clear it on commit", async () => {
      const { self, open, seen } = host(true, Promise.resolve({ name: "x" }));
      proto.saveWorksheetAs0.call(self, newWorksheet("Examples"), false, false);
      await flush();
      expect(open).toHaveBeenCalledTimes(1);
      expect(seen[0].before).toBe(true);
      expect(seen[0].folder.path).toBe("Examples");
      expect(self.newSheetFolder).toBeNull();
      expect(self.processSaveWorksheet).toHaveBeenCalledTimes(1);
   });

   it("should clear the carried folder when the worksheet dialog is dismissed", async () => {
      const { self, open } = host(true, Promise.reject("dismissed"));
      proto.saveWorksheetAs0.call(self, newWorksheet("Examples"), false, false);
      await flush();
      expect(open).toHaveBeenCalledTimes(1);
      expect(self.newSheetFolder).toBeNull();
      expect(self.closeTestDriveWorksheet).toHaveBeenCalledTimes(1);
   });

   it("should propose today's default when the folder was deleted before Save As", async () => {
      const { self, seen } = host(false, Promise.resolve({ name: "x" }));
      proto.saveWorksheetAs0.call(self, newWorksheet("Gone"), false, false);
      await flush();
      expect(seen[0].folder).toBe(self.defaultFolder);
   });

   it("should propose today's default for a worksheet opened with no folder, and ask no server", async () => {
      const { self, seen } = host(true, Promise.resolve({ name: "x" }));
      proto.saveWorksheetAs0.call(self, newWorksheet(null), false, false);
      await flush();
      expect(seen[0].folder).toBe(self.defaultFolder);
      expect(self.exists).not.toHaveBeenCalled();
   });

   function newViewsheet(path: string | null): any {
      return { id: "1^128^__NULL__^Untitled-1^host-org", newSheet: true, saveFolder: path ? folder(path) : null,
         runtimeId: "r1", onSave: vi.fn(), gettingStarted: false,
         socketConnection: { sendEvent: vi.fn() } };
   }

   it("should open the dashboard dialog after the check with the folder, and clear it on commit", async () => {
      const { self, open, seen } = host(true, Promise.resolve({ name: "x" }));
      const sheet = newViewsheet("Examples");
      proto.saveViewsheetAs0.call(self, sheet, false, false);
      await flush();
      expect(open).toHaveBeenCalledTimes(1);
      expect(seen[0].before).toBe(true);
      expect(seen[0].folder.path).toBe("Examples");
      expect(self.newSheetFolder).toBeNull();
      expect(sheet.socketConnection.sendEvent).toHaveBeenCalledTimes(1);
   });

   it("should clear the carried folder when the dashboard dialog is dismissed", async () => {
      const { self } = host(true, Promise.reject("dismissed"));
      const sheet = newViewsheet("Examples");
      proto.saveViewsheetAs0.call(self, sheet, false, false);
      await flush();
      expect(self.newSheetFolder).toBeNull();
      expect(sheet.socketConnection.sendEvent).not.toHaveBeenCalled();
   });
});

describe("the wizard route carries the folder (step 3 review I3, N1)", () => {
   function wizardHost(): any {
      const self: any = {
         wizardFolder: null, wizardModel: {}, wizardEditMode: true, focusedSheet: null,
         fontService: {}, openEditPane: vi.fn(), focusedViewsheet: null,
         gettingStartedService: { isCreateDashboard: () => false }
      };
      return self;
   }

   const event = (editMode: any = 2): any => ({ model: { hiddenNewBlock: false, assetId: "a",
      runtimeId: "r", linkUri: "u", entry: null, objectModel: {}, oinfo: { editMode } } });

   it("should give the sheet created at go-to-full-editor the folder of the new-dashboard dialog, then forget it", () => {
      const self = wizardHost();
      self.wizardFolder = folder("Examples");
      // WIZARD_DASHBOARD is the edit mode of a new dashboard
      const evt = event(VsWizardEditModes.WIZARD_DASHBOARD);
      proto.goToFullEditor.call(self, evt);
      expect(self.focusedSheet.newSheet).toBe(true);
      expect(self.focusedSheet.saveFolder.path).toBe("Examples");
      expect(self.wizardFolder).toBeNull();
   });

   it("F2 should give the sheet the wizard's Done opens the folder of the new-dashboard dialog, through the real open path", () => {
      const self = wizardHost();
      self.sheets = [];
      self.openedTabs = [];
      self.navigateToExisting = vi.fn();
      self.openSheet = proto.openSheet;
      self.openViewsheet = proto.openViewsheet;
      self.openEditPane = vi.fn();
      self.wizardFolder = folder("v3-f1");
      proto.closeWizardPane.call(self, { save: true, model: { editMode: VsWizardEditModes.WIZARD_DASHBOARD,
         assetId: "1^128^__NULL__^Untitled-1^host-org", runtimeId: "r9", objectModel: {}, oinfo: {} } });
      expect(self.sheets.length).toBe(1);
      expect(self.sheets[0].newSheet).toBe(true);
      expect(self.sheets[0].saveFolder.path).toBe("v3-f1");
      expect(self.wizardFolder).toBeNull();

      // and the Save As of that sheet proposes it
      const saveHost: any = { newSheetFolder: null, assetFolderService: { exists: () => of(true) } };
      let proposed: string = null;
      proto.withSaveFolder.call(saveHost, self.sheets[0], () => proposed = saveHost.newSheetFolder.path);
      expect(proposed).toBe("v3-f1");
   });

   it("should give a sheet that is not a new dashboard no folder", () => {
      const self = wizardHost();
      self.wizardFolder = folder("Examples");
      proto.goToFullEditor.call(self, event(VsWizardEditModes.VIEWSHEET_PANE));
      expect(self.focusedSheet.saveFolder ?? null).toBeNull();
   });

   it("should forget the folder when the wizard is cancelled or finished", () => {
      const self = wizardHost();
      self.wizardFolder = folder("Examples");
      proto.closeWizardPane.call(self, undefined);
      expect(self.wizardFolder).toBeNull();
      self.wizardFolder = folder("Examples");
      self.openViewsheet = vi.fn();
      self.openEditPane = vi.fn();
      self.sheets = [];
      proto.closeWizardPane.call(self, { save: true, model: { editMode: VsWizardEditModes.WIZARD_DASHBOARD,
         assetId: "a", runtimeId: "r", objectModel: {}, oinfo: {} } });
      expect(self.wizardFolder).toBeNull();
   });
});

describe("the focus of the page title after a keyboard open", () => {
   afterEach(() => {
      document.body.innerHTML = "";
      vi.useRealTimers();
   });

   it.each([
      ["datasources", "data-sources-manager"],
      ["root-page:worksheet", "worksheet-root-page"],
      ["root-page:dashboard", "dashboard-root-page"]
   ])("B1 should give %s the tabindex -1 and the focus on its title", (id, tag) => {
      vi.useFakeTimers();
      document.body.innerHTML = `<div id="host"><${tag}><h2 class="dsm-title">T</h2></${tag}></div>`;
      const title = document.querySelector<HTMLElement>(".dsm-title");
      proto.focusPageHeading.call({ hostElement: { nativeElement: document.getElementById("host") } }, id);
      expect(title.getAttribute("tabindex")).toBeNull();
      vi.runOnlyPendingTimers();
      expect(title.getAttribute("tabindex")).toBe("-1");
      expect(document.activeElement).toBe(title);
   });

   it("should do nothing for a page it does not know", () => {
      vi.useFakeTimers();
      document.body.innerHTML = "<div id=\"host\"><h2 class=\"dsm-title\">T</h2></div>";
      proto.focusPageHeading.call({ hostElement: { nativeElement: document.getElementById("host") } }, "x");
      vi.runAllTimers();
      expect(document.querySelector(".dsm-title").getAttribute("tabindex")).toBeNull();
   });
});

describe("message keys of the Dashboards page", () => {
   const file = resolve(here, "../../../../../../../../core/src/main/resources/inetsoft/util/srinter.properties");
   const lines = readFileSync(file, "utf8").split(/\r?\n/)
      .filter(line => line && !line.startsWith("#") && line.includes("="));
   const keyOf = (line: string) => line.substring(0, line.search(/(?<!\\)=/)).replace(/\\(.)/g, "$1");
   const keys = lines.map(keyOf);

   it("J1 should have an entry for every literal of the dashboard profile, each once", () => {
      const literals = [DASHBOARD_PROFILE.dateHeader, ...Object.values(DASHBOARD_PROFILE.texts)]
         .filter(text => !!text).map(text => text.replace(/^_#\(js:(.*)\)$/, "$1"));
      expect(literals.filter(key => !keys.includes(key))).toEqual([]);

      for(const key of literals) {
         expect(keys.filter(k => k === key).length, key).toBe(1);
      }
   });
});
