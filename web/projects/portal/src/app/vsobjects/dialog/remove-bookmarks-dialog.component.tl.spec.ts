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
 * RemoveBookmarksDialog — single pass + memory leak
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — Memory leak: constructor valueChanges subscription not cleaned up on destroy
 *   Group 2 [Risk 2] — setFilterDate(): three state writes (condition/dateTime/form) must stay in sync
 *   Group 3 [Risk 2] — commitChanges(): emits live condition state, including mutations from selectOption
 *   Group 4 [Risk 1] — selectOption, cancelChanges, getFilterOptionLabel, isSelectedOption,
 *                       selectedFilterOptionLabel getter
 *
 * Fixed bugs:
 *   Bug #75599 — Memory leak: constructor subscribed to filterDate.valueChanges with no
 *   ngOnDestroy cleanup, so the subscription remained active after the component was destroyed
 *   and continued mutating condition.filterTime on any subsequent form value change. Fixed by
 *   implementing OnDestroy and unsubscribing the stored Subscription in ngOnDestroy().
 *
 * Out of scope:
 *   dropdownWidth getter — depends on nativeElement.offsetWidth which is always 0 in jsdom
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ReactiveFormsModule } from "@angular/forms";
import { render } from "@testing-library/angular";
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting, TestRequest } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { RemoveBookmarksDialog } from "./remove-bookmarks-dialog.component";
import { AnnotationFilterOption } from "../model/remove-annotations-condition";
import { DateTypeFormatter } from "../../../../../shared/util/date-type-formatter";
import { Tool } from "../../../../../shared/util/tool";

async function renderComp() {
   const result = await render(RemoveBookmarksDialog, {
      imports: [ReactiveFormsModule],
      schemas: [NO_ERRORS_SCHEMA],
   });
   return { comp: result.fixture.componentInstance, fixture: result.fixture };
}

// ---------------------------------------------------------------------------
// Group 1: Memory leak — valueChanges subscription survives destroy
// ---------------------------------------------------------------------------

describe("RemoveBookmarksDialog — memory leak", () => {

   // 🔁 Regression-sensitive: Bug #75599 (FIXED) — the constructor subscribes to
   // filterDate.valueChanges; previously there was no ngOnDestroy/unsubscribe, so after destroy
   // the subscription kept firing and mutated condition.filterTime, leaving a stale value
   // visible to any code that held a reference to the destroyed instance. The component now
   // implements OnDestroy and unsubscribes the stored Subscription in ngOnDestroy(), so
   // setValue() after destroy no longer propagates.
   it("should not update condition.filterTime after the component is destroyed (Bug #75599 fixed)", async () => {
      const { comp, fixture } = await renderComp();
      const originalTime = comp.condition.filterTime;
      fixture.destroy();
      // After destroy, setValue should NOT propagate since ngOnDestroy unsubscribed the control
      comp.form.get("filterDate")?.setValue("2024-01-01");
      expect(comp.condition.filterTime).toBe(originalTime); // subscription is unsubscribed in ngOnDestroy
   });
});

// ---------------------------------------------------------------------------
// Group 2: setFilterDate() — three-state sync
// ---------------------------------------------------------------------------

describe("RemoveBookmarksDialog — setFilterDate", () => {

   // 🔁 Regression-sensitive: condition.filterTime, dateTime, and form control must always
   // agree; if any write is dropped, the filter sent to the server diverges from the picker UI.
   it("should update condition.filterTime, dateTime, and form control value in sync", async () => {
      const { comp } = await renderComp();
      const newDate = "2020-01-01";
      comp.setFilterDate(newDate);
      expect(comp.condition.filterTime).toBe(newDate);
      expect(comp.form.get("filterDate")?.value).toBe(newDate);
      expect(comp.dateTime).toEqual(DateTypeFormatter.toTimeInstant(newDate, comp.format));
   });

   it("should preserve filterOption when setFilterDate is called after selectOption", async () => {
      const { comp } = await renderComp();
      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      comp.setFilterDate("2025-06-01");
      // setFilterDate must not reset filterOption, and selectOption must not reset filterTime
      expect(comp.condition.filterTime).toBe("2025-06-01");
      expect(comp.condition.filterOption).toBe(AnnotationFilterOption.NOT_ACCESSED);
   });
});

