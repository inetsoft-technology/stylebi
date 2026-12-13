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
import { ModalDismissReasons } from "@ng-bootstrap/ng-bootstrap";
import { Subject } from "rxjs";
import { FocusObjectEventModel } from "./model/focus-object-event-model";
import { NavigationKeys } from "./objects/navigation-keys";
import { ViewerAppComponent } from "./viewer-app.component";

/**
 * deleteBookmarkByCondition() opens the Remove Bookmarks dialog through NgbModal. Cancel and
 * the header x dismiss it with "cancel" and Escape dismisses it with ModalDismissReasons.ESC,
 * both of which reject NgbModalRef.result. The component must handle that rejection, or it
 * reaches Angular's ErrorHandler and is logged as "ERROR cancel" / "ERROR 1" (Bug #78162).
 */
describe("ViewerAppComponent — deleteBookmarkByCondition()", () => {
   let comp: any;
   let chained: Promise<any>;
   let result: Promise<any>;

   function openWith(settle: () => Promise<any>): void {
      result = settle();
      const originalThen = result.then.bind(result);

      // capture the promise the component derives from result, which is the one left
      // unhandled in the component when no rejection callback is passed
      (result as any).then = (onFulfilled?: any, onRejected?: any) => {
         chained = originalThen(onFulfilled, onRejected);
         return chained;
      };

      comp.modalService.open.mockReturnValue({ result });
   }

   beforeEach(() => {
      comp = Object.create(ViewerAppComponent.prototype);
      comp.modalService = { open: vi.fn() };
      comp.removeBookmarksDialog = {};
      comp.deleteBookMarks = vi.fn();
      chained = null;
   });

   it.each([
      ["Cancel / header x", "cancel"],
      ["Escape", ModalDismissReasons.ESC],
   ])("should handle dismissal by %s without a rejection", async (_label, reason) => {
      openWith(() => Promise.reject(reason));

      comp.deleteBookmarkByCondition();

      expect(comp.modalService.open).toHaveBeenCalledWith(comp.removeBookmarksDialog,
         expect.objectContaining({ windowClass: "remove-bookmarks-dialog" }));
      expect(chained).not.toBeNull();
      await expect(chained).resolves.toBeUndefined();
      expect(comp.deleteBookMarks).not.toHaveBeenCalled();
   });

   it("should delete bookmarks when the dialog is committed with a condition", async () => {
      const condition: any = { type: 0 };
      openWith(() => Promise.resolve(condition));

      comp.deleteBookmarkByCondition();
      await chained;

      expect(comp.deleteBookMarks).toHaveBeenCalledWith(condition);
   });

   it("should not delete bookmarks when the dialog closes with a null condition", async () => {
      openWith(() => Promise.resolve(null));

      comp.deleteBookmarkByCondition();
      await chained;

      expect(comp.deleteBookMarks).not.toHaveBeenCalled();
   });
});

/**
 * Escape returns an enlarged component to the dashboard, never closing the dashboard, and yields
 * to a dialog, a dropdown, a text field, an embedded host page and an already handled key.
 */
describe("ViewerAppComponent — Escape from an enlarged component", () => {
   let comp: any;
   let exit: ReturnType<typeof vi.fn>;

   function escape(target: any = document.body, defaultPrevented = false): any {
      return { target, defaultPrevented, preventDefault: vi.fn() };
   }

   beforeEach(() => {
      exit = vi.fn();
      comp = Object.create(ViewerAppComponent.prototype);
      comp.maxMode = true;
      comp.embed = false;
      comp.embedViewer = false;
      comp.vsObjectContainer = { getExitableMaxModeObject: () => ({}), exitActiveMaxMode: exit };
   });

   afterEach(() => {
      document.body.innerHTML = "";
   });

   it("returns to the dashboard and consumes the key", () => {
      const event = escape();

      comp.onEscapeExitMaxMode(event);

      expect(exit).toHaveBeenCalledTimes(1);
      expect(event.preventDefault).toHaveBeenCalled();
   });

   it("does nothing when no component is enlarged or none can be exited", () => {
      comp.maxMode = false;
      comp.onEscapeExitMaxMode(escape());
      comp.maxMode = true;
      comp.vsObjectContainer = { getExitableMaxModeObject: () => null, exitActiveMaxMode: exit };
      comp.onEscapeExitMaxMode(escape());

      expect(exit).not.toHaveBeenCalled();
   });

   it("leaves the key to a text field, a handled key and an embedded host page", () => {
      comp.onEscapeExitMaxMode(escape(document.createElement("input")));
      comp.onEscapeExitMaxMode(escape(document.createElement("textarea")));
      comp.onEscapeExitMaxMode(escape(document.body, true));
      comp.embed = true;
      comp.onEscapeExitMaxMode(escape());
      comp.embed = false;
      comp.embedViewer = true;
      comp.onEscapeExitMaxMode(escape());

      expect(exit).not.toHaveBeenCalled();
   });

   it("leaves the key to an open dialog or dropdown", () => {
      document.body.innerHTML = "<ngb-modal-window></ngb-modal-window>";
      comp.onEscapeExitMaxMode(escape());

      expect(exit).not.toHaveBeenCalled();
   });

   it("ignores an overlay container that is still mounted but not displayed", () => {
      document.body.innerHTML = "<div class=\"cdk-overlay-pane\" style=\"display: none\"></div>";
      comp.onEscapeExitMaxMode(escape());

      expect(exit).toHaveBeenCalledTimes(1);
   });
});

