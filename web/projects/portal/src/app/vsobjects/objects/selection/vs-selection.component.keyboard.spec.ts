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
 * Keyboard access to the modern selection list and tree (#84648): the body is one Tab stop
 * (roving tabindex), arrows, Home, End, Space and Enter work, and the gates (Classic, dropdown
 * field, disabled list, touch, composer) leave the old behaviour alone.
 *
 * The component is instantiated directly; the cells are real DOM elements in a detached body and the
 * keys are real KeyboardEvents run through onBodyKeydown, so focus and tab order are observed on the
 * elements, not on internal state.
 */

import { CompositeSelectionValueModel } from "../../model/composite-selection-value-model";
import { SelectionValueModel } from "../../model/selection-value-model";
import { SelectionListCell } from "./selection-list-cell.component";
import {
   createMockController,
   createSelectionComponent,
   makeMockListModel,
   makeMockTreeModel,
   makeSelectionValue
} from "./vs-selection.component.test-helpers";
import { VSSelection } from "./vs-selection.component";

const values = (n: number): SelectionValueModel[] =>
   Array.from({ length: n }, (_, i) =>
      makeSelectionValue({ label: "V" + i, value: "v" + i, state: 8 }));

interface Rig {
   comp: VSSelection;
   body: HTMLElement;
   cells: HTMLElement[];
   activate: ReturnType<typeof vi.fn>;
   controller: any;
}

async function rig(opts: {
   n?: number, model?: any, context?: any, extras?: string[], tree?: boolean, vals?: SelectionValueModel[]
} = {}): Promise<Rig> {
   const base = opts.tree ? makeMockTreeModel() : makeMockListModel();
   const model = Object.assign(base, { vizModern: true, enabled: true, dropdown: false }, opts.model);
   const { comp } = await createSelectionComponent({ model, context: opts.context });
   const vals = opts.vals ?? values(opts.n ?? 5);
   const controller: any = createMockController(model);
   controller.showOther = (opts.extras || []).indexOf("others") >= 0;
   controller.isNodeOpen = vi.fn(() => false);
   controller.toggleNode = vi.fn();
   controller.showAllValues = vi.fn();
   comp["_controller"] = controller;
   comp.selectionValues = vals;
   comp.visibleValues = (opts.extras || []).indexOf("more") >= 0 ? vals.length - 1 : 100;
   comp.updateTable();

   const body = document.createElement("div");
   const cells: HTMLElement[] = [];

   const add = (cls: string) => {
      const e = document.createElement("div");
      e.className = cls;
      e.tabIndex = -1;
      body.appendChild(e);
      return e;
   };

   // the table drops cells past visibleValues, the DOM must show what the table shows
   comp.selectionValuesTable.forEach(row => row.forEach(v => v && cells.push(add("selection-list-cell"))));

   if(comp["kbHasMoreRow"]()) {
      cells.push(add("show-others"));
   }

   if(controller.showOther) {
      cells.push(add("show-others"));
   }

   document.body.appendChild(body);
   comp.scrollBody = { nativeElement: body } as any;
   const activate = vi.fn();
   comp.cellComponents = {
      find: (fn: (c: SelectionListCell) => boolean) =>
         (comp.selectionValues.map(v => ({ selectionValue: v, activate })) as any[]).find(fn as any)
   } as any;

   return { comp, body, cells, activate, controller };
}

function press(r: Rig, from: HTMLElement, key: string, extra: any = {}): KeyboardEvent {
   from.focus();
   const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true, ...extra });
   Object.defineProperty(event, "target", { value: from });
   r.comp.onBodyKeydown(event);
   return event;
}

afterEach(() => {
   document.body.innerHTML = "";
   vi.restoreAllMocks();
});

describe("VSSelection keyboard list: tab order", () => {
   it("gives the first cell the only tab stop", async () => {
      const r = await rig();
      const idx = r.comp.selectionValues.map(v => r.comp.cellTabIndex(v));

      expect(idx).toEqual([0, -1, -1, -1, -1]);
   });

   it("moves the tab stop to the cell that was focused last", async () => {
      const r = await rig();
      r.comp.onBodyFocusIn({ target: r.cells[3] } as any);

      expect(r.comp.selectionValues.map(v => r.comp.cellTabIndex(v))).toEqual([-1, -1, -1, 0, -1]);
   });

   it("falls back to the first cell when the remembered one is gone", async () => {
      const r = await rig();
      r.comp.onBodyFocusIn({ target: r.cells[3] } as any);
      r.comp.selectionValues = r.comp.selectionValues.slice(0, 2);
      r.comp.updateTable();

      expect(r.comp.selectionValues.map(v => r.comp.cellTabIndex(v))).toEqual([0, -1]);
   });

   it("keeps Classic at -1 on every cell", async () => {
      const r = await rig({ model: { vizModern: false } });

      expect(r.comp.kbRoving).toBe(false);
      expect(r.comp.selectionValues.every(v => r.comp.cellTabIndex(v) === -1)).toBe(true);
      expect(r.comp.kbBodyRole).toBeNull();
   });

   it("gives a disabled list no focusable cell", async () => {
      const r = await rig({ model: { enabled: false } });

      expect(r.comp.selectionValues.every(v => r.comp.cellTabIndex(v) === null)).toBe(true);
   });

   it("leaves the dropdown field to its combobox", async () => {
      const r = await rig({ model: { dropdown: true, maxMode: false, hidden: false } });

      expect(r.comp.ddModern).toBe(true);
      expect(r.comp.kbRoving).toBe(false);
   });

   it("is off in the composer and on a touch device", async () => {
      const composer = await rig({ context: { viewer: false, preview: false } });
      const touch = await rig();
      touch.comp.mobileDevice = true;

      expect(composer.comp.kbRoving).toBe(false);
      expect(touch.comp.kbRoving).toBe(false);
   });

   it("is on in preview", async () => {
      expect((await rig({ context: { viewer: false, preview: true } })).comp.kbRoving).toBe(true);
   });

   it("makes the More row the stop when there is no cell", async () => {
      const r = await rig({ n: 0, extras: ["others"] });

      expect(r.comp.kbExtraTabIndex("others")).toBe(0);
      expect(r.comp.kbExtraTabIndex("more")).toBe(-1);
   });

   it("takes the roles of a listbox, and a tree for a tree", async () => {
      expect((await rig()).comp.kbBodyRole).toBe("listbox");
      expect((await rig({ tree: true, vals: values(2) })).comp.kbBodyRole).toBe("tree");
   });
});

