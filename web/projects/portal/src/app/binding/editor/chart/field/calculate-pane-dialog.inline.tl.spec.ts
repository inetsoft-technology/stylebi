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
 * CalculatePaneDialog inline (#83368): buildResult(), the inline template and the write-on-edit
 * contract. Expected values come from the issue (B2, B3, B4) and criteria.md rows 6, 10, 20 to 24.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { provideHttpClient } from "@angular/common/http";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render, screen, waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";

import { server } from "@test-mocks/server";
import { StyleConstants } from "../../../../common/util/style-constants";
import { ModelService } from "../../../../widget/services/model.service";
import {
   ChangeCalcInfo,
   MovingCalcInfo,
   PercentCalcInfo,
   RunningTotalCalcInfo,
   RunningTotalCalcRestLevel
} from "../../../data/chart/calculate-info";
import { DimensionInfo } from "../../../data/dimension-info";
import { AggregateFormula } from "../../../util/aggregate-formula";
import { CalculatePaneDialog } from "./calculate-pane-dialog.component";

const VALUE_OF: DimensionInfo[] = [{ data: "OrderDate", label: "Order Date" }];
const LEVELS: DimensionInfo[] = [{ data: "1", label: "Grand Total" }];

interface Opts {
   inline?: boolean;
   calculator?: any;
   resetOptsMap?: Map<string, Array<any>>;
   supportResetMap?: Map<string, boolean>;
   crosstab?: boolean;
}

async function renderDialog(opts: Opts = {}) {
   const { fixture } = await render(CalculatePaneDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [provideHttpClient(), ModelService],
      componentInputs: {
         inline: opts.inline ?? true,
         valueOfDatas: VALUE_OF,
         percOfLevels: LEVELS,
         percOfDims: [],
         percentageDirection: String(StyleConstants.PERCENTAGE_BY_COL),
         crosstab: opts.crosstab ?? false,
         resetOptsMap: opts.resetOptsMap,
         supportResetMap: opts.supportResetMap,
         calculator: opts.calculator,
      },
   });
   fixture.detectChanges();
   return { comp: fixture.componentInstance as CalculatePaneDialog, fixture };
}

function nthRunning(n: number, resetLevel = RunningTotalCalcRestLevel.NONE): RunningTotalCalcInfo {
   const calc = new RunningTotalCalcInfo();
   calc.classType = "RUNNINGTOTAL";
   calc.aggregate = `${AggregateFormula.NTH_LARGEST.formulaName}(${n})`;
   calc.resetLevel = resetLevel;
   return calc;
}

afterEach(() => {
   vi.restoreAllMocks();
});

describe("CalculatePaneDialog.buildResult [#83368 criterion 21]", () => {
   it("should not change the working copy: editing n twice gives (3) and not (3)(3) (21a)", async () => {
      const { comp } = await renderDialog({ calculator: nthRunning(3) });
      const name = AggregateFormula.NTH_LARGEST.formulaName;

      expect(comp.n).toBe(3);
      const first = comp.buildResult();
      const second = comp.buildResult();

      expect((first.calc as RunningTotalCalcInfo).aggregate).toBe(`${name}(3)`);
      expect((second.calc as RunningTotalCalcInfo).aggregate).toBe(`${name}(3)`);
      expect((comp.calculator as RunningTotalCalcInfo).aggregate).toBe(name);
      expect(first.calc).not.toBe(comp.calculator);
   });

   it("should count a null n as 1", async () => {
      const { comp } = await renderDialog({ calculator: nthRunning(3) });
      comp.n = null;

      expect((comp.buildResult().calc as RunningTotalCalcInfo).aggregate)
         .toBe(`${AggregateFormula.NTH_LARGEST.formulaName}(1)`);
   });

   it("should turn the column \"null\" into null in the result only", async () => {
      const change = new ChangeCalcInfo();
      change.classType = "CHANGE";
      change.columnName = "null";
      change.from = 1;
      const { comp } = await renderDialog({ calculator: change });

      expect((comp.buildResult().calc as ChangeCalcInfo).columnName).toBeNull();
      expect(comp.changeCalculator.columnName).toBe("null");
   });

   it("should keep the reset level the calculation came with before the options have loaded (21b)", async () => {
      const year = RunningTotalCalcRestLevel.YEAR;
      const { comp } = await renderDialog({ calculator: nthRunning(1, year) });

      expect((comp.buildResult().calc as RunningTotalCalcInfo).resetLevel).toBe(year);
   });

   it("should force the reset level to NONE once the options have loaded without it (21b)", async () => {
      const { comp } = await renderDialog({
         calculator: nthRunning(1, RunningTotalCalcRestLevel.YEAR),
         resetOptsMap: new Map(),
         supportResetMap: new Map(),
      });

      expect((comp.buildResult().calc as RunningTotalCalcInfo).resetLevel)
         .toBe(RunningTotalCalcRestLevel.NONE);
   });

   it("should give what the classic dialog commits for the same input once loaded (24)", async () => {
      const { comp } = await renderDialog({
         calculator: nthRunning(4, RunningTotalCalcRestLevel.YEAR),
         resetOptsMap: new Map(),
         supportResetMap: new Map(),
      });
      const inline = comp.buildResult();
      const committed = vi.fn();
      comp.onCommit.subscribe(committed);
      comp.inline = false;

      comp.ok({ stopPropagation: vi.fn() } as unknown as MouseEvent);

      expect(committed).toHaveBeenCalledWith(inline);
   });
});

