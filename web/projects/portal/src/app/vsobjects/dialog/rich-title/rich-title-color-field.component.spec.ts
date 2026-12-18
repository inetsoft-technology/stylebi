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
import { RichTitleSeriesOption, RichTitleTone } from "./rich-title-draft";
import { TONES } from "./rich-title-test-tones";
import { RichTitleColorField } from "./rich-title-color-field.component";

function option(key: string, label: string, extra: Partial<RichTitleSeriesOption> = {})
   : RichTitleSeriesOption
{
   return {
      key, label, color: "#336699", fixed: true, measure: false, field: "Region",
      aggregate: null, ...extra
   };
}

const SERIES: RichTitleSeriesOption[] = [
   option("f=Region;v=East", "East", { color: "#aa0000" }),
   option("m=Sum%28Sales%29", "Sum(Sales)", { measure: true, field: null }),
   option("f=State;v=NY", "NY", { field: "State", fixed: false }),
   option("f=Region;v=West", "West", { color: "#00aa00" }),
   option("m=Sum%28Profit%29", "Sum(Profit)", { measure: true, field: null }),
   option("f=Region;v=East;m=Sum%28Cost%29", "East", {
      aggregate: "Sum(Cost)", color: "#0000aa"
   })
];

describe("RichTitleColorField", () => {
   let comp: ComponentFixture<RichTitleColorField>;
   let emitted: (string | null)[];

   function create(color: string | null, tones: RichTitleTone[] = TONES,
                   role: "text" | "background" = "text",
                   series: RichTitleSeriesOption[] = null): void
   {
      comp = TestBed.createComponent(RichTitleColorField);
      comp.componentInstance.color = color;
      comp.componentInstance.nullLabel = "_#(js:Inherit)";
      comp.componentInstance.tones = tones;
      comp.componentInstance.role = role;
      comp.componentInstance.series = series;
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

   it("customSeedsTheToneInTheChartsLook", () => {
      create("tone:good");
      expect(comp.debugElement.query(By.directive(ColorEditor))).toBeNull();
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#19766d"]);
      create("tone:good");
      comp.componentInstance.darkLook = true;
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#3fbfb2"]);
      create("tone:good", TONES, "background");
      comp.componentInstance.darkLook = true;
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#2a4344"]);
   });

   it("customSeedsWhatTheNullChoiceDraws", () => {
      create(null);
      comp.componentInstance.darkLook = true;
      comp.componentInstance.inherited = "#cac4d0";
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#cac4d0"]);
      create(null);
      comp.componentInstance.inherited = "#1d1b20";
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#1d1b20"]);
   });

   it("customSeedsTheBoundSeriesColour", () => {
      create("series:f=Region;v=West", TONES, "text", SERIES);
      comp.componentInstance.inherited = "#cac4d0";
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#00aa00"]);
   });

   it("customSeedsWhatAnUnknownColourDrawsElseBlack", () => {
      create("tone:good", []);
      comp.componentInstance.inherited = "#cac4d0";
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#cac4d0"]);
      create("series:f=Region;v=Gone", TONES, "text", SERIES);
      comp.componentInstance.inherited = "#cac4d0";
      button("_#(js:Custom colour)…").click();
      expect(emitted).toEqual(["#cac4d0"]);
      create(null);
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

   function groups(): HTMLElement[] {
      return Array.from(comp.nativeElement.querySelectorAll(".rich-title-series-group"));
   }

   function bound(): HTMLElement {
      return comp.nativeElement.querySelector(".rich-title-series-bound");
   }

   it("the series choice lists measures then fields and emits series:key", () => {
      create(null, TONES, "text", SERIES);
      expect(buttons().map(b => b.textContent.trim())).toEqual([
         "_#(js:Inherit)", "_#(js:Good)", "_#(js:Bad)", "_#(js:Warning)", "_#(js:Neutral)",
         "_#(js:Muted)", "_#(js:Custom colour)…", "_#(js:Series)"]);
      const series = button("_#(js:Series)");
      expect(series.title)
         .toBe("_#(js:Colours the run like one of the chart's series, so the word matches the legend.)");
      expect(button("_#(js:Inherit)").hasAttribute("title")).toBe(false);
      expect(series.hasAttribute("aria-pressed")).toBe(false);
      expect(series.getAttribute("aria-expanded")).toBe("false");
      expect(series.hasAttribute("aria-controls")).toBe(false);
      expect(series.classList.contains("active")).toBe(false);
      expect(button("_#(js:Inherit)").getAttribute("aria-pressed")).toBe("true");
      expect(groups().length).toBe(0);
      series.click();
      comp.detectChanges();
      expect(emitted).toEqual([]);
      expect(series.getAttribute("aria-expanded")).toBe("true");
      const list = comp.nativeElement.querySelector(".rich-title-series-list");
      expect(list.id).toMatch(/^rich-title-series-list-\d+$/);
      expect(series.getAttribute("aria-controls")).toBe(list.id);
      expect(groups().map(g => g.querySelector(".rich-title-series-heading").textContent.trim()))
         .toEqual(["_#(js:Measures)", "Region", "State", "Region · Sum(Cost)"]);
      expect(groups().map(g => Array.from(g.querySelectorAll("button"))
         .map(b => b.textContent.trim())))
         .toEqual([["Sum(Sales)", "Sum(Profit)"], ["East", "West"], ["NY"], ["East"]]);
      const swatch = groups()[1].querySelector<HTMLElement>("button .rich-title-swatch-fill");
      expect(swatch.style.background).toBe("rgb(170, 0, 0)");
      groups()[1].querySelectorAll("button")[1].click();
      expect(emitted).toEqual(["series:f=Region;v=West"]);
      comp.detectChanges();
      expect(groups().length).toBe(0);
      button("_#(js:Series)").click();
      comp.detectChanges();
      groups()[3].querySelector("button").click();
      expect(emitted[1]).toBe("series:f=Region;v=East;m=Sum%28Cost%29");
   });

   it("a non-fixed bound value shows the mapping note", () => {
      const note = "_#(js:Series colours are most reliable with a fixed colour mapping.)";
      create("series:f=State;v=NY", TONES, "text", SERIES);
      expect(button("_#(js:Series)").classList.contains("active")).toBe(true);
      expect(button("_#(js:Inherit)").getAttribute("aria-pressed")).toBe("false");
      expect(button("_#(js:Custom colour)…").getAttribute("aria-pressed")).toBe("false");
      expect(bound().textContent.trim()).toBe("NY");
      expect(comp.nativeElement.textContent).toContain(note);
      expect(comp.debugElement.query(By.directive(ColorEditor))).toBeNull();

      create("series:f=Region;v=East", TONES, "text", SERIES);
      expect(bound().textContent.trim()).toBe("East");
      expect(bound().querySelector<HTMLElement>(".rich-title-swatch-fill").style.background)
         .toBe("rgb(170, 0, 0)");
      expect(comp.nativeElement.textContent).not.toContain(note);
      button("_#(js:Series)").click();
      comp.detectChanges();
      const east = groups()[1].querySelectorAll("button")[0];
      expect(east.getAttribute("aria-pressed")).toBe("true");
      expect(groups()[3].querySelector("button").getAttribute("aria-pressed")).toBe("false");
   });

   it("a bound key missing from the list shows its stored value text", () => {
      create("series:f=Region;v=North+East%3Bx", TONES, "text", SERIES);
      expect(bound().textContent.trim()).toBe("North East;x");
      expect(comp.nativeElement.textContent)
         .not.toContain("_#(js:Series colours are most reliable with a fixed colour mapping.)");
      create("series:m=Sum%28Margin%29", TONES, "text", null);
      expect(button("_#(js:Series)").classList.contains("active")).toBe(true);
      expect(bound().textContent.trim()).toBe("Sum(Margin)");
      // no list to open
      expect(button("_#(js:Series)").disabled).toBe(true);
      expect(button("_#(js:Series)").hasAttribute("aria-expanded")).toBe(false);
      comp.componentInstance.toggleSeries();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-series-list")).toBeNull();
      create("series:m=Sum%28Margin%29", TONES, "text", []);
      expect(button("_#(js:Series)").disabled).toBe(true);
      expect(comp.nativeElement.querySelector(".rich-title-series-list")).toBeNull();
      create("series:f=Region;v=a%", TONES, "text", SERIES);
      expect(bound().textContent.trim()).toBe("f=Region;v=a%");
   });

   it("another choice closes the series list", () => {
      create(null, TONES, "text", SERIES);
      button("_#(js:Series)").click();
      comp.detectChanges();
      expect(button("_#(js:Series)").getAttribute("aria-expanded")).toBe("true");
      button("_#(js:Good)").click();
      comp.detectChanges();
      expect(groups().length).toBe(0);
      expect(button("_#(js:Series)").getAttribute("aria-expanded")).toBe("false");
      expect(emitted).toEqual(["tone:good"]);
   });

   it("a new colour closes the series list", () => {
      create(null, TONES, "text", SERIES);
      button("_#(js:Series)").click();
      comp.detectChanges();
      comp.componentInstance.color = null;
      comp.detectChanges();
      expect(groups().length).toBe(4);
      comp.componentInstance.color = "tone:bad";
      comp.detectChanges();
      expect(groups().length).toBe(0);
      expect(button("_#(js:Series)").getAttribute("aria-expanded")).toBe("false");
   });

   it("no series input shows no Series choice", () => {
      create(null);
      expect(button("_#(js:Series)")).toBeUndefined();
      create("#336699", TONES, "text", []);
      expect(button("_#(js:Series)")).toBeUndefined();
      expect(bound()).toBeNull();
   });

   function kidsAfterChips(): HTMLElement {
      const chips = comp.nativeElement.querySelector("[role=group]");
      return chips.nextElementSibling;
   }

   it("customNestsItsEditorUnderTheChips", () => {
      create("#123456");
      const kids = kidsAfterChips();
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelector("color-editor")).not.toBeNull();
   });

   it("theBoundSeriesNestsUnderTheChips", () => {
      create("series:f=Region;v=West", TONES, "text", SERIES);
      const kids = kidsAfterChips();
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelector(".rich-title-series-bound")).not.toBeNull();
      button("_#(js:Series)").click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelectorAll(".rich-title-kids").length).toBe(1);
      expect(kidsAfterChips().querySelector(".rich-title-series-list")).not.toBeNull();
   });

   it("noNestedBlockWhenNothingIsRevealed", () => {
      create("tone:good");
      expect(comp.nativeElement.querySelector(".rich-title-kids")).toBeNull();
   });

   describe("nullTone", () => {
      function mutedChip(): HTMLButtonElement {
         return button("_#(js:Muted)");
      }

      function createTone(color: string | null, nullTone: string | null): void {
         comp = TestBed.createComponent(RichTitleColorField);
         comp.componentInstance.color = color;
         comp.componentInstance.nullLabel = "_#(js:Inherit)";
         comp.componentInstance.tones = TONES;
         comp.componentInstance.nullTone = nullTone;
         emitted = [];
         comp.componentInstance.colorChange.subscribe(c => emitted.push(c));
         comp.detectChanges();
      }

      it("hidesTheNullChipAndShowsItsToneSelectedForNull", () => {
         createTone(null, "muted");
         expect(button("_#(js:Inherit)")).toBeUndefined();
         expect(mutedChip().classList.contains("active")).toBe(true);
         expect(mutedChip().getAttribute("aria-pressed")).toBe("true");
         expect(button("_#(js:Good)").getAttribute("aria-pressed")).toBe("false");
      });

      it("choosingTheNullToneEmitsNullAndAnotherToneItsName", () => {
         createTone("tone:good", "muted");
         mutedChip().click();
         button("_#(js:Bad)").click();
         expect(emitted).toEqual([null, "tone:bad"]);
      });

      it("anExplicitNullToneShowsSelected", () => {
         createTone("tone:muted", "muted");
         expect(mutedChip().getAttribute("aria-pressed")).toBe("true");
      });

      it("anUnknownNullToneChangesNothing", () => {
         createTone(null, "missing");
         expect(button("_#(js:Inherit)").getAttribute("aria-pressed")).toBe("true");
         expect(mutedChip().getAttribute("aria-pressed")).toBe("false");
         mutedChip().click();
         expect(emitted).toEqual(["tone:muted"]);
      });

      it("aCustomColourDeselectsTheNullTone", () => {
         createTone("#112233", "muted");
         expect(mutedChip().getAttribute("aria-pressed")).toBe("false");
      });
   });
});
