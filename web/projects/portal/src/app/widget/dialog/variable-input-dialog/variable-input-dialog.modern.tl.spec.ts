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
 * VariableInputDialog, Modern visualization (body.viz-shell) behaviour.
 *   - captions: each variable is a flat .dlg-section; classic keeps the plain fieldset
 *   - footer reason: an out-of-range value disables OK and says why; classic keeps OK enabled
 *   - Enter does not submit while the reason is showing
 *   - keyboard: the first control takes focus on open
 */
import { fireEvent, render, screen } from "@testing-library/angular";

import { VariableInputDialog } from "./variable-input-dialog.component";
import { VariableInputDialogModel } from "./variable-input-dialog-model";
import { VariableInfo } from "../../../common/data/variable-info";
import { XSchema } from "../../../common/data/xschema";

function infos(): VariableInfo[] {
   return [
      { name: "Region", alias: "Region", type: XSchema.STRING, style: 0, value: [] },
      { name: "Year", alias: "Fiscal Year", type: XSchema.INTEGER, style: 0, value: ["2026"] }
   ];
}

async function renderDialog(modern: boolean) {
   document.body.classList.remove("viz-shell", "viz-classic");
   document.body.classList.add(modern ? "viz-shell" : "viz-classic");
   const model: VariableInputDialogModel = { varInfos: infos() };
   const result = await render(VariableInputDialog, { componentInputs: { model } });
   return { ...result, model };
}

describe("VariableInputDialog (modern look)", () => {
   afterEach(() => {
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   it("renders each variable as a flat dlg-section caption in the modern look", async () => {
      const { container } = await renderDialog(true);
      expect(container.querySelectorAll("fieldset.dlg-section").length).toBe(2);
   });

   it("keeps the plain fieldset without dlg-section in the classic look", async () => {
      const { container } = await renderDialog(false);
      expect(container.querySelectorAll("fieldset").length).toBe(2);
      expect(container.querySelectorAll(".dlg-section").length).toBe(0);
      expect(container.querySelector(".dialog-footer-reason")).toBeNull();
   });

   it("shows no footer reason and keeps OK enabled while every value is valid", async () => {
      const { container } = await renderDialog(true);
      expect(container.querySelector(".dialog-footer-reason")).toBeNull();
      expect((screen.getByText("_#(OK)") as HTMLButtonElement).disabled).toBe(false);
   });

   it("disables OK and gives the reason for an out-of-range integer", async () => {
      const { container, fixture } = await renderDialog(true);
      const year = container.querySelector<HTMLInputElement>("input#integer");
      fireEvent.input(year, { target: { value: "99999999999" } });
      fixture.detectChanges();

      const reason = container.querySelector(".dialog-footer-reason");
      expect(reason?.textContent).toContain("Fix the highlighted value to continue.");
      const ok = screen.getByText("_#(OK)") as HTMLButtonElement;
      expect(ok.disabled).toBe(true);
      expect(ok.getAttribute("aria-describedby")).toBe(reason.id);
   });

   it("does not commit while the reason shows (Enter path)", async () => {
      const { container, fixture } = await renderDialog(true);
      const commit = vi.fn();
      fixture.componentInstance.onCommit.subscribe(commit);
      fireEvent.input(container.querySelector<HTMLInputElement>("input#integer"),
                      { target: { value: "99999999999" } });
      fixture.detectChanges();
      fixture.componentInstance.saveChanges();
      expect(commit).not.toHaveBeenCalled();
   });

   it("does not gate OK on a one-of list that a range check cannot read", async () => {
      document.body.classList.remove("viz-shell", "viz-classic");
      document.body.classList.add("viz-shell");
      const model: VariableInputDialogModel = { varInfos: [
         { name: "S", alias: "Small", type: XSchema.SHORT, style: 0, value: ["1,2"], usedInOneOf: true }
      ] };
      const { container, fixture } = await render(VariableInputDialog, { componentInputs: { model } });
      fixture.detectChanges();
      expect(container.querySelector(".dialog-footer-reason")).toBeNull();
      expect((screen.getByText("_#(OK)") as HTMLButtonElement).disabled).toBe(false);
   });

   it("keeps OK enabled for the same value in the classic look", async () => {
      const { container, fixture } = await renderDialog(false);
      fireEvent.input(container.querySelector<HTMLInputElement>("input#integer"),
                      { target: { value: "99999999999" } });
      fixture.detectChanges();
      expect((screen.getByText("_#(OK)") as HTMLButtonElement).disabled).toBe(false);
   });

   it("moves focus to the first control on open in the modern look", async () => {
      const { container } = await renderDialog(true);
      await new Promise(resolve => setTimeout(resolve));
      expect(document.activeElement).toBe(container.querySelector("input#string"));
   });
});
