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
import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { StyleConstants } from "../../common/util/style-constants";
import { GridLineDropdown } from "./grid-line-dropdown.component";
import { StyleDropdown } from "./style-dropdown.component";

@Component({
   imports: [StyleDropdown, GridLineDropdown],
   template: `
      <style-dropdown id="sd1" ariaLabel="Box" [(style)]="style"></style-dropdown>
      <style-dropdown id="sd2" ariaLabel="Line" [(style)]="style"></style-dropdown>
      <grid-line-dropdown id="gl1" ariaLabel="X Grid" [(lineStyle)]="grid"></grid-line-dropdown>`
})
class HostComponent {
   style = "THIN_LINE";
   grid = StyleConstants.THIN_LINE;
}

describe("Line-style pickers keyboard and names (Bug #84563)", () => {
   let fixture: ComponentFixture<HostComponent>;

   const trigger = (id: string): HTMLButtonElement =>
      fixture.nativeElement.querySelector(`#${id} button`);
   const options = (): HTMLElement[] =>
      Array.from(document.querySelectorAll<HTMLElement>(".custom-select-option"));
   const key = (el: Element, k: string) =>
      el.dispatchEvent(new KeyboardEvent("keydown", {key: k, bubbles: true, cancelable: true}));

   function create(viz: boolean) {
      document.body.classList.toggle("viz-shell", viz);
      TestBed.configureTestingModule({imports: [HostComponent]});
      fixture = TestBed.createComponent(HostComponent);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   }

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      document.body.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
      fixture?.nativeElement.remove();
      fixture?.destroy();
   });

   it("modern: the triggers have a name, haspopup and expanded, and no fixed id", () => {
      create(true);

      expect(trigger("sd1").getAttribute("aria-label")).toBe("Box: _#(js:Thin line)");
      expect(trigger("gl1").getAttribute("aria-label")).toBe("X Grid: _#(js:Thin line)");
      expect(trigger("sd1").getAttribute("aria-haspopup")).toBe("listbox");
      expect(trigger("sd1").getAttribute("aria-expanded")).toBe("false");
      expect(document.querySelectorAll("#simple-btn-keyboard-nav").length).toBe(0);
   });

   it("modern: options are a listbox, arrows move, Enter selects and closes", async () => {
      create(true);
      trigger("sd1").click();
      fixture.detectChanges();
      await new Promise(r => setTimeout(r));

      expect(trigger("sd1").getAttribute("aria-expanded")).toBe("true");
      expect(document.querySelector("[role=listbox]")).not.toBeNull();
      const opts = options();
      expect(opts.every(o => o.getAttribute("role") === "option")).toBe(true);
      expect(opts.filter(o => o.getAttribute("aria-selected") === "true").length).toBe(1);
      expect(opts.filter(o => o.tabIndex === 0).length).toBe(1);
      expect(document.activeElement).toBe(opts.find(o => o.tabIndex === 0));

      key(document.activeElement, "ArrowDown");
      expect(document.activeElement).toBe(opts[2]);
      key(document.activeElement, "End");
      expect(document.activeElement).toBe(opts[opts.length - 1]);
      key(document.activeElement, "Home");
      expect(document.activeElement).toBe(opts[0]);
      key(document.activeElement, "Enter");
      fixture.detectChanges();
      await new Promise(r => setTimeout(r));

      expect(fixture.componentInstance.style).toBe("NONE");
      expect(trigger("sd1").getAttribute("aria-expanded")).toBe("false");
      expect(options().length).toBe(0);
      expect(document.activeElement).toBe(trigger("sd1"));
   });

   it("modern: grid-line picker selects with Space", async () => {
      create(true);
      trigger("gl1").click();
      fixture.detectChanges();
      await new Promise(r => setTimeout(r));

      key(document.activeElement, "ArrowDown");
      key(document.activeElement, " ");
      fixture.detectChanges();
      await new Promise(r => setTimeout(r));

      expect(fixture.componentInstance.grid).toBe(StyleConstants.MEDIUM_LINE);
      expect(document.activeElement).toBe(trigger("gl1"));
   });

   it("classic: markup has no roles, aria attributes or tab stops", async () => {
      create(false);

      expect(trigger("sd1").hasAttribute("aria-label")).toBe(false);
      expect(trigger("sd1").hasAttribute("aria-haspopup")).toBe(false);
      expect(trigger("sd1").hasAttribute("aria-expanded")).toBe(false);
      trigger("sd1").click();
      fixture.detectChanges();
      await new Promise(r => setTimeout(r));

      expect(document.querySelector("[role=listbox]")).toBeNull();
      expect(options().every(o => !o.hasAttribute("role") && !o.hasAttribute("tabindex")))
         .toBe(true);
   });
});