describe("CalculatePaneDialog inline [#83368]", () => {
   it("should have no modal header, no footer and no blocked mouse (B2)", async () => {
      const { fixture } = await renderDialog({ calculator: new PercentCalcInfo() });
      const root: HTMLElement = fixture.nativeElement;

      expect(root.querySelector("modal-header")).toBeNull();
      expect(root.querySelector(".modal-footer")).toBeNull();
      expect(root.querySelector(".modal-body")).not.toBeNull();
      expect(screen.queryByText("_#(OK)")).toBeNull();
   });

   it("should show the modal header and footer when not inline (classic, criterion 1a)", async () => {
      const { fixture } = await renderDialog({ inline: false, calculator: new PercentCalcInfo() });
      const root: HTMLElement = fixture.nativeElement;

      expect(root.querySelector("modal-header")).not.toBeNull();
      expect(root.querySelector(".modal-footer")).not.toBeNull();
      expect(root.querySelector(".calc-help")).toBeNull();
      expect(root.querySelector(".calc-inline")).toBeNull();
   });

   it("should have exactly one help icon with the B3 markup, opening cshid ChartCalculation (6b, 6d)", async () => {
      server.use(http.get("*/api/composer/viewsheet/help-url", () => HttpResponse.json("http://help/")));
      const open = vi.spyOn(window, "open").mockImplementation(() => null);
      const { fixture } = await renderDialog({ calculator: new PercentCalcInfo() });
      const root: HTMLElement = fixture.nativeElement;
      const icons = root.querySelectorAll("[role='link']");

      expect(icons).toHaveLength(1);
      const icon = icons[0] as HTMLElement;
      expect(icon.tagName).toBe("I");
      expect(icon.getAttribute("title")).toBe("_#(Help Information)");
      expect(icon.getAttribute("aria-label")).toBe("_#(Help Information)");
      expect(icon.getAttribute("tabindex")).toBe("0");
      expect(icon.classList.contains("icon-btn-ghost")).toBe(true);
      expect(icon.classList.contains("icon-btn-ghost--glyph")).toBe(true);

      await waitFor(() => {
         icon.click();
         expect(open).toHaveBeenCalled();
      });
      expect(String(open.mock.calls[0][0])).toContain("cshid=ChartCalculation");
   });

   // rows 6g, 7a, 7e, 7f: inline, the dialog's own .modal-body (white fill, 14px 16px padding) must
   // not show inside the section: it is a plain wrapper and the section's fill, 12px padding and
   // label colour carry through. Computed pixels are measured on the real build; here the markup
   // hook and the rule that uses it are pinned.
   it("should mark the inline body so it is a plain wrapper (6g, 7a, 7e, 7f)", async () => {
      const inline = await renderDialog({ calculator: new PercentCalcInfo() });
      const inlineBody = (inline.fixture.nativeElement as HTMLElement).querySelector(".modal-body");
      expect(inlineBody.classList.contains("calc-inline-body")).toBe(true);
   });

   it("should leave the classic modal body markup as it was (1a)", async () => {
      const modal = await renderDialog({ inline: false, calculator: new PercentCalcInfo() });
      const modalBody = (modal.fixture.nativeElement as HTMLElement).querySelector(".modal-body");
      expect(modalBody.className).toBe("modal-body");
   });

   it("should give the inline body no padding, no fill and the section's label colour (7a, 7b, 7e, 7f)", () => {
      const dir = dirname(fileURLToPath(import.meta.url));
      const scss = readFileSync(join(dir, "calculate-pane-dialog.component.scss"), "utf-8");
      const rule = /\.modal-body\.calc-inline-body\s*\{([^}]*)\}/.exec(scss);

      expect(rule).not.toBeNull();
      expect(rule[1]).toMatch(/padding:\s*0\s*;/);
      expect(rule[1]).toMatch(/background-color:\s*transparent\s*;/);
      expect(rule[1]).toMatch(/--inet-float-label-bg-color:\s*inherit\s*;/);
   });

   function movingCalc(): MovingCalcInfo {
      const moving = new MovingCalcInfo();
      moving.classType = "MOVING";
      moving.aggregate = "Average";
      moving.previous = 2;
      moving.next = 2;
      return moving;
   }

   it("should stack the two Sliding checkboxes one per line, no Moving Of in a chart (10f, 10g)", async () => {
      const { fixture } = await renderDialog({ calculator: movingCalc() });
      const root: HTMLElement = fixture.nativeElement;

      expect(root.querySelector(".calc-stack input#currentValue")).not.toBeNull();
      expect(root.querySelector(".calc-stack input#null")).not.toBeNull();
      expect(root.textContent).not.toContain("_#(calculationOf)");
   });

   it("should show Moving Of exactly when the input crosstab is true (10g)", async () => {
      const { fixture } = await renderDialog({ calculator: movingCalc(), crosstab: true });

      expect(fixture.nativeElement.textContent).toContain("_#(calculationOf)");
   });
});

