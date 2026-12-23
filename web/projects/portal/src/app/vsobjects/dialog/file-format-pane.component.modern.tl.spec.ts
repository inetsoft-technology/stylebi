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
 * FileFormatPane, Modern visualization on (#84150). Criterion ids (A6, A7 ...) are the ones of
 * the issue; every expected value is the issue's own number or wording.
 *
 * The flag is the body class viz-shell (GuiTool.isVizShell); it is removed after each test.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { UntypedFormGroup } from "@angular/forms";
import { fireEvent, render } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { CSVConfigModel } from "../../../../../shared/schedule/model/csv-config-model";
import { ComponentTool } from "../../common/util/component-tool";
import { FileFormatPane } from "./file-format-pane.component";
import { FileFormatType } from "../model/file-format-type";
import { FileFormatPaneModel } from "../model/file-format-pane-model";
import { createComponent, makeModel } from "./file-format-pane.component.test-helpers";

const BOOKMARKS = ["(Home)", "b1", "b2", "b3", "b4", "b5", "b6", "b7"];
const TYPES = [
   { label: "Excel", value: "Excel" },
   { label: "PDF", value: "PDF" },
   { label: "HTML", value: "HTML" },
   { label: "CSV", value: "CSV" },
];

beforeEach(() => document.body.classList.add("viz-shell"));

afterEach(() => {
   document.body.classList.remove("viz-shell");
   vi.restoreAllMocks();
});

function paneModel(overrides: Partial<FileFormatPaneModel> = {}): FileFormatPaneModel {
   return makeModel({
      formatType: FileFormatType.EXPORT_TYPE_EXCEL,
      expandEnabled: true,
      matchLayout: false,
      includeCurrent: true,
      allBookmarks: BOOKMARKS,
      allBookmarkLabels: BOOKMARKS,
      tableDataAssemblies: ["Table1"],
      ...overrides,
   });
}

async function renderPane(model: FileFormatPaneModel, opts: { email?: boolean } = {}) {
   const { fixture, container } = await render(FileFormatPane, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [{ provide: NgbModal, useValue: {} }],
      componentInputs: {
         model,
         exportTypes: TYPES,
         email: opts.email ?? false,
         parentForm: new UntypedFormGroup({}),
      },
   });
   const el: HTMLElement = fixture.nativeElement;
   return {
      fixture, container: el,
      comp: fixture.componentInstance,
      rows: () => Array.from(el.querySelectorAll<HTMLElement>("[role=option]")),
      list: () => el.querySelector<HTMLElement>("[role=listbox]"),
      buttons: () => Array.from(el.querySelectorAll<HTMLButtonElement>(".file-format-pane__text-action")),
      ticked: () => Array.from(el.querySelectorAll<HTMLElement>("[role=option]"))
         .map((r, i) => r.getAttribute("aria-selected") == "true" ? i : -1).filter(i => i >= 0),
      detect: () => fixture.detectChanges(),
      settle: async () => { fixture.detectChanges(); await fixture.whenStable(); fixture.detectChanges(); },
   };
}

