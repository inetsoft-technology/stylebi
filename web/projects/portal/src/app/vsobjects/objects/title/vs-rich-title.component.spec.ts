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

import { Component, NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { RichTitleModel } from "../../model/rich-title-model";
import { VSRichTitle } from "./vs-rich-title.component";

function run(text: string, x: number, top: number, color: string) {
   return { text, x, top, width: 60, height: 14, ascent: 11,
            cssFont: "bold 14px Roboto, roboto, arial, helvetica, sans-serif", color };
}

function line(x: number, top: number, runs: any[]) {
   return { x, top, width: 60, height: 14, ascent: 11, runs };
}

function cell(row: number, col: number, x: number, y: number, width: number, height: number,
              lines: any[], background: string = null, radius: number = 0)
{
   return { row, col, rowSpan: 1, colSpan: 1, x, y, width, height, background, radius, lines,
            boxX: 4, boxY: 2, boxWidth: 30, boxHeight: 20 };
}

function createModel(): RichTitleModel {
   return {
      width: 400,
      columnWidths: [319, 65],
      rowHeights: [14, 24],
      columnGap: 16,
      rowGap: 4,
      contentHeight: 42,
      laneHeight: 60,
      offsetY: 5,
      cells: [
         cell(0, 0, 0, 0, 319, 14, [line(0, 0, [run("Revenue", 0, 0, "#4b5563")])]),
         cell(0, 1, 335, 0, 65, 14, [line(30, 0, [run("Q3 2026", 0, 0, "#111827")])]),
         cell(1, 0, 0, 18, 319, 24, [line(0, 0, [run("$4.82M", 0, 0, "#111827")])]),
         cell(1, 1, 335, 18, 65, 24,
              [line(0, 10, [run("Target ", 0, 0, "#6b7280"), run("$4.50M", 40, 0, "#6b7280")])]),
         cell(2, 0, 0, 46, 80, 20, [line(0, 0, [run("Box", 0, 0, "#ffffff")])], "#0f766e", 18)
      ]
   };
}

@Component({
   selector: "test-app",
   template: "<vs-rich-title [model]='model'></vs-rich-title>",
   standalone: true,
   imports: [VSRichTitle]
})
class TestApp {
   model: RichTitleModel = createModel();
}

describe("VSRichTitle", () => {
   let el: HTMLElement;

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [TestApp, VSRichTitle], schemas: [NO_ERRORS_SCHEMA] });
      const fixture = TestBed.createComponent(TestApp);
      fixture.detectChanges();
      el = fixture.nativeElement;
   });

   it("places the content at the server offset", () => {
      const content = el.querySelector(".rich-title-content") as HTMLElement;
      expect(content.style.marginTop).toBe("5px");
      expect(content.style.height).toBe("42px");
   });

   it("places every cell at its rectangle", () => {
      const cellEl = el.querySelectorAll(".rich-title-cell")[3] as HTMLElement;
      expect(cellEl.style.left).toBe("335px");
      expect(cellEl.style.top).toBe("18px");
      expect(cellEl.style.width).toBe("65px");
      expect(cellEl.style.height).toBe("24px");
   });

   it("draws each run at its position with its colour", () => {
      const runEl = el.querySelector(".rich-title-run") as HTMLElement;
      expect(runEl.textContent).toBe("Revenue");
      expect(runEl.style.left).toBe("0px");
      expect(runEl.style.color).toBe("rgb(75, 85, 99)");
   });

   it("keeps the spaces the author typed", () => {
      const runs = Array.from(el.querySelectorAll(".rich-title-run"));
      const target = runs.find(r => r.textContent.startsWith("Target "));
      expect(target.textContent).toBe("Target ");
   });

   it("paints the box at its rectangle", () => {
      const cellEl = el.querySelectorAll(".rich-title-cell")[4] as HTMLElement;
      const boxes = cellEl.querySelectorAll(".rich-title-box");
      expect(boxes.length).toBe(1);
      const box = boxes[0] as HTMLElement;
      expect(box.style.left).toBe("4px");
      expect(box.style.top).toBe("2px");
      expect(box.style.width).toBe("30px");
      expect(box.style.height).toBe("20px");
      expect(box.style.background).toContain("rgb(15, 118, 110)");
      expect(box.style.borderRadius).toBe("18px");
      expect(cellEl.style.background).toBe("");
   });

   it("draws no box without a background", () => {
      const cellEl = el.querySelectorAll(".rich-title-cell")[0] as HTMLElement;
      expect(cellEl.querySelector(".rich-title-box")).toBeNull();
   });

   it("clips instead of wrapping", () => {
      el.querySelectorAll(".rich-title-cell").forEach(
         (c: HTMLElement) => expect(c.style.overflow).toBe("hidden"));
      el.querySelectorAll(".rich-title-run").forEach(
         (r: HTMLElement) => expect(r.style.whiteSpace).toBe("pre"));
   });

   describe("baseline", () => {
      it("gives a text run its font through the stylesheet, with no inline shorthand", () => {
         const runEl = el.querySelector(".rich-title-run") as HTMLElement;
         expect(runEl.style.getPropertyValue("--rich-title-font"))
            .toBe("bold 14px Roboto, roboto, arial, helvetica, sans-serif");
         expect(runEl.style.font).toBe("");
         expect(runEl.style.lineHeight).toBe("");
      });

      it("sets a text run's strut to the model's ascent", () => {
         const runEl = el.querySelector(".rich-title-run") as HTMLElement;
         expect(runEl.style.getPropertyValue("--rich-title-ascent")).toBe("11px");
      });

      it("zeroes a text run's line height so the strut places the baseline", () => {
         const runEl = el.querySelector(".rich-title-run") as HTMLElement;
         expect(["0", "0px"]).toContain(getComputedStyle(runEl).lineHeight);
      });
   });

   describe("symbols and badges", () => {
      const symbolRun = (x: number, top: number, size: number): any => ({
         kind: "symbol", path: "M5 1L9.5 9L0.5 9Z", text: "", x, top, width: size, height: size,
         ascent: 0, cssFont: null, color: "#19766d"
      });

      function renderRuns(runs: any[]): HTMLElement {
         const fixture = TestBed.createComponent(TestApp);
         fixture.componentInstance.model = {
            ...createModel(),
            cells: [cell(0, 0, 0, 0, 100, 20, [line(0, 0, runs)])]
         };
         fixture.detectChanges();
         return fixture.nativeElement;
      }

      const badgeRun = (symbol?: any): any => ({
         kind: "badge", text: "OK", x: 18, top: 0, width: 22, height: 20, ascent: 11,
         cssFont: "bold 12px Roboto, roboto, arial, helvetica, sans-serif", color: "#19766d",
         badge: { background: "#e0f5f3", radius: 10, textX: 6, textTop: 3, textHeight: 14, symbol }
      });

      it("drawsASymbolAsTheServersPath", () => {
         const root = renderRuns([symbolRun(13, 2, 8)]);
         const svgs = root.querySelectorAll("svg.rich-title-symbol");
         expect(svgs.length).toBe(1);
         const svg = svgs[0] as SVGElement;
         expect(svg.getAttribute("viewBox")).toBe("0 0 10 10");
         expect(svg.getAttribute("aria-hidden")).toBe("true");
         expect(svg.style.left).toBe("13px");
         expect(svg.style.top).toBe("2px");
         expect(svg.style.width).toBe("8px");
         expect(svg.style.height).toBe("8px");
         const path = svg.querySelector("path");
         expect(path.getAttribute("d")).toBe("M5 1L9.5 9L0.5 9Z");
         expect(path.getAttribute("fill")).toBe("#19766d");
      });

      it("drawsABadgeAsAPillWithItsText", () => {
         const root = renderRuns([badgeRun()]);
         const badges = root.querySelectorAll(".rich-title-badge");
         expect(badges.length).toBe(1);
         const badge = badges[0] as HTMLElement;
         expect(badge.style.left).toBe("18px");
         expect(badge.style.top).toBe("0px");
         expect(badge.style.width).toBe("22px");
         expect(badge.style.height).toBe("20px");
         expect(badge.style.background).toContain("rgb(224, 245, 243)");
         expect(badge.style.borderRadius).toBe("10px");
         const text = badge.querySelector(".rich-title-badge-text") as HTMLElement;
         expect(text.style.left).toBe("6px");
         expect(text.style.top).toBe("3px");
         expect(text.style.height).toBe("14px");
         expect(text.style.whiteSpace).toBe("pre");
         expect(text.textContent).toBe("OK");
         expect(root.querySelector(".rich-title-run")).toBeNull();
      });

      it("aBadgeDrawsItsLeadingSymbol", () => {
         const root = renderRuns([badgeRun(symbolRun(5, 6, 8))]);
         const badge = root.querySelector(".rich-title-badge");
         const svgs = badge.querySelectorAll("svg.rich-title-symbol");
         expect(svgs.length).toBe(1);
         expect((svgs[0] as SVGElement).style.left).toBe("5px");
         expect(root.querySelectorAll("svg").length).toBe(1);
      });

      it("badgeTextSitsOnTheModelBaselineLikeATextRun", () => {
         const text = renderRuns([badgeRun()]).querySelector(".rich-title-badge-text") as HTMLElement;
         expect(text.style.getPropertyValue("--rich-title-font"))
            .toBe("bold 12px Roboto, roboto, arial, helvetica, sans-serif");
         expect(text.style.getPropertyValue("--rich-title-ascent")).toBe("11px");
         expect(text.style.font).toBe("");
         expect(["0", "0px"]).toContain(getComputedStyle(text).lineHeight);
      });

      it("aDecoratedBadgeAndTextRunDrawTheirDecoration", () => {
         const badge = renderRuns([{ ...badgeRun(), decoration: "underline" }])
            .querySelector(".rich-title-badge-text") as HTMLElement;
         expect(badge.style.textDecoration).toContain("underline");
         const text = renderRuns([{ ...run("Plain", 0, 0, "#111827"), decoration: "underline line-through" }])
            .querySelector(".rich-title-run") as HTMLElement;
         expect(text.style.textDecoration).toContain("underline");
         expect(text.style.textDecoration).toContain("line-through");
      });

      it("aRunWithoutDecorationSetsNone", () => {
         const text = renderRuns([run("Plain", 0, 0, "#111827")])
            .querySelector(".rich-title-run") as HTMLElement;
         expect(text.style.textDecoration).toBe("");
      });

      it("aBadgeWithoutASymbolDrawsNoSvg", () => {
         expect(renderRuns([badgeRun()]).querySelector("svg")).toBeNull();
      });

      it("aTextRunDrawsAsBefore", () => {
         const root = renderRuns([run("Plain", 0, 0, "#111827")]);
         expect(root.querySelector("svg")).toBeNull();
         expect(root.querySelector(".rich-title-badge")).toBeNull();
         expect(root.querySelectorAll(".rich-title-run").length).toBe(1);
      });
   });

   describe("info button and spoken sentence", () => {
      @Component({
         selector: "info-host",
         template: "<div (mousedown)='downs = downs + 1' (click)='clicks = clicks + 1'><vs-rich-title [model]='model' " +
            "[spoken]='spoken' [interactive]='interactive'></vs-rich-title></div>",
         standalone: true,
         imports: [VSRichTitle]
      })
      class InfoHost {
         model: RichTitleModel;
         spoken = "Net revenue retention is 104%";
         interactive = true;
         downs = 0;
         clicks = 0;
      }

      const infoRun = (extra: any = {}): any => ({
         kind: "symbol", path: "M5 1L9.5 9L0.5 9Z", text: "", x: 13, top: 6, width: 8, height: 8,
         ascent: 0, cssFont: null, color: "#19766d", tooltip: "Trailing twelve months",
         label: "Net revenue retention", ...extra
      });

      function render(runs: any[], interactive = true): any {
         const fixture = TestBed.createComponent(InfoHost);
         fixture.componentInstance.interactive = interactive;
         fixture.componentInstance.model = {
            ...createModel(),
            cells: [cell(0, 0, 0, 0, 100, 20,
               [{ x: 0, top: 0, width: 100, height: 20, ascent: 11, runs }])]
         };
         fixture.detectChanges();
         return fixture;
      }

      const button = (fixture: any) =>
         fixture.nativeElement.querySelector("button.rich-title-info") as HTMLButtonElement;

      beforeEach(() => {
         const matches = Element.prototype.matches;
         vi.spyOn(Element.prototype, "matches").mockImplementation(function(this: Element, s: string) {
            return s === ":focus-visible" ? true : matches.call(this, s);
         });
      });

      afterEach(() => {
         document.querySelectorAll("w-tooltip").forEach(e => e.remove());
         vi.restoreAllMocks();
      });

      it("an info run is a button named after its label", () => {
         const b = button(render([infoRun()]));
         expect(b.type).toBe("button");
         expect(b.getAttribute("aria-label")).toBe("_#(js:About) Net revenue retention");
         expect(b.getAttribute("aria-description")).toBe("Trailing twelve months");
         expect(b.getAttribute("title")).toBe("");
      });

      it("an info run without a label is named Info", () => {
         const b = button(render([infoRun({ label: undefined })]));
         expect(b.getAttribute("aria-label")).toBe("_#(js:Info)");
      });

      it("a symbol without a tooltip stays a plain symbol", () => {
         const fixture = render([infoRun({ tooltip: undefined })]);
         expect(button(fixture)).toBeNull();
         expect(fixture.nativeElement.querySelectorAll("svg.rich-title-symbol").length).toBe(1);
      });

      it("the runs are hidden from screen readers and the sentence is read", () => {
         const fixture = render([run("Revenue", 0, 0, "#111827"), infoRun()]);
         const hidden = fixture.nativeElement.querySelectorAll(
            ".rich-title-run, .rich-title-badge, svg");
         expect(hidden.length).toBeGreaterThan(1);
         hidden.forEach((e: Element) => expect(e.getAttribute("aria-hidden")).toBe("true"));
         expect(fixture.nativeElement.querySelector(".rich-title-spoken").textContent)
            .toBe("Net revenue retention is 104%");
      });

      it("a tooltip with markup shows as text", () => {
         const markup = "<b>x</b> & <img src=x onerror=alert(1)>";
         const fixture = render([infoRun({ tooltip: markup })]);
         button(fixture).dispatchEvent(new FocusEvent("focus"));
         const tip = document.querySelector("w-tooltip") as HTMLElement;
         expect(tip).not.toBeNull();
         expect(tip.textContent).toContain(markup);
         expect(tip.querySelector("img")).toBeNull();
         expect(tip.querySelector("b")).toBeNull();
      });

      it("a tooltip line break shows as a break", () => {
         const fixture = render([infoRun({ tooltip: "a\nb" })]);
         button(fixture).dispatchEvent(new FocusEvent("focus"));
         const tip = document.querySelector("w-tooltip") as HTMLElement;
         expect(tip.querySelectorAll("br").length).toBe(1);
      });

      it("in the viewer the button is a tab stop and a mousedown does not reach the title", () => {
         const fixture = render([infoRun()]);
         const b = button(fixture);
         expect(b.getAttribute("tabindex")).toBe("0");
         b.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         expect(fixture.componentInstance.downs).toBe(0);
         b.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(fixture.componentInstance.clicks).toBe(0);
      });

      it("in the composer the button is not a tab stop and clicks pass through", () => {
         const fixture = render([infoRun()], false);
         const b = button(fixture);
         expect(b.getAttribute("tabindex")).toBe("-1");
         b.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         expect(fixture.componentInstance.downs).toBe(1);
         b.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(fixture.componentInstance.clicks).toBe(1);
         b.dispatchEvent(new FocusEvent("focus"));
         expect(document.querySelector("w-tooltip")).toBeNull();
      });

      it("Escape closes a click-opened tooltip", () => {
         const fixture = render([infoRun()]);
         button(fixture).dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(document.querySelector("w-tooltip")).not.toBeNull();
         document.body.dispatchEvent(
            new KeyboardEvent("keydown", { key: "Escape", bubbles: true, cancelable: true }));
         document.body.dispatchEvent(
            new KeyboardEvent("keyup", { key: "Escape", bubbles: true, cancelable: true }));
         expect(document.querySelector("w-tooltip")).toBeNull();
      });

      it("the button grows to 24 px around a small icon but stays inside its line", () => {
         const b = button(render([infoRun()]));
         expect(b.style.width).toBe("24px");
         expect(b.style.height).toBe("20px");
         expect(b.style.left).toBe("5px");
         expect(b.style.top).toBe("0px");
         const svg = b.querySelector("svg") as SVGElement;
         expect(svg.style.left).toBe("8px");
         expect(svg.style.top).toBe("6px");
         expect(svg.style.width).toBe("8px");
         expect(svg.style.height).toBe("8px");
      });

      it("the button does not leave the line at its left edge", () => {
         const b = button(render([infoRun({ x: 0 })]));
         expect(b.style.left).toBe("0px");
         const svg = b.querySelector("svg") as SVGElement;
         expect(svg.style.left).toBe("0px");
      });
   });

   describe("progress run", () => {
      const bar = (extra: any = {}): any => ({
         kind: "progress", text: "", x: 10, top: 4, width: 96, height: 8, ascent: 0,
         cssFont: "12px Roboto, roboto, arial, helvetica, sans-serif", color: "#0490ff",
         trackColor: "#e4e3e0", fillWidth: 69, ...extra
      });

      function render(runs: any[], spoken: string = null): HTMLElement {
         const fixture = TestBed.createComponent(VSRichTitle);
         fixture.componentRef.setInput("model", {
            ...createModel(),
            cells: [cell(0, 0, 0, 0, 400, 20,
               [{ x: 0, top: 0, width: 400, height: 20, ascent: 11, runs }])]
         });
         fixture.componentRef.setInput("spoken", spoken);
         fixture.detectChanges();
         return fixture.nativeElement;
      }

      const track = (root: HTMLElement) =>
         root.querySelector(".rich-title-progress") as HTMLElement;
      const fill = (root: HTMLElement) =>
         root.querySelector(".rich-title-progress-fill") as HTMLElement;

      it("draws the track at the server's box in the server's colour, with round ends", () => {
         const t = track(render([bar()]));
         expect(t.style.left).toBe("10px");
         expect(t.style.top).toBe("4px");
         expect(t.style.width).toBe("96px");
         expect(t.style.height).toBe("8px");
         expect(t.style.background).toContain("rgb(228, 227, 224)");
         expect(t.style.borderRadius).toBe("4px");
      });

      it("draws the fill inside the track as its own capsule at the server's width", () => {
         const root = render([bar()]);
         const f = fill(root);
         expect(f.parentElement).toBe(track(root));
         expect(f.style.width).toBe("69px");
         expect(f.style.height).toBe("8px");
         expect(f.style.left).toBe("");
         expect(f.style.top).toBe("");
         expect(f.style.background).toContain("rgb(4, 144, 255)");
         expect(f.style.borderRadius).toBe("4px");
      });

      it("a fill shorter than the bar is high takes half its own width as radius", () => {
         const f = fill(render([bar({ fillWidth: 5 })]));
         expect(f.style.width).toBe("5px");
         expect(f.style.borderRadius).toBe("2.5px");
      });

      it("the track clips a short fill to its round ends", () => {
         const root = render([bar({ fillWidth: 5 })]);
         const t = track(root);
         expect(getComputedStyle(t).overflow).toBe("hidden");
         const f = fill(root);
         expect(f.parentElement).toBe(t);
         expect(f.style.borderRadius).toBe("2.5px");
         expect(t.style.borderRadius).toBe("4px");
      });

      it("a full bar's fill is as wide as the track", () => {
         const root = render([bar({ fillWidth: 96 })]);
         expect(fill(root).style.width).toBe(track(root).style.width);
      });

      it("draws the track only when the fill width is 0", () => {
         const root = render([bar({ fillWidth: 0 })]);
         expect(track(root)).not.toBeNull();
         expect(fill(root)).toBeNull();
      });

      it("draws the dark pair exactly as the server sends it", () => {
         const root = render([bar({ color: "#4fa5ff", trackColor: "#3d3b41" })]);
         expect(track(root).style.background).toContain("rgb(61, 59, 65)");
         expect(fill(root).style.background).toContain("rgb(79, 165, 255)");
      });

      it("takes every size from the model, computing none of its own", () => {
         const root = render([bar({ x: 27, top: 3, width: 273, height: 16, fillWidth: 197 })]);
         const t = track(root);
         expect([t.style.left, t.style.top, t.style.width, t.style.height])
            .toEqual(["27px", "3px", "273px", "16px"]);
         expect(t.style.borderRadius).toBe("8px");
         const f = fill(root);
         expect([f.style.width, f.style.height]).toEqual(["197px", "16px"]);
         expect(f.style.borderRadius).toBe("8px");
      });

      it("draws no text: the bar has no label", () => {
         const t = track(render([bar()]));
         expect(t.textContent.trim()).toBe("");
         expect(t.querySelectorAll("*").length).toBe(1);
      });

      it("the bar is hidden from screen readers and the title's sentence is read", () => {
         const root = render([bar()], "Quota attainment 72% 72% of target");
         expect(track(root).getAttribute("aria-hidden")).toBe("true");
         expect(fill(root).getAttribute("aria-hidden")).toBe("true");
         expect(track(root).getAttribute("role")).toBeNull();
         expect(track(root).getAttribute("aria-label")).toBeNull();
         expect(root.querySelector(".rich-title-spoken").textContent)
            .toBe("Quota attainment 72% 72% of target");
      });

      it("text runs beside the bar keep their server positions", () => {
         const root = render([
            { ...run("72%", 0, 0, "#111827"), width: 30 }, bar({ x: 40 }),
            { ...run("Target $3.2M", 150, 0, "#6b7280"), width: 80 }
         ]);
         const texts = Array.from<HTMLElement>(root.querySelectorAll(".rich-title-run"));
         expect(texts.map(t => [t.textContent, t.style.left]))
            .toEqual([["72%", "0px"], ["Target $3.2M", "150px"]]);
         expect(root.querySelectorAll(".rich-title-progress").length).toBe(1);
         expect(track(root).style.left).toBe("40px");
      });
   });
});

