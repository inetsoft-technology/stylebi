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

import { ApplicationRef } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { VSCalendarModel } from "../../model/calendar/vs-calendar-model";
import { DateFieldComponent } from "./date-field.component";
import { DateFieldCommit, DateFieldPanelComponent } from "./date-field-panel.component";

// A spec sees the catalog markers raw: _#(Key) in a template and _#(js:Key) in a script.
const T = (key: string) => "_#(" + key + ")";
const J = (key: string) => "_#(js:" + key + ")";

const QUICK = [
   {id: "today", label: "Today", from: "2024-09-17", to: "2024-09-17"},
   {id: "yesterday", label: "Yesterday", from: "2024-09-16", to: "2024-09-16"},
   {id: "last7days", label: "Last 7 days", from: "2024-09-10", to: "2024-09-16"},
   {id: "last28days", label: "Last 28 days", from: "2024-08-20", to: "2024-09-16"},
   {id: "thisMonth", label: "This month", from: "2024-09-01", to: "2024-09-17"}
];

function makeModel(over: any = {}): VSCalendarModel {
   return {
      absoluteName: "Calendar1", title: "Order date", titleVisible: true, enabled: true,
      dateField: true, dateControl: "field", dateRange: true, submitOnChange: true,
      objectFormat: {width: 300, height: 26, top: 0, left: 0}, vizModern: true, vizDark: false,
      vizDensity: "compact", today: "2024-09-17", selectedStart: null, selectedEnd: null,
      selectedText: "", quickRangeToken: null, quickRangesOn: true,
      quickRangeBuiltIns: QUICK.map(q => q.id), quickRanges: QUICK, dateFieldHeight: 26,
      selectedDateFormat: null,
      range: {minYear: -1, minMonth: -1, minDay: -1, maxYear: -1, maxMonth: -1, maxDay: -1},
      ...over
   } as any;
}