describe("VSSelection keyboard list: moving", () => {
   it("moves focus down and up one cell and stops at the ends", async () => {
      const r = await rig();

      press(r, r.cells[0], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[1]);
      press(r, r.cells[1], "ArrowUp");
      expect(document.activeElement).toBe(r.cells[0]);
      press(r, r.cells[0], "ArrowUp");
      expect(document.activeElement).toBe(r.cells[0]);
      press(r, r.cells[4], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[4]);
   });

   it("makes the focused cell the tab stop", async () => {
      const r = await rig();
      press(r, r.cells[0], "ArrowDown");
      press(r, r.cells[1], "ArrowDown");

      expect(r.comp.selectionValues.map(v => r.comp.cellTabIndex(v))).toEqual([-1, -1, 0, -1, -1]);
   });

   it("jumps to the first and last cell with Home and End", async () => {
      const r = await rig();

      press(r, r.cells[2], "End");
      expect(document.activeElement).toBe(r.cells[4]);
      press(r, r.cells[4], "Home");
      expect(document.activeElement).toBe(r.cells[0]);
   });

   it("consumes the keys it handles so the page does not scroll", async () => {
      const r = await rig();
      const event = press(r, r.cells[0], "ArrowDown");

      expect(event.defaultPrevented).toBe(true);
   });

   it("leaves Tab, Shift+Tab and Escape alone", async () => {
      const r = await rig();

      for(const key of ["Tab", "Escape", "F5", "Insert"]) {
         expect(press(r, r.cells[1], key).defaultPrevented).toBe(false);
      }

      expect(press(r, r.cells[1], "Tab", { shiftKey: true }).defaultPrevented).toBe(false);
      expect(document.activeElement).toBe(r.cells[1]);
   });

   it("leaves a key with a modifier alone", async () => {
      const r = await rig();

      for(const mod of ["ctrlKey", "altKey", "metaKey", "shiftKey"]) {
         expect(press(r, r.cells[1], "ArrowDown", { [mod]: true }).defaultPrevented).toBe(false);
      }

      expect(document.activeElement).toBe(r.cells[1]);
   });

   it("does nothing in Classic, on a disabled list and while the viewer drives navigation", async () => {
      for(const setup of [{ model: { vizModern: false } }, { model: { enabled: false } }]) {
         const r = await rig(setup);
         expect(press(r, r.cells[1], "ArrowDown").defaultPrevented).toBe(false);
         expect(document.activeElement).toBe(r.cells[1]);
      }

      const r = await rig();
      r.comp.keyNavFocused = true;
      expect(press(r, r.cells[1], "ArrowDown").defaultPrevented).toBe(false);
   });

   it("ignores a key from outside the cells", async () => {
      const r = await rig();
      const outside = document.createElement("input");
      document.body.appendChild(outside);

      expect(press(r, outside, "ArrowDown").defaultPrevented).toBe(false);
   });

   it("moves by a row in a grid list and by one with Left and Right", async () => {
      const r = await rig({ n: 6, model: { numCols: 2 } });

      press(r, r.cells[0], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[2]);
      press(r, r.cells[2], "ArrowRight");
      expect(document.activeElement).toBe(r.cells[3]);
      press(r, r.cells[3], "ArrowLeft");
      expect(document.activeElement).toBe(r.cells[2]);
      press(r, r.cells[2], "ArrowUp");
      expect(document.activeElement).toBe(r.cells[0]);
   });

   it("leaves Left and Right to the page in a one-column list", async () => {
      const r = await rig();

      expect(press(r, r.cells[1], "ArrowRight").defaultPrevented).toBe(false);
      expect(press(r, r.cells[1], "ArrowLeft").defaultPrevented).toBe(false);
   });
});

