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

/**
 * CalculatePane with the modern shell on (#83368): the inline Calculation section.
 *
 * Expected values come from the issue (B2 to B4) and criteria.md rows 2 to 4, 9, 20, 22 and 23.
 * The shell switch is body.viz-shell; it is removed after each test (isolate: false).
 */
import { HttpParams, provideHttpClient } from "@angular/common/http";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render, waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";

import { server } from "@test-mocks/server";
import { FIXED_DROPDOWN_REFIT_EVENT } from "../../../../widget/fixed-dropdown/fixed-dropdown.component";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { ComponentTool } from "../../../../common/util/component-tool";
import { StyleConstants } from "../../../../common/util/style-constants";
import { ModelService } from "../../../../widget/services/model.service";
import {
   ChangeCalcInfo,
   PercentCalcInfo,
   RunningTotalCalcInfo
} from "../../../data/chart/calculate-info";
import { ChartAggregateRef } from "../../../data/chart/chart-aggregate-ref";
import { BindingService } from "../../../services/binding.service";
import { AggregateFormula } from "../../../util/aggregate-formula";
import { CalculatorConstants } from "./calculator-constants";
import { CalculatePane } from "./calculate-pane.component";

function percentCalc(): PercentCalcInfo {
   const calc = new PercentCalcInfo();
   calc.classType = "PERCENT";
   calc.name = "Percent";
   calc.level = 1;
   return calc;
}

function changeCalc(): ChangeCalcInfo {
   const calc = new ChangeCalcInfo();
   calc.classType = "CHANGE";
   calc.name = "Change";
   calc.columnName = "OrderDate";
   calc.from = 1;
   calc.asPercent = false;
   return calc;
}

function customCalc(): any {
   return { classType: "CUSTOM", name: "Custom..." };
}

function makeAggregate(current: any = null): ChartAggregateRef {
   const agg = new ChartAggregateRef();
   agg.name = "Sum(Sales)";
   agg.buildInCalcs = [null, percentCalc(), changeCalc(), customCalc()];
   agg.calculateInfo = current;
   return agg;
}

const gets = { dims: 0, supportReset: 0, resetOptions: 0 };

function useLoaders(): void {
   gets.dims = gets.supportReset = gets.resetOptions = 0;
   server.use(
      http.get("*/api/composer/dims", () => {
         gets.dims++;
         return HttpResponse.json({
            [CalculatorConstants.PERCENT_DIMS_TAG]: [],
            [CalculatorConstants.PERCENT_LEVEL_TAG]: [{ data: "1", label: "Grand Total" }],
            [CalculatorConstants.VALUE_OF_TAG]: [{ data: "OrderDate", label: "Order Date" }],
            [CalculatorConstants.BREAK_BY_TAG]: [],
            [CalculatorConstants.MOVING_TAG]: [],
         });
      }),
      http.get("*/api/composer/supportReset", () => {
         gets.supportReset++;
         return HttpResponse.json({});
      }),
      http.get("*/api/composer/resetOptions", () => {
         gets.resetOptions++;
         return HttpResponse.json({});
      }),
   );
}

async function renderPane(current: any = percentCalc(), objectType = "chart") {
   const bindingService = {
      objectType,
      runtimeId: "rt-1",
      assemblyName: "Chart1",
      bindingModel: { rows: [], cols: [] },
      getURLParams: () => new HttpParams().set("vsId", "rt-1"),
   } as unknown as BindingService;
   const aggregate = makeAggregate(current);
   const { fixture } = await render(CalculatePane, {
      providers: [
         provideHttpClient(),
         ModelService,
         { provide: BindingService, useValue: bindingService },
         { provide: UIContextService, useValue: { isVS: () => true } },
         { provide: NgbModal, useValue: { open: vi.fn() } },
      ],
      schemas: [NO_ERRORS_SCHEMA],
      componentInputs: {
         aggregate,
         percentageDirection: String(StyleConstants.PERCENTAGE_BY_COL),
         supportPercentageDirection: true,
         variables: {},
      },
   });
   fixture.detectChanges();
   const root: HTMLElement = fixture.nativeElement;
   return {
      comp: fixture.componentInstance as CalculatePane,
      fixture,
      aggregate,
      root,
      toggle: () => root.querySelector<HTMLButtonElement>("button.calc-toggle"),
      section: () => root.querySelector<HTMLElement>(".calc-section"),
   };
}

beforeEach(() => {
   document.body.classList.add("viz-shell");
   useLoaders();
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   vi.restoreAllMocks();
});