describe("FileFormatPane modern - A6 click toggles", () => {
   it("A6: click rows 2, 4 then 6 ticks exactly rows 2, 4 and 6", async () => {
      const p = await renderPane(paneModel());
      [1, 3, 5].forEach(i => fireEvent.click(p.rows()[i]));
      expect(p.ticked()).toEqual([1, 3, 5]);
   });

   it("A6: a click on a ticked row unticks only that row", async () => {
      const p = await renderPane(paneModel());
      [1, 3].forEach(i => fireEvent.click(p.rows()[i]));
      fireEvent.click(p.rows()[1]);
      expect(p.ticked()).toEqual([3]);
   });

   it("A6: Shift+Click on row 8 with row 6 as anchor ticks 6, 7, 8 and leaves the others", async () => {
      const p = await renderPane(paneModel());
      [1, 3, 5].forEach(i => fireEvent.click(p.rows()[i]));
      fireEvent.click(p.rows()[7], { shiftKey: true });
      expect(p.ticked()).toEqual([1, 3, 5, 6, 7]);
   });

   it("A6: Shift+Click on an already ticked row does not untick it", async () => {
      const p = await renderPane(paneModel());
      [1, 3, 5].forEach(i => fireEvent.click(p.rows()[i]));
      fireEvent.click(p.rows()[3], { shiftKey: true });
      expect(p.ticked()).toEqual([1, 3, 4, 5]);
   });

   it("A6: Shift+Click with no anchor behaves as a plain click and sets the anchor", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[2], { shiftKey: true });
      expect(p.ticked()).toEqual([2]);
      fireEvent.click(p.rows()[4], { shiftKey: true });
      expect(p.ticked()).toEqual([2, 3, 4]);
   });

   it("A6/D3: Select All, Deselect All and a format change clear the anchor", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[1]);
      p.buttons()[1].click();
      p.detect();
      fireEvent.click(p.rows()[4], { shiftKey: true });
      expect(p.ticked()).toEqual([4]);

      p.buttons()[1].click();
      fireEvent.click(p.rows()[2]);
      p.comp.changeFormatType(FileFormatType.EXPORT_TYPE_PDF);
      p.detect();
      fireEvent.click(p.rows()[6], { shiftKey: true });
      expect(p.ticked()).toEqual([2, 6]);
   });

   it("A6: Ctrl+Click and Cmd+Click behave like Click", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[1], { ctrlKey: true });
      fireEvent.click(p.rows()[2], { metaKey: true });
      fireEvent.click(p.rows()[4]);
      expect(p.ticked()).toEqual([1, 2, 4]);
   });

   it("A6: a click on the checkbox graphic toggles that row only", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[2].querySelector(".file-format-pane__bookmark-check"));
      expect(p.ticked()).toEqual([2]);
   });
});

