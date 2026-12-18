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
 * DateComparisonDialog - change detection stability of the footer (Bug #80818).
 *
 * The dialog is rendered with its real child panes. vitest-setup.ts swallows NG0100 in
 * ComponentFixture.detectChanges and ApplicationRef.tick, so these tests attach the
 * component to the ApplicationRef the way NgbModal does and run detectChanges followed by
 * checkNoChanges on the host view directly, which surfaces NG0100.
 */

import {
   ApplicationRef,
   ComponentRef,
   createComponent,
   EnvironmentInjector,
   provideZoneChangeDetection
} from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { of } from "rxjs";
import { DateComparisonDialog } from "./date-comparison-dialog.component";
import { ModelService } from "../../../widget/services/model.service";
import { FirstDayOfWeekService } from "../../../common/services/first-day-of-week.service";
import { DateComparisonDialogModel } from "../../model/date-comparison-dialog-model";
import { DatePeriodModel } from "../../model/date-period-model";
import { DynamicValueModel, ValueTypes } from "../../model/dynamic-value-model";
import { IntervalLevel } from "../../model/interval-pane-model";
import { XConstants } from "../../../common/util/xconstants";

function value(v: any): DynamicValueModel {
   return { value: v, type: ValueTypes.VALUE };
}

function period(start: string, end: string): DatePeriodModel {
   return { start: value(start), end: value(end) };
}

// Same Week is not offered for custom periods (the interval pane resets it while rendering),
// so the custom-period cases use "All".
const ALL_INTERVAL = "0";

function makeDialogModel(custom: boolean, preCount: string = "1",
                         intervalLevel: string = IntervalLevel.SAME_WEEK + ""): DateComparisonDialogModel
{
   return {
      dateComparisonPaneModel: {
         periodPaneModel: {
            custom,
            standardPeriodPaneModel: {
               preCount: value(preCount),
               dateLevel: value(XConstants.QUARTER_DATE_GROUP + ""),
               toDate: false,
               endDay: value(null),
               toDayAsEndDay: true,
               inclusive: false
            },
            customPeriodPaneModel: {
               datePeriods: [period("2024-01-01", "2024-01-31"), period("2024-03-01", "2024-03-31")]
            }
         },
         intervalPaneModel: {
            level: value(intervalLevel),
            granularity: value(IntervalLevel.DAY + ""),
            endDayAsToDate: true,
            intervalEndDate: value(null),
            inclusive: false,
            contextLevel: value(XConstants.QUARTER_DATE_GROUP + "")
         },
         comparisonOption: 1,
         useFacet: false,
         onlyShowMostRecentDate: false,
         visualFrameModel: null
      },
      shareFromAssembly: null,
      shareFromAvailableAssemblies: []
   };
}

describe("DateComparisonDialog - footer validity is stable on every change detection pass", () => {
   let ref: ComponentRef<DateComparisonDialog>;

   beforeEach(() => {
      TestBed.configureTestingModule({
         providers: [
            provideZoneChangeDetection(),
            { provide: ModelService, useValue: { getModel: vi.fn(() => of(null)) } },
            {
               provide: FirstDayOfWeekService,
               useValue: { getFirstDay: vi.fn(() => of({ javaFirstDay: 1, isoFirstDay: 1 })) }
            }
         ]
      });
   });

   afterEach(() => {
      if(ref) {
         TestBed.inject(ApplicationRef).detachView(ref.hostView);
         ref.destroy();
         ref = null;
      }
   });

   function open(model: DateComparisonDialogModel): void {
      const hostElement = document.createElement("div");
      document.body.appendChild(hostElement);
      ref = createComponent(DateComparisonDialog, {
         environmentInjector: TestBed.inject(EnvironmentInjector),
         hostElement
      });
      ref.setInput("dateComparisonDialogModel", model);
      ref.setInput("assemblyType", "VSChart");
      TestBed.inject(ApplicationRef).attachView(ref.hostView);
      render();
   }

   // one CD pass followed by the dev-mode check pass; throws NG0100 if a binding changed
   function render(): void {
      ref.changeDetectorRef.detectChanges();
      ref.changeDetectorRef.checkNoChanges();
   }

   function okButton(): HTMLButtonElement {
      return ref.location.nativeElement.querySelector(".modal-footer .btn-primary");
   }

   it("should not change the OK/Apply disabled state after it was checked when opened with standard periods", () => {
      expect(() => open(makeDialogModel(false))).not.toThrow();
      expect(okButton().disabled).toBe(false);
   });

   it("should not change the OK/Apply disabled state after it was checked when opened with custom periods", () => {
      expect(() => open(makeDialogModel(true, "1", ALL_INTERVAL))).not.toThrow();
      expect(okButton().disabled).toBe(false);
   });

   it("should not change the OK/Apply disabled state after it was checked when switching to standard periods", () => {
      const model = makeDialogModel(true, "1", ALL_INTERVAL);
      open(model);

      model.dateComparisonPaneModel.periodPaneModel.custom = false;

      expect(() => render()).not.toThrow();
      expect(okButton().disabled).toBe(false);
   });

   it("should not change the OK/Apply disabled state after it was checked when switching to custom periods", () => {
      const model = makeDialogModel(false, "1", ALL_INTERVAL);
      open(model);

      model.dateComparisonPaneModel.periodPaneModel.custom = true;

      expect(() => render()).not.toThrow();
      expect(okButton().disabled).toBe(false);
   });

   it("should keep OK disabled for an invalid standard period", () => {
      expect(() => open(makeDialogModel(false, "-1"))).not.toThrow();
      expect(okButton().disabled).toBe(true);
   });
});

// #84567: the footer reason line. Expected texts are the issue's text table; the line shows exactly
// when OK and Apply are disabled, and checkNoChanges must hold on every pass (Bug #80818).
describe("DateComparisonDialog - footer reason line (#84567)", () => {
   // the real tag escapes the brackets inside the key as \) so the server-side parser (Bug #84567)
   const js = (t: string) => t === "" ? "" : "_#(js:" + t.replace(/\)/g, "\\)") + ")";
   let ref: ComponentRef<DateComparisonDialog>;
   let model: DateComparisonDialogModel;

   beforeEach(() => {
      document.body.classList.add("viz-shell");
      TestBed.configureTestingModule({
         providers: [
            provideZoneChangeDetection(),
            { provide: ModelService, useValue: { getModel: vi.fn(() => of(null)) } },
            {
               provide: FirstDayOfWeekService,
               useValue: { getFirstDay: vi.fn(() => of({ javaFirstDay: 1, isoFirstDay: 1 })) }
            }
         ]
      });
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");

      if(ref) {
         TestBed.inject(ApplicationRef).detachView(ref.hostView);
         ref.destroy();
         ref = null;
      }
   });

   function open(m: DateComparisonDialogModel): void {
      model = m;
      const hostElement = document.createElement("div");
      document.body.appendChild(hostElement);
      ref = createComponent(DateComparisonDialog, {
         environmentInjector: TestBed.inject(EnvironmentInjector),
         hostElement
      });
      ref.setInput("dateComparisonDialogModel", model);
      ref.setInput("assemblyType", "VSChart");
      TestBed.inject(ApplicationRef).attachView(ref.hostView);
      render();
   }

   // one CD pass followed by the dev-mode check pass; throws NG0100 if a binding changed
   function render(): void {
      ref.changeDetectorRef.detectChanges();
      ref.changeDetectorRef.checkNoChanges();
   }

   const host = (): HTMLElement => ref.location.nativeElement;
   const span = (): HTMLElement => host().querySelector(".modal-footer .dialog-footer-reason");
   const ok = (): HTMLButtonElement => host().querySelector(".modal-footer .btn-primary");
   const apply = (): HTMLButtonElement => host().querySelector(".modal-footer apply-button button");

   function expectReason(text: string): void {
      render();
      expect(span().textContent).toBe(js(text));
      expect(ok().disabled).toBe(text !== "");
      expect(apply().disabled).toBe(text !== "");
   }

   const std = () => model.dateComparisonPaneModel.periodPaneModel.standardPeriodPaneModel;
   const custom = () => model.dateComparisonPaneModel.periodPaneModel.customPeriodPaneModel;
   const interval = () => model.dateComparisonPaneModel.intervalPaneModel;

   it("D8, D11: Clear is first, then the span, then the spacer; the span is live and empty when valid", () => {
      open(makeDialogModel(false));
      const children = Array.from(host().querySelector(".modal-footer").children);
      expect(children[0].tagName).toBe("BUTTON");
      expect(children[1]).toBe(span());
      expect(children[2].classList.contains("spacer")).toBe(true);
      expect(span().getAttribute("aria-live")).toBe("polite");
      expect(span().textContent).toBe("");
      expect(ok().hasAttribute("aria-describedby")).toBe(false);
   });

   it("T22: a negative Previous count says so, and 0 or a count of 1 does not", () => {
      open(makeDialogModel(false));
      std().preCount = value("-1");
      expectReason("Previous count cannot be negative.");
      std().preCount = value("0");
      expectReason("");
   });

   it("T23: an empty or impossible range end date says so (2023-02-30), a real date does not", () => {
      open(makeDialogModel(false));
      std().toDayAsEndDay = false;
      std().endDay = value("");
      expectReason("Enter a valid range end date (yyyy-mm-dd).");
      std().endDay = value("2023-02-30");
      expectReason("Enter a valid range end date (yyyy-mm-dd).");
      std().endDay = value("2023-02-3x");
      expectReason("Enter a valid range end date (yyyy-mm-dd).");
      std().endDay = value("2023-02-28");
      expectReason("");
   });

   it("T26: an empty interval end date says so", () => {
      open(makeDialogModel(false));
      interval().endDayAsToDate = false;
      interval().intervalEndDate = value("");
      expectReason("Enter a valid interval end date (yyyy-mm-dd).");
      interval().intervalEndDate = value("2024-05-31");
      expectReason("");
   });

   it("T24: a blank custom period start or end says so, also an empty list", () => {
      open(makeDialogModel(true, "1", ALL_INTERVAL));
      custom().datePeriods[0].start = value("");
      expectReason("Enter valid start and end dates (yyyy-mm-dd).");
      custom().datePeriods[0].start = value("2024-01-01");
      custom().datePeriods[1].end = value("not a date");
      expectReason("Enter valid start and end dates (yyyy-mm-dd).");
      custom().datePeriods[1].end = value("2024-03-31");
      expectReason("");
   });

   it("T25: overlapping custom periods say so", () => {
      open(makeDialogModel(true, "1", ALL_INTERVAL));
      custom().datePeriods[1] = period("2024-01-15", "2024-02-15");
      expectReason("Custom periods must not overlap.");
      custom().datePeriods[1] = period("2024-02-01", "2024-02-15");
      expectReason("");
   });

   it("D3: the order is the active period (previous count, then end date), then the interval", () => {
      open(makeDialogModel(false));
      std().preCount = value("-1");
      std().toDayAsEndDay = false;
      std().endDay = value("");
      interval().endDayAsToDate = false;
      interval().intervalEndDate = value("");
      expectReason("Previous count cannot be negative.");
      std().preCount = value("1");
      expectReason("Enter a valid range end date (yyyy-mm-dd).");
      std().endDay = value("2024-02-01");
      expectReason("Enter a valid interval end date (yyyy-mm-dd).");
      interval().intervalEndDate = value("2024-05-31");
      expectReason("");
   });

   it("D3: a custom dates failure is named before the overlap, the interval is not checked", () => {
      open(makeDialogModel(true, "1", ALL_INTERVAL));
      custom().datePeriods[0] = period("2024-01-01", "2024-01-31");
      custom().datePeriods[1] = period("2024-01-15", "");
      expectReason("Enter valid start and end dates (yyyy-mm-dd).");
   });

   it("T21: share on with no source says so, and OK follows the share state alone", () => {
      const m = makeDialogModel(false);
      m.shareFromAvailableAssemblies = [{key: "Chart2", value: 1}];
      m.shareFromAssembly = "Chart2";
      open(m);
      expectReason("");
      ref.instance.isShareDateComparison = true;
      model.shareFromAssembly = null;
      expectReason("Choose what to share the date comparison from.");
      model.shareFromAssembly = "Chart2";
      expectReason("");
   });

   it("A6: the span is the same node across a state change and OK points at it only with text", () => {
      open(makeDialogModel(false));
      const first = span();
      std().preCount = value("-1");
      expectReason("Previous count cannot be negative.");
      expect(span()).toBe(first);
      expect(ok().getAttribute("aria-describedby")).toBe(first.id);
      std().preCount = value("1");
      expectReason("");
      expect(span()).toBe(first);
      expect(ok().hasAttribute("aria-describedby")).toBe(false);
   });

   it("A16d: no NG0100 when the dialog opens invalid or becomes invalid after it was rendered", () => {
      expect(() => open(makeDialogModel(false, "-1"))).not.toThrow();
      expect(span().textContent).toBe(js("Previous count cannot be negative."));
      std().preCount = value("2");
      expect(() => render()).not.toThrow();
      model.dateComparisonPaneModel.periodPaneModel.custom = true;
      custom().datePeriods[0].start = value("");
      expect(() => render()).not.toThrow();
      expect(span().textContent).toBe(js("Enter valid start and end dates (yyyy-mm-dd)."));
   });

   it("A11: Classic has no span and no aria-describedby, and the buttons still follow the check", () => {
      document.body.classList.remove("viz-shell");
      open(makeDialogModel(false, "-1"));
      expect(span()).toBeNull();
      expect(ok().hasAttribute("aria-describedby")).toBe(false);
      expect(ok().disabled).toBe(true);
   });
});