describe("DateFieldComponent", () => {
   let fixture: ComponentFixture<DateFieldComponent>;
   let component: DateFieldComponent;
   let commits: DateFieldCommit[];
   let clears: number;

   const settle = async () => {
      await new Promise(r => setTimeout(r, 30));
      TestBed.inject(ApplicationRef).tick();
      fixture.detectChanges();
   };

   const create = async (over: any = {}) => {
      fixture = TestBed.createComponent(DateFieldComponent);
      component = fixture.componentInstance;
      component.model = makeModel(over);
      commits = [];
      clears = 0;
      component.commit.subscribe(c => commits.push(c));
      component.clear.subscribe(() => clears++);
      fixture.detectChanges();
      document.body.appendChild(fixture.nativeElement);
      await settle();
   };

   const box = () => fixture.nativeElement.querySelector(".df-box") as HTMLElement;
   const panel = () => document.querySelector("date-field-panel") as HTMLElement;
   const q = (sel: string) => panel().querySelector(sel) as HTMLElement;
   const key = (el: Element, k: string, init: any = {}) =>
      el.dispatchEvent(new KeyboardEvent("keydown", {key: k, bubbles: true, cancelable: true, ...init}));
   const click = (el: Element) => (el as HTMLElement).click();
   const cell = (day: string) => q("[data-day=\"" + day + "\"]");
   const type = (input: HTMLInputElement, text: string) => {
      input.value = text;
      input.dispatchEvent(new Event("input", {bubbles: true}));
   };

   beforeEach(async () => {
      await TestBed.configureTestingModule({imports: [DateFieldComponent]}).compileComponents();
   });

   afterEach(() => {
      component?.closePanel();
      fixture?.destroy();
      document.querySelectorAll("date-field-panel, .fixed-dropdown").forEach(e => e.remove());
      Object.defineProperty(window, "innerWidth", {configurable: true, value: 1024});
   });

   it("B6 the closed box is one read-only button: role, one tab stop, aria and no inputs", async () => {
      await create();
      const b = box();
      expect(b.getAttribute("role")).toBe("button");
      expect(b.getAttribute("tabindex")).toBe("0");
      expect(b.getAttribute("aria-haspopup")).toBe("dialog");
      expect(b.getAttribute("aria-expanded")).toBe("false");
      expect(b.getAttribute("aria-controls")).toBe(component.panelId);
      expect(b.querySelector("input, textarea, select")).toBeNull();
      expect(fixture.nativeElement.querySelectorAll("[tabindex]").length).toBe(1);
   });

   it("B1 the box is 26px high at compact, 30 at comfortable and 20 at dense", async () => {
      await create();
      expect(box().style.height).toBe("26px");
      fixture.destroy();
      await create({vizDensity: "comfortable", dateFieldHeight: 30});
      expect(box().style.height).toBe("30px");
      fixture.destroy();
      await create({vizDensity: "dense", dateFieldHeight: 20});
      expect(box().style.height).toBe("20px");
   });

   it("B6 an empty box shows the placeholder and is named by the title and No dates selected", async () => {
      await create();
      expect(box().querySelector(".df-summary").textContent).toBe(T("Select dates"));
      expect(box().getAttribute("aria-label")).toBe("Order date, " + T("No dates selected"));
      fixture.destroy();
      await create({titleVisible: false});
      expect(box().getAttribute("aria-label")).toBe(T("No dates selected"));
   });

   it("B6 Single date has its own placeholder", async () => {
      await create({dateRange: false});
      expect(box().querySelector(".df-summary").textContent).toBe(T("Select date"));
   });

   it("B6 the name carries the full summary and the box shows the dates", async () => {
      await create({selectedStart: "2024-09-03", selectedEnd: "2024-09-09"});
      expect(box().getAttribute("aria-label")).toBe("Order date, Sep 3, 2024 \u2013 Sep 9, 2024");
      expect(box().querySelector(".df-summary").textContent).toBe("Sep 3, 2024 \u2013 Sep 9, 2024");
      expect(box().querySelector(".df-pill")).toBeNull();
   });

   it("B7 and G9 a live quick range shows the pill and the description; fixed dates do not", async () => {
      await create({selectedStart: "2024-09-10", selectedEnd: "2024-09-16",
                    quickRangeToken: "last7days", objectFormat: {width: 480, height: 26}});
      expect(box().querySelector(".df-pill").textContent).toBe(T("live"));
      expect(box().getAttribute("aria-description")).toBe(T("Live: moves with today"));
      expect(box().querySelector(".df-summary").textContent)
         .toBe(J("Last 7 days") + " \u00B7 Sep 10, 2024 \u2013 Sep 16, 2024");
   });

   it("B8 below 140px the pill is dropped but still announced", async () => {
      await create({selectedStart: "2024-09-10", selectedEnd: "2024-09-16",
                    quickRangeToken: "last7days", objectFormat: {width: 130, height: 26}});
      expect(box().querySelector(".df-pill")).toBeNull();
      expect(box().getAttribute("aria-description")).toBe(T("Live: moves with today"));
      expect(box().getAttribute("title")).toContain(T("Live: moves with today"));
   });

   it("B6 a disabled box is aria-disabled, not focusable and does not open", async () => {
      await create({enabled: false});
      expect(box().getAttribute("aria-disabled")).toBe("true");
      expect(box().hasAttribute("tabindex")).toBe(false);
      click(box());
      await settle();
      expect(panel()).toBeNull();
   });

   it("B6 click, Enter, Space and the down arrow open the panel; typing does not", async () => {
      await create();
      key(box(), "a");
      await settle();
      expect(panel()).toBeNull();

      for(const k of ["Enter", " ", "ArrowDown"]) {
         key(box(), k);
         await settle();
         expect(panel()).not.toBeNull();
         expect(box().getAttribute("aria-expanded")).toBe("true");
         component.closePanel();
         await settle();
         expect(panel()).toBeNull();
      }

      click(box());
      await settle();
      expect(panel()).not.toBeNull();
   });

   it("C1 and F4 the panel is a dialog named Choose dates, appended under body with the dashboard classes", async () => {
      await create();
      click(box());
      await settle();
      const dlg = q("[role=dialog]");
      expect(dlg.getAttribute("aria-label")).toBe(T("Choose dates"));
      expect(dlg.getAttribute("id")).toBe(component.panelId);
      expect(panel().classList).toContain("viz-modern");
      expect(panel().classList).toContain("viz-density-compact");
      expect(panel().classList).toContain("dropdown-datepicker");
      expect(document.body.contains(panel())).toBe(true);
      expect(fixture.nativeElement.contains(panel())).toBe(false);
   });

   it("C1 the dark mark puts viz-dark on the panel", async () => {
      await create({vizDark: true});
      click(box());
      await settle();
      expect(panel().classList).toContain("viz-dark");
      expect(fixture.nativeElement.classList).toContain("viz-dark");
   });

   it("F2 opening puts focus on the selected day, else today", async () => {
      await create({selectedStart: "2024-09-03", selectedEnd: "2024-09-09"});
      click(box());
      await settle();
      expect(document.activeElement).toBe(cell("2024-09-03"));
      component.closePanel();
      await settle();
      fixture.destroy();
      await create();
      click(box());
      await settle();
      expect(document.activeElement).toBe(cell("2024-09-17"));
   });

   it("F2 opening with old data shows the last months of the data", async () => {
      await create({
         today: "2026-12-25",
         range: {minYear: 2020, minMonth: 0, minDay: 1, maxYear: 2022, maxMonth: 11, maxDay: 20}
      });
      click(box());
      await settle();
      expect(document.activeElement).toBe(cell("2022-12-20"));
      expect(cell("2022-11-15")).toBeTruthy();
   });

   it("tabbing through untouched inputs keeps a live quick range", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-10",
                    selectedEnd: "2024-09-16", quickRangeToken: "last7days"});
      click(box());
      await settle();

      for(const role of ["start", "end"]) {
         const input = q("[data-role=" + role + "]") as HTMLInputElement;
         input.focus();
         input.dispatchEvent(new Event("blur"));
         key(input, "Enter");
         await settle();
      }

      expect(q("[data-quick=last7days]").getAttribute("aria-selected")).toBe("true");
      expect(commits.length).toBe(0);
   });

   it("a server message is reported as seen when the panel that showed it closes", async () => {
      await create();
      let seen = 0;
      component.messageSeen.subscribe(() => seen++);
      click(box());
      await settle();
      component.closePanel();
      await settle();
      expect(seen).toBe(0);

      component.serverMessage = "limited";
      click(box());
      await settle();
      component.closePanel();
      await settle();
      expect(seen).toBe(1);
   });

   it("opening on old data focuses the day in its own month, not the greyed copy", async () => {
      await create({
         today: "2026-12-25",
         range: {minYear: 2020, minMonth: 0, minDay: 1, maxYear: 2022, maxMonth: 11, maxDay: 1}
      });
      click(box());
      await settle();
      expect(document.activeElement.getAttribute("data-day")).toBe("2022-12-01");
      expect(document.activeElement.classList).not.toContain("dfp-cell--outside");
   });

   it("each date input shows the order to type in", async () => {
      await create();
      click(box());
      await settle();

      for(const role of ["start", "end"]) {
         expect(q("[data-role=" + role + "]").getAttribute("placeholder")).toBe("MM/DD/YYYY");
      }
   });

   it("F3 Escape closes the panel and returns focus to the box", async () => {
      await create();
      click(box());
      await settle();
      key(document.activeElement, "Escape");
      await settle();
      expect(panel()).toBeNull();
      expect(document.activeElement).toBe(box());
      expect(box().getAttribute("aria-expanded")).toBe("false");
   });

   it("C11 Submit on Change on: the footer has Clear and the inputs only; the second pick commits and closes", async () => {
      await create();
      click(box());
      await settle();
      expect(q(".dfp-cancel")).toBeNull();
      expect(q(".dfp-apply")).toBeNull();
      expect(q(".dfp-clear")).not.toBeNull();
      expect(panel().querySelectorAll(".dfp-input").length).toBe(2);
      click(cell("2024-09-03"));
      await settle();
      expect(commits.length).toBe(0);
      click(cell("2024-09-09"));
      await settle();
      expect(commits.length).toBe(1);
      expect(commits[0].value).toEqual({start: "2024-09-03", end: "2024-09-09", token: null});
      expect(commits[0].quickRange).toBeNull();
      expect(panel()).toBeNull();
   });

   it("C11 Submit on Change on: a quick range commits its id and closes", async () => {
      await create();
      click(box());
      await settle();
      click(q("[data-quick=last7days]"));
      await settle();
      expect(commits.length).toBe(1);
      expect(commits[0].quickRange).toBe("last7days");
      expect(commits[0].value.token).toBe("last7days");
      expect(panel()).toBeNull();
   });

   it("C11 Submit on Change off: nothing is sent before Apply; Apply is disabled until the range is complete", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      const apply = () => q(".dfp-apply") as HTMLButtonElement;
      expect(apply().disabled).toBe(true);
      click(cell("2024-09-03"));
      await settle();
      expect(apply().disabled).toBe(true);
      click(cell("2024-09-09"));
      await settle();
      expect(commits.length).toBe(0);
      expect(apply().disabled).toBe(false);
      // the closed box still shows the committed value (the placeholder)
      expect(box().querySelector(".df-summary").textContent).toBe(T("Select dates"));
      click(apply());
      await settle();
      expect(commits.length).toBe(1);
      expect(commits[0].value.start).toBe("2024-09-03");
      expect(panel()).toBeNull();
   });

   it("C11 Submit on Change off: Cancel closes and discards the edit", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      click(cell("2024-09-03"));
      click(cell("2024-09-09"));
      await settle();
      click(q(".dfp-cancel"));
      await settle();
      expect(commits.length).toBe(0);
      expect(panel()).toBeNull();
      click(box());
      await settle();
      expect((q(".dfp-apply") as HTMLButtonElement).disabled).toBe(true);
   });

   it("C10 Apply is disabled for the committed value, enabled for a quick range with the same dates", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-10", selectedEnd: "2024-09-16"});
      click(box());
      await settle();
      const apply = () => q(".dfp-apply") as HTMLButtonElement;
      expect(apply().disabled).toBe(true);
      click(q("[data-quick=last7days]"));
      await settle();
      expect(apply().disabled).toBe(false);          // same dates, but the token differs
      click(apply());
      await settle();
      expect(commits[0].quickRange).toBe("last7days");
   });

   it("C16 and B7 typing a date selects Custom range at once and hides the note; Escape restores the text first", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-10", selectedEnd: "2024-09-16",
                    quickRangeToken: "last7days"});
      click(box());
      await settle();
      expect(q("[data-quick=last7days]").getAttribute("aria-selected")).toBe("true");
      expect(q(".dfp-live-note").textContent).toBe(
         J("{0} moves with today: it is re-evaluated each time the dashboard opens.")
            .replace("{0}", J("Last 7 days")));
      const end = q("[data-role=end]") as HTMLInputElement;
      end.focus();
      type(end, "Sep 1");
      await settle();
      expect(q("[data-quick=custom]").getAttribute("aria-selected")).toBe("true");
      expect(q(".dfp-live-note")).toBeNull();
      // the box keeps the committed value and its pill until the edit is committed
      expect(box().getAttribute("aria-description")).toBe(T("Live: moves with today"));
      key(end, "Escape");
      await settle();
      expect(end.value).toBe("Sep 16, 2024");
      // B7d the quick range selection and its note come back with the text
      expect(q("[data-quick=last7days]").getAttribute("aria-selected")).toBe("true");
      expect(q("[data-quick=custom]").getAttribute("aria-selected")).not.toBe("true");
      expect(q(".dfp-live-note")).not.toBeNull();
      expect(panel()).not.toBeNull();
      // a second edit and Escape in the same open session restores the row again
      for(let i = 0; i < 2; i++) {
         type(end, "Sep 2");
         await settle();
         expect(q("[data-quick=custom]").getAttribute("aria-selected")).toBe("true");
         key(end, "Escape");
         await settle();
         expect(end.value).toBe("Sep 16, 2024");
         expect(q("[data-quick=last7days]").getAttribute("aria-selected")).toBe("true");
         expect(q("[data-quick=custom]").getAttribute("aria-selected")).not.toBe("true");
         expect(q(".dfp-live-note")).not.toBeNull();
      }

      key(end, "Escape");
      await settle();
      expect(panel()).toBeNull();
      expect(commits.length).toBe(0);
   });

   it("C13 an invalid typed date sets aria-invalid, the red box while open, the message and commits nothing", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      const end = q("[data-role=end]") as HTMLInputElement;
      end.focus();
      type(end, "31/13/2024");
      key(end, "Enter");
      await settle();
      expect(end.getAttribute("aria-invalid")).toBe("true");
      expect(end.classList).toContain("dfp-input--invalid");
      const msg = q(".dfp-msg");
      expect(end.getAttribute("aria-describedby")).toBe(msg.id);
      expect(msg.getAttribute("role")).toBe("alert");
      expect(msg.getAttribute("aria-live")).toBe("polite");
      expect(msg.textContent).toContain(
         J("Not a valid end date. Type it like {0}, or pick a day.").replace("{0}", "Sep 17, 2024"));
      expect(box().classList).toContain("df-box--invalid");
      expect(commits.length).toBe(0);
      // a keystroke clears the error
      type(end, "31/13/202");
      await settle();
      expect(end.getAttribute("aria-invalid")).toBeNull();
      expect(box().classList).not.toContain("df-box--invalid");
      component.closePanel();
      await settle();
      expect(box().classList).not.toContain("df-box--invalid");
   });

   it("C13 an end typed before the begin swaps the two and says so", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-10", selectedEnd: "2024-09-16"});
      click(box());
      await settle();
      const end = q("[data-role=end]") as HTMLInputElement;
      type(end, "Sep 3, 2024");
      key(end, "Enter");
      await settle();
      expect((q("[data-role=start]") as HTMLInputElement).value).toBe("Sep 3, 2024");
      expect((q("[data-role=end]") as HTMLInputElement).value).toBe("Sep 10, 2024");
      expect(q(".dfp-msg").textContent).toContain(
         J("The end was before the start, so the dates were swapped."));
   });

   it("C14 a typed end past Max is clamped and the clamp message shows", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-10", selectedEnd: "2024-09-16",
                    range: {minYear: 2024, minMonth: 0, minDay: 1, maxYear: 2024, maxMonth: 11,
                            maxDay: 31}});
      click(box());
      await settle();
      const end = q("[data-role=end]") as HTMLInputElement;
      type(end, "Feb 1, 2025");
      key(end, "Enter");
      await settle();
      expect((q("[data-role=end]") as HTMLInputElement).value).toBe("Dec 31, 2024");
      expect(q(".dfp-msg").textContent).toContain(
         J("End date limited to {0}, the last allowed date.").replace("{0}", "Dec 31, 2024"));
   });

   it("C12 the message line is always present as one fixed element", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      const line = q(".dfp-msg");
      expect(line).not.toBeNull();
      expect(line.textContent.trim()).toBe("");
      expect(line.getAttribute("aria-live")).toBe("polite");
   });

   it("C15 quick ranges past Max are muted, disabled, described and not selectable; the limits note shows", async () => {
      await create({range: {minYear: -1, minMonth: -1, minDay: -1, maxYear: 2024, maxMonth: 8,
                            maxDay: 10}});
      click(box());
      await settle();
      const today = q("[data-quick=today]");
      expect(today.getAttribute("aria-disabled")).toBe("true");
      expect(today.getAttribute("title")).toBe(T("Outside the allowed dates"));
      expect(today.getAttribute("aria-description")).toBe(T("Outside the allowed dates"));
      expect(today.getAttribute("tabindex")).toBe("-1");
      click(today);
      await settle();
      expect(commits.length).toBe(0);
      expect(q(".dfp-msg").textContent).toContain(
         J("Quick ranges after {0} are outside the allowed dates.").replace("{0}", "Sep 10, 2024"));
      // days beyond Max are not pickable and carry the limited name
      const limited = cell("2024-09-17");
      expect(limited.getAttribute("aria-disabled")).toBe("true");
      expect(limited.getAttribute("aria-label")).toBe(
         J("{0}, outside the allowed dates").replace("{0}", "Tuesday, September 17, 2024"));
      click(limited);
      await settle();
      expect(commits.length).toBe(0);
   });

   it("D3 with no built-in on there is no quick-ranges column and the panel keeps two months", async () => {
      await create({quickRangesOn: false, quickRangeBuiltIns: [], quickRanges: []});
      click(box());
      await settle();
      expect(q(".dfp-qr")).toBeNull();
      expect(panel().querySelectorAll(".dfp-month").length).toBe(2);
      expect(panel().style.width).toBe("467px");
   });

   it("C2 two months with the column are 619px wide at compact in a wide viewport", async () => {
      await create();
      click(box());
      await settle();
      expect(panel().querySelectorAll(".dfp-month").length).toBe(2);
      expect(panel().style.width).toBe("619px");
   });

   it("C17 Single date: one month, no quick ranges, Today, one input, a pick commits and closes", async () => {
      await create({dateRange: false, quickRangeBuiltIns: [], quickRanges: []});
      click(box());
      await settle();
      expect(q("[role=dialog]").getAttribute("aria-label")).toBe(T("Choose date"));
      expect(panel().style.width).toBe("228px");
      expect(panel().querySelectorAll(".dfp-month").length).toBe(1);
      expect(q(".dfp-qr")).toBeNull();
      expect(panel().querySelectorAll(".dfp-input").length).toBe(1);
      expect(q(".dfp-today").textContent).toBe(T("Today"));
      expect(q(".dfp-apply")).toBeNull();
      expect(q(".dfp-cancel")).toBeNull();
      click(cell("2024-09-09"));
      await settle();
      expect(commits[0].value).toEqual({start: "2024-09-09", end: null, token: null});
      expect(panel()).toBeNull();
   });

   it("C17 Single date: Today commits the server's today whatever Submit on Change says", async () => {
      await create({dateRange: false, submitOnChange: false, quickRanges: []});
      click(box());
      await settle();
      click(q(".dfp-today"));
      await settle();
      expect(commits[0].value.start).toBe("2024-09-17");
      expect(panel()).toBeNull();
   });

   it("C17 Single date: a valid typed date commits on Enter", async () => {
      await create({dateRange: false, quickRanges: []});
      click(box());
      await settle();
      const input = q("[data-role=start]") as HTMLInputElement;
      type(input, "Oct 2, 2024");
      key(input, "Enter");
      await settle();
      expect(commits[0].value.start).toBe("2024-10-02");
      expect(panel()).toBeNull();
   });

   it("G8 Clear commits at once with Submit on Change off and keeps the panel open", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-03", selectedEnd: "2024-09-09"});
      click(box());
      await settle();
      click(q(".dfp-clear"));
      await settle();
      expect(clears).toBe(1);
      expect(panel()).not.toBeNull();
      expect((q("[data-role=start]") as HTMLInputElement).value).toBe("");
   });

   it("F1 Tab wraps inside the open panel: from the last control to the previous-month button and back", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      const prev = q(".dfp-arrow--prev");
      // Apply is disabled, so the last focusable control is Cancel
      const last = q(".dfp-cancel");
      last.focus();
      key(last, "Tab");
      expect(document.activeElement).toBe(prev);
      key(prev, "Tab", {shiftKey: true});
      expect(document.activeElement).toBe(last);
   });

   it("F1 the tab order is previous, next, quick ranges, grid, Clear, start, end, Cancel, Apply", async () => {
      await create({submitOnChange: false, selectedStart: "2024-09-03", selectedEnd: "2024-09-09",
                    quickRangeToken: "last7days"});
      click(box());
      await settle();
      click(q("[data-quick=today]"));
      await settle();
      const name = (e: HTMLElement) =>
         e.classList.contains("dfp-arrow--prev") ? "prev" :
         e.classList.contains("dfp-arrow--next") ? "next" :
         e.classList.contains("dfp-qr-item") ? "quick" :
         e.classList.contains("dfp-cell") ? "grid" :
         e.classList.contains("dfp-clear") ? "clear" :
         e.classList.contains("dfp-input") ? e.getAttribute("data-role") :
         e.classList.contains("dfp-cancel") ? "cancel" : "apply";
      const stops = Array.from(panel().querySelectorAll<HTMLElement>(
         "button:not([disabled]), input, [tabindex=\"0\"]")).map(name);
      expect(stops).toEqual(["prev", "next", "quick", "grid", "clear", "start", "end", "cancel",
                             "apply"]);
   });

   it("F2 the grid: arrows move a day or a week, Enter picks, arrowing after the first pick previews", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      expect(document.activeElement).toBe(cell("2024-09-17"));
      key(document.activeElement, "ArrowLeft");
      await settle();
      expect(document.activeElement).toBe(cell("2024-09-16"));
      key(document.activeElement, "ArrowUp");
      await settle();
      expect(document.activeElement).toBe(cell("2024-09-09"));
      key(document.activeElement, "Enter");
      await settle();
      key(document.activeElement, "ArrowRight");
      await settle();
      expect(cell("2024-09-10").classList).toContain("dfp-cell--preview-end");
      key(document.activeElement, "Enter");
      await settle();
      expect((q("[data-role=start]") as HTMLInputElement).value).toBe("Sep 9, 2024");
      expect((q("[data-role=end]") as HTMLInputElement).value).toBe("Sep 10, 2024");
   });

   it("F2 Page Down moves a month and the new month is announced in a polite live region", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      key(document.activeElement, "PageDown");
      await settle();
      expect(document.activeElement.getAttribute("data-day")).toBe("2024-10-17");
      key(document.activeElement, "PageDown");
      await settle();
      key(document.activeElement, "PageDown");
      await settle();
      expect(q(".dfp-title").textContent).toBe("November 2024");
      expect(q(".dfp-sr").getAttribute("aria-live")).toBe("polite");
      expect(q(".dfp-sr").textContent).toBe("December 2024");
   });

   it("F4 the grid has full-date names, aria-selected on picked days and aria-current on today", async () => {
      await create({selectedStart: "2024-09-03", selectedEnd: "2024-09-09"});
      click(box());
      await settle();
      expect(cell("2024-09-03").getAttribute("aria-label")).toBe("Tuesday, September 3, 2024");
      expect(cell("2024-09-03").getAttribute("aria-selected")).toBe("true");
      expect(cell("2024-09-06").getAttribute("aria-selected")).toBe("true");
      expect(cell("2024-09-12").getAttribute("aria-selected")).toBe("false");
      expect(cell("2024-09-17").getAttribute("aria-current")).toBe("date");
      expect(cell("2024-09-16").getAttribute("aria-current")).toBeNull();
      expect(panel().querySelectorAll("[role=grid]").length).toBe(2);
      expect(panel().querySelectorAll("[tabindex=\"0\"][role=gridcell]").length).toBe(1);
   });

   it("C8 caps, band and the begin and end halves are marked", async () => {
      await create({selectedStart: "2024-09-03", selectedEnd: "2024-09-09"});
      click(box());
      await settle();
      expect(cell("2024-09-03").classList).toContain("dfp-cell--cap");
      expect(cell("2024-09-03").classList).toContain("dfp-cell--band-start");
      expect(cell("2024-09-09").classList).toContain("dfp-cell--cap");
      expect(cell("2024-09-09").classList).toContain("dfp-cell--band-end");
      expect(cell("2024-09-05").classList).toContain("dfp-cell--band");
      expect(cell("2024-09-05").classList).not.toContain("dfp-cell--cap");
      expect(cell("2024-09-12").classList).not.toContain("dfp-cell--band");
      expect(cell("2024-09-17").classList).toContain("dfp-cell--today");
   });

   it("F4 the quick ranges are a listbox with aria-selected; Up and Down move, Enter picks", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      const list = q("[role=listbox]");
      expect(list.querySelectorAll("[role=option]").length).toBe(QUICK.length + 1);
      expect(list.querySelectorAll("[tabindex=\"0\"]").length).toBe(1);
      const first = q("[data-quick=today]");
      first.focus();
      key(first, "ArrowDown");
      await settle();
      expect(document.activeElement).toBe(q("[data-quick=yesterday]"));
      key(document.activeElement, "End");
      await settle();
      expect(document.activeElement).toBe(q("[data-quick=custom]"));
      key(document.activeElement, "Home");
      await settle();
      key(document.activeElement, "Enter");
      await settle();
      expect(q("[data-quick=today]").getAttribute("aria-selected")).toBe("true");
   });

   it("H3 the previous and next arrows stay enabled after a range is picked", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      click(cell("2024-09-03"));
      click(cell("2024-09-09"));
      await settle();
      expect((q(".dfp-arrow--prev") as HTMLButtonElement).disabled).toBe(false);
      expect((q(".dfp-arrow--next") as HTMLButtonElement).disabled).toBe(false);
      click(q(".dfp-arrow--prev"));
      await settle();
      expect(q(".dfp-title").textContent).toBe("August 2024");
   });

   it("H3 the arrows are disabled only when no month exists before Min or after Max", async () => {
      await create({range: {minYear: 2024, minMonth: 8, minDay: 5, maxYear: 2024, maxMonth: 9,
                            maxDay: 20}});
      click(box());
      await settle();
      expect((q(".dfp-arrow--prev") as HTMLButtonElement).disabled).toBe(true);
      expect((q(".dfp-arrow--next") as HTMLButtonElement).disabled).toBe(true);
   });

   it("C4 the month heading is plain text: no button, no tab stop", async () => {
      await create();
      click(box());
      await settle();
      const title = q(".dfp-title");
      expect(title.tagName).toBe("SPAN");
      expect(title.hasAttribute("tabindex")).toBe(false);
      expect(title.getAttribute("role")).toBeNull();
   });

   it("C10 Apply reads the word Apply; Clear and Cancel are text buttons", async () => {
      await create({submitOnChange: false});
      click(box());
      await settle();
      expect(q(".dfp-apply").textContent).toBe(T("Apply"));
      expect(q(".dfp-cancel").textContent).toBe(T("Cancel"));
      expect(q(".dfp-clear").textContent).toBe(T("Clear"));
   });

   it("C10 the one-month layout moves the buttons to a second row", async () => {
      Object.defineProperty(window, "innerWidth", {configurable: true, value: 500});
      await create({submitOnChange: false});
      click(box());
      await settle();
      expect(panel().querySelectorAll(".dfp-month").length).toBe(1);
      expect(panel().style.width).toBe("380px");
      expect(q(".dfp-row--buttons .dfp-apply")).not.toBeNull();
   });

   it("C2 a phone viewport gets the chips and the viewport minus 16px", async () => {
      Object.defineProperty(window, "innerWidth", {configurable: true, value: 360});
      await create({submitOnChange: false});
      click(box());
      await settle();
      expect(q(".dfp-qr--chips")).not.toBeNull();
      expect(q("[role=listbox]").getAttribute("aria-orientation")).toBe("horizontal");
      expect(panel().style.width).toBe("344px");
   });

   it("G10 the Composer canvas (not interactive) draws the box and never opens the panel", async () => {
      await create();
      component.interactive = false;
      fixture.detectChanges();
      click(box());
      await settle();
      expect(panel()).toBeNull();
   });

   it("B3a the dark default card tint is not the box fill; an author colour is", async () => {
      await create({vizDark: true, objectFormat: {width: 300, height: 26, background: "rgba(170,170,170,0.15)"}});
      expect(component.authorSurface).toBeNull();
      component.model.objectFormat.background = "rgba(170, 170, 170, 0.15)";
      expect(component.authorSurface).toBeNull();
      component.model.objectFormat.background = "rgba(10,20,30,1)";
      expect(component.authorSurface).toBe("rgba(10,20,30,1)");
      component.model.objectFormat.background = null;
      expect(component.authorSurface).toBeNull();
   });
});