describe("VSRichTitle key", () => {
   const swatch = "<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'/>";

   const entry = (label: string, textX: number, swatchX: number, withSwatch = true): any => ({
      label, textX, swatchX, swatchTop: 3, swatchWidth: 10, swatchHeight: 8,
      ...(withSwatch ? { swatch } : {})
   });

   const keyRun = (entries: any[], extra: any = {}): any => ({
      kind: "key", text: "", x: 20, top: 2, width: 150, height: 14, ascent: 11,
      cssFont: "12px Roboto, roboto, arial, helvetica, sans-serif", color: "#374151",
      entries, ...extra
   });

   function render(runs: any[]): HTMLElement {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.model = {
         width: 400, columnWidths: [400], rowHeights: [20], columnGap: 0, rowGap: 0,
         contentHeight: 20, laneHeight: 20, offsetY: 0,
         cells: [cell(0, 0, 0, 0, 400, 20, [line(0, 0, runs)])]
      };
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [TestApp, VSRichTitle], schemas: [NO_ERRORS_SCHEMA] });
   });

   it("keyDrawsAnImagePerEntry", () => {
      const root = render([keyRun([entry("North", 14, 0), entry("South", 80, 66)])]);
      const imgs = root.querySelectorAll("img.rich-title-key-swatch");
      expect(imgs.length).toBe(2);
      imgs.forEach(i => expect((i as HTMLImageElement).src).toMatch(/^data:image\/svg\+xml/));
      const second = imgs[1] as HTMLElement;
      expect(second.style.left).toBe("86px");
      expect(second.style.top).toBe("5px");
      expect(second.style.width).toBe("10px");
      expect(second.style.height).toBe("8px");
   });

   it("keyLabelsSitAtTheServerX", () => {
      const root = render([keyRun([entry("North", 14, 0), entry("South", 80, 66)])]);
      const labels = root.querySelectorAll(".rich-title-key-label");
      expect(labels.length).toBe(2);
      const south = labels[1] as HTMLElement;
      expect(south.textContent).toBe("South");
      expect(south.style.left).toBe("100px");
      expect(south.style.top).toBe("2px");
      expect(south.style.getPropertyValue("--rich-title-font"))
         .toBe("12px Roboto, roboto, arial, helvetica, sans-serif");
      expect(south.style.getPropertyValue("--rich-title-ascent")).toBe("11px");
      expect(south.style.color).toBe("rgb(55, 65, 81)");
   });

   it("moreTextShows", () => {
      const root = render([keyRun([entry("North", 14, 0)], { more: "+3 more", moreX: 90 })]);
      const more = root.querySelector(".rich-title-key-more") as HTMLElement;
      expect(more.textContent).toBe("+3 more");
      expect(more.style.left).toBe("110px");
   });

   it("lineTwoLabelsSitAtTheirTop", () => {
      const root = render([keyRun([
         entry("North", 14, 0), { ...entry("South", 14, 0), top: 16, swatchTop: 19 }])]);
      const labels = root.querySelectorAll(".rich-title-key-label");
      expect((labels[0] as HTMLElement).style.top).toBe("2px");
      expect((labels[1] as HTMLElement).style.top).toBe("18px");
      const imgs = root.querySelectorAll("img.rich-title-key-swatch");
      expect((imgs[1] as HTMLElement).style.top).toBe("21px");
   });

   it("moreSitsOnLineTwo", () => {
      const root = render([keyRun([entry("North", 14, 0)],
         { more: "+3 more", moreX: 40, moreTop: 16 })]);
      const more = root.querySelector(".rich-title-key-more") as HTMLElement;
      expect(more.style.top).toBe("18px");
   });

   it("eachLineEndsAtTheRunsBottom", () => {
      const root = render([keyRun([
         entry("North", 14, 0), { ...entry("South", 14, 0), top: 16, swatchTop: 19 }],
         { height: 32, more: "+3 more", moreX: 40, moreTop: 16 })]);
      const labels = root.querySelectorAll(".rich-title-key-label");
      expect((labels[0] as HTMLElement).style.height).toBe("32px");
      expect((labels[1] as HTMLElement).style.height).toBe("16px");
      const more = root.querySelector(".rich-title-key-more") as HTMLElement;
      expect(more.style.height).toBe("16px");
   });

   it("keyIsAriaHidden", () => {
      const root = render([keyRun([entry("North", 14, 0)], { more: "+3 more", moreX: 90 })]);
      const hidden = root.querySelector("[aria-hidden='true'].rich-title-key");
      expect(hidden).not.toBeNull();
      expect(hidden.querySelector("img")).not.toBeNull();
      expect(hidden.querySelectorAll("span").length).toBe(2);
   });

   it("labelsAreTextNotMarkup", () => {
      const root = render([keyRun([entry("<b>&\"", 14, 0)])]);
      const label = root.querySelector(".rich-title-key-label");
      expect(label.textContent).toBe("<b>&\"");
      expect(label.querySelector("b")).toBeNull();
   });

   it("entryWithoutSwatchDrawsLabelOnly", () => {
      const root = render([keyRun([entry("North", 14, 0, false)])]);
      expect(root.querySelector("img")).toBeNull();
      expect(root.querySelector(".rich-title-key-label").textContent).toBe("North");
   });
});
