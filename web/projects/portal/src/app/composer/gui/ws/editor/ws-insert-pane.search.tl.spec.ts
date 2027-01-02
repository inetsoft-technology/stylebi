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
 * Bug #86431: the search below the open level of the worksheet Insert tab. Criterion ids are those
 * of the run's criteria.md; expected texts, order and behaviour come from the issue.
 */

import "@angular/compiler";
import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { NgbModal, NgbTooltipConfig } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, waitFor } from "@testing-library/angular";
import { delay, http, HttpResponse } from "msw";
import { server } from "@test-mocks/server";
import { Worksheet } from "../../../data/ws/worksheet";
import { locationForms } from "./ws-insert-location.directive";
import { WSInsertPane } from "./ws-insert-pane.component";

function entry(type: string, path: string, properties: any = {}) {
   return {identifier: type + ":" + path, type, path, properties};
}

function node(label: string, type: string, path: string, properties: any = {}) {
   const data = entry(type, path, properties);
   return {label, data, dragName: type.toLowerCase(), children: [], leaf: false};
}

function ancestor(label: string, type: string, path: string, properties: any = {}) {
   return {label, entry: entry(type, path, properties)};
}

const JDBC = {"datasource.type": "jdbc"};
const EXAMPLES = node("Examples", "DATA_SOURCE_FOLDER", "Examples");
const WS_ROOT = node("Global Worksheet", "FOLDER", "/");
const DS_ROOT = node("Data Source", "DATA_SOURCE_FOLDER", "/");
const ORDERS = node("Orders", "DATA_SOURCE", "Examples/Orders", JDBC);

const CENSUS_HIT = {
   node: node("Census Data", "WORKSHEET", "Examples/Census Data"),
   // the server names the worksheet root as the list does
   ancestors: [ancestor("Worksheets", "FOLDER", "/"),
      ancestor("Examples", "FOLDER", "Examples")]
};
const TABLE_HIT = {
   node: node("CUSTOMERS", "PHYSICAL_TABLE", "Examples/Orders/TABLE/SA/CUSTOMERS",
              {prefix: "Examples/Orders"}),
   ancestors: [ancestor("Examples", "DATA_SOURCE_FOLDER", "Examples"),
      ancestor("Orders", "DATA_SOURCE", "Examples/Orders", JDBC),
      ancestor("TABLE", "PHYSICAL_FOLDER", "Examples/Orders/TABLE"),
      ancestor("SA", "PHYSICAL_FOLDER", "Examples/Orders/TABLE/SA")]
};
const SOURCE_HIT = {
   node: node("Orders", "DATA_SOURCE", "Examples/Orders", JDBC),
   ancestors: [ancestor("Examples", "DATA_SOURCE_FOLDER", "Examples")]
};

function answer(over: any = {}) {
   return {hits: [], more: false, tablesMissing: false, signIn: [], notConnected: [],
      timedOut: false, ...over};
}

let searches: any[] = [];
// the answer of each search request, by the request
let reply: (body: any) => any;

beforeEach(() => {
   searches = [];
   reply = () => answer();
   server.use(
      http.post("*/api/composer/asset_tree", async ({ request }) => {
         const target = ((await request.json()) as any).targetEntry?.identifier || "";
         const levels = {
            "": [DS_ROOT, WS_ROOT],
            [DS_ROOT.data.identifier]: [EXAMPLES],
            [EXAMPLES.data.identifier]: [ORDERS],
         };
         return HttpResponse.json(
            {treeNodeModel: {children: levels[target] || []}, parameters: null});
      }),
      http.post("*/api/composer/ws/insert/search", async ({ request }) => {
         const body: any = await request.json();
         searches.push(body);
         const result = await reply(body);
         return result ? HttpResponse.json(result) : new HttpResponse(null, {status: 500});
      }));
});

afterEach(() => {
   document.querySelectorAll("ws-insert-pane, [ng-version], ngb-tooltip-window")
      .forEach(el => el.remove());
});

