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
 * The calendar property dialog for the Date field (Bug #85437): criteria A1 (Control, Mode and
 * Quick ranges, Show as hidden for a Date field), G4 (save payload, a Mode change never changes
 * the size, the minimum size of the size fields).
 */
import { NgTemplateOutlet } from "@angular/common";
import { EventEmitter, NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule, UntypedFormControl, UntypedFormGroup, Validators } from "@angular/forms";
import { CalendarAdvancedPane } from "./calendar-advanced-pane.component";
import { CalendarPropertyDialog } from "./calendar-property-dialog.component";
import { SizePositionPane } from "../../../vsobjects/dialog/size-position-pane.component";
import { CalendarAdvancedPaneModel } from "../../data/vs/calendar-advanced-pane-model";

const ALL_EIGHT = ["today", "yesterday", "last7days", "last28days", "last30days", "thisMonth",
                   "lastMonth", "thisYear"];

function paneModel(over: Partial<CalendarAdvancedPaneModel> = {}): CalendarAdvancedPaneModel {
   return {
      showType: 2, viewMode: 2, yearView: false, daySelection: true, singleSelection: false,
      submitOnChange: true,
      min: {value: "", type: "VALUE"} as any, max: {value: "", type: "VALUE"} as any,
      dateControl: "field", quickRangeBuiltIns: [...ALL_EIGHT], defaultQuickRange: null,
      ...over
   };
}