describe("DateComparisonDialog - Clear button label and tooltip (Bug #84569)", () => {
   let ref: ComponentRef<DateComparisonDialog>;

   beforeEach(() => {
      TestBed.configureTestingModule({
         providers: [
            provideZoneChangeDetection(),
            { provide: ModelService, useValue: { getModel: vi.fn(() => of(null)) } },
            {
               provide: FirstDayOfWeekService,
               useValue: { getFirstDay: vi.fn(() => of({ javaFirstDay: 1, isoFirstDay: 1 })) }
            }
         ]
      });
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      if(ref) {
         TestBed.inject(ApplicationRef).detachView(ref.hostView);
         ref.destroy();
         ref = null;
      }
   });

   function open(viz: boolean): HTMLButtonElement {
      document.body.classList.toggle("viz-shell", viz);
      const hostElement = document.createElement("div");
      document.body.appendChild(hostElement);
      ref = createComponent(DateComparisonDialog, {
         environmentInjector: TestBed.inject(EnvironmentInjector),
         hostElement
      });
      ref.setInput("dateComparisonDialogModel", makeDialogModel(false));
      ref.setInput("assemblyType", "VSChart");
      TestBed.inject(ApplicationRef).attachView(ref.hostView);
      ref.changeDetectorRef.detectChanges();
      return ref.location.nativeElement.querySelector(".modal-footer button");
   }

   it("should say the action is immediate and explain it in a tooltip in the modern look", () => {
      const clear = open(true);
      expect(clear.textContent.trim()).toBe("_#(Clear Comparison Now)");
      expect(clear.getAttribute("title")).toBe(
         "_#(Removes the date comparison at once and closes this dialog.)");
   });

   it("should stay the first footer button and keep its dismiss and click wiring in the modern look", () => {
      const clear = open(true);
      const emitted: any[] = [];
      ref.instance.onClear.subscribe((v: any) => emitted.push(v));
      expect(clear.getAttribute("data-dismiss")).toBe("modal");
      expect(clear.getAttribute("type")).toBe("button");
      clear.click();
      expect(emitted).toHaveLength(1);
   });

   it("should keep the original label and no tooltip in the Classic look", () => {
      const clear = open(false);
      expect(clear.textContent.trim()).toBe("_#(Clear Date Comparison)");
      expect(clear.hasAttribute("title")).toBe(false);
   });
});
