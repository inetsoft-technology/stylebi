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
 * SimpleScheduleDialog — Pass 3: Display / Computed Getters
 *
 * Covers pure logic on model state, not async HTTP:
 *   Group 1   dataSizeOptionVisible getter — all branches
 *   Group 2   showMeridian getter
 *   Group 3   isEmptyTable — all branches
 *   Group 4   formatChange — isReport vs non-report, onlyDataComponents reset
 *   Group 5   selectConditionType — EVERY_MONTH initializes monthlyDaySelected
 *   Group 6   changeStartTimeModel — enables/disables timeZone control
 *   Group 7   light colors (#85033) — shown for a dashboard PDF only, kept, committed
 */

import { HttpClient } from "@angular/common/http";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { TimeZoneService } from "../../../../../shared/schedule/time-zone.service";
import { EmailInfoModel } from "../../vsobjects/model/schedule/email-info-model";
import { SimpleScheduleDialogModel } from "../../vsobjects/model/schedule/simple-schedule-dialog-model";
import { SimpleScheduleDialog } from "./simple-schedule-dialog.component";
import {
   makeComponent,
   makeHttp,
   makeModal,
   makeTimeZoneSvc,
   makeModel,
   makeTimeCondition,
   makeEmailInfo,
} from "./simple-schedule-dialog.component.test-helpers";
import { TimeConditionType } from "../../../../../shared/schedule/model/time-condition-model";
import { FileFormatType } from "../../vsobjects/model/file-format-type";
import { ActionModel } from "./action-model";

afterEach(() => vi.restoreAllMocks());

// ---------------------------------------------------------------------------
// Group 1 — dataSizeOptionVisible getter
// ---------------------------------------------------------------------------

describe("Group 1 — dataSizeOptionVisible: all branches", () => {
   it("should return false when isReport=true regardless of formatType", () => {
      const { comp } = makeComponent({ isReport: true });
      expect(comp.dataSizeOptionVisible).toBe(false);
   });

   it("should return false when formatType=HTML", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ formatType: FileFormatType.EXPORT_TYPE_HTML }),
         }),
      });
      const { comp } = makeComponent({ model, isReport: false });
      expect(comp.dataSizeOptionVisible).toBe(false);
   });

   it("should return false when formatType=CSV", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ formatType: FileFormatType.EXPORT_TYPE_CSV }),
         }),
      });
      const { comp } = makeComponent({ model, isReport: false });
      expect(comp.dataSizeOptionVisible).toBe(false);
   });

   it("should return true when isReport=false and formatType=Excel and no hasPrintLayout", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ formatType: FileFormatType.EXPORT_TYPE_EXCEL }),
         }),
      });
      const { comp } = makeComponent({ model, isReport: false });
      expect(comp.dataSizeOptionVisible).toBe(true);
   });

   it("should return true when isReport=false and formatType=PowerPoint", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ formatType: FileFormatType.EXPORT_TYPE_POWERPOINT }),
         }),
      });
      const { comp } = makeComponent({ model, isReport: false });
      expect(comp.dataSizeOptionVisible).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 2 — showMeridian getter
// ---------------------------------------------------------------------------

describe("Group 2 — showMeridian getter", () => {
   it("should return true when model.twelveHourSystem=true", () => {
      const { comp } = makeComponent({ model: makeModel({ twelveHourSystem: true }) });
      expect(comp.showMeridian).toBe(true);
   });

   it("should return false when model.twelveHourSystem=false", () => {
      const { comp } = makeComponent({ model: makeModel({ twelveHourSystem: false }) });
      expect(comp.showMeridian).toBe(false);
   });

   it("should return falsy when model is null", () => {
      const { comp } = makeComponent({ skipNgOnInit: true });
      comp.model = null;
      expect(comp.showMeridian).toBeFalsy();
   });
});

// ---------------------------------------------------------------------------
// Group 3 — isEmptyTable
// ---------------------------------------------------------------------------

