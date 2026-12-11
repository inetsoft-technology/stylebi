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
import { By } from "@angular/platform-browser";
import { RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import { RichTitleColorField } from "./rich-title-color-field.component";
import { TONES } from "./rich-title-test-tones";

interface Pair { background: string | null; foreground: string | null }

describe("RichTitleBadgeColorField", () => {
   let comp: ComponentFixture<RichTitleBadgeColorField>;
   let emitted: Pair[];

   function create(background: string | null, foreground: string | null,
                   dark: boolean = false): void
   {
      comp = TestBed.createComponent(RichTitleBadgeColorField);
      comp.componentInstance.background = background;
      comp.componentInstance.foreground = foreground;
      comp.componentInstance.tones = TONES;
      comp.componentInstance.dark = dark;
      emitted = [];
      comp.componentInstance.colorsChange.subscribe(c => emitted.push(c));
      comp.detectChanges();
   }

   function buttons(): HTMLButtonElement[] {
      return Array.from(comp.nativeElement.querySelectorAll("button.rich-title-badge-choice"));
   }

   function button(text: string): HTMLButtonElement {
      return buttons().find(b => b.textContent.trim() === text);
   }

   function fields(): RichTitleColorField[] {
      return comp.debugElement.queryAll(By.directive(RichTitleColorField))
         .map(d => d.componentInstance);
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [RichTitleBadgeColorField] });
   });

   it("noColourShowsNeutral", () => {
      create(null, null);
      expect(buttons().map(b => b.textContent.trim())).toEqual([
         "_#(js:Neutral)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Muted)",
         "_#(js:Custom colour)…"]);
      expect(button("_#(js:Neutral)").getAttribute("aria-pressed")).toBe("true");
      expect(button("_#(js:Good)").getAttribute("aria-pressed")).toBe("false");
      expect(fields().length).toBe(0);
   });

   it("aToneWritesBothColours", () => {
      create(null, null);
      button("_#(js:Good)").click();
      expect(emitted).toEqual([{ background: "tone:good", foreground: "tone:good" }]);
   });

   it("showsTheMatchingTonePressed", () => {
      create("tone:warning", "tone:warning");
      expect(button("_#(js:Warning)").getAttribute("aria-pressed")).toBe("true");
      expect(fields().length).toBe(0);
   });

   it("neutralStoresNothing", () => {
      create("tone:good", "tone:good");
      button("_#(js:Neutral)").click();
      expect(emitted).toEqual([{ background: null, foreground: null }]);
   });

   it("aMixedPairShowsCustomWithTwoFields", () => {
      create("tone:good", "#123456");
      expect(button("_#(js:Custom colour)…").getAttribute("aria-pressed")).toBe("true");
      const [bg, fg] = fields();
      expect(fields().length).toBe(2);
      expect(bg.role).toBe("background");
      expect(bg.nullLabel).toBe("_#(js:Neutral)");
      expect(bg.color).toBe("tone:good");
      expect(fg.role).toBe("text");
      expect(fg.nullLabel).toBe("_#(js:Automatic)");
      expect(fg.color).toBe("#123456");
      bg.colorChange.emit("tone:bad");
      fg.colorChange.emit(null);
      expect(emitted).toEqual([
         { background: "tone:bad", foreground: "#123456" },
         { background: "tone:good", foreground: null }]);
   });

   it("customSeedsFromNeutral", () => {
      create(null, null);
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#eeeeee", foreground: "#444444" }]);
   });

   it("customSeedsFromTheToneInTheChartsLook", () => {
      create("tone:bad", "tone:bad", true);
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#463a31", foreground: "#e8954a" }]);
   });

   it("customSeedsFromTheLightToneWhenNotDark", () => {
      create("tone:bad", "tone:bad", false);
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#fbe9dc", foreground: "#b4561a" }]);
   });

   it("customIsNeverADeadClickWithoutTones", () => {
      create(null, null);
      comp.componentInstance.tones = [];
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#ffffff", foreground: "#000000" }]);
   });
});