describe("FileFormatPane modern - A7 keyboard and ARIA", () => {
   it("A7: listbox, options, aria-multiselectable and labelledby; no listitem, no input, no aria-hidden focusable", async () => {
      const p = await renderPane(paneModel());
      const list = p.list();
      expect(list.getAttribute("aria-multiselectable")).toBe("true");
      const heading = p.container.querySelector("#" + list.getAttribute("aria-labelledby"));
      expect(heading.textContent.trim()).toBe("_#(Bookmark)");
      expect(p.rows().length).toBe(8);
      expect(p.container.querySelectorAll("[role=listitem]").length).toBe(0);
      expect(p.container.querySelectorAll("[role=option] input").length).toBe(0);
      p.rows().forEach(r => {
         expect(r.getAttribute("aria-selected")).toBe("false");
         expect(r.querySelector("[aria-hidden=true]")).not.toBeNull();
      });
      const hiddenFocusable = p.container.querySelectorAll(
         "[aria-hidden=true][tabindex], [aria-hidden=true] [tabindex], [aria-hidden=true] input");
      expect(hiddenFocusable.length).toBe(0);
   });

   it("A7: one tab stop, roving: first row when nothing is ticked", async () => {
      const p = await renderPane(paneModel());
      expect(p.rows().map(r => r.getAttribute("tabindex"))).toEqual(
         ["0", "-1", "-1", "-1", "-1", "-1", "-1", "-1"]);
      expect(p.list().getAttribute("tabindex")).toBe("-1");
   });

   it("A7: first entry lands on the first ticked row", async () => {
      const p = await renderPane(paneModel({ selectedBookmarks: ["b3", "b5"] }));
      expect(p.rows().map(r => r.getAttribute("tabindex"))).toEqual(
         ["-1", "-1", "-1", "0", "-1", "-1", "-1", "-1"]);
   });

   it("A7: Up/Down/Home/End move focus without wrapping and move the tab stop", async () => {
      const p = await renderPane(paneModel());
      p.rows()[0].focus();
      fireEvent.keyDown(p.rows()[0], { key: "ArrowUp" });
      expect(document.activeElement).toBe(p.rows()[0]);
      fireEvent.keyDown(document.activeElement, { key: "ArrowDown" });
      expect(document.activeElement).toBe(p.rows()[1]);
      fireEvent.keyDown(document.activeElement, { key: "End" });
      expect(document.activeElement).toBe(p.rows()[7]);
      fireEvent.keyDown(document.activeElement, { key: "ArrowDown" });
      expect(document.activeElement).toBe(p.rows()[7]);
      p.detect();
      expect(p.rows()[7].getAttribute("tabindex")).toBe("0");
      expect(p.rows()[0].getAttribute("tabindex")).toBe("-1");
      fireEvent.keyDown(document.activeElement, { key: "Home" });
      expect(document.activeElement).toBe(p.rows()[0]);
   });

   it("A7: Space toggles, calls preventDefault and does not reach the dialog", async () => {
      const p = await renderPane(paneModel());
      const outer = vi.fn();
      document.addEventListener("keydown", outer);

      try {
         p.rows()[2].focus();
         const notCancelled = fireEvent.keyDown(p.rows()[2], { key: " " });
         expect(notCancelled).toBe(false);
         expect(p.ticked()).toEqual([2]);
         expect(outer).not.toHaveBeenCalled();
      }
      finally {
         document.removeEventListener("keydown", outer);
      }
   });

   it("A7: Enter toggles once (no second toggle from a row click) and stays inside the list", async () => {
      const p = await renderPane(paneModel());
      const outer = vi.fn();
      document.addEventListener("keydown", outer);

      try {
         p.rows()[3].focus();
         const notCancelled = fireEvent.keyDown(p.rows()[3], { key: "Enter", keyCode: 13 });
         expect(notCancelled).toBe(false);
         expect(p.ticked()).toEqual([3]);
         expect(outer).not.toHaveBeenCalled();
         fireEvent.keyDown(p.rows()[3], { key: "Enter", keyCode: 13 });
         expect(p.ticked()).toEqual([]);
      }
      finally {
         document.removeEventListener("keydown", outer);
      }
   });

   it("A7: Ctrl+A ticks all rows", async () => {
      const p = await renderPane(paneModel());
      p.rows()[1].focus();
      const notCancelled = fireEvent.keyDown(p.rows()[1], { key: "a", ctrlKey: true });
      expect(notCancelled).toBe(false);
      expect(p.ticked()).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
   });

   it("A7: Shift+Down extends from the anchor and only ticks", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[2]);
      p.rows()[2].focus();
      fireEvent.keyDown(document.activeElement, { key: "ArrowDown", shiftKey: true });
      fireEvent.keyDown(document.activeElement, { key: "ArrowDown", shiftKey: true });
      expect(p.ticked()).toEqual([2, 3, 4]);
      fireEvent.keyDown(document.activeElement, { key: "ArrowUp", shiftKey: true });
      expect(p.ticked()).toEqual([2, 3, 4]);
   });

   it("A7: after the list Tab reaches Select All then Deselect All, Shift+Tab returns to the row", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[4]);
      p.rows()[4].focus();
      const order = Array.from(p.container.querySelectorAll<HTMLElement>(
         "[role=option], .file-format-pane__text-action"));
      // DOM order: the list rows, then Select All, then Deselect All
      expect(order.slice(-2).map(e => e.textContent.trim())).toEqual(
         ["_#(Select All)", "_#(Deselect All)"]);
      expect(p.list().compareDocumentPosition(p.buttons()[0]) &
         Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(p.comp.rovingIndex).toBe(4);
      // moving elsewhere and back: the stop is still the last focused row
      p.buttons()[0].focus();
      p.detect();
      expect(p.rows()[4].getAttribute("tabindex")).toBe("0");
   });

   it("A8: the button reads Deselect All, unticks all bookmarks and leaves Current View alone", async () => {
      const p = await renderPane(paneModel());
      expect(p.buttons()[1].textContent.trim()).toBe("_#(Deselect All)");
      fireEvent.click(p.rows()[1]);
      p.buttons()[1].focus();
      p.buttons()[1].click();
      p.detect();
      expect(p.ticked()).toEqual([]);
      expect(p.comp.model.includeCurrent).toBe(true);
      expect(document.activeElement).toBe(p.buttons()[1]);
   });

   it("A7: Select All ticks every row including (Home); focus stays on the button", async () => {
      const p = await renderPane(paneModel());
      p.buttons()[0].focus();
      p.buttons()[0].click();
      p.detect();
      expect(p.ticked()).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
      expect(document.activeElement).toBe(p.buttons()[0]);
   });
});

