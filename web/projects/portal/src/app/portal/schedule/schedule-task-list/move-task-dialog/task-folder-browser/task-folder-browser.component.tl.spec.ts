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

/**
 * Move Task folder list (#85209): modern look is a listbox with one tab stop, keyboard selection,
 * open and up; Classic markup is unchanged.
 */
import { fireEvent, render } from "@testing-library/angular";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of } from "rxjs";
import { TaskFolderBrowserComponent } from "./task-folder-browser.component";
import { TaskFolderBrowserModel } from "../../../model/task-folder-browser-model";

function node(path: string, label: string, leaf: boolean): any {
   return { label, data: { path }, leaf };
}

const ROOT = node("/", "Tasks", false);
const A = node("a", "Alpha", false);
const B = node("b", "Beta", true);
const C = node("c", "Gamma", true);

function view(inChild: boolean): TaskFolderBrowserModel {
   return inChild
      ? { root: false, paths: [ROOT, A], folderList: [node("a/x", "Xray", true)] } as any
      : { root: true, paths: [ROOT], folderList: [A, B, C] } as any;
}

async function setup(modern: boolean) {
   document.body.classList.toggle("viz-shell", modern);
   document.body.classList.toggle("viz-classic", !modern);
   const request = vi.fn((path: string) => of(view(path === "a")));
   const selectionChange = vi.fn();
   const result = await render(TaskFolderBrowserComponent, {
      componentInputs: { openFolderRequest: request, rootLabel: "Tasks" },
      componentOutputs: { selectionChange: { emit: selectionChange } as any },
      providers: [{ provide: NgbModal, useValue: {} }]
   });
   await new Promise(r => setTimeout(r));
   result.fixture.detectChanges();
   return { ...result, request, selectionChange };
}

function options(el: HTMLElement): HTMLElement[] {
   return Array.from(el.querySelectorAll<HTMLElement>("[role=option]"));
}

afterEach(() => {
   document.body.classList.remove("viz-shell", "viz-classic");
});

