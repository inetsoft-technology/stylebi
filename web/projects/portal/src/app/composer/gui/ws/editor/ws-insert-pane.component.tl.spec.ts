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
 * Bug #86265: the worksheet Insert tab. The pane is driven by a real ComposerToolbarComponent, so a
 * row is compared with the Add menu entry it replaces. Criterion ids are those of criteria.md;
 * expected texts, order and dialog options come from the issue and criteria.md.
 */

import "@angular/compiler";
import { TestBed } from "@angular/core/testing";
import { NgbDropdown, NgbDropdownMenu, NgbDropdownToggle, NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { of } from "rxjs";
import { Worksheet } from "../../../data/ws/worksheet";
import { ToolbarGroup } from "../../../../widget/toolbar/toolbar-group/toolbar-group.component";
import { makeMocks, renderComponent } from "../../toolbar/composer-toolbar.spec-helpers";
import { http, HttpResponse } from "msw";
import { server } from "@test-mocks/server";
import { WSInsertPane } from "./ws-insert-pane.component";

const DROPDOWNS = [NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, NgbTooltip, ToolbarGroup];
let savedChannel: PropertyDescriptor | undefined;

beforeAll(() => {
   savedChannel = Object.getOwnPropertyDescriptor(window, "BroadcastChannel");

   if(!(window as any).BroadcastChannel) {
      (window as any).BroadcastChannel = class {
         onmessage: any = null;
         postMessage() {} close() {}
         addEventListener() {} removeEventListener() {}
      };
   }
});

afterAll(() => {
   if(savedChannel) {
      Object.defineProperty(window, "BroadcastChannel", savedChannel);
   }
   else {
      delete (window as any).BroadcastChannel;
   }
});

afterEach(() => {
   vi.restoreAllMocks();
});

const DATABASES = [{ name: "Orders", label: "Orders" }];
const TABULARS = [
   { name: "Rest.JSON", label: "Weather", dataSource: "Weather", exists: true },
   { name: "OData", label: "OData", dataSource: null, exists: false },
];

// Bug #86266: the list's levels come from the asset tree endpoint; these tests look at the rows
// around it, so it answers with no data
beforeEach(() => {
   server.use(http.post("*/api/composer/asset_tree", () =>
      HttpResponse.json({treeNodeModel: {children: []}, parameters: null})));
});

async function setup(init = true, tabulars: any[] = TABULARS) {
   const mocks = makeMocks();
   mocks.modelService.getModel = vi.fn((url: string) => of(
      url.endsWith("databaseDataSources") ? { dataSources: DATABASES } : tabulars)) as any;
   const ws = new Worksheet();
   (ws as any).init = init;
   // Classic (no viz-shell): the toolbar draws the Add menu next to the pane under test
   const toolbar = await renderComponent({ sheet: ws }, mocks, DROPDOWNS);
   toolbar.fixture.detectChanges();
   const load = vi.spyOn(toolbar.comp, "loadDataSources");
   const fixture = TestBed.createComponent(WSInsertPane);
   fixture.componentInstance.toolbar = toolbar.comp;
   fixture.detectChanges();
   const root = fixture.nativeElement as HTMLElement;

   return {
      ...toolbar, mocks, ws, load, root, pane: fixture,
      menu: toolbar.fixture.nativeElement as HTMLElement,
      rows: () => Array.from(root.querySelectorAll<HTMLButtonElement>("button.ws-insert-row")),
   };
}

function text(el: Element): string {
   return el.textContent.replace(/\s+/g, " ").trim();
}

describe("worksheet Insert pane", () => {
   // #86266 D1/D2/D4: the "Query a data source" entries are replaced, tabular queries stay
   it("D2/D3/D4/D5: rows in the issue's order, the four with their second line, then the list", async () => {
      const { root, rows } = await setup();

      expect(rows().map(text)).toEqual([
         "_#(Embedded Table) _#(composer.ws.insert.embeddedTable)",
         "_#(Upload File) _#(composer.ws.insert.uploadFile)",
         "_#(Variable) _#(composer.ws.insert.variable)",
         "_#(Grouping) _#(composer.ws.insert.grouping)",
         "Weather _#(Query)",
      ]);
      const head = root.querySelector("[role=heading]");
      expect(text(head)).toBe("_#(composer.ws.insert.dataHeading)");
      expect(rows()[3].compareDocumentPosition(head) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(head.compareDocumentPosition(rows()[4]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
   });

   it("8.b/8.d/D7: every row is a button, named with its second line, and not draggable", async () => {
      const { rows } = await setup();

      rows().forEach(row => {
         expect(row.type).toBe("button");
         expect(row.draggable).toBe(false);
         expect(row.hasAttribute("tabindex")).toBe(false);
         expect(row.querySelector("i").getAttribute("aria-hidden")).toBe("true");
      });
      expect(rows()[0]).toHaveAccessibleName(
         "_#(Embedded Table) _#(composer.ws.insert.embeddedTable)");
   });

   it("3.a: the query rows are the Add menu's, in its order", async () => {
      const { menu, rows } = await setup();
      const items = Array.from(menu.querySelectorAll(".new-object-dropdown .dropdown-item")).map(text);

      expect(rows().slice(4).map(text)).toEqual(items.slice(5));
   });

   it("3.a: two sources of one type get a row each, named apart by their source", async () => {
      const { rows, menu, comp, fixture } = await setup(true, [
         { name: "Rest.JSON", label: "REST", dataSource: "Weather", exists: true },
         { name: "Rest.JSON", label: "REST", dataSource: "Stocks", exists: true },
      ]);
      const items = Array.from(menu.querySelectorAll(".new-object-dropdown .dropdown-item")).map(text);

      expect(rows().slice(4).map(text)).toEqual(["Weather _#(Query)", "Stocks _#(Query)"]);
      expect(rows().slice(4).map(text)).toEqual(items.slice(5));
      // distinct track keys: a second pane, so the Add menu's own NG0955 warning is not counted
      // (the toolbar fixture is destroyed first, its menu would warn again)
      fixture.destroy();
      const warn = vi.spyOn(console, "warn");
      const second = TestBed.createComponent(WSInsertPane);
      second.componentInstance.toolbar = comp;
      second.detectChanges();

      expect(warn.mock.calls.filter(c => String(c[0]).includes("NG0955"))).toEqual([]);
   });

   it("3.c: the data sources are loaded each time the pane is shown", async () => {
      const { load } = await setup();

      expect(load).toHaveBeenCalledTimes(1);
   });

   // [row, menu entry index, dialog template, dialog options of the Add menu at HEAD]
   const dialogs: [string, number, string, any][] = [
      ["2.a Embedded Table", 0, "embeddedTableDialog", { backdrop: "static" }],
      ["2.b Upload File", 1, "importCsvDialog", { size: "lg", backdrop: "static" }],
      ["2.c Variable", 2, "variableAssemblyDialog", { backdrop: "static" }],
      ["2.d Grouping", 3, "groupingDialog", { size: "lg", backdrop: "static" }],
      ["2.f tabular query", 4, "tabularQueryDialog", { size: "lg", backdrop: "static" }],
   ];

   for(const [name, index, template, options] of dialogs) {
      it(`${name}: the row opens the menu entry's dialog; Cancel closes nothing else`, async () => {
         const { comp, menu, rows, mocks } = await setup();
         const closed = vi.spyOn(comp.closed, "emit");
         const saveAs = vi.spyOn(comp.onSaveWorksheetAs, "emit");

         // the Add menu also has the database query entry, which the pane's rows no longer have
         const entries = menu.querySelectorAll<HTMLButtonElement>(".new-object-dropdown .dropdown-item");
         entries[index > 3 ? index + 1 : index].click();
         rows()[index].click();
         await Promise.resolve();

         const calls = mocks.modalService.open.mock.calls as any[][];
         expect(calls.length).toBe(2);
         expect(calls[1][0]).toBe((comp as any)[template]);
         expect(calls[1][0]).toBe(calls[0][0]);
         expect(calls[1][1]).toEqual(options);
         expect(closed).not.toHaveBeenCalled();
         expect(saveAs).not.toHaveBeenCalled();
      });
   }

   it("2.b: upload starts without the mash-up step", async () => {
      const { comp, rows } = await setup();

      comp.showMashUpData = true;
      rows()[1].click();
      expect(comp.showMashUpData).toBe(false);
   });

   // the database query icons' disabled state is checked in ws-insert-pane.list.tl.spec.ts
   it("3.b: without SQL permission the other rows stay enabled", async () => {
      const { rows, mocks, pane } = await setup();
      mocks.composerToolbarService.sqlEnabled = false;
      pane.detectChanges();

      expect(rows().map(r => r.disabled)).toEqual([false, false, false, false, false]);
   });

   it("4: every row is disabled while the worksheet is not initialised", async () => {
      const { rows, ws, pane } = await setup(false);

      expect(rows().length).toBe(5);
      expect(rows().every(r => r.disabled)).toBe(true);

      (ws as any).init = true;
      pane.detectChanges();

      expect(rows().some(r => r.disabled)).toBe(false);
   });
});