describe("VSSelection keyboard list: toggling", () => {
   it("toggles the focused cell with Space and with Enter, as a click does", async () => {
      const r = await rig();

      expect(press(r, r.cells[2], " ").defaultPrevented).toBe(true);
      expect(r.activate).toHaveBeenCalledTimes(1);
      press(r, r.cells[3], "Enter");
      expect(r.activate).toHaveBeenCalledTimes(2);
   });

   it("targets the focused cell", async () => {
      const r = await rig();
      const finds: any[] = [];
      r.comp.cellComponents = {
         find: (fn: any) => {
            const hit = r.comp.selectionValues.map(v => ({ selectionValue: v, activate: () => finds.push(v) }))
               .find(fn);
            return hit;
         }
      } as any;

      press(r, r.cells[3], " ");
      expect(finds.map(v => v.value)).toEqual(["v3"]);
   });

   it("puts focus back on the activated value when the server's answer redraws the rows", async () => {
      const r = await rig();
      press(r, r.cells[2], " ");
      // the answer redraws every row: the focused element is gone and focus falls to the page
      (document.activeElement as HTMLElement).blur();
      expect(document.activeElement).toBe(document.body);

      r.comp.ngAfterViewChecked();
      expect(document.activeElement).toBe(r.cells[2]);

      // once only: a later blur is left alone
      (document.activeElement as HTMLElement).blur();
      r.comp.ngAfterViewChecked();
      expect(document.activeElement).toBe(document.body);
   });

   it("does not take focus back after a mouse press elsewhere", async () => {
      const r = await rig();
      press(r, r.cells[2], " ");
      (document.activeElement as HTMLElement).blur();
      r.comp.kbCancelRefocus();
      r.comp.ngAfterViewChecked();
      expect(document.activeElement).toBe(document.body);
   });

   it("does not pull focus back after Tab left the row (#84661)", async () => {
      const r = await rig({ tree: true, vals: values(3) });
      const kebab = document.createElement("button");
      document.body.appendChild(kebab);
      press(r, r.cells[1], " ");
      press(r, r.cells[1], "Tab");

      // Tab moves on to the kebab; the answer then replaces the kebab and focus falls to the page
      kebab.focus();
      kebab.remove();
      expect(document.activeElement).toBe(document.body);
      r.comp.ngAfterViewChecked();
      expect(document.activeElement).toBe(document.body);
   });

   it("does not pull focus back after focus moved to an element outside the body (#84661)", async () => {
      const r = await rig({ tree: true, vals: values(3) });
      const other = document.createElement("button");
      document.body.appendChild(other);
      press(r, r.cells[1], "Enter");
      other.focus();
      r.comp.kbOnDocumentFocusIn({ target: other } as any);
      other.remove();
      r.comp.ngAfterViewChecked();
      expect(document.activeElement).toBe(document.body);
   });

   describe("refocus document listeners (#84678)", () => {
      let added: string[];
      let removed: string[];
      let addSpy: any;
      let removeSpy: any;

      beforeEach(() => {
         added = [];
         removed = [];
         const add = document.addEventListener;
         const remove = document.removeEventListener;
         addSpy = vi.spyOn(document, "addEventListener").mockImplementation(
            function(this: any, t: string, ...rest: any[]) { added.push(t); return (add as any).call(this, t, ...rest); });
         removeSpy = vi.spyOn(document, "removeEventListener").mockImplementation(
            function(this: any, t: string, ...rest: any[]) { removed.push(t); return (remove as any).call(this, t, ...rest); });
      });

      afterEach(() => {
         addSpy.mockRestore();
         removeSpy.mockRestore();
      });

      const count = (list: string[], t: string) => list.filter(x => x === t).length;

      // the shared helper's renderer is a stub; give it the document behaviour of the real one
      const realListen = async () => {
         const r = await rig();
         (r.comp as any).renderer = {
            listen: (_target: string, name: string, cb: (e: any) => void) => {
               document.addEventListener(name, cb);
               return () => document.removeEventListener(name, cb);
            }
         };
         return r;
      };

      it("attaches nothing when idle, listens only while armed, and removes on consume", async () => {
         const r = await realListen();
         expect(count(added, "mousedown")).toBe(0);
         expect(count(added, "focusin")).toBe(0);

         press(r, r.cells[2], " ");
         expect(count(added, "mousedown")).toBe(1);
         expect(count(added, "focusin")).toBe(1);

         // a second activation while armed does not stack listeners
         press(r, r.cells[2], " ");
         expect(count(added, "mousedown")).toBe(1);

         (document.activeElement as HTMLElement).blur();
         r.comp.ngAfterViewChecked();
         expect(document.activeElement).toBe(r.cells[2]);
         expect(count(removed, "mousedown")).toBe(1);
         expect(count(removed, "focusin")).toBe(1);
      });

      it("removes them on a mouse press, on Tab and on destroy", async () => {
         const r = await realListen();
         press(r, r.cells[2], " ");
         document.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         expect(count(removed, "mousedown")).toBe(1);
         expect(count(removed, "focusin")).toBe(1);

         press(r, r.cells[2], " ");
         press(r, r.cells[2], "Tab");
         expect(count(removed, "mousedown")).toBe(2);

         press(r, r.cells[2], " ");
         expect(count(added, "mousedown")).toBe(3);
         r.comp.ngOnDestroy();
         expect(count(removed, "mousedown")).toBe(3);
         expect(count(removed, "focusin")).toBe(3);
      });
   });

   it("still restores focus when focus moves only within the body", async () => {
      const r = await rig();
      press(r, r.cells[2], " ");
      r.comp.kbOnDocumentFocusIn({ target: r.cells[2] } as any);
      (document.activeElement as HTMLElement).blur();
      r.comp.ngAfterViewChecked();
      expect(document.activeElement).toBe(r.cells[2]);
   });

   it("keeps focus in the list when the activated row goes away", async () => {
      const r = await rig({ n: 6, extras: ["more"] });
      const more = r.cells[r.cells.length - 1];
      // pressing More draws the remaining values and removes the row
      vi.spyOn(r.comp, "expandList").mockImplementation(() => {
         more.remove();
         r.comp.visibleValues = 100;
         r.comp.updateTable();
      });

      press(r, more, "Enter");
      expect(document.activeElement).toBe(r.cells[5]);
   });

   it("focuses the first revealed value when Enter opens More while the row stays (#84676)", async () => {
      const r = await rig({ n: 8, extras: ["more"] });
      const more = r.cells[r.cells.length - 1];

      // show three values and the More row
      r.cells.slice(3, 8).forEach(c => c.remove());
      r.comp.visibleValues = 2;
      r.comp.updateTable();

      // expanding reveals three more values (the table draws one past visibleValues); More stays
      vi.spyOn(r.comp, "expandList").mockImplementation(() => {
         r.comp.visibleValues = 5;
         r.comp.updateTable();
         [3, 4, 5].forEach(() => {
            const e = document.createElement("div");
            e.className = "selection-list-cell";
            e.tabIndex = -1;
            r.body.insertBefore(e, more);
         });
      });

      press(r, more, "Enter");
      expect(document.activeElement).toBe(r.body.children[3]);
      press(r, r.body.children[3] as HTMLElement, "ArrowDown");
      expect(document.activeElement).toBe(r.body.children[4]);
   });

   it("focuses the first revealed value when Enter opens the Others row (#84676)", async () => {
      const r = await rig({ n: 2, extras: ["others"] });
      const others = r.cells[r.cells.length - 1];
      const revealed = makeSelectionValue({ label: "X", value: "x", state: 8 });
      const revealed2 = makeSelectionValue({ label: "Y", value: "y", state: 8 });
      const old = r.comp.selectionValues.slice();

      // the revealed values sort in among the old ones: V0, X, V1, Y; the row goes away
      vi.spyOn(r.comp, "showAllValues").mockImplementation(() => {
         r.controller.showOther = false;
         const fresh = [1, 3].map(() => {
            const e = document.createElement("div");
            e.className = "selection-list-cell";
            e.tabIndex = -1;
            return e;
         });
         others.remove();
         r.body.insertBefore(fresh[0], r.cells[1]);
         r.body.appendChild(fresh[1]);
         r.comp.selectionValues = [old[0], revealed, old[1], revealed2];
         r.comp.updateTable();
      });

      press(r, others, "Enter");
      expect(document.activeElement).toBe(r.body.children[1]);
      expect(r.comp.cellTabIndex(revealed)).toBe(0);
   });

   it("opens the Others row with Space", async () => {
      const r = await rig({ n: 2, extras: ["others"] });
      const others = r.cells[r.cells.length - 1];
      const open = vi.spyOn(r.comp, "showAllValues").mockImplementation(() => {});

      press(r, others, " ");
      expect(open).toHaveBeenCalled();
   });
});

