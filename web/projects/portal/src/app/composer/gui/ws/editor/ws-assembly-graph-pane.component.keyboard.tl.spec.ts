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
 * Feature #85795: keyboard and ARIA behaviour of the worksheet graph nodes (criteria 9-11 and
 * 21c). The node components are left as unknown elements: the tests are about the pane's bindings
 * on the node hosts.
 */
import { CUSTOM_ELEMENTS_SCHEMA, NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { NgClass } from "@angular/common";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EMPTY, Subject } from "rxjs";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { DragService } from "../../../../widget/services/drag.service";
import { ModelService } from "../../../../widget/services/model.service";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { Worksheet } from "../../../data/ws/worksheet";
import { TableThumbnailComponent } from "./table-thumbnail.component";
import { WSAssemblyGraphPaneComponent } from "./ws-assembly-graph-pane.component";

function assembly(name: string): any {
   return {
      name, top: 10, left: 10, width: 150, height: 50, primary: false, description: "",
      dependeds: [], dependings: [], classType: "TableAssembly",
      info: {editable: true, mirrorInfo: null}
   };
}

describe("WSAssemblyGraphPaneComponent nodes, keyboard and ARIA (Feature #85795)", () => {
   let contextmenu: any;
   let dropdownRef: any;
   let dropdownService: any;

   beforeEach(() => {
      document.body.classList.add("viz-shell");
      contextmenu = {onClose: new Subject<void>(), focusFirst: vi.fn()};
      dropdownRef = {
         componentInstance: contextmenu, afterClosed: new Subject<void>(), close: vi.fn(),
         dropdownInstance: {onOpen: new Subject<void>()}
      };
      dropdownService = {open: vi.fn(() => dropdownRef)};
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      document.documentElement.classList.remove("custom-theme");
   });

   function setup() {
      TestBed.configureTestingModule({
         imports: [WSAssemblyGraphPaneComponent],
         providers: [
            {provide: ViewsheetClientService, useValue: {commands: EMPTY, sendEvent: vi.fn()}},
            {provide: DragService, useValue: {get: vi.fn(), put: vi.fn()}},
            {provide: FixedDropdownService, useValue: dropdownService},
            {provide: NgbModal, useValue: {}},
            {provide: ModelService, useValue: {}}
         ]
      });
      TestBed.overrideComponent(WSAssemblyGraphPaneComponent, {
         set: {imports: [NgClass], schemas: [CUSTOM_ELEMENTS_SCHEMA, NO_ERRORS_SCHEMA]}
      });
      const fixture = TestBed.createComponent(WSAssemblyGraphPaneComponent);
      const worksheet = new Worksheet();
      worksheet.tables = [assembly("Data"), assembly("Divisions")];
      worksheet.variables = [assembly("Region")];
      worksheet.groupings = [assembly("Groups")];
      fixture.componentRef.setInput("worksheet", worksheet);
      fixture.detectChanges();
      const node = (selector: string, index = 0): any =>
         fixture.nativeElement.querySelectorAll(selector)[index];
      const nodes = [node("table-thumbnail"), node("table-thumbnail", 1),
         node("variable-thumbnail"), node("grouping-thumbnail")];
      const selected = () => worksheet.currentFocusedAssemblies.map(a => a.name);
      return {fixture, worksheet, nodes, selected};
   }

   function press(target: Element, key: string, init: KeyboardEventInit = {}): KeyboardEvent {
      const event = new KeyboardEvent("keydown", {key, bubbles: true, cancelable: true, ...init});
      target.dispatchEvent(event);
      return event;
   }

   it("criterion 9: names every node and marks only the selected ones current", () => {
      const {fixture, worksheet, nodes} = setup();
      expect(nodes.map(n => n.getAttribute("role"))).toEqual(["group", "group", "group", "group"]);
      expect(nodes.map(n => n.getAttribute("aria-label")))
         .toEqual(["Data", "Divisions", "Region", "Groups"]);
      expect(nodes.some(n => n.hasAttribute("aria-current"))).toBe(false);

      worksheet.currentFocusedAssemblies = [worksheet.tables[1], worksheet.variables[0]];
      fixture.detectChanges();
      expect(nodes.map(n => n.getAttribute("aria-current"))).toEqual([null, "true", "true", null]);
   });

   it("criterion 10: Enter and Space select only the focused node and do not scroll", () => {
      const {worksheet, nodes, selected} = setup();
      worksheet.currentFocusedAssemblies = [worksheet.tables[0]];

      expect(press(nodes[1], "Enter").defaultPrevented).toBe(true);
      expect(selected()).toEqual(["Divisions"]);
      expect(press(nodes[2], " ").defaultPrevented).toBe(true);
      expect(selected()).toEqual(["Region"]);
      // already selected: stays selected
      press(nodes[2], "Enter");
      expect(selected()).toEqual(["Region"]);
   });

   it("criterion 10: with Ctrl, Enter and Space add and remove the node", () => {
      const {nodes, selected} = setup();
      press(nodes[0], "Enter");
      press(nodes[3], "Enter", {ctrlKey: true});
      expect(selected()).toEqual(["Data", "Groups"]);
      press(nodes[0], " ", {ctrlKey: true});
      expect(selected()).toEqual(["Groups"]);
   });

   it("criterion 10: a later Ctrl+click toggles as before", () => {
      const {fixture, worksheet, nodes, selected} = setup();
      press(nodes[0], "Enter");
      const comp = fixture.componentInstance;
      const click = {ctrlKey: true} as MouseEvent;
      comp.selectAssembly(click, worksheet.tables[0]);
      comp.clickAssembly(click, worksheet.tables[0]);
      expect(selected()).toEqual([]);
   });

   it("criterion 11: Menu key and Shift+F10 open the node's menu at the node", () => {
      const {nodes, selected} = setup();
      const menuActions = [];
      nodes[1].actions = {menuActions};

      for(const [key, init] of [["ContextMenu", {}], ["F10", {shiftKey: true}]] as const) {
         dropdownService.open.mockClear();
         contextmenu.focusFirst.mockClear();
         const event = press(nodes[1], key, init);
         expect(event.defaultPrevented).toBe(true);
         expect(dropdownService.open).toHaveBeenCalledTimes(1);
         expect(contextmenu.actions).toBe(menuActions);
         expect(contextmenu.keyboardNav).toBe(true);
         expect(contextmenu.focusRing).toBe(true);
         expect(contextmenu.returnFocus).toBe(nodes[1]);
         expect(nodes[1].hasAttribute("aria-expanded")).toBe(false);
         dropdownRef.dropdownInstance.onOpen.next();
         expect(contextmenu.focusFirst).toHaveBeenCalled();
      }

      expect(selected()).toEqual(["Divisions"]);
      contextmenu.onClose.next();
      expect(dropdownRef.close).toHaveBeenCalled();
   });

   it("criterion 11: the contextmenu event that follows the key does not open the Paste menu", () => {
      const {nodes} = setup();
      nodes[0].actions = {menuActions: []};
      press(nodes[0], "ContextMenu");
      dropdownService.open.mockClear();

      const follow = new MouseEvent("contextmenu", {bubbles: true, cancelable: true, button: 0});
      nodes[0].dispatchEvent(follow);
      expect(follow.defaultPrevented).toBe(true);
      expect(dropdownService.open).not.toHaveBeenCalled();

      // the guard is for that one event only
      nodes[0].dispatchEvent(new MouseEvent("contextmenu", {bubbles: true, button: 2}));
      expect(dropdownService.open).toHaveBeenCalledTimes(1);
   });

   it("criterion 12: keys from inside a node are left alone", () => {
      const {nodes, selected} = setup();
      nodes[0].actions = {menuActions: []};
      const input = document.createElement("input");
      const button = document.createElement("button");
      nodes[0].append(input, button);

      for(const target of [input, button]) {
         for(const key of ["Enter", " ", "ContextMenu"]) {
            expect(press(target, key).defaultPrevented).toBe(false);
         }
      }

      expect(selected()).toEqual([]);
      expect(dropdownService.open).not.toHaveBeenCalled();
   });

   it.each([
      ["Classic", () => document.body.classList.remove("viz-shell")],
      ["a custom theme", () => document.documentElement.classList.add("custom-theme")]
   ])("criterion 21c: under %s nodes have no ARIA attributes and keys do nothing", (_, gate) => {
      gate();
      const {nodes, selected} = setup();
      nodes[0].actions = {menuActions: []};

      for(const name of ["role", "aria-label", "aria-current"]) {
         expect(nodes[0].hasAttribute(name), name).toBe(false);
      }

      for(const [key, init] of [["Enter", {}], [" ", {}], ["ContextMenu", {}],
         ["F10", {shiftKey: true}]] as const)
      {
         expect(press(nodes[0], key, init).defaultPrevented).toBe(false);
      }

      expect(selected()).toEqual([]);
      expect(dropdownService.open).not.toHaveBeenCalled();
   });

   it.each([
      ["modern", true, {focusVisible: false}],
      ["Classic", false, undefined]
   ])("criterion 8: a mouse press focuses a %s table node without a visible ring", (_, modern, options) => {
      document.body.classList.toggle("viz-shell", modern);
      const focus = vi.fn();
      const element = {focus};
      const thumbnail = new TableThumbnailComponent(
         null, null, null, null, {nativeElement: element});
      thumbnail.wsAssemblyThumbnailTitle = <any> {inputNameControl: null};

      thumbnail.mouseup(<MouseEvent> {button: 0});

      expect(focus).toHaveBeenCalledWith(options);
   });
});
