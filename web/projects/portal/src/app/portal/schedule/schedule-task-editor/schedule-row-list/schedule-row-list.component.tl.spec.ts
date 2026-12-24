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
 * The presentational list of schedules and actions (Redmine #85302): structure and ARIA (D1-D5),
 * counts and delete buttons (A5), selection (B1d, C1), saving (B6), no key handling (D2). The wording
 * of the summaries is in schedule-row-summary.spec.ts.
 */
import { fireEvent, render, screen } from "@testing-library/angular";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ScheduleRowItem, ScheduleRowList, stableRows } from "./schedule-row-list.component";

function row(lead: string, rest = "", attention = false): ScheduleRowItem {
   return {summary: {lead, rest, text: rest ? lead + " \u00b7 " + rest : lead}, attention};
}

const THREE = [row("Weekly", "Sun\u2013Sat \u00b7 01:05 \u00b7 Eastern"),
               row("Daily", "01:30 \u00b7 Eastern", true), row("Chained", "no task chosen")];

async function renderList(props: Partial<ScheduleRowList> = {}) {
   const select = vi.fn(), add = vi.fn(), del = vi.fn(), blocked = vi.fn();
   const result = await render(ScheduleRowList, {
      componentProperties: {rows: THREE, selectedIndex: 0, kind: "condition", ...props} as any,
      on: {selectRow: select, addRow: add, deleteRow: del, blocked}
   });
   return {...result, select, add, del, blocked, comp: result.fixture.componentInstance};
}

afterEach(() => document.body.classList.remove("viz-shell"));