describe("VSSelection keyboard list: More and Others rows", () => {
   it("reaches the rows after the last cell and back", async () => {
      const r = await rig({ n: 5, extras: ["more", "others"] });
      // the table draws one cell past visibleValues (4): five cells, then More, then Others
      expect(r.cells.length).toBe(7);

      press(r, r.cells[4], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[5]);
      press(r, r.cells[5], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[6]);
      press(r, r.cells[6], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[6]);
      press(r, r.cells[6], "ArrowUp");
      expect(document.activeElement).toBe(r.cells[5]);
      press(r, r.cells[5], "ArrowUp");
      expect(document.activeElement).toBe(r.cells[4]);
   });

   it("gives an extra row tabindex 0 only when it was focused", async () => {
      const r = await rig({ n: 3, extras: ["others"] });
      press(r, r.cells[2], "ArrowDown");

      expect(r.comp.kbExtraTabIndex("others")).toBe(0);
      expect(r.comp.selectionValues.every(v => r.comp.cellTabIndex(v) === -1)).toBe(true);
   });

   it("lets Home and End go to the cells", async () => {
      const r = await rig({ n: 3, extras: ["others"] });

      press(r, r.cells[3], "Home");
      expect(document.activeElement).toBe(r.cells[0]);
      press(r, r.cells[0], "End");
      expect(document.activeElement).toBe(r.cells[2]);
   });
});

describe("VSSelection keyboard tree", () => {
   const treeValues = (): SelectionValueModel[] => {
      const child = makeSelectionValue({ label: "leaf", value: "leaf", level: 1 });
      const folder: CompositeSelectionValueModel = {
         ...makeSelectionValue({ label: "folder", value: "folder", level: 0 }),
         selectionList: { selectionValues: [child], formats: {}, measureMin: 0, measureMax: 0 }
      } as any;
      child.parentNode = folder;
      return [folder, child, makeSelectionValue({ label: "other", value: "other", level: 0 })];
   };

   it("opens a closed folder with Right and keeps focus on it", async () => {
      const r = await rig({ tree: true, vals: treeValues() });
      const update = vi.spyOn(r.comp, "updateSelectionValues").mockImplementation(() => {});

      press(r, r.cells[0], "ArrowRight");
      expect(r.controller.toggleNode).toHaveBeenCalledWith(r.comp.selectionValues[0]);
      expect(update).toHaveBeenCalled();
      expect(document.activeElement).toBe(r.cells[0]);
   });

   it("moves into an open folder with Right and out to its parent with Left", async () => {
      const r = await rig({ tree: true, vals: treeValues() });
      r.controller.isNodeOpen = vi.fn(v => v.value === "folder");

      press(r, r.cells[0], "ArrowRight");
      expect(document.activeElement).toBe(r.cells[1]);
      press(r, r.cells[1], "ArrowLeft");
      expect(document.activeElement).toBe(r.cells[0]);
   });

   it("closes an open folder with Left", async () => {
      const r = await rig({ tree: true, vals: treeValues() });
      r.controller.isNodeOpen = vi.fn(v => v.value === "folder");
      vi.spyOn(r.comp, "updateSelectionValues").mockImplementation(() => {});

      press(r, r.cells[0], "ArrowLeft");
      expect(r.controller.toggleNode).toHaveBeenCalled();
   });

   it("steps down the visible rows and toggles a leaf with Space", async () => {
      const r = await rig({ tree: true, vals: treeValues() });

      press(r, r.cells[0], "ArrowDown");
      expect(document.activeElement).toBe(r.cells[1]);
      press(r, r.cells[1], " ");
      expect(r.activate).toHaveBeenCalled();
   });
});

