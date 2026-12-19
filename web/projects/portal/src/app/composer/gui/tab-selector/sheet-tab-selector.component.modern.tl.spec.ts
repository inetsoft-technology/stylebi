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
 * The tab strip in the modern look (body.viz-shell): tablist/tab roles, one roving tab stop,
 * Left/Right/Home/End, Enter/Space select, Delete closes, and a 24x24 close button named
 * "Close" that is not in the tab order. The classic look keeps its markup and keys.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { fireEvent, render } from "@testing-library/angular";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ModelService } from "../../../widget/services/model.service";
import { DatasourceEditorAsset } from "../../data/datasource-editor-asset";
import { DatasourcesAsset } from "../../data/datasources-asset";
import { LibraryAsset } from "../../data/library-asset";
import { Sheet } from "../../data/sheet";
import { ComposerTabModel } from "../composer-tab-model";
import { SheetTabSelectorComponent } from "./sheet-tab-selector.component";

function sheetTab(label: string, focused: boolean): ComposerTabModel {
   return new ComposerTabModel("worksheet", {
      label, isFocused: focused, runtimeId: label, isModified: () => false
   } as unknown as Sheet);
}

function scriptTab(label: string): ComposerTabModel {
   const asset: LibraryAsset = { id: label, type: "script", label, newAsset: false, isFocused: false };
   return new ComposerTabModel("script", asset);
}

async function renderStrip(tabs: ComposerTabModel[]) {
   return render(SheetTabSelectorComponent, {
      schemas: [NO_ERRORS_SCHEMA],
      inputs: { tabs },
      providers: [{ provide: ModelService, useValue: { getModel: vi.fn() } }, { provide: NgbModal, useValue: {} }]
   });
}

