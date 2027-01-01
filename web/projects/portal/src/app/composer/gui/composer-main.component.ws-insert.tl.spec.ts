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
 * Bug #86265: which worksheets get the Assets and Insert tabs in the left panel. Criterion ids are
 * those of criteria.md.
 */

import { NgIf } from "@angular/common";
import { Viewsheet } from "../data/vs/viewsheet";
import { Worksheet } from "../data/ws/worksheet";
import { SidebarTab } from "./composer-main.component";
import { ComposerTabModel } from "./composer-tab-model";
import { makeMocks, renderComponent } from "./composer-main.spec-helpers";

beforeEach(() => {
   document.body.classList.add("viz-shell");
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   document.documentElement.classList.remove("custom-theme");
   vi.restoreAllMocks();
});

function worksheet(composite = false, id = 1): Worksheet {
   const ws = new Worksheet();
   ws.localId = id;
   ws.runtimeId = "ws" + id;
   ws.isCompositeView = () => composite;
   return ws;
}

async function open(sheet: Worksheet) {
   const result = await renderComponent({ deployed: false }, makeMocks(), [NgIf]);
   result.comp.onFocusedSheetChanged(sheet, true);
   result.fixture.detectChanges();
   const root = result.fixture.nativeElement as HTMLElement;
   const bar = () => root.querySelector<HTMLUListElement>("ul.composer-bottom-tabs");

   return {
      ...result, root, bar,
      tabs: () => Array.from(bar().querySelectorAll("li.nav-item:not(.nav-disabled) > a.nav-link")),
      insert: () => root.querySelector("ws-insert-pane"),
   };
}

describe("ComposerMain - worksheet Insert tab", () => {
   it("1.a/D1: a worksheet shows Assets and Insert with Insert selected", async () => {
      const { bar, tabs, insert, root } = await open(worksheet());

      expect(bar().hidden).toBe(false);
      expect(tabs().map(a => a.textContent.trim())).toEqual(["_#(Assets)", "_#(Insert)"]);
      expect(tabs().map(a => a.getAttribute("aria-selected"))).toEqual(["false", "true"]);
      expect(tabs().map(a => a.getAttribute("tabindex"))).toEqual(["-1", "0"]);
      expect(insert()).not.toBeNull();
      // the dashboard toolbox is not drawn under it
      expect((root.querySelector("composer-toolbox-pane") as any).inactive).toBe(true);
   });

   it("1.d: the Assets tab hides the rows", async () => {
      const { comp, fixture, insert } = await open(worksheet());

      comp.onTabClick(SidebarTab.ASSET_TREE);
      fixture.detectChanges();

      expect(insert()).toBeNull();
   });

   it("1.c: switching from a page tab or a dashboard selects Insert again", async () => {
      const ws = worksheet();
      const { comp, fixture, insert } = await open(ws);

      comp.onTabClick(SidebarTab.ASSET_TREE);
      comp.onFocusedSheetChanged(Object.assign(new Viewsheet(), { runtimeId: "vs1" }), true);
      comp.onFocusedSheetChanged(ws, true);
      fixture.detectChanges();

      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
      expect(insert()).not.toBeNull();
   });

   it("5.a: the join or concatenation view keeps its own sidebar and no tabs", async () => {
      const { comp, bar, insert } = await open(worksheet(true));

      expect(comp.selectedTab).toBe(SidebarTab.WORKSHEET_COMPOSITE_TABLE_SIDEBAR);
      expect(bar().hidden).toBe(true);
      expect(insert()).toBeNull();
   });

   it("5.a/1.c: leaving that view brings the tabs back on Insert", async () => {
      const ws = worksheet(true);
      const { comp, fixture, bar, insert } = await open(ws);

      ws.isCompositeView = () => false;
      comp.worksheetCompositionChanged(ws);
      fixture.detectChanges();

      expect(bar().hidden).toBe(false);
      expect(insert()).not.toBeNull();
   });

   const unchanged: [string, () => void][] = [
      ["11.a Classic", () => document.body.classList.remove("viz-shell")],
      ["11.b custom theme", () => document.documentElement.classList.add("custom-theme")],
   ];

   for(const [name, look] of unchanged) {
      it(`${name}: the asset tree only, no tabs`, async () => {
         look();
         const { comp, bar, insert } = await open(worksheet());

         expect(comp.selectedTab).toBe(SidebarTab.ASSET_TREE);
         expect(bar().hidden).toBe(true);
         expect(insert()).toBeNull();
      });
   }

   it("11.f: the deployed composer has no Insert rows", async () => {
      // no render: the deployed panel keeps the Format pane on, which expects a dashboard
      const { comp } = await renderComponent({ deployed: true }, makeMocks(), [NgIf]);

      comp.onFocusedSheetChanged(worksheet(), true);

      expect(comp.selectedTab).toBe(SidebarTab.ASSET_TREE);
      expect(comp.worksheetInsertShown).toBe(false);
   });

   it("1.a: viz-shell arriving after the worksheet opened still shows Insert", async () => {
      document.body.classList.remove("viz-shell");
      const { comp, fixture, insert } = await open(worksheet());

      document.body.classList.add("viz-shell");
      fixture.detectChanges();

      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
      expect(insert()).not.toBeNull();
   });

   it("hint: the Insert tab adds only in the modern, non-deployed composer with the panel open", async () => {
      const { comp } = await open(worksheet());
      expect(comp.addFromInsertTab).toBe(true);

      comp.splitPaneCollapsed = true;
      expect(comp.addFromInsertTab).toBe(false);
      comp.splitPaneCollapsed = false;

      document.documentElement.classList.add("custom-theme");
      expect(comp.addFromInsertTab).toBe(false);
      document.documentElement.classList.remove("custom-theme");

      document.body.classList.remove("viz-shell");
      expect(comp.addFromInsertTab).toBe(false);
      document.body.classList.add("viz-shell");

      vi.spyOn(comp, "wizComposer", "get").mockReturnValue(true);
      expect(comp.addFromInsertTab).toBe(false);
   });

   it("hint: the deployed composer keeps today's text", async () => {
      const { comp } = await renderComponent({ deployed: true }, makeMocks(), [NgIf]);

      expect(comp.addFromInsertTab).toBe(false);
   });
});