describe("VSSelection keyboard list: scrolling", () => {
   const rect = (top: number, bottom: number) => ({ top, bottom, height: bottom - top, left: 0, right: 0, width: 0 });

   async function scrolling(cellTop: number, cellBottom: number) {
      const r = await rig();
      Object.defineProperty(r.body, "offsetHeight", { value: 100 });
      r.body.getBoundingClientRect = () => rect(0, 100) as any;
      r.cells[1].getBoundingClientRect = () => rect(cellTop, cellBottom) as any;
      const bar = document.createElement("div");
      r.comp.verticalScrollWrapper = { nativeElement: bar } as any;
      return { ...r, bar };
   }

   it("scrolls a cell below the view into it and keeps the scrollbar with it", async () => {
      const r = await scrolling(90, 120);
      r.body.scrollTop = 0;

      press(r, r.cells[0], "ArrowDown");
      expect(r.body.scrollTop).toBe(20);
      expect(r.bar.scrollTop).toBe(20);
   });

   it("scrolls a cell above the view into it", async () => {
      const r = await scrolling(-30, -10);
      r.body.scrollTop = 50;

      press(r, r.cells[0], "ArrowDown");
      expect(r.body.scrollTop).toBe(20);
   });

   it("does not scroll a cell that is already visible", async () => {
      const r = await scrolling(20, 40);
      r.body.scrollTop = 0;

      press(r, r.cells[0], "ArrowDown");
      expect(r.body.scrollTop).toBe(0);
   });

   it("never scrolls above the top", async () => {
      const r = await scrolling(-30, -10);
      r.body.scrollTop = 5;

      press(r, r.cells[0], "ArrowDown");
      expect(r.body.scrollTop).toBe(0);
   });

   it("moves the scrollbar when the browser scrolled the body to a focused cell", async () => {
      const r = await scrolling(0, 10);
      r.body.scrollTop = 40;
      r.comp.onBodyFocusIn({ target: r.cells[1] } as any);

      expect(r.bar.scrollTop).toBe(40);
   });
});

describe("VSSelection modern dropdown keys (#84653)", () => {
   async function dd(n = 5) {
      const r = await rig({ n, model: { dropdown: true, maxMode: false, hidden: false } });
      // the model setter closes a dropdown; open the panel as the operator did with Enter
      r.comp.model.hidden = false;
      expect(r.comp.ddOpen).toBe(true);
      const header = document.createElement("div");
      document.body.appendChild(header);
      r.comp.ddHeader = { nativeElement: header } as any;
      const key = (k: string) => {
         const event = new KeyboardEvent("keydown", { key: k, bubbles: true, cancelable: true });
         Object.defineProperty(event, "target", { value: header });
         r.comp.ddHeaderKeydown(event);
         return event;
      };
      const active = () => r.comp.selectionValues.findIndex(v =>
         r.comp.selectedCells.has(r.comp.getIdentifier(v)));
      return { ...r, header, key, active };
   }

   it("moves the active cell down and up one per key press, however many presses", async () => {
      const r = await dd();

      for(let i = 0; i < 4; i++) {
         r.key("ArrowDown");
         expect(r.active()).toBe(i);
      }

      r.key("ArrowUp");
      expect(r.active()).toBe(2);
   });

   it("stops at the last cell", async () => {
      const r = await dd(3);

      for(let i = 0; i < 6; i++) {
         r.key("ArrowDown");
      }

      expect(r.active()).toBe(2);
   });

   it("jumps to the last and first cell with End and Home", async () => {
      const r = await dd();

      expect(r.key("End").defaultPrevented).toBe(true);
      expect(r.active()).toBe(4);
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(4));
      r.key("Home");
      expect(r.active()).toBe(0);
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(0));
   });

   it("leaves Home and End alone while the panel is closed", async () => {
      const r = await rig({ model: { dropdown: true, maxMode: false, hidden: true } });
      expect(r.comp.ddOpen).toBe(false);
      const header = document.createElement("div");
      r.comp.ddHeader = { nativeElement: header } as any;
      const event = new KeyboardEvent("keydown", { key: "End", cancelable: true });
      Object.defineProperty(event, "target", { value: header });
      r.comp.ddHeaderKeydown(event);

      expect(event.defaultPrevented).toBe(false);
   });

   it("selects the active cell with Space and closes with Escape", async () => {
      const r = await dd();
      r.key("ArrowDown");
      r.key("ArrowDown");
      const select = vi.spyOn(r.comp, "updateSelectionState").mockImplementation(() => {});

      r.key(" ");
      expect(select).toHaveBeenCalledWith(r.comp.selectionValues[1]);

      const close = vi.spyOn(r.comp, "ddClose");
      r.key("Escape");
      expect(close).toHaveBeenCalledWith(true);
      expect(r.comp.ddActiveDescendant).toBeNull();
   });

   it("follows the active cell when a selection re-sorts it to the top", async () => {
      const r = await dd();
      r.key("ArrowDown");
      r.key("ArrowDown");
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(1));

      // Space selects v1 and the refreshed list draws it first: v1, v0, v2, v3, v4
      const [v0, v1, ...rest] = r.comp.selectionValues;
      r.controller.visibleValues = [v1, v0, ...rest];
      r.comp.updateSelectionValues();

      expect(r.active()).toBe(0);
      expect(r.comp.lastCellSelectedIndex).toBe(0);
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(0));

      // the next Down goes to the neighbour of the cell's new position, v0
      r.key("ArrowDown");
      expect(r.active()).toBe(1);
      expect(r.comp.selectionValues[1].value).toBe("v0");
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(1));
   });

   it("has no active descendant until an arrow key moves into the panel", async () => {
      const r = await dd();

      expect(r.comp.ddActiveDescendant).toBeNull();
   });
});


