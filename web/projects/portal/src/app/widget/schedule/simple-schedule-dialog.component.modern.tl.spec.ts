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
 * SimpleScheduleDialog (the viewer's Schedule dialog, step 2) — modern look.
 *
 *   Group 1  formatValue: the Format select shows the dashboard's format in both looks
 *   Group 2  okReason / ok() guard: why Finish is unavailable
 *   Group 3  rendered modern look: captions, names, reasons; classic keeps its markup
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { fireEvent, render } from "@testing-library/angular";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { SimpleScheduleDialog } from "./simple-schedule-dialog.component";
import { TimeZoneService } from "../../../../../shared/schedule/time-zone.service";
import { FileFormatType } from "../../vsobjects/model/file-format-type";
import {
   makeComponent, makeEmailInfo, makeModal, makeModel, makeTimeZoneSvc
} from "./simple-schedule-dialog.component.test-helpers";
import { ActionModel } from "./action-model";
import { TimeConditionType } from "../../../../../shared/schedule/model/time-condition-model";

function modelWith(info: any, overrides: any = {}) {
   return makeModel({
      actionModel: Object.assign(new ActionModel(), {
         type: "ViewsheetAction",
         emailInfoModel: makeEmailInfo(info),
      }),
      ...overrides,
   });
}

const EXPORT_TYPES = [{ label: "Excel", value: "Excel" }, { label: "PDF", value: "PDF" }];

async function renderDialog(model = makeModel(), isReport = false) {
   const { fixture } = await render(SimpleScheduleDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: makeModal() },
         { provide: TimeZoneService, useValue: makeTimeZoneSvc() },
      ],
      componentInputs: { model, exportTypes: EXPORT_TYPES, isReport, securityEnabled: true },
   });
   return { fixture, el: fixture.nativeElement as HTMLElement };
}

afterEach(() => {
   document.body.classList.remove("viz-shell", "viz-classic");
   vi.restoreAllMocks();
});

describe("Group 1 — formatValue", () => {
   it("F1 a dashboard shows its numeric formatType, in both looks", () => {
      for(const cls of ["viz-classic", "viz-shell"]) {
         document.body.classList.add(cls);
         const { comp } = makeComponent({ isReport: false });
         expect(comp.formatValue).toBe(FileFormatType.EXPORT_TYPE_EXCEL);
         expect(typeof comp.formatValue).toBe("number");
         document.body.classList.remove(cls);
      }
   });

   it("F2 a report shows formatStr", () => {
      const model = modelWith({ formatStr: "PDF" });
      const { comp } = makeComponent({ model, isReport: true });
      comp.formatStr = "PDF";
      expect(comp.formatValue).toBe("PDF");
   });

   it("F3 the select trigger of a dashboard is not blank", async () => {
      document.body.classList.add("viz-shell");
      const { fixture, el } = await renderDialog(modelWith({ formatType: FileFormatType.EXPORT_TYPE_EXCEL }));
      await fixture.whenStable();
      fixture.detectChanges();
      const text = el.querySelector(".custom-select-trigger__text")!.textContent!.trim();
      expect(text).not.toBe("");
   });
});

describe("Group 2 — okReason and the ok() guard", () => {
   it("R1 empty email: the reason names the missing address", () => {
      const model = modelWith({ emails: "" });
      const { comp } = makeComponent({ model });
      expect(comp.okDisabled()).toBe(true);
      expect(comp.okReason).toBe("_#(js:Enter a delivery email address.)");
   });

   it("R2 malformed email: the reason asks for valid addresses", () => {
      const model = modelWith({ emails: "not an address" });
      const { comp } = makeComponent({ model });
      expect(comp.okReason).toBe("_#(js:Enter valid email addresses.)");
   });

   it("R3 CSV with no table selected: the table reason", () => {
      const model = modelWith({
         formatType: FileFormatType.EXPORT_TYPE_CSV,
         csvConfigModel: {
            delimiter: ",", quote: null, keepHeader: false, tabDelimited: false, selectedAssemblies: [],
         },
      });
      const { comp } = makeComponent({ model });
      expect(comp.okReason).toBe("_#(js:Select at least one table to export.)");
   });

   it("R4 a valid dialog has no reason", () => {
      const { comp } = makeComponent();
      expect(comp.okDisabled()).toBe(false);
      expect(comp.okReason).toBeNull();
   });

   it("R5 modern: ok() with Finish unavailable does nothing (no request, no message)", () => {
      document.body.classList.add("viz-shell");
      const { comp, http, modal } = makeComponent({ model: modelWith({ emails: "" }) });
      comp.ok();
      expect(http.get).not.toHaveBeenCalled();
      expect(modal.open).not.toHaveBeenCalled();
   });

   it("R6 classic: ok() with an empty email still shows its message", () => {
      document.body.classList.add("viz-classic");
      const { comp, http, modal } = makeComponent({ model: modelWith({ emails: "" }) });
      comp.ok();
      expect(http.get).not.toHaveBeenCalled();
      expect(modal.open).toHaveBeenCalled();
   });
});

