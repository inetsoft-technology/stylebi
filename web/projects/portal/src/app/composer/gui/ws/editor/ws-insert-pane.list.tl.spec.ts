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
 * Bug #86266: the list of existing data below the Insert tab's create rows. Criterion ids are
 * those of the run's criteria.md; expected texts and order come from the issue.
 */

import "@angular/compiler";
import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { NgbModal, NgbTooltipConfig } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";
import { server } from "@test-mocks/server";
import { DragService } from "../../../../widget/services/drag.service";
import { Worksheet } from "../../../data/ws/worksheet";
import { WSInsertPane } from "./ws-insert-pane.component";

function node(label: string, type: string, path: string, properties: any = {},
              children: any[] = [])
{
   const entry = {identifier: type + ":" + path, type, path, properties};
   return {label, data: entry, dragName: type.toLowerCase(), children, leaf: false};
}

const ORDERS = node("Orders", "DATA_SOURCE", "Examples/Orders", {"datasource.type": "jdbc"});
const EXAMPLES = node("Examples", "DATA_SOURCE_FOLDER", "Examples");
const WEATHER = node("Weather", "DATA_SOURCE", "Weather", {"datasource.type": "Rest.JSON"});
const CUBES = node("Cubes", "FOLDER", "Cubes", {entryName: "cubeRoot"});
const WS_ROOT = node("Global Worksheet", "FOLDER", "/");
const DS_ROOT = node("Data Source", "DATA_SOURCE_FOLDER", "/");
const MODEL = node("Order Model", "LOGIC_MODEL", "Examples/Orders/Order Model");
const ARCHIVED = node("Old Model", "LOGIC_MODEL", "Examples/Orders/Archive/Old Model");
const MODEL_FOLDER = node("Archive", "DATA_MODEL_FOLDER", "Archive", {}, [ARCHIVED]);
const TABLES = node("Tables", "PHYSICAL_FOLDER", "Examples/Orders/TABLE");
const CUSTOMERS = node("CUSTOMERS", "PHYSICAL_TABLE", "Examples/Orders/TABLE/CUSTOMERS");
const ENTITY = node("Customer", "TABLE", "Examples/Orders/Order Model/Customer");
const SALES = node("Sales Explore", "WORKSHEET", "Sales Explore", {"worksheet.type": "0"});
const SELF = node("Mine", "WORKSHEET", "Mine", {"worksheet.type": "0"});
const DASHBOARD = node("Dashboard", "VIEWSHEET", "Dashboard");

const LEVELS: {[id: string]: any[]} = {
   "": [DS_ROOT, WS_ROOT],
   [DS_ROOT.data.identifier]: [EXAMPLES, WEATHER, CUBES],
   [EXAMPLES.data.identifier]: [ORDERS],
   [ORDERS.data.identifier]: [TABLES, MODEL_FOLDER, MODEL],
   [TABLES.data.identifier]: [CUSTOMERS],
   [MODEL.data.identifier]: [ENTITY],
   [WS_ROOT.data.identifier]: [SALES, SELF, DASHBOARD],
};

let requests: {target: string, flags: string}[] = [];

beforeEach(() => {
   requests = [];
   server.use(http.post("*/api/composer/asset_tree", async ({ request }) => {
      const body: any = await request.json();
      const target = body.targetEntry?.identifier || "";
      const url = new URL(request.url);
      requests.push({target, flags: ["includeDatasources", "includeColumns", "includeWorksheets",
         "includeViewsheets", "includeModel", "physical", "readOnly"]
         .map(name => url.searchParams.get(name)).join()});
      return HttpResponse.json({treeNodeModel: {children: LEVELS[target] || []}, parameters: null});
   }));
   // #86431: these tests look at the open level, so nothing is found below it
   server.use(http.post("*/api/composer/ws/insert/search", () => HttpResponse.json(
      {hits: [], more: false, tablesMissing: false, signIn: [], notConnected: [], timedOut: false})));
});

function makeToolbar(over: any = {}) {
   return {
      loadDataSources: vi.fn(),
      newDatabaseQuery: vi.fn(),
      newTabularQuery: vi.fn(),
      worksheetOperationsDisabled: false,
      sqlEnabled: true,
      databaseDataSources: [{name: "Examples/Orders", label: "Orders"}],
      tabularDataSourceTypes: [],
      getTabularLabel: (type: any) => type.label,
      ...over,
   } as any;
}

function makeWorksheet(localId = 1): Worksheet {
   const ws = new Worksheet();
   ws.localId = localId;
   ws.id = SELF.data.identifier;
   return ws;
}

