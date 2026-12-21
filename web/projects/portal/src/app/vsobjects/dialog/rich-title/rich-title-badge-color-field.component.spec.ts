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
import { RichTitleTone } from "./rich-title-draft";
import { TONES } from "./rich-title-test-tones";

interface Pair { background: string | null; foreground: string | null }

describe("RichTitleBadgeColorField", () => {
   let comp: ComponentFixture<RichTitleBadgeColorField>;
   let emitted: Pair[];

   function create(background: string | null, foreground: string | null,
                   dark: boolean = false, tones: RichTitleTone[] = TONES,
                   noneLabel?: string): void
   {
      comp = TestBed.createComponent(RichTitleBadgeColorField);
      comp.componentInstance.background = background;
      comp.componentInstance.foreground = foreground;
      comp.componentInstance.tones = tones;
      comp.componentInstance.dark = dark;

      if(noneLabel !== undefined) {
         comp.componentInstance.noneLabel = noneLabel;
      }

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

   function halves(text: string): HTMLElement[] {
      return Array.from(button(text).querySelectorAll<HTMLElement>(
         ".rich-title-swatch .rich-title-swatch-half"));
   }

   function rgb(hex: string): string {
      const n = parseInt(hex.substring(1), 16);
      return `rgb(${n >> 16}, ${(n >> 8) & 255}, ${n & 255})`;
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

   describe("neutralTone", () => {
      function createWithNeutral(background: string | null, foreground: string | null): void {
         create(background, foreground, false, TONES, "_#(js:Unchanged)");
         comp.componentInstance.neutralTone = true;
         comp.detectChanges();
      }

      it("addsANeutralToneChipAfterTheNoneChip", () => {
         createWithNeutral(null, null);
         expect(buttons().map(b => b.textContent.trim())).toEqual([
            "_#(js:Unchanged)", "_#(js:Neutral)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)",
            "_#(js:Muted)", "_#(js:Custom colour)…"]);
         expect(button("_#(js:Unchanged)").getAttribute("aria-pressed")).toBe("true");
         expect(button("_#(js:Neutral)").getAttribute("aria-pressed")).toBe("false");
      });

      it("choosingNeutralWritesTheNeutralToneAndShowsItSelected", () => {
         createWithNeutral(null, null);
         button("_#(js:Neutral)").click();
         expect(emitted).toEqual([{ background: "tone:neutral", foreground: "tone:neutral" }]);
         comp.componentInstance.background = "tone:neutral";
         comp.componentInstance.foreground = "tone:neutral";
         comp.detectChanges();
         expect(button("_#(js:Neutral)").getAttribute("aria-pressed")).toBe("true");
         expect(button("_#(js:Unchanged)").getAttribute("aria-pressed")).toBe("false");
         expect(button("_#(js:Custom colour)…").getAttribute("aria-pressed")).toBe("false");
         expect(fields().length).toBe(0);
      });

      it("isOffByDefault", () => {
         create(null, null, false, TONES, "_#(js:Unchanged)");
         expect(buttons().map(b => b.textContent.trim())).toEqual([
            "_#(js:Unchanged)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Muted)",
            "_#(js:Custom colour)…"]);
      });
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
      expect(emitted).toEqual([{ background: "#dedcd8", foreground: "#555555" }]);
   });

   it("customSeedsFromTheToneInTheChartsLook", () => {
      create("tone:bad", "tone:bad", true);
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#463a31", foreground: "#e8954a" }]);
   });

   it("customSeedsFromTheLightToneWhenNotDark", () => {
      create("tone:bad", "tone:bad", false);
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#fbeee2", foreground: "#9d5817" }]);
   });

   it("aRuleCustomSeedsFromTheRunsOwnColours", () => {
      create(null, null, true, TONES, "_#(js:Unchanged)");
      comp.componentInstance.baseBackground = "tone:good";
      comp.componentInstance.baseForeground = "tone:good";
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#2a4344", foreground: "#3fbfb2" }]);
   });

   it("theCustomFieldsSeedWhatTheirNullChoiceDraws", () => {
      const customOf = (index: number) => Array.from<HTMLButtonElement>(
         comp.nativeElement.querySelectorAll("rich-title-color-field")[index]
            .querySelectorAll("button"))
         .find(b => b.textContent.trim() === "_#(js:Custom colour)…");

      create("#123456", null, true);
      comp.componentInstance.inherited = "#e6e1e5";
      comp.detectChanges();
      let [bg, fg] = fields();
      expect(bg.darkLook).toBe(true);
      expect(bg.inherited).toBe("#47454c");
      expect(fg.darkLook).toBe(true);
      expect(fg.inherited).toBe("#e6e1e5");
      customOf(1).click();
      expect(emitted).toEqual([{ background: "#123456", foreground: "#e6e1e5" }]);

      create("tone:good", "#123456", true);
      [bg, fg] = fields();
      expect(fg.inherited).toBe("#3fbfb2");

      create(null, "#123456", false);
      [bg, fg] = fields();
      expect(bg.darkLook).toBe(false);
      expect(bg.inherited).toBe("#dedcd8");
      expect(fg.inherited).toBe("#555555");
      customOf(0).click();
      expect(emitted).toEqual([{ background: "#dedcd8", foreground: "#123456" }]);

      create(null, "#123456", true, TONES, "_#(js:Unchanged)");
      comp.componentInstance.baseBackground = "tone:bad";
      comp.detectChanges();
      [bg, fg] = fields();
      expect(bg.inherited).toBe("#463a31");
      expect(fg.inherited).toBe("#e8954a");
   });

   it("eachToneSwatchShowsTheLightThenTheDarkFill", () => {
      create(null, null);
      const labels = ["_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Muted)"];

      ["good", "bad", "warning", "muted"].forEach((name, i) => {
         const tone = TONES.find(t => t.name === name);
         const [light, dark] = halves(labels[i]);
         expect(halves(labels[i]).length).toBe(2);
         expect(light.style.background).toBe(rgb(tone.lightFill));
         expect(dark.style.background).toBe(rgb(tone.darkFill));
         expect(light.style.boxShadow).toBe(`inset 0 0 0 1px ${tone.lightInk}`);
         expect(dark.style.boxShadow).toBe(`inset 0 0 0 1px ${tone.darkInk}`);
      });
   });

   it("hoverListsBothLooks", () => {
      create(null, null);
      expect(button("_#(js:Good)").getAttribute("title")).toBe(
         "_#(js:Good): _#(js:Light) #19766d/#e0f5f3 · _#(js:Dark) #3fbfb2/#2a4344");
   });

   it("neutralShowsTheNeutralToneSwatchAndStillStoresNothing", () => {
      create("tone:good", "tone:good");
      const [light, dark] = halves("_#(js:Neutral)");
      expect(halves("_#(js:Neutral)").length).toBe(2);
      expect(light.style.background).toBe(rgb("#dedcd8"));
      expect(dark.style.background).toBe(rgb("#47454c"));
      expect(light.style.boxShadow).toBe("inset 0 0 0 1px #555555");
      expect(dark.style.boxShadow).toBe("inset 0 0 0 1px #cac4d0");
      expect(button("_#(js:Neutral)").getAttribute("title")).toBe(
         "_#(js:Neutral): _#(js:Light) #555555/#dedcd8 · _#(js:Dark) #cac4d0/#47454c");
      button("_#(js:Neutral)").click();
      expect(emitted).toEqual([{ background: null, foreground: null }]);
   });

   it("withoutTonesTheSwatchesAreBlankWithNoTitle", () => {
      create(null, null, false, []);

      ["_#(js:Neutral)", "_#(js:Good)"].forEach(label => {
         const [light, dark] = halves(label);
         expect(light.style.background).toBe("");
         expect(dark.style.background).toBe("");
         expect(light.style.boxShadow).toBe("");
         expect(button(label).hasAttribute("title")).toBe(false);
      });
   });

   it("customIsNeverADeadClickWithoutTones", () => {
      create(null, null);
      comp.componentInstance.tones = [];
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual([{ background: "#ffffff", foreground: "#000000" }]);
   });

   it("aNoneLabelReplacesNeutral", () => {
      create("tone:good", "tone:good", false, TONES, "_#(js:Unchanged)");
      expect(buttons().map(b => b.textContent.trim())).toEqual([
         "_#(js:Unchanged)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Muted)",
         "_#(js:Custom colour)…"]);
      const none = button("_#(js:Unchanged)");
      expect(none.querySelector(".rich-title-swatch")).toBeNull();
      expect(none.hasAttribute("title")).toBe(false);
      expect(none.getAttribute("aria-pressed")).toBe("false");
      none.click();
      expect(emitted).toEqual([{ background: null, foreground: null }]);
      create(null, null, false, TONES, "_#(js:Unchanged)");
      expect(button("_#(js:Unchanged)").getAttribute("aria-pressed")).toBe("true");
   });

   it("aNoneLabelNamesNullInTheCustomFields", () => {
      create("tone:good", "#123456", false, TONES, "_#(js:Unchanged)");
      expect(fields().map(f => f.nullLabel)).toEqual(["_#(js:Unchanged)", "_#(js:Unchanged)"]);
   });

   it("withoutANoneLabelNothingChanges", () => {
      create(null, null);
      expect(comp.componentInstance.noneLabel).toBeNull();
      expect(buttons()[0].textContent.trim()).toBe("_#(js:Neutral)");
      expect(halves("_#(js:Neutral)").length).toBe(2);
      expect(button("_#(js:Neutral)").getAttribute("title")).toBe(
         "_#(js:Neutral): _#(js:Light) #555555/#dedcd8 · _#(js:Dark) #cac4d0/#47454c");
      expect(button("_#(js:Neutral)").getAttribute("aria-pressed")).toBe("true");
      button("_#(js:Neutral)").click();
      expect(emitted).toEqual([{ background: null, foreground: null }]);
      create("tone:good", "#123456");
      expect(fields().map(f => f.nullLabel)).toEqual(["_#(js:Neutral)", "_#(js:Automatic)"]);
   });

   it("customNestsBothFieldsUnderTheChips", () => {
      create("tone:good", "#123456");
      const kids = comp.nativeElement.querySelector("[role=group]").nextElementSibling;
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelectorAll("rich-title-color-field").length).toBe(2);
   });
});