describe("Group 3 — rendered look", () => {
   it("M1 modern: flat captions, Repeat and Run time legends, CC/BCC named by their own captions", async () => {
      document.body.classList.add("viz-shell");
      const { el } = await renderDialog(modelWith({ emails: "" }));
      const legends = Array.from(el.querySelectorAll("legend")).map(l => l.textContent!.trim());

      expect(legends).toEqual(expect.arrayContaining(
         ["_#(Format)", "_#(Emails)", "_#(CC)", "_#(BCC)", "_#(Repeat)", "_#(Run time)"]));
      expect(el.querySelectorAll("fieldset.dlg-section").length).toBe(4);
      expect(el.querySelector("form")!.classList.contains("dlg-flush")).toBe(true);
      expect(el.querySelector("legend#cc-email-label")!.classList.contains("dlg-caption")).toBe(true);
      expect(el.querySelector("input[formcontrolname=cc]")!.getAttribute("aria-labelledby"))
         .toBe("cc-email-label");
      expect(el.querySelector("input[formcontrolname=bcc]")!.getAttribute("aria-labelledby"))
         .toBe("bcc-email-label");
   });

   it("M2 modern: the empty-email reason is in the footer and describes Finish; no inline error yet", async () => {
      document.body.classList.add("viz-shell");
      const { el } = await renderDialog(modelWith({ emails: "" }));
      const reason = el.querySelector(".modal-footer > .dialog-footer-reason") as HTMLElement;
      const finish = el.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;

      expect(reason.textContent!.trim()).toBe("_#(js:Enter a delivery email address.)");
      expect(finish.disabled).toBe(true);
      expect(finish.getAttribute("aria-describedby")).toBe(reason.id);
      expect(el.querySelector(".invalid-feedback")).toBeNull();
      expect(el.querySelector("input[formcontrolname=emails]")!.classList.contains("is-invalid"))
         .toBe(false);
   });

   it("M3 modern: a visited empty email field shows its inline error", async () => {
      document.body.classList.add("viz-shell");
      const { fixture, el } = await renderDialog(modelWith({ emails: "" }));
      const input = el.querySelector("input[formcontrolname=emails]") as HTMLInputElement;
      input.dispatchEvent(new Event("blur"));
      fixture.detectChanges();

      expect(el.querySelector(".invalid-feedback")).not.toBeNull();
      expect(input.classList.contains("is-invalid")).toBe(true);
   });

   it("M4 modern: Match Layout gives the data size reason and describes the disabled options", async () => {
      document.body.classList.add("viz-shell");
      const { el } = await renderDialog(modelWith({ matchLayout: true }, { expandEnabled: true }));
      const reason = el.querySelector("#schedule-data-size-reason") as HTMLElement;

      expect(reason.textContent!.trim()).toBe("_#(js:Available with Expand Components.)");
      expect(el.querySelector("#expandSelections")!.getAttribute("aria-describedby")).toBe(reason.id);
      expect((el.querySelector("#expandSelections") as HTMLInputElement).disabled).toBe(true);
   });

   it("M5 modern: the start time and time range radios have names", async () => {
      document.body.classList.add("viz-shell");
      const { el } = await renderDialog(modelWith({}, { timeRangeEnabled: true, timeRanges: [] }));
      const radios = Array.from(el.querySelectorAll("input[name=selectedType]"));

      expect(radios.map(r => r.getAttribute("aria-label")))
         .toEqual(["_#(Start Time)", "_#(Time Range)"]);
      expect(el.querySelector(".start-time-editor__range-reason")!.textContent!.trim())
         .toBe("_#(No time ranges available.)");
   });

   async function monthlyRadioNames(cls: string) {
      document.body.classList.add(cls);
      const model = modelWith({});
      model.timeConditionModel.type = TimeConditionType.EVERY_MONTH;
      const { el } = await renderDialog(model);
      return Array.from(el.querySelectorAll("input[name=monthlyRadio]"))
         .map(r => r.getAttribute("aria-label"));
   }

   it("M6 modern: the two monthly radios have distinct names", async () => {
      expect(await monthlyRadioNames("viz-shell"))
         .toEqual(["_#(Day of the Month)", "_#(Weekday of the month)"]);
   });

   it("M7 classic: the monthly radios keep no aria-label", async () => {
      expect(await monthlyRadioNames("viz-classic")).toEqual([null, null]);
   });

   it("C1 classic: none of the modern markup is added", async () => {
      document.body.classList.add("viz-classic");
      const { el } = await renderDialog(modelWith({ emails: "" }, { timeRangeEnabled: true, timeRanges: [] }));

      expect(el.querySelectorAll("legend").length).toBe(4);
      expect(el.querySelector(".dlg-section, .dlg-flush, .dlg-caption, .dlg-reason")).toBeNull();
      expect(el.querySelector(".dialog-footer-reason")).toBeNull();
      expect(el.querySelector(".modal-footer .btn-primary")!.hasAttribute("aria-describedby"))
         .toBe(false);
      expect(el.querySelector("input[formcontrolname=cc]")!.getAttribute("aria-labelledby"))
         .toBe("email-label");
      expect(el.querySelector("input[name=selectedType]")!.hasAttribute("aria-label")).toBe(false);
      expect(el.querySelector(".start-time-editor__range-reason")).toBeNull();
   });
});