describe("ComposerMain - the chosen tab of an open worksheet (row 1.e)", () => {
   // a worksheet open in a tab, with Assets chosen
   async function onAssets() {
      const ws = worksheet();
      const result = await open(ws);
      result.comp.sheets.push(ws);
      result.comp.openedTabs.push(new ComposerTabModel("worksheet", ws));
      result.comp.onTabClick(SidebarTab.ASSET_TREE);
      result.fixture.detectChanges();

      return { ...result, ws };
   }

   it("1.e: an update of the same worksheet (drop, move, Undo, save) keeps Assets", async () => {
      const { comp, fixture, insert, ws } = await onAssets();
      const update = new Worksheet(ws);
      update.runtimeId = "ws1-saved";

      comp.updateSheet([ws, update]);
      fixture.detectChanges();

      expect(comp.focusedSheet).toBe(update);
      expect(comp.selectedTab).toBe(SidebarTab.ASSET_TREE);
      expect(insert()).toBeNull();
   });

   it("1.e: navigating to the worksheet already shown (another tab closed) keeps Assets", async () => {
      const { comp, ws } = await onAssets();

      comp.onFocusedSheetChanged(ws, true);

      expect(comp.selectedTab).toBe(SidebarTab.ASSET_TREE);
   });

   it("1.e: an update leaves Insert selected when Insert was chosen", async () => {
      const { comp, ws } = await onAssets();
      comp.onTabClick(SidebarTab.TOOLBOX);

      comp.updateSheet([ws, new Worksheet(ws)]);

      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
   });

   it("1.c: switching to another worksheet and back selects Insert", async () => {
      const { comp, ws } = await onAssets();

      comp.onFocusedSheetChanged(worksheet(false, 2));
      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);

      comp.onTabClick(SidebarTab.ASSET_TREE);
      comp.onFocusedSheetChanged(ws);
      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
   });

   it("1.c: returning from a page tab selects Insert", async () => {
      const { comp, ws } = await onAssets();

      comp.onFocusedLibraryAssetChanged(<any> { type: "rootPage", id: "root-page:worksheet" }, true);
      comp.focusedSheet = null;
      comp.onFocusedSheetChanged(ws);

      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
   });

   it("5.a/1.c: leaving the join view selects Insert, and an update inside it keeps its sidebar", async () => {
      const { comp, ws } = await onAssets();
      ws.isCompositeView = () => true;
      comp.worksheetCompositionChanged(ws);
      comp.onFocusedSheetChanged(ws, true);
      expect(comp.selectedTab).toBe(SidebarTab.WORKSHEET_COMPOSITE_TABLE_SIDEBAR);

      ws.isCompositeView = () => false;
      comp.worksheetCompositionChanged(ws);

      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
   });
});

describe("ComposerMain - no tab left over from a library editor", () => {
   const editors: [string, string][] = [["script", "a script"], ["tableStyle", "a table style"]];

   for(const [type, name] of editors) {
      it(`1.a-1.c: a worksheet focused after ${name} tab shows Assets and Insert only`, async () => {
         const { comp, fixture } = await renderComponent({ deployed: false }, makeMocks(), [NgIf]);
         comp.onFocusedLibraryAssetChanged(<any> { type, id: "lib" }, true);

         comp.focusedSheet = null;
         comp.onFocusedSheetChanged(worksheet(), true);
         fixture.detectChanges();
         const tabs = fixture.nativeElement.querySelectorAll(
            "ul.composer-bottom-tabs li.nav-item:not(.nav-disabled) > a.nav-link");

         expect(Array.from<HTMLElement>(tabs).map(a => a.textContent.trim()))
            .toEqual(["_#(Assets)", "_#(Insert)"]);
      });
   }
});
