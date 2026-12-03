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

/**
 * ChartAxisArea - classic vs modern markup of the sort icon and drill buttons (Bug #82935)
 *
 * The axis varied on is the chart's mark: model.vizModern. A classic chart renders main's markup
 * (bg-white1 sort icon, plus/minus box icons); a modern chart renders the pill and chevron look.
 */

import { render } from "@testing-library/angular";
import { Subject } from "rxjs";
import { ChartAxisArea } from "./chart-axis-area.component";
import { ChartService } from "../services/chart.service";
import { DebounceService } from "../../widget/services/debounce.service";
import { ContextProvider } from "../../vsobjects/context-provider.service";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { makeAxis, makeModel } from "./chart-axis-area.component.test-helpers";

async function renderAxis(vizModern: boolean, axisOverrides: any = {}) {
   const result = await render(ChartAxisArea, {
      providers: [
         { provide: ChartService, useValue: { clearCanvas: vi.fn(), drawRectangle: vi.fn() } },
         { provide: DebounceService, useValue: { debounce: vi.fn() } },
         { provide: ContextProvider, useValue: { vsWizard: false, vsWizardPreview: false } },
         {
            provide: ScaleService,
            useValue: { getScale: () => new Subject<number>(), getCurrentScale: () => 1 }
         },
      ],
      componentInputs: {
         model: makeModel(vizModern ? { vizModern: true } as any : {}),
         chartObject: makeAxis({ areaName: "left_y_axis", axisType: "y", sortOp: "none",
                                 axisOps: ["+", "-+"], ...axisOverrides }),
         onTitle: true,
      },
   });

   // show the drill buttons, as hovering the axis does
   result.fixture.componentInstance.showDrill();
   return result.container as HTMLElement;
}

afterEach(() => vi.restoreAllMocks());

describe("ChartAxisArea - sort icon and drill markup (Bug #82935)", () => {
   it("should render main's markup on a classic chart", async () => {
      const c = await renderAxis(false);
      const sort = c.querySelector(".axis__sort-icon") as HTMLElement;

      // shown even with sortOp none, as on main
      expect(sort).not.toBeNull();
      expect(sort.classList.contains("bg-white1")).toBe(true);
      expect(sort.classList.contains("axis__sort-icon--surface")).toBe(false);
      expect(sort.classList.contains("axis__sort-icon--horizontal")).toBe(false);

      expect(c.querySelector(".axis-drill-pill")).toBeNull();
      expect(c.querySelector(".axis-drill-pill__btn")).toBeNull();
      expect(c.querySelectorAll(".axis-drill-area__icon-container").length).toBe(2);
      // "+" -> one plus icon, "-+" -> one plus and one minus icon
      expect(c.querySelectorAll(".plus-box-outline-icon").length).toBe(2);
      expect(c.querySelectorAll(".minus-box-outline-icon").length).toBe(1);
   });

   it("should render the pills on a modern chart", async () => {
      const c = await renderAxis(true, { sortOp: "" });
      const sort = c.querySelector(".axis__sort-icon") as HTMLElement;

      expect(sort.classList.contains("axis__sort-icon--surface")).toBe(true);
      expect(sort.classList.contains("bg-white1")).toBe(false);
      expect(c.querySelectorAll(".axis-drill-pill").length).toBe(2);
      expect(c.querySelectorAll(".axis-drill-pill__btn").length).toBe(4);
      expect(c.querySelector(".plus-box-outline-icon")).toBeNull();
      expect(c.querySelector(".minus-box-outline-icon")).toBeNull();
   });

   // Bug #83157 criterion D2.6c: the larger click target is one span in each modern drill button
   it("should put one hit span in each modern drill button", async () => {
      const modern = await renderAxis(true, { sortOp: "" });
      const buttons = Array.from(modern.querySelectorAll(".axis-drill-pill__btn"));
      expect(buttons.length).toBe(4);

      for(const btn of buttons) {
         expect(btn.querySelectorAll(".axis-drill-pill__hit").length).toBe(1);
         expect(btn.querySelector(".axis-drill-pill__hit")!.getAttribute("aria-hidden")).toBe("true");
      }

      expect(modern.querySelectorAll(".axis-drill-pill__hit").length).toBe(4);
   });

   it("should put no hit span on a classic chart", async () => {
      const classic = await renderAxis(false);
      expect(classic.querySelector(".axis-drill-pill__hit")).toBeNull();
   });

   it("should hide the sort icon with sortOp none on a modern chart only", async () => {
      const modern = await renderAxis(true);
      expect(modern.querySelector(".axis__sort-icon")).toBeNull();
   });
});