describe("Group 4 — Start Time / Time Range radios", () => {
   it("T0 the editor does not echo the dialog's own model back (no change-detection loop)", async () => {
      const { fixture, el } = await renderDialog(modelWith({}, { timeRangeEnabled: true }));
      const dialog = fixture.componentInstance;
      const spy = vi.spyOn(dialog, "changeStartTimeModel");
      await fixture.whenStable();
      spy.mockClear();

      for(let i = 0; i < 4; i++) {
         fixture.detectChanges();
      }

      expect(spy).not.toHaveBeenCalled();
      expect(el.querySelector("input[value=START_TIME]")).not.toBeNull();
   });

   const withRanges = () => modelWith({}, {
      timeRangeEnabled: true,
      timeRanges: [{ name: "Morning", label: "Morning", startTime: "06:00:00", endTime: "12:00:00", defaultRange: true }],
   });

   for(const cls of ["viz-classic", "viz-shell"]) {
      it("T1 (" + cls + ") choosing Time Range selects it and enables the range select", async () => {
         document.body.classList.add(cls);
         const { fixture, el } = await renderDialog(withRanges());
         const radio = el.querySelector("input[value=TIME_RANGE]") as HTMLInputElement;

         fireEvent.click(radio);
         await fixture.whenStable();
         fixture.detectChanges();

         expect(radio.checked).toBe(true);
         expect((el.querySelector("input[value=START_TIME]") as HTMLInputElement).checked).toBe(false);
         expect((el.querySelector(".time-range-input custom-select button") as HTMLButtonElement).disabled)
            .toBe(false);
      });

      it("T2 (" + cls + ") choosing Start Time again switches back", async () => {
         document.body.classList.add(cls);
         const { fixture, el } = await renderDialog(withRanges());
         const range = el.querySelector("input[value=TIME_RANGE]") as HTMLInputElement;
         const start = el.querySelector("input[value=START_TIME]") as HTMLInputElement;

         fireEvent.click(range);
         await fixture.whenStable();
         fireEvent.click(start);
         await fixture.whenStable();
         fixture.detectChanges();

         expect(start.checked).toBe(true);
         expect(range.checked).toBe(false);
      });
   }
});
