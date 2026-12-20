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
import { ElementRef } from "@angular/core";
import { HttpHeaders, HttpResponse } from "@angular/common/http";
import { of, Subject } from "rxjs";
import { ChartInlineSvgDirective } from "./chart-inline-svg.directive";

function makeDirective(html: string): { dir: ChartInlineSvgDirective, host: HTMLElement } {
   const host = document.createElement("div");
   host.innerHTML = html;
   const dir = new ChartInlineSvgDirective(new ElementRef(host), {} as any);
   return { dir, host };
}

function opacities(host: HTMLElement, selector: string): string[] {
   return Array.from(host.querySelectorAll<HTMLElement>(selector)).map(e => e.style.opacity);
}

describe("ChartInlineSvgDirective isRaisedAboveCanvas", () => {
   // line, area and radar tiles are raised above the overlay canvas, a bar or pie tile is not
   function afterLoad(html: string): ChartInlineSvgDirective {
      const { dir } = makeDirective(html);
      (dir as any).afterSvgInjected();
      return dir;
   }

   it("is false for a tile that was never loaded", () => {
      expect(makeDirective("").dir.isRaisedAboveCanvas()).toBe(false);
   });

   it("is false for a bar tile", () => {
      expect(afterLoad(`<svg><g class="inetsoft-bar" data-row="0" data-col="0"><rect></rect></g></svg>`)
         .isRaisedAboveCanvas()).toBe(false);
   });

   it("is false for a pie tile", () => {
      expect(afterLoad(`<svg><g class="inetsoft-pie" data-row="0" data-col="0"><path></path></g></svg>`)
         .isRaisedAboveCanvas()).toBe(false);
   });

   it("is true for a radar tile", () => {
      expect(afterLoad(`<svg><g class="inetsoft-radar" data-row="0"><path></path></g></svg>`)
         .isRaisedAboveCanvas()).toBe(true);
   });

   it("is true for an area tile", () => {
      expect(afterLoad(`<svg><g class="inetsoft-area" data-color="1,2,3"><path></path></g></svg>`)
         .isRaisedAboveCanvas()).toBe(true);
   });

   it("is true for a line tile", () => {
      expect(afterLoad(`<svg><g class="inetsoft-line" data-color="1,2,3"><path></path></g></svg>`)
         .isRaisedAboveCanvas()).toBe(true);
   });
});