describe("Group 3 — isEmptyTable: all branches", () => {
   it("should return false when formatType is not CSV", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({
               formatType: FileFormatType.EXPORT_TYPE_EXCEL,
               csvConfigModel: { delimiter: ",", quote: null, keepHeader: false, tabDelimited: false, selectedAssemblies: [] },
            }),
         }),
      });
      const { comp } = makeComponent({ model });
      expect(comp.isEmptyTable()).toBe(false);
   });

   it("should return false when formatType=CSV but selectedAssemblies is null", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({
               formatType: FileFormatType.EXPORT_TYPE_CSV,
               csvConfigModel: { delimiter: ",", quote: null, keepHeader: false, tabDelimited: false, selectedAssemblies: null },
            }),
         }),
      });
      const { comp } = makeComponent({ model });
      expect(comp.isEmptyTable()).toBe(false);
   });

   it("should return false when formatType=CSV and selectedAssemblies has items", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({
               formatType: FileFormatType.EXPORT_TYPE_CSV,
               csvConfigModel: { delimiter: ",", quote: null, keepHeader: false, tabDelimited: false, selectedAssemblies: ["table1"] },
            }),
         }),
      });
      const { comp } = makeComponent({ model });
      expect(comp.isEmptyTable()).toBe(false);
   });

   it("should return true when formatType=CSV and selectedAssemblies is empty array", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({
               formatType: FileFormatType.EXPORT_TYPE_CSV,
               csvConfigModel: { delimiter: ",", quote: null, keepHeader: false, tabDelimited: false, selectedAssemblies: [] },
            }),
         }),
      });
      const { comp } = makeComponent({ model });
      expect(comp.isEmptyTable()).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 4 — formatChange
// ---------------------------------------------------------------------------

describe("Group 4 — formatChange: isReport vs non-report, onlyDataComponents reset", () => {
   it("should set model.actionModel.emailInfoModel.formatType when isReport=false", () => {
      const { comp } = makeComponent({ isReport: false });

      comp.formatChange(FileFormatType.EXPORT_TYPE_PDF);

      expect(comp.model.actionModel.emailInfoModel.formatType).toBe(FileFormatType.EXPORT_TYPE_PDF);
   });

   it("should set formatStr on both comp and model when isReport=true", () => {
      const { comp } = makeComponent({ isReport: true });

      comp.formatChange("pdf");

      expect(comp.formatStr).toBe("pdf");
      expect(comp.model.actionModel.emailInfoModel.formatStr).toBe("pdf");
   });

   it("should clear onlyDataComponents when value is not EXPORT_TYPE_EXCEL", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ onlyDataComponents: true }),
         }),
      });
      const { comp } = makeComponent({ model });

      comp.formatChange(FileFormatType.EXPORT_TYPE_PDF);

      expect(comp.model.actionModel.emailInfoModel.onlyDataComponents).toBe(false);
   });

   it("should NOT clear onlyDataComponents when value equals EXPORT_TYPE_EXCEL", () => {
      const model = makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ onlyDataComponents: true }),
         }),
      });
      const { comp } = makeComponent({ model });

      comp.formatChange(FileFormatType.EXPORT_TYPE_EXCEL);

      expect(comp.model.actionModel.emailInfoModel.onlyDataComponents).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 5 — selectConditionType: EVERY_MONTH
// ---------------------------------------------------------------------------