describe("VSSelection keyboard extras: type-ahead, PageUp/PageDown, Ctrl+A (#84679)", () => {
   const named = (...labels: string[]) =>
      labels.map((l, i) => makeSelectionValue({ label: l, value: "v" + i, state: 8 }));
   const focused = (r: Rig) => r.cells.findIndex(c => c === document.activeElement);

   beforeEach(() => {
      vi.useFakeTimers({ toFake: ["Date"] });
   });

   afterEach(() => {
      vi.useRealTimers();
   });

   describe("type-ahead", () => {
      it("moves to the next label that starts with the typed letter, case-insensitively, without activating", async () => {
         const r = await rig({ vals: named("Apple", "banana", "Cherry", "Blueberry", "date") });

         const event = press(r, r.cells[0], "B");
         expect(focused(r)).toBe(1);
         expect(event.defaultPrevented).toBe(true);
         expect(r.activate).not.toHaveBeenCalled();
      });

      it("builds a prefix inside the window and resets after 700 ms", async () => {
         const r = await rig({ vals: named("Apple", "banana", "Cherry", "Blueberry", "date") });

         press(r, r.cells[0], "b");
         press(r, r.cells[1], "l");
         expect(focused(r)).toBe(3);

         vi.setSystemTime(Date.now() + 701);
         press(r, r.cells[3], "d");
         expect(focused(r)).toBe(4);
      });

      it("cycles through the labels of a letter when it is repeated, wrapping around", async () => {
         const r = await rig({ vals: named("Apple", "banana", "Blue", "Black", "date") });

         press(r, r.cells[0], "b");
         expect(focused(r)).toBe(1);
         press(r, r.cells[1], "b");
         expect(focused(r)).toBe(2);
         press(r, r.cells[2], "b");
         expect(focused(r)).toBe(3);
         press(r, r.cells[3], "b");
         expect(focused(r)).toBe(1);
      });

      it("stays put but still consumes the key when nothing matches", async () => {
         const r = await rig({ vals: named("Apple", "banana") });
         const event = press(r, r.cells[0], "z");

         expect(focused(r)).toBe(0);
         expect(event.defaultPrevented).toBe(true);
      });

      it("treats Space as part of the prefix while a prefix is being typed, and as activate otherwise", async () => {
         const r = await rig({ vals: named("New York", "Newark", "Nevada", "Oslo") });

         press(r, r.cells[3], " ");
         expect(r.activate).toHaveBeenCalledTimes(1);

         r.activate.mockClear();
         press(r, r.cells[3], "n");
         press(r, r.cells[0], "e");
         press(r, r.cells[1], "w");
         press(r, r.cells[1], " ");
         expect(r.activate).not.toHaveBeenCalled();
         expect(focused(r)).toBe(0);

         vi.setSystemTime(Date.now() + 701);
         press(r, r.cells[0], " ");
         expect(r.activate).toHaveBeenCalledTimes(1);
      });

      it("ignores keys with ctrl, alt or meta, and Shift+Space", async () => {
         const r = await rig({ vals: named("Apple", "banana") });

         for(const extra of [{ ctrlKey: true }, { altKey: true }, { metaKey: true }]) {
            const event = press(r, r.cells[0], "b", extra);
            expect(event.defaultPrevented).toBe(false);
            expect(focused(r)).toBe(0);
         }

         const space = press(r, r.cells[0], " ", { shiftKey: true });
         expect(space.defaultPrevented).toBe(false);
         expect(r.activate).not.toHaveBeenCalled();
      });

      it("accepts a capital letter typed with Shift", async () => {
         const r = await rig({ vals: named("Apple", "banana") });

         press(r, r.cells[0], "B", { shiftKey: true });
         expect(focused(r)).toBe(1);
      });

      it("walks tree rows in the order they are drawn", async () => {
         const r = await rig({ tree: true, vals: named("Europe", "Asia", "Africa") });

         press(r, r.cells[0], "a");
         expect(focused(r)).toBe(1);
         press(r, r.cells[1], "a");
         expect(focused(r)).toBe(2);
      });

      it("does nothing in Classic or on a disabled list", async () => {
         for(const model of [{ vizModern: false }, { enabled: false }]) {
            const r = await rig({ vals: named("Apple", "banana"), model });
            const event = press(r, r.cells[0], "b");

            expect(event.defaultPrevented).toBe(false);
            expect(focused(r)).toBe(0);
         }
      });

      it("starts from the first cell when the key is typed on the More row", async () => {
         const r = await rig({ vals: named("Apple", "banana", "Cherry"), extras: ["more"] });
         const more = r.cells[r.cells.length - 1];

         press(r, more, "a");
         expect(focused(r)).toBe(0);
      });
   });

   describe("PageUp and PageDown", () => {
      it("move by a page of cells (body height over cell height) and scroll to the cell", async () => {
         const r = await rig({ n: 20 });
         vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(54);
         const scroll = vi.spyOn(r.comp as any, "kbScrollIntoView");

         const down = press(r, r.cells[0], "PageDown");
         expect(down.defaultPrevented).toBe(true);
         expect(focused(r)).toBe(3);
         expect(scroll).toHaveBeenCalledWith(r.cells[3]);
         press(r, r.cells[3], "PageDown");
         expect(focused(r)).toBe(6);
         press(r, r.cells[6], "PageUp");
         expect(focused(r)).toBe(3);
      });

      it("clamps at the first and last cell and moves at least one cell", async () => {
         const r = await rig({ n: 5 });
         vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(54);

         press(r, r.cells[3], "PageDown");
         expect(focused(r)).toBe(4);
         press(r, r.cells[4], "PageUp");
         press(r, r.cells[1], "PageUp");
         expect(focused(r)).toBe(0);

         vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(2);
         press(r, r.cells[0], "PageDown");
         expect(focused(r)).toBe(1);
      });

      it("keeps the column in a grid list", async () => {
         const r = await rig({ n: 20, model: { numCols: 2 } });
         vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(36);

         press(r, r.cells[1], "PageDown");
         expect(focused(r)).toBe(5);
      });

      it("works in a tree and ignores Shift", async () => {
         const r = await rig({ tree: true, n: 10 });
         vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(36);

         press(r, r.cells[0], "PageDown");
         expect(focused(r)).toBe(2);
         const shifted = press(r, r.cells[2], "PageDown", { shiftKey: true });
         expect(shifted.defaultPrevented).toBe(false);
         expect(focused(r)).toBe(2);
      });
   });

   describe("Ctrl+A", () => {
      async function multi(model: any = {}) {
         const r = await rig({ n: 4, model });
         vi.spyOn(r.comp, "ddSelectAllVisible", "get").mockReturnValue(true);
         const all = vi.spyOn(r.comp, "onSelectAll").mockImplementation(() => {});
         return { ...r, all };
      }

      it("runs the select-all path on a multi-select list, with Ctrl or Cmd", async () => {
         const r = await multi();

         expect(press(r, r.cells[1], "a", { ctrlKey: true }).defaultPrevented).toBe(true);
         expect(r.all).toHaveBeenCalledTimes(1);
         press(r, r.cells[1], "A", { metaKey: true });
         expect(r.all).toHaveBeenCalledTimes(2);
      });

      it("leaves single selection, a tree and a hidden select-all action to the browser", async () => {
         const single = await multi({ singleSelection: true });
         expect(press(single, single.cells[0], "a", { ctrlKey: true }).defaultPrevented).toBe(false);
         expect(single.all).not.toHaveBeenCalled();

         const tree = await rig({ tree: true, n: 3 });
         vi.spyOn(tree.comp, "ddSelectAllVisible", "get").mockReturnValue(true);
         const treeAll = vi.spyOn(tree.comp, "onSelectAll").mockImplementation(() => {});
         expect(press(tree, tree.cells[0], "a", { ctrlKey: true }).defaultPrevented).toBe(false);
         expect(treeAll).not.toHaveBeenCalled();

         const hidden = await rig({ n: 3 });
         const hiddenAll = vi.spyOn(hidden.comp, "onSelectAll").mockImplementation(() => {});
         expect(press(hidden, hidden.cells[0], "a", { ctrlKey: true }).defaultPrevented).toBe(false);
         expect(hiddenAll).not.toHaveBeenCalled();
      });

      it("ignores other modifier combinations and Classic", async () => {
         const r = await multi();

         for(const extra of [{ ctrlKey: true, shiftKey: true }, { ctrlKey: true, altKey: true },
                             { ctrlKey: true, metaKey: true }])
         {
            expect(press(r, r.cells[0], "a", extra).defaultPrevented).toBe(false);
         }

         expect(r.all).not.toHaveBeenCalled();

         const classic = await multi({ vizModern: false });
         press(classic, classic.cells[0], "a", { ctrlKey: true });
         expect(classic.all).not.toHaveBeenCalled();
      });

      it("never consumes Tab", async () => {
         const r = await multi();
         expect(press(r, r.cells[0], "Tab").defaultPrevented).toBe(false);
      });
   });
});

