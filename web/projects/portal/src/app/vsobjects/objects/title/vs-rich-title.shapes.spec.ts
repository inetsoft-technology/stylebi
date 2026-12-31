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
import { TestBed } from "@angular/core/testing";
import { RichTitleModel, RichTitleRunModel } from "../../model/rich-title-model";
import { VSRichTitle } from "./vs-rich-title.component";

const BASE = {
   text: "", ascent: 0, cssFont: "12px Roboto, roboto, arial, helvetica, sans-serif",
   color: "#0490ff"
};

const icon = (extra: Partial<RichTitleRunModel> = {}): RichTitleRunModel => ({
   ...BASE, kind: "icon", x: 10, top: 4, width: 26, height: 26,
   shapes: [
      { path: "M0 13C0 5.82 5.82 0 13 0Z", color: "#0490ff", opacity: 0.122 },
      { path: "M5 5L21 5L21 21Z", color: "#0490ff" }
   ], ...extra
});

const trend = (extra: Partial<RichTitleRunModel> = {}): RichTitleRunModel => ({
   ...BASE, kind: "trend", x: 60, top: 2, width: 96, height: 32,
   shapes: [
      { path: "M2.5 29.5L93.5 2.5L93.5 32L2.5 32Z", color: "#19766d", opacity: 0.149 },
      { path: "M2.5 30.25L93.5 3.25Z", color: "#19766d" },
      { path: "M91 2.5C91 1.12 92.12 0 93.5 0Z", color: "#19766d" }
   ], ...extra
});

function render(runs: RichTitleRunModel[], spoken: string = null, interactive = false): HTMLElement
{
   const model: RichTitleModel = {
      width: 400, columnWidths: [400], rowHeights: [36], columnGap: 0, rowGap: 0,
      contentHeight: 36, laneHeight: 36, offsetY: 0,
      cells: [{
         row: 0, col: 0, rowSpan: 1, colSpan: 1, x: 0, y: 0, width: 400, height: 36, radius: 0,
         boxX: 0, boxY: 0, boxWidth: 400, boxHeight: 36,
         lines: [{ x: 0, top: 0, width: 400, height: 36, ascent: 30, runs }]
      }]
   };
   const fixture = TestBed.createComponent(VSRichTitle);
   fixture.componentRef.setInput("model", model);
   fixture.componentRef.setInput("spoken", spoken);
   fixture.componentRef.setInput("interactive", interactive);
   fixture.detectChanges();
   return fixture.nativeElement;
}

const drawn = (root: HTMLElement) =>
   Array.from(root.querySelectorAll<SVGSVGElement>("svg.rich-title-shapes"));

describe("VSRichTitle icon and trend", () => {
   it.each([["icon", icon()], ["trend", trend()]])("draws a server's %s as it was sent",
      (_, run) => {
         const [svg, ...more] = drawn(render([run]));
         expect(more).toEqual([]);
         expect(svg.namespaceURI).toBe("http://www.w3.org/2000/svg");
         expect(svg.getAttribute("viewBox")).toBe(`0 0 ${run.width} ${run.height}`);
         expect([svg.style.left, svg.style.top, svg.style.width, svg.style.height])
            .toEqual([run.x, run.top, run.width, run.height].map(px => px + "px"));
         // in the server's order, which is the order of drawing
         expect(Array.from(svg.children).map(p => [
            p.tagName, p.getAttribute("d"), p.getAttribute("fill"), p.getAttribute("fill-opacity")
         ])).toEqual(run.shapes.map(
            s => ["path", s.path, s.color, s.opacity == null ? null : String(s.opacity)]));
      });

   it("leaves strokes and the fill rule to the default", () => {
      drawn(render([icon(), trend()])).forEach(svg => [svg, ...Array.from(svg.children)]
         .forEach(e => ["stroke", "stroke-width", "fill-rule", "transform"]
            .forEach(name => expect(e.hasAttribute(name), name).toBe(false))));
   });

   it("lies over the line at the server's corner", () => {
      const svg = drawn(render([icon()]))[0];
      expect(getComputedStyle(svg).position).toBe("absolute");
      expect(svg.parentElement.classList).toContain("rich-title-line");
   });

   it("draws nothing for a run without shapes", () => {
      const svg = drawn(render([trend({ shapes: undefined })]))[0];
      expect(svg.children.length).toBe(0);
   });

   it("keeps the other runs' places", () => {
      const text = { ...BASE, text: "Sales", x: 40, top: 0, width: 30, height: 14, ascent: 11 };
      const root = render([icon(), text, trend()]);
      const label = root.querySelector<HTMLElement>(".rich-title-run");
      expect(root.querySelectorAll(".rich-title-run").length).toBe(1);
      expect([label.textContent, label.style.left]).toEqual(["Sales", "40px"]);
      expect(drawn(root).map(svg => svg.style.left)).toEqual(["10px", "60px"]);
   });

   it("is silent, without a tab stop, and leaves the sentence read once", () => {
      const root = render([icon(), trend()], "Sales, trend from 1 to 3", true);

      drawn(root).forEach(svg => {
         expect(svg.getAttribute("aria-hidden")).toBe("true");
         ["tabindex", "role", "aria-label", "title"].forEach(
            name => expect(svg.hasAttribute(name), name).toBe(false));
         expect(svg.textContent.trim()).toBe("");
      });
      expect(root.querySelectorAll("button, a, [tabindex]").length).toBe(0);
      expect(root.textContent.trim()).toBe("Sales, trend from 1 to 3");
      expect(root.querySelectorAll(".rich-title-spoken").length).toBe(1);
   });
});
