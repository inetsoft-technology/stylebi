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
 * Bug #84831 step 3, the keyboard of the roots of the Assets tree (criteria E1-E10, E14, E15):
 * Enter and Space on a root row open its page (or focus its tab) and ask for the focus of the
 * page title; Right and Left toggle the root and stop the tree's own handling; Up and Down, other
 * rows, other trees, text fields, the classic look and the deployed mode are not touched. The
 * events are real keyboard events on the rows of the pane's host, which the capture listeners see.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of } from "rxjs";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetConstants } from "../../../common/data/asset-constants";
import { DomService } from "../../../widget/dom-service/dom.service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DragService } from "../../../widget/services/drag.service";
import { ModelService } from "../../../widget/services/model.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { ComposerRecentService } from "../composer-recent.service";
import { AssetTreePane } from "./asset-tree-pane.component";

const DATA_SOURCE_ROOT = "0^65605^__NULL__^/^host-org";
const WORKSHEET_ROOT = "1^1^__NULL__^/^host-org";
const DASHBOARD_ROOT = "1^4097^__NULL__^/^host-org";
const LIBRARY_ROOT = "16^10^__NULL__^/^host-org";
const PRIVATE_DASHBOARD_ROOT = "4^4097^anonymous~;~host-org^/^host-org";
const DASHBOARD_FOLDER = "1^4097^__NULL__^Examples^host-org";
const WORKSHEET_FOLDER = "1^1^__NULL__^Examples^host-org";
const DASHBOARD_ITEM = "1^128^__NULL__^Examples/db1^host-org";
const TABLE_STYLES_ROW = "16^524289^__NULL__^/Table Style^host-org";
const SCRIPTS_ROW = "16^1048577^__NULL__^/Script Function^host-org";
const STYLE_FOLDER = "16^524289^__NULL__^Table Style/Blue^host-org";
const STYLE_ITEM = "16^524288^__NULL__^Table Style/Blue/s1^host-org";
const SCRIPT_ITEM = "16^1048576^__NULL__^Script Function/f1^host-org";