describe("Calendar advanced pane for the Date field", () => {
   let fixture: ComponentFixture<CalendarAdvancedPane>;
   let pane: CalendarAdvancedPane;

   function create(model: CalendarAdvancedPaneModel) {
      TestBed.configureTestingModule({imports: [CalendarAdvancedPane]});
      TestBed.overrideComponent(CalendarAdvancedPane, {
         set: {imports: [FormsModule], schemas: [NO_ERRORS_SCHEMA]}
      });
      fixture = TestBed.createComponent(CalendarAdvancedPane);
      pane = fixture.componentInstance;
      pane.model = model;
      pane.form = new UntypedFormGroup({});
      fixture.detectChanges();
   }

   const el = (): HTMLElement => fixture.nativeElement;
   const text = () => el().textContent;
   const has = (id: string) => !!el().querySelector("#" + id);

   async function refresh() {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
   }

   it("A1 shows Control, Mode and Quick ranges, and no Show as or Classic-only settings", async () => {
      create(paneModel());
      await refresh();
      expect(has("control-field")).toBe(true);
      expect(has("control-classic")).toBe(true);
      expect(has("mode-single")).toBe(true);
      expect(has("mode-range")).toBe(true);
      expect(has("quick-ranges")).toBe(true);
      // Show as, View Mode, Calendar Type, week selection and multi-select are Classic only
      expect(has("calendar")).toBe(false);
      expect(has("dropdown")).toBe(false);
      expect(has("simpleview")).toBe(false);
      expect(has("monthly")).toBe(false);
      expect(has("yearly")).toBe(false);
      expect(has("single")).toBe(false);
      expect(has("day")).toBe(false);
   });

   it("A1 Submit on Change, Min and Max stay shown and active in both modes", async () => {
      create(paneModel({viewMode: 2}));
      await refresh();
      const submit = el().querySelector("#submit") as HTMLInputElement;
      expect(submit).toBeTruthy();
      expect(submit.disabled).toBe(false);
      expect(el().querySelectorAll("dynamic-value-editor").length).toBe(2);

      pane.changeViewMode(1);
      await refresh();
      expect((el().querySelector("#submit") as HTMLInputElement).disabled).toBe(false);
   });

   it("A1 a Date range never forces Submit on Change off", () => {
      create(paneModel({viewMode: 1, submitOnChange: true}));
      pane.changeViewMode(2);
      expect(pane.model.viewMode).toBe(2);
      expect(pane.model.submitOnChange).toBe(true);
   });

   it("A1 the Classic calendar keeps its Show as and View Mode controls and its rule", async () => {
      create(paneModel({dateControl: "classic", viewMode: 1}));
      await refresh();
      expect(has("calendar")).toBe(true);
      expect(has("dropdown")).toBe(true);
      expect(has("simpleview")).toBe(true);
      expect(has("yearly")).toBe(true);
      expect(has("single")).toBe(true);
      expect(has("day")).toBe(true);
      expect(has("mode-single")).toBe(false);
      expect(has("quick-ranges")).toBe(false);
      pane.changeViewMode(2);
      expect(pane.model.submitOnChange).toBe(false);
   });

   it("A1 the quick range controls show only for Date range with Quick ranges on", async () => {
      create(paneModel({viewMode: 1}));
      await refresh();
      expect(has("quick-ranges")).toBe(false);
      expect(has("default-quick-range")).toBe(false);

      pane.model.viewMode = 2;
      await refresh();
      expect(has("quick-ranges")).toBe(true);
      expect(has("quick-range-today")).toBe(true);
      expect(has("quick-range-thisYear")).toBe(true);
      expect(has("default-quick-range")).toBe(true);

      pane.setQuickRangesOn(false);
      await refresh();
      expect(has("quick-ranges")).toBe(true);
      expect(has("quick-range-today")).toBe(false);
      expect(has("default-quick-range")).toBe(false);
   });

   it("A1 the stored quick range values are kept while the controls are hidden", async () => {
      create(paneModel({viewMode: 2, quickRangeBuiltIns: ["today", "last7days"],
                        defaultQuickRange: "last7days"}));
      pane.changeViewMode(1);
      await refresh();
      expect(pane.model.quickRangeBuiltIns).toEqual(["today", "last7days"]);
      expect(pane.model.defaultQuickRange).toBe("last7days");
      pane.changeViewMode(2);
      expect(pane.model.quickRangeBuiltIns).toEqual(["today", "last7days"]);
      expect(pane.model.defaultQuickRange).toBe("last7days");
   });

   it("G4 the master switch off stores an empty list, on restores the previous list", () => {
      create(paneModel({quickRangeBuiltIns: ["yesterday", "thisYear"], defaultQuickRange: "thisYear"}));
      pane.setQuickRangesOn(false);
      expect(pane.model.quickRangeBuiltIns).toEqual([]);
      expect(pane.model.defaultQuickRange).toBeNull();
      pane.setQuickRangesOn(true);
      expect(pane.model.quickRangeBuiltIns).toEqual(["yesterday", "thisYear"]);
   });

   it("G4 a switch per built-in keeps display order, and switching the default off clears it", () => {
      create(paneModel({defaultQuickRange: "last30days"}));
      pane.setBuiltIn("last28days", false);
      expect(pane.model.quickRangeBuiltIns).toEqual(
         ["today", "yesterday", "last7days", "last30days", "thisMonth", "lastMonth", "thisYear"]);
      pane.setBuiltIn("last28days", true);
      expect(pane.model.quickRangeBuiltIns).toEqual(ALL_EIGHT);
      pane.setBuiltIn("last30days", false);
      expect(pane.model.defaultQuickRange).toBeNull();
   });

   it("G4 the Default quick range choice is None or a built-in that is on", async () => {
      create(paneModel({quickRangeBuiltIns: ["today", "thisMonth"]}));
      await refresh();
      const options = Array.from(el().querySelectorAll("#default-quick-range option"))
         .map(o => (o as HTMLOptionElement).value);
      expect(options).toEqual(["", "today", "thisMonth"]);
      pane.changeDefaultQuickRange("thisMonth");
      expect(pane.model.defaultQuickRange).toBe("thisMonth");
      pane.changeDefaultQuickRange("");
      expect(pane.model.defaultQuickRange).toBeNull();
   });

   it("A1 switching Control changes the kind only, never the Show as value", () => {
      create(paneModel({dateControl: "field", showType: 1}));
      const kinds: string[] = [];
      pane.control.subscribe(k => kinds.push(k));
      pane.changeControl("classic");
      pane.changeControl("field");
      expect(kinds).toEqual(["classic", "field"]);
      expect(pane.model.showType).toBe(1);
   });
});