describe("DateFieldComponent editing one end of a range", () => {
   let fixture: ComponentFixture<DateFieldComponent>;
   let commits: DateFieldCommit[];

   const settle = async () => {
      await new Promise(r => setTimeout(r, 30));
      TestBed.inject(ApplicationRef).tick();
      fixture.detectChanges();
   };

   const open = async (over: any = {}) => {
      fixture = TestBed.createComponent(DateFieldComponent);
      fixture.componentInstance.model = makeModel(
         {selectedStart: "2024-09-03", selectedEnd: "2024-09-09", ...over});
      commits = [];
      fixture.componentInstance.commit.subscribe(c => commits.push(c));
      fixture.detectChanges();
      document.body.appendChild(fixture.nativeElement);
      await settle();
      (fixture.nativeElement.querySelector(".df-box") as HTMLElement).click();
      await settle();
   };

   const q = (sel: string) => document.querySelector("date-field-panel " + sel) as HTMLElement;
   const input = (role: string) => q("[data-role=\"" + role + "\"]") as HTMLInputElement;
   const day = (iso: string) => q("[data-day=\"" + iso + "\"]:not(.dfp-cell--outside)");

   const pickFrom = async (role: "start" | "end" | null, iso: string) => {
      if(role) {
         input(role).focus();
      }

      day(iso).focus();
      day(iso).click();
      await settle();
   };

   beforeEach(async () => {
      await TestBed.configureTestingModule({imports: [DateFieldComponent]}).compileComponents();
   });

   afterEach(() => {
      fixture.destroy();
      fixture.nativeElement.remove();
   });

   it("commits the new end with the old start on one click", async () => {
      await open();
      await pickFrom("end", "2024-09-12");
      expect(commits.map(c => c.value)).toEqual(
         [{start: "2024-09-03", end: "2024-09-12", token: null}]);
   });

   it("commits the new start with the old end on one click", async () => {
      await open();
      await pickFrom("start", "2024-09-05");
      expect(commits.map(c => c.value)).toEqual(
         [{start: "2024-09-05", end: "2024-09-09", token: null}]);
   });

   it("starts a new range when no input was entered", async () => {
      await open();
      await pickFrom(null, "2024-09-12");
      expect(commits.length).toBe(0);
      expect(input("start").value).not.toBe("");
      expect(input("end").value).toBe("");
      expect(q(".dfp-input--active")).toBeNull();
   });

   it("moves to the cleared input and keeps it marked", async () => {
      await open();
      await pickFrom("start", "2024-09-12");
      expect(commits.length).toBe(0);
      expect(input("end").value).toBe("");
      expect(input("end").classList).toContain("dfp-input--active");
      await pickFrom(null, "2024-09-14");
      expect(commits.map(c => c.value)).toEqual(
         [{start: "2024-09-12", end: "2024-09-14", token: null}]);
   });

   for(const enter of [false, true]) {
      it("keeps a typed start when the end is then clicked" + (enter ? " after Enter" : ""),
         async () =>
      {
         await open({selectedStart: null, selectedEnd: null});
         const start = input("start");
         start.focus();
         start.value = "2024-09-03";
         start.dispatchEvent(new Event("input", {bubbles: true}));

         if(enter) {
            start.dispatchEvent(new KeyboardEvent("keydown", {key: "Enter", bubbles: true}));
         }

         await pickFrom(null, "2024-09-09");
         expect(commits.map(c => c.value)).toEqual(
            [{start: "2024-09-03", end: "2024-09-09", token: null}]);
      });
   }

   it("with Submit on Change off keeps the panel open for Apply", async () => {
      await open({submitOnChange: false});
      await pickFrom("end", "2024-09-12");
      expect(commits.length).toBe(0);
      expect(input("end").classList).toContain("dfp-input--active");
      expect((q(".dfp-apply") as HTMLButtonElement).disabled).toBe(false);
   });
});

