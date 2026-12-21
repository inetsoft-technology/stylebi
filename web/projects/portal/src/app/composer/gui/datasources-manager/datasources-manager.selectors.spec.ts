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
 * Bug #84831 step 1: the Data Sources page keeps its selectors, element ids, classes and
 * role / aria / data attributes. The snapshot files in __snapshots__ were recorded once from the
 * page before it was split into the shared root page and the data source strategy; they are not
 * regenerated afterwards, a difference is a change of the page.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { vi } from "vitest";
import { DataSourceBrowserModel } from "../../../portal/data/data-datasource-browser/data-source-browser-model";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { DatasourcesManagerComponent } from "./datasources-manager.component";

function source(name: string, overrides: Partial<DataSourceInfo> = {}): DataSourceInfo {
   return {
      name, path: name, type: { name: "DATABASE", label: "Database" }, createdBy: "admin",
      createdDate: 100, createdDateLabel: "2026-12-09 16:02:37", dateFormat: "", editable: true,
      deletable: true, queryCreatable: true, viewCount: 0, modelCount: 0, vpmCount: 0, ...overrides
   };
}

function folder(name: string): DataSourceInfo {
   return source(name, { type: { name: "DATA_SOURCE_FOLDER", label: "Folder" }, createdBy: "" });
}

const LIST = [folder("Examples"), source("Sales"), source("Orders"), source("Legacy"),
   source("Cube", { type: { name: "XMLA_SOURCE", label: "XMLA" } }),
   source("Rest", { type: { name: "TABULAR", label: "REST" } })];
const STATUS: { [path: string]: any } = {
   Sales: { connected: true, message: "Last connected" },
   Orders: { connected: false, message: "connection error" }
};
const IGNORED_ATTRIBUTES = /^(class|style|_ngcontent.*|_nghost.*|ng-reflect.*|ng-version)$/;

/** One line per element: depth, tag, id, sorted classes and the sorted remaining attributes. */
function describeTree(root: HTMLElement): string {
   const lines: string[] = [];
   const walk = (node: Element, depth: number) => {
      const classes = Array.from(node.classList).sort().map(c => "." + c).join("");
      const attrs = Array.from(node.attributes)
         .filter(a => !IGNORED_ATTRIBUTES.test(a.name) && a.name !== "id")
         .map(a => `${a.name}=${JSON.stringify(a.value)}`).sort().join(" ");
      // the id of the host element is TestBed's counter ("root0", "root12"), it is not the page's
      const id = depth > 0 && node.id ? "#" + node.id : "";
      lines.push(`${"  ".repeat(depth)}${node.tagName.toLowerCase()}${id}`
         + `${classes}${attrs ? " [" + attrs + "]" : ""}`);
      Array.from(node.children).forEach(child => walk(child, depth + 1));
   };
   walk(root, 0);
   return lines.join("\n") + "\n";
}

describe("Data Sources page selectors (snapshot of the base before step 1)", () => {
   let fixture: ComponentFixture<DatasourcesManagerComponent>;
   let component: DatasourcesManagerComponent;
   let http: HttpTestingController;
   let el: HTMLElement;

   async function create(width: number) {
      fixture = TestBed.createComponent(DatasourcesManagerComponent);
      component = fixture.componentInstance;
      component.width = width;
      el = fixture.nativeElement;
      fixture.detectChanges();
      http.expectOne(r => r.url.endsWith("api/data/datasources/browser"))
         .flush(<DataSourceBrowserModel> { dataSourceList: LIST, currentFolder: [], root: true,
            newDatasourceEnabled: true, newVpmEnabled: true });

      for(const request of http.match(r => r.url.endsWith("api/data/datasources/statuses"))) {
         request.flush(request.request.body.paths.map((p: string) => STATUS[p] ?? null));
      }

      fixture.detectChanges();
   }

   function rowOf(name: string): HTMLElement {
      return Array.from(el.querySelectorAll<HTMLElement>(".dsm-body [role=row]"))
         .find(r => r.querySelector(".dsm-name-text")?.textContent.trim() === name);
   }

   function click(target: Element, init: MouseEventInit = {}): void {
      target.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, ...init }));
      fixture.detectChanges();
   }

   async function expectSnapshot(name: string) {
      await expect(describeTree(el)).toMatchFileSnapshot(`./__snapshots__/selectors/${name}.txt`);
   }

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [DatasourcesManagerComponent],
         providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   it("should keep the list with the inline panel (pane 1189)", async () => {
      await create(1189);
      await expectSnapshot("list-1189");
   });

   it("should keep every column and the search column (pane 1500)", async () => {
      await create(1500);
      component.searching = true;
      fixture.detectChanges();
      await expectSnapshot("list-1500-searching");
   });

   it("should keep the drawer layout (pane 815)", async () => {
      await create(815);
      await expectSnapshot("list-815");
   });

   it("should keep a selected row with its panel and the selected-row bar", async () => {
      await create(1189);
      click(rowOf("Sales"));
      await expectSnapshot("row-selected");
   });

   it("should keep the bulk bar and the checkbox column of a multiple selection", async () => {
      await create(1189);
      click(rowOf("Sales"));
      click(rowOf("Orders"), { ctrlKey: true });
      await expectSnapshot("bulk-selected");
   });

   it("should keep the row menu of a database", async () => {
      await create(1189);
      click(rowOf("Sales"));
      click(rowOf("Sales").querySelector(".dsm-row-menu"));
      await expectSnapshot("row-menu-database");
   });

   it("should keep the row menu of a folder", async () => {
      await create(1189);
      click(rowOf("Examples"));
      click(rowOf("Examples").querySelector(".dsm-row-menu"));
      await expectSnapshot("row-menu-folder");
   });
});