describe("VSSelection dropdown panel keyboard extras (#84679)", () => {
   const labels = ["Apple", "banana", "Cherry", "Blueberry", "date", "Elder", "Fig", "Grape"];

   beforeEach(() => {
      vi.useFakeTimers({ toFake: ["Date"] });
   });

   afterEach(() => {
      vi.useRealTimers();
   });

   async function dd(open = true) {
      const vals = labels.map((l, i) => makeSelectionValue({ label: l, value: "v" + i, state: 8 }));
      const r = await rig({ vals, model: { dropdown: true, maxMode: false, hidden: !open } });
      r.comp.model.hidden = !open;
      const header = document.createElement("div");
      document.body.appendChild(header);
      r.comp.ddHeader = { nativeElement: header } as any;
      vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(54);
      vi.spyOn(r.comp, "ddSelectAllVisible", "get").mockReturnValue(true);
      const all = vi.spyOn(r.comp, "onSelectAll").mockImplementation(() => {});
      const key = (k: string, extra: any = {}) => {
         const event = new KeyboardEvent("keydown", { key: k, bubbles: true, cancelable: true, ...extra });
         Object.defineProperty(event, "target", { value: header });
         r.comp.ddHeaderKeydown(event);
         return event;
      };
      const active = () => r.comp.selectionValues.findIndex(v =>
         r.comp.selectedCells.has(r.comp.getIdentifier(v)));
      return { ...r, key, active, all, header };
   }

   it("moves the active cell by type-ahead, keeping DOM focus on the field", async () => {
      const r = await dd();

      r.key("b");
      expect(r.active()).toBe(1);
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(1));
      r.key("l");
      expect(r.active()).toBe(3);
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(3));
   });

   it("appends Space to a typed prefix instead of selecting, and selects once the buffer is stale", async () => {
      const r = await dd();
      const select = vi.spyOn(r.comp, "updateSelectionState").mockImplementation(() => {});

      r.key("b");
      r.key(" ");
      expect(select).not.toHaveBeenCalled();

      vi.setSystemTime(Date.now() + 701);
      r.key(" ");
      expect(select).toHaveBeenCalledTimes(1);
   });

   it("ignores typing while the panel is closed", async () => {
      const r = await dd(false);

      expect(r.key("b").defaultPrevented).toBe(false);
      expect(r.active()).toBe(-1);
   });

   it("moves by a page with PageDown and PageUp, scrolling the cell into view", async () => {
      const r = await dd();
      const scroll = vi.spyOn(r.comp as any, "scrollNavCellIntoView");

      expect(r.key("PageDown").defaultPrevented).toBe(true);
      expect(r.active()).toBe(2);
      expect(scroll).toHaveBeenCalled();
      r.key("PageDown");
      expect(r.active()).toBe(5);
      r.key("PageDown");
      r.key("PageDown");
      expect(r.active()).toBe(7);
      r.key("PageUp");
      expect(r.active()).toBe(4);
      expect(r.comp.ddActiveDescendant).toBe(r.comp.ddOptionId(4));
   });

   it("leaves the page keys alone while closed", async () => {
      const r = await dd(false);

      expect(r.key("PageDown").defaultPrevented).toBe(false);
   });

   it("selects all with Ctrl+A only while the panel is open", async () => {
      const open = await dd();
      expect(open.key("a", { ctrlKey: true }).defaultPrevented).toBe(true);
      expect(open.all).toHaveBeenCalledTimes(1);
      open.key("a", { ctrlKey: true, shiftKey: true });
      expect(open.all).toHaveBeenCalledTimes(1);

      const closed = await dd(false);
      expect(closed.key("a", { ctrlKey: true }).defaultPrevented).toBe(false);
      expect(closed.all).not.toHaveBeenCalled();
   });

   it("does not select all in single selection", async () => {
      const r = await dd();
      r.comp.model.singleSelection = true;

      expect(r.key("a", { metaKey: true }).defaultPrevented).toBe(false);
      expect(r.all).not.toHaveBeenCalled();
   });

   it("ignores keys that come from the search box", async () => {
      const r = await dd();
      const input = document.createElement("input");
      const event = new KeyboardEvent("keydown", { key: "b", bubbles: true, cancelable: true });
      Object.defineProperty(event, "target", { value: input });
      r.comp.ddHeaderKeydown(event);

      expect(event.defaultPrevented).toBe(false);
      expect(r.active()).toBe(-1);
   });
});