describe("FileFormatPane modern - A4 HTML", () => {
   it("A4: HTML switches the list off as one unit", async () => {
      const p = await renderPane(paneModel({ selectedBookmarks: ["b2"] }));
      p.comp.changeFormatType(FileFormatType.EXPORT_TYPE_HTML);
      await p.settle();

      expect(p.comp.model.selectedBookmarks).toEqual([]);
      expect(p.list().getAttribute("aria-disabled")).toBe("true");
      p.rows().forEach(r => expect(r.hasAttribute("tabindex")).toBe(false));
      expect(p.buttons().map(b => b.disabled)).toEqual([true, true]);
      const current = p.container.querySelector<HTMLInputElement>("#current");
      expect(current.disabled).toBe(true);
      expect(current.checked).toBe(true);
   });

   it("A5: HTML reasons sit in the headings, plain text, referenced by aria-describedby", async () => {
      const p = await renderPane(paneModel({ formatType: FileFormatType.EXPORT_TYPE_HTML }));
      await p.settle();
      const legends = Array.from(p.container.querySelectorAll("legend"));
      const bookmark = legends.find(l => l.textContent.includes("_#(Bookmark)"));
      const content = legends.find(l => l.textContent.includes("_#(Content)"));
      const bmReason = bookmark.querySelector(".file-format-pane__reason");
      const ctReason = content.querySelector(".file-format-pane__reason");
      expect(bmReason.textContent.trim()).toBe("_#(Not available for HTML export)");
      expect(ctReason.textContent.trim()).toBe("_#(Always included in HTML export)");
      expect(p.list().getAttribute("aria-describedby")).toBe(bmReason.id);
      expect(p.container.querySelector("#current").getAttribute("aria-describedby"))
         .toBe(ctReason.id);
      // the list is named by the heading word only (N10)
      expect(p.container.querySelector("#" + p.list().getAttribute("aria-labelledby")).textContent
         .trim()).toBe("_#(Bookmark)");
   });

   it("A4: the HTML reasons are gone in a format that allows bookmarks", async () => {
      const p = await renderPane(paneModel());
      expect(p.container.querySelectorAll("legend .file-format-pane__reason").length).toBe(0);
   });
});

describe("FileFormatPane modern - A5 Data Size reasons", () => {
   async function reasons(model: FileFormatPaneModel): Promise<string[]> {
      const p = await renderPane(model);
      return Array.from(p.container.querySelectorAll(".file-format-pane__reason--data-size"))
         .map(e => e.textContent.trim());
   }

   it("A5: expandEnabled false shows only the account reason", async () => {
      expect(await reasons(paneModel({ expandEnabled: false, matchLayout: true }))).toEqual(
         ["_#(js:Expand Components isn't available for your account.)"]);
   });

   it("A5: expandEnabled and Match Layout shows 'Available with Expand Components.'", async () => {
      expect(await reasons(paneModel({ matchLayout: true }))).toEqual(
         ["_#(js:Available with Expand Components.)"]);
   });

   it("A5: Only Data Elements (Excel, Expand Components) shows 'Not used with Only Data Elements.'", async () => {
      expect(await reasons(paneModel({ onlyDataComponents: true }))).toEqual(
         ["_#(js:Not used with Only Data Elements.)"]);
   });

   it("A5: no reason while every option is available", async () => {
      expect(await reasons(paneModel())).toEqual([]);
   });

   it("A5: no title on the Data Size options; disabled inputs reference the reason", async () => {
      const p = await renderPane(paneModel({ matchLayout: true }));
      p.container.querySelectorAll(".form-check").forEach(c => expect(c.hasAttribute("title")).toBe(false));
      const reason = p.container.querySelector(".file-format-pane__reason--data-size");
      ["expandSelections", "onlyDataComponents"].forEach(id => {
         const input = p.container.querySelector("#" + id);
         expect((input as HTMLInputElement).disabled).toBe(true);
         expect(input.getAttribute("aria-describedby")).toBe(reason.id);
      });
      expect(p.container.querySelector("#match").hasAttribute("aria-describedby")).toBe(false);
   });

   it("A5: the reason is gone when the condition goes (switching to Expand Components)", async () => {
      const p = await renderPane(paneModel({ matchLayout: true }));
      expect(p.container.querySelector(".file-format-pane__reason--data-size")).not.toBeNull();
      p.comp.model.matchLayout = false;
      p.detect();
      expect(p.container.querySelector(".file-format-pane__reason--data-size")).toBeNull();
   });
});