// ---------------------------------------------------------------------------
// Group 3: commitChanges() — live condition state
// ---------------------------------------------------------------------------

describe("RemoveBookmarksDialog — commitChanges", () => {

   it("should emit the current condition object via onCommit", async () => {
      const { comp } = await renderComp();
      const spy = vi.fn();
      comp.onCommit.subscribe(spy);
      comp.commitChanges();
      expect(spy).toHaveBeenCalledTimes(1);
      expect(spy.mock.calls[0][0]).toBe(comp.condition);
   });

   it("should emit with updated filterOption after selectOption has been called", async () => {
      const { comp } = await renderComp();
      const spy = vi.fn();
      comp.onCommit.subscribe(spy);
      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      comp.commitChanges();
      expect(spy.mock.calls[0][0].filterOption).toBe(AnnotationFilterOption.NOT_ACCESSED);
   });
});

// ---------------------------------------------------------------------------
// Group 4: selectOption, cancelChanges, getFilterOptionLabel, isSelectedOption, getter
// ---------------------------------------------------------------------------

describe("RemoveBookmarksDialog — selectOption / cancelChanges / labels / isSelectedOption", () => {

   it("selectOption: should update condition.filterOption", async () => {
      const { comp } = await renderComp();
      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      expect(comp.condition.filterOption).toBe(AnnotationFilterOption.NOT_ACCESSED);
   });

   it("cancelChanges: should emit 'cancel' via onCancel", async () => {
      const { comp } = await renderComp();
      const spy = vi.fn();
      comp.onCancel.subscribe(spy);
      comp.cancelChanges();
      expect(spy).toHaveBeenCalledWith("cancel");
   });

   it("getFilterOptionLabel: should return correct i18n keys for OLDER_THAN and NOT_ACCESSED", async () => {
      const { comp } = await renderComp();
      expect(comp.getFilterOptionLabel(AnnotationFilterOption.OLDER_THAN)).toBe("_#(js:Older than)");
      expect(comp.getFilterOptionLabel(AnnotationFilterOption.NOT_ACCESSED)).toBe("_#(js:Not accessed since)");
   });

   it("isSelectedOption: should return true for current option and false for others", async () => {
      const { comp } = await renderComp();
      expect(comp.isSelectedOption(AnnotationFilterOption.OLDER_THAN)).toBe(true);
      expect(comp.isSelectedOption(AnnotationFilterOption.NOT_ACCESSED)).toBe(false);

      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      expect(comp.isSelectedOption(AnnotationFilterOption.NOT_ACCESSED)).toBe(true);
      expect(comp.isSelectedOption(AnnotationFilterOption.OLDER_THAN)).toBe(false);
   });

   it("selectedFilterOptionLabel: should reflect current filterOption after selectOption", async () => {
      const { comp } = await renderComp();
      expect(comp.selectedFilterOptionLabel).toBe("_#(js:Older than)");

      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      expect(comp.selectedFilterOptionLabel).toBe("_#(js:Not accessed since)");
   });
});

// ---------------------------------------------------------------------------
// Group 5: modern look (Bug #84351, criteria F3 to F6): count line, reasons, Delete button
// ---------------------------------------------------------------------------

