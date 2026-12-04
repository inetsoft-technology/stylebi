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
import { LineCoords, snapGridLines } from "./grid-line-snap";

// a plot tile as Batik writes it: Y flipped, 32.5,280.5 from the viewport origin in CSS px
const FLIPPED = { a: 1, b: 0, c: 0, d: -1, e: 32.5, f: 280.5 };

function plot(lines: string, outside = ""): HTMLElement {
   const host = document.createElement("div");
   host.innerHTML = `<svg xmlns="http://www.w3.org/2000/svg">` +
      `<g class="inetsoft-grid"><g stroke="rgb(214,210,200)">${lines}</g></g>${outside}</svg>`;
   return host;
}

function withCtm(line: Element, ctm: object | null): Element {
   (line as any).getScreenCTM = () => ctm;
   return line;
}

function attr(line: Element, name: string): number {
   return parseFloat(line.getAttribute(name));
}

describe("snapGridLines", () => {
   let origin: WeakMap<Element, LineCoords>;

   beforeEach(() => {
      origin = new WeakMap();
   });

   it("leaves a line already on device pixels at ratio 1", () => {
      const host = plot(`<line x1="26" y1="61" x2="375" y2="61"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      // centre 219.5 spans 219-220
      expect(snapGridLines(host, 1, origin)).toBe(1);
      expect(attr(line, "y1")).toBe(61);
      expect(attr(line, "y2")).toBe(61);
      expect(attr(line, "x1")).toBe(26);
      expect(attr(line, "x2")).toBe(375);
   });

   it("moves a flipped horizontal line onto device rows at ratio 1.25", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      snapGridLines(host, 1.25, origin);

      // centre 226.875 spans 226.25-227.5; to 226.625 (226-227.25), 0.25 device px up, which is
      // y + 0.2 in the flipped user space
      expect(attr(line, "y1")).toBeCloseTo(99.2, 9);
      expect(attr(line, "y2")).toBeCloseTo(99.2, 9);
      expect(attr(line, "x1")).toBe(26);
      expect(attr(line, "x2")).toBe(375);
   });

   it("moves a flipped horizontal line onto device rows at ratio 1.5", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      snapGridLines(host, 1.5, origin);

      // centre 272.25 spans 271.5-273; to 272.75 (272-273.5)
      expect(attr(line, "y1")).toBeCloseTo(98 + 2 / 3, 9);
      expect(attr(line, "y2")).toBeCloseTo(98 + 2 / 3, 9);
   });

   it("leaves a line on a CSS pixel centre at ratio 2", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      snapGridLines(host, 2, origin);

      // centre 363 spans 362-364
      expect(attr(line, "y1")).toBe(99);
      expect(attr(line, "y2")).toBe(99);
   });

   it("moves a vertical line onto device columns", () => {
      const host = plot(`<line x1="137" y1="21" x2="137" y2="177"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      snapGridLines(host, 1.25, origin);

      // centre 211.875 spans 211.25-212.5; to 211.625 (211-212.25)
      expect(attr(line, "x1")).toBeCloseTo(136.8, 9);
      expect(attr(line, "x2")).toBeCloseTo(136.8, 9);
      expect(attr(line, "y1")).toBe(21);
      expect(attr(line, "y2")).toBe(177);
   });

   it("puts both edges of a 2px stroke on device rows", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);
      const style = vi.spyOn(globalThis, "getComputedStyle")
         .mockReturnValue({ strokeWidth: "2px" } as CSSStyleDeclaration);

      try {
         snapGridLines(host, 1.25, origin);
      }
      finally {
         style.mockRestore();
      }

      // 2.5 device px wide, centre 226.875 spans 225.625-228.125; to 227.25 (226-228.5)
      expect(attr(line, "y1")).toBeCloseTo(98.7, 9);
      expect(attr(line, "y2")).toBeCloseTo(98.7, 9);
   });

   it("scales the stroke and the move with the screen transform", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), { ...FLIPPED, a: 0.5, d: -0.5 });

      snapGridLines(host, 1.25, origin);

      // centre (280.5 - 49.5) * 1.25 = 288.75, 0.625 device px wide, spans 288.4375-289.0625;
      // to 288.3125 (288-288.625), 0.4375 device px up = y + 0.7 at half scale
      expect(attr(line, "y1")).toBeCloseTo(99.7, 9);
   });

   it("leaves a line under a rotated or skewed transform", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/><line x1="137" y1="21" x2="137" y2="177"/>`);
      const [rotated, skewed] = Array.from(host.querySelectorAll("line"));
      withCtm(rotated, { a: 0, b: 1, c: -1, d: 0, e: 32.5, f: 280.5 });
      withCtm(skewed, { ...FLIPPED, c: 0.25 });

      expect(snapGridLines(host, 1.25, origin)).toBe(0);
      expect(rotated.getAttribute("y1")).toBe("99");
      expect(skewed.getAttribute("x1")).toBe("137");
   });

   it("leaves a line with no screen transform", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/><line x1="26" y1="60" x2="375" y2="60"/>`);
      const [none, missing] = Array.from(host.querySelectorAll("line"));
      withCtm(none, null);
      (missing as any).getScreenCTM = undefined;

      expect(snapGridLines(host, 1.25, origin)).toBe(0);
      expect(none.getAttribute("y1")).toBe("99");
      expect(missing.getAttribute("y1")).toBe("60");
   });

   it("leaves a diagonal line", () => {
      const host = plot(`<line x1="26" y1="21" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      expect(snapGridLines(host, 1.25, origin)).toBe(0);
      expect(line.getAttribute("y1")).toBe("21");
      expect(line.getAttribute("y2")).toBe("99");
   });

   it("snaps again from the server position after the ratio changes", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`);
      const line = withCtm(host.querySelector("line"), FLIPPED);

      snapGridLines(host, 1.25, origin);
      expect(attr(line, "y1")).toBeCloseTo(99.2, 9);

      // from 99.2 it would go to 99.333
      snapGridLines(host, 1.5, origin);
      expect(attr(line, "y1")).toBeCloseTo(98 + 2 / 3, 9);
      expect(attr(line, "y2")).toBeCloseTo(98 + 2 / 3, 9);

      snapGridLines(host, 1.25, origin);
      expect(attr(line, "y1")).toBeCloseTo(99.2, 9);

      snapGridLines(host, 1, origin);
      expect(attr(line, "y1")).toBe(99);
   });

   it("leaves lines outside the grid groups", () => {
      const host = plot(`<line x1="26" y1="99" x2="375" y2="99"/>`,
                        `<g class="inetsoft-line"><line x1="26" y1="99" x2="375" y2="99"/></g>` +
                        `<line x1="137" y1="21" x2="137" y2="177"/>`);
      const lines = Array.from(host.querySelectorAll("line"));
      lines.forEach(l => withCtm(l, FLIPPED));

      expect(snapGridLines(host, 1.25, origin)).toBe(1);
      expect(attr(lines[0], "y1")).toBeCloseTo(99.2, 9);
      expect(lines[1].getAttribute("y1")).toBe("99");
      expect(lines[2].getAttribute("x1")).toBe("137");
   });
});