describe("VSSelection keyboard extras, review follow-ups (#84679)", () => {
   const named = (...labels: string[]) =>
      labels.map((l, i) => makeSelectionValue({ label: l, value: "v" + i, state: 8 }));
   const focused = (r: Rig) => r.cells.findIndex(c => c === document.activeElement);
   const altGr = (extra: any = {}) => ({ ctrlKey: true, altKey: true, ...extra });

   beforeEach(() => {
      vi.useFakeTimers({ toFake: ["Date"] });
   });

   afterEach(() => {
      vi.useRealTimers();
   });

   it("ends type-ahead on a navigation key, so the next Space activates", async () => {
      for(const nav of ["ArrowDown", "ArrowUp", "ArrowRight", "ArrowLeft", "Home", "End",
                        "PageDown", "PageUp", "Enter", "Escape", "Tab"])
      {
         const r = await rig({ vals: named("Apple", "banana", "Cherry"), model: { numCols: 2 } });
         press(r, r.cells[0], "b");
         press(r, r.cells[1], nav);
         r.activate.mockClear();
         press(r, r.cells[document.activeElement === r.cells[2] ? 2 : 1], " ");
         expect(r.activate, nav).toHaveBeenCalledTimes(1);
         document.body.innerHTML = "";
      }
   });

   it("ends type-ahead when focus leaves the list", async () => {
      const r = await rig({ vals: named("Apple", "banana") });
      press(r, r.cells[0], "b");
      r.comp.kbTypeReset();
      press(r, r.cells[1], " ");

      expect(r.activate).toHaveBeenCalledTimes(1);
   });

   it("does not let a letter that matches nothing extend the window for Space", async () => {
      const r = await rig({ vals: named("Apple", "banana") });

      press(r, r.cells[0], "b");
      vi.setSystemTime(Date.now() + 500);
      press(r, r.cells[1], "z");
      vi.setSystemTime(Date.now() + 300);
      press(r, r.cells[1], " ");

      expect(r.activate).toHaveBeenCalledTimes(1);
   });

   it("takes an AltGr character as text but keeps a real Ctrl+Alt shortcut ignored", async () => {
      const r = await rig({ vals: named("Apple", "łódź", "Cherry") });
      const state = (on: boolean) => ({ getModifierState: (k: string) => on && k === "AltGraph" });
      const send = (key: string, on: boolean) => {
         r.cells[0].focus();
         const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true, ...altGr() });
         Object.defineProperty(event, "getModifierState", { value: state(on).getModifierState });
         Object.defineProperty(event, "target", { value: r.cells[0] });
         r.comp.onBodyKeydown(event);
         return event;
      };

      expect(send("ł", true).defaultPrevented).toBe(true);
      expect(focused(r)).toBe(1);
      vi.setSystemTime(Date.now() + 701);
      r.cells[0].focus();
      expect(send("c", false).defaultPrevented).toBe(false);
      expect(focused(r)).toBe(0);
   });

   it("pages by one cell when the body height or column count is not a number", async () => {
      const r = await rig({ n: 6 });
      (r.comp.model as any).numCols = undefined;
      vi.spyOn(r.comp, "getBodyHeight").mockReturnValue(NaN);

      press(r, r.cells[0], "PageDown");
      expect(focused(r)).toBe(1);
   });

   it("keeps Alt+ArrowDown opening the dropdown and ignores Alt+PageDown", async () => {
      const r = await rig({ model: { dropdown: true, maxMode: false, hidden: true } });
      r.comp.model.hidden = true;
      const header = document.createElement("div");
      r.comp.ddHeader = { nativeElement: header } as any;
      const toggle = vi.spyOn(r.comp, "ddToggle").mockImplementation(() => {});
      const key = (k: string, extra: any) => {
         const event = new KeyboardEvent("keydown", { key: k, cancelable: true, ...extra });
         Object.defineProperty(event, "target", { value: header });
         r.comp.ddHeaderKeydown(event);
         return event;
      };

      expect(key("ArrowDown", { altKey: true }).defaultPrevented).toBe(true);
      expect(toggle).toHaveBeenCalledTimes(1);

      r.comp.model.hidden = false;
      expect(key("PageDown", { altKey: true }).defaultPrevented).toBe(false);
   });
});
