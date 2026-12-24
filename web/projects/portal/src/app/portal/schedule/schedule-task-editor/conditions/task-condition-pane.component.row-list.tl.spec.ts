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
 * Modern look of TaskConditionPane (Redmine #85302): the schedules list under the editor replaces the
 * "Multiple Schedules" button. Criteria ids (A1-A5, B6, C1-C5, D4, E1, N1) are in the test names.
 * Classic is covered by the existing display/interaction specs, plus the Classic block at the end.
 */
import { fireEvent, screen } from "@testing-library/angular";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TimeConditionType } from "../../../../../../../shared/schedule/model/time-condition-model";
import { ComponentTool } from "../../../../common/util/component-tool";
import {
   makeChainedCondition,
   makeDailyCondition,
   makeModel,
   makeWeeklyCondition,
   renderTaskConditionPane,
   resetMocks,
   UTC_TZ_OPTION,
} from "./task-condition-pane.test-helpers";

const TWO = () => makeModel({conditions: [makeDailyCondition(), makeWeeklyCondition()]});
const THREE = () => makeModel({
   conditions: [makeDailyCondition({label: "A"}), makeWeeklyCondition({label: "B"}),
                makeChainedCondition({label: "C"})]
});

function selects(): HTMLElement[] {
   return Array.from(document.querySelectorAll<HTMLElement>(".schedule-row-list__select"));
}

beforeEach(() => {
   resetMocks();
   document.body.classList.add("viz-shell");
});
afterEach(() => {
   document.body.classList.remove("viz-shell");
   vi.restoreAllMocks();
});