describe("ViewerAppComponent — accessibility-mode Tab", () => {
   let comp: any;
   let sent: FocusObjectEventModel[];

   const infoRun = (): any => ({
      text: "", x: 0, top: 0, width: 14, height: 14, ascent: 11, cssFont: "", color: "",
      kind: "symbol", path: "M0 0", tooltip: "About"
   });
   const chart = (absoluteName: string, infoCount: number): any => ({
      absoluteName, objectType: "VSChart", visible: true,
      richTitle: { offsetY: 0, rowHeights: [24], cells: [{ row: 0, x: 0, y: 0, lines: [{
         x: 0, top: 0, width: 200, height: 24,
         runs: Array.from({ length: infoCount }, () => infoRun())
      }] }] }
   });
   const input = (absoluteName: string, objectType: string): any =>
      ({ absoluteName, objectType, visible: true });

   function tab(shiftKey = false): void {
      comp.onKeyDown(<any> { keyCode: 9, shiftKey, ctrlKey: false, metaKey: false,
                             preventDefault: vi.fn(), stopPropagation: vi.fn() });
   }

   function steps(): [string, number, NavigationKeys][] {
      return sent.map(e => [e.focused?.absoluteName, e.index, e.key]);
   }

   beforeEach(() => {
      comp = Object.create(ViewerAppComponent.prototype);
      comp.accessible = true;
      comp.innerIndex = -1;
      comp.focusedToolbarButton = -1;
      comp.toolbarButtons = { length: 0, toArray: () => [] };
      comp.saveCurrentBookmarkDisabled = () => true;
      comp.renderer = { listen: vi.fn(() => vi.fn()) };
      comp.keyNavigation = new Subject<FocusObjectEventModel>();
      sent = [];
      comp.keyNavigation.subscribe((e: FocusObjectEventModel) => sent.push(e));
   });

   it("Tab walks a chart's info buttons then moves on", () => {
      comp.vsObjects = [input("CheckBox1", "VSCheckBox"), chart("Chart1", 2),
                        input("ComboBox1", "VSComboBox")];

      tab();
      tab();
      tab();
      tab();

      expect(steps()).toEqual([
         ["CheckBox1", -1, NavigationKeys.TAB],
         ["Chart1", 0, NavigationKeys.TAB],
         ["Chart1", 1, NavigationKeys.TAB],
         ["ComboBox1", -1, NavigationKeys.TAB]
      ]);
   });

   it("Shift+Tab enters at the last button", () => {
      comp.vsObjects = [input("CheckBox1", "VSCheckBox"), chart("Chart1", 2),
                        input("ComboBox1", "VSComboBox")];
      comp.focusedObject = comp.vsObjects[2];

      tab(true);
      tab(true);
      tab(true);

      expect(steps()).toEqual([
         ["Chart1", 1, NavigationKeys.SHIFT_TAB],
         ["Chart1", 0, NavigationKeys.SHIFT_TAB],
         ["CheckBox1", -1, NavigationKeys.SHIFT_TAB]
      ]);
   });

   it("counts the buttons of the chart's refreshed model", () => {
      comp.vsObjects = [chart("Chart1", 1), input("ComboBox1", "VSComboBox")];
      // the model was replaced after the chart took focus
      comp.focusedObject = chart("Chart1", 2);
      comp.innerIndex = 0;

      tab();

      expect(steps()).toEqual([["ComboBox1", -1, NavigationKeys.TAB]]);
   });

   it("a chart without info buttons is skipped as today", () => {
      const plain = { ...chart("Chart2", 0) };
      const untitled = { ...chart("Chart3", 0), richTitle: undefined };
      comp.vsObjects = [input("CheckBox1", "VSCheckBox"), plain, untitled,
                        input("ComboBox1", "VSComboBox")];
      comp.focusedObject = comp.vsObjects[0];

      tab();
      tab(true);

      expect(steps()).toEqual([
         ["ComboBox1", -1, NavigationKeys.TAB],
         ["CheckBox1", -1, NavigationKeys.SHIFT_TAB]
      ]);
   });
});