describe("ChartInlineSvgDirective cross-tile dim", () => {
   describe("setExternalSeriesDim (area/line, keyed on data-color)", () => {
      const html = `
         <div class="inetsoft-area" data-color="1,2,3"></div>
         <div class="inetsoft-line" data-color="1,2,3"></div>
         <div class="inetsoft-area" data-color="9,9,9"></div>
         <div class="inetsoft-point" data-color="9,9,9"></div>`;
      const sel = ".inetsoft-area,.inetsoft-line,.inetsoft-point";

      it("dims only the elements whose data-color differs from the active value", () => {
         const { dir, host } = makeDirective(html);
         dir.setExternalSeriesDim("1,2,3");
         // matching series stays at full opacity; the other series is dimmed.
         expect(opacities(host, sel)).toEqual(["", "", "0.2", "0.2"]);
      });

      it("clears all opacity when passed null", () => {
         const { dir, host } = makeDirective(html);
         dir.setExternalSeriesDim("1,2,3");
         dir.setExternalSeriesDim(null);
         expect(opacities(host, sel)).toEqual(["", "", "", ""]);
      });

      it("re-targets the active series when the value changes", () => {
         const { dir, host } = makeDirective(html);
         dir.setExternalSeriesDim("1,2,3");
         dir.setExternalSeriesDim("9,9,9");
         expect(opacities(host, sel)).toEqual(["0.2", "0.2", "", ""]);
      });
   });

   describe("setExternalSeriesDim (radar, keyed on data-row)", () => {
      it("dims by data-row when configured for radar", () => {
         const { dir, host } = makeDirective(`
            <div class="inetsoft-radar" data-row="0"></div>
            <div class="inetsoft-radar" data-row="1"></div>
            <div class="inetsoft-point" data-row="1"></div>`);
         (dir as any).dimKeyAttr = "data-row";
         (dir as any).dimTargetSelector = ".inetsoft-radar,.inetsoft-point";
         dir.setExternalSeriesDim("1");
         expect(opacities(host, ".inetsoft-radar,.inetsoft-point")).toEqual(["0.2", "", ""]);
      });
   });

   describe("emitSeriesDim dedup", () => {
      it("emits only when the value actually changes", () => {
         const { dir } = makeDirective("");
         const emitted: (string | null)[] = [];
         dir.seriesDimChange.subscribe(v => emitted.push(v));
         (dir as any).emitSeriesDim("a");
         (dir as any).emitSeriesDim("a");
         (dir as any).emitSeriesDim(null);
         (dir as any).emitSeriesDim(null);
         (dir as any).emitSeriesDim("a");
         // A leave (null) between two hovers of the same series re-emits, so a re-enter is
         // never swallowed by the dedup — the parent's debounce relies on this.
         expect(emitted).toEqual(["a", null, "a"]);
      });
   });

   describe("cross-tile dim-all lifecycle", () => {
      it("clears inetsoft-dim-all on a sibling tile when the hover ends", () => {
         vi.useFakeTimers();
         try {
            const { dir, host } = makeDirective(
               `<div class="inetsoft-bar" data-row="1" data-col="0"></div>`);
            // A loaded sibling tile: holds bar elements but not the element being hovered.
            (dir as any).svgRootEl = host;
            (dir as any).elementGroupMap = new Map([["1-0", host.querySelector(".inetsoft-bar")]]);

            // Hover a data point that lives in another tile (key absent from this tile's map).
            dir.highlightElement(0, 0);
            expect(host.classList.contains("inetsoft-dim-all")).toBe(true);

            // Mouse leaves the chart: the parent calls highlightElement(null, null) on every tile.
            dir.highlightElement(null, null);
            vi.advanceTimersByTime(200);
            expect(host.classList.contains("inetsoft-dim-all")).toBe(false);
         }
         finally {
            vi.useRealTimers();
         }
      });
   });

   describe("setExternalRelationHighlight", () => {
      const html = `
         <div class="inetsoft-relation" data-id="A" data-row="0" data-col="0"></div>
         <div class="inetsoft-relation" data-id="B" data-row="1" data-col="0"></div>
         <div class="inetsoft-relation" data-id="C" data-row="2" data-col="0"></div>
         <div class="inetsoft-relation-edge" data-source="A" data-target="B"></div>
         <div class="inetsoft-relation-edge" data-source="B" data-target="C"></div>
         <div class="inetsoft-relation-label" data-row="1" data-col="0"></div>
         <div class="inetsoft-relation-label" data-row="2" data-col="0"></div>`;

      function activeFlags(host: HTMLElement, sel: string): boolean[] {
         return Array.from(host.querySelectorAll(sel)).map(e => e.classList.contains("inetsoft-active"));
      }

      // Node keys are panel-qualified (see ChartInlineSvgDirective.relationKey); an unfaceted
      // chart stamps no data-panel, so the panel half is empty.
      function key(id: string, panel = ""): string {
         return JSON.stringify([panel, id]);
      }

      it("activates the hovered node, its neighbours, incident edges and their labels", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).svgRootEl = host;
         dir.setExternalRelationHighlight(new Set([key("B"), key("A"), key("C")]), key("B"));
         expect(activeFlags(host, ".inetsoft-relation")).toEqual([true, true, true]);
         expect(activeFlags(host, ".inetsoft-relation-edge")).toEqual([true, true]);
         expect(activeFlags(host, ".inetsoft-relation-label")).toEqual([true, true]);
         expect(host.classList.contains("inetsoft-dim-all")).toBe(false);
      });

      it("dim-alls a tile that holds no active element", () => {
         const { dir, host } = makeDirective(`
            <div class="inetsoft-relation" data-id="X" data-row="0" data-col="0"></div>
            <div class="inetsoft-relation" data-id="Y" data-row="1" data-col="0"></div>`);
         (dir as any).svgRootEl = host;
         dir.setExternalRelationHighlight(new Set([key("A"), key("B")]), key("A"));
         expect(activeFlags(host, ".inetsoft-relation")).toEqual([false, false]);
         expect(host.classList.contains("inetsoft-dim-all")).toBe(true);
      });

      it("does not dim-all a tile holding only an edge incident to the hovered node", () => {
         // The neighbour node lives in another tile; here only node Q (unrelated) and the
         // passing-through A->Z edge exist. The active edge must keep the tile un-dim-alled so
         // the server :has() rule dims Q while the edge stays lit.
         const { dir, host } = makeDirective(`
            <div class="inetsoft-relation" data-id="Q" data-row="0" data-col="0"></div>
            <div class="inetsoft-relation-edge" data-source="A" data-target="Z"></div>`);
         (dir as any).svgRootEl = host;
         dir.setExternalRelationHighlight(new Set([key("A"), key("Z")]), key("A"));
         expect(host.querySelector(".inetsoft-relation")!.classList.contains("inetsoft-active")).toBe(false);
         expect(host.querySelector(".inetsoft-relation-edge")!.classList.contains("inetsoft-active")).toBe(true);
         expect(host.classList.contains("inetsoft-dim-all")).toBe(false);
      });

      it("clears all active classes and dim-all on null", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).svgRootEl = host;
         dir.setExternalRelationHighlight(new Set([key("A"), key("B"), key("C")]), key("B"));
         host.classList.add("inetsoft-dim-all");
         dir.setExternalRelationHighlight(null, null);
         expect(activeFlags(host, ".inetsoft-relation,.inetsoft-relation-edge,.inetsoft-relation-label")
            .some(Boolean)).toBe(false);
         expect(host.classList.contains("inetsoft-dim-all")).toBe(false);
      });
   });

   describe("activateRelationNeighbors (facet panels)", () => {
      // Redmine #75878: a relation chart builds one mxGraph per facet panel, so both panels stamp
      // the same node ids ("R_id"/"N_id"). Hovering a node in the East panel must not light up the
      // West panel's edge, which carries an identical data-source/data-target pair.
      const html = `
         <svg>
            <g class="inetsoft-relation" data-id="R_id" data-panel="{Region=East}/{}" data-row="0" data-col="0"></g>
            <g class="inetsoft-relation" data-id="N_id" data-panel="{Region=East}/{}" data-row="1" data-col="0"></g>
            <g class="inetsoft-relation-edge" data-panel="{Region=East}/{}" data-source="R_id" data-target="N_id"></g>
            <g class="inetsoft-relation" data-id="R_id" data-panel="{Region=West}/{}" data-row="2" data-col="0"></g>
            <g class="inetsoft-relation" data-id="N_id" data-panel="{Region=West}/{}" data-row="3" data-col="0"></g>
            <g class="inetsoft-relation-edge" data-panel="{Region=West}/{}" data-source="R_id" data-target="N_id"></g>
         </svg>`;

      function activeFlags(host: HTMLElement, sel: string): boolean[] {
         return Array.from(host.querySelectorAll(sel)).map(e => e.classList.contains("inetsoft-active"));
      }

      it("activates only the hovered panel's edge and neighbour", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         (dir as any).activateKeys(["0-0"]);
         expect(activeFlags(host, ".inetsoft-relation")).toEqual([true, true, false, false]);
         expect(activeFlags(host, ".inetsoft-relation-edge")).toEqual([true, false]);
      });

      it("still matches by id alone when no panel is stamped (unfaceted chart)", () => {
         const { dir, host } = makeDirective(`
            <svg>
               <g class="inetsoft-relation" data-id="R_id" data-row="0" data-col="0"></g>
               <g class="inetsoft-relation" data-id="N_id" data-row="1" data-col="0"></g>
               <g class="inetsoft-relation-edge" data-source="R_id" data-target="N_id"></g>
            </svg>`);
         (dir as any).afterSvgInjected();
         (dir as any).activateKeys(["0-0"]);
         expect(activeFlags(host, ".inetsoft-relation")).toEqual([true, true]);
         expect(activeFlags(host, ".inetsoft-relation-edge")).toEqual([true]);
      });
   });

   describe("activateTreemapDescendants (hierarchical hover)", () => {
      // 3-level tree (leaf=0, root=highest): a top container P (level 2) with two mid containers
      // C (level 1) and C2 (level 1), each holding one leaf (level 0). P, C and its leaf were all
      // created from the same source row so they share data-subrow="0" (the "first-descended"
      // chain); C2 and its leaf share data-subrow="1". Keys are unique by data-row/data-col.
      const html = `
         <svg>
            <g class="inetsoft-treemap" data-row="0" data-col="0" data-level="2" data-subrow="0" data-childrows="0,1"></g>
            <g class="inetsoft-treemap" data-row="0" data-col="1" data-level="1" data-subrow="0" data-childrows="0"></g>
            <g class="inetsoft-treemap" data-row="0" data-col="2" data-level="0" data-subrow="0"></g>
            <g class="inetsoft-treemap" data-row="1" data-col="1" data-level="1" data-subrow="1" data-childrows="1"></g>
            <g class="inetsoft-treemap" data-row="1" data-col="2" data-level="0" data-subrow="1"></g>
            <g class="inetsoft-treemap-label" data-row="0" data-col="2"></g>
         </svg>`;

      function isActive(host: HTMLElement, sel: string): boolean {
         return host.querySelector(sel)!.classList.contains("inetsoft-active");
      }

      it("keeps the hovered mid container's subtree undimmed without activating its ancestor", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         // Hover the mid container C (row 0, col 1).
         dir.highlightElement(0, 1);
         // C itself and its leaf (+ the leaf's label) stay undimmed.
         expect(isActive(host, "[data-col='1'][data-row='0'].inetsoft-treemap")).toBe(true);
         expect(isActive(host, "[data-col='2'][data-row='0'].inetsoft-treemap")).toBe(true);
         expect(isActive(host, ".inetsoft-treemap-label")).toBe(true);
         // The ancestor P shares C's data-subrow but must NOT be activated (it is not nested inside
         // C) — the data-level guard excludes it. Unrelated sibling subtree stays dimmable too.
         expect(isActive(host, "[data-col='0'][data-row='0'].inetsoft-treemap")).toBe(false);
         expect(isActive(host, "[data-col='1'][data-row='1'].inetsoft-treemap")).toBe(false);
         expect(isActive(host, "[data-col='2'][data-row='1'].inetsoft-treemap")).toBe(false);
      });

      it("activates the entire subtree when hovering the top container", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         // Hover the top container P (row 0, col 0).
         dir.highlightElement(0, 0);
         expect(isActive(host, "[data-col='1'][data-row='0'].inetsoft-treemap")).toBe(true);
         expect(isActive(host, "[data-col='2'][data-row='0'].inetsoft-treemap")).toBe(true);
         expect(isActive(host, "[data-col='1'][data-row='1'].inetsoft-treemap")).toBe(true);
         expect(isActive(host, "[data-col='2'][data-row='1'].inetsoft-treemap")).toBe(true);
      });

      it("activates only the leaf when hovering a leaf node", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         // Hover the leaf under C (row 0, col 2) — no data-childrows, so nothing else lights up.
         dir.highlightElement(0, 2);
         expect(isActive(host, "[data-col='2'][data-row='0'].inetsoft-treemap")).toBe(true);
         expect(isActive(host, "[data-col='1'][data-row='0'].inetsoft-treemap")).toBe(false);
         expect(isActive(host, "[data-col='0'][data-row='0'].inetsoft-treemap")).toBe(false);
      });
   });

   describe("activateBoxGroup (box plot box + its outlier markers)", () => {
      // Two box groups, each a .inetsoft-box glyph plus outlier .inetsoft-point markers drawn over
      // it. Box and outliers are separate BoxDataSet rows (distinct data-row) tied together only by
      // the server-stamped data-group key.
      const html = `
         <svg>
            <g class="inetsoft-box" data-row="0" data-col="0" data-group="AK"></g>
            <g class="inetsoft-point" data-row="1" data-col="0" data-group="AK"></g>
            <g class="inetsoft-point" data-row="2" data-col="0" data-group="AK"></g>
            <g class="inetsoft-box" data-row="3" data-col="0" data-group="NY"></g>
            <g class="inetsoft-point" data-row="4" data-col="0" data-group="NY"></g>
         </svg>`;

      function isActive(host: HTMLElement, sel: string): boolean {
         return host.querySelector(sel)!.classList.contains("inetsoft-active");
      }

      it("activates the hovered box's own outlier points so they are not dimmed", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         dir.highlightElement(0, 0);
         expect(isActive(host, "[data-row='0']")).toBe(true);
         expect(isActive(host, "[data-row='1']")).toBe(true);
         expect(isActive(host, "[data-row='2']")).toBe(true);
         // The other group stays dimmable.
         expect(isActive(host, "[data-row='3']")).toBe(false);
         expect(isActive(host, "[data-row='4']")).toBe(false);
      });

      it("activates the owning box when an outlier point is hovered", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         dir.highlightElement(4, 0);
         expect(isActive(host, "[data-row='4']")).toBe(true);
         expect(isActive(host, "[data-row='3']")).toBe(true);
         expect(isActive(host, "[data-row='0']")).toBe(false);
      });

      it("clears the group's active classes when the hover ends", () => {
         vi.useFakeTimers();

         try {
            const { dir, host } = makeDirective(html);
            (dir as any).afterSvgInjected();
            dir.highlightElement(0, 0);
            dir.highlightElements([]);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(host.querySelectorAll(".inetsoft-active").length).toBe(0);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("is a no-op for annotation groups carrying no data-group", () => {
         const { dir, host } = makeDirective(`
            <svg>
               <g class="inetsoft-point" data-row="0" data-col="0"></g>
               <g class="inetsoft-point" data-row="1" data-col="0"></g>
            </svg>`);
         (dir as any).afterSvgInjected();
         dir.highlightElement(0, 0);
         expect(isActive(host, "[data-row='0']")).toBe(true);
         expect(isActive(host, "[data-row='1']")).toBe(false);
      });
   });

   describe("milestone point label activation (gantt)", () => {
      // <svg> sets svgRootEl; two milestone markers + labels keyed by data-row/col.
      const html = `
         <svg>
            <g class="inetsoft-point" data-row="0" data-col="0"></g>
            <g class="inetsoft-point-label" data-row="0" data-col="0"></g>
            <g class="inetsoft-point" data-row="1" data-col="0"></g>
            <g class="inetsoft-point-label" data-row="1" data-col="0"></g>
         </svg>`;

      function activeFlags(host: HTMLElement, sel: string): boolean[] {
         return Array.from(host.querySelectorAll(sel)).map(e => e.classList.contains("inetsoft-active"));
      }

      it("activates the hovered point's own label so it is not dimmed", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();

         dir.highlightElement(0, 0);
         // The hovered marker and its label are active; the other row stays inactive (dimmable).
         expect(activeFlags(host, ".inetsoft-point")).toEqual([true, false]);
         expect(activeFlags(host, ".inetsoft-point-label")).toEqual([true, false]);
      });

      it("clears the label active class when the hover ends", () => {
         vi.useFakeTimers();
         try {
            const { dir, host } = makeDirective(html);
            (dir as any).afterSvgInjected();
            dir.highlightElement(0, 0);
            dir.highlightElement(null, null);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(activeFlags(host, ".inetsoft-point,.inetsoft-point-label").some(Boolean)).toBe(false);
         }
         finally {
            vi.useRealTimers();
         }
      });
   });

   describe("highlightElements (stacked bar column)", () => {
      const html = `
         <svg>
            <g class="inetsoft-bar" data-row="0" data-col="0"></g>
            <g class="inetsoft-bar" data-row="1" data-col="0"></g>
            <g class="inetsoft-bar" data-row="2" data-col="0"></g>
            <g class="inetsoft-bar-label" data-row="0" data-col="0"></g>
            <g class="inetsoft-bar-label" data-row="1" data-col="0"></g>
         </svg>`;

      function activeFlags(host: HTMLElement, sel: string): boolean[] {
         return Array.from(host.querySelectorAll(sel)).map(e => e.classList.contains("inetsoft-active"));
      }

      it("activates every segment of the column and its labels", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         dir.highlightElements([{ row: 0, col: 0 }, { row: 1, col: 0 }]);
         // Both hovered segments are active; the third segment stays dimmable.
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([true, true, false]);
         expect(activeFlags(host, ".inetsoft-bar-label")).toEqual([true, true]);
      });

      it("clears the whole active set when the hover ends", () => {
         vi.useFakeTimers();
         try {
            const { dir, host } = makeDirective(html);
            (dir as any).afterSvgInjected();
            dir.highlightElements([{ row: 0, col: 0 }, { row: 1, col: 0 }]);
            dir.highlightElements([]);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(activeFlags(host, ".inetsoft-bar,.inetsoft-bar-label").some(Boolean)).toBe(false);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("re-targets the active set without leaving stale active segments", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         dir.highlightElements([{ row: 0, col: 0 }, { row: 1, col: 0 }]);
         dir.highlightElements([{ row: 2, col: 0 }]);
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([false, false, true]);
      });

      it("treats a reordered key set as unchanged (no deactivate/reactivate)", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         dir.highlightElements([{ row: 0, col: 0 }, { row: 1, col: 0 }]);
         const deactivateSpy = vi.spyOn(dir as any, "deactivateCurrent");
         // Same set, different order — sameActiveKeys is order-independent so nothing re-runs.
         dir.highlightElements([{ row: 1, col: 0 }, { row: 0, col: 0 }]);
         expect(deactivateSpy).not.toHaveBeenCalled();
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([true, true, false]);
      });

      it("honors only the primary on a series-color-dimmed (area/line) tile", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         (dir as any).usesSeriesColorDim = true;
         dir.highlightElements([{ row: 0, col: 0 }, { row: 1, col: 0 }]);
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([true, false, false]);
      });
   });

   describe("multi-style chart (bars + line in one SVG)", () => {
      // A multi-style chart binds a chart type per measure, so one SVG holds bar VOs and a line
      // series. Both hover mechanisms must stay live: bars highlight by inetsoft-active (server
      // :has() dim), the line resolves from the cursor and dims by inline opacity.
      const html = `
         <svg>
            <g class="inetsoft-bar" data-row="0" data-col="0"></g>
            <g class="inetsoft-bar" data-row="1" data-col="0"></g>
            <g class="inetsoft-bar-label" data-row="0" data-col="0"></g>
            <g class="inetsoft-line" data-series="1" data-color="1,2,3"><path></path></g>
         </svg>`;

      function activeFlags(host: HTMLElement, sel: string): boolean[] {
         return Array.from(host.querySelectorAll(sel)).map(e => e.classList.contains("inetsoft-active"));
      }

      function makeMixedTile(): { dir: ChartInlineSvgDirective, host: HTMLElement } {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         return { dir, host };
      }

      it("keeps the bar entries in elementGroupMap so a bar still highlights", () => {
         const { dir, host } = makeMixedTile();
         expect((dir as any).mixedHover).toBe(true);
         dir.highlightElement(0, 0);
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([true, false]);
         expect(activeFlags(host, ".inetsoft-bar-label")).toEqual([true]);
      });

      it("dims the line series while a bar is highlighted, and releases it after", () => {
         vi.useFakeTimers();
         try {
            const { dir, host } = makeMixedTile();
            dir.highlightElement(0, 0);
            expect(opacities(host, ".inetsoft-line")).toEqual(["0.2"]);
            dir.highlightElement(null, null);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(opacities(host, ".inetsoft-line")).toEqual([""]);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("activates every segment of a stacked column even though a line series is present", () => {
         const { dir, host } = makeMixedTile();
         // usesSeriesColorDim is true here (the line hover set it), but the keys are bars, so the
         // trim that protects a pure line tile's shared markers must not apply.
         expect((dir as any).usesSeriesColorDim).toBe(true);
         dir.highlightElements([{ row: 0, col: 0 }, { row: 1, col: 0 }]);
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([true, true]);
      });

      it("dims the bars when the cursor resolves the line series", () => {
         const { dir, host } = makeMixedTile();
         // jsdom has no path geometry, so stub the per-series y at the cursor x.
         (dir as any).getScreenYAtX = () => 100;
         (dir as any).onAreaMouseMove({ clientX: 10, clientY: 100 } as MouseEvent);
         expect((dir as any).activeSeriesIdx).toBe(0);
         expect(opacities(host, ".inetsoft-bar")).toEqual(["0.2", "0.2"]);
         expect(opacities(host, ".inetsoft-bar-label")).toEqual(["0.2"]);
         // Cursor moves out of range of every series — bars come back.
         (dir as any).getScreenYAtX = () => NaN;
         (dir as any).onAreaMouseMove({ clientX: 10, clientY: 100 } as MouseEvent);
         expect(opacities(host, ".inetsoft-bar")).toEqual(["", ""]);
      });

      it("lets the hovered bar keep the highlight instead of a line passing nearby", () => {
         const { dir, host } = makeMixedTile();
         (dir as any).getScreenYAtX = () => 100;
         dir.highlightElement(0, 0);
         (dir as any).onAreaMouseMove({ clientX: 10, clientY: 100 } as MouseEvent);
         // The proximity hover is suppressed: the bar stays active and the line stays dimmed.
         expect((dir as any).activeSeriesIdx).toBe(-1);
         expect(activeFlags(host, ".inetsoft-bar")).toEqual([true, false]);
         expect(opacities(host, ".inetsoft-line")).toEqual(["0.2"]);
      });

      it("dims the bars when snap resolves the line series, and releases on a bar snap", () => {
         vi.useFakeTimers();
         try {
            // Snap needs a point marker to resolve the snapped row/col to a series color.
            const { dir, host } = makeDirective(`
               <svg>
                  <g class="inetsoft-bar" data-row="0" data-col="0"></g>
                  <g class="inetsoft-line" data-series="1" data-color="1,2,3"><path></path></g>
                  <g class="inetsoft-point" data-row="0" data-col="1" data-color="1,2,3"></g>
               </svg>`);
            (dir as any).afterSvgInjected();
            expect((dir as any).mixedHover).toBe(true);

            // Under snap, onAreaMouseMove stands down and the guideline drives the series dim.
            dir.snapTooltip = true;
            dir.highlightSnapSeries([{ row: 0, col: 1 }]);
            expect(opacities(host, ".inetsoft-bar")).toEqual(["0.2"]);

            // Snapping onto a bar column routes to highlightElements, which must lift the bar dim.
            dir.highlightElements([{ row: 0, col: 0 }]);
            expect(opacities(host, ".inetsoft-bar")).toEqual([""]);
            expect(activeFlags(host, ".inetsoft-bar")).toEqual([true]);

            // Guideline moves back onto the same series: the bars must dim again even though the
            // resolved color is unchanged.
            dir.highlightElements([]);
            dir.highlightSnapSeries([{ row: 0, col: 1 }]);
            expect(opacities(host, ".inetsoft-bar")).toEqual(["0.2"]);

            // Leaving the plot clears both mechanisms.
            dir.highlightElements([]);
            dir.highlightSnapSeries([]);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(opacities(host, ".inetsoft-bar,.inetsoft-line")).toEqual(["", ""]);
            expect(activeFlags(host, ".inetsoft-bar")).toEqual([false]);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("leaves a pure line chart's canvas-driven highlight a no-op", () => {
         const { dir, host } = makeDirective(`
            <svg>
               <g class="inetsoft-line" data-series="1" data-color="1,2,3"><path></path></g>
               <g class="inetsoft-point" data-row="0" data-col="1" data-color="1,2,3"></g>
            </svg>`);
         (dir as any).afterSvgInjected();
         expect((dir as any).mixedHover).toBe(false);
         expect((dir as any).elementGroupMap.size).toBe(0);
         dir.highlightElement(0, 1);
         expect(activeFlags(host, ".inetsoft-point")).toEqual([false]);
      });
   });

   describe("multi-style chart (bars + area + point measure in one SVG)", () => {
      // Redmine #75871: three measures, three styles. The area measure takes the area branch of
      // afterSvgInjected, so the mixed-hover setup has to run there too; and its own markers are
      // not series-owned (an AreaElement emits no PointElement), so the point measure's markers
      // must fade with the bars rather than be skipped the way a line series' markers are.
      const html = `
         <svg>
            <g class="inetsoft-bar" data-row="0" data-col="0"></g>
            <g class="inetsoft-bar-label" data-row="0" data-col="0"></g>
            <g class="inetsoft-area" data-color="1,2,3"></g>
            <g class="inetsoft-line" data-color="1,2,3"><path></path></g>
            <g class="inetsoft-point" data-row="0" data-col="2" data-color="4,5,6"></g>
            <g class="inetsoft-point-label" data-row="0" data-col="2"></g>
         </svg>`;

      // jsdom implements no SVG geometry interfaces, so setupAreaHover's
      // `path instanceof SVGGeometryElement` guard would throw. Alias it to SVGElement, which
      // jsdom's <path> is an instance of, so the area branch can be exercised at all.
      const noGeometryElement = !("SVGGeometryElement" in globalThis);

      beforeAll(() => {
         if(noGeometryElement) {
            (globalThis as any).SVGGeometryElement = (globalThis as any).SVGElement;
         }
      });

      afterAll(() => {
         if(noGeometryElement) {
            delete (globalThis as any).SVGGeometryElement;
         }
      });

      function activeFlags(host: HTMLElement, sel: string): boolean[] {
         return Array.from(host.querySelectorAll(sel)).map(e => e.classList.contains("inetsoft-active"));
      }

      function makeMixedTile(): { dir: ChartInlineSvgDirective, host: HTMLElement } {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         return { dir, host };
      }

      it("treats an area measure drawn beside class-hover VOs as a mixed tile", () => {
         const { dir } = makeMixedTile();
         expect((dir as any).mixedHover).toBe(true);
         // The point measure's markers and labels are not owned by the area series, so they are
         // dimmed along with the bars when the series is hovered.
         const mixed = (dir as any).mixedClassHoverElements as Element[];
         expect(mixed.map(e => e.getAttribute("class"))).toEqual(
            ["inetsoft-bar", "inetsoft-point", "inetsoft-bar-label", "inetsoft-point-label"]);
      });

      it("dims the area series while a bar is highlighted, and releases it after", () => {
         vi.useFakeTimers();

         try {
            const { dir, host } = makeMixedTile();
            dir.highlightElement(0, 0);
            expect(activeFlags(host, ".inetsoft-bar")).toEqual([true]);
            expect(opacities(host, ".inetsoft-area,.inetsoft-line")).toEqual(["0.2", "0.2"]);
            dir.highlightElement(null, null);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(opacities(host, ".inetsoft-area,.inetsoft-line")).toEqual(["", ""]);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("dims the area series when the point measure is highlighted", () => {
         const { dir, host } = makeMixedTile();
         // Points stay in elementGroupMap on an area tile — they belong to a point measure, not to
         // the area's own hover, so the canvas-driven highlight must still resolve them.
         dir.highlightElement(0, 2);
         expect(activeFlags(host, ".inetsoft-point")).toEqual([true]);
         expect(opacities(host, ".inetsoft-area,.inetsoft-line")).toEqual(["0.2", "0.2"]);
      });

      it("dims the bars and the point measure when the cursor resolves the area series", () => {
         const { dir, host } = makeMixedTile();
         // jsdom has no path geometry, so stub the per-series y at the cursor x.
         (dir as any).getScreenYAtX = () => 100;
         (dir as any).onAreaMouseMove({ clientX: 10, clientY: 200 } as MouseEvent);
         expect((dir as any).activeSeriesIdx).toBe(0);
         expect(opacities(host, ".inetsoft-bar,.inetsoft-bar-label")).toEqual(["0.2", "0.2"]);
         expect(opacities(host, ".inetsoft-point,.inetsoft-point-label")).toEqual(["0.2", "0.2"]);
         // Cursor moves out of every series' band — the whole plot comes back.
         (dir as any).getScreenYAtX = () => NaN;
         (dir as any).onAreaMouseMove({ clientX: 10, clientY: 200 } as MouseEvent);
         expect(opacities(host, ".inetsoft-bar,.inetsoft-point")).toEqual(["", ""]);
      });

      it("leaves a pure area chart on its single-mechanism path", () => {
         const { dir } = makeDirective(`
            <svg>
               <g class="inetsoft-area" data-color="1,2,3"></g>
               <g class="inetsoft-line" data-color="1,2,3"><path></path></g>
            </svg>`);
         (dir as any).afterSvgInjected();
         expect((dir as any).mixedHover).toBe(false);
         expect((dir as any).mixedClassHoverElements).toEqual([]);
      });

      it("still skips a line series' own markers, which setAllSeriesDim owns", () => {
         // Line branch: the marker matches the line by data-col/data-series, so it and its label
         // belong to the series and must not be listed as class-hover elements.
         const { dir } = makeDirective(`
            <svg>
               <g class="inetsoft-bar" data-row="0" data-col="0"></g>
               <g class="inetsoft-line" data-series="1" data-color="1,2,3"><path></path></g>
               <g class="inetsoft-point" data-row="0" data-col="1" data-color="1,2,3"></g>
               <g class="inetsoft-point-label" data-row="0" data-col="1"></g>
            </svg>`);
         (dir as any).afterSvgInjected();
         expect((dir as any).mixedHover).toBe(true);
         const mixed = (dir as any).mixedClassHoverElements as Element[];
         expect(mixed.map(e => e.getAttribute("class"))).toEqual(["inetsoft-bar"]);
      });
   });

   describe("highlightSnapSeries (line chart snap dim)", () => {
      // Stacked line chart: one measure (data-series 2) split into two color groups, each with a
      // line and a point marker. Points carry row+col+color; the snapped point resolves to a color.
      const html = `
         <div class="inetsoft-line" data-color="1,1,1"></div>
         <div class="inetsoft-line" data-color="2,2,2"></div>
         <div class="inetsoft-point" data-row="0" data-col="2" data-color="1,1,1"></div>
         <div class="inetsoft-point" data-row="1" data-col="2" data-color="2,2,2"></div>`;
      const sel = ".inetsoft-line,.inetsoft-point";

      // Configure the directive as a loaded line tile. afterSvgInjected wires the abort-signal
      // hover listeners, which jsdom can't attach, so set the state it would have produced: the
      // line-hover flag plus the point-marker color maps (built from the .inetsoft-point markers).
      function makeLineTile(): { dir: ChartInlineSvgDirective, host: HTMLElement } {
         const { dir, host } = makeDirective(html);
         (dir as any).isLineSeriesHover = true;
         (dir as any).seriesColorByKey = new Map([["0-2", "1,1,1"], ["1-2", "2,2,2"]]);
         (dir as any).seriesColorByCol = new Map([["2", "1,1,1"]]);
         return { dir, host };
      }

      it("undims only the snapped point's series, dimming the others", () => {
         const { dir, host } = makeLineTile();
         dir.highlightSnapSeries([{ row: 1, col: 2 }]);
         // Series 2,2,2 (line + its point) stays full; series 1,1,1 dims.
         expect(opacities(host, sel)).toEqual(["0.2", "", "0.2", ""]);
      });

      it("re-targets the undimmed series as the snap moves between series", () => {
         const { dir, host } = makeLineTile();
         dir.highlightSnapSeries([{ row: 1, col: 2 }]);
         dir.highlightSnapSeries([{ row: 0, col: 2 }]);
         expect(opacities(host, sel)).toEqual(["", "0.2", "", "0.2"]);
      });

      it("clears the dim when the snap ends (empty pairs)", () => {
         vi.useFakeTimers();
         try {
            const { dir, host } = makeLineTile();
            dir.highlightSnapSeries([{ row: 1, col: 2 }]);
            dir.highlightSnapSeries([]);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(opacities(host, sel)).toEqual(["", "", "", ""]);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("uses the col fallback only when cols distinguish series (multi-measure)", () => {
         const { dir, host } = makeLineTile();
         // Single-measure stack: one col, so the col map can't tell series apart — no fallback so
         // an unknown row-col leaves everything undimmed rather than dimming to an arbitrary color.
         dir.highlightSnapSeries([{ row: 9, col: 2 }]);
         expect(opacities(host, sel)).toEqual(["", "", "", ""]);

         // Multi-measure: distinct cols map to distinct colors, so an unknown row-col falls back
         // by col (col 3 → 2,2,2), dimming the other series.
         (dir as any).seriesColorByCol = new Map([["2", "1,1,1"], ["3", "2,2,2"]]);
         dir.highlightSnapSeries([{ row: 9, col: 3 }]);
         expect(opacities(host, sel)).toEqual(["0.2", "", "0.2", ""]);
      });

      it("is a no-op on a non-line tile (area keeps its own cursor-band hover)", () => {
         const { dir, host } = makeLineTile();
         (dir as any).isLineSeriesHover = false;
         dir.highlightSnapSeries([{ row: 1, col: 2 }]);
         expect(opacities(host, sel)).toEqual(["", "", "", ""]);
      });

      it("emits seriesDimChange in cross-tile mode instead of dimming locally", () => {
         vi.useFakeTimers();
         try {
            const { dir, host } = makeLineTile();
            (dir as any).crossTile = true;
            const emitted: (string | null)[] = [];
            dir.seriesDimChange.subscribe(v => emitted.push(v));

            // The parent applies the dim across tiles, so this tile emits the color and leaves its
            // own opacity untouched.
            dir.highlightSnapSeries([{ row: 1, col: 2 }]);
            expect(emitted).toEqual(["2,2,2"]);
            expect(opacities(host, sel)).toEqual(["", "", "", ""]);

            // Clearing emits null once the debounce elapses.
            dir.highlightSnapSeries([]);
            vi.advanceTimersByTime(ChartInlineSvgDirective["CLEAR_DELAY_MS"]);
            expect(emitted).toEqual(["2,2,2", null]);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("resolves the snap color from .inetsoft-line when the chart has no point markers", () => {
         // Multi-measure line chart with no point markers. afterSvgInjected scrapes data-series
         // (the colIdx) and data-color off the lines into seriesColorByCol, since seriesColorByKey
         // stays empty without points. A snapped row-col with no exact match then resolves by col.
         const lineHtml = `
            <svg>
               <g class="inetsoft-line" data-series="0" data-color="1,1,1"></g>
               <g class="inetsoft-line" data-series="1" data-color="2,2,2"></g>
            </svg>`;
         const { dir, host } = makeDirective(lineHtml);
         // setupLineHover samples SVG path geometry, which jsdom does not implement; stub it to
         // just set the flag. The .inetsoft-line scraping loop under test runs earlier in
         // afterSvgInjected.
         vi.spyOn(dir as any, "setupLineHover").mockImplementation(() => {
            (dir as any).isLineSeriesHover = true;
         });
         (dir as any).afterSvgInjected();

         expect((dir as any).isLineSeriesHover).toBe(true);
         expect(Array.from((dir as any).seriesColorByCol.entries()))
            .toEqual([["0", "1,1,1"], ["1", "2,2,2"]]);

         dir.highlightSnapSeries([{ row: 9, col: 1 }]);
         // Col 1 → series 2,2,2 stays full; the col-0 line dims.
         expect(opacities(host, ".inetsoft-line")).toEqual(["0.2", ""]);
      });
   });

   describe("cursor-resolved series hover (onAreaMouseMove)", () => {
      // Faceted line chart: two panels, each drawing the same two-color palette, each line with its
      // own point marker. Series are resolved arithmetically from the cursor, so the entries are
      // built directly and getScreenYAtX is stubbed with the per-series y at the cursor x — the
      // sampling it normally reads needs SVG path geometry jsdom does not implement.
      const html = `
         <svg>
            <g>
               <g class="inetsoft-line" data-color="1,1,1"></g>
               <g class="inetsoft-line" data-color="2,2,2"></g>
               <g class="inetsoft-line" data-color="1,1,1"></g>
               <g class="inetsoft-line" data-color="2,2,2"></g>
               <g class="inetsoft-point" data-color="1,1,1"></g>
               <g class="inetsoft-point" data-color="2,2,2"></g>
               <g class="inetsoft-point" data-color="1,1,1"></g>
               <g class="inetsoft-point" data-color="2,2,2"></g>
            </g>
         </svg>`;
      const sel = ".inetsoft-line,.inetsoft-point";

      /**
       * Build a line tile whose four (panel, series) entries report the given screen y values at the
       * cursor x; null means "not in this panel" (what getScreenYAtX returns as NaN).
       */
      function makeLineTile(yValues: (number | null)[]):
         { dir: ChartInlineSvgDirective, host: HTMLElement }
      {
         const { dir, host } = makeDirective(html);
         const lines = Array.from(host.querySelectorAll(".inetsoft-line"));
         const points = Array.from(host.querySelectorAll(".inetsoft-point"));

         (dir as any).areaSeries = lines.map((lineGroup, i) => ({
            fillGroup: null, lineGroup, linePath: lineGroup, points: [points[i]]
         }));
         (dir as any).seriesHitMode = "nearest";
         (dir as any).isLineSeriesHover = true;
         (dir as any).getScreenYAtX = (idx: number) =>
            yValues[idx] === null ? NaN : yValues[idx];

         return { dir, host };
      }

      function move(dir: ChartInlineSvgDirective, clientY: number): void {
         (dir as any).onAreaMouseMove({ clientX: 10, clientY } as MouseEvent);
      }

      it("selects the nearest line even when series are only a few px apart", () => {
         // Series 0 and 1 are 4px apart in the hovered panel; the cursor at y=49 is closest to
         // series 1 (y=50), which no hit-test-based scheme could separate reliably.
         const { dir, host } = makeLineTile([46, 50, null, null]);
         move(dir, 49);
         expect(opacities(host, sel))
            .toEqual(["0.2", "", "0.2", "0.2", "0.2", "", "0.2", "0.2"]);
      });

      it("selects a line above or below the cursor", () => {
         const { dir, host } = makeLineTile([46, 50, null, null]);
         move(dir, 44);
         expect(opacities(host, ".inetsoft-line")).toEqual(["", "0.2", "0.2", "0.2"]);
      });

      it("dims the sibling facet panel, including its same-colored series", () => {
         // Entries 2 and 3 are the other panel (null y), so they cannot be selected — but they must
         // still dim, matching the whole-SVG dim scope bar charts get (Redmine #75691).
         const { dir, host } = makeLineTile([46, 50, null, null]);
         move(dir, 46);
         expect(opacities(host, ".inetsoft-line")).toEqual(["", "0.2", "0.2", "0.2"]);
      });

      it("clears the highlight past the max distance", () => {
         const { dir, host } = makeLineTile([46, 50, null, null]);
         move(dir, 46);
         move(dir, 46 + ChartInlineSvgDirective["NEAREST_MAX_DIST_PX"] + 5);
         expect(opacities(host, sel)).toEqual(["", "", "", "", "", "", "", ""]);
      });

      it("uses the ceiling rule for area charts (fill band under the line above the cursor)", () => {
         const { dir, host } = makeLineTile([46, 50, null, null]);
         (dir as any).seriesHitMode = "ceiling";
         (dir as any).isLineSeriesHover = false;
         // Both lines are above the cursor; the band belongs to the lower one (series 1, y=50).
         move(dir, 60);
         expect(opacities(host, ".inetsoft-line")).toEqual(["0.2", "", "0.2", "0.2"]);
      });

      it("emits the series color instead of dimming locally in cross-tile mode", () => {
         const { dir, host } = makeLineTile([46, 50, null, null]);
         (dir as any).crossTile = true;
         const emitted: (string | null)[] = [];
         dir.seriesDimChange.subscribe(v => emitted.push(v));
         move(dir, 50);
         expect(emitted).toEqual(["2,2,2"]);
         expect(opacities(host, sel)).toEqual(["", "", "", "", "", "", "", ""]);
      });

      it("clears the highlight when the cursor leaves the chart", () => {
         // Goes through the real SVG-level listeners rather than calling the handler directly, so
         // the mousemove → mouseleave lifecycle is covered end to end.
         const { dir, host } = makeLineTile([46, 50, null, null]);
         (dir as any).beginSeriesProximityHover();
         const svg = host.querySelector("svg") as SVGSVGElement;

         svg.dispatchEvent(new MouseEvent("mousemove", { clientX: 10, clientY: 49 }));
         expect(opacities(host, ".inetsoft-line")).toEqual(["0.2", "", "0.2", "0.2"]);

         svg.dispatchEvent(new MouseEvent("mouseleave"));
         expect(opacities(host, sel)).toEqual(["", "", "", "", "", "", "", ""]);
      });

      it("is suppressed on a line chart while the snap tooltip drives the dim", () => {
         const { dir, host } = makeLineTile([46, 50, null, null]);
         (dir as any).snapTooltip = true;
         move(dir, 48);
         expect(opacities(host, sel)).toEqual(["", "", "", "", "", "", "", ""]);
      });

      it("leaves the snap-driven dim alone when the cursor leaves a cross-tile line chart", () => {
         // Crossing into a sibling tile of a split chart fires mouseleave here while the snapped
         // series is still highlighted. Clearing then would emit null over the snap color, and
         // highlightSnapSeries keeps _snapSeriesColor set, so its dedup would never re-emit it.
         const { dir, host } = makeLineTile([46, 50, null, null]);
         (dir as any).crossTile = true;
         (dir as any).snapTooltip = true;
         (dir as any).seriesColorByKey = new Map([["1-2", "2,2,2"]]);
         const emitted: (string | null)[] = [];
         dir.seriesDimChange.subscribe(v => emitted.push(v));
         (dir as any).beginSeriesProximityHover();
         const svg = host.querySelector("svg") as SVGSVGElement;

         dir.highlightSnapSeries([{ row: 1, col: 2 }]);
         expect(emitted).toEqual(["2,2,2"]);

         svg.dispatchEvent(new MouseEvent("mouseleave"));
         expect(emitted).toEqual(["2,2,2"]);
      });
   });

   describe("matchLineSeries (point marker → its own panel's series)", () => {
      // Two panels under ONE DOM parent, same palette in each; point matching falls back to
      // data-color (all lines share data-series) and is disambiguated geometrically.
      const html = `
         <svg>
            <g>
               <g class="inetsoft-line" data-series="2" data-color="1,1,1"><path></path></g>
               <g class="inetsoft-line" data-series="2" data-color="2,2,2"><path></path></g>
               <g class="inetsoft-line" data-series="2" data-color="1,1,1"><path></path></g>
               <g class="inetsoft-line" data-series="2" data-color="2,2,2"><path></path></g>
               <g class="inetsoft-point" data-row="0" data-col="2" data-color="1,1,1"></g>
               <g class="inetsoft-point" data-row="1" data-col="2" data-color="2,2,2"></g>
               <g class="inetsoft-point" data-row="2" data-col="2" data-color="1,1,1"></g>
               <g class="inetsoft-point" data-row="3" data-col="2" data-color="2,2,2"></g>
            </g>
         </svg>`;

      // jsdom has no layout, so every getBoundingClientRect is empty; stub the rects to place
      // entries 0/1 (and their points) in the left panel and 2/3 in the right panel.
      function stubRect(el: Element, left: number): void {
         (el as any).getBoundingClientRect = () => ({
            left, right: left + 10, top: 0, bottom: 10, width: 10, height: 10, x: left, y: 0
         });
      }

      it("attaches each point to the series in its own panel", () => {
         const { dir, host } = makeDirective(html);
         const lines = Array.from(host.querySelectorAll(".inetsoft-line"));
         const points = Array.from(host.querySelectorAll(".inetsoft-point"));
         // Left panel at x=0, right panel at x=100.
         [0, 0, 100, 100].forEach((x, i) => stubRect(lines[i].querySelector("path"), x));
         [0, 0, 100, 100].forEach((x, i) => stubRect(points[i], x));

         (dir as any).matchLineSeries(lines);
         const series = (dir as any).areaSeries;

         expect(series.length).toBe(4);
         // One entry per line group — same-colored lines in different panels are never merged.
         expect(series.map((s: any) => s.lineGroup)).toEqual(lines);
         // Each entry holds only the marker from its own panel: rows 0,1 left and 2,3 right.
         expect(series.map((s: any) => s.points.map((p: Element) => p.getAttribute("data-row"))))
            .toEqual([["0"], ["1"], ["2"], ["3"]]);
      });

      it("collects a point that matches no series so it still dims", () => {
         // One line with a unique data-series, so points match by data-col; this marker's col
         // belongs to no line group.
         const { dir, host } = makeDirective(`
            <svg>
               <g>
                  <g class="inetsoft-line" data-series="2" data-color="1,1,1"><path></path></g>
                  <g class="inetsoft-point" data-row="0" data-col="9" data-color="9,9,9"></g>
               </g>
            </svg>`);
         const lines = Array.from(host.querySelectorAll(".inetsoft-line"));

         (dir as any).matchLineSeries(lines);

         expect((dir as any).areaSeries[0].points).toEqual([]);
         expect((dir as any).hoverDimOnlyElements.length).toBe(1);
      });
   });

   describe("nearestByRect", () => {
      function candidate(left: number, top: number): { el: Element, rect?: DOMRect } {
         const el = document.createElement("div");
         (el as any).getBoundingClientRect = () => ({
            left, right: left + 10, top, bottom: top + 10, width: 10, height: 10, x: left, y: top
         });
         return { el };
      }

      it("picks the candidate containing the target, in either facet direction", () => {
         const { dir } = makeDirective("");
         const target = candidate(102, 0).el;   // inside the x=100 candidate
         const columns = [candidate(0, 0), candidate(100, 0)];
         expect((dir as any).nearestByRect(target, columns)).toBe(columns[1]);

         const rowTarget = candidate(0, 202).el; // inside the y=200 candidate
         const rows = [candidate(0, 0), candidate(0, 200)];
         expect((dir as any).nearestByRect(rowTarget, rows)).toBe(rows[1]);
      });

      it("keeps the first candidate when no layout is available (all rects empty)", () => {
         const { dir } = makeDirective("");
         const flat = [{ el: document.createElement("div") }, { el: document.createElement("div") }];
         expect((dir as any).nearestByRect(document.createElement("div"), flat)).toBe(flat[0]);
      });
   });

   describe("getRelationEdges + emitRelationHover dedup", () => {
      it("returns this tile's edges as source/target pairs", () => {
         const { dir } = makeDirective("");
         (dir as any).relationEdges = [
            { el: document.createElement("div"), sourceId: "A", targetId: "B" },
            { el: document.createElement("div"), sourceId: "B", targetId: "C" }
         ];
         expect(dir.getRelationEdges()).toEqual([
            { source: "A", target: "B" }, { source: "B", target: "C" }]);
      });

      it("emits relationHover only when the node id changes", () => {
         const { dir } = makeDirective("");
         const emitted: (string | null)[] = [];
         dir.relationHover.subscribe(v => emitted.push(v));
         (dir as any).emitRelationHover("A");
         (dir as any).emitRelationHover("A");
         (dir as any).emitRelationHover(null);
         (dir as any).emitRelationHover("A");
         expect(emitted).toEqual(["A", null, "A"]);
      });
   });

   describe("getElementAnchor (tooltip tail anchor)", () => {
      const html = `
         <svg>
            <g class="inetsoft-bar" data-row="0" data-col="0"></g>
            <g class="inetsoft-bar" data-row="1" data-col="0"></g>
            <g class="inetsoft-bar" data-row="2" data-col="0" data-anchor="0.2000,0.7500"></g>
            <g class="inetsoft-bar" data-row="3" data-col="0" data-anchor="oops"></g>
         </svg>`;

      function stub(host: HTMLElement, row: string): void {
         vi.spyOn(host.querySelector<Element>(`[data-row='${row}']`), "getBoundingClientRect")
            .mockReturnValue({ left: 10, top: 20, width: 100, height: 40 } as DOMRect);
      }

      // jsdom cannot hit-test shapes, so the edges fall back to the box's own.
      const BOX = { top: 20, bottom: 60, left: 10, right: 110 };

      it("centres on the element's box when the renderer supplied no anchor", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         stub(host, "1");
         expect(dir.getElementAnchor(1, 0)).toEqual({ x: 60, y: 40, ...BOX });
      });

      it("applies the renderer's anchor fraction to the element's box", () => {
         // An arc's middle is off-centre; 0.2/0.75 of a 100x40 box at (10, 20).
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         stub(host, "2");
         expect(dir.getElementAnchor(2, 0)).toEqual({ x: 30, y: 50, ...BOX });
      });

      it("falls back to the box centre when the anchor attribute is unparseable", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         stub(host, "3");
         expect(dir.getElementAnchor(3, 0)).toEqual({ x: 60, y: 40, ...BOX });
      });

      it("returns null for a row/col with no element", () => {
         const { dir } = makeDirective(html);
         (dir as any).afterSvgInjected();
         expect(dir.getElementAnchor(9, 9)).toBeNull();
      });

      it("returns null before the svg has been indexed", () => {
         const { dir } = makeDirective(html);
         expect(dir.getElementAnchor(0, 0)).toBeNull();
      });

      // Line, area and radar tiles dim by series, so they empty or prune the dim map. The tail
      // still needs their vertex markers, so anchors are indexed separately.
      it("still anchors to a point marker after the dim map is emptied", () => {
         const { dir, host } = makeDirective(`
            <svg>
               <g class="inetsoft-point" data-row="4" data-col="1"></g>
            </svg>`);
         (dir as any).afterSvgInjected();
         (dir as any).elementGroupMap.clear();
         vi.spyOn(host.querySelector<Element>("[data-row='4']"), "getBoundingClientRect")
            .mockReturnValue({ left: 0, top: 0, width: 8, height: 8 } as DOMRect);
         expect(dir.getElementAnchor(4, 1))
            .toEqual({ x: 4, y: 4, top: 0, bottom: 8, left: 0, right: 8 });
      });

      it("maps the mark's outline crossings onto its box", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         stub(host, "1");
         (dir as any).markEdgeCache.set(host.querySelector("[data-row='1']"), {
            width: 100, height: 40, edges: { top: 0.25, bottom: 0.75, left: 0.1, right: 0.9 }
         });
         expect(dir.getElementAnchor(1, 0))
            .toEqual({ x: 60, y: 40, top: 30, bottom: 50, left: 20, right: 100 });
      });

      it("walks a mark's outline once until its box changes size", () => {
         const { dir, host } = makeDirective(html);
         (dir as any).afterSvgInjected();
         const el = host.querySelector("[data-row='1']") as any;
         const rect = vi.spyOn(el, "getBoundingClientRect")
            .mockReturnValue({ left: 10, top: 20, width: 100, height: 40 } as DOMRect);
         el.getCTM = () => null;
         el.getBBox = vi.fn(() => ({ x: 0, y: 0, width: 10, height: 4 }));
         vi.stubGlobal("DOMPoint", globalThis.DOMPoint ?? class {});

         try {
            dir.getElementAnchor(1, 0);
            dir.getElementAnchor(1, 0);
            expect(el.getBBox).toHaveBeenCalledTimes(1);

            // mid-animation the box is still growing
            rect.mockReturnValue({ left: 10, top: 20, width: 100, height: 50 } as DOMRect);
            dir.getElementAnchor(1, 0);
            expect(el.getBBox).toHaveBeenCalledTimes(2);
         }
         finally {
            vi.unstubAllGlobals();
         }
      });
   });

   describe("raster fallback (server refused svg)", () => {
      const SVG_BODY = `<svg><g class="inetsoft-bar" data-row="0" data-col="0"></g></svg>`;

      /**
       * A directive wired to a stub HttpClient. respond() sets the next response and assigns a
       * fresh url, which is what triggers loadSvg.
       */
      function makeLoader(): {
         dir: ChartInlineSvgDirective,
         host: HTMLElement,
         respond: (contentType: string | null, body: string) => void
      } {
         const host = document.createElement("div");
         let next = new HttpResponse<ArrayBuffer>({
            body: new ArrayBuffer(0), headers: new HttpHeaders()
         });
         const http = { get: () => of(next) } as any;
         const dir = new ChartInlineSvgDirective(new ElementRef(host), http);
         let n = 0;

         return {
            dir, host,
            respond: (contentType: string | null, body: string) => {
               // The directive fetches bytes, so the stub responds with the encoded body.
               next = new HttpResponse<ArrayBuffer>({
                  body: new TextEncoder().encode(body).buffer as ArrayBuffer,
                  headers: contentType == null
                     ? new HttpHeaders() : new HttpHeaders({ "Content-Type": contentType })
               });
               dir.chartInlineSvg = `/plot_area/${n++}`;
            }
         };
      }

      it("inlines the svg and indexes it when the server sent svg", () => {
         const { dir, host, respond } = makeLoader();
         const loaded: number[] = [];
         dir.onLoaded.subscribe(() => loaded.push(1));

         respond("image/svg+xml", SVG_BODY);

         expect(host.querySelector("svg")).not.toBeNull();
         expect(host.querySelector("img")).toBeNull();
         expect((dir as any).anchorGroupMap.size).toBe(1);
         expect(loaded.length).toBe(1);
      });

      it("shows an image and builds no index when the server sent png", () => {
         const { dir, host, respond } = makeLoader();
         const loaded: number[] = [];
         dir.onLoaded.subscribe(() => loaded.push(1));

         respond("image/png", "\x89PNG\r\n\x1a\n binary");

         const img = host.querySelector("img");
         expect(img).not.toBeNull();
         // Built from the bytes already fetched, so no second GET re-rasterizes the plot.
         expect(img.getAttribute("src")).toMatch(/^blob:/);
         expect(img.getAttribute("alt")).toBe("");
         expect(host.querySelector("svg")).toBeNull();
         expect((dir as any).anchorGroupMap.size).toBe(0);
         expect((dir as any).svgRootEl).toBeNull();
         // The tail asks for an anchor on every hover; null sends it to the region centroid.
         expect(dir.getElementAnchor(0, 0)).toBeNull();
         expect(loaded.length).toBe(1);
      });

      it("drops the stale index when a tile reloads oversized", () => {
         const { dir, host, respond } = makeLoader();

         respond("image/svg+xml", SVG_BODY);
         expect((dir as any).anchorGroupMap.size).toBe(1);

         respond("image/png", "binary");

         expect((dir as any).anchorGroupMap.size).toBe(0);
         expect((dir as any).elementGroupMap.size).toBe(0);
         expect((dir as any).svgRootEl).toBeNull();
         expect(dir.getElementAnchor(0, 0)).toBeNull();
         expect(host.querySelector("svg")).toBeNull();
         expect(host.querySelector("img")).not.toBeNull();
      });

      it("keeps inlining when the content type is missing", () => {
         const { host, respond } = makeLoader();

         respond(null, SVG_BODY);

         expect(host.querySelector("svg")).not.toBeNull();
         expect(host.querySelector("img")).toBeNull();
      });

      // Each raster holds an object url; without a revoke every tile reload leaks its bytes.
      it("revokes the raster object url when it is replaced and on destroy", () => {
         const { dir, host, respond } = makeLoader();
         const revoke = vi.spyOn(URL, "revokeObjectURL");

         respond("image/png", "binary");
         const first = host.querySelector("img").getAttribute("src");
         expect(revoke).not.toHaveBeenCalled();

         respond("image/png", "binary again");
         expect(revoke).toHaveBeenCalledWith(first);

         const second = host.querySelector("img").getAttribute("src");
         respond("image/svg+xml", SVG_BODY);
         expect(revoke).toHaveBeenCalledWith(second);

         respond("image/png", "binary once more");
         const third = host.querySelector("img").getAttribute("src");
         dir.ngOnDestroy();
         expect(revoke).toHaveBeenCalledWith(third);
         revoke.mockRestore();
      });
   });

   // Inlined @keyframes are document-global, and every pie names its sweeps from 0.
   describe("keyframes of several charts on one page", () => {
      function pieSvg(radius: number): string {
         const sweep = (i: number) =>
            `@keyframes inetsoft-pie-sweep-${i}{0%{d:path('M${radius} ${i}')}` +
            `100%{d:path('M${radius} ${i + 1}')}}`;
         const slice = (i: number) =>
            `<g class="inetsoft-bar" data-row="${i}" data-col="0"><path data-slice="${i}" ` +
            `style="animation:inetsoft-pie-sweep-${i} 0.2s linear 0s forwards"/></g>`;

         return `<svg><defs>` +
            `<style>@keyframes inetsoft-pie-fade{from{opacity:0}to{opacity:1}}</style>` +
            `<style>${sweep(0)}${sweep(1)}${sweep(10)}</style></defs>` +
            slice(0) + slice(1) + slice(10) +
            `<path data-border="1" style="opacity:0;animation:inetsoft-pie-sweep-1 0.2s linear ` +
            `0s forwards,inetsoft-pie-fade 0.001s steps(1,start) 0s both"/></svg>`;
      }

      function inline(svg: string): HTMLElement {
         const host = document.createElement("div");
         const body = new TextEncoder().encode(svg).buffer as ArrayBuffer;
         const http = {
            get: () => of(new HttpResponse<ArrayBuffer>({
               body, headers: new HttpHeaders({ "Content-Type": "image/svg+xml" })
            }))
         } as any;
         new ChartInlineSvgDirective(new ElementRef(host), http).chartInlineSvg = "/plot_area/0";
         return host;
      }

      // name -> rule body, for every @keyframes in the host
      function keyframes(host: HTMLElement): Map<string, string> {
         const css = Array.from(host.querySelectorAll("style")).map(s => s.textContent).join("");
         const rules = new Map<string, string>();

         for(const m of css.matchAll(/@keyframes\s+([\w-]+)\{(.*?\}\})/g)) {
            rules.set(m[1], m[2]);
         }

         return rules;
      }

      function animationNames(el: Element): string[] {
         const value = /animation:([^;]*)/.exec(el.getAttribute("style"))[1];
         return value.split(",").map(a => a.trim().split(/\s+/)[0]);
      }

      it("gives each chart its own keyframe names", () => {
         const a = keyframes(inline(pieSvg(50)));
         const b = keyframes(inline(pieSvg(90)));

         expect(a.size).toBe(4);
         expect(b.size).toBe(4);
         expect([...a.keys()].filter(name => b.has(name))).toEqual([]);
      });

      it("points every animation at its own chart's rule", () => {
         inline(pieSvg(50));
         const host = inline(pieSvg(90));
         const rules = keyframes(host);

         for(const i of [0, 1, 10]) {
            const [name] = animationNames(host.querySelector(`[data-slice="${i}"]`));
            // a whole-name match, so slice 10 is not read as slice 1 followed by "0"
            expect(rules.get(name)).toBe(`0%{d:path('M90 ${i}')}100%{d:path('M90 ${i + 1}')}}`);
         }

         const [sweep, fade] = animationNames(host.querySelector("[data-border]"));
         expect(rules.get(sweep)).toContain("M90 1");
         expect(rules.get(fade)).toBe("from{opacity:0}to{opacity:1}}");
         expect(host.querySelectorAll(".inetsoft-bar").length).toBe(3);
      });
   });

   describe("grid lines on device pixels", () => {
      const GRID_SVG = `<svg><g class="inetsoft-grid"><g><line x1="26" y1="99" x2="375" y2="99"/>` +
         `</g></g></svg>`;
      const stubs: [object, string, PropertyDescriptor | undefined][] = [];

      // saved the first time, restored or deleted after each test
      function stub(target: object, name: string, value: unknown): void {
         if(!stubs.some(([t, n]) => t === target && n === name)) {
            stubs.push([target, name, Object.getOwnPropertyDescriptor(target, name)]);
         }

         Object.defineProperty(target, name, { value, configurable: true, writable: true });
      }

      // the media queries asked for, each with its change listeners
      function stubMatchMedia(): { media: string, listeners: Set<() => void> }[] {
         const queries: { media: string, listeners: Set<() => void> }[] = [];
         stub(window, "matchMedia", (media: string) => {
            const listeners = new Set<() => void>();
            queries.push({ media, listeners });
            return {
               media,
               addEventListener: (type: string, fn: () => void) => listeners.add(fn),
               removeEventListener: (type: string, fn: () => void) => listeners.delete(fn)
            };
         });
         return queries;
      }

      // a loaded tile whose grid line sits under a flipped plot transform
      function inject(svg = GRID_SVG): { dir: ChartInlineSvgDirective, line: Element } {
         const { dir, host } = makeDirective(svg);
         const line = host.querySelector("line");

         if(line) {
            (line as any).getScreenCTM = () => ({ a: 1, b: 0, c: 0, d: -1, e: 32.5, f: 280.5 });
         }

         (dir as any).afterSvgInjected();
         return { dir, line };
      }

      beforeEach(() => {
         vi.useFakeTimers({ toFake: ["requestAnimationFrame", "cancelAnimationFrame"] });
         stub(window, "devicePixelRatio", 1.25);
      });

      afterEach(() => {
         vi.useRealTimers();

         for(const [target, name, desc] of stubs.reverse()) {
            if(desc) {
               Object.defineProperty(target, name, desc);
            }
            else {
               delete (target as any)[name];
            }
         }

         stubs.length = 0;
      });

      it("snaps the marked lines at the window's ratio, again when the host resizes", () => {
         const observed: Element[] = [];
         let resized: () => void = null;
         stub(globalThis, "ResizeObserver", class {
            constructor(callback: () => void) {
               resized = callback;
            }

            observe(el: Element): void {
               observed.push(el);
            }

            disconnect(): void {
               resized = null;
            }
         });

         const { dir, line } = inject();

         // see grid-line-snap.spec.ts: 99 at 1.25 goes to 99.2, at 1.5 to 98.667
         expect(parseFloat(line.getAttribute("y1"))).toBeCloseTo(99.2, 9);
         expect(observed).toEqual([line.closest("div")]);

         stub(window, "devicePixelRatio", 1.5);
         resized();
         vi.advanceTimersToNextFrame();
         expect(parseFloat(line.getAttribute("y1"))).toBeCloseTo(98 + 2 / 3, 9);

         dir.ngOnDestroy();
         expect(resized).toBeNull();
      });

      it("snaps again from the server position when the ratio changes", () => {
         const queries = stubMatchMedia();
         const { dir, line } = inject();

         expect(queries.map(q => q.media)).toEqual(["(resolution: 1.25dppx)"]);
         expect(queries[0].listeners.size).toBe(1);

         stub(window, "devicePixelRatio", 1.5);
         queries[0].listeners.forEach(fn => fn());
         vi.advanceTimersToNextFrame();

         expect(parseFloat(line.getAttribute("y1"))).toBeCloseTo(98 + 2 / 3, 9);
         expect(parseFloat(line.getAttribute("y2"))).toBeCloseTo(98 + 2 / 3, 9);
         // the next change is watched from the new ratio
         expect(queries.map(q => q.media)).toEqual(["(resolution: 1.25dppx)", "(resolution: 1.5dppx)"]);
         expect(queries[0].listeners.size).toBe(0);
         expect(queries[1].listeners.size).toBe(1);

         dir.ngOnDestroy();
         expect(queries[1].listeners.size).toBe(0);
      });

      it("snaps again on a window resize until destroyed", () => {
         const { dir, line } = inject();

         stub(window, "devicePixelRatio", 1.5);
         window.dispatchEvent(new Event("resize"));
         window.dispatchEvent(new Event("resize"));
         vi.advanceTimersToNextFrame();
         expect(parseFloat(line.getAttribute("y1"))).toBeCloseTo(98 + 2 / 3, 9);

         dir.ngOnDestroy();
         stub(window, "devicePixelRatio", 1.25);
         window.dispatchEvent(new Event("resize"));
         vi.advanceTimersToNextFrame();
         expect(parseFloat(line.getAttribute("y1"))).toBeCloseTo(98 + 2 / 3, 9);
      });

      it("watches nothing for a plot without marked lines", () => {
         const queries = stubMatchMedia();
         const { dir, line } = inject(`<svg><g><line x1="26" y1="99" x2="375" y2="99"/></g></svg>`);

         expect(line.getAttribute("y1")).toBe("99");
         expect(queries).toEqual([]);
         expect((dir as any).gridSnapArmed).toBe(false);
         expect((dir as any).gridResizeObserver).toBeNull();
      });
   });
});

describe("ChartInlineSvgDirective restartAnimations", () => {
   it("takes the host out of rendering for a flush and puts its display back", () => {
      const { dir, host } = makeDirective(`<svg><g class="inetsoft-bar"></g></svg>`);
      host.style.display = "block";
      const seen: string[] = [];
      Object.defineProperty(host, "offsetHeight", {
         get: () => { seen.push(host.style.display); return 0; }
      });

      dir.restartAnimations();

      expect(seen).toEqual(["none"]);
      expect(host.style.display).toBe("block");
   });

   it("does nothing for an empty host", () => {
      const { dir, host } = makeDirective(`<svg></svg>`);
      host.innerHTML = "";
      dir.restartAnimations();
      expect(host.style.display).toBe("");
   });
});

describe("ChartInlineSvgDirective clear", () => {
   it("empties the host so the tile can be replaced", () => {
      const { dir, host } = makeDirective(`<svg><defs><style>.a{}</style></defs><g class="inetsoft-bar"></g></svg>`);
      dir.clear();
      expect(host.innerHTML).toBe("");
   });

   it("does not inject a response still in flight for the url it was cleared from", () => {
      const response$ = new Subject<HttpResponse<ArrayBuffer>>();
      const host = document.createElement("div");
      const dir = new ChartInlineSvgDirective(new ElementRef(host), { get: () => response$ } as any);
      dir.chartInlineSvg = "tile-1";
      dir.clear();

      response$.next(new HttpResponse({
         body: new TextEncoder().encode("<svg><g></g></svg>").buffer as ArrayBuffer,
         headers: new HttpHeaders({ "Content-Type": "image/svg+xml" })
      }));

      expect(host.innerHTML).toBe("");
   });

   it("loads the same url again after it was cleared", () => {
      const requests: string[] = [];
      const host = document.createElement("div");
      const dir = new ChartInlineSvgDirective(new ElementRef(host),
         { get: (url: string) => { requests.push(url); return new Subject(); } } as any);
      dir.chartInlineSvg = "tile-1";
      dir.clear();
      dir.chartInlineSvg = "tile-1";

      expect(requests).toEqual(["tile-1", "tile-1"]);
   });
});