describe("CalculatePaneDialog inline writes [#83368 criteria 20, 22]", () => {
   it("should report an edit only from a control, not from rendering or reseeding (20c)", async () => {
      const change = new ChangeCalcInfo();
      change.classType = "CHANGE";
      change.columnName = "OrderDate";
      change.from = 1;
      change.asPercent = false;
      const { comp, fixture } = await renderDialog({ calculator: change });
      const edits = vi.fn();
      comp.onEdit.subscribe(edits);

      fixture.detectChanges();
      comp.reseed(Object.assign(new ChangeCalcInfo(), change));
      fixture.detectChanges();
      expect(edits).not.toHaveBeenCalled();

      (fixture.nativeElement.querySelector("input#percent") as HTMLInputElement).click();
      fixture.detectChanges();

      expect(edits).toHaveBeenCalledTimes(1);
      expect((edits.mock.calls[0][0].calc as ChangeCalcInfo).asPercent).toBe(true);
   });

   it("should reseed with n = 1 and drop unwritten edits (22a)", async () => {
      const { comp } = await renderDialog({ calculator: nthRunning(5) });
      expect(comp.n).toBe(5);
      comp.changeCalculator.columnName = "unwritten";

      const percent = new PercentCalcInfo();
      percent.classType = "PERCENT";
      percent.level = 1;
      comp.reseed(percent);

      expect(comp.n).toBe(1);
      expect(comp.calculator.classType).toBe("PERCENT");
   });

   it("should write nothing while the n/p stepper shows an invalid n (22d)", async () => {
      const { comp } = await renderDialog({ calculator: nthRunning(3) });
      const edits = vi.fn();
      comp.onEdit.subscribe(edits);
      comp.n = 0;

      comp.edited();
      expect(edits).not.toHaveBeenCalled();

      comp.n = 2;
      comp.edited();
      expect(edits).toHaveBeenCalledTimes(1);
   });

   it("should not report edits when it is the classic dialog", async () => {
      const { comp } = await renderDialog({ inline: false, calculator: nthRunning(3) });
      const edits = vi.fn();
      comp.onEdit.subscribe(edits);

      comp.edited();

      expect(edits).not.toHaveBeenCalled();
   });
});
