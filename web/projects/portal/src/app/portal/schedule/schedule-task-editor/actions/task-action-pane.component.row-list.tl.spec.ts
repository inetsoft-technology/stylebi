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
 * Modern look of TaskActionPane (Redmine #85302): the actions list under the editor replaces the
 * "Multiple Actions" button. Criteria ids (A1-A6, B6, C1-C5, D4) are in the test names.
 */
import { screen } from "@testing-library/angular";
import { UntypedFormControl, Validators } from "@angular/forms";
import { server } from "@test-mocks/server";
import { http, HttpResponse } from "msw";
import { Subject } from "rxjs";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ComponentTool } from "../../../../common/util/component-tool";
import {
   lastRenderedFixture,
   makeAction,
   makeModel,
   renderTaskActionPane,
   resetMocks,
} from "./task-action-pane.test-helpers";

const THREE = () => makeModel({
   actions: [makeAction({label: "A"}), makeAction({label: "B"}), makeAction({label: "C"})]
});

function selects(): HTMLElement[] {
   return Array.from(document.querySelectorAll<HTMLElement>(".schedule-row-list__select"));
}

async function flush(): Promise<void> {
   await Promise.resolve();
   await Promise.resolve();
}

beforeEach(() => {
   resetMocks();
   document.body.classList.add("viz-shell");
});
afterEach(() => {
   lastRenderedFixture?.destroy();
   document.body.classList.remove("viz-shell");
   vi.restoreAllMocks();
});