function setup(toolbar = makeToolbar(), worksheet = makeWorksheet(), modal: any = {open: vi.fn()}) {
   TestBed.configureTestingModule({
      imports: [WSInsertPane],
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: modal },
         { provide: NgbTooltipConfig, useValue: {} },
      ],
   });
   const fixture = TestBed.createComponent(WSInsertPane);
   fixture.componentRef.setInput("toolbar", toolbar);
   fixture.componentRef.setInput("worksheet", worksheet);
   const added: any[] = [];
   fixture.componentInstance.addAssets.subscribe(entries => added.push(entries));
   fixture.detectChanges();
   const root = fixture.nativeElement as HTMLElement;
   document.body.appendChild(root);
   const names = () => Array.from(root.querySelectorAll(".ws-insert-list .ws-insert-name"))
      .map(el => el.textContent.trim());
   const row = (name: string) => Array.from(root.querySelectorAll<HTMLElement>(".ws-insert-list .ws-insert-row"))
      .find(el => el.querySelector(".ws-insert-name").textContent.trim() === name);
   const listed = (expected: string[]) => waitFor(() => {
      fixture.detectChanges();
      expect(names()).toEqual(expected);
   });
   const step = async (name: string, expected: string[]) => {
      row(name).click();
      await listed(expected);
   };
   const back = () => root.querySelector<HTMLButtonElement>(".ws-insert-back");
   const status = () => root.querySelector(".ws-insert-status");
   const search = (value: string) => {
      fireEvent.input(root.querySelector("input"), {target: {value}});
      fixture.detectChanges();
   };

   return { fixture, root, toolbar, worksheet, added, names, row, listed, step, back, status, search };
}

const TOP = ["Examples", "_#(js:composer.ws.insert.worksheets)"];
const ORDERS_LEVEL = ["Archive", "Order Model", "Tables"];

async function inOrders(t: ReturnType<typeof setup>) {
   await t.listed(TOP);
   await t.step("Examples", ["Orders"]);
   await t.step("Orders", ORDERS_LEVEL);
}

afterEach(() => {
   document.querySelectorAll("ws-insert-pane, [ng-version]").forEach(el => el.remove());
});