describe("Calendar advanced pane fiscal year and designer entries (Bug #85489)", () => {
   let fixture: ComponentFixture<CalendarAdvancedPane>;
   let pane: CalendarAdvancedPane;

   async function create(over: Partial<CalendarAdvancedPaneModel> = {}) {
      TestBed.configureTestingModule({imports: [CalendarAdvancedPane]});
      TestBed.overrideComponent(CalendarAdvancedPane, {
         set: {imports: [FormsModule, NgTemplateOutlet], schemas: [NO_ERRORS_SCHEMA]}
      });
      fixture = TestBed.createComponent(CalendarAdvancedPane);
      pane = fixture.componentInstance;
      pane.model = paneModel({today: "2024-09-17", firstDayOfWeek: 0, fiscalYearStartMonth: 1,
                              fiscalYearStartDay: 1, quickRangeEntries: [], ...over});
      pane.form = new UntypedFormGroup({});
      await refresh();
   }

   const el = (): HTMLElement => fixture.nativeElement;
   const options = (id: string) => el().querySelectorAll("#" + id + " option").length;

   async function refresh() {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
   }

   const entry = (label: string) => ({
      label, from: {anchor: "today", offset: -90, unit: "day"},
      to: {anchor: "today", offset: -1, unit: "day"}
   });

   it("J6a J6b twelve months, days of the month, February to 28, a large day is lowered", async () => {
      await create({fiscalYearStartDay: 31});
      expect(options("fiscal-month")).toBe(12);
      expect(options("fiscal-day")).toBe(31);
      pane.changeFiscalMonth(4);
      await refresh();
      expect(pane.model.fiscalYearStartDay).toBe(30);
      expect(options("fiscal-day")).toBe(30);
      pane.changeFiscalMonth(2);
      await refresh();
      expect(pane.model.fiscalYearStartDay).toBe(28);
      expect(options("fiscal-day")).toBe(28);
   });

   it("D7 the fiscal rows and the entry editor show only for a Date range with Quick ranges on",
      async () =>
   {
      await create({quickRangeEntries: [entry("A")]});
      expect(el().querySelector("#fiscal-month")).not.toBeNull();
      expect(el().querySelectorAll(".quick-range-entry").length).toBe(1);
      pane.setQuickRangesOn(false);
      await refresh();
      expect(el().querySelector("#fiscal-month")).toBeNull();
      expect(el().querySelector(".quick-range-entry")).toBeNull();
      expect(pane.model.quickRangeEntries.length).toBe(1);
   });

   it("D8 D9 entries are added, reordered and removed", async () => {
      await create({quickRangeEntries: [entry("A"), entry("B")]});
      pane.moveEntry(0, 1);
      expect(pane.model.quickRangeEntries.map(e => e.label)).toEqual(["B", "A"]);
      pane.addEntry();
      expect(pane.model.quickRangeEntries.length).toBe(3);
      pane.removeEntry(0);
      expect(pane.model.quickRangeEntries.map(e => e.label)).toEqual(["A", ""]);
   });

   it("K3a K4a a bad entry is invalid until it is fixed or the editor is hidden", async () => {
      await create({quickRangeEntries: [entry("A")]});
      const control = () => pane.form.get("quickRangeEntries");
      expect(control().valid).toBe(true);
      pane.changeLabel(pane.model.quickRangeEntries[0], "Today");
      expect(control().valid).toBe(false);
      pane.changeLabel(pane.model.quickRangeEntries[0], "A");
      pane.changeOffset(pane.model.quickRangeEntries[0].to, -100);
      expect(control().valid).toBe(false);
      await refresh();
      expect(el().querySelector(".quick-range-error").textContent)
         .toContain("_#(js:From must not be after To.)");
      pane.changeViewMode(1);
      expect(control().valid).toBe(true);
   });

   it("K4b renaming or removing the Default entry sets the default to None and says so", async () => {
      await create({quickRangeEntries: [entry("A"), entry("B")], defaultQuickRange: "A"});
      pane.changeLabel(pane.model.quickRangeEntries[0], "C");
      await refresh();
      expect(pane.model.defaultQuickRange).toBeNull();
      expect(el().textContent).toContain("_#(The default quick range was set to None.)");
      pane.changeDefaultQuickRange("B");
      pane.removeEntry(1);
      expect(pane.model.defaultQuickRange).toBeNull();
   });

   // 17 Sep 2024 is a Tuesday: start of week + 3 days is after today
   const reversed = (label: string) => ({
      label, from: {anchor: "startOfWeek", offset: 3, unit: "day"},
      to: {anchor: "today", offset: 0, unit: "day"}
   });

   it("K3c a stored entry that is only reversed today blocks nothing until it is edited",
      async () =>
   {
      await create({quickRangeEntries: [reversed("Late week")], defaultQuickRange: "Late week"});
      const control = () => pane.form.get("quickRangeEntries");
      pane.validateEntries();
      expect(control().valid).toBe(true);
      expect(pane.model.defaultQuickRange).toBe("Late week");
      expect(el().querySelector(".quick-range-error")).not.toBeNull();

      // the pane is created again on every visit of the tab
      pane.changeOffset(pane.model.quickRangeEntries[0].from, 4);
      expect(control().errors.quickRangeEntries)
         .toBe("Late week: _#(js:From must not be after To.)");
      fixture.destroy();
      const again = TestBed.createComponent(CalendarAdvancedPane);
      again.componentInstance.model = pane.model;
      again.componentInstance.form = new UntypedFormGroup({});
      again.detectChanges();
      expect(again.componentInstance.form.get("quickRangeEntries").valid).toBe(false);

      again.componentInstance.changeOffset(pane.model.quickRangeEntries[0].from, 3);
      expect(again.componentInstance.form.get("quickRangeEntries").valid).toBe(true);
   });

   it("K3a a new reversed entry is refused", async () => {
      await create();
      pane.addEntry();
      const added = pane.model.quickRangeEntries[0];
      pane.changeLabel(added, "New");
      pane.changeAnchor(added.from, "startOfWeek");
      pane.changeOffset(added.from, 3);
      expect(pane.form.get("quickRangeEntries").valid).toBe(false);
   });

   it("K4b another entry typed through the default's label leaves the default", async () => {
      await create({quickRangeEntries: [entry("Last 90 days"), entry("Last 9")],
                    defaultQuickRange: "Last 90 days"});
      const second = pane.model.quickRangeEntries[1];

      for(const label of ["Last 90 days", "Last 90 days (fiscal)"]) {
         pane.changeLabel(second, label);
      }

      expect(pane.model.defaultQuickRange).toBe("Last 90 days");
      pane.removeEntry(1);
      expect(pane.model.defaultQuickRange).toBe("Last 90 days");
      pane.removeEntry(0);
      expect(pane.model.defaultQuickRange).toBeNull();
   });

   it("K2 typing a new negative offset keeps the minus sign", async () => {
      await create({quickRangeEntries: [entry("A")]});
      const input = () => el().querySelector(".bound-offset") as HTMLInputElement;
      const type = async (value: string) => {
         input().value = value;
         input().dispatchEvent(new Event("input"));
         await refresh();
      };

      // a number input reports "" while only "-" is typed
      await type("");
      expect(input().value).toBe("");
      expect(pane.model.quickRangeEntries[0].from.offset).toBe(-90);
      await type("-30");
      expect(pane.model.quickRangeEntries[0].from.offset).toBe(-30);
      await type("");
      input().dispatchEvent(new Event("blur"));
      expect(input().value).toBe("-30");
   });

   it("K3 an offset the server would drop is refused in the dialog", async () => {
      await create({quickRangeEntries: [entry("A")]});
      pane.changeOffset(pane.model.quickRangeEntries[0].from, -100001);
      expect(pane.form.get("quickRangeEntries").errors.quickRangeEntries)
         .toBe("A: _#(js:The offset must be between -100000 and 100000.)");
      pane.changeOffset(pane.model.quickRangeEntries[0].from, -100000);
      expect(pane.form.get("quickRangeEntries").valid).toBe(true);
   });

   it("K2d choosing a week anchor resets a month unit to day", async () => {
      await create({quickRangeEntries: [entry("A")]});
      const from = pane.model.quickRangeEntries[0].from;
      from.unit = "month";
      pane.changeAnchor(from, "startOfWeek");
      expect(from.unit).toBe("day");
   });
});

