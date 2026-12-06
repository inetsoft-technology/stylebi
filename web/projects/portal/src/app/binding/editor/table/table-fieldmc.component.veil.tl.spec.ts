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
 * TableFieldmc — Bug #83370: veil the popup while a dialog is open over it, and reset the flag
 *
 * Criteria (criteria.md / issue 83370):
 *   1a, B1.1  the Edit Dimension popup's .dropdown-pane has dropdown-pane--behind-dialog exactly
 *             while dialogOpened is true
 *   4a, B2.1  dialogOpened is false after the popup opens and after it closes, so a lost
 *             dialogOpen(false) cannot leave the veiled (pointer-events: none) popup inert
 *   B3.7      a dialog opened from the Edit Measure popup (aggregate-option dialogOpen) is
 *             forwarded to dialogOpened
 *
 * HTTP: no HTTP — local state
 */

import { DebugElement, getDebugNode } from "@angular/core";
import userEvent from "@testing-library/user-event";
import { of } from "rxjs";
import { DateLevelExamplesService } from "../../../common/services/date-level-examples.service";
import { TestUtils } from "../../../common/test/test-utils";
import {
   bindingServiceMock,
   createCrosstabModel,
   renderTableFieldmc,
} from "./table-fieldmc.component.test-helpers";

const VEIL = "dropdown-pane--behind-dialog";

// bindingServiceMock is shared by every spec in the worker, so set and restore objectType here
// instead of relying on (or leaking) what another spec left behind
const savedObjectType = bindingServiceMock.objectType;

beforeEach(() => {
   bindingServiceMock.objectType = "crosstab";
});

afterEach(() => {
   bindingServiceMock.objectType = savedObjectType;
   vi.restoreAllMocks();
});

async function openPopup(fieldType: string, field?: any) {
   // the popup content (group-option) loads date-level examples over HTTP when it is created
   vi.spyOn(DateLevelExamplesService.prototype, "loadDateLevelExamples")
      .mockReturnValue(of({ dateLevelExamples: {} } as any));
   // the crosstab model is complete, the aggregate popup reads model.option.percentageByValue
   const model = createCrosstabModel();
   model.option = { percentageByValue: "1", rowTotalVisibleValue: "0",
                    colTotalVisibleValue: "0", summarySideBySide: false } as any;
   const rendered = await renderTableFieldmc({
      _model: model,
      field: field ?? TestUtils.createMockBDimensionRef("state"),
      fieldType,
   });
   // the Edit Dimension / Edit Measure button (not the Field Option button, which has the same class)
   const edit = rendered.container.querySelector("i.dimension-setting-icon, i.measure-setting-icon");
   await userEvent.click(edit!.parentElement!);
   await new Promise(resolve => setTimeout(resolve, 10));
   rendered.fixture.detectChanges();
   return rendered;
}

describe("TableFieldmc — Bug #83370 veil and flag reset", () => {
   afterEach(() => {
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });

   it("[1a/B1.1] should veil the Edit Dimension popup exactly while a dialog is open", async () => {
      const { fixture, comp } = await openPopup("rows");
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

   it("[1a/B1.1] should follow dialogOpen emitted by the group option", async () => {
      const { fixture } = await openPopup("rows");
      const comp = fixture.componentInstance;
      const debug = findDebug("group-option");

      expect(debug).toBeTruthy();
      debug!.triggerEventHandler("dialogOpen", true);
      fixture.detectChanges();
      expect(comp.dialogOpened).toBe(true);
      expect(document.querySelector(".dropdown-pane")!.classList.contains(VEIL)).toBe(true);

      debug!.triggerEventHandler("dialogOpen", false);
      fixture.detectChanges();
      expect(document.querySelector(".dropdown-pane")!.classList.contains(VEIL)).toBe(false);
   });

   it("[4a/B2.1] should clear a stuck dialog flag when the popup opens", async () => {
      const { comp } = await renderTableFieldmc({ field: TestUtils.createMockBDimensionRef("state"),
                                                  fieldType: "rows" });
      comp.dialogOpened = true;

      comp.toggled(true);

      expect(comp.dialogOpened).toBe(false);
   });

   it("[4a/B2.1] should clear a stuck dialog flag when the popup closes", async () => {
      const { comp } = await renderTableFieldmc({ field: TestUtils.createMockBDimensionRef("state"),
                                                  fieldType: "rows" });
      comp.dialogOpened = true;

      comp.toggled(false);

      expect(comp.dialogOpened).toBe(false);
   });

   it("[B3.7] should veil the Edit Measure popup while aggregate-option reports a dialog", async () => {
      const agg = TestUtils.createMockBAggregateRef("sales");
      agg.formula = "Sum";
      const { fixture, comp } = await openPopup("aggregates", agg);
      const debug = findDebug("aggregate-option");

      expect(debug).toBeTruthy();
      debug!.triggerEventHandler("dialogOpen", true);
      fixture.detectChanges();

      expect(comp.dialogOpened).toBe(true);
      expect(document.querySelector(".dropdown-pane")!.classList.contains(VEIL)).toBe(true);
   });
});

// the pane lives in an overlay view outside the fixture, so reach its debug node from the DOM
function findDebug(selector: string): DebugElement | null {
   const el = document.querySelector(selector);
   return el ? getDebugNode(el) as DebugElement : null;
}