describe("DateFieldComponent quick ranges (Bug #85489)", () => {
   const BUILT_INS = ["today", "yesterday", "last7days", "last28days", "last30days", "thisMonth",
      "lastMonth", "thisQuarter", "lastQuarter", "thisFiscalQuarter", "lastFiscalQuarter",
      "thisYear", "thisFiscalYear", "lastFiscalYear", "allTime"];
   const ENTRY = "Last 90 days";
   let fixture: ComponentFixture<DateFieldComponent>;
   let component: DateFieldComponent;

   const settle = async () => {
      await new Promise(r => setTimeout(r, 30));
      TestBed.inject(ApplicationRef).tick();
      fixture.detectChanges();
   };

   const create = async (over: any = {}) => {
      const ranges = [...BUILT_INS, ENTRY].map(id => ({
         id, label: id, from: "2024-09-01", to: "2024-09-17", live: id !== "allTime"
      }));
      fixture = TestBed.createComponent(DateFieldComponent);
      component = fixture.componentInstance;
      component.model = makeModel({
         quickRangeBuiltIns: BUILT_INS, quickRanges: ranges,
         objectFormat: {width: 500, height: 26, top: 0, left: 0}, ...over
      });
      fixture.detectChanges();
      document.body.appendChild(fixture.nativeElement);
      await settle();
   };

   const box = () => fixture.nativeElement.querySelector(".df-box") as HTMLElement;
   const panel = () => document.querySelector("date-field-panel") as HTMLElement;
   const open = async () => {
      box().click();
      await settle();
   };
   const rows = () => Array.from(panel().querySelectorAll(".dfp-qr-item")) as HTMLElement[];
   const row = (key: string) => panel().querySelector("[data-quick=\"" + key + "\"]") as HTMLElement;

   beforeEach(async () => {
      await TestBed.configureTestingModule({imports: [DateFieldComponent]}).compileComponents();
   });

   afterEach(() => {
      component?.closePanel();
      fixture?.destroy();
      document.querySelectorAll("date-field-panel, .fixed-dropdown").forEach(e => e.remove());
   });

   it("J1a K1a fifteen built-ins in order, then the designer entry, then Custom range", async () => {
      await create();
      await open();
      const keys = rows().map(r => r.getAttribute("data-quick"));
      expect(keys).toEqual([...BUILT_INS, "entry-0", "custom"]);
      expect(row("entry-0").textContent.trim()).toBe(ENTRY);
      expect(rows().some(r => r.getAttribute("aria-disabled") === "true")).toBe(false);
   });

   it("J8c Custom range is pinned outside the rows that scroll", async () => {
      await create();
      await open();
      const scroll = panel().querySelector(".dfp-qr-scroll");
      expect(scroll.querySelectorAll(".dfp-qr-item").length).toBe(16);
      expect(scroll.contains(row("custom"))).toBe(false);
      expect(panel().querySelector("[role=listbox]").contains(row("custom"))).toBe(true);
   });

   it("D3 End goes to Custom range and Home to the first row", async () => {
      await create();
      await open();
      const list = panel().querySelector("[role=listbox]");
      const press = (k: string) => list.dispatchEvent(
         new KeyboardEvent("keydown", {key: k, bubbles: true, cancelable: true}));
      press("End");
      await settle();
      expect(document.activeElement).toBe(row("custom"));
      press("Home");
      await settle();
      expect(document.activeElement).toBe(row("today"));
   });

   it("J1a a pressed row is not scrolled on focus, a keyboard focused one is", async () => {
      const scroll = vi.spyOn(DateFieldPanelComponent.prototype, "scrollRowIntoView");

      try {
         await create();
         await open();
         const press = (type: string, el: Element) =>
            el.dispatchEvent(new MouseEvent(type, {bubbles: true}));
         scroll.mockClear();

         // the browser focuses the row between mousedown and mouseup; touch emits the same
         press("mousedown", row("lastMonth"));
         row("lastMonth").focus();
         press("mouseup", row("lastMonth"));
         expect(scroll).not.toHaveBeenCalled();

         row("thisMonth").focus();
         expect(scroll).toHaveBeenLastCalledWith("thisMonth");

         // a press on the focused row brings no focus event and must not outlast the release
         scroll.mockClear();
         press("mousedown", row("thisMonth"));
         press("mouseup", row("thisMonth"));
         row("today").focus();
         expect(scroll).toHaveBeenLastCalledWith("today");
      }
      finally {
         scroll.mockRestore();
      }
   });

   it("D4 a designer row has its full label as tooltip, a built-in row has none", async () => {
      await create();
      await open();
      expect(row("entry-0").getAttribute("title")).toBe(ENTRY);
      expect(row("today").getAttribute("title")).toBeNull();
   });

   it("J7a K4o All time and a fixed-day entry show no pill, description or note", async () => {
      for(const token of ["allTime", "FY23"]) {
         await create({
            quickRangeToken: token, selectedStart: "2024-09-01", selectedEnd: "2024-09-17",
            quickRanges: [{id: token, label: token, from: "2024-09-01", to: "2024-09-17",
                           live: false}]
         });
         expect(box().querySelector(".df-pill")).toBeNull();
         expect(box().getAttribute("aria-description")).toBeNull();
         await open();
         expect(panel().querySelector(".dfp-live-note")).toBeNull();
         component.closePanel();
         fixture.destroy();
         document.querySelectorAll("date-field-panel, .fixed-dropdown").forEach(e => e.remove());
      }
   });

   it("D1 a focused quick range row is above the fades and the thumb", async () => {
      await create();
      await open();
      const css = Array.from(document.querySelectorAll("style")).map(s => s.textContent).join("");
      // the z-index of every rule whose selector matches
      const z = (selector: RegExp) => Array.from(css.matchAll(/([^{}]+)\{([^}]*)\}/g))
         .filter(rule => rule[1].split(",").some(s => selector.test(s.trim())))
         .map(rule => /z-index:\s*(\d+)/.exec(rule[2])?.[1])
         .filter(value => value != null)
         .map(Number);
      const focused = z(/\.dfp-qr-item(\[[^\]]*\])?:focus-visible$/);

      expect(focused.length).toBe(1);
      expect(focused[0]).toBeGreaterThan(Math.max(...z(/\.dfp-qr-fade(\[[^\]]*\])?$/)));
      expect(focused[0]).toBeGreaterThan(Math.max(...z(/\.dfp-qr-thumb(\[[^\]]*\])?$/)));
   });

   it("J7b K1c a relative designer entry is live", async () => {
      await create({quickRangeToken: ENTRY, selectedStart: "2024-09-01",
                    selectedEnd: "2024-09-17"});
      expect(box().getAttribute("aria-description")).not.toBeNull();
      await open();
      expect(panel().querySelector(".dfp-live-note")).not.toBeNull();
   });
});