describe("ScheduleRowList", () => {
   describe("structure (D1)", () => {
      it("is a section labelled by its heading, holding a ul of li with a select and a delete button", async () => {
         const {container} = await renderList();
         const section = container.querySelector("section");
         const heading = container.querySelector("h3");
         expect(section.getAttribute("aria-labelledby")).toBe(heading.id);
         const items = section.querySelectorAll(":scope > ul > li");
         expect(items.length).toBe(3);

         items.forEach(li => {
            const buttons = li.querySelectorAll(":scope > button");
            expect(buttons.length).toBe(2);
            expect(buttons[0].classList.contains("schedule-row-list__select")).toBe(true);
            expect(buttons[1].classList.contains("schedule-row-list__del")).toBe(true);
         });
      });

      it("uses no listbox, radiogroup or aria-pressed", async () => {
         const {container} = await renderList();
         expect(container.querySelector("[role=listbox],[role=option],[role=radiogroup],[role=radio]")).toBeNull();
         expect(container.querySelector("[aria-pressed]")).toBeNull();
      });

      it("gives every list its own heading id", async () => {
         const {comp, container} = await renderList();
         expect(comp.titleId).toMatch(/^schedule-row-list-title-\d+$/);
         expect(container.querySelector("h3").id).toBe(comp.titleId);
      });
   });

   describe("rows (A5, B1d, A4c, D3)", () => {
      it("the heading carries the count", async () => {
         const {container} = await renderList();
         expect(container.querySelector("h3").textContent).toMatch(/Schedules \(3/);
      });

      it("the Action list is named Actions and Add action", async () => {
         const {container} = await renderList({kind: "action"});
         expect(container.querySelector("h3").textContent).toMatch(/Actions \(3/);
         expect(container.querySelector(".schedule-row-list__add").textContent).toContain("Add action");
      });

      it("only the selected row's select button has aria-current=true", async () => {
         const {container} = await renderList({selectedIndex: 1});
         const selects = Array.from(container.querySelectorAll(".schedule-row-list__select"));
         expect(selects.map(b => b.getAttribute("aria-current"))).toEqual([null, "true", null]);
         expect(container.querySelectorAll("li.is-selected").length).toBe(1);
         expect(container.querySelectorAll("li")[1].classList.contains("is-selected")).toBe(true);
      });

      it("the title attribute repeats the visible summary", async () => {
         const {container} = await renderList();
         const select = container.querySelector(".schedule-row-list__select");
         expect(select.getAttribute("title")).toBe("Weekly \u00b7 Sun\u2013Sat \u00b7 01:05 \u00b7 Eastern");
         expect(select.querySelector("b").textContent).toBe("Weekly");
         expect(select.querySelector(".schedule-row-list__summary").textContent)
            .toBe("Weekly \u00b7 Sun\u2013Sat \u00b7 01:05 \u00b7 Eastern");
      });

      it("an incomplete row shows the alert icon and the words, others do not (B4a)", async () => {
         const {container} = await renderList();
         const selects = container.querySelectorAll(".schedule-row-list__select");
         expect(selects[0].querySelector(".schedule-row-list__status")).toBeNull();
         const status = selects[1].querySelector(".schedule-row-list__status");
         expect(status.querySelector("i.alert-circle-icon")).not.toBeNull();
         expect(status.textContent).toContain("Needs attention");
         expect(status.hasAttribute("aria-live")).toBe(false);
         expect(status.closest("[aria-live]")).toBeNull();
      });

      it("the accessible name is the summary plus the status text", async () => {
         await renderList();
         expect(screen.getByRole("button", {name: /^Daily \u00b7 01:30 \u00b7 Eastern\s*_#\(Needs attention\)$/}))
            .not.toBeNull();
      });

      it("the delete button is named with the noun and the summary", async () => {
         const {container} = await renderList();
         const del = container.querySelectorAll(".schedule-row-list__del")[2];
         expect(del.getAttribute("aria-label")).toBe("_#(js:Delete schedule): Chained \u00b7 no task chosen");
      });

      it("one row has no delete button and reads Schedules (1)", async () => {
         const {container} = await renderList({rows: [THREE[0]]});
         expect(container.querySelector(".schedule-row-list__del")).toBeNull();
         expect(container.querySelector("h3").textContent).toMatch(/Schedules \(1/);
         expect(container.querySelectorAll(".schedule-row-list__select").length).toBe(1);
      });

      it("several rows have a delete button on every row", async () => {
         const {container} = await renderList();
         expect(container.querySelectorAll(".schedule-row-list__del").length).toBe(3);
      });
   });

   describe("events and keys (C1, D2)", () => {
      it("a click selects the row, Add adds, the trash deletes that row", async () => {
         const {container, select, add, del} = await renderList();
         (container.querySelectorAll(".schedule-row-list__select")[2] as HTMLElement).click();
         expect(select).toHaveBeenCalledWith(2);
         (container.querySelector(".schedule-row-list__add") as HTMLElement).click();
         expect(add).toHaveBeenCalledTimes(1);
         (container.querySelectorAll(".schedule-row-list__del")[1] as HTMLElement).click();
         expect(del).toHaveBeenCalledWith(1);
      });

      it("handles no arrow, Home, End, Delete or Backspace key", async () => {
         const {container, select, del} = await renderList();
         const button = container.querySelector(".schedule-row-list__select") as HTMLElement;
         button.focus();

         for(const key of ["ArrowDown", "ArrowUp", "ArrowLeft", "ArrowRight", "Home", "End", "Delete", "Backspace"]) {
            const event = new KeyboardEvent("keydown", {key, bubbles: true, cancelable: true});
            button.dispatchEvent(event);
            expect(event.defaultPrevented).toBe(false);
         }

         expect(select).not.toHaveBeenCalled();
         expect(del).not.toHaveBeenCalled();
         expect(document.activeElement).toBe(button);
      });

      it("every control is a native button, so Enter and Space work as a click", async () => {
         const {container} = await renderList();
         container.querySelectorAll("button").forEach(b => {
            expect(b.tagName).toBe("BUTTON");
            expect(b.getAttribute("type")).toBe("button");
            expect(b.hasAttribute("tabindex")).toBe(false);
         });
      });

      it("Tab order in the markup: Add, then each row's select then delete", async () => {
         const {container} = await renderList({rows: THREE.slice(0, 2)});
         const order = Array.from(container.querySelectorAll("button")).map(b => b.className);
         expect(order).toEqual(["schedule-row-list__add", "schedule-row-list__select",
                                "schedule-row-list__del", "schedule-row-list__select",
                                "schedule-row-list__del"]);
      });
   });

   describe("while a save runs (B6)", () => {
      it("select, Add and Delete do nothing, report it, and carry aria-disabled instead of disabled", async () => {
         const {container, select, add, del, blocked} = await renderList({isSaving: true});
         (container.querySelectorAll(".schedule-row-list__select")[1] as HTMLElement).click();
         (container.querySelector(".schedule-row-list__add") as HTMLElement).click();
         (container.querySelectorAll(".schedule-row-list__del")[0] as HTMLElement).click();
         expect(select).not.toHaveBeenCalled();
         expect(add).not.toHaveBeenCalled();
         expect(del).not.toHaveBeenCalled();
         expect(blocked).toHaveBeenCalledTimes(3);
         container.querySelectorAll("button").forEach(b => {
            expect(b.getAttribute("aria-disabled")).toBe("true");
            expect(b.hasAttribute("disabled")).toBe(false);
         });
      });

      it("has no aria-disabled when no save runs", async () => {
         const {container} = await renderList();
         container.querySelectorAll("button").forEach(b => expect(b.hasAttribute("aria-disabled")).toBe(false));
      });
   });

   describe("live region and focus (D4)", () => {
      it("announces in a polite live region; the row status is not live", async () => {
         const {container, comp, fixture} = await renderList();
         const live = container.querySelector(".schedule-row-list__live");
         expect(live.getAttribute("aria-live")).toBe("polite");
         comp.announce("Schedule 2 selected, editor updated");
         fixture.detectChanges();
         expect(live.textContent).toContain("Schedule 2 selected, editor updated");
         comp.announce("Schedule 2 selected, editor updated");
         fixture.detectChanges();
         expect(live.textContent.replace("\u200b", "")).toBe("Schedule 2 selected, editor updated");
      });

      it("focuses a row's select or delete button", async () => {
         const {container, comp} = await renderList();
         comp.focusSelect(2);
         expect(document.activeElement).toBe(container.querySelectorAll(".schedule-row-list__select")[2]);
         comp.focusDelete(1);
         expect(document.activeElement).toBe(container.querySelectorAll(".schedule-row-list__del")[1]);
      });

      it("scrolls the selected row into view, nearest", async () => {
         const {container, comp} = await renderList({selectedIndex: 2});
         const li = container.querySelectorAll("li")[2] as HTMLElement;
         li.scrollIntoView = vi.fn();
         comp.scrollSelectedIntoView();
         expect(li.scrollIntoView).toHaveBeenCalledWith({block: "nearest"});
      });
   });

   describe("stableRows", () => {
      it("returns the previous array while the rows read the same", () => {
         const a = [row("A", "x", false)];
         expect(stableRows(a, [row("A", "x", false)])).toBe(a);
         const changed = [row("A", "y", false)];
         expect(stableRows(a, changed)).toBe(changed);
         const flagged = [row("A", "x", true)];
         expect(stableRows(a, flagged)).toBe(flagged);
      });
   });
});
