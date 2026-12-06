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
 * CalcDataPane — Bug #83370: veil the group popup while a dialog is open, and reset the flag
 *
 * Criteria (criteria.md / issue 83370):
 *   1c, B1.2  the group popup's .dropdown-pane has dropdown-pane--behind-dialog exactly while
 *             dialogOpened is true
 *   4b, B2.2  dialogOpened is false after a popup opens and after it closes
 *
 * HTTP: no HTTP — local state
 */

import { DebugElement, getDebugNode } from "@angular/core";
import userEvent from "@testing-library/user-event";
import { of } from "rxjs";
import { DateLevelExamplesService } from "../../../common/services/date-level-examples.service";
import { CellBindingInfo } from "../../data/table/cell-binding-info";
import { createCellBinding, renderCalcDataPane } from "./calc-data-pane.component.test-helpers";

const VEIL = "dropdown-pane--behind-dialog";

afterEach(() => {
   vi.restoreAllMocks();
   document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
});

async function openGroupPopup() {
   vi.spyOn(DateLevelExamplesService.prototype, "loadDateLevelExamples")
      .mockReturnValue(of({ dateLevelExamples: {} } as any));
   const cellBinding = createCellBinding();
   cellBinding.type = CellBindingInfo.BIND_COLUMN;
   cellBinding.btype = CellBindingInfo.GROUP;
   const rendered = await renderCalcDataPane({ _cellBinding: cellBinding });
   const button = rendered.container.querySelector(".group_edit_id button") as HTMLElement;
   await userEvent.click(button);
   await new Promise(resolve => setTimeout(resolve, 10));
   rendered.fixture.detectChanges();
   return rendered;
}

describe("CalcDataPane — Bug #83370 veil and flag reset", () => {
   it("[1c/B1.2] should veil the group popup exactly while a dialog is open", async () => {
      const { fixture, comp } = await openGroupPopup();
      const pane = () => document.querySelector(".dropdown-pane");

      expect(pane()).toBeTruthy();
      expect(pane()!.classList.contains(VEIL)).toBe(false);

      comp.dialogOpened = true;
      fixture.detectChanges();
      expect(pane()!.classList.contains(VEIL)).toBe(true);

      comp.dialogOpened = false;
      fixture.detectChanges();
      expect(pane()!.classList.contains(VEIL)).toBe(false);
   });

   it("[1c/B1.2] should follow dialogOpen emitted by calc-group-option", async () => {
      const { fixture, comp } = await openGroupPopup();
      const debug = getDebugNode(document.querySelector("calc-group-option")!) as DebugElement;

      debug.triggerEventHandler("dialogOpen", true);
      fixture.detectChanges();
      expect(comp.dialogOpened).toBe(true);
      expect(document.querySelector(".dropdown-pane")!.classList.contains(VEIL)).toBe(true);

      debug.triggerEventHandler("dialogOpen", false);
      fixture.detectChanges();
      expect(document.querySelector(".dropdown-pane")!.classList.contains(VEIL)).toBe(false);
   });

   it("[4b/B2.2] should clear a stuck dialog flag when a popup opens", async () => {
      const { comp } = await renderCalcDataPane();
      comp.dialogOpened = true;

      comp.toggled(true);

      expect(comp.dialogOpened).toBe(false);
   });

   it("[4b/B2.2] should clear a stuck dialog flag when a popup closes", async () => {
      const { comp } = await renderCalcDataPane();
      comp.dialogOpened = true;
      comp.dropDownIndex = 0;

      comp.toggled(false);

      expect(comp.dialogOpened).toBe(false);
   });

   it("[4b/B2.2] should clear the flag when the popup opens through its button", async () => {
      const { comp } = await openGroupPopup();

      // a stale flag from an earlier popup session is gone once the popup was opened
      expect(comp.dialogOpened).toBe(false);
   });
});