describe("FileFormatPane modern - A11 structure", () => {
   it("A11: Export All Tabbed Tables is its own full-width item in the Data Size grid (Excel only)", async () => {
      const p = await renderPane(paneModel());
      const tabbed = p.container.querySelector(".file-format-pane__grid > .file-format-pane__tabbed");
      expect(tabbed).not.toBeNull();
      expect(tabbed.querySelector("#exportAllTabbedTables")).not.toBeNull();
      p.comp.changeFormatType(FileFormatType.EXPORT_TYPE_PDF);
      p.detect();
      expect(p.container.querySelector(".file-format-pane__tabbed")).toBeNull();
   });

   it("A11: Include Link is column 2 of the Content grid (Email)", async () => {
      const p = await renderPane(paneModel({ linkVisible: true }), { email: true });
      const grids = Array.from(p.container.querySelectorAll(".file-format-pane__grid"));
      const content = grids.find(g => g.querySelector("#current"));
      expect(Array.from(content.children).map(c => c.querySelector("input").id))
         .toEqual(["current", "includeLink"]);
   });
});

describe("FileFormatPane modern - A9 CSV without tables", () => {
   it("A9: CSV is offered but disabled and labelled when the dashboard has no tables", async () => {
      const p = await renderPane(paneModel({ tableDataAssemblies: [] }));
      const csv = p.comp.formatTypeSelectOptions.find(o => o.value == FileFormatType.EXPORT_TYPE_CSV);
      expect(csv.disabled).toBe(true);
      expect(csv.label).toBe("_#(js:CSV (no tables in this dashboard))");
      expect(p.comp.formatTypeSelectOptions.filter(o => o.disabled).length).toBe(1);
   });

   it("A9: CSV stays a normal option when the dashboard has tables", async () => {
      const p = await renderPane(paneModel());
      const csv = p.comp.formatTypeSelectOptions.find(o => o.value == FileFormatType.EXPORT_TYPE_CSV);
      expect(csv.disabled).toBeUndefined();
      expect(csv.label).toBe("CSV");
   });

   it("A9: a stored CSV on a dashboard without tables opens on the first available format, no error dialog", () => {
      const spy = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue(undefined);
      const { comp } = createComponent({
         exportTypes: TYPES,
         model: makeModel({ formatType: FileFormatType.EXPORT_TYPE_CSV, tableDataAssemblies: [] }),
      });

      comp.ngOnInit();

      expect(comp.model.formatType).toBe(FileFormatType.EXPORT_TYPE_EXCEL);
      expect(spy).not.toHaveBeenCalled();
   });

   it("A9: the fallback skips a leading CSV entry", () => {
      const { comp } = createComponent({
         exportTypes: [{ label: "CSV", value: "CSV" }, { label: "PDF", value: "PDF" }],
         model: makeModel({ formatType: FileFormatType.EXPORT_TYPE_CSV, tableDataAssemblies: [] }),
      });

      comp.ngOnInit();

      expect(comp.model.formatType).toBe(FileFormatType.EXPORT_TYPE_PDF);
   });

   it("A9: a stored CSV is kept when the dashboard has tables", () => {
      const { comp } = createComponent({
         exportTypes: TYPES,
         model: makeModel({ formatType: FileFormatType.EXPORT_TYPE_CSV, tableDataAssemblies: ["T"] }),
      });

      comp.ngOnInit();

      expect(comp.model.formatType).toBe(FileFormatType.EXPORT_TYPE_CSV);
   });
});

describe("FileFormatPane modern - nothingToExport", () => {
   it("A10: only when Current View is off, nothing is ticked and the format is not Snapshot or HTML", () => {
      const m = (o: Partial<FileFormatPaneModel>) => makeModel({
         formatType: FileFormatType.EXPORT_TYPE_EXCEL, includeCurrent: false, selectedBookmarks: [], ...o });
      expect(FileFormatPane.nothingToExport(m({}))).toBe(true);
      expect(FileFormatPane.nothingToExport(m({ includeCurrent: true }))).toBe(false);
      expect(FileFormatPane.nothingToExport(m({ selectedBookmarks: ["b1"] }))).toBe(false);
      expect(FileFormatPane.nothingToExport(m({ formatType: FileFormatType.EXPORT_TYPE_SNAPSHOT }))).toBe(false);
      expect(FileFormatPane.nothingToExport(m({ formatType: FileFormatType.EXPORT_TYPE_HTML }))).toBe(false);
   });
});

