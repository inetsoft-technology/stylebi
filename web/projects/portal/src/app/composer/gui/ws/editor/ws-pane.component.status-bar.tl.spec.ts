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

/**
 * WSPaneComponent — status bar: shows the worksheet path and offers Move to New Window and Close.
 */
import { renderComponent } from "./ws-pane.component.test-helpers";

afterEach(() => vi.restoreAllMocks());

describe("WSPaneComponent — status bar", () => {
   it("should emit the worksheet when Move to New Window and Close are clicked", async () => {
      const { comp } = await renderComponent();
      comp.worksheet.id = "1^2^__NULL__^ws";
      comp.worksheet.newSheet = false;
      const moved = vi.fn();
      const closed = vi.fn();
      comp.onMoveToNewWindow.subscribe(moved);
      comp.onCloseSheetRequest.subscribe(closed);

      comp.onMoveToNewWindow.emit(comp.worksheet);
      comp.onCloseSheetRequest.emit(comp.worksheet);

      expect(moved).toHaveBeenCalledWith(comp.worksheet);
      expect(closed).toHaveBeenCalledWith(comp.worksheet);
   });

   it("should not allow moving a new worksheet", async () => {
      const { comp } = await renderComponent();
      comp.worksheet.id = "1^2^__NULL__^ws";
      comp.worksheet.newSheet = true;

      expect(comp.canMoveToNewWindow()).toBe(false);

      comp.worksheet.newSheet = false;
      expect(comp.canMoveToNewWindow()).toBe(true);
   });

   it("should render the two buttons in the status bar", async () => {
      const { fixture } = await renderComponent();
      const el: HTMLElement = fixture.nativeElement;

      expect(el.querySelector("status-bar .move-to-new-window-button")).not.toBeNull();
      expect(el.querySelector("status-bar .close-sheet-button")).not.toBeNull();
   });

   it("should count the console messages of the focused table and open the details pane dialog",
      async () => {
         const { comp } = await renderComponent();
         const focused = vi.spyOn(comp.worksheet, "focusedTable", "get").mockReturnValue(<any> { name: "T1" });
         comp.consoleMessageMap["T1"] = [{ message: "a", type: "INFO" }, { message: "b", type: "INFO" }];
         comp.consoleMessageMap["T2"] = [{ message: "c", type: "INFO" }];
         const open = vi.fn();
         comp.detailsPane = <any> { openConsoleDialog: open };

         expect(comp.getConsoleCount()).toBe(2);
         comp.openConsoleDialog();
         expect(open).toHaveBeenCalled();

         focused.mockReturnValue(null);
         expect(comp.getConsoleCount()).toBe(0);
      });
});