describe("Calendar property dialog for the Date field", () => {
   function dialogWith(control: string, width = 300, height = 26): CalendarPropertyDialog {
      const dialog = Object.create(CalendarPropertyDialog.prototype) as CalendarPropertyDialog;
      dialog.model = {
         calendarGeneralPaneModel: {sizePositionPaneModel: {width, height}},
         calendarAdvancedPaneModel: paneModel({dateControl: control})
      } as any;
      return dialog;
   }

   it("K3a the footer says why OK and Apply are disabled", () => {
      const dialog = dialogWith("field");
      const advanced = new UntypedFormGroup({});
      const general = new UntypedFormGroup({});
      dialog.form = new UntypedFormGroup(
         {calendarGeneralPaneForm: general, calendarAdvancedPaneForm: advanced});
      expect(dialog.footerReason).toBe("");

      general.addControl("name", new UntypedFormControl("", Validators.required));
      expect(dialog.footerReason).toBe("_#(js:General tab: a value is not valid.)");

      advanced.addControl("minGreaterThankMax",
         new UntypedFormControl("", () => ({minGreaterThankMax: true})));
      expect(dialog.footerReason).toBe("_#(js:viewer.viewsheet.dateRange.maxMinWarning)");

      advanced.addControl("min", new UntypedFormControl("", () => ({isDate: true})));
      expect(dialog.footerReason).toBe("_#(js:date.common.dateValid)");

      advanced.addControl("quickRangeEntries",
         new UntypedFormControl("", () => ({quickRangeEntries: "A: bad"})));
      expect(dialog.footerReason).toBe("A: bad");
   });

   it("G4 a Mode change never changes the width or the height of a Date field", () => {
      const dialog = dialogWith("field", 300, 26);
      dialog.changeViewMode(2);
      dialog.changeViewMode(1);
      const size = dialog.model.calendarGeneralPaneModel.sizePositionPaneModel;
      expect(size.width).toBe(300);
      expect(size.height).toBe(26);
   });

   it("G4 Show as cannot change the height of a Date field", () => {
      const dialog = dialogWith("field", 300, 26);
      dialog.changeShowType(1);
      expect(dialog.model.calendarGeneralPaneModel.sizePositionPaneModel.height).toBe(26);
   });

   it("G4 the Classic calendar still doubles and halves on a view mode change", () => {
      const dialog = dialogWith("classic", 200, 180);
      dialog.changeViewMode(2);
      expect(dialog.model.calendarGeneralPaneModel.sizePositionPaneModel.width).toBe(400);
      dialog.changeViewMode(1);
      expect(dialog.model.calendarGeneralPaneModel.sizePositionPaneModel.width).toBe(200);
   });

   it("G4 the save payload carries kind, mode, the quick ranges that are on and the default", () => {
      const dialog = dialogWith("field");
      const advanced = dialog.model.calendarAdvancedPaneModel;
      advanced.viewMode = 2;
      advanced.quickRangeBuiltIns = ["today", "thisYear"];
      advanced.defaultQuickRange = "today";
      let payload: any = null;
      (dialog as any).trapService = {
         checkTrap: (info: any, ok: () => void) => ok()
      };
      (dialog as any).runtimeId = "rt";
      (dialog as any).onCommit = new EventEmitter<any>();
      (dialog as any).onCommit.subscribe((m: any) => payload = m);
      dialog.model.calendarGeneralPaneModel.generalPropPaneModel =
         {basicGeneralPaneModel: {name: "Calendar1"}} as any;
      (dialog as any).closing(false);
      const sent = payload.calendarAdvancedPaneModel;
      expect(sent.dateControl).toBe("field");
      expect(sent.viewMode).toBe(2);
      expect(sent.quickRangeBuiltIns).toEqual(["today", "thisYear"]);
      expect(sent.defaultQuickRange).toBe("today");
   });
});

