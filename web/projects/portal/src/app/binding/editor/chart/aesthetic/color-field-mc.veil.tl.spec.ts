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
 * ColorFieldMc — Bug #83370: veil the colour popup while a dialog is open, and reset the flag
 *
 * Criteria (criteria.md / issue 83370):
 *   1f, B1.4  the colour popup's .dropdown-pane has dropdown-pane--behind-dialog exactly while
 *             dialogOpened is true
 *   4c, B2.3  dialogOpened is false after the popup opens and after it closes
 *   B3.6      a dialog opened from the static colour pane (Select Color) reaches dialogOpened
 *   6a        the nested swatch dropdown is not veiled by this rule (one veiled pane only)
 *
 * HTTP: no HTTP — ModelService is mocked
 */

import { DebugElement, getDebugNode } from "@angular/core";
import { render } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { of } from "rxjs";
import { DndService } from "../../../../common/dnd/dnd.service";
import { StaticColorModel } from "../../../../common/data/visual-frame-model";
import { TestUtils } from "../../../../common/test/test-utils";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { ModelService } from "../../../../widget/services/model.service";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { FixedDropdownComponent } from "../../../../widget/fixed-dropdown/fixed-dropdown.component";
import { FIELD_MC_PROVIDERS } from "./field-mc-test-helpers";
import { ColorFieldMc } from "./color-field-mc.component";

const VEIL = "dropdown-pane--behind-dialog";

async function renderOpenColorPopup() {
   const bindingModel = TestUtils.createMockChartBindingModel();
   bindingModel.yfields = [TestUtils.createMockChartAggregateRef("Sum(qty)")];
   bindingModel.colorFrame = new StaticColorModel();
   const result = await render(ColorFieldMc, {
      providers: [
         ...FIELD_MC_PROVIDERS,
         {
            provide: ChartEditorService,
            useValue: {
               changeChartAesthetic: vi.fn(),
               isDropPaneAccept: vi.fn().mockReturnValue(true),
               getDNDType: vi.fn().mockReturnValue(0),
               getCustomChartFrames: vi.fn().mockReturnValue(of([]))
            }
         },
         { provide: DndService, useValue: {} },
         { provide: UIContextService, useValue: { isVS: () => false } },
         {
            provide: ModelService,
            useValue: { getModel: vi.fn().mockReturnValue(of([])),
                        sendModel: vi.fn().mockReturnValue(of({ body: null })) }
         }
      ],
      componentProperties: { bindingModel, assemblyName: "Chart1" }
   });
   const trigger = result.container.querySelector(
      ".visual-cell-container, [data-test='colorIcon']") as HTMLElement;
   await userEvent.click(trigger);
   await new Promise(resolve => setTimeout(resolve, 10));
   result.fixture.detectChanges();
   return result;
}

function pane(): Element | null {
   return document.querySelector(".dropdown-pane");
}

function debugOf(selector: string): DebugElement {
   return getDebugNode(document.querySelector(selector)!) as DebugElement;
}

describe("ColorFieldMc — Bug #83370 veil and flag reset", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });

   it("[1f/B1.4] should veil the colour popup exactly while a dialog is open", async () => {
      const { fixture } = await renderOpenColorPopup();
      const comp = fixture.componentInstance;

      expect(pane()).toBeTruthy();
      expect(pane()!.classList.contains(VEIL)).toBe(false);

      comp.dialogOpened = true;
      fixture.detectChanges();
      expect(pane()!.classList.contains(VEIL)).toBe(true);

      comp.dialogOpened = false;
      fixture.detectChanges();
      expect(pane()!.classList.contains(VEIL)).toBe(false);
   });

   it("[B3.6] should veil the popup while the static colour pane reports a dialog", async () => {
      const { fixture } = await renderOpenColorPopup();
      const staticPane = debugOf("static-color-pane");

      staticPane.triggerEventHandler("openDialog", true);
      fixture.detectChanges();
      expect(fixture.componentInstance.dialogOpened).toBe(true);
      expect(pane()!.classList.contains(VEIL)).toBe(true);

      staticPane.triggerEventHandler("openDialog", false);
      fixture.detectChanges();
      expect(fixture.componentInstance.dialogOpened).toBe(false);
      expect(pane()!.classList.contains(VEIL)).toBe(false);
   });

   it("[B3.6] should carry the Select Color dialog flag from cp-color-pane to the popup", async () => {
      const { fixture } = await renderOpenColorPopup();

      debugOf("cp-color-pane").triggerEventHandler("dialogOpened", true);
      fixture.detectChanges();

      expect(fixture.componentInstance.dialogOpened).toBe(true);
      expect(pane()!.classList.contains(VEIL)).toBe(true);
   });

   it("[4c/B2.3] should clear a stuck dialog flag when the popup opens", async () => {
      const { fixture } = await renderOpenColorPopup();
      const comp = fixture.componentInstance;
      comp.dialogOpened = true;

      comp.openChanged(true);

      expect(comp.dialogOpened).toBe(false);
   });

   it("[4c/B2.3] should clear a stuck dialog flag when the popup closes", async () => {
      const { fixture } = await renderOpenColorPopup();
      const comp = fixture.componentInstance;
      comp.dialogOpened = true;

      comp.openChanged(false);

      expect(comp.dialogOpened).toBe(false);
   });

   it("[4c/B2.3] should leave the popup clickable after it closed with a dialog open", async () => {
      const { fixture } = await renderOpenColorPopup();
      const comp = fixture.componentInstance;
      comp.dialogOpened = true;
      fixture.detectChanges();
      expect(pane()!.classList.contains(VEIL)).toBe(true);

      // closed by another route (the dropdown's own close, as a window resize triggers it)
      // while the dialog is open: the later dialogOpened(false) never arrives. A real window
      // resize event is not dispatched: it also reaches listeners that other spec files leave
      // behind in the shared worker.
      (debugOf("fixed-dropdown").componentInstance as FixedDropdownComponent).onClose.emit();
      await new Promise(resolve => setTimeout(resolve, 10));
      fixture.detectChanges();
      expect(pane()).toBeNull();

      const trigger = document.querySelector(
         ".visual-cell-container, [data-test='colorIcon']") as HTMLElement;
      await userEvent.click(trigger);
      await new Promise(resolve => setTimeout(resolve, 10));
      fixture.detectChanges();

      expect(pane()).toBeTruthy();
      expect(pane()!.classList.contains(VEIL)).toBe(false);
   });
});
