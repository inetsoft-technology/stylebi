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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { RichTitleComparison } from "./rich-title-draft";
import { RichTitleComparisonMenu } from "./rich-title-comparison-menu.component";
import { RichTitleComparisonChoice } from "./rich-title-comparison-ops";

function comparison(...names: string[]): RichTitleComparison {
   return {
      available: true, reason: null, labelValue: "=label",
      measures: names.map(name => ({
         name, label: name + " label", changeValue: "=c " + name, percentValue: "=p " + name,
         changeFormat: null, percentFormat: null
      }))
   };
}

describe("RichTitleComparisonMenu", () => {
   let comp: ComponentFixture<RichTitleComparisonMenu>;
   let chosen: RichTitleComparisonChoice[];

   function create(inputs: Partial<RichTitleComparisonMenu> = {}): void {
      comp = TestBed.createComponent(RichTitleComparisonMenu);
      document.body.appendChild(comp.nativeElement);
      const all = { comparison: comparison("A"), loaded: true, canAdd: true, ...inputs };
      Object.keys(all).forEach(k => comp.componentRef.setInput(k, all[k]));
      chosen = [];
      comp.componentInstance.choose.subscribe(c => chosen.push(c));
      comp.detectChanges();
   }

   const el = <T extends HTMLElement = HTMLElement>(id: string): T =>
      comp.nativeElement.querySelector("#rich-title-comparison-" + id);
   const add = (): HTMLButtonElement => el<HTMLButtonElement>("add");
   const menu = (): HTMLElement => comp.nativeElement.querySelector("[role=menu]");
   const isOpen = (): boolean => menu().classList.contains("show");
   const measures = (): HTMLButtonElement[] =>
      Array.from(comp.nativeElement.querySelectorAll(".rich-title-comparison-measure"));

   function press(target: HTMLElement, key: string): KeyboardEvent {
      const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      comp.detectChanges();
      return event;
   }

   function click(target: HTMLElement): void {
      target.click();
      comp.detectChanges();
   }

   afterEach(() => {
      comp.destroy();
      comp.nativeElement.remove();
   });

   it("offers the three entries and adds the only measure directly", () => {
      create();
      expect(add().disabled).toBe(false);
      expect(add().hasAttribute("aria-disabled")).toBe(false);
      expect(el("reason")).toBeNull();
      expect(isOpen()).toBe(false);

      for(const id of ["label", "change", "percentChange"]) {
         click(add());
         expect(isOpen()).toBe(true);
         expect(add().getAttribute("aria-expanded")).toBe("true");
         click(el(id));
         expect(isOpen()).toBe(false);
      }

      expect(chosen.map(c => [c.kind, c.measure?.name ?? null])).toEqual(
         [["label", null], ["change", "A"], ["percentChange", "A"]]);
      expect(measures().length).toBe(0);
   });

   it("lists several measures in the same menu, for one badge at a time", () => {
      create({ comparison: comparison("A", "B", "C") });
      click(add());
      expect(el("change").getAttribute("aria-expanded")).toBe("false");
      click(el("change"));
      expect(isOpen()).toBe(true);
      expect(chosen.length).toBe(0);
      expect(el("change").getAttribute("aria-expanded")).toBe("true");
      expect(measures().map(m => m.textContent.trim())).toEqual(["A label", "B label", "C label"]);
      expect(measures()[1].getAttribute("aria-label"))
         .toBe("_#(js:richTitle.comparison.change): B label");
      click(el("percentChange"));
      expect(el("change").getAttribute("aria-expanded")).toBe("false");
      expect(measures().length).toBe(3);
      click(measures()[1]);
      expect(isOpen()).toBe(false);
      expect(chosen).toEqual([{ kind: "percentChange", measure: comparison("B").measures[0] }]);
      click(add());
      expect(measures().length).toBe(0);
   });

   it("keeps the label and disables the badges with a reason when there is no measure", () => {
      create({ comparison: comparison() });
      click(add());

      for(const id of ["change", "percentChange"]) {
         expect(el(id).classList).toContain("disabled");
         expect(el(id).getAttribute("aria-disabled")).toBe("true");
         expect(el(el(id).getAttribute("aria-describedby").replace("rich-title-comparison-", ""))
            .textContent).toBe("_#(js:richTitle.comparison.noMeasure)");
         click(el(id));
      }

      expect(chosen.length).toBe(0);
      expect(isOpen()).toBe(true);
      click(el("label"));
      expect(chosen).toEqual([{ kind: "label", measure: null }]);
   });

   it("stays reachable while disabled, says why on focus and doesn't open", () => {
      create({
         comparison: { available: false, reason: "none", labelValue: null, measures: [] },
         canAdd: true
      });
      expect(add().disabled).toBe(false);
      expect(add().classList).toContain("disabled");
      expect(add().getAttribute("aria-disabled")).toBe("true");
      expect(add().getAttribute("aria-describedby")).toBe(el("reason").id);
      expect(el("reason").textContent).toBe("_#(js:richTitle.comparison.none)");
      expect(add().parentElement.title).toBe("_#(js:richTitle.comparison.none)");
      expect(el("reason").classList).toContain("visually-hidden");
      add().focus();
      comp.detectChanges();
      expect(el("reason").classList).not.toContain("visually-hidden");
      click(add());
      press(add(), "ArrowDown");
      expect(isOpen()).toBe(false);
      add().blur();
      comp.detectChanges();
      expect(el("reason").classList).toContain("visually-hidden");
      // the disabled look takes no pointer, so a real click lands on the wrapper
      click(add().parentElement);
      expect(document.activeElement).toBe(add());
      expect(el("reason").classList).not.toContain("visually-hidden");
   });

   it("gives the cap as the reason, after the chart's own", () => {
      create({ canAdd: false, capMessage: "cap" });
      expect(el("reason").textContent).toBe("cap");
      expect(add().getAttribute("aria-disabled")).toBe("true");
      comp.componentRef.setInput("comparison", null);
      comp.detectChanges();
      expect(el("reason").textContent).toBe("_#(js:shelf.tile.unavailable)");
   });

   it("is disabled like its neighbours while nothing is selected", () => {
      create({ canAdd: false });
      expect(add().disabled).toBe(true);
      expect(el("reason")).toBeNull();
      click(add());
      expect(isOpen()).toBe(false);
   });

   it("opens on the first entry by keyboard and moves with the arrows", () => {
      create({ comparison: comparison("A", "B") });
      add().focus();
      // Enter and Space arrive as a click without a detail
      click(add());
      expect(document.activeElement).toBe(el("label"));
      press(el("label"), "ArrowDown");
      expect(document.activeElement).toBe(el("change"));
      click(el("change"));
      press(el("change"), "ArrowDown");
      expect(document.activeElement).toBe(measures()[0]);
      press(measures()[0], "End");
      expect(document.activeElement).toBe(el("percentChange"));
      press(el("percentChange"), "Escape");
      press(add(), "ArrowUp");
      expect(isOpen()).toBe(true);
      expect(document.activeElement).toBe(el("percentChange"));
      press(el("percentChange"), "Escape");
      press(add(), "ArrowDown");
      expect(document.activeElement).toBe(el("label"));
   });

   it("a mouse click opens the menu and leaves focus on the button", () => {
      create();
      add().dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1 }));
      comp.detectChanges();
      expect(isOpen()).toBe(true);
      expect(document.activeElement).toBe(add());
   });

   it("Escape closes only the open menu and returns focus to the button", () => {
      create();
      const outer = vi.fn();
      const parent = comp.nativeElement.parentElement;
      parent.addEventListener("keydown", outer);

      try {
         click(add());
         press(el("label"), "Escape");
         expect(isOpen()).toBe(false);
         expect(document.activeElement).toBe(add());
         expect(outer).not.toHaveBeenCalled();
         press(add(), "Escape");
         expect(outer).toHaveBeenCalledTimes(1);
      }
      finally {
         parent.removeEventListener("keydown", outer);
      }
   });
});