describe("Size fields of a Date field (G4)", () => {
   function sizePane(width: number, height: number, minW: number, minH: number) {
      const sp = new SizePositionPane();
      sp.model = {top: 0, left: 0, width, height, container: false, locked: false,
                  titleHeight: 0, cellHeight: 0};
      sp.form = new UntypedFormGroup({});
      sp.minWidth = minW;
      sp.minHeight = minH;
      sp.ngOnInit();
      return sp;
   }

   it("G4 the dialog refuses a width below 120 and a height below the closed field height", () => {
      const sp = sizePane(300, 26, 120, 26);
      sp.form.controls["width"].setValue(119);
      sp.form.controls["height"].setValue(25);
      expect(sp.form.controls["width"].valid).toBe(false);
      expect(sp.form.controls["height"].valid).toBe(false);
      sp.form.controls["width"].setValue(120);
      sp.form.controls["height"].setValue(26);
      expect(sp.form.controls["width"].valid).toBe(true);
      expect(sp.form.controls["height"].valid).toBe(true);
   });

   it("G13 a stored height below the closed field height opens valid and is not changed", () => {
      const sp = sizePane(300, 20, 120, 26);
      expect(sp.form.controls["height"].value).toBe(20);
      expect(sp.form.controls["height"].valid).toBe(true);
      sp.form.controls["height"].setValue(22);
      expect(sp.form.controls["height"].valid).toBe(false);
   });

   it("G4 no minimum is applied when none is given (Classic)", () => {
      const sp = sizePane(300, 26, null, null);
      sp.form.controls["width"].setValue(5);
      sp.form.controls["height"].setValue(3);
      expect(sp.form.valid).toBe(true);
   });

   it("G4 the minimum follows a Control switch made while the dialog is open", () => {
      const sp = sizePane(100, 100, null, null);
      expect(sp.form.controls["width"].valid).toBe(true);
      sp.minWidth = 120;
      expect(sp.form.controls["width"].valid).toBe(true); // the stored width is left alone
      sp.form.controls["width"].setValue(110);
      expect(sp.form.controls["width"].valid).toBe(false);
      sp.minWidth = null;
      expect(sp.form.controls["width"].valid).toBe(true);
   });
});
