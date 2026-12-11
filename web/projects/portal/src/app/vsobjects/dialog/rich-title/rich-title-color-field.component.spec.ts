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
import { By } from "@angular/platform-browser";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { RichTitleTone } from "./rich-title-draft";
import { TONES } from "./rich-title-test-tones";
import { RichTitleColorField } from "./rich-title-color-field.component";


describe("RichTitleColorField", () => {
   let comp: ComponentFixture<RichTitleColorField>;
   let emitted: (string | null)[];

   function create(color: string | null, tones: RichTitleTone[] = TONES,
                   role: "text" | "background" = "text"): void
   {
      comp = TestBed.createComponent(RichTitleColorField);
      comp.componentInstance.color = color;
      comp.componentInstance.nullLabel = "_#(js:Inherit)";
      comp.componentInstance.tones = tones;
      comp.componentInstance.role = role;
      emitted = [];
      comp.componentInstance.colorChange.subscribe(c => emitted.push(c));
      comp.detectChanges();
   }

   function buttons(): HTMLButtonElement[] {
      return Array.from(comp.nativeElement.querySelectorAll("button"));
   }

   function button(text: string): HTMLButtonElement {
      return buttons().find(b => b.textContent.trim() === text);
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [RichTitleColorField] });
   });

   it("listsTheNullChoiceFiveTonesThenCustom", () => {
      create(null);
      expect(buttons().map(b => b.textContent.trim())).toEqual([
         "_#(js:Inherit)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Neutral)",
         "_#(js:Muted)", "_#(js:Custom colour)…"]);
      expect(buttons()[0].getAttribute("aria-pressed")).toBe("true");
      expect(buttons()[1].getAttribute("aria-pressed")).toBe("false");
      expect(buttons()[0].getAttribute("type")).toBe("button");
   });

   it("aToneStoresItsName", () => {
      create(null);
      button("_#(js:Good)").click();
      expect(emitted).toEqual(["tone:good"]);
   });

   it("showsTheCurrentToneAsPressed", () => {
      create("tone:bad");
      expect(button("_#(js:Bad)").getAttribute("aria-pressed")).toBe("true");
      expect(button("_#(js:Inherit)").getAttribute("aria-pressed")).toBe("false");
   });

   it("swatchesShowInksForTextAndFillsForBackgrounds", () => {
      create(null);
      let halves = button("_#(js:Good)").querySelectorAll<HTMLElement>(".rich-title-swatch-half");
      expect(halves[0].style.background).toBe("rgb(25, 118, 109)");
      expect(halves[1].style.background).toBe("rgb(63, 191, 178)");
      create(null, TONES, "background");
      halves = button("_#(js:Good)").querySelectorAll<HTMLElement>(".rich-title-swatch-half");
      expect(halves[0].style.background).toBe("rgb(224, 245, 243)");
      expect(halves[1].style.background).toBe("rgb(42, 67, 68)");
   });

   it("hoverShowsBothValues", () => {
      create(null);
      const title = button("_#(js:Good)").getAttribute("title");
      expect(title).toContain("#19766d");
      expect(title).toContain("#3fbfb2");
      expect(title).toBe("_#(js:Good): _#(js:Light) #19766d · _#(js:Dark) #3fbfb2");
   });

   it("aHexIsCustomWithTheNote", () => {
      create("#336699");
      expect(button("_#(js:Custom colour)…").getAttribute("aria-pressed")).toBe("true");
      expect(comp.debugElement.query(By.directive(ColorEditor))).not.toBeNull();
      expect(comp.nativeElement.textContent).toContain("_#(js:Stays the same in dark mode.)");
      comp.debugElement.query(By.directive(ColorEditor)).componentInstance
         .colorChange.emit("#aa0000");
      expect(emitted).toEqual(["#aa0000"]);
   });

   it("customSeedsBlackWhenNotAHex", () => {
      create("tone:good");
      expect(comp.debugElement.query(By.directive(ColorEditor))).toBeNull();
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#000000"]);
   });

   it("customKeepsAnExistingHex", () => {
      create("#336699");
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([]);
   });

   it("theNullChoiceStoresNothing", () => {
      create("#336699");
      button("_#(js:Inherit)").click();
      expect(emitted).toEqual([null]);
      expect(comp.nativeElement.querySelector("select")).toBeNull();
   });

   it("withoutTonesTheNamesStillShow", () => {
      create(null, []);
      expect(buttons().map(b => b.textContent.trim())).toEqual([
         "_#(js:Inherit)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Neutral)",
         "_#(js:Muted)", "_#(js:Custom colour)…"]);
      const halves = button("_#(js:Good)").querySelectorAll<HTMLElement>(".rich-title-swatch-half");
      expect(halves[0].style.background).toBe("");
   });

   it("showsNoEditorWhileTheColourIsNull", () => {
      create(null);
      expect(comp.debugElement.query(By.directive(ColorEditor))).toBeNull();
   });

   it("swatchHalvesAreTwoStyledSpansInsideTheSwatch", () => {
      create(null);
      const swatch = button("_#(js:Good)").querySelector(".rich-title-swatch");
      expect(swatch).not.toBeNull();
      expect(swatch.querySelectorAll(".rich-title-swatch-half").length).toBe(2);
   });

   it("theRoleInputIsNotADomRoleAttribute", () => {
      @Component({
         selector: "rich-title-role-host",
         template: `<rich-title-color-field role="background"></rich-title-color-field>`,
         imports: [RichTitleColorField]
      })
      class RoleHost {}

      const host = TestBed.createComponent(RoleHost);
      host.detectChanges();
      expect(host.nativeElement.querySelector("rich-title-color-field").hasAttribute("role"))
         .toBe(false);
   });
});