describe("TaskConditionPane, Modern look", () => {
   describe("one editor with a list under it (A1, A5)", () => {
      it("never shows the old list screen, whatever the number of schedules", async () => {
         const {comp} = await renderTaskConditionPane({model: THREE()});
         expect(comp.listView).toBe(false);
         expect(document.querySelector(".condition-edit-view")).not.toBeNull();
         expect(document.querySelector(".condition-edit-view__type-nav")).not.toBeNull();
      });

      it("has no Multiple Schedules button", async () => {
         await renderTaskConditionPane({model: THREE()});
         expect(screen.queryByRole("button", {name: /Multiple Schedules/})).toBeNull();
      });

      it("shows one row for one schedule and no delete button", async () => {
         await renderTaskConditionPane();
         expect(selects().length).toBe(1);
         expect(document.querySelector(".schedule-row-list__del")).toBeNull();
      });

      it("shows a row per schedule with a delete button on each", async () => {
         await renderTaskConditionPane({model: THREE()});
         expect(selects().length).toBe(3);
         expect(document.querySelectorAll(".schedule-row-list__del").length).toBe(3);
      });

      it("the editor and the list share one scroll region", async () => {
         await renderTaskConditionPane({model: TWO()});
         const scroll = document.querySelector(".condition-edit-view__scroll");
         expect(scroll.querySelector(".card")).not.toBeNull();
         expect(scroll.querySelector("schedule-row-list")).not.toBeNull();
         expect(scroll.parentElement.classList.contains("condition-edit-view")).toBe(true);
      });

      it("the footer is Close then Save; with Cancel for a new task: Close, Cancel, Save", async () => {
         const {comp, fixture} = await renderTaskConditionPane({model: TWO()});
         comp.newTask = true;
         fixture.detectChanges();
         const labels = Array.from(document.querySelectorAll(".condition-edit-view__footer button"))
            .map(b => b.textContent.trim());
         expect(labels).toEqual(["_#(Close)", "_#(Cancel)", "_#(Save)"]);
      });
   });

   describe("select (C1)", () => {
      it("a click loads that schedule into the editor and tells the parent", async () => {
         const {comp, fixture} = await renderTaskConditionPane({model: TWO()});
         const changed = vi.fn();
         comp.selectedIndexChange.subscribe(changed);
         selects()[1].click();
         fixture.detectChanges();
         expect(comp.selectedRow).toBe(1);
         expect(changed).toHaveBeenCalledWith(1);
         expect(selects()[1].getAttribute("aria-current")).toBe("true");
         expect(document.querySelector(".condition-edit-view__type-link.selected").textContent)
            .toContain("_#(js:Weekly)");
      });

      it("a click on the selected row does not re-emit", async () => {
         const {comp} = await renderTaskConditionPane({model: TWO()});
         const changed = vi.fn();
         comp.selectedIndexChange.subscribe(changed);
         selects()[0].click();
         expect(changed).not.toHaveBeenCalled();
      });

      it("the selected index of a new model is clamped to its last row (N1)", async () => {
         const {comp, fixture} = await renderTaskConditionPane({model: THREE()});
         comp.selectedIndex = 2;
         fixture.detectChanges();
         expect(comp.selectedRow).toBe(2);
         comp.model = makeModel();
         fixture.detectChanges();
         expect(comp.selectedRow).toBe(0);
         expect(selects().length).toBe(1);
      });
   });

   describe("Add (C2)", () => {
      it("appends a Weekly default, selects it, and does not copy the selected row", async () => {
         const model = makeModel({conditions: [makeDailyCondition({label: "Mine", interval: 5})]});
         const {comp, fixture} = await renderTaskConditionPane({model});
         const changed = vi.fn();
         comp.selectedIndexChange.subscribe(changed);
         (document.querySelector(".schedule-row-list__add") as HTMLElement).click();
         fixture.detectChanges();
         expect(model.conditions.length).toBe(2);
         const added: any = model.conditions[1];
         expect(added).not.toBe(model.conditions[0]);
         expect(added.type).toBe(TimeConditionType.EVERY_WEEK);
         expect(added.label).toBe("_#(js:New Condition)");
         expect(added.interval).not.toBe(5);
         expect(comp.selectedRow).toBe(1);
         expect(changed).toHaveBeenCalledWith(1);
         expect(selects().length).toBe(2);
      });

      it("moves focus to the selected type pill (D4)", async () => {
         await renderTaskConditionPane({model: TWO()});
         (document.querySelector(".schedule-row-list__add") as HTMLElement).click();
         expect(document.activeElement.classList.contains("condition-edit-view__type-link")).toBe(true);
         expect(document.activeElement.classList.contains("selected")).toBe(true);
      });

      it("adds twice without sharing an object between the new rows", async () => {
         const model = makeModel();
         await renderTaskConditionPane({model});
         const add = document.querySelector(".schedule-row-list__add") as HTMLElement;
         add.click();
         add.click();
         expect(model.conditions.length).toBe(3);
         expect(model.conditions[1]).not.toBe(model.conditions[2]);
      });
   });

   describe("Delete (C3)", () => {
      it("after confirming, removes the row; deleting the selected row selects the one now at its place", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const model = THREE();
         const {comp, fixture} = await renderTaskConditionPane({model});
         comp.selectCondition(1);
         const changed = vi.fn();
         comp.selectedIndexChange.subscribe(changed);
         comp.deleteConditionAt(1);
         await Promise.resolve();
         await Promise.resolve();
         fixture.detectChanges();
         expect(model.conditions.map(c => c.label)).toEqual(["A", "C"]);
         expect(comp.selectedRow).toBe(1);
         expect(changed).toHaveBeenCalledWith(1);
      });

      it("deleting the last selected row selects the previous one", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const model = THREE();
         const {comp} = await renderTaskConditionPane({model});
         comp.selectCondition(2);
         comp.deleteConditionAt(2);
         await Promise.resolve();
         await Promise.resolve();
         expect(comp.selectedRow).toBe(1);
         expect(model.conditions.length).toBe(2);
      });

      it("deleting a row above the selected one keeps the same schedule selected", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const model = THREE();
         const {comp} = await renderTaskConditionPane({model});
         comp.selectCondition(2);
         comp.deleteConditionAt(0);
         await Promise.resolve();
         await Promise.resolve();
         expect(comp.selectedRow).toBe(1);
         expect(model.conditions[comp.selectedRow].label).toBe("C");
      });

      it("never leaves a phantom row: deleting down to one row keeps exactly one", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const model = TWO();
         const {comp, fixture} = await renderTaskConditionPane({model});
         comp.deleteConditionAt(0);
         await Promise.resolve();
         await Promise.resolve();
         fixture.detectChanges();
         expect(model.conditions.length).toBe(1);
         expect(comp.condition).toBe(model.conditions[0]);
         expect(model.conditions.length).toBe(1);
         expect(document.querySelector(".schedule-row-list__del")).toBeNull();
      });

      it("cancelling the confirmation changes nothing and returns focus to that row's delete button", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("cancel");
         const model = THREE();
         const {comp, fixture} = await renderTaskConditionPane({model});
         comp.deleteConditionAt(1);
         await Promise.resolve();
         await Promise.resolve();
         fixture.detectChanges();
         expect(model.conditions.length).toBe(3);
         expect(document.activeElement).toBe(document.querySelectorAll(".schedule-row-list__del")[1]);
      });
   });

   describe("rework round 1 (C1a, C3c, DR14)", () => {
      it("C1a: a Daily row keeps its Every value when it is loaded back into the editor", async () => {
         const model = makeModel({conditions: [makeDailyCondition({interval: 3}), makeWeeklyCondition()]});
         const {comp, fixture} = await renderTaskConditionPane({model});
         expect(comp.form.get("interval").value).toBe(3);
         selects()[1].click();
         fixture.detectChanges();
         selects()[0].click();
         fixture.detectChanges();
         expect(comp.form.get("interval").value).toBe(3);
         expect((model.conditions[0] as any).interval).toBe(3);
         expect(comp.rowItems[0].summary.text).toContain("3");
      });

      it("C1a: weekly and hourly rows keep their stepper value on reselect", async () => {
         const model = makeModel({
            conditions: [makeWeeklyCondition({interval: 4}),
                         makeDailyCondition({type: TimeConditionType.EVERY_HOUR, hourlyInterval: 5,
                                             daysOfWeek: [1], interval: null})]
         });
         const {comp, fixture} = await renderTaskConditionPane({model});
         selects()[1].click();
         fixture.detectChanges();
         expect(comp.form.get("interval").value).toBe(5);
         selects()[0].click();
         fixture.detectChanges();
         expect(comp.form.get("interval").value).toBe(4);
      });

      it("C3c: deleting an unselected row above the selected one leaves focus on the select button of the " +
         "row at the deleted position, even when a closing dialog gives focus back later", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const model = THREE();
         const {comp, fixture} = await renderTaskConditionPane({model});
         comp.selectCondition(1);
         fixture.detectChanges();
         const window = document.createElement("ngb-modal-window");
         document.body.appendChild(window);
         const del = document.querySelectorAll<HTMLElement>(".schedule-row-list__del")[0];
         comp.deleteConditionAt(0);
         await Promise.resolve();
         await Promise.resolve();
         fixture.detectChanges();
         // the dialog's own focus restore, after the delete code ran
         del.focus();
         window.remove();
         await new Promise(resolve => setTimeout(resolve, 80));
         expect(comp.selectedRow).toBe(0);
         expect(document.activeElement).toBe(selects()[0]);
      });

      it("DR14: a stored zone without a label shows the label of the zone options in the row", async () => {
         const model = makeModel({
            conditions: [makeDailyCondition({timeZone: "America/New_York", timeZoneLabel: null}),
                         makeWeeklyCondition()]
         });
         const {comp} = await renderTaskConditionPane({
            model,
            timeZoneOptions: [UTC_TZ_OPTION,
               {timeZoneId: "America/New_York", label: "Eastern Standard Time", hourOffset: "-05:00",
                minuteOffset: 0}]
         });
         expect(comp.rowItems[0].summary.text).toContain("Eastern Standard Time");
         expect(comp.rowItems[0].summary.text).not.toContain("America/New_York");
      });

      it("C11 / NA-H: clicking the Hourly pill on a new task's Daily row does not flag the row while the form is valid", async () => {
         const model = makeModel({conditions: [makeDailyCondition({hour: 1, minute: 30})]});
         const {comp, fixture} = await renderTaskConditionPane({
            model,
            timeRanges: [{name: "Overnight", startTime: "00:00:00", endTime: "06:00:00", defaultRange: true} as any]
         });
         comp.newTask = true;
         fixture.detectChanges();
         const pill = Array.from(document.querySelectorAll<HTMLElement>(".condition-edit-view__type-link"))
            .find(e => e.textContent.includes("_#(js:Hourly)"));
         pill.click();
         fixture.detectChanges();
         await fixture.whenStable();
         await new Promise(resolve => setTimeout(resolve, 50));
         fixture.detectChanges();
         expect(comp.form.valid).toBe(true);
         expect(comp.rowItems[0].attention).toBe(false);
         expect(comp.clearedStartTimes.has(model.conditions[0] as any)).toBe(false);
         expect(document.querySelector(".schedule-row-list__status")).toBeNull();
         expect((document.querySelector(".save_button_id") as HTMLButtonElement).disabled).toBe(false);
      });

      it("C11 / NA-H: the row stops reading Needs attention when the form turns valid without a change-detection pass", async () => {
         const model = makeModel({conditions: [makeDailyCondition({interval: 2})]});
         const {comp, fixture} = await renderTaskConditionPane({model});
         const interval = comp.form.get("interval");
         interval.setValue(0);
         fixture.detectChanges();
         expect(comp.form.valid).toBe(false);
         expect(document.querySelector(".schedule-row-list__status")).not.toBeNull();
         // the control settles later, outside any pass (no fixture.detectChanges here)
         interval.setValue(2);
         await Promise.resolve();
         await Promise.resolve();
         expect(comp.form.valid).toBe(true);
         expect(document.querySelector(".schedule-row-list__status")).toBeNull();
      });

      it("DR14: the zone stays in the row after a pill switch", async () => {
         const model = makeModel({
            conditions: [makeDailyCondition({timeZone: "America/New_York", timeZoneLabel: "Eastern Standard Time"}),
                         makeWeeklyCondition()]
         });
         const {comp} = await renderTaskConditionPane({model});
         comp.changeConditionType({value: TimeConditionType.EVERY_HOUR});
         expect(comp.rowItems[0].summary.text).toContain("Eastern Standard Time");
         expect((model.conditions[0] as any).timeZone).toBe("America/New_York");
      });
   });

   describe("while a save runs (B6)", () => {
      it("select and Add do nothing and show the message", async () => {
         const {comp, fixture} = await renderTaskConditionPane({model: TWO()});
         comp.isSaving = true;
         fixture.detectChanges();
         const message = vi.fn();
         comp.showMessage.subscribe(message);
         selects()[1].click();
         (document.querySelector(".schedule-row-list__add") as HTMLElement).click();
         expect(comp.selectedRow).toBe(0);
         expect(comp.model.conditions.length).toBe(2);
         expect(message).toHaveBeenCalledTimes(2);
         expect(message).toHaveBeenCalledWith("_#(js:schedule.row.isSaving)");
      });
   });

   describe("Save (C4)", () => {
      it("stays on the editor: no jump to the old list after saving", async () => {
         const {comp, fixture, saveTask} = await renderTaskConditionPane({model: TWO()});
         comp.save(true);
         await Promise.resolve();
         await Promise.resolve();
         fixture.detectChanges();
         expect(saveTask).toHaveBeenCalled();
         expect(comp.listView).toBe(false);
         expect(document.querySelector(".condition-edit-view")).not.toBeNull();
      });
   });

   describe("Custom schedules (A6)", () => {
      it("a Custom row is read-only: a note and its summary, no editor card", async () => {
         const custom: any = {conditionType: "UserCondition", label: "My rule", name: "x", userClass: "x"};
         const {fixture} = await renderTaskConditionPane({
            model: makeModel({conditions: [makeDailyCondition(), custom]})
         });
         selects()[1].click();
         fixture.detectChanges();
         expect(document.querySelector(".condition-edit-view__readonly-note")).not.toBeNull();
         expect(document.querySelector(".condition-edit-view__type-nav")).toBeNull();
         expect(selects()[1].querySelector(".schedule-row-list__status")).toBeNull();
      });
   });

   describe("a row with a real start time while the site property is off (issue, start-time rules)", () => {
      it("shows that time when selected and is not flagged; clearing it marks only that row", async () => {
         const model = makeModel({taskDefaultTime: false,
                                  conditions: [makeDailyCondition(), makeWeeklyCondition()]});
         const {comp, fixture} = await renderTaskConditionPane({model});
         selects()[1].click();
         fixture.detectChanges();
         expect(selects()[1].textContent).toContain("01:30");
         expect(selects()[1].querySelector(".schedule-row-list__status")).toBeNull();

         comp.formStartTime = null;
         fixture.detectChanges();
         expect(selects()[1].textContent).toContain("_#(js:no start time)");
         expect(selects()[1].querySelector(".schedule-row-list__status")).not.toBeNull();
      });
   });
});

