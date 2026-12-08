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
 * The virtual-scroll variant of VSComboBox's dropdown list (over 500 labels) is opened through
 * FixedDropdownService, which appends it to document.body -- it has no assembly ancestor to
 * inherit viz-modern/viz-dark from. The panel must carry those classes itself, resolved from this
 * assembly's own model, rather than falling back to the org-wide viz-shell-dark on body. Same
 * pattern as TooltipDirective.resolveDark().
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { FormsModule } from "@angular/forms";
import { of, Subject } from "rxjs";
import { DropDownTestModule } from "../../../common/test/test-module";
import { TestUtils } from "../../../common/test/test-utils";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { DebounceService } from "../../../widget/services/debounce.service";
import { ContextProvider } from "../../context-provider.service";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { FormInputService } from "../../util/form-input.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { VSPopComponentDirective } from "../data-tip/vs-pop-component.directive";
import { FirstDayOfWeekService } from "../../../common/services/first-day-of-week.service";
import { VSComboBox } from "./vs-combo-box.component";

describe("VSComboBox dropdown dark resolution", () => {
   let fixture: ComponentFixture<VSComboBox>;
   let comboBox: VSComboBox;

   beforeEach(waitForAsync(() => {
      const formDataService: any = { checkFormData: vi.fn() };
      const debounceService: any = { debounce: vi.fn((key, fn, delay, args) => fn(...args)) };
      const dataTipService: any = { isDataTip: vi.fn(), scrolled: new Subject<void>() };
      const firstDayOfWeekService: any = { getFirstDay: vi.fn(() => of({})) };

      TestBed.configureTestingModule({
         imports: [FormsModule, VSComboBox, VSPopComponentDirective, DropDownTestModule],
         providers: [
            PopComponentService,
            FormInputService,
            { provide: ContextProvider, useValue: {} },
            { provide: ViewsheetClientService, useValue: { sendEvent: vi.fn(), commands: of([]) } },
            { provide: CheckFormDataService, useValue: formDataService },
            { provide: DebounceService, useValue: debounceService },
            { provide: DataTipService, useValue: dataTipService },
            { provide: FirstDayOfWeekService, useValue: firstDayOfWeekService },
         ],
         schemas: [NO_ERRORS_SCHEMA],
      });
      TestBed.compileComponents();

      fixture = TestBed.createComponent(VSComboBox);
      comboBox = fixture.componentInstance;
      comboBox.model = TestUtils.createMockVSComboBoxModel("Combo1");
      comboBox.model.labels = Array.from({ length: 501 }, (_, i) => "Label" + i);
      comboBox.model.values = comboBox.model.labels;
   }));

   afterEach(() => {
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
      document.body.classList.remove("viz-shell-dark");
   });

   function openDropdown(): HTMLElement {
      fixture.detectChanges();
      const trigger: HTMLElement = fixture.nativeElement.querySelector(".virtual-scroll-combo-box");
      trigger.dispatchEvent(new MouseEvent("click", { bubbles: true }));
      fixture.detectChanges();
      return document.querySelector(".dropdown-container");
   }

   it("carries viz-dark from its own assembly, even with no dark shell", () => {
      comboBox.model.vizModern = true;
      comboBox.model.vizDark = true;
      // viz-dark goes on the list only on its dark surface, i.e. with a see-through background
      comboBox.model.objectFormat.background = "";
      comboBox.model.objectFormat.alpha = 1;

      const panel = openDropdown();

      expect(document.body.classList.contains("viz-shell-dark")).toBe(false);
      expect(panel).not.toBeNull();
      expect(panel.classList.contains("viz-dark")).toBe(true);
      expect(panel.classList.contains("viz-modern")).toBe(true);
   });

   it("stays light when its own assembly is light, even with a dark shell", () => {
      document.body.classList.add("viz-shell-dark");
      comboBox.model.vizModern = true;
      comboBox.model.vizDark = false;

      const panel = openDropdown();

      expect(panel).not.toBeNull();
      expect(panel.classList.contains("viz-dark")).toBe(false);
   });

   // Bug #82946: the panel is a popup over other assemblies, so a see-through format background
   // gives way to the panel's own surface, which is dark only for a dark-marked assembly.
   for(const [label, background, alpha] of [
      ["Alpha 0%", "rgba(255,255,255,0.0)", 0],
      ["Alpha 50%", "rgba(255,255,255,0.5)", 0.5],
      ["no background", "", 1],
      ["transparent", "transparent", 1],
   ] as [string, string, number][]) {
      it(`takes the dark surface for a dark mark with a see-through background (${label})`, () => {
         comboBox.model.vizModern = true;
         comboBox.model.vizDark = true;
         comboBox.model.objectFormat.background = background;
         comboBox.model.objectFormat.alpha = alpha;

         const panel = openDropdown();

         expect(panel).not.toBeNull();
         expect(panel.style.backgroundColor).toBe("");
         expect(panel.classList.contains("viz-dark")).toBe(true);
      });
   }

   it("stays light, with its fill, for a dark mark with an opaque background", () => {
      comboBox.model.vizModern = true;
      comboBox.model.vizDark = true;
      comboBox.model.objectFormat.background = "rgba(255,255,255,1.0)";
      comboBox.model.objectFormat.alpha = 1;

      const panel = openDropdown();

      expect(panel).not.toBeNull();
      expect(panel.style.backgroundColor).toBe("rgb(255, 255, 255)");
      expect(panel.classList.contains("viz-dark")).toBe(false);
      expect(panel.classList.contains("viz-modern")).toBe(true);
   });

   // Bug #83233: an opaque fill is the surface, so its lightness picks the palette, whatever the mark.
   for(const [mark, vizDark] of [["dark", true], ["light", false]] as [string, boolean][]) {
      it(`takes the dark palette on an opaque dark fill, ${mark} mark`, () => {
         comboBox.model.vizModern = true;
         comboBox.model.vizDark = vizDark;
         comboBox.model.objectFormat.background = "#222222";
         comboBox.model.objectFormat.alpha = 1;

         const panel = openDropdown();

         expect(panel.style.backgroundColor).toBe("rgb(34, 34, 34)");
         expect(panel.classList.contains("viz-dark")).toBe(true);
      });

      it(`keeps the light palette on an opaque light fill, ${mark} mark`, () => {
         comboBox.model.vizModern = true;
         comboBox.model.vizDark = vizDark;
         comboBox.model.objectFormat.background = "#f5f5f5";
         comboBox.model.objectFormat.alpha = 1;

         const panel = openDropdown();

         expect(panel.style.backgroundColor).toBe("rgb(245, 245, 245)");
         expect(panel.classList.contains("viz-dark")).toBe(false);
      });
   }

   it("takes the dark palette on an opaque dark fill, unmarked modern dashboard", () => {
      comboBox.model.vizModern = true;
      comboBox.model.vizDark = false;
      comboBox.model.objectFormat.background = "rgba(34,34,34,1.0)";
      comboBox.model.objectFormat.alpha = 1;

      expect(openDropdown().classList.contains("viz-dark")).toBe(true);
   });

   it("leaves a legacy (not modern) list with an opaque dark fill unchanged", () => {
      comboBox.model.vizModern = false;
      comboBox.model.vizDark = false;
      comboBox.model.objectFormat.background = "#222222";
      comboBox.model.objectFormat.alpha = 1;

      expect(openDropdown().classList.contains("viz-dark")).toBe(false);
   });

   it("keeps the see-through dark fill on a light mark light (alpha 0)", () => {
      comboBox.model.vizModern = true;
      comboBox.model.vizDark = false;
      comboBox.model.objectFormat.background = "#222222";
      comboBox.model.objectFormat.alpha = 0;

      expect(openDropdown().classList.contains("viz-dark")).toBe(false);
   });

   it("takes the light surface for an unmarked list with a see-through background", () => {
      comboBox.model.objectFormat.background = "rgba(255,255,255,0.0)";
      comboBox.model.objectFormat.alpha = 0;

      const panel = openDropdown();

      expect(panel).not.toBeNull();
      expect(panel.style.backgroundColor).toBe("");
      expect(panel.classList.contains("viz-dark")).toBe(false);
   });

   it("carries its own assembly's density, which no ancestor can supply", () => {
      comboBox.model.vizModern = true;
      comboBox.model.vizDensity = "comfortable";

      const panel = openDropdown();

      expect(panel).not.toBeNull();
      expect(panel.classList.contains("viz-density-comfortable")).toBe(true);
      expect(panel.classList.contains("viz-density-dense")).toBe(false);
   });
});
