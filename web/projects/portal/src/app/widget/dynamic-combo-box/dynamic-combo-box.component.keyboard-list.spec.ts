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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../common/util/component-tool";
import { ComboMode } from "./dynamic-combo-box-model";
import { DynamicComboBox } from "./dynamic-combo-box.component";

describe("DynamicComboBox with keyboardList", () => {
   let fixture: ComponentFixture<DynamicComboBox>;
   let changes: any[];
   let types: ComboMode[];

   const VALUES = [{ label: "Amount", value: "a", tooltip: "tip" }, { label: "Region", value: "r" }];
   const one = (css: string): HTMLElement => fixture.nativeElement.querySelector(css);
   const tick = () => new Promise(resolve => setTimeout(resolve, 5));
   const typeOptions = () => Array.from(
      document.querySelectorAll<HTMLElement>("fixed-dropdown [aria-label='_#(Value Type)'] [role=option]"));

   function press(key: string): void {
      document.activeElement.dispatchEvent(new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true }));
      fixture.detectChanges();
   }

   async function render(inputs: any): Promise<void> {
      TestBed.configureTestingModule({
         imports: [DynamicComboBox],
         providers: [provideHttpClient(), provideHttpClientTesting(), { provide: NgbModal, useValue: {} }]
      });
      fixture = TestBed.createComponent(DynamicComboBox);
      const all = { keyboardList: true, values: VALUES, ariaLabelledby: "label", variables: ["$(p)"], ...inputs };
      Object.keys(all).forEach(key => fixture.componentRef.setInput(key, all[key]));
      changes = [];
      types = [];
      fixture.componentInstance.valueChange.subscribe(value => changes.push(value));
      fixture.componentInstance.typeChange.subscribe(type => types.push(type));
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      await tick();
      fixture.detectChanges();
   }

   afterEach(() => fixture.destroy());

   it("should choose a value with the keys alone", async () => {
      await render({ value: "a" });
      const trigger = one("custom-select button");
      expect(trigger.getAttribute("aria-labelledby")).toBe("label");
      expect(trigger.textContent.trim()).toBe("Amount");
      trigger.focus();
      press("ArrowDown");
      await tick();
      press("ArrowDown");
      press("Enter");

      expect(changes).toEqual(["r"]);
   });

   it("should show a value the list lacks nowhere else, and gray a column out as the tree does", async () => {
      await render({ value: "r", values: [...VALUES, { label: "z (missing)", value: "z", cssClass: "grayed-out-field" }] });

      expect(fixture.componentInstance.valueSelectOptions.map(o => [o.label, o.value, o.cssClass])).toEqual([
         ["Amount", "a", ""], ["Region", "r", ""], ["z (missing)", "z", "grayed-out-field"]]);
   });

   it("should change the type with the keys, and keep the focus on the type's button", async () => {
      await render({ value: "a" });
      const toggle = one(".type-toggle");
      expect(toggle.getAttribute("aria-labelledby")).toBe("label " + toggle.id);
      toggle.focus();
      toggle.click();
      fixture.detectChanges();
      await tick();

      expect(toggle.getAttribute("aria-expanded")).toBe("true");
      expect(typeOptions().map(o => o.textContent.trim())).toEqual(["_#(Value)", "_#(Variable)", "_#(Expression)"]);
      expect(document.activeElement).toBe(typeOptions()[0]);
      press("ArrowDown");
      press("Enter");
      await tick();

      expect(changes).toEqual(["$(p)"]);
      expect(types).toEqual([ComboMode.VARIABLE]);
      expect(typeOptions()).toEqual([]);
      expect(document.activeElement).toBe(toggle);
   });

   it("should go on from the button when Tab leaves the type list", async () => {
      await render({ value: "a" });
      one(".type-toggle").click();
      fixture.detectChanges();
      await tick();
      press("Tab");

      expect(typeOptions()).toEqual([]);
      expect(document.activeElement).toBe(one(".type-toggle"));
   });

   it("should say that there is no variable to choose", async () => {
      await render({ value: "a", variables: [] });
      one(".type-toggle").click();
      fixture.detectChanges();
      await tick();
      typeOptions()[1].click();

      expect(typeOptions()[1]?.getAttribute("aria-disabled") ?? "true").toBe("true");
      expect(changes).toEqual([]);
   });

   it("should name the button of the formula editor", async () => {
      const open = vi.spyOn(ComponentTool, "showDialog").mockReturnValue({} as any);
      await render({ value: "=1+1" });
      const button = one("[aria-label='_#(Formula Editor)']");
      expect(button.getAttribute("aria-hidden")).toBeNull();
      button.click();

      expect(open).toHaveBeenCalledTimes(1);
   });

   it("should disable all of it", async () => {
      await render({ value: "a", disable: true });
      expect((one("custom-select button") as HTMLButtonElement).disabled).toBe(true);
      expect((one(".type-toggle") as HTMLButtonElement).disabled).toBe(true);
   });

   it("should keep today's trigger and type menu without it", async () => {
      await render({ value: "a", keyboardList: false });
      expect(one("custom-select")).toBeNull();
      expect(one(".dynamic-combo-box__trigger")).not.toBeNull();
      one(".type-toggle").click();
      fixture.detectChanges();
      await tick();

      expect(typeOptions()).toEqual([]);
      expect(document.querySelectorAll("fixed-dropdown ul.list-group li").length).toBe(3);
      fixture.componentInstance.closeDropdowns();
   });
});
