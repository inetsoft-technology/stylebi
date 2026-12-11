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
import { ElementRef } from "@angular/core";
import { ChartInlineSvgDirective } from "./chart-inline-svg.directive";

/**
 * Hover of a modern Gantt with link arrows: a bar (or a milestone-only task's diamond) lights the
 * arrows into and out of its task, an arrow lights only itself, and a chart without arrows
 * hovers as before.
 */
describe("ChartInlineSvgDirective Gantt link arrows", () => {
   // T01 -> T02, T02 -> T03 and T01 -> T03; T04 is a milestone-only task, T03 -> T04
   const html = `
      <svg>
         <g class="inetsoft-link" data-row="-1000000" data-col="0" data-source="T01" data-target="T02"></g>
         <g class="inetsoft-link" data-row="-1000256" data-col="0" data-source="T02" data-target="T03"></g>
         <g class="inetsoft-link" data-row="-1000257" data-col="0" data-source="T01" data-target="T03"></g>
         <g class="inetsoft-link" data-row="-1000512" data-col="0" data-source="T03" data-target="T04"></g>
         <g class="inetsoft-bar" data-row="0" data-col="2" data-orient="h" data-task="T01"></g>
         <g class="inetsoft-bar" data-row="1" data-col="2" data-orient="h" data-task="T02"></g>
         <g class="inetsoft-bar" data-row="2" data-col="2" data-orient="h" data-task="T03"></g>
         <g class="inetsoft-bar-label" data-row="1" data-col="2"></g>
         <g class="inetsoft-point" data-row="3" data-col="4" data-task="T04"></g>
      </svg>`;

   function make(markup: string): { dir: ChartInlineSvgDirective, host: HTMLElement } {
      const host = document.createElement("div");
      host.innerHTML = markup;
      const dir = new ChartInlineSvgDirective(new ElementRef(host), {} as any);
      (dir as any).afterSvgInjected();
      return { dir, host };
   }

   function active(host: HTMLElement, sel: string): boolean[] {
      return Array.from(host.querySelectorAll(sel))
         .map(e => e.classList.contains("inetsoft-active"));
   }

   afterEach(() => vi.useRealTimers());

   it("hovering a bar activates the arrows whose source or target is its task", () => {
      const { dir, host } = make(html);
      dir.highlightElement(1, 2);

      // T02: into it from T01, out of it to T03; not T01 -> T03 or T03 -> T04
      expect(active(host, ".inetsoft-link")).toEqual([true, true, false, false]);
      // only the hovered bar and its label: the other tasks' bars dim
      expect(active(host, ".inetsoft-bar")).toEqual([false, true, false]);
      expect(active(host, ".inetsoft-bar-label")).toEqual([true]);
      expect(active(host, ".inetsoft-point")).toEqual([false]);
   });

   it("hovering another bar moves the arrows with it, and leaving clears them", () => {
      vi.useFakeTimers();
      const { dir, host } = make(html);
      dir.highlightElement(1, 2);
      dir.highlightElement(0, 2);

      // T01: out to T02 and to T03
      expect(active(host, ".inetsoft-link")).toEqual([true, false, true, false]);
      expect(active(host, ".inetsoft-bar")).toEqual([true, false, false]);

      dir.highlightElement(null, null);
      vi.advanceTimersByTime(1000);

      expect(active(host, ".inetsoft-link")).toEqual([false, false, false, false]);
      expect(active(host, ".inetsoft-bar")).toEqual([false, false, false]);
   });

   it("hovering a milestone-only task's diamond activates its arrows", () => {
      const { dir, host } = make(html);
      dir.highlightElement(3, 4);

      expect(active(host, ".inetsoft-link")).toEqual([false, false, false, true]);
      expect(active(host, ".inetsoft-point")).toEqual([true]);
   });

   it("hovering an arrow activates only that arrow", () => {
      const { dir, host } = make(html);
      dir.highlightElement(-1000256, 0);

      expect(active(host, ".inetsoft-link")).toEqual([false, true, false, false]);
      expect(active(host, ".inetsoft-bar")).toEqual([false, false, false]);
      expect(active(host, ".inetsoft-bar-label")).toEqual([false]);
      expect(active(host, ".inetsoft-point")).toEqual([false]);
      expect(host.querySelector("svg").classList.contains("inetsoft-dim-all")).toBe(false);
   });

   it("an arrow is an anchor for the tooltip tail like a bar", () => {
      const { dir } = make(html);

      expect(dir.getElementAnchor(-1000256, 0)).not.toBeNull();
      expect(dir.getElementAnchor(1, 2)).not.toBeNull();
   });

   it("a bar without a task or without arrows hovers as before", () => {
      // no arrows at all: a plain bar chart
      const plain = make(`
         <svg>
            <g class="inetsoft-bar" data-row="0" data-col="1"></g>
            <g class="inetsoft-bar" data-row="1" data-col="1"></g>
            <g class="inetsoft-bar-label" data-row="0" data-col="1"></g>
         </svg>`);
      plain.dir.highlightElement(0, 1);

      expect(active(plain.host, ".inetsoft-bar")).toEqual([true, false]);
      expect(active(plain.host, ".inetsoft-bar-label")).toEqual([true]);

      // a Gantt with task ids but no arrows (none bound, or none drawn)
      const gantt = make(`
         <svg>
            <g class="inetsoft-bar" data-row="0" data-col="2" data-task="T01"></g>
            <g class="inetsoft-bar" data-row="1" data-col="2" data-task="T02"></g>
         </svg>`);
      gantt.dir.highlightElement(1, 2);

      expect(active(gantt.host, ".inetsoft-bar")).toEqual([false, true]);
      expect(Array.from(gantt.host.querySelectorAll(".inetsoft-active")).length).toBe(1);
   });

   it("an arrow on another tile of a split chart dims it like a bar", () => {
      const { dir, host } = make(html);
      // the hovered arrow lives in another tile: its key is not in this one
      dir.highlightElement(-1009999, 0);

      expect(host.querySelector("svg").classList.contains("inetsoft-dim-all")).toBe(true);
      expect(active(host, ".inetsoft-link")).toEqual([false, false, false, false]);
   });
});
