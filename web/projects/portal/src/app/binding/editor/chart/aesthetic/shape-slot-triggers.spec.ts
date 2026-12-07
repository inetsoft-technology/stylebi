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
import { readFileSync } from "fs";
import { join } from "path";
import { LineComboBox } from "./line-combo-box.component";
import { ShapeComboBox } from "./shape-combo-box.component";
import { StaticLinePane } from "./static-line-pane.component";
import { StaticTexturePane } from "./static-texture-pane.component";
import { TextureComboBox } from "./texture-combo-box.component";

// Bug #83387: the slot triggers of the Shape shelf pop-ups, and the Static Texture and Line panes
describe("Shape slot triggers and static panes (Bug #83387)", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   function create<T>(type: any, inputs: {[k: string]: any}): ComponentFixture<T> {
      const fixture = TestBed.createComponent<T>(type);

      for(const k of Object.keys(inputs)) {
         fixture.componentRef.setInput(k, inputs[k]);
      }

      fixture.detectChanges();
      return fixture;
   }

   describe("modern look (B1r, B9)", () => {
      beforeEach(() => document.body.classList.add("viz-shell"));

      it("should render the Texture slot as a real button named \"Texture 2\"", () => {
         const f = create<TextureComboBox>(TextureComboBox, { texture: 1, index: 1 });
         const btn: HTMLButtonElement = f.nativeElement.querySelector("button.sp-btn.dropdown-toggle");
         expect(btn).not.toBeNull();
         expect(btn.getAttribute("aria-label")).toBe("_#(Texture) 2");
         expect(btn.tabIndex).not.toBe(-1);
         expect(btn.getAttribute("aria-haspopup")).toBe("true");
         // the smoke test (setTexture) finds the picture by this class
         expect(btn.querySelector("texture-item.texture-combo")).not.toBeNull();
         expect(f.nativeElement.querySelector("div.dropdown-toggle")).toBeNull();
      });

      it("should name a Combined slot after its aggregate", () => {
         const t = create<TextureComboBox>(TextureComboBox, { texture: 1, aggrName: "Sum(Revenue)" });
         expect(t.nativeElement.querySelector("button").getAttribute("aria-label"))
            .toBe("_#(Texture) Sum(Revenue)");
         const l = create<LineComboBox>(LineComboBox, { line: 1, aggrName: "Sum(Revenue)" });
         expect(l.nativeElement.querySelector("button").getAttribute("aria-label"))
            .toBe("_#(Line) Sum(Revenue)");
         const s = create<ShapeComboBox>(ShapeComboBox, { shapeStr: "909", aggrName: "Sum(Revenue)" });
         expect(s.nativeElement.querySelector("button").getAttribute("aria-label"))
            .toBe("_#(Shape) Sum(Revenue)");
      });

      it("should render the Line slot as a real button named \"Line 3\"", () => {
         const f = create<LineComboBox>(LineComboBox, { line: 1, index: 2 });
         const btn: HTMLButtonElement = f.nativeElement.querySelector("button.sp-btn.dropdown-toggle");
         expect(btn).not.toBeNull();
         expect(btn.getAttribute("aria-label")).toBe("_#(Line) 3");
         expect(btn.querySelector("line-item")).not.toBeNull();
      });

      it("should list 21 Texture cells that are buttons and select on a click", () => {
         const f = create<StaticTexturePane>(StaticTexturePane, { texture: -1 });
         const cells = f.nativeElement.querySelectorAll(".static-texture-pane .sp-grid button.sp-cell");
         expect(cells.length).toBe(21);
         expect(f.nativeElement.querySelector(".sp-grid").classList).toContain("sp-grid--band");
         expect(cells[0].getAttribute("aria-pressed")).toBe("true");

         const picked: number[] = [];
         f.componentInstance.textureChanged.subscribe(v => picked.push(v));
         cells[3].click();
         expect(picked.length).toBe(1);
         expect(picked[0]).toBe(f.componentInstance.textures[3]);
      });

      it("should list 5 Line rows that are buttons and mark only the selected one", () => {
         const f = create<StaticLinePane>(StaticLinePane, {});
         f.componentRef.setInput("line", f.componentInstance.lines[0]);
         f.detectChanges();
         const rows = f.nativeElement.querySelectorAll(".static-line-pane .slp-grid button.sp-cell");
         expect(rows.length).toBe(5);
         expect(f.nativeElement.querySelectorAll(".sp-cell--selected").length).toBe(1);

         const picked: number[] = [];
         f.componentInstance.lineChanged.subscribe(v => picked.push(v));
         rows[4].click();
         expect(picked).toEqual([f.componentInstance.lines[4]]);
      });
   });

   describe("classic look keeps the main markup (G1, G3)", () => {
      it("should keep the Texture and Line slots as divs that Tab does not reach", () => {
         const t = create<TextureComboBox>(TextureComboBox, { texture: 1, index: 1 });
         expect(t.nativeElement.querySelector("button")).toBeNull();
         const div: HTMLElement = t.nativeElement.querySelector("div.dropdown-toggle");
         expect(div).not.toBeNull();
         expect(div.tabIndex).toBe(-1);

         const l = create<LineComboBox>(LineComboBox, { line: 1, index: 1 });
         expect(l.nativeElement.querySelector("button")).toBeNull();
         expect(l.nativeElement.querySelector("div.dropdown-toggle").tabIndex).toBe(-1);
      });

      it("should keep the classic Texture and Line lists", () => {
         const t = create<StaticTexturePane>(StaticTexturePane, { texture: -1 });
         expect(t.nativeElement.querySelector(".texture-pane")).not.toBeNull();
         expect(t.nativeElement.querySelector(".sp-cell")).toBeNull();

         const l = create<StaticLinePane>(StaticLinePane, { line: 0 });
         expect(l.nativeElement.querySelectorAll(".line-pane").length).toBe(5);
         expect(l.nativeElement.querySelector(".sp-cell")).toBeNull();
      });
   });

   // R1 of the review: shape-pane.scss is shared (the Size row button imports it): the arrow goes only
   // from the slot triggers that carry .sp-slot-trigger
   describe("arrow removal is scoped to the slot triggers", () => {
      const css = readFileSync(join(__dirname, "shape-pane.scss"), "utf-8").replace(/\r\n/g, "\n");
      const block = (sel: string) => {
         const i = css.indexOf("\n" + sel + " {");
         expect(i).toBeGreaterThanOrEqual(0);
         return css.slice(i, css.indexOf("\n}\n", i));
      };

      it("should keep the caret on a plain button.sp-btn.dropdown-toggle (Size row button)", () => {
         const generic = block("button.sp-btn.dropdown-toggle");
         expect(generic).toMatch(/border-width: 4px 3px 0;/);
         expect(generic).not.toMatch(/display:\s*none/);
      });

      it("should hide the arrow only under .sp-slot-trigger", () => {
         expect(block("button.sp-btn.dropdown-toggle.sp-slot-trigger")).toMatch(/&::after \{\s*display: none;/);
      });

      it("should set .sp-slot-trigger on the modern Shape, Texture and Line slots only", () => {
         document.body.classList.add("viz-shell");
         const t = create<TextureComboBox>(TextureComboBox, { texture: 1 });
         const l = create<LineComboBox>(LineComboBox, { line: 1 });
         const sh = create<ShapeComboBox>(ShapeComboBox, { shapeStr: "909" });

         for(const f of [t, l, sh]) {
            expect(f.nativeElement.querySelector("button.dropdown-toggle").classList)
               .toContain("sp-slot-trigger");
         }
      });
   });
});