async function setup(over: any = {}) {
   TestBed.configureTestingModule({
      imports: [WSInsertPane],
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: {open: vi.fn()} },
         { provide: NgbTooltipConfig, useValue: {} },
      ],
   });
   const toolbar = {
      loadDataSources: vi.fn(), newDatabaseQuery: vi.fn(), worksheetOperationsDisabled: false,
      sqlEnabled: true, databaseDataSources: [{name: "Examples/Orders", label: "Orders"}],
      tabularDataSourceTypes: [], getTabularLabel: (type: any) => type.label, ...over,
   } as any;
   const worksheet = new Worksheet();
   worksheet.localId = 1;
   const fixture = TestBed.createComponent(WSInsertPane);
   fixture.componentRef.setInput("toolbar", toolbar);
   fixture.componentRef.setInput("worksheet", worksheet);
   const added: any[] = [];
   fixture.componentInstance.addAssets.subscribe(entries => added.push(entries));
   fixture.detectChanges();
   const root = fixture.nativeElement as HTMLElement;
   document.body.appendChild(root);
   const q = <T extends HTMLElement = HTMLElement>(selector: string) =>
      root.querySelector<T>(selector);
   const names = () => Array.from(root.querySelectorAll(".ws-insert-list .ws-insert-name"))
      .map(el => el.textContent.trim());
   const until = (check: () => void) => waitFor(() => {
      fixture.detectChanges();
      check();
   });
   const search = (value: string) => {
      fireEvent.input(q("input"), {target: {value}});
      fixture.detectChanges();
   };
   const said = () => q(".ws-insert-announcer").textContent;
   const text = (selector: string) => q(selector)?.textContent.replace(/\s+/g, " ").trim();
   await until(() => expect(names().length).toBeGreaterThan(0));

   return { fixture, root, toolbar, worksheet, added, q, names, until, search, said, text };
}

const TOP = ["Examples", "_#(js:composer.ws.insert.worksheets)"];