describe("RemoveBookmarksDialog — modern look (#84351)", () => {
   const COUNT_URL = "../api/vs/bookmark/delete-count/" + Tool.byteEncode("vs1");
   const ONE = "_#(js:viewer.viewsheet.bookmark.deleteCountOne)";
   const MANY = "_#(js:viewer.viewsheet.bookmark.deleteCountMany)";
   const KEPT = "_#(js:viewer.viewsheet.bookmark.keptInSchedule)";
   const wait = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));

   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   async function renderModern() {
      const { fixture } = await render(RemoveBookmarksDialog, {
         imports: [ReactiveFormsModule],
         schemas: [NO_ERRORS_SCHEMA],
         providers: [provideHttpClient(), provideHttpClientTesting()],
         componentInputs: { runtimeId: "vs1" },
      });
      const http = TestBed.inject(HttpTestingController);
      const root: HTMLElement = fixture.nativeElement;
      const reason = () => root.querySelector("#remove-bookmarks-reason").textContent;
      const del = () => root.querySelector<HTMLButtonElement>(".modal-footer .remove-bookmarks-delete");
      const nextCount = async (): Promise<TestRequest> => {
         await wait(350);
         return http.expectOne(r => r.url === COUNT_URL);
      };
      const answer = (req: TestRequest, count: number, skippedInSchedule: number) => {
         req.flush({ count, skippedInSchedule });
         fixture.detectChanges();
      };
      return { fixture, comp: fixture.componentInstance, root, http, reason, del, nextCount, answer };
   }

   // DS44, F4b: one request about 300ms after the change, with the filter as the delete event has it
   it("F4: asks for the count once after the debounce, with the option and the date", async () => {
      const { comp, http, fixture, nextCount } = await renderModern();
      http.expectNone(r => r.url === COUNT_URL);   // not before the delay
      const req = await nextCount();
      expect(req.request.method).toBe("GET");
      expect(req.request.params.get("filterOption")).toBe("OLDER_THAN");
      expect(req.request.params.get("filterTime")).toBe(comp.condition.filterTime);
      expect(fixture.nativeElement.querySelector("#remove-bookmarks-reason").getAttribute("role")).toBe("status");
      http.expectNone(r => r.url === COUNT_URL);
   });

   // F4a, F5a, F5b: the four count-line cases and singular / plural
   it("F4/F5: the count line follows the four cases and Delete follows them", async () => {
      const { fixture, root, comp, http, reason, del, nextCount, answer } = await renderModern();

      // loading: empty, Delete disabled
      expect(reason()).toBe("");
      expect(del().disabled).toBe(true);
      const first = await nextCount();

      // N >= 1
      answer(first, 3, 0);
      expect(reason()).toBe(MANY);
      expect(del().disabled).toBe(false);

      // N = 1, and kept for a schedule
      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      fixture.detectChanges();
      expect(reason()).toBe("");
      expect(del().disabled).toBe(true);
      answer(await nextCount(), 1, 2);
      expect(reason()).toBe(ONE + " " + KEPT);
      expect(del().disabled).toBe(false);

      // 0 and none kept
      comp.selectOption(AnnotationFilterOption.OLDER_THAN);
      answer(await nextCount(), 0, 0);
      expect(reason()).toBe("_#(js:No bookmarks match)");
      expect(del().disabled).toBe(true);

      // 0 and some kept: Delete stays enabled so the server message still appears
      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      answer(await nextCount(), 0, 2);
      expect(reason()).toBe("_#(js:No bookmarks will be deleted.) " + KEPT);
      expect(del().disabled).toBe(false);
      expect(root.querySelector(".modal-footer .remove-bookmarks-delete").textContent).toBe("_#(Delete)");
      http.expectNone(r => r.url === COUNT_URL);
   });

   // DS44: an answer to an earlier question never replaces a newer one
   it("F4: a stale answer is dropped (the earlier request is cancelled)", async () => {
      const { comp, http, reason, nextCount, answer } = await renderModern();
      const first = await nextCount();
      comp.setFilterDate("2020-01-01");
      comp.selectOption(AnnotationFilterOption.NOT_ACCESSED);
      await wait(350);
      const second = http.expectOne(r => r.url === COUNT_URL);
      // switchMap unsubscribed from the first question when the second was asked
      expect(second.request.params.get("filterTime")).toBe("2020-01-01");
      answer(second, 5, 0);
      expect(reason()).toBe(MANY);
      expect(first.cancelled).toBe(true);
      http.expectNone(r => r.url === COUNT_URL);
   });

   // F5c, DS37: an invalid date: the one reason slot, frame, aria attributes, Delete disabled, no request
   it("F5c: an empty or invalid date gives the Enter a valid date reason and disables Delete", async () => {
      const { fixture, comp, root, http, reason, del, nextCount, answer } = await renderModern();
      answer(await nextCount(), 4, 0);
      expect(reason()).toBe(MANY);

      comp.form.get("filterDate").setValue("abc");
      fixture.detectChanges();
      expect(reason()).toBe("_#(js:Enter a valid date.)");      // the invalid date wins over a count
      expect(del().disabled).toBe(true);
      const input = root.querySelector("input[formcontrolname=filterDate]");
      expect(input.getAttribute("aria-invalid")).toBe("true");
      expect(input.getAttribute("aria-describedby")).toBe("remove-bookmarks-reason");
      expect(root.querySelector(".remove-bookmarks-date--invalid")).not.toBeNull();
      await wait(350);
      http.expectNone(r => r.url === COUNT_URL);              // nothing is asked for a bad date

      comp.form.get("filterDate").setValue("");
      fixture.detectChanges();
      expect(reason()).toBe("_#(js:Enter a valid date.)");
      http.expectNone(r => r.url === COUNT_URL);
   });

   // a failed count must not block the delete (the answer is advisory)
   it("a failed count request leaves Delete enabled and the line empty", async () => {
      const { fixture, reason, del, nextCount } = await renderModern();
      (await nextCount()).flush("x", { status: 500, statusText: "error" });
      fixture.detectChanges();
      expect(reason()).toBe("");
      expect(del().disabled).toBe(false);
   });

   // F6: Delete commits the live condition with no second step
   it("F6: Delete emits the condition", async () => {
      const { comp, del, nextCount, answer } = await renderModern();
      const commit = vi.fn();
      comp.onCommit.subscribe(commit);
      answer(await nextCount(), 2, 0);
      del().click();
      expect(commit).toHaveBeenCalledWith(comp.condition);
   });

   // F7c: Esc while the picker or the match list is open is kept from the modal (which dismisses on an
   // unprevented Esc keydown), so only the picker closes
   it("F7c: Esc keydown is prevented while the date picker or the list is open, not otherwise", async () => {
      const { comp } = await renderModern();
      const esc = () => new KeyboardEvent("keydown", { key: "Escape", cancelable: true, bubbles: true });
      let event = esc();
      comp.onEscape(event);
      expect(event.defaultPrevented).toBe(false);
      comp.pickerOpen = true;
      event = esc();
      comp.onEscape(event);
      expect(event.defaultPrevented).toBe(true);
      comp.pickerOpen = false;
      comp.menuOpen = true;
      event = esc();
      comp.onEscape(event);
      expect(event.defaultPrevented).toBe(true);
   });

   // F3: the trigger is a button with a menu popup; the option titles equal their labels
   it("F3: the match trigger is a native button with aria-haspopup menu", async () => {
      const { root } = await renderModern();
      const trigger = root.querySelector("button.remove-bookmarks-dialog__trigger");
      expect(trigger.getAttribute("aria-haspopup")).toBe("menu");
      expect(trigger.textContent.trim()).toBe("_#(js:Older than)");
      expect(root.querySelector("#remove-bookmarks-match-caption").textContent).toBe("_#(Match)");
      expect(root.querySelector("#remove-bookmarks-date-caption").textContent).toBe("_#(Date)");
   });

   // J: Classic keeps OK, the old controls, and asks for no count
   it("J: Classic keeps the OK button and makes no count request", async () => {
      document.body.classList.remove("viz-shell");
      const { root, http } = await renderModern();
      await wait(350);
      http.expectNone(r => r.url === COUNT_URL);
      expect(root.querySelector(".remove-bookmarks-modern")).toBeNull();
      expect(root.querySelector(".modal-footer .btn-primary").textContent).toBe("_#(OK)");
      expect(root.querySelector("#remove-bookmarks-reason")).toBeNull();
      http.expectNone(r => r.url === COUNT_URL);
   });
});