describe("SheetTabSelectorComponent - modern look", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should expose a tablist of tabs with the selected one marked", async () => {
      const dataSources = new DatasourcesAsset();
      dataSources.isFocused = true;
      const { container } = await renderStrip([
         sheetTab("WS1", false), new ComposerTabModel(dataSources.type, dataSources)]);

      expect(container.querySelector("ul").getAttribute("role")).toBe("tablist");
      const tabs = Array.from(container.querySelectorAll("[role=tab]"));
      expect(tabs.length).toBe(2);
      expect(tabs.map(t => t.getAttribute("aria-selected"))).toEqual(["false", "true"]);
   });

   it("should keep one tab stop, on the selected tab", async () => {
      const { container } = await renderStrip([sheetTab("A", false), sheetTab("B", true), scriptTab("C")]);
      const stops = Array.from(container.querySelectorAll("[role=tab]"))
         .map(t => t.getAttribute("tabindex"));

      expect(stops).toEqual(["-1", "0", "-1"]);
   });

   it("should move focus with Left, Right, Home and End, wrapping at the ends", async () => {
      const { container } = await renderStrip([sheetTab("A", true), sheetTab("B", false), scriptTab("C")]);
      const tabs = Array.from(container.querySelectorAll<HTMLElement>("[role=tab]"));
      tabs[0].focus();

      fireEvent.keyDown(tabs[0], { key: "ArrowRight" });
      expect(document.activeElement).toBe(tabs[1]);
      fireEvent.keyDown(tabs[1], { key: "End" });
      expect(document.activeElement).toBe(tabs[2]);
      fireEvent.keyDown(tabs[2], { key: "ArrowRight" });
      expect(document.activeElement).toBe(tabs[0]);
      fireEvent.keyDown(tabs[0], { key: "ArrowLeft" });
      expect(document.activeElement).toBe(tabs[2]);
      fireEvent.keyDown(tabs[2], { key: "Home" });
      expect(document.activeElement).toBe(tabs[0]);
   });

   it("should select with Enter and Space and close with Delete", async () => {
      const { container, fixture } = await renderStrip([sheetTab("A", true), scriptTab("C")]);
      const comp = fixture.componentInstance;
      const selected: ComposerTabModel[] = [];
      const closed: ComposerTabModel[] = [];
      comp.onTabSelected.subscribe(t => selected.push(t));
      comp.onTabClosed.subscribe(t => closed.push(t));
      const tabs = Array.from(container.querySelectorAll<HTMLElement>("[role=tab]"));

      fireEvent.keyDown(tabs[1], { key: "Enter" });
      fireEvent.keyDown(tabs[1], { key: " " });
      expect(selected.length).toBe(2);

      fireEvent.keyDown(tabs[1], { key: "Delete" });
      expect(closed.length).toBe(1);
      expect(closed[0]).toBe(comp.tabs[1]);
   });

   it("should not handle Ctrl+W", async () => {
      const { container, fixture } = await renderStrip([sheetTab("A", true), scriptTab("C")]);
      const closed = vi.fn();
      fixture.componentInstance.onTabClosed.subscribe(closed);

      fireEvent.keyDown(container.querySelectorAll<HTMLElement>("[role=tab]")[1],
         { key: "w", ctrlKey: true });

      expect(closed).not.toHaveBeenCalled();
   });

   it("should give a closable tab a Close button that is not in the tab order", async () => {
      const { container } = await renderStrip([sheetTab("A", true), scriptTab("C")]);
      const close = container.querySelector<HTMLElement>("button.sheet-tab-close");

      expect(close.getAttribute("aria-label")).toBe("_#(Close)");
      expect(close.getAttribute("tabindex")).toBe("-1");
      // a sheet has no close control in this strip
      expect(container.querySelectorAll("button.sheet-tab-close").length).toBe(1);
   });

   it("should show the Data Sources tab with its icon, no star and an icon per editor kind", async () => {
      const dataSources = new DatasourcesAsset();
      const editor = new DatasourceEditorAsset("e1", "Sales", "Sales",
         { kind: "database", params: {} }, undefined);
      const { container } = await renderStrip([
         new ComposerTabModel(dataSources.type, dataSources), new ComposerTabModel(editor.type, editor)]);

      const icons = Array.from(container.querySelectorAll(".sheet-tab-image"));
      expect(icons[0].classList).toContain("data-source-folder-icon");
      expect(icons[1].classList).toContain("database-icon");
      expect(container.textContent).toContain("_#(js:Data Sources)");
      expect(container.querySelector(".sheet-tab-modified-indicator")).toBeNull();
   });

   it("should draw the model editor tabs with their icons and a 'database / name, kind' tooltip", async () => {
      const tab = (id: string, kind: any, label: string, database?: string) => {
         const asset = new DatasourceEditorAsset(id, label, id, { kind, params: {} }, database);
         return new ComposerTabModel(asset.type, asset);
      };
      const { container } = await renderStrip([
         tab("pv", "physicalView", "Order View", "Orders"),
         tab("lm", "logicalModel", "Order Model", "Orders"),
         tab("vp", "vpm", "Region Filter", "Orders"),
         tab("mb", "modelBrowser", "Orders - Data Model", "Orders")
      ]);
      const icons = Array.from(container.querySelectorAll(".sheet-tab-image"));

      expect(icons[0].classList).toContain("partition-icon");
      expect(icons[1].classList).toContain("logical-model-icon");
      expect(icons[2].classList).toContain("vpm-icon");
      expect(icons[3].classList).toContain("db-model-icon");

      const titles = Array.from(container.querySelectorAll(".sheet-tab-label-container"))
         .map(e => e.getAttribute("title"));
      // the tab's request carries no model name here, so the name comes from the request
      expect(titles[3]).toBe("Orders - Data Model");
      expect(titles[0]).toContain("Orders / ");
      expect(titles[0]).toContain(", _#(js:Physical View)");
      expect(titles[1]).toContain(", _#(js:Logical Model)");
      expect(titles[2]).toContain(", _#(js:VPM)");
   });
});

describe("SheetTabSelectorComponent - classic look", () => {
   it("should keep the plain markup without tab roles or a close button element", async () => {
      const { container } = await renderStrip([sheetTab("A", true), scriptTab("C")]);

      expect(container.querySelector("[role=tablist]")).toBeNull();
      expect(container.querySelector("[role=tab]")).toBeNull();
      expect(container.querySelector("button.sheet-tab-close")).toBeNull();
      expect(container.querySelector("span.close-icon")).not.toBeNull();
   });
});