describe("CalculatePane [modern shell, #83368]: collapsed on open", () => {
   it("should show Edit with chevron-down, aria-expanded false, and a hidden section (3)", async () => {
      const { toggle, section } = await renderPane();

      expect(toggle().textContent.trim()).toContain("_#(Edit)");
      expect(toggle().getAttribute("aria-expanded")).toBe("false");
      expect(toggle().querySelector("i").classList.contains("chevron-down-icon")).toBe(true);
      expect(toggle().querySelector("i").classList.contains("chevron-up-icon")).toBe(false);
      expect(toggle().querySelector("i").classList.contains("icon-color-default")).toBe(true);
      expect(section().hasAttribute("hidden")).toBe(true);
      expect(section().querySelector("calculate-pane-dialog")).toBeNull();
      expect(gets).toEqual({ dims: 0, supportReset: 0, resetOptions: 0 });
   });

   it("should open no modal and emit no dialogOpen on expand (2a, 2b)", async () => {
      const showDialog = vi.spyOn(ComponentTool, "showDialog");
      const { comp, toggle } = await renderPane();
      const opened = vi.fn();
      comp.dialogOpen.subscribe(opened);

      toggle().click();

      expect(showDialog).not.toHaveBeenCalled();
      expect(opened).not.toHaveBeenCalled();
      expect(document.querySelector(".modal")).toBeNull();
   });
});

describe("CalculatePane [modern shell, #83368]: expand", () => {
   it("should expand: chevron-up, aria-controls the section id, focus on the Calculate select (4)", async () => {
      const { toggle, section, root } = await renderPane();

      toggle().click();

      expect(toggle().getAttribute("aria-expanded")).toBe("true");
      expect(toggle().getAttribute("aria-controls")).toBe(section().id);
      expect(section().id).not.toBe("");
      expect(toggle().querySelector("i").classList.contains("chevron-up-icon")).toBe(true);
      expect(section().hasAttribute("hidden")).toBe(false);
      expect(toggle().textContent.trim()).toContain("_#(Edit)");
      const trigger = root.querySelector("custom-select#calculateClassType button");
      expect(trigger).not.toBeNull();
      expect(document.activeElement).toBe(trigger);
   });

   it("should keep the section rendered but hidden when collapsed, and load the lists once (B4)", async () => {
      const { fixture, toggle, section } = await renderPane();

      toggle().click();
      await waitFor(() => expect(gets).toEqual({ dims: 1, supportReset: 1, resetOptions: 1 }));
      // a mouse click focuses the button it hits; collapse itself moves no focus
      toggle().focus();
      toggle().click();
      fixture.detectChanges();

      expect(toggle().getAttribute("aria-expanded")).toBe("false");
      expect(section().hasAttribute("hidden")).toBe(true);
      expect(section().querySelector("calculate-pane-dialog")).not.toBeNull();
      expect(document.activeElement).toBe(toggle());

      toggle().click();
      expect(gets).toEqual({ dims: 1, supportReset: 1, resetOptions: 1 });
   });

   it("should ask the dropdown around it to re-fit after the content grew, and report expanded", async () => {
      const { comp, toggle, root } = await renderPane();
      const refit = vi.fn();
      const states: boolean[] = [];
      root.addEventListener(FIXED_DROPDOWN_REFIT_EVENT, refit);
      comp.expandedChange.subscribe((v: boolean) => states.push(v));

      toggle().click();
      toggle().click();

      expect(refit).toHaveBeenCalledTimes(1);
      expect(states).toEqual([true, false]);
   });

   it("should have a disabled toggle with chevron-down when there is no calculation (9b)", async () => {
      const { toggle } = await renderPane(null);

      expect(toggle().disabled).toBe(true);
      expect(toggle().querySelector("i").classList.contains("chevron-down-icon")).toBe(true);
   });
});