describe("worksheet Insert list", () => {
   it("1.x/D3: the top level lists database folders and Worksheets, no tabular source or cubes", async () => {
      const t = setup();
      await t.listed(TOP);

      // the worksheet tree's flags, without dashboards (criterion 3)
      expect(requests[0]).toEqual({target: "", flags: "true,true,true,false,true,true,false"});
      expect(t.root.querySelector(".ws-insert-query")).toBeNull();
      expect(t.root.querySelector(".ws-insert-handle")).toBeNull();
      expect(t.root.querySelectorAll(".ws-insert-chevron").length).toBe(2);
   });

   it("1.4: the open worksheet and a dashboard are not listed", async () => {
      const t = setup();
      await t.listed(TOP);
      await t.step("_#(js:composer.ws.insert.worksheets)", ["Sales Explore"]);

      expect(t.row("Sales Explore").getAttribute("draggable")).toBe("true");
      expect(t.row("Sales Explore").querySelector(".ws-insert-handle")).not.toBeNull();
      expect(t.row("Sales Explore").querySelector(".ws-insert-chevron")).toBeNull();
   });

   it("D5/D7/4.x: inside a database the models come first; the query icon opens its dialog", async () => {
      const t = setup();
      await t.listed(TOP);
      await t.step("Examples", ["Orders"]);

      const icon = t.root.querySelector<HTMLButtonElement>(".ws-insert-query");
      expect(icon.getAttribute("aria-label")).toBe("_#(composer.ws.insert.newQuery)");
      icon.click();
      expect(t.toolbar.newDatabaseQuery).toHaveBeenCalledWith("Examples/Orders", false);

      await t.step("Orders", ORDERS_LEVEL);
      expect(t.back().textContent).toContain("Orders");
      expect(t.root.querySelector(".ws-insert-level .ws-insert-query")).not.toBeNull();
   });

   it("4.2: the query icon is disabled as the Add menu entry is", async () => {
      const t = setup(makeToolbar({sqlEnabled: false}));
      await t.listed(TOP);
      await t.step("Examples", ["Orders"]);

      expect(t.root.querySelector<HTMLButtonElement>(".ws-insert-query").disabled).toBe(true);
   });

   it("5.1: back returns one level, with the focus kept in the list", async () => {
      const t = setup();
      await inOrders(t);
      expect(document.activeElement).toBe(t.back());

      await t.step("Order Model", ["Customer"]);
      t.back().click();
      await t.listed(ORDERS_LEVEL);
      // on the row that was stepped into
      expect(document.activeElement).toBe(t.row("Order Model"));
      t.back().click();
      await t.listed(["Orders"]);
      t.back().click();
      expect(document.activeElement).toBe(t.root.querySelector("input"));
      await t.listed(TOP);
      expect(document.activeElement).toBe(t.row("Examples"));
   });

   it("D8: a data model folder is a level, read from its data source's answer", async () => {
      const t = setup();
      await inOrders(t);
      await t.step("Archive", ["Old Model"]);

      expect(requests[requests.length - 1].target).toBe(ORDERS.data.identifier);
   });

   it("5.2/5.3: the level is kept by the worksheet across a new pane and an edit", async () => {
      const ws = makeWorksheet();
      const first = setup(makeToolbar(), ws);
      await inOrders(first);
      first.fixture.destroy();
      TestBed.resetTestingModule();

      const t = setup(makeToolbar(), new Worksheet(ws));
      await t.listed(ORDERS_LEVEL);
      const count = requests.length;
      // an edit replaces the worksheet object: same level, nothing loaded again
      t.fixture.componentRef.setInput("worksheet", new Worksheet(t.fixture.componentInstance.worksheet));
      t.fixture.detectChanges();
      expect(requests.length).toBe(count);
      // another worksheet has its own level
      t.fixture.componentRef.setInput("worksheet", makeWorksheet(2));
      await t.listed(TOP);
   });

   it("6.1/6.2: search narrows the level by name, ignoring case; a level change clears it", async () => {
      const t = setup();
      await inOrders(t);

      t.search("mOdEl");
      expect(t.names()).toEqual(["Order Model"]);
      t.search("nothing");
      expect(t.names()).toEqual([]);
      // #86431 11b: no "No matches" while the levels below are searched
      expect(t.status().textContent.trim()).toBe("_#(composer.ws.insert.searchingFolders)");
      await waitFor(() => {
         t.fixture.detectChanges();
         expect(t.status().textContent).toContain("_#(js:composer.ws.insert.noMatchForIn)");
      });
      t.search("");
      expect(t.names()).toEqual(ORDERS_LEVEL);
      t.search("order");
      await t.step("Order Model", ["Customer"]);
      expect(t.root.querySelector("input").value).toBe("");
   });

   it("7.3/N4: Enter or Space adds a draggable row, a mouse click does not", async () => {
      const t = setup();
      await inOrders(t);
      await t.step("Tables", ["CUSTOMERS"]);
      const row = t.row("CUSTOMERS");

      expect(row.tabIndex).toBe(0);
      expect(row.getAttribute("role")).toBe("button");
      fireEvent.click(row, {detail: 1});
      expect(t.added).toEqual([]);
      fireEvent.keyDown(row, {key: "Enter"});
      fireEvent.keyDown(row, {key: " "});
      fireEvent.keyDown(row, {key: "Enter", repeat: true});
      expect(t.added).toEqual([[CUSTOMERS.data], [CUSTOMERS.data]]);
   });

   it("2.x: a dragged row carries what the asset tree puts on the drag", async () => {
      const t = setup();
      await inOrders(t);
      await t.step("Order Model", ["Customer"]);
      const drag = TestBed.inject(DragService);
      const data: {[type: string]: string} = {};

      fireEvent.dragStart(t.row("Customer"),
         {dataTransfer: {setData: (type: string, value: string) => data[type] = value}});

      expect(drag.getDragData()).toEqual({table: JSON.stringify([ENTITY.data])});
      expect(JSON.parse(data["text"])).toEqual({dragName: ["table"], table: [ENTITY.data]});
   });

   it("while worksheet operations are disabled nothing is added or dragged", async () => {
      const t = setup(makeToolbar({worksheetOperationsDisabled: true}));
      await inOrders(t);
      await t.step("Tables", ["CUSTOMERS"]);

      expect(t.row("CUSTOMERS").getAttribute("draggable")).toBe("false");
      expect(t.row("CUSTOMERS").getAttribute("aria-disabled")).toBe("true");
      fireEvent.keyDown(t.row("CUSTOMERS"), {key: "Enter"});
      expect(t.added).toEqual([]);
   });

   it("8.1/8.3: a level says that it is loading, and that it failed", async () => {
      const t = setup();
      expect(t.status().classList).toContain("ws-insert-status--loading");
      await t.listed(TOP);
      server.use(http.post("*/api/composer/asset_tree", () => new HttpResponse(null, {status: 500})));
      vi.spyOn(console, "error").mockImplementation(() => {});

      t.row("Examples").click();
      await waitFor(() => {
         t.fixture.detectChanges();
         expect(t.status().classList).toContain("ws-insert-status--failed");
      });
      expect(t.status().textContent.trim()).toBe("_#(composer.ws.insert.failed)");
      vi.restoreAllMocks();
   });

   it("a failed level can be tried again", async () => {
      const t = setup();
      await t.listed(TOP);
      server.use(http.post("*/api/composer/asset_tree",
         () => new HttpResponse(null, {status: 500}), {once: true}));
      vi.spyOn(console, "error").mockImplementation(() => {});

      t.row("Examples").click();
      await waitFor(() => {
         t.fixture.detectChanges();
         expect(t.root.querySelector(".ws-insert-retry")).not.toBeNull();
      });
      t.root.querySelector<HTMLButtonElement>(".ws-insert-retry").click();
      await t.listed(["Orders"]);

      expect(t.root.querySelector(".ws-insert-retry")).toBeNull();
      expect(document.activeElement).toBe(t.back());
      vi.restoreAllMocks();
   });

   it("back keeps the focus in the search box once something is typed there", async () => {
      const t = setup();
      await t.listed(TOP);
      await t.step("Examples", ["Orders"]);
      const input = () => t.root.querySelector("input");

      t.back().click();
      t.search("Ex");
      await t.listed(["Examples"]);

      expect(document.activeElement).toBe(input());
   });

   it("8.2: an empty level says so", async () => {
      const t = setup();
      await t.listed(TOP);
      server.use(http.post("*/api/composer/asset_tree", () =>
         HttpResponse.json({treeNodeModel: {children: []}, parameters: null})));

      t.row("Examples").click();
      await waitFor(() => {
         t.fixture.detectChanges();
         expect(t.status().textContent.trim()).toBe("_#(js:composer.ws.insert.empty)");
      });
   });

   it("8.4: a level that asks for a login opens the dialog, then loads", async () => {
      const modal = {open: vi.fn(() => ({result: Promise.resolve({varInfos: []})}))};
      const t = setup(makeToolbar(), makeWorksheet(), modal);
      await t.listed(TOP);
      let asked = false;
      let sent = false;
      server.use(
         http.post("*/api/composer/asset_tree", () => {
            const parameters = asked ? null : [{name: "user"}];
            asked = true;
            return HttpResponse.json({treeNodeModel: {children: parameters ? [] : [ORDERS]}, parameters});
         }),
         http.post("*/api/composer/asset_tree/set-connection-variables", () => {
            sent = true;
            return HttpResponse.json(null);
         }));

      t.row("Examples").click();
      await t.listed(["Orders"]);

      expect(modal.open).toHaveBeenCalledTimes(1);
      expect(sent).toBe(true);
   });

   // rework 1: the focus the pane moves after a mouse click must not open a tooltip
   it("9.2/7.5: going back with the mouse opens no tooltip, with the keyboard it does", async () => {
      const t = setup();
      await inOrders(t);
      const cut = {configurable: true, get() {
         return (this as HTMLElement).classList.contains("ws-insert-name") ? 200 : 0;
      }};
      const saved = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "scrollWidth");
      Object.defineProperty(HTMLElement.prototype, "scrollWidth", cut);

      try {
         await t.step("Order Model", ["Customer"]);
         fireEvent.click(t.back(), {detail: 1});
         await t.listed(ORDERS_LEVEL);
         expect(document.activeElement).toBe(t.row("Order Model"));
         expect(document.querySelector("ngb-tooltip-window")).toBeNull();

         await t.step("Order Model", ["Customer"]);
         fireEvent.click(t.back(), {detail: 0});
         await t.listed(ORDERS_LEVEL);
         expect(document.activeElement).toBe(t.row("Order Model"));
         expect(document.querySelector("ngb-tooltip-window").textContent.trim())
            .toBe("Order Model");
      }
      finally {
         if(saved) {
            Object.defineProperty(HTMLElement.prototype, "scrollWidth", saved);
         }
         else {
            delete (HTMLElement.prototype as any).scrollWidth;
         }
      }
   });

   it("9.2: a cut name is shown in full in a tooltip", async () => {
      const t = setup();
      await t.listed(TOP);
      const row = t.row("Examples");
      const name = row.querySelector(".ws-insert-name");

      fireEvent.mouseEnter(row);
      expect(document.querySelector("ngb-tooltip-window")).toBeNull();
      Object.defineProperty(name, "scrollWidth", {configurable: true, value: 200});
      Object.defineProperty(name, "clientWidth", {configurable: true, value: 100});
      fireEvent.mouseEnter(row);
      t.fixture.detectChanges();
      expect(document.querySelector("ngb-tooltip-window").textContent.trim()).toBe("Examples");
      fireEvent.mouseLeave(row);
   });
});