describe("worksheet Insert search", () => {
   it("3a/4e/4f: the open level filters at once, the request waits 300ms", async () => {
      const t = await setup();
      const typed = Date.now();
      t.search("work");

      expect(t.names()).toEqual([TOP[1]]);
      expect(t.text(".ws-insert-status")).toBe("_#(composer.ws.insert.searchingFolders)");
      expect(searches).toEqual([]);
      await t.until(() => expect(searches.length).toBe(1));
      expect(Date.now() - typed).toBeGreaterThanOrEqual(290);
      expect(searches[0]).toMatchObject({entry: null, query: "work", tables: false});
   });

   it("1b/3b/4c/5a/D3: a deeper hit follows the open rows with its location", async () => {
      reply = () => answer({hits: [CENSUS_HIT]});
      const t = await setup();
      t.search("  s  ");

      await t.until(() => expect(t.names()).toEqual([...TOP, "Census Data"]));
      expect(searches[0].query).toBe("s");
      const rows = t.root.querySelectorAll(".ws-insert-row--hit");
      expect(rows.length).toBe(1);
      expect(rows[0].querySelector(".ws-insert-location").textContent)
         .toBe("Worksheets › Examples");
      expect(t.said()).toBe("_#(js:composer.ws.insert.matches)");
   });

   it("17e: a hit is named by its name and described with its kind and full path", async () => {
      reply = () => answer({hits: [TABLE_HIT]});
      const t = await setup();
      t.search("cus");
      await t.until(() => expect(t.names()).toEqual(["CUSTOMERS"]));
      const row = t.q(".ws-insert-row--hit");

      expect(document.getElementById(row.getAttribute("aria-labelledby")).textContent.trim())
         .toBe("CUSTOMERS");
      expect(document.getElementById(row.getAttribute("aria-describedby")).textContent.trim())
         .toBe("_#(js:composer.ws.insert.hitDescription)");
      expect(t.fixture.componentInstance.fullPath(t.fixture.componentInstance.hits[0]))
         .toBe("Examples › Orders › TABLE › SA");
      expect(t.fixture.componentInstance.hits[0].kind).toBe("_#(js:Table)");
   });

   it("6a/6b/6c: the forms of a location that does not fit", () => {
      expect(locationForms(["Examples"])).toEqual(["Examples"]);
      expect(locationForms(["Orders", "SA"])).toEqual(["Orders › SA", "… › SA"]);
      expect(locationForms(["Examples", "Orders", "TABLE", "SA"]))
         .toEqual(["Examples › Orders › TABLE › SA", "Examples › … › SA", "… › SA"]);
   });

   it("8a/8d/8e: Enter or Space adds a hit and keeps query, results and focus", async () => {
      reply = () => answer({hits: [CENSUS_HIT]});
      const t = await setup();
      t.search("census");
      await t.until(() => expect(t.names()).toEqual(["Census Data"]));
      const row = t.q(".ws-insert-row--hit");
      row.focus();
      fireEvent.keyDown(row, {key: "Enter"});
      fireEvent.keyDown(row, {key: " "});
      t.fixture.detectChanges();

      expect(t.added).toEqual([[CENSUS_HIT.node.data], [CENSUS_HIT.node.data]]);
      expect(t.q<HTMLInputElement>("input").value).toBe("census");
      expect(t.names()).toEqual(["Census Data"]);
      expect(document.activeElement).toBe(row);
   });

   it("10a/10b/D17: opening a source hit shows its level with the whole path", async () => {
      reply = () => answer({hits: [SOURCE_HIT]});
      const t = await setup();
      t.search("orders");
      await t.until(() => expect(t.names()).toEqual(["Orders"]));
      expect(t.q(".ws-insert-query")).not.toBeNull();
      t.q(".ws-insert-row--hit").click();

      await t.until(() => expect(t.text(".ws-insert-back .ws-insert-name")).toBe("Orders"));
      expect(t.q<HTMLInputElement>("input").value).toBe("");
      expect(t.worksheet.insertPath.map(level => level.label)).toEqual(["Examples", "Orders"]);
   });

   it("4h: the answer of an older query is discarded", async () => {
      reply = async body => {
         if(body.query === "cen") {
            await delay(400);
            return answer({hits: [TABLE_HIT]});
         }

         return answer({hits: [CENSUS_HIT]});
      };
      const t = await setup();
      t.search("cen");
      await t.until(() => expect(searches.length).toBe(1));
      t.search("cens");
      await t.until(() => expect(t.names()).toEqual(["Census Data"]));
      await new Promise(resolve => setTimeout(resolve, 500));
      t.fixture.detectChanges();

      expect(t.names()).toEqual(["Census Data"]);
   });

   it("11e: a level with nothing below it starts no deeper search", async () => {
      const t = await setup();
      t.fixture.componentInstance.path =
         [{entry: entry("LOGIC_MODEL", "Orders/Model") as any, label: "Model"}];
      t.search("zzz");

      expect(t.text(".ws-insert-status")).toContain("_#(js:composer.ws.insert.noMatchForIn)");
      await new Promise(resolve => setTimeout(resolve, 400));
      expect(searches).toEqual([]);
   });

   it("S8/11c/D10: a failed search shows only its note; Retry keeps focus", async () => {
      let fail = true;
      reply = async () => {
         await delay(50);
         return fail ? null : answer({hits: [CENSUS_HIT]});
      };
      const t = await setup();
      t.search("census");
      await t.until(() => expect(t.q(".ws-insert-search-retry")).not.toBeNull());

      expect(t.q(".ws-insert-status")).toBeNull();
      expect(t.q(".ws-insert-search-tables")).toBeNull();
      expect(t.said()).toBe("_#(js:composer.ws.insert.searchFailed)");
      const retry = t.q<HTMLButtonElement>(".ws-insert-search-retry");
      retry.focus();
      retry.click();
      t.fixture.detectChanges();
      expect(retry.getAttribute("aria-disabled")).toBe("true");
      expect(retry.textContent).toBe("_#(js:composer.ws.insert.searchingFolders)");
      expect(document.activeElement).toBe(retry);

      await t.until(() => expect(t.text(".ws-insert-search-retry")).toBe("_#(js:Retry)"));
      expect(document.activeElement).toBe(t.q(".ws-insert-search-retry"));

      fail = false;
      t.q<HTMLButtonElement>(".ws-insert-search-retry").click();
      await t.until(() => expect(t.names()).toEqual(["Census Data"]));
      expect(document.activeElement).toBe(t.q(".ws-insert-row--hit"));
   });

   it("D10: a retried search moves focus to the first added row, not one already shown",
      async () =>
   {
      let fail = true;
      reply = () => fail ? null : answer({hits: [CENSUS_HIT]});
      const t = await setup();
      t.search("work");
      await t.until(() => expect(t.q(".ws-insert-search-retry")).not.toBeNull());
      fail = false;
      const retry = t.q<HTMLButtonElement>(".ws-insert-search-retry");
      retry.focus();
      retry.click();

      await t.until(() => expect(t.names()).toEqual([TOP[1], "Census Data"]));
      expect(document.activeElement).toBe(t.q(".ws-insert-row--hit"));
   });

   it("13a/13d/S4/14c: the notes in order, three names at most, and the no-match text",
      async () =>
   {
      reply = () => answer({tablesMissing: true, signIn: ["a", "b", "c", "d"]});
      const t = await setup();
      t.search("invoice");
      await t.until(() => expect(t.q(".ws-insert-search-tables")).not.toBeNull());

      expect(t.text(".ws-insert-status")).toBe("_#(js:composer.ws.insert.noMatchSearched)");
      expect(Array.from(t.q(".ws-insert-notes").children).map(el => el.classList[1]))
         .toEqual(["ws-insert-note--sign-in", "ws-insert-note--not-included",
            "ws-insert-search-tables"]);
      expect(t.fixture.componentInstance.signInNote)
         .toBe("_#(js:composer.ws.insert.signInNeeded)");
   });

   it("14a/P2/P3: the tables step appends rows and moves focus to the first one", async () => {
      reply = async body => {
         if(!body.tables) {
            return answer({hits: [CENSUS_HIT], tablesMissing: true});
         }

         await delay(50);
         return answer({hits: [TABLE_HIT]});
      };
      const t = await setup();
      t.search("cus");
      await t.until(() => expect(t.q(".ws-insert-search-tables")).not.toBeNull());
      const button = t.q<HTMLButtonElement>(".ws-insert-search-tables");
      button.focus();
      button.click();
      t.fixture.detectChanges();

      expect(t.q(".ws-insert-search-tables")).toBe(button);
      expect(button.getAttribute("aria-disabled")).toBe("true");
      expect(button.textContent).toBe("_#(js:composer.ws.insert.searchingTables)");
      expect(t.q(".ws-insert-note--not-included")).toBeNull();
      await t.until(() => expect(t.names()).toEqual(["Census Data", "CUSTOMERS"]));
      expect(searches[1]).toMatchObject({tables: true,
         shown: [CENSUS_HIT.node.data.identifier + "\n"]});
      expect(t.q(".ws-insert-search-tables")).toBeNull();
      expect(document.activeElement.getAttribute("data-entry"))
         .toBe(TABLE_HIT.node.data.identifier);
      expect(t.said()).toBe("_#(js:composer.ws.insert.oneMoreMatch)");
   });

   it("P4/P5: nothing found after everything was searched, focus on the tables line",
      async () =>
   {
      reply = body => answer({tablesMissing: !body.tables});
      const t = await setup();
      t.search("invoice");
      await t.until(() => expect(t.q(".ws-insert-search-tables")).not.toBeNull());
      const button = t.q<HTMLButtonElement>(".ws-insert-search-tables");
      button.focus();
      button.click();
      await t.until(() => expect(t.q(".ws-insert-note--no-tables")).not.toBeNull());

      expect(t.text(".ws-insert-status")).toBe("_#(js:composer.ws.insert.noMatchFor)");
      expect(t.text(".ws-insert-note--no-tables")).toBe("_#(js:composer.ws.insert.noTables)");
      expect(document.activeElement).toBe(t.q(".ws-insert-note--no-tables"));
      expect(t.q(".ws-insert-note--no-tables").getAttribute("tabindex")).toBe("-1");
   });

   it("P6/P8: no connection claims no result; typing offers the step again", async () => {
      reply = body => body.tables ?
         answer({notConnected: ["Sales"]}) : answer({tablesMissing: true});
      const t = await setup();
      t.search("cus");
      await t.until(() => expect(t.q(".ws-insert-search-tables")).not.toBeNull());
      const button = t.q<HTMLButtonElement>(".ws-insert-search-tables");
      button.focus();
      button.click();
      await t.until(() => expect(t.q(".ws-insert-note--connect")).not.toBeNull());

      expect(t.q(".ws-insert-note--no-tables")).toBeNull();
      expect(t.q(".ws-insert-search-tables")).toBeNull();
      expect(document.activeElement).toBe(t.q(".ws-insert-note--connect"));
      t.search("cust");
      await t.until(() => expect(t.q(".ws-insert-search-tables")).not.toBeNull());
   });

   it.each([
      [100, true, false, "_#(js:composer.ws.insert.cappedTables)"],
      [100, false, true, "_#(js:composer.ws.insert.capped)"],
      [100, false, false, null],
   ])("12b/12c: %i hits, names missing %s, cut %s", async (count, tablesMissing, more, note) => {
      const hits = Array.from({length: count}, (_, i) => ({
         node: node("t" + i, "WORKSHEET", "t" + i), ancestors: CENSUS_HIT.ancestors}));
      reply = () => answer({hits, tablesMissing, more});
      const t = await setup();
      t.search("t");
      await t.until(() => expect(t.names().length).toBeGreaterThanOrEqual(100));

      expect(t.fixture.componentInstance.capNote).toBe(note);
      expect(t.q(".ws-insert-search-tables")).toBeNull();
   });

   it("6d/6e: a hit whose location is cut shows name and location on focus", async () => {
      reply = () => answer({hits: [TABLE_HIT]});
      const t = await setup();
      t.search("cus");
      await t.until(() => expect(t.names()).toEqual(["CUSTOMERS"]));
      const row = t.q(".ws-insert-row--hit");
      // jsdom has no layout: the shortened form is what a narrow panel leaves
      row.querySelector(".ws-insert-location").textContent = "… › SA";
      row.focus();
      t.fixture.detectChanges();

      expect(document.querySelector("ngb-tooltip-window").textContent.replace(/\s+/g, " "))
         .toContain("CUSTOMERS");
      expect(document.querySelector("ngb-tooltip-window").textContent)
         .toContain("Examples › Orders › TABLE › SA");
   });

   it("17e/6e: a hit keeps its description while its tooltip opens and after it closes",
      async () =>
   {
      reply = () => answer({hits: [TABLE_HIT, SOURCE_HIT]});
      const t = await setup();
      t.search("zz");
      await t.until(() => expect(t.names()).toEqual(["CUSTOMERS", "Orders"]));

      // a draggable row and a step row
      for(const row of Array.from(t.root.querySelectorAll<HTMLElement>(".ws-insert-row--hit"))) {
         const description = row.getAttribute("aria-describedby");
         row.querySelector(".ws-insert-location").textContent = "…";
         row.focus();
         t.fixture.detectChanges();
         expect(document.querySelector("ngb-tooltip-window")).not.toBeNull();
         expect(row.getAttribute("aria-describedby")).toBe(description);
         row.blur();
         t.fixture.detectChanges();
         expect(row.getAttribute("aria-describedby")).toBe(description);
         expect(document.getElementById(description)).not.toBeNull();
      }
   });

   it("5e: on a deeper hit only the kind icon sits on the name line", async () => {
      reply = () => answer({hits: [SOURCE_HIT]});
      const t = await setup();
      t.search("orders");
      await t.until(() => expect(t.names()).toEqual(["Orders"]));
      const row = t.q(".ws-insert-row--hit");

      // jsdom has no layout, so the cascade is what can be checked
      expect(getComputedStyle(row.querySelector("i:first-child")).alignSelf).toBe("flex-start");
      expect(getComputedStyle(row.querySelector(".ws-insert-chevron")).alignSelf)
         .not.toBe("flex-start");
   });

   it("15a/15d/15e/16a: the clear button and Escape", async () => {
      const t = await setup();
      const input = t.q<HTMLInputElement>("input");
      const outer = vi.fn();
      document.addEventListener("keydown", outer);

      try {
         expect(t.q(".ws-insert-clear")).toBeNull();
         fireEvent.keyDown(input, {key: "Escape"});
         expect(outer).toHaveBeenCalledTimes(1);

         t.search("abc");
         const clear = t.q<HTMLButtonElement>(".ws-insert-clear");
         expect(clear.getAttribute("aria-label")).toBe("_#(Clear search)");
         expect(input.compareDocumentPosition(clear) & Node.DOCUMENT_POSITION_FOLLOWING)
            .toBeTruthy();
         fireEvent.keyDown(input, {key: "Escape"});
         t.fixture.detectChanges();
         expect(outer).toHaveBeenCalledTimes(1);
         expect(input.value).toBe("");
         expect(document.activeElement).toBe(input);
         expect(t.names()).toEqual(TOP);

         t.search("abc");
         t.q<HTMLButtonElement>(".ws-insert-clear").click();
         t.fixture.detectChanges();
         expect(input.value).toBe("");
         expect(document.activeElement).toBe(input);
      }
      finally {
         document.removeEventListener("keydown", outer);
      }
   });

   it("D9: Search all data goes to the top, keeps the query and focuses the field", async () => {
      const t = await setup();
      t.q<HTMLButtonElement>(".ws-insert-list .ws-insert-row").click();
      await t.until(() => expect(t.names()).toEqual(["Orders"]));
      t.search("census");
      await t.until(() => expect(t.q(".ws-insert-search-all")).not.toBeNull());
      t.q<HTMLButtonElement>(".ws-insert-search-all").click();

      await t.until(() => expect(searches.length).toBe(2));
      expect(searches[1]).toMatchObject({entry: null, query: "census"});
      expect(t.q(".ws-insert-back")).toBeNull();
      expect(document.activeElement).toBe(t.q("input"));
   });

   it("17a: one status region, present on load, and no alert", async () => {
      const t = await setup();

      expect(t.root.querySelectorAll("[role=status]").length).toBe(1);
      expect(t.root.querySelector("[role=alert]")).toBeNull();
   });
});