describe("TaskFolderBrowserComponent modern look", () => {
   it("is a labelled listbox with one tab stop", async () => {
      const { container } = await setup(true);
      const list = container.querySelector("[role=listbox]");
      expect(list.getAttribute("aria-label")).toBeTruthy();
      const rows = options(container);
      expect(rows.length).toBe(3);
      expect(rows.map(r => r.tabIndex)).toEqual([0, -1, -1]);
      expect(rows.every(r => r.getAttribute("aria-selected") === "false")).toBe(true);
      expect(rows[0].getAttribute("aria-label")).toBe("Alpha");
   });

   it("moves focus without selecting, then Enter and Space select", async () => {
      const { container, selectionChange, fixture } = await setup(true);
      const rows = options(container);
      rows[0].focus();
      fireEvent.keyDown(rows[0], { key: "ArrowDown" });
      expect(document.activeElement).toBe(rows[1]);
      expect(rows[1].tabIndex).toBe(0);
      expect(rows[0].tabIndex).toBe(-1);
      fireEvent.keyDown(rows[1], { key: "End" });
      expect(document.activeElement).toBe(rows[2]);
      fireEvent.keyDown(rows[2], { key: "Home" });
      expect(document.activeElement).toBe(rows[0]);
      expect(selectionChange).toHaveBeenCalledTimes(1); // only the null from the initial open

      fireEvent.keyDown(rows[1], { key: "Enter" });
      fixture.detectChanges();
      expect(selectionChange).toHaveBeenLastCalledWith(B);
      expect(rows[1].getAttribute("aria-selected")).toBe("true");
      expect(rows[1].classList.contains("active")).toBe(true);

      fireEvent.keyDown(rows[2], { key: " " });
      expect(selectionChange).toHaveBeenLastCalledWith(C);
   });

   it("opens a folder with Right (not a leaf) and goes up with Left or Backspace", async () => {
      const { container, request, fixture } = await setup(true);
      let rows = options(container);
      fireEvent.keyDown(rows[1], { key: "ArrowRight" }); // leaf: nothing
      expect(request).toHaveBeenCalledTimes(1);

      rows[0].focus();
      fireEvent.keyDown(rows[0], { key: "ArrowRight" });
      await new Promise(r => setTimeout(r));
      fixture.detectChanges();
      expect(request).toHaveBeenLastCalledWith("a");
      rows = options(container);
      expect(rows.length).toBe(1);
      expect(document.activeElement).toBe(rows[0]);

      fireEvent.keyDown(rows[0], { key: "ArrowLeft" });
      await new Promise(r => setTimeout(r));
      fixture.detectChanges();
      expect(request).toHaveBeenLastCalledWith("/");
      expect(options(container).length).toBe(3);

      fireEvent.keyDown(options(container)[0], { key: "ArrowRight" });
      await new Promise(r => setTimeout(r));
      fixture.detectChanges();
      fireEvent.keyDown(options(container)[0], { key: "Backspace" });
      expect(request).toHaveBeenLastCalledWith("/");
   });

   it("keeps exactly one tab stop after arrowing past the first row and opening a shorter folder", async () => {
      document.body.classList.add("viz-shell");
      const FOLDER = node("f", "Folder", false);
      const rootView: any = { root: true, paths: [ROOT], folderList: [A, B, FOLDER] };
      const childView: any = { root: false, paths: [ROOT, FOLDER], folderList: [node("f/x", "Xray", true)] };
      const request = vi.fn((path: string) => of(path === "f" ? childView : rootView));
      const result = await render(TaskFolderBrowserComponent, {
         componentInputs: { openFolderRequest: request, rootLabel: "Tasks" },
         providers: [{ provide: NgbModal, useValue: {} }]
      });
      await new Promise(r => setTimeout(r));
      result.fixture.detectChanges();

      let rows = options(result.container);
      rows[0].focus();
      fireEvent.keyDown(rows[0], { key: "ArrowDown" });
      fireEvent.keyDown(rows[1], { key: "ArrowDown" });
      fireEvent.keyDown(rows[2], { key: "ArrowRight" });
      await new Promise(r => setTimeout(r));
      result.fixture.detectChanges();

      rows = options(result.container);
      expect(request).toHaveBeenLastCalledWith("f");
      expect(rows.length).toBe(1);
      expect(rows.filter(r => r.tabIndex === 0).length).toBe(1);
   });

   it("has the up row and breadcrumb ancestors as named buttons", async () => {
      const { container, request, fixture } = await setup(true);
      fireEvent.keyDown(options(container)[0], { key: "ArrowRight" });
      await new Promise(r => setTimeout(r));
      fixture.detectChanges();

      const up = container.querySelector<HTMLButtonElement>("button.files-browser__up");
      expect(up).toBeTruthy();
      expect(up.getAttribute("aria-label")).toContain("Tasks");
      const crumb = container.querySelector<HTMLButtonElement>("button.breadcrumb-link");
      expect(crumb.textContent.trim()).toBe("Tasks");
      expect(container.querySelector(".breadcrumb-item.active button")).toBeNull();

      crumb.click();
      expect(request).toHaveBeenLastCalledWith("/");
   });

   it("shows the selected cue as aria-selected (bar and weight come from the stylesheet)", async () => {
      const { container, fixture } = await setup(true);
      options(container)[2].click();
      fixture.detectChanges();
      expect(options(container).map(r => r.getAttribute("aria-selected")))
         .toEqual(["false", "false", "true"]);
      expect(options(container)[2].tabIndex).toBe(0);
   });
});

describe("TaskFolderBrowserComponent Classic", () => {
   it("keeps the plain markup", async () => {
      const { container } = await setup(false);
      expect(container.querySelector("[role=listbox]")).toBeNull();
      expect(container.querySelector("[role=option]")).toBeNull();
      expect(container.querySelector("button")).toBeNull();
      const rows = container.querySelectorAll(".files-browser > .list-group-item");
      expect(rows.length).toBe(3);
      rows.forEach(r => {
         expect(r.hasAttribute("tabindex")).toBe(false);
         expect(r.hasAttribute("aria-selected")).toBe(false);
      });
   });
});
