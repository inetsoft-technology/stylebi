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
 * ViewerAppComponent — Bookmarks in the modern look (Bug #84351)
 *
 *   G   the single delete confirm: "Delete bookmark", Delete / Cancel, danger Delete, Cancel focused,
 *       the name in bold; Classic keeps Confirm and Yes / No
 *   F6  Delete Bookmarks: modern sends the delete event with no second confirm; Classic confirms
 *   C6b focus goes back to the Bookmarks toolbar button when a dialog opened from the pane closes
 *       or is dismissed (modern look only)
 */

import { Subject } from "rxjs";
import { waitFor } from "@testing-library/angular";
import { AnnotationFilterOption } from "./model/remove-annotations-condition";

import {
   VS_CLIENT_MOCK,
   MODAL_MOCK,
   DIALOG_SERVICE_MOCK,
   resetMocks,
   renderComponent,
} from "./viewer-app.test-fixtures";

const DELETE_MATCHED = "/events/vs/bookmark/delete-matched-bookmarks";
const CONDITION = { filterOption: AnnotationFilterOption.OLDER_THAN, filterTime: "2026-01-01" };

beforeEach(() => {
   resetMocks();
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
});

function modalResult(result: Promise<any>, instance: any = { onCommit: new Subject<string>() }) {
   MODAL_MOCK.open.mockImplementation(() => ({
      result,
      componentInstance: instance,
      close: vi.fn(),
      dismiss: vi.fn(),
   }));
   return instance;
}

describe("ViewerAppComponent — single delete confirm (#84351 G)", () => {
   it("modern: Delete bookmark, Delete / Cancel with the symbols yes / no, danger Delete, Cancel focused, bold name", async () => {
      document.body.classList.add("viz-shell");
      const dialog = modalResult(Promise.resolve("no"));
      const { comp } = await renderComponent();

      comp.deleteBookmark(<any> { name: "Team view", currentBookmark: false });

      expect(dialog.title).toBe("_#(js:Delete bookmark)");
      expect(dialog.options).toEqual([{ symbol: "yes", label: "_#(js:Delete)" },
                                      { symbol: "no", label: "_#(js:Cancel)" }]);
      expect(dialog.destructiveSymbol).toBe("yes");
      expect(dialog.focusSymbol).toBe("no");
      expect(dialog.emphasize).toBe("Team view");
      expect(MODAL_MOCK.open).toHaveBeenCalledWith(
         expect.anything(),
         expect.objectContaining({ windowClass: "delete-bookmark-confirm-dialog",
                                   backdropClass: "delete-bookmark-confirm-dialog-backdrop" }));
   });

   it("classic: Confirm with Yes / No and none of the new options", async () => {
      const dialog = modalResult(Promise.resolve("no"));
      const { comp } = await renderComponent();

      comp.deleteBookmark(<any> { name: "Team view", currentBookmark: false });

      expect(dialog.title).toBe("_#(js:Confirm)");
      expect(dialog.options).toEqual([{ symbol: "yes", label: "_#(js:Yes)" },
                                      { symbol: "no", label: "_#(js:No)" }]);
      expect(dialog.destructiveSymbol).toBeUndefined();
      expect(dialog.emphasize).toBeUndefined();
   });

   it("modern: the Delete symbol still sends the delete event", async () => {
      document.body.classList.add("viz-shell");
      modalResult(Promise.resolve("yes"));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.deleteBookmark(<any> { name: "TestBK", currentBookmark: false });

      await waitFor(() => expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         "/events/vs/bookmark/delete-bookmark", expect.any(Object)));
   });
});

describe("ViewerAppComponent — single delete closes the pane (#84351 C6b)", () => {
   it("modern: the pane closes before the single confirm opens, classic leaves it open", async () => {
      document.body.classList.add("viz-shell");
      modalResult(Promise.resolve("no"));
      const { comp } = await renderComponent();
      const close = vi.fn();
      comp.bookmarkDropdownBtn = <any> { close };
      comp.deleteBookmark(<any> { name: "A", currentBookmark: false });
      expect(close).toHaveBeenCalledTimes(1);

      document.body.classList.remove("viz-shell");
      close.mockClear();
      comp.deleteBookmark(<any> { name: "A", currentBookmark: false });
      expect(close).not.toHaveBeenCalled();
   });
});