describe("Group 5 — selectConditionType: EVERY_MONTH initializes monthlyDaySelected", () => {
   it("should set monthlyDaySelected=true when selecting EVERY_MONTH and it was null", () => {
      const model = makeModel({
         timeConditionModel: makeTimeCondition({ monthlyDaySelected: null as any }),
      });
      const { comp } = makeComponent({ model });

      comp.selectConditionType(TimeConditionType.EVERY_MONTH);

      expect(comp.model.timeConditionModel.monthlyDaySelected).toBe(true);
   });

   it("should leave monthlyDaySelected unchanged when selecting EVERY_MONTH and it is already set", () => {
      const model = makeModel({
         timeConditionModel: makeTimeCondition({ monthlyDaySelected: false }),
      });
      const { comp } = makeComponent({ model });

      comp.selectConditionType(TimeConditionType.EVERY_MONTH);

      // false is not null — so the guard `if(monthlyDaySelected == null)` is false → no assignment
      expect(comp.model.timeConditionModel.monthlyDaySelected).toBe(false);
   });

   it("should not change monthlyDaySelected when selecting EVERY_DAY", () => {
      const model = makeModel({
         timeConditionModel: makeTimeCondition({ monthlyDaySelected: null as any }),
      });
      const { comp } = makeComponent({ model });

      comp.selectConditionType(TimeConditionType.EVERY_DAY);

      expect(comp.model.timeConditionModel.monthlyDaySelected).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 6 — changeStartTimeModel: timeZone enable/disable
// ---------------------------------------------------------------------------

describe("Group 6 — changeStartTimeModel: enables/disables timeZone control", () => {
   it("should enable the timeZone form control when startTimeSelected=true", () => {
      const { comp } = makeComponent();

      comp.changeStartTimeModel({ startTime: { hour: 8, minute: 0, second: 0 }, timeRange: null, startTimeSelected: true, valid: true });

      expect(comp.form.get("timeZone")?.enabled).toBe(true);
   });

   it("should disable the timeZone form control when startTimeSelected=false", () => {
      const { comp } = makeComponent();

      comp.changeStartTimeModel({ startTime: null, timeRange: null, startTimeSelected: false, valid: true });

      expect(comp.form.get("timeZone")?.disabled).toBe(true);
   });

   it("should update startTimeData on the component to the passed model", () => {
      const { comp } = makeComponent();
      const newData = { startTime: { hour: 10, minute: 30, second: 0 }, timeRange: null, startTimeSelected: true, valid: true };

      comp.changeStartTimeModel(newData);

      expect(comp.startTimeData).toBe(newData);
   });
});

// ---------------------------------------------------------------------------
// Group 7 — #85033: light colors for the PDF of a dashboard
// ---------------------------------------------------------------------------

describe("Group 7 — #85033 light colors", () => {
   const TYPES = ["Excel", "PowerPoint", "PDF", "HTML", "PNG", "CSV"].map(t => ({ label: t, value: t }));
   const box = (el: HTMLElement) => el.querySelector<HTMLInputElement>("#lightExport");

   function lightModel(info: Partial<EmailInfoModel> = {}, action: any = {}) {
      return makeModel({
         actionModel: Object.assign(new ActionModel(), {
            type: "ViewsheetAction",
            emailInfoModel: makeEmailInfo({ formatType: FileFormatType.EXPORT_TYPE_PDF, ...info }),
            ...action,
         }),
      });
   }

   async function renderDialog(model: SimpleScheduleDialogModel, isReport: boolean = false) {
      const { fixture } = await render(SimpleScheduleDialog, {
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            { provide: HttpClient, useValue: makeHttp() },
            { provide: NgbModal, useValue: makeModal() },
            { provide: TimeZoneService, useValue: makeTimeZoneSvc() },
         ],
         componentInputs: { model, exportTypes: TYPES, isReport, securityEnabled: true },
      });
      const settle = async () => {
         fixture.detectChanges();
         await fixture.whenStable();
         fixture.detectChanges();
      };
      await settle();
      return { comp: fixture.componentInstance, el: fixture.nativeElement as HTMLElement, settle };
   }

   beforeEach(() => localStorage.clear());

   afterEach(() => {
      document.body.classList.remove("viz-shell", "viz-classic");
      localStorage.clear();
   });

   it.each(["viz-shell", "viz-classic"])(
      "Q1/A12 (%s): always shown for PDF, off by default, labelled, with a visible hint", async (look) => {
         document.body.classList.add(look);
         const { el } = await renderDialog(lightModel());

         expect(box(el).checked).toBe(false);
         expect(box(el).labels[0].textContent.trim()).toBe("_#(viewer.export.lightColors)");
         expect(el.querySelector("#" + box(el).getAttribute("aria-describedby")).textContent.trim())
            .toBe("_#(viewer.schedule.lightColors.hint)");
      });

   it.each([
      ["Excel", FileFormatType.EXPORT_TYPE_EXCEL],
      ["PowerPoint", FileFormatType.EXPORT_TYPE_POWERPOINT],
      ["HTML", FileFormatType.EXPORT_TYPE_HTML],
      ["PNG", FileFormatType.EXPORT_TYPE_PNG],
   ])("A15: hidden for %s", async (_name, formatType) => {
      const { el, comp } = await renderDialog(lightModel({ formatType }));
      expect(comp.model.actionModel.emailInfoModel.formatType).toBe(formatType);
      expect(box(el)).toBeNull();
   });

   it("A15: hidden for CSV", () => {
      const { comp } = makeComponent({ model: lightModel(), isReport: false });
      comp.formatChange(FileFormatType.EXPORT_TYPE_CSV);
      expect(comp.lightExportVisible).toBe(false);
   });

   it("A15: hidden for a report", async () => {
      const { el } = await renderDialog(lightModel({ formatStr: "PDF" }), true);
      expect(box(el)).toBeNull();
   });

   it("A10: shown for a PDF with a print layout, where the data size options are hidden", async () => {
      const { el } = await renderDialog(lightModel({}, { hasPrintLayout: true }));
      expect(el.querySelector("#match")).toBeNull();
      expect(box(el)).not.toBeNull();
   });

   it("A12: the choice survives a format change and is in the committed model", async () => {
      const { el, comp, settle } = await renderDialog(lightModel());
      const committed: SimpleScheduleDialogModel[] = [];
      comp.onCommit.subscribe(m => committed.push(m));

      box(el).click();
      comp.formatChange(FileFormatType.EXPORT_TYPE_EXCEL);
      await settle();
      expect(box(el)).toBeNull();
      comp.formatChange(FileFormatType.EXPORT_TYPE_PDF);
      await settle();
      expect(box(el).checked).toBe(true);

      comp.ok();
      expect(committed).toHaveLength(1);
      expect(committed[0].actionModel.emailInfoModel.lightExport).toBe(true);
      expect(committed[0].actionModel.emailInfoModel.formatType).toBe(FileFormatType.EXPORT_TYPE_PDF);
   });
});