describe("TaskActionPane, Modern look", () => {
   describe("rework round 3 (NA-sel)", () => {
      it("NA-sel: an invalid task Name disables Save but does not flag a complete selected action", async () => {
         server.use(
            http.get("*/api/portal/schedule/task/action/bookmarks", () => HttpResponse.json([])),
            http.get("*/api/portal/schedule/task/action/viewsheet/highlights", () => HttpResponse.json([])),
            http.get("*/api/portal/schedule/task/action/hasPrintLayout", () => HttpResponse.json(false)),
            http.get("*/api/portal/schedule/task/action/viewsheet/parameters", () => HttpResponse.json([])),
            http.get("*/api/portal/schedule/task/action/viewsheet/tableDataAssemblies",
                     () => HttpResponse.json([])));
         const model = makeModel({actions: [makeAction({sheet: "1^128^__NULL__^Examples/Census"} as any)]});
         const {comp, fixture, parentForm} = await renderTaskActionPane(model);
         parentForm.addControl("name", new UntypedFormControl("", Validators.required));
         fixture.detectChanges();

         expect(comp.form.valid).toBe(true);
         expect(comp.saveDisabled).toBe(true);
         expect(comp.rowItems[0].attention).toBe(false);
         expect(document.querySelector(".schedule-row-list__status")).toBeNull();
      });
   });

   describe("one editor with a list under it (A1, A5)", () => {
      it("never shows the old list screen and has no Multiple Actions button", async () => {
         const {comp} = await renderTaskActionPane(THREE());
         expect(comp.listView).toBe(false);
         expect(screen.queryByRole("button", {name: /Multiple Actions/})).toBeNull();
         expect(document.querySelector(".task-action-pane__scroll schedule-row-list")).not.toBeNull();
      });

      it("one action: one row and no delete button; several: a delete button per row", async () => {
         const one = await renderTaskActionPane();
         expect(selects().length).toBe(1);
         expect(document.querySelector(".schedule-row-list__del")).toBeNull();
         one.fixture.destroy();
      });

      it("several actions: a delete button on every row", async () => {
         await renderTaskActionPane(THREE());
         expect(selects().length).toBe(3);
         expect(document.querySelectorAll(".schedule-row-list__del").length).toBe(3);
      });
   });

   describe("select (C1)", () => {
      it("a click selects the row and tells the parent", async () => {
         const {comp, fixture} = await renderTaskActionPane(THREE());
         const changed = vi.fn();
         comp.selectedIndexChange.subscribe(changed);
         selects()[2].click();
         fixture.detectChanges();
         expect(comp.selectedRow).toBe(2);
         expect(changed).toHaveBeenCalledWith(2);
         expect(selects()[2].getAttribute("aria-current")).toBe("true");
      });

      it("a stale selected index from outside is clamped to the last row (N1)", async () => {
         const {comp, fixture} = await renderTaskActionPane(THREE(), {selectedIndex: 2});
         expect(comp.selectedRow).toBe(2);
         comp.model = makeModel();
         fixture.detectChanges();
         expect(comp.selectedRow).toBe(0);
      });

      it("an index set from outside after the form exists loads that row", async () => {
         const {comp, fixture} = await renderTaskActionPane(THREE());
         comp.selectedIndex = 1;
         fixture.detectChanges();
         expect(comp.action.label).toBe("B");
      });
   });

   describe("Add (C2)", () => {
      it("appends a Dashboard action, selects it and tells the parent", async () => {
         const model = THREE();
         const {comp, fixture} = await renderTaskActionPane(model);
         const changed = vi.fn();
         comp.selectedIndexChange.subscribe(changed);
         (document.querySelector(".schedule-row-list__add") as HTMLElement).click();
         fixture.detectChanges();
         expect(model.actions.length).toBe(4);
         expect(model.actions[3].actionType).toBe("ViewsheetAction");
         expect(model.actions[3].label).toBe("_#(js:New Action)");
         expect(comp.selectedRow).toBe(3);
         expect(changed).toHaveBeenCalledWith(3);
         expect(selects().length).toBe(4);
      });
   });

   describe("Delete (C3)", () => {
      it("deleting the selected row selects the one now at its place", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const model = THREE();
         const {comp} = await renderTaskActionPane(model);
         comp.selectAction(1);
         comp.deleteActionAt(1);
         await flush();
         expect(model.actions.map(a => a.label)).toEqual(["A", "C"]);
         expect(comp.selectedRow).toBe(1);
         expect(comp.action.label).toBe("C");
      });

      it("deleting the last selected row selects the previous one", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const {comp} = await renderTaskActionPane(THREE());
         comp.selectAction(2);
         comp.deleteActionAt(2);
         await flush();
         expect(comp.selectedRow).toBe(1);
      });

      it("deleting a row above the selected one keeps the same action selected", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         const {comp} = await renderTaskActionPane(THREE());
         comp.selectAction(2);
         comp.deleteActionAt(0);
         await flush();
         expect(comp.selectedRow).toBe(1);
         expect(comp.action.label).toBe("C");
      });

      it("cancelling changes nothing and returns focus to that row's delete button", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("cancel");
         const model = THREE();
         const {comp} = await renderTaskActionPane(model);
         comp.deleteActionAt(1);
         await flush();
         expect(model.actions.length).toBe(3);
         expect(document.activeElement).toBe(document.querySelectorAll(".schedule-row-list__del")[1]);
      });
   });

   describe("while a save runs (B6)", () => {
      it("select and Add do nothing and show the message", async () => {
         const {comp, fixture} = await renderTaskActionPane(THREE(), {isSaving: true});
         const message = vi.fn();
         comp.showMessage.subscribe(message);
         selects()[1].click();
         (document.querySelector(".schedule-row-list__add") as HTMLElement).click();
         fixture.detectChanges();
         expect(comp.selectedRow).toBe(0);
         expect(comp.model.actions.length).toBe(3);
         expect(message).toHaveBeenCalledTimes(2);
         expect(message).toHaveBeenCalledWith("_#(js:schedule.row.isSaving)");
      });
   });

   describe("actions the Portal cannot edit (A6)", () => {
      it("a Backup action shows a note and its summary and no form", async () => {
         const backup: any = {actionType: "BackupAction", actionClass: "BackupActionModel", label: "Backup"};
         const {fixture} = await renderTaskActionPane(
            makeModel({actions: [makeAction(), backup]}));
         selects()[1].click();
         fixture.detectChanges();
         expect(document.querySelector(".task-action-pane__readonly-note")).not.toBeNull();
         expect(document.querySelector(".task-action-pane__form")).toBeNull();
         expect(selects()[1].querySelector(".schedule-row-list__status")).toBeNull();
      });
   });

   describe("a late answer for a row that is no longer selected (N1)", () => {
      it("is dropped", async () => {
         const a = makeAction({label: "A"});
         const b = makeAction({label: "B"});
         const {comp} = await renderTaskActionPane(makeModel({actions: [a, b]}));
         const pending: Subject<boolean>[] = [];
         vi.spyOn((comp as any).http, "get").mockImplementation(() => {
            const subject = new Subject<boolean>();
            pending.push(subject);
            return subject;
         });
         (a as any).sheet = "1^128^__NULL__^a";
         (b as any).sheet = "1^128^__NULL__^b";
         comp.selectAction(1);
         const answerForB = pending[pending.length - 1];
         comp.selectAction(0);
         comp.hasPrintLayout = false;
         answerForB.next(true);
         expect(comp.hasPrintLayout).toBe(false);
      });
   });
});

describe("TaskActionPane, Classic is unchanged", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("keeps the Multiple Actions button and no list for one action", async () => {
      await renderTaskActionPane();
      expect(screen.queryByRole("button", {name: "_#(Multiple Actions)"})).not.toBeNull();
      expect(document.querySelector("schedule-row-list")).toBeNull();
      expect(document.querySelector(".task-action-pane__scroll")).toBeNull();
   });

   it("keeps the old list screen for several actions", async () => {
      const {comp} = await renderTaskActionPane(THREE());
      expect(comp.listView).toBe(true);
   });
});