describe("TaskConditionPane, Classic is unchanged", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("keeps the Multiple Schedules button and no list for one schedule", async () => {
      await renderTaskConditionPane();
      expect(screen.queryByRole("button", {name: "_#(Multiple Schedules)"})).not.toBeNull();
      expect(document.querySelector("schedule-row-list")).toBeNull();
      expect(document.querySelector(".condition-edit-view__scroll")).toBeNull();
   });

   it("keeps the old list screen for two schedules", async () => {
      const two = await renderTaskConditionPane({model: TWO()});
      expect(two.comp.listView).toBe(true);
      expect(document.querySelector(".condition-edit-view")).toBeNull();
   });

   it("keeps the footer order Multiple, Save, Close", async () => {
      await renderTaskConditionPane();
      const labels = Array.from(document.querySelectorAll(".condition-edit-view__footer button"))
         .map(b => b.textContent.trim());
      expect(labels).toEqual(["_#(Multiple Schedules)", "_#(Save)", "_#(Close)"]);
   });

   it("still jumps to the list after a save when there are several schedules", async () => {
      const {comp} = await renderTaskConditionPane({model: TWO()});
      comp.changeView(false);
      comp.save(true);
      await Promise.resolve();
      await Promise.resolve();
      expect(comp.listView).toBe(true);
   });
});