describe("AssetTreePane - keyboard on the roots", () => {
   let fixture: ComponentFixture<AssetTreePane>;
   let comp: AssetTreePane;
   let manager: DatasourcesManagerService;
   let show: ReturnType<typeof vi.spyOn>;
   let openRootPage: ReturnType<typeof vi.fn>;
   let focusHeading: ReturnType<typeof vi.fn>;
   let treeKeyup: ReturnType<typeof vi.fn>;
   let host: HTMLElement;

   /** A row of the tree: the node element the tree focuses, with its chevron. */
   function row(identifier: string, expanded?: boolean) {
      const el = document.createElement("div");
      el.className = "tree-node";
      el.setAttribute("role", "treeitem");
      el.setAttribute("tabindex", "-1");
      el.setAttribute("data-tree-node-data", identifier);

      if(expanded != null) {
         el.setAttribute("aria-expanded", String(expanded));
      }

      const toggle = document.createElement("span");
      toggle.className = "tree-node-toggle";
      toggle.setAttribute("role", "button");
      const toggled = vi.fn();
      toggle.addEventListener("click", () => {
         toggled();
         el.setAttribute("aria-expanded", String(el.getAttribute("aria-expanded") !== "true"));
      });
      el.appendChild(toggle);
      host.appendChild(el);
      return { el, toggled };
   }

   function press(el: Element, type: "keydown" | "keyup", key: string): KeyboardEvent {
      const event = new KeyboardEvent(type, { key, bubbles: true, cancelable: true });
      el.dispatchEvent(event);
      return event;
   }

   beforeEach(() => {
      TestBed.configureTestingModule({
         providers: [
            provideHttpClient(), provideHttpClientTesting(),
            { provide: NgbModal, useValue: { open: vi.fn() } },
            { provide: FixedDropdownService, useValue: { open: vi.fn() } },
            { provide: DragService, useValue: { getDragData: vi.fn().mockReturnValue({}) } },
            { provide: DomService, useValue: {} },
            { provide: ModelService, useValue: { getModel: vi.fn().mockReturnValue(of([])) } },
            { provide: ComposerRecentService, useValue: {
               addRecentlyViewed: vi.fn(), removeRecentlyViewed: vi.fn(), removeNonExistItems: vi.fn(),
               recentlyViewedChange: vi.fn().mockReturnValue(of([])) } }
         ]
      });
      TestBed.overrideComponent(AssetTreePane, { set: { imports: [], schemas: [NO_ERRORS_SCHEMA] } });
      fixture = TestBed.createComponent(AssetTreePane);
      comp = fixture.componentInstance;
      host = fixture.nativeElement;
      document.body.appendChild(host);
      fixture.detectChanges();
      manager = TestBed.inject(DatasourcesManagerService);
      show = vi.spyOn(manager, "show");
      openRootPage = vi.fn();
      focusHeading = vi.fn();
      comp.onOpenRootPage.subscribe(openRootPage);
      comp.onFocusPageHeading.subscribe(focusHeading);
      // the tree's own handler of the arrow keys, which the pane must not let through on a root
      treeKeyup = vi.fn();
      host.addEventListener("keyup", treeKeyup as unknown as EventListener);
      document.body.classList.add("viz-shell");
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      host.remove();
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   describe("Enter and Space (E1, E2, E5)", () => {
      it.each([
         ["Enter", "Data Worksheet", WORKSHEET_ROOT, "worksheet", "root-page:worksheet"],
         ["Enter", "Dashboard", DASHBOARD_ROOT, "dashboard", "root-page:dashboard"],
         ["Enter", "Library", LIBRARY_ROOT, "library", "root-page:library"],
         ["Space", "Data Worksheet", WORKSHEET_ROOT, "worksheet", "root-page:worksheet"],
         ["Space", "Dashboard", DASHBOARD_ROOT, "dashboard", "root-page:dashboard"],
         ["Space", "Library", LIBRARY_ROOT, "library", "root-page:library"]
      ])("G1 should open the page of the %s root row with %s and ask for the focus of its title",
         (_key, _name, id, kind, pageId) =>
      {
         const { el } = row(id);
         press(el, "keydown", _key === "Space" ? " " : "Enter");
         expect(openRootPage).toHaveBeenCalledTimes(1);
         expect(openRootPage).toHaveBeenCalledWith(kind);
         expect(focusHeading).toHaveBeenCalledWith(pageId);
         expect(show).not.toHaveBeenCalled();
      });

      it.each([["Enter", "Enter"], ["Space", " "]])(
         "should show the Data Sources page and ask for the focus of its title on %s", (_name, key) =>
      {
         const { el } = row(DATA_SOURCE_ROOT);
         press(el, "keydown", key);
         expect(show).toHaveBeenCalledTimes(1);
         expect(show).toHaveBeenCalledWith({ path: "" });
         expect(focusHeading).toHaveBeenCalledWith("datasources");
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("should not scroll and not select the tree row for Space, and stop the event", () => {
         const { el } = row(DASHBOARD_ROOT);
         const after = vi.fn();
         host.addEventListener("keydown", after);
         const event = press(el, "keydown", " ");
         expect(event.defaultPrevented).toBe(true);
         expect(el.getAttribute("aria-selected")).toBeNull();
         // the target phase and the bubble phase never see it: the tree does not act on Space
         expect(after).not.toHaveBeenCalled();
      });

      it("should let the tree turn Enter into its click, which adds no second action (E3, N5)", () => {
         vi.useFakeTimers();
         const { el } = row(DASHBOARD_ROOT);
         const root: TreeNodeModel = { label: "Dashboard", leaf: false, data: {
            scope: AssetConstants.GLOBAL_SCOPE, type: AssetType.REPOSITORY_FOLDER, path: "/",
            identifier: DASHBOARD_ROOT, properties: {}, folder: true } } as any;
         const event = press(el, "keydown", "Enter");
         expect(event.defaultPrevented).toBe(false);
         // the tree's click arrives while the Enter is being handled
         comp.onNodesSelected([root]);
         expect(openRootPage).toHaveBeenCalledTimes(1);
         // and an Enter on an already selected root, where the tree sends no selection, acts once
         (comp as any).selectedNodes = [root];
         vi.runAllTimers();
         expect(openRootPage).toHaveBeenCalledTimes(1);
      });

      it("should open the page of an Enter on the already selected root (no selection event)", () => {
         vi.useFakeTimers();
         const { el } = row(WORKSHEET_ROOT);
         (comp as any).selectedNodes = [{ data: { scope: AssetConstants.GLOBAL_SCOPE,
            type: AssetType.FOLDER, path: "/", properties: {} } }];
         press(el, "keydown", "Enter");
         vi.runAllTimers();
         expect(openRootPage).toHaveBeenCalledTimes(1);
      });

      it("should act again on the next Enter (the key flag does not stay on)", () => {
         vi.useFakeTimers();
         const { el } = row(DASHBOARD_ROOT);
         press(el, "keydown", "Enter");
         vi.runAllTimers();
         press(el, "keydown", "Enter");
         vi.runAllTimers();
         expect(openRootPage).toHaveBeenCalledTimes(2);
         expect(focusHeading).toHaveBeenCalledTimes(2);
      });

      it("G2 should not ask for the focus after a click on the Library root", () => {
         const root: TreeNodeModel = { label: "Library", leaf: false, data: {
            scope: AssetConstants.COMPONENT_SCOPE, type: AssetType.LIBRARY_FOLDER, path: "/",
            identifier: LIBRARY_ROOT, properties: {}, folder: true } } as any;
         comp.onNodesSelected([root]);
         expect(openRootPage).toHaveBeenCalledWith("library");
         expect(focusHeading).not.toHaveBeenCalled();
      });

      it("G6 should act once for an Enter on the already selected Library root", () => {
         vi.useFakeTimers();
         const { el } = row(LIBRARY_ROOT);
         const root: TreeNodeModel = { label: "Library", leaf: false, data: {
            scope: AssetConstants.COMPONENT_SCOPE, type: AssetType.LIBRARY_FOLDER, path: "/",
            identifier: LIBRARY_ROOT, properties: {}, folder: true } } as any;
         (comp as any).selectedNodes = [root];
         press(el, "keydown", "Enter");
         // the tree's own click of the Enter, and the timer that covers a missing selection event
         comp.onNodesSelected([root]);
         vi.runAllTimers();
         expect(openRootPage).toHaveBeenCalledTimes(1);
         expect(focusHeading).toHaveBeenCalledWith("root-page:library");
      });

      it("should not ask for the focus after a click on a root (E4)", () => {
         const root: TreeNodeModel = { label: "Dashboard", leaf: false, data: {
            scope: AssetConstants.GLOBAL_SCOPE, type: AssetType.REPOSITORY_FOLDER, path: "/",
            identifier: DASHBOARD_ROOT, properties: {}, folder: true } } as any;
         comp.onNodesSelected([root]);
         expect(openRootPage).toHaveBeenCalledWith("dashboard");
         expect(focusHeading).not.toHaveBeenCalled();
      });
   });

   describe("rows and targets that are not handled (E9, E10, E15)", () => {
      it.each([
         ["a dashboard folder", DASHBOARD_FOLDER],
         ["a worksheet folder", WORKSHEET_FOLDER],
         ["a dashboard", DASHBOARD_ITEM],
         ["the Private Dashboard root", PRIVATE_DASHBOARD_ROOT],
         ["the Table Styles row", TABLE_STYLES_ROW],
         ["the Scripts row", SCRIPTS_ROW],
         ["a style folder", STYLE_FOLDER],
         ["a table style", STYLE_ITEM],
         ["a script", SCRIPT_ITEM]
      ])("G4, G7 should leave Enter, Space, Right and Left on %s alone", (_name, id) => {
         const { el, toggled } = row(id, false);
         const space = press(el, "keydown", " ");
         press(el, "keydown", "Enter");
         press(el, "keyup", "ArrowRight");
         press(el, "keyup", "ArrowLeft");
         expect(space.defaultPrevented).toBe(false);
         expect(openRootPage).not.toHaveBeenCalled();
         expect(show).not.toHaveBeenCalled();
         expect(focusHeading).not.toHaveBeenCalled();
         expect(toggled).not.toHaveBeenCalled();
         // the tree still sees both arrow keys on these rows
         expect(treeKeyup).toHaveBeenCalledTimes(2);
      });

      it("should ignore a target that is not a tree row, as a field of a dialog tree", () => {
         const input = document.createElement("input");
         host.appendChild(input);
         const other = document.createElement("div");
         other.setAttribute("data-tree-node-data", DASHBOARD_ROOT);
         host.appendChild(other);

         for(const target of [input, other]) {
            press(target, "keydown", " ");
            press(target, "keydown", "Enter");
            press(target, "keyup", "ArrowRight");
         }

         expect(openRootPage).not.toHaveBeenCalled();
         expect(focusHeading).not.toHaveBeenCalled();
      });

      it("should leave Space and the arrows in the search box of the tree to the box", () => {
         const box = document.createElement("input");
         box.type = "search";
         const { el } = row(DASHBOARD_ROOT, false);
         el.appendChild(box);
         const space = press(box, "keydown", " ");
         press(box, "keyup", "ArrowRight");
         expect(space.defaultPrevented).toBe(false);
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("should not listen outside the pane (a dialog tree)", () => {
         const outside = document.createElement("div");
         outside.className = "tree-node";
         outside.setAttribute("data-tree-node-data", DASHBOARD_ROOT);
         document.body.appendChild(outside);
         press(outside, "keydown", " ");
         press(outside, "keydown", "Enter");
         outside.remove();
         expect(openRootPage).not.toHaveBeenCalled();
      });
   });

   describe("Right and Left (E6, E7)", () => {
      it.each([
         ["Data Source", DATA_SOURCE_ROOT],
         ["Data Worksheet", WORKSHEET_ROOT],
         ["Dashboard", DASHBOARD_ROOT],
         ["Library", LIBRARY_ROOT]
      ])("G3 should expand the %s root with Right and collapse it with Left, one toggle each", (_n, id) => {
         const { el, toggled } = row(id, false);
         press(el, "keyup", "ArrowRight");
         expect(toggled).toHaveBeenCalledTimes(1);
         expect(el.getAttribute("aria-expanded")).toBe("true");
         press(el, "keyup", "ArrowLeft");
         expect(toggled).toHaveBeenCalledTimes(2);
         expect(el.getAttribute("aria-expanded")).toBe("false");
         // neither key opened or focused a page
         expect(openRootPage).not.toHaveBeenCalled();
         expect(show).not.toHaveBeenCalled();
         expect(focusHeading).not.toHaveBeenCalled();
      });

      it("G3 should do nothing for Right on an expanded Library root and Left on a collapsed one", () => {
         const open = row(LIBRARY_ROOT, true);
         press(open.el, "keyup", "ArrowRight");
         expect(open.toggled).not.toHaveBeenCalled();
         open.el.setAttribute("aria-expanded", "false");
         press(open.el, "keyup", "ArrowLeft");
         expect(open.toggled).not.toHaveBeenCalled();
         expect(openRootPage).not.toHaveBeenCalled();
         expect(focusHeading).not.toHaveBeenCalled();
      });

      it("G4 should stop the tree's own handling on the Library root only, not on its rows", () => {
         const { el } = row(LIBRARY_ROOT, false);
         press(el, "keyup", "ArrowRight");
         press(el, "keyup", "ArrowLeft");
         expect(treeKeyup).not.toHaveBeenCalled();

         for(const id of [TABLE_STYLES_ROW, SCRIPTS_ROW, STYLE_FOLDER]) {
            const other = row(id, false);
            press(other.el, "keyup", "ArrowRight");
            expect(other.toggled).not.toHaveBeenCalled();
         }

         expect(treeKeyup).toHaveBeenCalledTimes(3);
      });

      it("should do nothing for Right on an expanded root and Left on a collapsed root", () => {
         const open = row(DASHBOARD_ROOT, true);
         press(open.el, "keyup", "ArrowRight");
         expect(open.toggled).not.toHaveBeenCalled();
         const closed = row(WORKSHEET_ROOT, false);
         press(closed.el, "keyup", "ArrowLeft");
         expect(closed.toggled).not.toHaveBeenCalled();
      });

      it("should expand a root that has no aria-expanded yet with Right", () => {
         const { el, toggled } = row(DASHBOARD_ROOT);
         press(el, "keyup", "ArrowRight");
         expect(toggled).toHaveBeenCalledTimes(1);
      });

      it("should stop the tree's own handling of the two keys on a root row only", () => {
         const { el } = row(DASHBOARD_ROOT, false);
         const sub = row(DASHBOARD_FOLDER, false);
         press(el, "keyup", "ArrowRight");
         press(el, "keyup", "ArrowLeft");
         expect(treeKeyup).not.toHaveBeenCalled();
         press(sub.el, "keyup", "ArrowRight");
         expect(treeKeyup).toHaveBeenCalledTimes(1);
      });

      it.each(["altKey", "ctrlKey", "metaKey", "shiftKey"])(
         "should leave Right and Left with %s to the browser and the tree", (modifier) => {
         const { el, toggled } = row(DASHBOARD_ROOT, false);

         for(const key of ["ArrowRight", "ArrowLeft"]) {
            const event = new KeyboardEvent("keyup", { key, bubbles: true, cancelable: true,
               [modifier]: true });
            el.dispatchEvent(event);
         }

         expect(toggled).not.toHaveBeenCalled();
         expect(treeKeyup).toHaveBeenCalledTimes(2);
      });

      it("should never touch Up and Down", () => {
         const { el, toggled } = row(DASHBOARD_ROOT, false);
         const down = press(el, "keyup", "ArrowDown");
         const up = press(el, "keyup", "ArrowUp");
         expect(treeKeyup).toHaveBeenCalledTimes(2);
         expect(down.defaultPrevented).toBe(false);
         expect(up.defaultPrevented).toBe(false);
         expect(toggled).not.toHaveBeenCalled();
      });
   });

   describe("the classic look and the deployed mode (E14)", () => {
      it.each([
         ["classic", () => document.body.classList.remove("viz-shell"), DASHBOARD_ROOT],
         ["deployed", () => { comp.deployed = true; }, DASHBOARD_ROOT],
         ["classic (Library)", () => document.body.classList.remove("viz-shell"), LIBRARY_ROOT],
         ["deployed (Library)", () => { comp.deployed = true; }, LIBRARY_ROOT]
      ])("I1, I2 should leave Enter, Space, Right and Left to the tree in the %s look",
         (_n, setup, id) =>
      {
         setup();
         const { el, toggled } = row(id, false);
         const space = press(el, "keydown", " ");
         press(el, "keydown", "Enter");
         press(el, "keyup", "ArrowRight");
         press(el, "keyup", "ArrowLeft");
         expect(space.defaultPrevented).toBe(false);
         expect(openRootPage).not.toHaveBeenCalled();
         expect(show).not.toHaveBeenCalled();
         expect(focusHeading).not.toHaveBeenCalled();
         expect(toggled).not.toHaveBeenCalled();
         expect(treeKeyup).toHaveBeenCalledTimes(2);
      });
   });
});