describe("CalculatePane [modern shell, #83368]: writes", () => {
   it("should write nothing on expand and write once per edit through applyCalc (20a, 20c)", async () => {
      const { comp, toggle, root, aggregate } = await renderPane(changeCalc());
      const changed = vi.fn();
      comp.onCalcChanged.subscribe(changed);
      const apply = vi.spyOn(comp, "applyCalc");

      toggle().click();
      expect(changed).not.toHaveBeenCalled();

      root.querySelector<HTMLInputElement>("input#percent").click();

      expect(apply).toHaveBeenCalledTimes(1);
      expect(changed).toHaveBeenCalledTimes(1);
      expect((aggregate.calculateInfo as ChangeCalcInfo).asPercent).toBe(true);
   });

   it("should not alias the section's working copy to the aggregate's calculation (B4)", async () => {
      const { comp, toggle, aggregate } = await renderPane(changeCalc());

      toggle().click();

      expect(comp.section.calculator).not.toBe(aggregate.calculateInfo);
      comp.section.changeCalculator.asPercent = true;
      expect((aggregate.calculateInfo as ChangeCalcInfo).asPercent).toBe(false);
   });

   it("should reseed the section with n = 1 when the Trend select picks a preset (22a, 22b)", async () => {
      const { comp, toggle, aggregate } = await renderPane(percentCalc());
      toggle().click();
      comp.section.n = 4;
      const preset = comp.defaultCalcs[2].data;

      comp.onTrendChange(preset);

      expect(comp.section.n).toBe(1);
      expect(comp.section.calculator.classType).toBe("CHANGE");
      expect(comp.section.calculator).not.toBe(aggregate.calculateInfo);
      expect(aggregate.calculateInfo.classType).toBe("CHANGE");
   });

   it("should collapse, disable the toggle and focus the Trend select on None (9b, 9c)", async () => {
      const { comp, fixture, toggle, section, root } = await renderPane(percentCalc());
      toggle().click();
      const changed = vi.fn();
      comp.onCalcChanged.subscribe(changed);

      comp.onTrendChange(null);
      fixture.detectChanges();

      expect(section().hasAttribute("hidden")).toBe(true);
      expect(toggle().getAttribute("aria-expanded")).toBe("false");
      expect(toggle().disabled).toBe(true);
      expect(toggle().querySelector("i").classList.contains("chevron-down-icon")).toBe(true);
      expect(toggle().querySelector("i").classList.contains("chevron-up-icon")).toBe(false);
      expect(root.querySelector("custom-select.calc-combo").contains(document.activeElement)).toBe(true);
      // the existing setter wrote the None
      expect(changed).toHaveBeenCalledTimes(1);
   });

   it("should expand and write the default Percent calculation on Custom... (22c)", async () => {
      const { comp, section, aggregate } = await renderPane(changeCalc());
      const changed = vi.fn();
      comp.onCalcChanged.subscribe(changed);

      comp.onTrendChange(comp.defaultCalcs[3].data);

      expect(comp.expanded).toBe(true);
      expect(section().hasAttribute("hidden")).toBe(false);
      expect(changed).toHaveBeenCalledTimes(1);
      expect(aggregate.calculateInfo.classType).toBe("PERCENT");
      expect(comp.customCalc).toBeNull();
   });

   it("should write nothing while the n/p stepper shows an invalid n, and keep the last value (22d)", async () => {
      const running = new RunningTotalCalcInfo();
      running.classType = "RUNNINGTOTAL";
      running.name = "Running Total";
      running.aggregate = `${AggregateFormula.NTH_LARGEST.formulaName}(3)`;
      const { comp, toggle, aggregate } = await renderPane(running);
      toggle().click();
      const changed = vi.fn();
      comp.onCalcChanged.subscribe(changed);

      comp.section.n = 0;
      comp.section.edited();

      expect(changed).not.toHaveBeenCalled();
      expect((aggregate.calculateInfo as RunningTotalCalcInfo).aggregate)
         .toBe(`${AggregateFormula.NTH_LARGEST.formulaName}(3)`);
   });
});

describe("CalculatePane [classic, #83368 criterion 1a]", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("should keep the Edit button without aria-expanded or chevron, and render no section", async () => {
      const { root } = await renderPane(percentCalc());
      const edit = Array.from(root.querySelectorAll("button"))
         .find(b => b.textContent.trim() === "_#(Edit)");

      expect(edit).toBeDefined();
      expect(edit.hasAttribute("aria-expanded")).toBe(false);
      expect(edit.querySelector("i")).toBeNull();
      expect(root.querySelector(".calc-section")).toBeNull();
      expect(root.querySelector("calculate-pane-dialog")).toBeNull();
   });

   it("should open the Calculation dialog and report it open", async () => {
      const showDialog = vi.spyOn(ComponentTool, "showDialog").mockImplementation(() => ({} as any));
      const { comp, root } = await renderPane(percentCalc());
      const opened = vi.fn();
      comp.dialogOpen.subscribe(opened);
      const edit = Array.from(root.querySelectorAll("button"))
         .find(b => b.textContent.trim() === "_#(Edit)");

      edit.click();

      expect(showDialog).toHaveBeenCalledTimes(1);
      expect(opened).toHaveBeenCalledWith(true);
   });
});