describe("ViewerAppComponent — deleteBookMarks modern branch (#84351 F6)", () => {
   it("modern: sends the delete event directly, with no confirm dialog", async () => {
      document.body.classList.add("viz-shell");
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();
      MODAL_MOCK.open.mockClear();

      comp.deleteBookMarks(<any> CONDITION);

      expect(MODAL_MOCK.open).not.toHaveBeenCalled();
      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         DELETE_MATCHED, expect.objectContaining({ condition: CONDITION, confirmed: false }));
   });

   it("classic: asks the second confirm and sends the event only after Yes", async () => {
      const dialog = modalResult(Promise.resolve("yes"));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.deleteBookMarks(<any> CONDITION);

      expect(MODAL_MOCK.open).toHaveBeenCalledOnce();
      expect(dialog.options.map((o: any) => o.symbol)).toEqual(["yes", "no"]);
      await waitFor(() => expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         DELETE_MATCHED, expect.any(Object)));
   });

   it("classic: No sends nothing", async () => {
      modalResult(Promise.resolve("no"));
      const { comp } = await renderComponent();
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.deleteBookMarks(<any> CONDITION);
      await Promise.resolve();
      await Promise.resolve();

      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith(DELETE_MATCHED, expect.anything());
   });
});

describe("ViewerAppComponent — focus returns to the Bookmarks button (#84351 C6b)", () => {
   function button(): HTMLButtonElement {
      const b = document.createElement("button");
      document.body.appendChild(b);
      return b;
   }

   afterEach(() => document.querySelectorAll("body > button").forEach(b => b.remove()));

   it("modern: Edit returns focus when the dialog closes, and when it is dismissed", async () => {
      document.body.classList.add("viz-shell");
      const { comp } = await renderComponent();
      const toolbar = button();
      comp.bookmarkDropdownBtnElement = <any> { nativeElement: toolbar };
      comp.bookmarkDropdownBtn = <any> { close: vi.fn() };
      const focus = vi.spyOn(toolbar, "focus");

      DIALOG_SERVICE_MOCK.open.mockReturnValue({ result: Promise.resolve({ name: "A" }) });
      comp.editBookmark(<any> { name: "A" });
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(1));

      DIALOG_SERVICE_MOCK.open.mockReturnValue({ result: Promise.reject("cancel") });
      comp.editBookmark(<any> { name: "A" });
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(2));
   });

   it("modern: Save as New and Delete Bookmarks return focus on close and on dismiss", async () => {
      document.body.classList.add("viz-shell");
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.securityEnabled = true;
      comp.principal = "admin^^^host_org";
      const toolbar = button();
      comp.bookmarkDropdownBtnElement = <any> { nativeElement: toolbar };
      const focus = vi.spyOn(toolbar, "focus");

      DIALOG_SERVICE_MOCK.open.mockReturnValue({ result: Promise.reject("cancel") });
      comp.addBookmark();
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(1));

      modalResult(Promise.reject("cancel"));
      comp.deleteBookmarkByCondition();
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(2));

      modalResult(Promise.resolve(CONDITION));
      comp.deleteBookmarkByCondition();
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(3));
   });

   it("modern: the single delete confirm returns focus on Cancel and on Delete", async () => {
      document.body.classList.add("viz-shell");
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.bookmarkDropdownBtn = <any> { close: vi.fn() };
      const toolbar = button();
      comp.bookmarkDropdownBtnElement = <any> { nativeElement: toolbar };
      const focus = vi.spyOn(toolbar, "focus");

      modalResult(Promise.resolve("no"));
      comp.deleteBookmark(<any> { name: "A", currentBookmark: false });
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(1));

      modalResult(Promise.resolve("yes"));
      comp.deleteBookmark(<any> { name: "B", currentBookmark: false });
      await waitFor(() => expect(focus).toHaveBeenCalledTimes(2));
   });

   it("classic: no dialog moves the focus", async () => {
      const { comp } = await renderComponent();
      const toolbar = button();
      comp.bookmarkDropdownBtnElement = <any> { nativeElement: toolbar };
      comp.bookmarkDropdownBtn = <any> { close: vi.fn() };
      const focus = vi.spyOn(toolbar, "focus");

      DIALOG_SERVICE_MOCK.open.mockReturnValue({ result: Promise.resolve({ name: "A" }) });
      comp.editBookmark(<any> { name: "A" });
      await Promise.resolve();
      await Promise.resolve();

      expect(focus).not.toHaveBeenCalled();
   });
});