// #85033: "Use light colors", offered for the PDF of a dashboard with dark content
describe("FileFormatPane modern - #85033 light colors", () => {
   const LIGHT_TYPES = ["Excel", "PowerPoint", "PDF", "HTML", "PNG", "CSV", "Snapshot"]
      .map(t => ({ label: t, value: t }));
   const box = (el: HTMLElement) => el.querySelector<HTMLInputElement>("#lightExport");
   const pdfModel = (overrides: Partial<FileFormatPaneModel> = {}) =>
      paneModel({ formatType: FileFormatType.EXPORT_TYPE_PDF, darkContent: true, ...overrides });

   async function renderLight(model: FileFormatPaneModel, email: boolean = false) {
      const { fixture } = await render(FileFormatPane, {
         schemas: [NO_ERRORS_SCHEMA],
         providers: [{ provide: NgbModal, useValue: {} }],
         componentInputs: {
            model, exportTypes: LIGHT_TYPES, email, parentForm: new UntypedFormGroup({})
         },
      });
      const settle = async () => {
         fixture.detectChanges();
         await fixture.whenStable();
         fixture.detectChanges();
      };
      await settle();
      return { el: fixture.nativeElement as HTMLElement, comp: fixture.componentInstance, settle };
   }

   it.each([["Export", false], ["Email", true]])(
      "A11/A14: %s dialog, PDF with dark content: shown and off by default", async (_name, email) => {
         const { el } = await renderLight(pdfModel(), email as boolean);
         expect(box(el)).not.toBeNull();
         expect(box(el).checked).toBe(false);
      });

   it.each([["Export", false], ["Email", true]])(
      "A15: %s dialog, PDF without dark content: hidden", async (_name, email) => {
         const { el } = await renderLight(pdfModel({ darkContent: false }), email as boolean);
         expect(box(el)).toBeNull();
         expect(el.textContent).not.toContain("viewer.export.lightColors");
      });

   it("A15: hidden when the server sends no darkContent", async () => {
      const { el } = await renderLight(pdfModel({ darkContent: undefined }));
      expect(box(el)).toBeNull();
   });

   it.each([
      ["Excel", FileFormatType.EXPORT_TYPE_EXCEL],
      ["PowerPoint", FileFormatType.EXPORT_TYPE_POWERPOINT],
      ["HTML", FileFormatType.EXPORT_TYPE_HTML],
      ["PNG", FileFormatType.EXPORT_TYPE_PNG],
      ["CSV", FileFormatType.EXPORT_TYPE_CSV],
      ["Snapshot", FileFormatType.EXPORT_TYPE_SNAPSHOT],
   ])("A15: hidden for %s with dark content", async (_name, formatType) => {
      const { el, comp } = await renderLight(pdfModel({ formatType,
         csvConfig: { delimiter: ",", quote: null, keepHeader: true, tabDelimited: false } as CSVConfigModel }));
      expect(comp.model.formatType).toBe(formatType);
      expect(box(el)).toBeNull();
   });

   it("A15: shown for a PDF with a print layout, where the Data Size section is hidden", async () => {
      const { el } = await renderLight(pdfModel({ hasPrintLayout: true }));
      expect(el.querySelector("#match")).toBeNull();
      expect(box(el)).not.toBeNull();
   });

   it("A11: the choice is kept when the format is switched away and back", async () => {
      const { el, comp, settle } = await renderLight(pdfModel());
      fireEvent.click(box(el));
      expect(comp.model.lightExport).toBe(true);

      comp.changeFormatType(FileFormatType.EXPORT_TYPE_EXCEL);
      await settle();
      expect(box(el)).toBeNull();

      comp.changeFormatType(FileFormatType.EXPORT_TYPE_PDF);
      await settle();
      expect(box(el).checked).toBe(true);
      expect(comp.model.lightExport).toBe(true);
   });

   it("A11: reachable and toggled by keyboard, labelled, and the hint is visible text", async () => {
      const user = userEvent.setup();
      const { el, comp } = await renderLight(pdfModel());

      for(let i = 0; i < 20 && document.activeElement != box(el); i++) {
         await user.tab();
      }

      expect(document.activeElement).toBe(box(el));
      await user.keyboard(" ");
      expect(comp.model.lightExport).toBe(true);

      expect(box(el).labels.length).toBe(1);
      expect(box(el).labels[0].textContent.trim()).toBe("_#(viewer.export.lightColors)");
      await user.click(box(el).labels[0]);
      expect(comp.model.lightExport).toBe(false);

      const hint = el.querySelector("#" + box(el).getAttribute("aria-describedby"));
      expect(hint.textContent.trim()).toBe("_#(viewer.export.lightColors.hint)");
   });
});
