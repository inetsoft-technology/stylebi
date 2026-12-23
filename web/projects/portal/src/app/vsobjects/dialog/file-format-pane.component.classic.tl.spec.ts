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
 * FileFormatPane with Modern visualization off (body.viz-classic, no viz-shell): the main look,
 * markup and behaviour, one test per classic criterion C1 to C8 of #84150 (the Export and Email
 * dialog halves of C7 and C8 are in their own specs). The flag is off by default; the class is
 * only asserted absent.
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

const BOOKMARKS = ["(Home)", "b1", "b2", "b3", "b4", "b5"];
const TYPES = [
   { label: "Excel", value: "Excel" },
   { label: "HTML", value: "HTML" },
   { label: "CSV", value: "CSV" },
];

beforeEach(() => {
   document.body.classList.remove("viz-shell");
   document.body.classList.add("viz-classic");
});

afterEach(() => {
   document.body.classList.remove("viz-classic");
   vi.restoreAllMocks();
});

function paneModel(overrides: Partial<FileFormatPaneModel> = {}): FileFormatPaneModel {
   return makeModel({
      formatType: FileFormatType.EXPORT_TYPE_EXCEL,
      expandEnabled: true,
      matchLayout: true,
      includeCurrent: true,
      allBookmarks: BOOKMARKS,
      allBookmarkLabels: BOOKMARKS,
      tableDataAssemblies: ["Table1"],
      ...overrides,
   });
}

async function renderPane(model: FileFormatPaneModel) {
   const { fixture } = await render(FileFormatPane, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [{ provide: NgbModal, useValue: {} }],
      componentInputs: { model, exportTypes: TYPES, parentForm: new UntypedFormGroup({}) },
   });
   const el: HTMLElement = fixture.nativeElement;
   return {
      fixture, el, comp: fixture.componentInstance,
      rows: () => Array.from(el.querySelectorAll<HTMLElement>("[role=listitem]")),
      ticked: () => Array.from(el.querySelectorAll<HTMLElement>("[role=listitem]"))
         .map((r, i) => r.getAttribute("aria-selected") == "true" ? i : -1).filter(i => i >= 0),
   };
}

describe("FileFormatPane classic - C1 to C8", () => {
   it("C1: Select All and Clear are the plain buttons of the main markup (no modern wrapper, no graphic)", async () => {
      const p = await renderPane(paneModel());
      expect(document.body.classList.contains("viz-shell")).toBe(false);
      expect(p.comp.vizShell).toBe(false);
      const buttons = Array.from(p.el.querySelectorAll("button.file-format-pane__text-action"));
      expect(buttons.length).toBe(2);
      expect(p.el.querySelector(".file-format-pane__actions")).toBeNull();
      expect(p.el.querySelector(".file-format-pane__grid")).toBeNull();
      expect(p.el.querySelector(".file-format-pane__body")).toBeNull();
      // the main fieldsets keep their Bootstrap wrappers
      expect(p.el.querySelector("fieldset.container-fluid.float-title")).not.toBeNull();
   });

   it("C2: rows are listitems with no checkbox; a plain click replaces the selection", async () => {
      const p = await renderPane(paneModel());
      expect(p.rows().length).toBe(6);
      expect(p.el.querySelectorAll("[role=listitem] input").length).toBe(0);
      fireEvent.click(p.rows()[1]);
      fireEvent.click(p.rows()[3]);
      expect(p.ticked()).toEqual([3]);
   });

   it("C2: Ctrl toggles and Shift selects the range from the first ticked row", async () => {
      const p = await renderPane(paneModel());
      fireEvent.click(p.rows()[1]);
      fireEvent.click(p.rows()[3], { ctrlKey: true });
      expect(p.ticked()).toEqual([1, 3]);
      fireEvent.click(p.rows()[5], { shiftKey: true });
      expect(p.ticked()).toEqual([1, 2, 3, 4, 5]);
   });

   it("C3: no listbox or option roles and no roving tab stop; rows keep tabindex -1", async () => {
      const p = await renderPane(paneModel());
      expect(p.el.querySelectorAll("[role=listbox], [role=option]").length).toBe(0);
      p.rows().forEach(r => expect(r.getAttribute("tabindex")).toBe("-1"));
      expect(p.el.querySelector(".file-format-pane__bookmark-surface").hasAttribute("tabindex"))
         .toBe(false);
      expect(p.el.querySelector(".file-format-pane__bookmark-surface").hasAttribute("aria-multiselectable"))
         .toBe(false);
   });

   it("C3: arrow keys do nothing in the list (no keyboard model)", async () => {
      const p = await renderPane(paneModel());
      p.rows()[0].focus();
      fireEvent.keyDown(p.rows()[0], { key: "ArrowDown" });
      expect(document.activeElement).toBe(p.rows()[0]);
   });

   it("C4: the button reads Clear", async () => {
      const p = await renderPane(paneModel());
      const texts = Array.from(p.el.querySelectorAll("button.file-format-pane__text-action"))
         .map(b => b.textContent.trim());
      expect(texts).toEqual(["_#(Select All)", "_#(Clear)"]);
   });

   it("C5: no reason lines and no title on the Data Size options (Match Layout selected)", async () => {
      const p = await renderPane(paneModel());
      expect(p.el.querySelector<HTMLInputElement>("#expandSelections").disabled).toBe(true);
      expect(p.el.querySelectorAll(".file-format-pane__reason").length).toBe(0);
      p.el.querySelectorAll(".form-check").forEach(c => expect(c.hasAttribute("title")).toBe(false));
   });

   it.each([
      ["expandEnabled is false", { expandEnabled: false }],
      ["Only Data Elements is checked", { matchLayout: false, onlyDataComponents: true }],
   ])("C5: no reason lines and no title when %s", async (_name, overrides) => {
      const { el } = await renderPane(paneModel(overrides));
      expect(el.querySelectorAll(".file-format-pane__reason").length).toBe(0);
      expect(el.querySelectorAll(".form-check[title]").length).toBe(0);
   });

   it("C5: no reason lines in HTML", async () => {
      const p = await renderPane(paneModel({ formatType: FileFormatType.EXPORT_TYPE_HTML }));
      expect(p.el.querySelectorAll(".file-format-pane__reason").length).toBe(0);
   });

   it("C6: CSV stays a selectable option without tables", async () => {
      const p = await renderPane(paneModel({ tableDataAssemblies: [] }));
      const csv = p.comp.formatTypeSelectOptions.find(o => o.value == FileFormatType.EXPORT_TYPE_CSV);
      expect(csv.disabled).toBeUndefined();
      expect(csv.label).toBe("CSV");
   });

   it("C6: choosing CSV without tables opens the existing error dialog", () => {
      const spy = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue(undefined);
      const { comp, modalService } = createComponent({ model: makeModel({ tableDataAssemblies: [] }) });

      comp.changeFormatType(FileFormatType.EXPORT_TYPE_CSV);

      expect(spy).toHaveBeenCalledWith(
         modalService, "_#(js:Error)", "_#(js:common.repletAction.exportFailed.cvs)");
   });

   it("C6: a stored CSV is kept on open even without tables", () => {
      const { comp } = createComponent({
         exportTypes: TYPES,
         model: makeModel({ formatType: FileFormatType.EXPORT_TYPE_CSV, tableDataAssemblies: [] }),
      });

      comp.ngOnInit();

      expect(comp.model.formatType).toBe(FileFormatType.EXPORT_TYPE_CSV);
   });
});

// #85033: "Use light colors", offered for the PDF of a dashboard with dark content
describe("FileFormatPane classic - #85033 light colors", () => {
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
