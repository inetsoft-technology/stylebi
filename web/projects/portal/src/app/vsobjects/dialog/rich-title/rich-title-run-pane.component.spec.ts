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
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { ApplicationRef } from "@angular/core";
import { ComponentFixture, fakeAsync, flush, TestBed, tick } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../../common/util/component-tool";
import { FormatTool } from "../../../common/util/format-tool";
import { FontInfo } from "../../../common/data/format-info-model";
import { FormattingPane } from "../../../format/objects/formatting-pane.component";
import { DropdownView } from "../../../widget/dropdown-view/dropdown-view.component";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import { FontPane } from "../../../widget/font-pane/font-pane.component";
import { RichTitleColorField } from "./rich-title-color-field.component";
import { RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import { RichTitleRunPane } from "./rich-title-run-pane.component";
import { findingText, trapText } from "./rich-title-checks";
import { seedPair } from "./rich-title-rule-ops";
import { TONES } from "./rich-title-test-tones";

function run(id: string, value: string): RichTitleRunDraft {
   return {
      type: "text", id, value, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false
   };
}

function cell(row: number, col: number, runs: RichTitleRunDraft[],
              colSpan: number = 1): RichTitleCellDraft
{
   return { row, col, rowSpan: 1, colSpan, hideWhenNarrow: false, box: null, runs };
}

function fixture(): RichTitleDraft {
   return {
      columns: [
         { width: "FILL", align: "START" }, { width: "AUTO", align: "END" },
         { width: "AUTO", align: "END" }
      ],
      rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [cell(0, 0, [run("r1", "Sales")], 2), cell(0, 2, [run("r2", "2026")])],
      runIdMark: 2
   };
}

describe("RichTitleRunPane", () => {
   let comp: ComponentFixture<RichTitleRunPane>;
   let pane: RichTitleRunPane;
   let draft: RichTitleDraft;
   let changed: number;

   function create(mutate: (d: RichTitleDraft) => void = () => {}): void {
      draft = fixture();
      mutate(draft);
      comp = TestBed.createComponent(RichTitleRunPane);
      pane = comp.componentInstance;
      pane.draft = draft;
      pane.cell = draft.cells[0];
      pane.run = draft.cells[0].runs[0];
      pane.vsId = "vs1";
      pane.variableValues = [];
      pane.scriptTreeModel = null;
      changed = 0;
      pane.changed.subscribe(() => changed++);
      comp.detectChanges();
   }

   function select(id: string): HTMLSelectElement {
      return comp.nativeElement.querySelector("#" + id);
   }

   function choose(id: string, value: string): void {
      const el = select(id);
      el.value = value;
      el.dispatchEvent(new Event("change"));
      comp.detectChanges();
   }

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [RichTitleRunPane, HttpClientTestingModule],
         providers: [{ provide: NgbModal, useValue: { open: vi.fn() } }]
      });
   });

   afterEach(() => comp?.nativeElement.remove());

   it("writes null for an empty when-empty field", () => {
      create(d => d.cells[0].runs[0].nullText = "n/a");
      const input: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-null-text");
      expect(input.value).toBe("n/a");
      input.value = "";
      input.dispatchEvent(new Event("input"));
      expect(pane.run.nullText).toBeNull();
      input.value = "none yet";
      input.dispatchEvent(new Event("input"));
      expect(pane.run.nullText).toBe("none yet");
      expect(changed).toBe(2);
   });

   it("title font means no font", () => {
      create(d => d.cells[0].runs[0].font = {
         fontFamily: "Default", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "bold"
      } as FontInfo);
      expect(comp.nativeElement.querySelector("font-pane")).not.toBeNull();
      const options = Array.from(select("rich-title-font-mode").options)
         .map(o => o.textContent.trim());
      expect(options).toEqual(["_#(js:Title font)", "_#(js:Custom font)"]);
      choose("rich-title-font-mode", "inherit");
      expect(pane.run.font).toBeNull();
      expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
      expect(changed).toBe(1);
      choose("rich-title-font-mode", "custom");
      expect(pane.run.font).not.toBeNull();
      expect(comp.nativeElement.querySelector("font-pane")).not.toBeNull();
   });

   it("the font pane's Apply sends the run", () => {
      create(d => d.cells[0].runs[0].font = {
         fontFamily: "Default", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "normal"
      } as FontInfo);
      const apply: HTMLButtonElement =
         comp.nativeElement.querySelector("font-pane .popup-editor__button");
      apply.click();
      expect(changed).toBe(1);
   });

   it("shows the next run's font at once after a font edit", () => {
      const font = (size: string) => ({
         fontFamily: "Default", fontSize: size, fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "normal"
      } as FontInfo);
      create(d => {
         d.cells[0].runs[0].font = font("14");
         d.cells[1].runs[0].font = font("20");
      });
      const first = comp.debugElement.query(By.directive(FontPane));
      first.componentInstance.toggleWeight();
      expect(pane.run.font.fontWeight).toBe("bold");
      pane.run = draft.cells[1].runs[0];
      pane.cell = draft.cells[1];
      comp.detectChanges();
      const second = comp.debugElement.query(By.directive(FontPane)).componentInstance;
      expect(second._font.fontSize).toBe("20");
      expect(second._font.fontWeight).toBe("normal");
      expect(draft.cells[0].runs[0].font.fontSize).toBe("14");
   });

   it("gives a new format the type the server expects", () => {
      create();
      expect(comp.debugElement.query(By.directive(FormattingPane))).toBeNull();
      choose("rich-title-format-mode", "format");
      expect(pane.run.format.type).toBe("inetsoft.web.adhoc.model.FormatInfoModel");
      expect(comp.debugElement.query(By.directive(FormattingPane))).not.toBeNull();
      choose("rich-title-format-mode", "none");
      expect(pane.run.format).toBeNull();
   });

   it("keeps the type of a format received from the server", () => {
      create(d => d.cells[0].runs[0].format = {
         type: "inetsoft.web.adhoc.model.FormatInfoModel.Other", color: null,
         backgroundColor: null, font: null, align: null, format: "DecimalFormat"
      });
      expect(pane.run.format.type).toBe("inetsoft.web.adhoc.model.FormatInfoModel.Other");
      expect(select("rich-title-format-mode").value).toBe("format");
   });

   it("disables a covered column with its reason", () => {
      create();
      const options = Array.from(select("rich-title-column").options);
      expect(options.map(o => o.textContent.trim())).toEqual([
         "1", "2 (_#(js:Covered by the cell in row) 1, _#(js:column) 1)", "3"
      ]);
      expect(options.map(o => o.disabled)).toEqual([false, true, false]);
      expect(select("rich-title-column").value).toBe("0");
   });

   it("moving to another column moves the run and emits changed", () => {
      create();
      choose("rich-title-column", "2");
      const target = draft.cells.find(c => c.col === 2);
      expect(target.runs.map(r => r.id)).toEqual(["r2", "r1"]);
      expect(draft.cells.find(c => c.col === 0)).toBeUndefined();
      expect(changed).toBe(1);
   });

   it("disables a column whose cell is full with the cap reason", () => {
      create(d => d.cells[1].runs = Array.from({ length: 12 }, (_, i) => run("f" + i, "v")));
      const options = Array.from(select("rich-title-column").options);
      expect(options[2].textContent.trim()).toBe("3 (_#(js:A cell can have at most 12 runs.))");
      expect(options[2].disabled).toBe(true);
      expect(options[0].disabled).toBe(false);
   });

   it("a move that fails emits nothing and shows the run's own column again", () => {
      create(d => d.cells[1].runs = Array.from({ length: 12 }, (_, i) => run("f" + i, "v")));
      choose("rich-title-column", "2");
      expect(changed).toBe(0);
      expect(draft.cells[0].runs.map(r => r.id)).toEqual(["r1"]);
      expect(draft.cells[1].runs.length).toBe(12);
      expect(select("rich-title-column").value).toBe("0");
   });

   it("space before shows for a text run only and toggles spaceBefore", () => {
      create();
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-space-before");
      expect(box.checked).toBe(false);
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      expect(pane.run.spaceBefore).toBe(true);
      expect(changed).toBe(1);
      expect(box.title).toBe("_#(js:Puts one space between this run and the text run before it on the same line.)");
      expect(box.labels[0].textContent.trim()).toBe("_#(js:Space before)");
      comp.destroy();
      create(d => {
         d.cells[0].runs[0].type = "badge";
      });
      expect(comp.nativeElement.querySelector("#rich-title-space-before")).toBeNull();
      comp.destroy();
      create(d => {
         d.cells[0].runs[0].type = "symbol";
      });
      expect(comp.nativeElement.querySelector("#rich-title-space-before")).toBeNull();
   });

   it("start a new line toggles breakBefore", () => {
      create();
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-break");
      expect(box.checked).toBe(false);
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      expect(pane.run.breakBefore).toBe(true);
      box.checked = false;
      box.dispatchEvent(new Event("change"));
      expect(pane.run.breakBefore).toBe(false);
      expect(changed).toBe(2);
   });

   it("sets the run colour through the colour field", () => {
      create();
      const field = comp.debugElement.query(By.directive(RichTitleColorField));
      expect(field.componentInstance.nullLabel).toBe("_#(js:Inherit)");
      field.componentInstance.colorChange.emit("#aa0000");
      expect(pane.run.foreground).toBe("#aa0000");
      field.componentInstance.colorChange.emit(null);
      expect(pane.run.foreground).toBeNull();
      expect(changed).toBe(2);
   });

   function labels(): string[] {
      return Array.from<HTMLElement>(comp.nativeElement.querySelectorAll("label"))
         .filter(l => !l.closest("dynamic-combo-box, font-pane, formatting-pane"))
         .map(l => l.textContent.trim());
   }

   function symbolRun(): void {
      create(d => {
         const r = d.cells[0].runs[0];
         r.type = "symbol";
         r.shape = "AUTO";
         r.driver = null;
         r.background = null;
      });
   }

   function badgeRun(shape: any = null): void {
      create(d => {
         const r = d.cells[0].runs[0];
         r.type = "badge";
         r.shape = shape;
         r.driver = null;
         r.background = null;
      });
   }

   it("the type select converts in place and keeps the id", () => {
      create();
      const options = Array.from(select("rich-title-type").options);
      expect(options.map(o => o.value)).toEqual(["text", "symbol", "badge"]);
      expect(options.map(o => o.textContent.trim()))
         .toEqual(["_#(js:Text)", "_#(js:Symbol)", "_#(js:Badge)"]);
      const target = pane.run;
      choose("rich-title-type", "symbol");
      expect(pane.run).toBe(target);
      expect(target.type).toBe("symbol");
      expect(target.id).toBe("r1");
      expect(target.shape).toBe("AUTO");
      expect(select("rich-title-type").value).toBe("symbol");
      expect(select("rich-title-shape")).not.toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-value")).toBeNull();
      choose("rich-title-type", "badge");
      expect(target.type).toBe("badge");
      expect(select("rich-title-leading")).not.toBeNull();
      expect(changed).toBe(2);
   });

   function headings(): string[] {
      return Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(".rich-title-group-heading"))
         .map(h => h.textContent.trim());
   }

   // the nested block right after the trigger's own row
   function kidsOf(id: string): HTMLElement {
      const row = comp.nativeElement.querySelector("#" + id).closest(".shell-form-row--field, .form-check");
      const next = row.nextElementSibling as HTMLElement;
      expect(next?.classList.contains("rich-title-kids")).toBe(true);
      return next;
   }

   function nextOf(id: string): Element | null {
      return comp.nativeElement.querySelector("#" + id)
         .closest(".shell-form-row--field, .form-check").nextElementSibling;
   }

   it("groupsATextRun", () => {
      create();
      expect(headings()).toEqual([
         "_#(js:Content)", "_#(js:Data checks)", "_#(js:Colour)", "_#(js:Place in title)"
      ]);
      expect(comp.nativeElement.querySelector(".rich-title-scope-title").textContent.trim())
         .toBe("_#(js:This run)");
      expect(comp.nativeElement.querySelector(".rich-title-scope-note")).toBeNull();
      expect(comp.nativeElement.querySelector(".rich-title-section-label")).toBeNull();
   });

   it("groupsASymbol", () => {
      symbolRun();
      expect(headings()).toEqual([
         "_#(js:Symbol)", "_#(js:Data checks)", "_#(js:Colour)", "_#(js:Place in title)"
      ]);
      choose("rich-title-shape", "INFO");
      expect(headings()).toEqual(["_#(js:Symbol)", "_#(js:Colour)", "_#(js:Place in title)"]);
   });

   it("groupsABadge", () => {
      badgeRun();
      expect(headings()).toEqual([
         "_#(js:Content)", "_#(js:Leading symbol)", "_#(js:Data checks)", "_#(js:Colour)",
         "_#(js:Place in title)"
      ]);
   });

   it("namesEachGroupByItsHeading", () => {
      for(const make of [() => create(), symbolRun, () => badgeRun()]) {
         make();
         const named = Array.from<HTMLElement>(
            comp.nativeElement.querySelectorAll(".rich-title-group[role=group]"));
         expect(named.length).toBe(headings().length - 1);

         for(const group of named) {
            const heading = group.firstElementChild as HTMLElement;
            expect(heading.classList.contains("rich-title-group-heading")).toBe(true);
            expect(heading.id).toMatch(/^rich-title-group-/);
            expect(group.getAttribute("aria-labelledby")).toBe(heading.id);
         }

         const colour = Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(".rich-title-group"))
            .find(g => g.firstElementChild.textContent.trim() === "_#(js:Colour)");
         expect(colour.hasAttribute("role")).toBe(false);
         expect(colour.hasAttribute("aria-labelledby")).toBe(false);
         expect(colour.firstElementChild.getAttribute("aria-hidden")).toBe("true");
      }
   });

   it("nestsRevealsUnderTheirTrigger", () => {
      create();
      expect(kidsOf("rich-title-value").querySelector("#rich-title-null-text")).not.toBeNull();
      expect(nextOf("rich-title-format-mode")?.classList.contains("rich-title-kids")).toBeFalsy();
      choose("rich-title-format-mode", "format");
      expect(kidsOf("rich-title-format-mode").querySelector("formatting-pane")).not.toBeNull();
      expect(nextOf("rich-title-font-mode")?.classList.contains("rich-title-kids")).toBeFalsy();
      choose("rich-title-font-mode", "custom");
      expect(kidsOf("rich-title-font-mode").querySelector("font-pane")).not.toBeNull();
      badgeRun();
      expect(nextOf("rich-title-leading")?.classList.contains("rich-title-kids")).toBeFalsy();
      badgeRun("AUTO");
      expect(kidsOf("rich-title-leading").querySelector("#rich-title-leading-driver"))
         .not.toBeNull();
      symbolRun();
      expect(kidsOf("rich-title-shape").textContent.trim())
         .toBe("_#(js:Auto follows the Driver: up above zero, down below zero, flat at zero or with no number.)");
      choose("rich-title-shape", "UP");
      expect(nextOf("rich-title-shape")?.classList.contains("rich-title-kids")).toBeFalsy();
      choose("rich-title-shape", "INFO");
      const info = kidsOf("rich-title-shape");
      expect(info.querySelector("#rich-title-tooltip")).not.toBeNull();
      expect(info.querySelector("#rich-title-footnote")).not.toBeNull();
      expect(nextOf("rich-title-size-mode")?.classList.contains("rich-title-kids")).toBeFalsy();
      choose("rich-title-size-mode", "pixels");
      expect(kidsOf("rich-title-size-mode").querySelector("#rich-title-size")).not.toBeNull();
   });

   it("relabelsNestedFields", () => {
      create();
      const nullText: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-null-text");
      expect(nullText.labels[0].textContent.trim()).toBe("_#(js:If the value is missing, show)");
      // a placeholder would drop the floating label into the empty field
      expect(nullText.hasAttribute("placeholder")).toBe(false);
      badgeRun("AUTO");
      expect(select("rich-title-leading").labels[0].textContent.trim()).toBe("_#(js:Shape)");
      expect(labels()).toContain("_#(js:Follows)");
      expect(labels()).not.toContain("_#(js:Driven by)");
      expect(comp.nativeElement.textContent).not.toContain("_#(js:Empty means the badge's driver.)");
   });

   function footnote(): HTMLInputElement {
      return comp.nativeElement.querySelector("#rich-title-footnote");
   }

   it("theFootnoteSitsUnderAnInfoShape", () => {
      symbolRun();
      expect(footnote()).toBeNull();
      choose("rich-title-shape", "INFO");
      const hint = "_#(js:Exports and prints can't show an info symbol's tooltip, so its text is added as a note under the chart.)";
      expect(footnote().type).toBe("checkbox");
      expect(footnote().title).toBe(hint);
      expect(footnote().labels[0].title).toBe(hint);
      expect(footnote().labels[0].textContent.trim()).toBe("_#(js:Export info text as footnote)");
      expect(footnote().checked).toBe(false);
      expect(comp.nativeElement.querySelector("#rich-title-footnote-note").textContent.trim())
         .toBe("_#(js:Applies to every info symbol in this title.)");
      const before = changed;
      check("rich-title-footnote", true);
      expect(draft.infoFootnote).toBe(true);
      expect(changed).toBe(before + 1);
      choose("rich-title-shape", "AUTO");
      expect(footnote()).toBeNull();
      expect(draft.infoFootnote).toBe(true);
      choose("rich-title-shape", "INFO");
      expect(footnote().checked).toBe(true);
      check("rich-title-footnote", false);
      expect(draft.infoFootnote).toBe(false);
      expect(changed).toBe(before + 4);
   });

   it("shrinkWhenNarrowNeedsAFillColumn", () => {
      const box = (): HTMLInputElement => comp.nativeElement.querySelector("#rich-title-value-run");
      const why = (): HTMLElement => comp.nativeElement.querySelector("#rich-title-value-run-why");
      create();
      expect(box().disabled).toBe(false);
      expect(why()).toBeNull();
      expect(box().hasAttribute("aria-describedby")).toBe(false);
      create(d => { d.cells[1].runs[0].valueRun = true; });
      pane.cell = draft.cells[1];
      pane.run = draft.cells[1].runs[0];
      comp.detectChanges();
      expect(box().disabled).toBe(true);
      expect(box().checked).toBe(true);
      expect(pane.run.valueRun).toBe(true);
      expect(why().textContent.trim()).toBe("_#(js:Only works in a Fill column.)");
      expect(why().closest(".form-check")).toBe(box().closest(".form-check"));
      // the disabled box names its reason
      expect(box().getAttribute("aria-describedby")).toBe(why().id);
      pane.cell = draft.cells[0];
      pane.run = draft.cells[0].runs[0];
      comp.detectChanges();
      expect(box().hasAttribute("aria-describedby")).toBe(false);
   });

   it("a symbol shows its fields in order", () => {
      symbolRun();
      expect(labels()).toEqual([
         "_#(js:Name)", "_#(js:Type)", "_#(js:Shape)", "_#(js:Size)", "_#(js:richTitle.driver)",
         "_#(js:Hide when the Driver is missing)", "_#(js:Column)", "_#(js:Start a new line)"
      ]);
      const shape = select("rich-title-shape");
      expect(Array.from(shape.options).map(o => o.value))
         .toEqual(["AUTO", "UP", "DOWN", "FLAT", "DOT", "INFO"]);
      expect(Array.from(shape.options).map(o => o.textContent.trim())).toEqual([
         "_#(js:Auto)", "_#(js:richTitle.shape.up)", "_#(js:richTitle.shape.down)", "_#(js:Flat)", "_#(js:Dot)", "_#(js:Info)"
      ]);
      expect(Array.from(select("rich-title-size-mode").options).map(o => o.textContent.trim()))
         .toEqual(["_#(js:Title size)", "_#(js:Pixels)"]);
      expect(comp.nativeElement.textContent).toContain("_#(js:Empty means no change.)");
      choose("rich-title-shape", "UP");
      expect(pane.run.shape).toBe("UP");
      expect(changed).toBe(1);
   });

   function driverField(): HTMLElement {
      return comp.nativeElement.querySelector("#rich-title-driver");
   }

   function driverLine(): HTMLElement {
      return comp.nativeElement.querySelector("#rich-title-driver-line");
   }

   function driverUsersLine(): HTMLElement {
      return comp.nativeElement.querySelector("#rich-title-driver-users");
   }

   function hideLabelText(): string {
      return select("rich-title-hide-empty").labels[0].textContent.trim();
   }

   it("aTextRunShowsTheDriverAsOneLine", () => {
      create();
      document.body.appendChild(comp.nativeElement);
      expect(driverField()).toBeNull();
      expect(driverLine().textContent).toContain("_#(js:Driver: the value)");
      const open: HTMLButtonElement = comp.nativeElement.querySelector("#rich-title-driver-open");
      expect(open.getAttribute("type")).toBe("button");
      expect(open.textContent.trim()).toBe("_#(js:Use a different number)");
      expect(driverLine().contains(open)).toBe(true);
      const stored = pane.run.driver;
      open.click();
      comp.detectChanges();
      expect(driverField()).not.toBeNull();
      expect(driverLine()).toBeNull();
      expect(document.activeElement).toBe(driverField().querySelector("input"));
      // opening changes nothing the title saves
      expect(pane.run.driver).toBe(stored);
      expect(changed).toBe(0);
      comp.nativeElement.remove();
   });

   it("aTextRunWithADriverShowsTheField", () => {
      create(d => d.cells[0].runs[0].driver = "=x");
      expect(driverField()).not.toBeNull();
      expect(driverLine()).toBeNull();
   });

   it("clearingTheDriverKeepsTheField", () => {
      create(d => d.cells[0].runs[0].driver = "[x]");
      comp.debugElement.query(By.css("#rich-title-driver")).componentInstance.valueChange.emit("");
      comp.detectChanges();
      expect(pane.run.driver).toBeNull();
      expect(driverField()).not.toBeNull();
      expect(driverLine()).toBeNull();
      pane.cell = draft.cells[1];
      pane.run = draft.cells[1].runs[0];
      comp.detectChanges();
      expect(driverLine()).not.toBeNull();
   });

   it("tickingHideKeepsTheDriverInPlace", () => {
      create();
      const hide = "_#(js:Hide when the value is missing)";
      expect(labels()).toContain(hide);
      const above = (): string[] => labels().slice(0, labels().indexOf(hide));
      const before = above();
      check("rich-title-hide-empty", true);
      expect(above()).toEqual(before);
      expect(driverLine()).not.toBeNull();
      expect(driverField()).toBeNull();
      expect(hideLabelText()).toBe(hide);
      pane.run.highlights = seedPair("HIGHER_BETTER");
      comp.detectChanges();
      expect(above()).toEqual(before);
      expect(driverLine()).not.toBeNull();
   });

   it("theOpenedDriverBelongsToOneRun", () => {
      create();
      comp.nativeElement.querySelector("#rich-title-driver-open").click();
      comp.detectChanges();
      expect(driverField()).not.toBeNull();
      pane.cell = draft.cells[1];
      pane.run = draft.cells[1].runs[0];
      comp.detectChanges();
      expect(driverLine()).not.toBeNull();
      expect(driverField()).toBeNull();
   });

   it("selectingAnotherRunClosesTheOpenedDriver", () => {
      create();
      comp.nativeElement.querySelector("#rich-title-driver-open").click();
      comp.detectChanges();
      expect(driverField()).not.toBeNull();
      pane.cell = draft.cells[1];
      pane.run = draft.cells[1].runs[0];
      comp.detectChanges();
      pane.cell = draft.cells[0];
      pane.run = draft.cells[0].runs[0];
      comp.detectChanges();
      expect(pane.run.driver ?? null).toBeNull();
      expect(driverLine()).not.toBeNull();
      expect(driverField()).toBeNull();
      // the same run again keeps it open
      comp.nativeElement.querySelector("#rich-title-driver-open").click();
      comp.detectChanges();
      pane.run = draft.cells[0].runs[0];
      comp.detectChanges();
      expect(driverField()).not.toBeNull();
   });

   it("symbolsAndBadgesAlwaysShowTheDriver", () => {
      symbolRun();
      pane.run.driver = "[x]";
      choose("rich-title-shape", "UP");
      expect(pane.run.highlights).toBeFalsy();
      expect(pane.run.hideWhenEmpty).toBeFalsy();
      expect(driverField()).not.toBeNull();
      expect(driverLine()).toBeNull();
      expect(pane.run.driver).toBe("[x]");
      choose("rich-title-shape", "AUTO");
      expect(driverField()).not.toBeNull();
      expect(pane.run.driver).toBe("[x]");

      badgeRun();
      expect(select("rich-title-leading").value).toBe("NONE");
      expect(driverField()).not.toBeNull();
      expect(driverLine()).toBeNull();
      badgeRun("AUTO");
      pane.run.driver = "[x]";
      choose("rich-title-leading", "NONE");
      expect(driverField()).not.toBeNull();
      expect(pane.run.driver).toBe("[x]");
      choose("rich-title-leading", "AUTO");
      expect(driverField()).not.toBeNull();
      expect(pane.run.driver).toBe("[x]");

      symbolRun();
      choose("rich-title-shape", "INFO");
      expect(driverField()).toBeNull();
      expect(driverLine()).toBeNull();
      expect(driverUsersLine()).toBeNull();
   });

   it("usedByNamesTheCurrentReaders", () => {
      symbolRun();
      expect(driverUsersLine().textContent.trim()).toBe("_#(js:Used by:) _#(js:Auto shape)");
      expect(driverUsersLine().classList).toContain("rich-title-why");
      create();
      // under the one-line Driver, above Hide
      expect(driverLine().nextElementSibling).toBe(driverUsersLine());
      expect(driverUsersLine().nextElementSibling)
         .toBe(select("rich-title-hide-empty").closest(".form-check"));
   });

   it("noReadersNamesOnlyWhatCanReadThisRun", () => {
      const all = "_#(js:Highlight rules, Hide when missing and Auto symbols read this number.)";
      create();
      expect(driverUsersLine().textContent.trim())
         .toBe("_#(js:Highlight rules and Hide when missing read this number.)");
      create(d => d.cells[0].runs[0].driver = "[x]");
      expect(driverUsersLine().textContent.trim())
         .toBe("_#(js:Highlight rules and Hide when missing read this number.)");
      badgeRun();
      expect(driverUsersLine().textContent.trim()).toBe(all);
      symbolRun();
      choose("rich-title-shape", "UP");
      expect(driverUsersLine().textContent.trim()).toBe(all);
   });

   it("hideLabelFollowsTheSeries", () => {
      symbolRun();
      check("rich-title-hide-empty", true);
      expect(hideLabelText()).toBe("_#(js:Hide when the Driver is missing)");
      expect(driverUsersLine().textContent).toContain("_#(js:Hide when missing)");
      expect(comp.nativeElement.textContent).toContain("_#(js:Empty hides the symbol.)");
      pane.run.foreground = "series:f=Region;v=East";
      comp.detectChanges();
      expect(hideLabelText()).toBe("_#(js:Hide when its series isn't in the chart)");
      expect(driverUsersLine().textContent).not.toContain("_#(js:Hide when missing)");
      expect(comp.nativeElement.textContent).toContain("_#(js:Empty means no change.)");
      expect(comp.nativeElement.textContent).not.toContain("_#(js:Empty hides the symbol.)");
      check("rich-title-hide-empty", false);
      pane.run.foreground = null;
      comp.detectChanges();
      expect(comp.nativeElement.textContent).toContain("_#(js:Empty means no change.)");
   });

   it("polarityNoteOnlyForTheSeededPair", async () => {
      const note = (): HTMLElement => comp.nativeElement.querySelector("#rich-title-polarity-note");
      badgeRun();
      expect(note()).toBeNull();
      choose("rich-title-polarity", "HIGHER_BETTER");
      expect(note().textContent.trim())
         .toBe("_#(js:Sets up the Better and Worse rules under Highlight.)");
      expect(note().classList).toContain("rich-title-why");
      expect(kidsOf("rich-title-polarity").contains(note())).toBe(true);
      badgeRun();
      edited(pane.run);
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("no");
      choose("rich-title-polarity", "HIGHER_WORSE");
      await comp.whenStable();
      comp.detectChanges();
      expect(pane.run.polarity).toBe("HIGHER_WORSE");
      expect(note()).toBeNull();
   });

   it("placeholdersShowTheFallback", () => {
      const placeholder = (id: string): string =>
         comp.nativeElement.querySelector(`#${id} input`).placeholder;
      badgeRun("AUTO");
      expect(placeholder("rich-title-leading-driver")).toBe("_#(js:Empty: the Driver)");
      expect(placeholder("rich-title-driver")).toBe("_#(js:Empty: the value)");
      expect(comp.nativeElement.textContent).not.toContain("_#(js:Empty means the value.)");
      symbolRun();
      expect(placeholder("rich-title-driver")).toBe("");
   });

   it("a badge shows its fields in order", () => {
      badgeRun();
      expect(labels()).toEqual([
         "_#(js:Name)", "_#(js:Type)", "_#(js:Value)", "_#(js:If the value is missing, show)", "_#(js:Format)",
         "_#(js:richTitle.signed)", "_#(js:Font)", "_#(js:Shape)", "_#(js:richTitle.driver)",
         "_#(js:Hide when the value is missing)", "_#(js:Polarity)", "_#(js:Column)",
         "_#(js:Start a new line)"
      ]);
      const leading = select("rich-title-leading");
      expect(Array.from(leading.options).map(o => o.value))
         .toEqual(["NONE", "AUTO", "UP", "DOWN", "FLAT", "DOT"]);
      expect(Array.from(leading.options).map(o => o.textContent.trim())).toEqual([
         "_#(js:None)", "_#(js:Auto)", "_#(js:richTitle.shape.up)", "_#(js:richTitle.shape.down)", "_#(js:Flat)", "_#(js:Dot)"
      ]);
      expect(leading.value).toBe("NONE");
      expect(comp.debugElement.query(By.directive(RichTitleBadgeColorField))).not.toBeNull();
      expect(comp.debugElement.query(By.directive(RichTitleColorField))).toBeNull();
      choose("rich-title-leading", "UP");
      expect(pane.run.shape).toBe("UP");
      choose("rich-title-leading", "NONE");
      expect(pane.run.shape).toBeNull();
   });

   it("a badge sets both colours at once", () => {
      badgeRun();
      const field = comp.debugElement.query(By.directive(RichTitleBadgeColorField));
      field.componentInstance.colorsChange.emit({ background: "tone:good", foreground: "tone:good" });
      expect(pane.run.background).toBe("tone:good");
      expect(pane.run.foreground).toBe("tone:good");
      expect(changed).toBe(1);
   });

   it("passes the tones and dark to the colour fields", () => {
      badgeRun();
      pane.tones = TONES;
      pane.dark = true;
      comp.detectChanges();
      const badge = comp.debugElement.query(By.directive(RichTitleBadgeColorField));
      expect(badge.componentInstance.tones).toBe(TONES);
      expect(badge.componentInstance.dark).toBe(true);
      choose("rich-title-type", "text");
      const field = comp.debugElement.query(By.directive(RichTitleColorField));
      expect(field.componentInstance.tones).toBe(TONES);
      expect(field.componentInstance.role).toBe("text");
   });

   function look(dark: boolean, titleInk: string): void {
      pane.tones = TONES;
      pane.dark = dark;
      pane.titleInk = titleInk;
      comp.detectChanges();
   }

   function clickCustom(): void {
      Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .find(b => b.textContent.trim() === "_#(js:Custom colour)…").click();
      comp.detectChanges();
   }

   it("custom colour seeds the colour an inheriting run shows, dark or light", () => {
      create();
      look(true, "#cac4d0");
      clickCustom();
      expect(pane.run.foreground).toBe("#cac4d0");
      create();
      look(false, "#1d1b20");
      clickCustom();
      expect(pane.run.foreground).toBe("#1d1b20");
   });

   it("custom colour seeds the cell box's text colour over the title's", () => {
      create(d => d.cells[0].box = {
         background: null, foreground: "tone:good", radius: 0,
         padding: { top: 3, left: 8, bottom: 3, right: 8 }, fill: false
      });
      look(true, "#cac4d0");
      clickCustom();
      expect(pane.run.foreground).toBe("#3fbfb2");
   });

   it("custom colour seeds the run's tone or series colour in the chart's look", () => {
      create(d => d.cells[0].runs[0].foreground = "tone:bad");
      look(true, "#cac4d0");
      clickCustom();
      expect(pane.run.foreground).toBe("#e8954a");
      create(d => d.cells[0].runs[0].foreground = "series:f=Region;v=East");
      pane.series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      look(true, "#cac4d0");
      clickCustom();
      expect(pane.run.foreground).toBe("#aa0000");
   });

   it("an info symbol's custom colour seeds its muted ink", () => {
      symbolRun();
      pane.run.shape = "INFO";
      look(true, "#cac4d0");
      clickCustom();
      expect(pane.run.foreground).toBe("#a8a5ad");
   });

   it("a badge's automatic text seeds the run's inherited colour", () => {
      badgeRun();
      pane.run.background = "#123456";
      look(true, "#e6e1e5");
      const badge = comp.debugElement.query(By.directive(RichTitleBadgeColorField));
      expect(badge.componentInstance.inherited).toBe("#e6e1e5");
      const fields = comp.debugElement.queryAll(By.directive(RichTitleColorField))
         .map(d => d.componentInstance as RichTitleColorField);
      expect(fields[1].inherited).toBe("#e6e1e5");
   });

   it("pixels write the run font size", () => {
      symbolRun();
      expect(select("rich-title-size-mode").value).toBe("title");
      expect(comp.nativeElement.querySelector("#rich-title-size")).toBeNull();
      choose("rich-title-size-mode", "pixels");
      expect(pane.run.font).not.toBeNull();
      const size: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-size");
      expect([size.min, size.max, size.step]).toEqual(["1", "999", "1"]);
      expect(size.getAttribute("aria-label")).toBe("_#(js:Size in pixels)");
      size.value = "16";
      size.dispatchEvent(new Event("input"));
      expect(pane.run.font.fontSize).toBe("16");
      const emitted = changed;

      for(const bad of ["16.5", "0", "", "1000"]) {
         size.value = bad;
         size.dispatchEvent(new Event("input"));
         expect(pane.run.font.fontSize).toBe("16");
         expect(size.value).toBe(bad);
         size.dispatchEvent(new Event("change"));
         expect(size.value).toBe("16");
         size.value = bad;
         size.dispatchEvent(new Event("blur"));
         expect(size.value).toBe("16");
      }

      expect(changed).toBe(emitted);
      size.value = "24";
      size.dispatchEvent(new Event("input"));
      expect(pane.run.font.fontSize).toBe("24");
      size.dispatchEvent(new Event("change"));
      expect(size.value).toBe("24");
      size.value = "16";
      size.dispatchEvent(new Event("input"));
      size.value = "999";
      size.dispatchEvent(new Event("input"));
      expect(pane.run.font.fontSize).toBe("999");
      choose("rich-title-size-mode", "title");
      expect(pane.run.font).toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-size")).toBeNull();
   });

   it("an empty driver stores null", () => {
      symbolRun();
      const box = comp.debugElement.query(By.css("#rich-title-driver")).componentInstance;
      box.valueChange.emit(" [v] ");
      expect(pane.run.driver).toBe(" [v] ");
      box.valueChange.emit("   ");
      expect(pane.run.driver).toBeNull();
      box.valueChange.emit("[w]");
      box.valueChange.emit("");
      expect(pane.run.driver).toBeNull();
      expect(changed).toBe(4);
   });

   it("focusValue focuses the driver of a symbol", () => {
      symbolRun();
      document.body.appendChild(comp.nativeElement);
      pane.focusValue();
      const driver = comp.nativeElement.querySelector("#rich-title-driver input");
      expect(driver).not.toBeNull();
      expect(document.activeElement).toBe(driver);
      comp.nativeElement.remove();
   });

   it("focusValue focuses the shape of an info symbol, which shows no driver", () => {
      symbolRun();
      pane.run.shape = "INFO";
      comp.detectChanges();
      document.body.appendChild(comp.nativeElement);
      expect(comp.nativeElement.querySelector("#rich-title-driver")).toBeNull();
      pane.focusValue();
      expect(document.activeElement).toBe(comp.nativeElement.querySelector("#rich-title-shape"));
      comp.nativeElement.remove();
   });

   it("focusValue focuses the value of a badge", () => {
      badgeRun("DOWN");
      document.body.appendChild(comp.nativeElement);
      pane.focusValue();
      expect(document.activeElement)
         .toBe(comp.nativeElement.querySelector("#rich-title-value input"));
      comp.nativeElement.remove();
   });

   it("focusValue focuses an expression's value without selecting it", () => {
      create(d => d.cells[0].runs[0].value = "=Text1.value");
      document.body.appendChild(comp.nativeElement);
      const input: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-value input");
      const selected = vi.spyOn(input, "select");
      pane.focusValue(true);
      expect(document.activeElement).toBe(input);
      expect(selected).not.toHaveBeenCalled();
      comp.nativeElement.remove();
   });

   it("focusValue(true) selects the text of the value input", () => {
      create();
      document.body.appendChild(comp.nativeElement);
      pane.focusValue(true);
      const input: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-value input");
      expect(document.activeElement).toBe(input);
      expect(input.selectionStart).toBe(0);
      expect(input.selectionEnd).toBe(input.value.length);
      expect(input.value.length).toBeGreaterThan(0);
      comp.nativeElement.remove();
   });

   it("focusValue(true) keeps the text selected after the combo box writes its value", async() => {
      badgeRun("DOWN");
      document.body.appendChild(comp.nativeElement);
      pane.run.type = "symbol";
      comp.detectChanges();
      const selected: string[] = [];
      const spy = vi.spyOn(HTMLInputElement.prototype, "select")
         .mockImplementation(function(this: HTMLInputElement) { selected.push(this.value); });
      await new Promise<void>(resolve => setTimeout(() => {
         const next = run("r9", "Text");
         pane.cell.runs.push(next);
         pane.run = next;
         comp.detectChanges();
         pane.focusValue(true);
         resolve();
      }));
      await comp.whenStable();
      await new Promise(resolve => setTimeout(resolve));
      spy.mockRestore();
      const input: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-value input");
      expect(input.value).toBe("Text");
      expect(selected.length).toBeGreaterThan(0);
      expect(selected[selected.length - 1]).toBe("Text");
   });

   it("focusValue focuses the value of a text run", () => {
      create();
      document.body.appendChild(comp.nativeElement);
      pane.focusValue();
      expect(document.activeElement)
         .toBe(comp.nativeElement.querySelector("#rich-title-value input"));
      comp.nativeElement.remove();
   });

   function check(id: string, on: boolean): void {
      const box: HTMLInputElement = comp.nativeElement.querySelector("#" + id);
      box.checked = on;
      box.dispatchEvent(new Event("change"));
      comp.detectChanges();
   }

   function edited(r: RichTitleRunDraft): void {
      r.highlights = [{
         name: "Mine", conditions: [], foreground: "tone:good", background: null, font: null
      }];
   }

   it("the plus sign box shows for text and badges and is left out when off", () => {
      create();
      const box = (): HTMLInputElement => comp.nativeElement.querySelector("#rich-title-signed");
      expect(box().labels[0].textContent.trim()).toBe("_#(js:richTitle.signed)");
      expect(box().checked).toBe(false);
      box().click();
      comp.detectChanges();
      expect(pane.run.signed).toBe(true);
      expect(changed).toBe(1);
      badgeRun();
      pane.run.signed = true;
      comp.detectChanges();
      expect(box().checked).toBe(true);
      box().click();
      comp.detectChanges();
      expect("signed" in pane.run).toBe(false);
      symbolRun();
      expect(box()).toBeNull();
   });

   it("an unknown finding shows its message, and one without text adds no line", () => {
      create();
      const later: any[] = [
         { kind: "COMPARISON", field: "VALUE", message: "Date comparison is off." },
         { kind: "LATER", field: "VALUE" }, { kind: "LATER" }
      ];
      comp.componentRef.setInput("findings", later);
      comp.detectChanges();
      const notes = Array.from<HTMLElement>(
         comp.nativeElement.querySelectorAll(".rich-title-field-note")).map(n => n.textContent.trim());
      expect(notes).toEqual(["Date comparison is off."]);
   });

   it("the Value run box shows only for a text run", () => {
      create();
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-value-run");
      expect(box).not.toBeNull();
      expect(box.checked).toBe(false);
      expect(box.labels[0].textContent.trim())
         .toBe("_#(js:Shrink when narrow, never cut off)");
      symbolRun();
      expect(comp.nativeElement.querySelector("#rich-title-value-run")).toBeNull();
      badgeRun();
      expect(comp.nativeElement.querySelector("#rich-title-value-run")).toBeNull();
   });

   it("each option explains itself on hover, on its field and its label", () => {
      const hover = (id: string): string[] => {
         const el: HTMLInputElement = comp.nativeElement.querySelector("#" + id);
         return [el.title, el.labels[0].title];
      };
      const comboHover = (id: string): string[] => {
         const box: HTMLElement = comp.nativeElement.querySelector("#" + id);
         return [box.querySelector("input").title, box.parentElement.querySelector("label").title];
      };
      const twice = (text: string) => [text, text];

      create(d => d.cells[0].runs[0].driver = "[x]");
      expect(comboHover("rich-title-driver")).toEqual(twice("_#(js:The number that highlight rules, Hide and Auto symbols check, so the run can react to a value it doesn't show.)"));
      expect(hover("rich-title-null-text")).toEqual(twice("_#(js:Shown in place of a missing value. Leave blank to show a dash.)"));
      expect(hover("rich-title-value-run")).toEqual(twice("_#(js:For a key number. In a narrow Fill column, text after this run is cut first. Then the run shrinks, but not below the title font size, and a number of 1,000 or more takes a short form such as 4.82M.)"));
      expect(hover("rich-title-hide-empty")).toEqual(twice("_#(js:Missing means empty, NaN or infinite; a series is missing when it isn't in the chart. A line or cell left empty takes no space.)"));
      expect(hover("rich-title-break")).toEqual(twice("_#(js:Puts this run and the runs after it on the next line of the same cell.)"));
      const inherit: HTMLButtonElement =
         comp.nativeElement.querySelector("rich-title-color-field .rich-title-color-choice");
      expect(inherit.textContent.trim()).toBe("_#(js:Inherit)");
      expect(inherit.title).toBe("_#(js:Uses the cell box's text colour if it has one, otherwise the title's text colour.)");

      symbolRun();
      expect(hover("rich-title-shape")).toEqual(twice("_#(js:Auto follows the Driver: up above zero, down below zero, flat at zero or with no number.)"));

      badgeRun("AUTO");
      expect(comboHover("rich-title-leading-driver")).toEqual(twice("_#(js:The number the leading Auto symbol follows: up above zero, down below zero, flat at zero or with no number.)"));
      expect(hover("rich-title-polarity")).toEqual(twice("_#(js:Whether a rise is good or bad. Choosing one sets up Better and Worse highlight rules that colour the badge.)"));
   });

   it("checking Value run sets it and emits changed", () => {
      create();
      check("rich-title-value-run", true);
      expect(pane.run.valueRun).toBe(true);
      expect(changed).toBe(1);
      check("rich-title-value-run", false);
      expect(pane.run.valueRun).toBe(false);
      expect(changed).toBe(2);
   });

   it("hideWhenEmptyOnEveryKind", () => {
      const value = "_#(js:Hide when the value is missing)";
      const driver = "_#(js:Hide when the Driver is missing)";
      const kinds: [() => void, string][] = [
         [() => create(), value], [symbolRun, driver], [() => badgeRun(), value]
      ];

      for(const [make, label] of kinds) {
         make();
         const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-hide-empty");
         expect(box.checked).toBe(false);
         expect(box.labels[0].textContent.trim()).toBe(label);
         const before = changed;
         check("rich-title-hide-empty", true);
         expect(pane.run.hideWhenEmpty).toBe(true);
         check("rich-title-hide-empty", false);
         expect(pane.run.hideWhenEmpty).toBe(false);
         expect(changed).toBe(before + 2);
      }
   });

   it("onlyABadgeHasPolarity", () => {
      create();
      expect(select("rich-title-polarity")).toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-state-word")).toBeNull();
      symbolRun();
      expect(select("rich-title-polarity")).toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-state-word")).toBeNull();
      badgeRun();
      expect(comp.nativeElement.querySelector("#rich-title-state-word")).toBeNull();
      const polarity = select("rich-title-polarity");
      expect(Array.from(polarity.options).map(o => o.value))
         .toEqual(["NONE", "HIGHER_BETTER", "HIGHER_WORSE"]);
      expect(Array.from(polarity.options).map(o => o.textContent.trim()))
         .toEqual(["_#(js:None)", "_#(js:Higher is better)", "_#(js:Higher is worse)"]);
      expect(polarity.value).toBe("NONE");
   });

   it("pickingADirectionSeedsThePair", async () => {
      badgeRun();
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog");
      choose("rich-title-polarity", "HIGHER_WORSE");
      await comp.whenStable();
      expect(confirm).not.toHaveBeenCalled();
      expect(pane.run.polarity).toBe("HIGHER_WORSE");
      expect(pane.run.highlights.map(r => r.name)).toEqual(["Worse", "Better"]);
      expect(changed).toBe(1);
      choose("rich-title-polarity", "NONE");
      expect(pane.run.polarity).toBeNull();
      expect(pane.run.highlights).toEqual([]);
   });

   it("editedRulesAskAndNoKeepsThem", async () => {
      badgeRun();
      edited(pane.run);
      const rules = pane.run.highlights;
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("no");
      choose("rich-title-polarity", "HIGHER_BETTER");
      await comp.whenStable();
      expect(confirm).toHaveBeenCalledTimes(1);
      expect(confirm.mock.calls[0][1]).toBe("_#(js:Polarity)");
      expect(confirm.mock.calls[0][2])
         .toBe("_#(js:Replace this badge's rules with the Better / Worse pair?)");
      expect(confirm.mock.calls[0][3]).toEqual({"yes": "_#(js:Yes)", "no": "_#(js:No)"});
      expect(pane.run.highlights).toBe(rules);
      expect(pane.run.polarity).toBe("HIGHER_BETTER");
      expect(changed).toBe(1);
   });

   it("aDismissedConfirmChangesNothing", async () => {
      badgeRun();
      edited(pane.run);
      pane.run.polarity = "HIGHER_WORSE";
      comp.detectChanges();
      const rules = pane.run.highlights;
      const names = rules.map(r => r.name);
      vi.spyOn(ComponentTool, "showConfirmDialog").mockRejectedValue("dismissed");
      choose("rich-title-polarity", "HIGHER_BETTER");
      await comp.whenStable();
      expect(pane.run.highlights).toBe(rules);
      expect(rules.map(r => r.name)).toEqual(names);
      expect(pane.run.polarity).toBe("HIGHER_WORSE");
      expect(select("rich-title-polarity").value).toBe("HIGHER_WORSE");
      expect(changed).toBe(0);
   });

   it("yesReplacesThem", async () => {
      badgeRun();
      edited(pane.run);
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("yes");
      choose("rich-title-polarity", "HIGHER_BETTER");
      await comp.whenStable();
      expect(pane.run.polarity).toBe("HIGHER_BETTER");
      expect(pane.run.highlights.map(r => r.name)).toEqual(["Better", "Worse"]);
      expect(changed).toBe(1);
   });

   it("followsShowsOnlyForAnAutoLeadingSymbol", () => {
      badgeRun();
      expect(comp.nativeElement.querySelector("#rich-title-leading-driver")).toBeNull();
      choose("rich-title-leading", "AUTO");
      expect(comp.nativeElement.querySelector("#rich-title-leading-driver")).not.toBeNull();
      const box = comp.debugElement.query(By.css("#rich-title-leading-driver")).componentInstance;
      const before = changed;
      box.valueChange.emit(" [v] ");
      expect(pane.run.leadingDriver).toBe(" [v] ");
      box.valueChange.emit("  ");
      expect(pane.run.leadingDriver).toBeNull();
      expect(changed).toBe(before + 2);
      box.valueChange.emit("[w]");
      choose("rich-title-leading", "UP");
      expect(comp.nativeElement.querySelector("#rich-title-leading-driver")).toBeNull();
      expect(pane.run.leadingDriver).toBe("[w]");
      symbolRun();
      expect(comp.nativeElement.querySelector("#rich-title-leading-driver")).toBeNull();
   });

   it("never shows the run id", () => {
      create();
      expect(comp.nativeElement.textContent).not.toContain("r1");
      expect(comp.nativeElement.querySelector("[value='r1']")).toBeNull();
   });

   function tooltip(): HTMLTextAreaElement {
      return comp.nativeElement.querySelector("textarea#rich-title-tooltip");
   }

   it("INFO shows Tooltip and hides Driver and Hide when empty", () => {
      symbolRun();
      expect(tooltip()).toBeNull();
      pane.run.hideWhenEmpty = true;
      pane.run.driver = "[x]";
      choose("rich-title-shape", "INFO");
      expect(pane.run.shape).toBe("INFO");
      expect(labels()).toEqual([
         "_#(js:Name)", "_#(js:Type)", "_#(js:Shape)", "_#(js:Tooltip)", "_#(js:Export info text as footnote)",
         "_#(js:Size)", "_#(js:Column)", "_#(js:Start a new line)"
      ]);
      expect(comp.nativeElement.querySelector("#rich-title-driver")).toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-hide-empty")).toBeNull();
      expect(tooltip()).not.toBeNull();
      expect(tooltip().labels[0].textContent.trim()).toBe("_#(js:Tooltip)");
      expect(tooltip().value).toBe("");
      const before = changed;
      tooltip().value = "Revenue this month\nfrom customers";
      tooltip().dispatchEvent(new Event("input"));
      expect(pane.run.tooltip).toBe("Revenue this month\nfrom customers");
      tooltip().value = "";
      tooltip().dispatchEvent(new Event("input"));
      expect(pane.run.tooltip).toBeNull();
      expect(changed).toBe(before + 2);
      // the hidden fields keep their values
      expect(pane.run.driver).toBe("[x]");
      expect(pane.run.hideWhenEmpty).toBe(true);
      choose("rich-title-shape", "AUTO");
      expect(tooltip()).toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-driver")).not.toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-hide-empty")).not.toBeNull();
   });

   it("an INFO symbol shows its stored tooltip", () => {
      create(d => {
         const r = d.cells[0].runs[0];
         r.type = "symbol";
         r.shape = "INFO";
         r.tooltip = "=[x]";
      });
      expect(tooltip().value).toBe("=[x]");
   });

   it("the tooltip expression button opens the formula editor", () => {
      create(d => {
         const r = d.cells[0].runs[0];
         r.type = "symbol";
         r.shape = "INFO";
         r.tooltip = "=sum(x)";
      });
      const editor: any = {};
      let commit: (value: any) => any = null;
      const show = vi.spyOn(ComponentTool, "showDialog")
         .mockImplementation((_m: any, _t: any, onCommit: (value: any) => any) => {
            commit = onCommit;
            return editor;
         });
      const edit: HTMLButtonElement = comp.nativeElement.querySelector("#rich-title-tooltip-expression");
      expect(edit.getAttribute("aria-label")).toBe("_#(js:Expression)");
      edit.click();
      expect(show).toHaveBeenCalledTimes(1);
      expect(editor.expression).toBe("sum(x)");
      expect(editor.vsId).toBe("vs1");
      const before = changed;
      commit({ expression: "avg(y)" });
      expect(pane.run.tooltip).toBe("=avg(y)");
      expect(changed).toBe(before + 1);
      commit({ expression: "  " });
      expect(pane.run.tooltip).toBeNull();
      pane.run.tooltip = "Plain words";
      edit.click();
      expect(editor.expression).toBe("");
   });

   it("an empty formula result keeps a literal tooltip", () => {
      create(d => {
         const r = d.cells[0].runs[0];
         r.type = "symbol";
         r.shape = "INFO";
         r.tooltip = "Plain words";
      });
      let commit: (value: any) => any = null;
      vi.spyOn(ComponentTool, "showDialog")
         .mockImplementation((_m: any, _t: any, onCommit: (value: any) => any) => {
            commit = onCommit;
            return {} as any;
         });
      comp.nativeElement.querySelector("#rich-title-tooltip-expression").click();
      commit({ expression: "" });
      expect(pane.run.tooltip).toBe("Plain words");
      expect(changed).toBe(0);
      commit({ expression: "len(x)" });
      expect(pane.run.tooltip).toBe("=len(x)");
   });

   it("a badge gets no series", () => {
      const series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      create();
      pane.series = series;
      comp.detectChanges();
      expect(comp.debugElement.query(By.directive(RichTitleColorField)).componentInstance.series)
         .toBe(series);
      symbolRun();
      pane.series = series;
      comp.detectChanges();
      expect(comp.debugElement.query(By.directive(RichTitleColorField)).componentInstance.series)
         .toBe(series);
      badgeRun();
      pane.series = series;
      comp.detectChanges();
      expect(comp.debugElement.query(By.directive(RichTitleColorField))).toBeNull();
      expect(comp.debugElement.query(By.directive(RichTitleBadgeColorField))).not.toBeNull();
      expect(comp.nativeElement.textContent).not.toContain("_#(js:Series)");
   });

   function keyRun(): void {
      create(d => d.cells[0].runs[0] = {
         type: "key", id: "k1", value: "", nullText: null, format: null, font: null,
         foreground: null, breakBefore: false
      });
   }

   it("keyShowsFontColourAndPlacementOnly", () => {
      keyRun();
      expect(headings()).toEqual(["_#(js:Content)", "_#(js:Colour)", "_#(js:Place in title)"]);
      expect(labels()).toEqual(["_#(js:Name)", "_#(js:Font)", "_#(js:Column)", "_#(js:Start a new line)"]);

      for(const id of [
         "rich-title-type", "rich-title-value", "rich-title-null-text", "rich-title-format-mode",
         "rich-title-driver", "rich-title-driver-line", "rich-title-driver-users",
         "rich-title-hide-empty", "rich-title-polarity", "rich-title-value-run",
         "rich-title-space-before", "rich-title-shape", "rich-title-leading"
      ])
      {
         expect(comp.nativeElement.querySelector("#" + id), id).toBeNull();
      }

      pane.series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      comp.detectChanges();
      const field = comp.debugElement.query(By.directive(RichTitleColorField));
      expect(field.componentInstance.series).toBeNull();
      expect(comp.debugElement.query(By.directive(RichTitleBadgeColorField))).toBeNull();
      expect(comp.nativeElement.textContent).not.toContain("_#(js:Series)");
      choose("rich-title-font-mode", "custom");
      expect(pane.run.font).not.toBeNull();
      expect(comp.nativeElement.querySelector("font-pane")).not.toBeNull();
      expect(changed).toBe(1);
   });

   function colourButton(text: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(
         comp.nativeElement.querySelectorAll("rich-title-color-field button"))
         .find(b => b.textContent.trim() === text);
   }

   it("a key shows no Inherit chip and Muted selected", () => {
      keyRun();
      expect(colourButton("_#(js:Inherit)")).toBeUndefined();
      const muted = colourButton("_#(js:Muted)");
      expect(muted.classList.contains("active")).toBe(true);
      expect(muted.getAttribute("aria-pressed")).toBe("true");
   });

   it("choosing Muted on a key leaves it without a colour", () => {
      keyRun();
      pane.run.foreground = "tone:good";
      comp.detectChanges();
      colourButton("_#(js:Muted)").click();
      comp.detectChanges();
      expect(pane.run.foreground).toBeNull();
   });

   it("a text run with no colour still shows Inherit selected", () => {
      create();
      const inherit = colourButton("_#(js:Inherit)");
      expect(inherit.getAttribute("aria-pressed")).toBe("true");
      expect(colourButton("_#(js:Muted)").getAttribute("aria-pressed")).toBe("false");
   });

   function infoRun(): void {
      symbolRun();
      pane.run.shape = "INFO";
      comp.detectChanges();
   }

   it("an info symbol shows no Inherit chip and Muted selected", () => {
      infoRun();
      expect(colourButton("_#(js:Inherit)")).toBeUndefined();
      const muted = colourButton("_#(js:Muted)");
      expect(muted.classList.contains("active")).toBe(true);
      expect(muted.getAttribute("aria-pressed")).toBe("true");
   });

   it("choosing Muted on an info symbol leaves it without a colour", () => {
      infoRun();
      pane.run.foreground = "tone:good";
      comp.detectChanges();
      colourButton("_#(js:Muted)").click();
      comp.detectChanges();
      expect(pane.run.foreground).toBeNull();
   });

   it("an info symbol keeps the Series choice", () => {
      infoRun();
      pane.series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      comp.detectChanges();
      expect(colourButton("_#(js:Series)")).toBeDefined();
   });

   it("a dot symbol with no colour still shows Inherit selected", () => {
      symbolRun();
      pane.run.shape = "DOT";
      comp.detectChanges();
      expect(colourButton("_#(js:Inherit)").getAttribute("aria-pressed")).toBe("true");
      expect(colourButton("_#(js:Muted)").getAttribute("aria-pressed")).toBe("false");
   });

   it("a key's custom colour seeds its muted ink", () => {
      keyRun();
      look(true, "#cac4d0");
      clickCustom();
      expect(pane.run.foreground).toBe("#a8a5ad");
   });

   it("keyEmptyNoteShows", () => {
      const note = "_#(js:This chart has no colour legend, so the title's legend is empty.)";
      keyRun();
      expect(comp.nativeElement.textContent).not.toContain(note);
      pane.keyEmpty = true;
      comp.detectChanges();
      expect(comp.nativeElement.textContent).toContain(note);
      create();
      pane.keyEmpty = true;
      comp.detectChanges();
      expect(comp.nativeElement.textContent).not.toContain(note);
   });

   it("focusValue focuses the font of a key, which shows no value", () => {
      keyRun();
      document.body.appendChild(comp.nativeElement);
      pane.focusValue(true);
      expect(document.activeElement).toBe(select("rich-title-font-mode"));
      comp.nativeElement.remove();
   });

   it("Add a dot inserts a bound dot before the run", () => {
      create(d => {
         const r = d.cells[0].runs[0];
         r.foreground = "series:f=Region;v=East";
         r.hideWhenEmpty = true;
      });
      const add = (): HTMLButtonElement => comp.nativeElement.querySelector("#rich-title-add-dot");
      expect(add()).not.toBeNull();
      expect(add().getAttribute("type")).toBe("button");
      expect(add().textContent.trim()).toBe("_#(js:Add a dot before it)");
      add().click();
      comp.detectChanges();
      const runs = draft.cells[0].runs;
      expect(runs.length).toBe(2);
      expect(runs[1]).toBe(pane.run);
      expect(runs[0].type).toBe("symbol");
      expect(runs[0].shape).toBe("DOT");
      expect(runs[0].foreground).toBe("series:f=Region;v=East");
      expect(runs[0].hideWhenEmpty).toBe(true);
      expect(runs[0].id).toBe("r3");
      expect(changed).toBe(1);
      expect(add()).toBeNull();
   });

   it("Add a dot at the cap says why", () => {
      create(d => {
         d.cells[0].runs = Array.from({ length: 12 }, (_, i) => run("f" + i, "v"));
         d.cells[0].runs[5].foreground = "series:f=Region;v=East";
      });
      pane.run = draft.cells[0].runs[5];
      comp.detectChanges();
      const note = () => comp.nativeElement.querySelector(".rich-title-add-dot-cap");
      expect(note()).toBeNull();
      comp.nativeElement.querySelector("#rich-title-add-dot").click();
      comp.detectChanges();
      expect(changed).toBe(0);
      expect(draft.cells[0].runs.length).toBe(12);
      expect(note().textContent.trim()).toBe("_#(js:A cell can have at most 12 runs.)");
      // another run of the cell shows no note
      draft.cells[0].runs[6].foreground = "series:f=Region;v=West";
      pane.run = draft.cells[0].runs[6];
      comp.detectChanges();
      expect(note()).toBeNull();
      // room again: the dot goes in and the note goes away
      pane.run = draft.cells[0].runs[5];
      draft.cells[0].runs.splice(0, 1);
      comp.detectChanges();
      comp.nativeElement.querySelector("#rich-title-add-dot").click();
      comp.detectChanges();
      expect(changed).toBe(1);
      expect(note()).toBeNull();
   });

   it("Add a dot shows only under a series-bound text run", () => {
      create(d => d.cells[0].runs[0].foreground = "tone:good");
      expect(comp.nativeElement.querySelector("#rich-title-add-dot")).toBeNull();
      create(d => {
         const r = d.cells[0].runs[0];
         r.type = "symbol";
         r.shape = "DOT";
         r.foreground = "series:f=Region;v=East";
      });
      expect(comp.nativeElement.querySelector("#rich-title-add-dot")).toBeNull();
   });

   it("an info symbol never leads a badge", () => {
      badgeRun();
      expect(Array.from(select("rich-title-leading").options).map(o => o.value))
         .not.toContain("INFO");
   });

   function notesUnder(id: string): string[] {
      const field = comp.nativeElement.querySelector("#" + id).closest(".shell-form-row--field");
      return Array.from<HTMLElement>(field.querySelectorAll(".rich-title-field-note"))
         .map(n => n.textContent.replace(/\s+/g, " ").trim());
   }

   function buttonByText(text: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .find(b => b.textContent.trim() === text);
   }

   it("findingsShowUnderTheirFields", () => {
      create();
      pane.findings = [
         { kind: "GLYPH", field: "VALUE", chars: "▲", family: "Arial" },
         { kind: "FONT", field: "FONT", family: "Zed" },
         { kind: "GLYPH", field: "NULL_TEXT", chars: "▼", family: "Arial" },
         { kind: "SCRIPT", field: "DRIVER", message: "boom" },
         { kind: "GLYPH", field: "VALUE", rule: "r1", chars: "★", family: "Arial" }
      ];
      pane.run.font = { fontFamily: "Zed", fontSize: "12", fontStyle: "normal",
         fontUnderline: "normal", fontStrikethrough: "normal", fontWeight: "normal" } as FontInfo;
      comp.detectChanges();
      expect(notesUnder("rich-title-value")).toEqual([findingText(pane.findings[0])]);
      expect(notesUnder("rich-title-null-text")).toEqual([findingText(pane.findings[2])]);
      // an open font pane comes before the font findings
      expect(notesUnder("rich-title-font-mode")).toEqual([]);
      const fontKids = kidsOf("rich-title-font-mode");
      const fontNote = fontKids.lastElementChild;
      expect(fontNote.classList.contains("rich-title-field-note")).toBe(true);
      expect(fontNote.textContent.replace(/\s+/g, " ").trim()).toBe(findingText(pane.findings[1]));
      expect(fontKids.querySelector("font-pane").compareDocumentPosition(fontNote)
         & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      pane.run.font = null;
      comp.detectChanges();
      expect(notesUnder("rich-title-font-mode")).toEqual([findingText(pane.findings[1])]);
      const driver = pane.findings[3];
      symbolRun();
      pane.findings = [driver];
      comp.detectChanges();
      expect(notesUnder("rich-title-driver")).toEqual([findingText(driver)]);
   });

   it("thePointerButtonFixesAndSelects", () => {
      create(d => d.cells[0].runs[0].value = "Revenue ▲ 12%");
      const selected: any[] = [];
      pane.selectRun.subscribe(e => selected.push(e));
      expect(notesUnder("rich-title-value")[0]).toContain("_#(js:For a direction that follows the data, use an Auto symbol.)");
      buttonByText("_#(js:Use the Up symbol)").click();
      comp.detectChanges();
      expect(draft.cells[0].runs.length).toBe(3);
      expect(changed).toBe(1);
      expect(selected.length).toBe(1);
      expect(selected[0].run).toBe(draft.cells[0].runs[1]);
      expect(selected[0].run.type).toBe("symbol");
      expect(selected[0].focus).toBe(true);
   });

   it("theLeadingButtonFixesAndFocuses", () => {
      badgeRun();
      pane.run.value = "▼ 3 pts";
      comp.detectChanges();
      const selected: any[] = [];
      pane.selectRun.subscribe(e => selected.push(e));
      buttonByText("_#(js:Use as leading symbol)").click();
      comp.detectChanges();
      expect(pane.run.value).toBe("3 pts");
      expect(pane.run.shape).toBe("DOWN");
      expect(selected).toEqual([{ run: pane.run, focus: true }]);
   });

   it("a full cell shows the cap text in place of the pointer button", () => {
      create(d => {
         d.cells[0].runs = Array.from({ length: 12 }, (_, i) => run("f" + i, "v"));
         d.cells[0].runs[0].value = "Revenue ▲ 12%";
      });
      expect(buttonByText("_#(js:Use the Up symbol)")).toBeUndefined();
      expect(comp.nativeElement.querySelector(".rich-title-pointer-cap").textContent.trim())
         .toBe("_#(js:A cell can have at most 12 runs.)");
   });

   it("theExpressionButtonInsertsAnAutoSymbol", () => {
      create(d => d.cells[0].runs[0].value = "='▲'");
      const selected: any[] = [];
      pane.selectRun.subscribe(e => selected.push(e));
      buttonByText("+ _#(js:Auto symbol before it)").click();
      comp.detectChanges();
      const runs = draft.cells[0].runs;
      expect(runs.length).toBe(2);
      expect(runs[0].type).toBe("symbol");
      expect(runs[0].shape).toBe("AUTO");
      expect(changed).toBe(1);
      expect(selected[0].run).toBe(runs[0]);
      expect(selected[0].focus).toBe(true);
   });

   it("textValueMenu", () => {
      create();
      pane.textValues = [
         { name: "Text3", label: "Sum(Amount)", hidden: false },
         { name: "Gauge1", label: "Average(Qty)", hidden: true }
      ];
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-text-values")).toBeNull();
      buttonByText("_#(js:Use a Text value) ▾").click();
      comp.detectChanges();
      const items = Array.from<HTMLElement>(
         comp.nativeElement.querySelectorAll(".rich-title-text-value-item"))
         .map(b => b.textContent.trim());
      expect(items).toEqual(["Text3 · Sum(Amount)",
         "Gauge1 · Average(Qty) (_#(js:hidden))"]);
      comp.nativeElement.querySelector(".rich-title-text-value-item").click();
      comp.detectChanges();
      expect(pane.run.value).toBe("=Text3.value");
      expect(changed).toBe(1);
      expect(comp.nativeElement.querySelector(".rich-title-text-values")).toBeNull();
      pane.textValues = [];
      buttonByText("_#(js:Use a Text value) ▾").click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-text-values-empty").textContent.trim())
         .toBe("_#(js:No output is bound to one aggregate value.)");
   });

   it("a Text value fills the driver", () => {
      symbolRun();
      pane.textValues = [{ name: "Text3", label: "Sum(Amount)", hidden: false }];
      pane.useTextValue("driver", "Text3");
      expect(pane.run.driver).toBe("=Text3.value");
      pane.useTextValue("leadingDriver", "Text3");
      expect(pane.run.leadingDriver).toBe("=Text3.value");
   });

   it("aPickedTextValueReturnsFocusToItsToggle", () => {
      create();
      document.body.appendChild(comp.nativeElement);
      pane.textValues = [{ name: "Text3", label: "Sum(Amount)", hidden: false }];
      comp.detectChanges();
      const toggle = (id: string): HTMLButtonElement => comp.nativeElement.querySelector("#" + id)
         .closest(".shell-form-row--field").querySelector(".rich-title-text-values-link");
      toggle("rich-title-value").click();
      comp.detectChanges();
      const item: HTMLButtonElement =
         comp.nativeElement.querySelector(".rich-title-text-value-item");
      item.focus();
      item.click();
      comp.detectChanges();
      expect(pane.run.value).toBe("=Text3.value");
      expect(comp.nativeElement.querySelector(".rich-title-text-value-item")).toBeNull();
      expect(document.activeElement).toBe(toggle("rich-title-value"));
      comp.nativeElement.remove();
   });

   it("aPickedDriverValueReturnsFocusToTheDriverToggle", () => {
      symbolRun();
      document.body.appendChild(comp.nativeElement);
      pane.textValues = [{ name: "Text3", label: "Sum(Amount)", hidden: false }];
      comp.detectChanges();
      const toggle: HTMLButtonElement = comp.nativeElement.querySelector("#rich-title-driver")
         .closest(".shell-form-row--field").querySelector(".rich-title-text-values-link");
      toggle.click();
      comp.detectChanges();
      const item: HTMLButtonElement =
         comp.nativeElement.querySelector(".rich-title-text-value-item");
      item.focus();
      item.click();
      comp.detectChanges();
      expect(pane.run.driver).toBe("=Text3.value");
      expect(document.activeElement).toBe(toggle);
      comp.nativeElement.remove();
   });

   it("tipsToggle", () => {
      create();
      expect(comp.nativeElement.querySelector(".rich-title-tips")).toBeNull();
      buttonByText("_#(js:Expression tips)").click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-tips").textContent)
         .toContain("=Text3.value.");
      expect(comp.nativeElement.querySelector(".rich-title-tips").textContent)
         .toContain("_#(js:Small tables only:) count(Orders['Status?Status == \"open\"']) _#(js:reads every row, about 30 ms per 4,000 rows, with no materialized view.)");
      pane.run = draft.cells[1].runs[0];
      pane.cell = draft.cells[1];
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-tips")).not.toBeNull();
      buttonByText("_#(js:Hide tips)").click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-tips")).toBeNull();
   });

   it("tipsRenderOnceUnderTheClickedLink", () => {
      badgeRun("AUTO");
      const tips = () => Array.from<HTMLElement>(
         comp.nativeElement.querySelectorAll(".rich-title-tips"));
      const driverLink: HTMLButtonElement = comp.nativeElement.querySelector("#rich-title-driver")
         .closest(".shell-form-row--field").querySelector(".rich-title-tips-link");
      driverLink.click();
      comp.detectChanges();
      expect(tips().length).toBe(1);
      expect(comp.nativeElement.querySelector("#rich-title-driver")
         .closest(".shell-form-row--field").contains(tips()[0])).toBe(true);
      pane.run = draft.cells[1].runs[0];
      pane.cell = draft.cells[1];
      comp.detectChanges();
      expect(tips().length).toBe(1);
      expect(comp.nativeElement.querySelector("#rich-title-value")
         .closest(".shell-form-row--field").contains(tips()[0])).toBe(true);
   });

   it("trapNotes", () => {
      symbolRun();
      pane.run.driver = "=sum(Orders, 'Amount', 'x')";
      comp.detectChanges();
      expect(notesUnder("rich-title-driver")).toEqual([trapText("aggregate")]);
      pane.run.driver = null;
      comp.detectChanges();
      expect(notesUnder("rich-title-driver")).toEqual([]);
   });

   it("formulaEditorGetsTheChart", () => {
      create();
      pane.objectId = "Chart1";
      comp.detectChanges();
      const combo = comp.debugElement.query(By.css("#rich-title-value")).componentInstance;
      expect(combo.assemblyName).toBe("Chart1");
      symbolRun();
      pane.objectId = "Chart1";
      pane.run.shape = "INFO";
      comp.detectChanges();
      const editor: any = {};
      vi.spyOn(ComponentTool, "showDialog").mockReturnValue(editor);
      comp.nativeElement.querySelector("#rich-title-tooltip-expression").click();
      expect(editor.assemblyName).toBe("Chart1");
   });

   describe("progress run", () => {
      // in the Fill column unless another cell is given
      function progressRun(extra: Partial<RichTitleRunDraft> = {}, cellIndex: number = 0): void {
         create(d => d.cells[cellIndex].runs[0] = {
            type: "progress", id: "p1", value: "=Text1.value", target: "100", nullText: null,
            format: null, font: null, foreground: null, breakBefore: false, barWidth: 0,
            barHeight: 8, track: null, driver: null, highlights: null, hideWhenEmpty: false,
            ...extra
         });
         pane.cell = draft.cells[cellIndex];
         pane.run = draft.cells[cellIndex].runs[0];
         comp.detectChanges();
      }

      function stepper(id: string): HTMLInputElement {
         return comp.nativeElement.querySelector("#" + id);
      }

      // the steppers take their ngModel value after a tick
      async function settle(): Promise<void> {
         comp.detectChanges();
         await comp.whenStable();
         await new Promise(resolve => setTimeout(resolve));
         comp.detectChanges();
      }

      function type(id: string, text: string): void {
         const input = stepper(id);
         input.value = text;
         input.dispatchEvent(new Event("input", { bubbles: true }));
         comp.detectChanges();
      }

      function leave(id: string): void {
         stepper(id).dispatchEvent(new Event("blur"));
         comp.detectChanges();
      }

      function colourFields(): RichTitleColorField[] {
         return comp.debugElement.queryAll(By.directive(RichTitleColorField))
            .map(f => f.componentInstance);
      }

      it("showsValueTargetSizeChecksColourAndPlacementOnly", () => {
         progressRun();
         expect(headings()).toEqual([
            "_#(js:Content)", "_#(js:Data checks)", "_#(js:Colour)", "_#(js:Place in title)"
         ]);
         expect(labels()).toEqual([
            "_#(js:Name)", "_#(js:Value)", "_#(js:Target)",
            "_#(js:If the value or target is missing, screen readers say)", "_#(js:Width)",
            "_#(js:Height)", "_#(js:Hide when the value or target is missing)", "_#(js:Bar)",
            "_#(js:Track)", "_#(js:Column)", "_#(js:Start a new line)"
         ]);

         for(const id of [
            "rich-title-type", "rich-title-null-text", "rich-title-format-mode",
            "rich-title-font-mode", "rich-title-polarity", "rich-title-value-run",
            "rich-title-space-before", "rich-title-add-dot", "rich-title-shape",
            "rich-title-leading", "rich-title-symbol-size", "rich-title-bar-width"
         ])
         {
            expect(comp.nativeElement.querySelector("#" + id), id).toBeNull();
         }

         expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
         expect(comp.nativeElement.querySelector("formatting-pane")).toBeNull();
      });

      it("valueAndTargetWriteTheDraft", () => {
         progressRun();
         const value = comp.debugElement.query(By.css("#rich-title-value")).componentInstance;
         const target = comp.debugElement.query(By.css("#rich-title-target")).componentInstance;
         expect(target.value).toBe("100");
         expect(comp.nativeElement.querySelector("#rich-title-target input")
            .getAttribute("aria-labelledby")).toBe("rich-title-target-label");
         expect(comp.nativeElement.querySelector("#rich-title-target-label").textContent.trim())
            .toBe("_#(js:Target)");
         value.valueChange.emit("=Text2.value");
         target.valueChange.emit("$(quota)");
         expect(pane.run.value).toBe("=Text2.value");
         expect(pane.run.target).toBe("$(quota)");
         target.valueChange.emit(null);
         expect(pane.run.target).toBe("");
         expect(changed).toBe(3);
      });

      it("theTargetHasItsOwnFindingsTrapsAndTextValues", () => {
         progressRun({ target: "=sum(table, 'col', 'cond')" });
         const failed = { kind: "SCRIPT", field: "TARGET", message: "boom" } as any;
         pane.findings = [failed];
         pane.textValues = [{ name: "Text3", label: "Sum(Quota)", hidden: false }];
         comp.detectChanges();
         const notes = notesUnder("rich-title-target");
         expect(notes).toContain(findingText(failed));
         expect(notes).toContain(trapText("aggregate"));
         expect(notesUnder("rich-title-value")).toEqual([]);
         const toggle: HTMLButtonElement = comp.nativeElement.querySelector("#rich-title-target")
            .closest(".shell-form-row--field").querySelector(".rich-title-text-values-link");
         expect(toggle.getAttribute("data-field")).toBe("target");
         toggle.click();
         comp.detectChanges();
         comp.nativeElement.querySelector(".rich-title-text-value-item").click();
         comp.detectChanges();
         expect(pane.run.target).toBe("=Text3.value");
         expect(pane.run.value).toBe("=Text1.value");
      });

      it("theTipsCanOpenUnderTheTarget", () => {
         progressRun();
         const tips: HTMLButtonElement = comp.nativeElement.querySelector("#rich-title-target")
            .closest(".shell-form-row--field").querySelector(".rich-title-tips-link");
         tips.click();
         comp.detectChanges();
         expect(comp.nativeElement.querySelector("#rich-title-target")
            .closest(".shell-form-row--field").querySelector(".rich-title-tips")).not.toBeNull();
      });

      it("theMissingTextSitsUnderTheTargetAndWritesNullWhenEmpty", () => {
         progressRun({ nullText: "no quota" });
         const kids = kidsOf("rich-title-target");
         const input: HTMLInputElement = kids.querySelector("#rich-title-progress-null-text");
         expect(input.value).toBe("no quota");
         input.value = "";
         input.dispatchEvent(new Event("input"));
         expect(pane.run.nullText).toBeNull();
         input.value = "no target yet";
         input.dispatchEvent(new Event("input"));
         expect(pane.run.nullText).toBe("no target yet");
         expect(changed).toBe(2);
         const failed = { kind: "GLYPH", field: "NULL_TEXT", chars: "★", family: "Arial" } as any;
         pane.findings = [failed];
         comp.detectChanges();
         expect(notesUnder("rich-title-progress-null-text")).toEqual([findingText(failed)]);
      });

      it("theMissingTextSaysThatABlankIsReadAsADash", () => {
         progressRun();
         const input: HTMLInputElement =
            comp.nativeElement.querySelector("#rich-title-progress-null-text");
         const tip = "_#(js:Screen readers say this when the value or the target is missing, or the target is zero or negative. The bar then shows its track only. Leave blank to say a dash.)";
         expect(input.title).toBe(tip);
         expect(input.labels[0].title).toBe(tip);
      });

      it("fillIsTheDefaultWidthAndFixedRevealsThePixelBox", () => {
         progressRun();
         const options = Array.from(select("rich-title-bar-width-mode").options);
         expect(options.map(o => [o.value, o.textContent.trim()]))
            .toEqual([["fill", "_#(js:richTitle.width.fill)"], ["fixed", "_#(js:Fixed)"]]);
         expect(select("rich-title-bar-width-mode").value).toBe("fill");
         expect(stepper("rich-title-bar-width")).toBeNull();
         choose("rich-title-bar-width-mode", "fixed");
         expect(pane.run.barWidth).toBe(96);
         expect(kidsOf("rich-title-bar-width-mode").querySelector("#rich-title-bar-width"))
            .not.toBeNull();
         expect(stepper("rich-title-bar-width").getAttribute("aria-label"))
            .toBe("_#(js:Width in pixels)");
         choose("rich-title-bar-width-mode", "fill");
         expect(pane.run.barWidth).toBe(0);
         expect(stepper("rich-title-bar-width")).toBeNull();
         expect(changed).toBe(2);
      });

      it("theWidthBoxKeeps16To1000AndNotesARangeWhileTyping", async () => {
         progressRun({ barWidth: 120 });
         await settle();
         const note = "_#(js:From 16 to 1000 px.)";
         expect(stepper("rich-title-bar-width").value).toBe("120");
         type("rich-title-bar-width", "2000");
         expect(notesUnder("rich-title-bar-width")).toEqual([note]);
         leave("rich-title-bar-width");
         expect(pane.run.barWidth).toBe(1000);
         expect(notesUnder("rich-title-bar-width")).toEqual([]);
         type("rich-title-bar-width", "5");
         expect(notesUnder("rich-title-bar-width")).toEqual([note]);
         leave("rich-title-bar-width");
         expect(pane.run.barWidth).toBe(16);
         type("rich-title-bar-width", "240");
         expect(notesUnder("rich-title-bar-width")).toEqual([]);
         leave("rich-title-bar-width");
         expect(pane.run.barWidth).toBe(240);
         expect(changed).toBe(3);
      });

      it("theHeightBoxKeeps2To16AndNotesARangeWhileTyping", async () => {
         progressRun();
         await settle();
         const note = "_#(js:From 2 to 16 px.)";
         expect(stepper("rich-title-bar-height").value).toBe("8");
         expect(comp.nativeElement.querySelector("label[for='rich-title-bar-height']")
            .textContent.trim()).toBe("_#(js:Height)");
         type("rich-title-bar-height", "17");
         expect(notesUnder("rich-title-bar-height")).toEqual([note]);
         leave("rich-title-bar-height");
         expect(pane.run.barHeight).toBe(16);
         type("rich-title-bar-height", "1");
         leave("rich-title-bar-height");
         expect(pane.run.barHeight).toBe(2);
         type("rich-title-bar-height", "abc");
         leave("rich-title-bar-height");
         expect(pane.run.barHeight).toBe(2);
         type("rich-title-bar-height", "6");
         expect(notesUnder("rich-title-bar-height")).toEqual([]);
         leave("rich-title-bar-height");
         expect(pane.run.barHeight).toBe(6);
         expect(changed).toBe(3);
      });

      it("aFillBarInAnAutoColumnSaysItStaysAt40px", () => {
         const note = "_#(js:In an Auto column the bar stays at 40 px unless another cell makes the column wider.)";
         progressRun();
         expect(comp.nativeElement.textContent).not.toContain(note);
         progressRun({}, 1);
         expect(kidsOf("rich-title-bar-width-mode").textContent.trim()).toBe(note);
         choose("rich-title-bar-width-mode", "fixed");
         expect(comp.nativeElement.textContent).not.toContain(note);
      });

      it("theDriverDefaultsToTheRatioAndHideReadsTheData", () => {
         progressRun();
         expect(comp.nativeElement.querySelector("#rich-title-driver")).toBeNull();
         expect(comp.nativeElement.querySelector("#rich-title-driver-line").textContent)
            .toContain("_#(js:Driver: the ratio of value to target)");
         expect(comp.nativeElement.querySelector("#rich-title-driver-users").textContent.trim())
            .toBe("_#(js:Highlight rules read this number.)");
         comp.nativeElement.querySelector("#rich-title-driver-open").click();
         comp.detectChanges();
         const driver = comp.debugElement.query(By.css("#rich-title-driver")).componentInstance;
         expect(driver.promptString).toBe("_#(js:Empty: the ratio)");
         const hide: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-hide-empty");
         hide.click();
         comp.detectChanges();
         expect(pane.run.hideWhenEmpty).toBe(true);
         expect(comp.nativeElement.querySelector("#rich-title-driver-users").textContent.trim())
            .toBe("_#(js:Highlight rules read this number.)");
         pane.run.highlights = seedPair("HIGHER_BETTER");
         comp.detectChanges();
         expect(comp.nativeElement.querySelector("#rich-title-driver-users").textContent.trim())
            .toBe("_#(js:Used by:) _#(js:Highlight rules) (2)");
      });

      it("theDriverAndHideTooltipsDescribeTheBar", () => {
         const driverTip = "_#(js:The number that highlight rules check. Leave it empty to use the ratio of value to target.)";
         const hideTip = "_#(js:Missing means the value or the target is empty, NaN, infinite or not a number, or the target is zero or negative. A line or cell left empty takes no space.)";
         const tips = (): string[] => {
            const box: HTMLElement = comp.nativeElement.querySelector("#rich-title-driver");
            const hide: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-hide-empty");
            return [box.querySelector("input").title, box.parentElement.querySelector("label").title,
                    hide.title, hide.labels[0].title];
         };

         progressRun({ driver: "[x]" });
         expect(tips()).toEqual([driverTip, driverTip, hideTip, hideTip]);
         const checks: HTMLElement =
            comp.nativeElement.querySelector("[aria-labelledby='rich-title-group-checks']");
         const titles = Array.from<HTMLElement>(checks.querySelectorAll("[title]"))
            .map(el => el.title).join(" ");
         expect(titles).not.toContain("Auto symbols");
         expect(titles).not.toContain("series");

         create(d => d.cells[0].runs[0].driver = "[x]");
         expect(tips()).toEqual([
            "_#(js:The number that highlight rules, Hide and Auto symbols check, so the run can react to a value it doesn't show.)",
            "_#(js:The number that highlight rules, Hide and Auto symbols check, so the run can react to a value it doesn't show.)",
            "_#(js:Missing means empty, NaN or infinite; a series is missing when it isn't in the chart. A line or cell left empty takes no space.)",
            "_#(js:Missing means empty, NaN or infinite; a series is missing when it isn't in the chart. A line or cell left empty takes no space.)"
         ]);
      });

      it("barAndTrackColoursOfferTonesAndFixedButNoSeries", () => {
         progressRun();
         pane.tones = TONES;
         pane.series = [{
            key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
            field: "Region", aggregate: null
         }];
         comp.detectChanges();
         const [bar, track] = colourFields();
         expect(colourFields().length).toBe(2);
         expect(comp.debugElement.query(By.directive(RichTitleBadgeColorField))).toBeNull();
         expect([bar.label, bar.role, bar.nullLabel, bar.inherited, bar.series])
            .toEqual(["_#(js:Bar)", "text", "_#(js:Default)", "#0490ff", null]);
         expect([track.label, track.role, track.nullTone, track.series])
            .toEqual(["_#(js:Track)", "background", "muted", null]);
         expect(track.inherited).toBe(TONES.find(t => t.name === "muted").lightFill);
         expect(comp.nativeElement.textContent).not.toContain("_#(js:Series)");
         bar.colorChange.emit("tone:good");
         track.colorChange.emit("#334455");
         expect(pane.run.foreground).toBe("tone:good");
         expect(pane.run.track).toBe("#334455");
         track.colorChange.emit(null);
         expect(pane.run.track).toBeNull();
         expect(changed).toBe(3);
         pane.dark = true;
         comp.detectChanges();
         expect(colourFields()[0].inherited).toBe("#4fa5ff");
      });

      it("theTrackShowsMutedSelectedWhenUnset", () => {
         progressRun();
         const buttons = Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll(
            "#rich-title-track-colour button"));
         const muted = buttons.find(b => b.textContent.trim() === "_#(js:Muted)");
         expect(muted.getAttribute("aria-pressed")).toBe("true");
         expect(buttons.some(b => b.textContent.trim() === "_#(js:Inherit)")).toBe(false);
      });
   });

   describe("legend symbols", () => {
      const legends = [{
         type: "color", field: "Region", targets: ["Region"], node: false, dimension: true
      }];
      const heading = "_#(js:Legend symbols)";
      const note = "_#(js:These are the chart legend's own settings, so they change the chart's legend too.)";
      const warning = "_#(js:viewer.viewsheet.chart.legend.symbolSize.rangeWarning)";
      let edits: any[];

      async function settle(): Promise<void> {
         comp.detectChanges();
         await comp.whenStable();
         await new Promise(resolve => setTimeout(resolve));
         comp.detectChanges();
      }

      async function legendRun(size: number = 12, edit: any = null): Promise<void> {
         keyRun();
         pane.legendSymbols = { legends, symbolSize: size };
         pane.symbolEdits = edit;
         edits = [];
         pane.symbolEditsChange.subscribe(e => edits.push(e));
         await settle();
      }

      function stepperInput(): HTMLInputElement {
         return comp.nativeElement.querySelector("#rich-title-symbol-size");
      }

      async function type(text: string): Promise<void> {
         const input = stepperInput();
         input.value = text;
         input.dispatchEvent(new Event("input"));
         comp.detectChanges();
         input.dispatchEvent(new Event("blur"));
         await settle();
      }

      it("theGroupShowsForALegendRunWithLegends", async () => {
         await legendRun();
         expect(headings()).toContain(heading);
         expect(stepperInput().value).toBe("12");
         expect(comp.nativeElement.textContent).toContain(note);
         expect(comp.nativeElement.textContent).not.toContain(warning);
      });

      it("theGroupIsLeftOutWithoutLegends", async () => {
         keyRun();
         comp.detectChanges();
         expect(headings()).not.toContain(heading);
         await legendRun();
         pane.legendSymbols = null;
         comp.detectChanges();
         expect(headings()).not.toContain(heading);
         await legendRun();
         pane.keyEmpty = true;
         comp.detectChanges();
         expect(headings()).not.toContain(heading);
         await legendRun();
         pane.legendSymbols = { legends: [], symbolSize: 12 };
         comp.detectChanges();
         expect(headings()).not.toContain(heading);
      });

      it("theGroupIsLeftOutForOtherRuns", async () => {
         create();
         pane.legendSymbols = { legends, symbolSize: 12 };
         comp.detectChanges();
         expect(headings()).not.toContain(heading);
         expect(stepperInput()).toBeNull();
      });

      it("aSizeChangeEmitsTheEditWithItsLegends", async () => {
         await legendRun();
         pane.setSymbolSize(20);
         expect(edits).toEqual([{ legends, symbolSize: 20 }]);
         expect(edits[0].legends).toBe(pane.legendSymbols.legends);
      });

      it("theFieldShowsThePendingEdit", async () => {
         await legendRun(12, { legends, symbolSize: 20 });
         expect(pane.shownSymbolSize).toBe(20);
         expect(stepperInput().value).toBe("20");
         const other = run("r9", "x");
         pane.run = other;
         comp.detectChanges();
         pane.run = draft.cells[0].runs[0];
         comp.detectChanges();
         expect(pane.shownSymbolSize).toBe(20);
         pane.symbolEdits = null;
         expect(pane.shownSymbolSize).toBe(12);
      });

      it("aTypedSizeIsClampedRoundedAndSent", async () => {
         await legendRun();
         await type("3");
         expect(edits.map(e => e.symbolSize)).toEqual([6]);
         await type("99");
         expect(edits.map(e => e.symbolSize)).toEqual([6, 50]);
         await type("12.5");
         expect(edits[edits.length - 1].symbolSize).toBe(13);
         const sent = edits.length;
         pane.symbolEdits = edits[edits.length - 1];
         await settle();
         await type("");
         expect(edits.length).toBe(sent);
         expect(stepperInput().value).toBe("13");
      });

      it("aStoredSizeOutOfRangeWarns", async () => {
         await legendRun(60);
         expect(stepperInput().value).toBe("60");
         expect(pane.symbolSizeOutOfRange).toBe(true);
         expect(comp.nativeElement.textContent).toContain(warning);
         expect(edits).toEqual([]);
         pane.setSymbolSize(20);
         pane.symbolEdits = edits[0];
         await settle();
         expect(pane.symbolSizeOutOfRange).toBe(false);
         expect(comp.nativeElement.textContent).not.toContain(warning);
      });

      it("anEditBackToTheStoredValueIsNoEdit", async () => {
         await legendRun(10);
         pane.setSymbolSize(15);
         pane.symbolEdits = edits[edits.length - 1];
         pane.setSymbolSize(10);
         expect(edits[edits.length - 1]).toBeNull();
      });

      it("aNonFiniteSizeIsIgnored", async () => {
         await legendRun();
         pane.setSymbolSize(NaN);
         pane.setSymbolSize(null);
         expect(edits).toEqual([]);
      });

      async function shapeRun(over: any = {}, edit: any = null): Promise<void> {
         keyRun();
         pane.legendSymbols = {
            legends, symbolSize: 12, symbolRoundCorners: false, symbolDot: false,
            shapeVisible: true, dotVisible: true, ...over
         };
         pane.symbolEdits = edit;
         edits = [];
         pane.symbolEditsChange.subscribe(e => edits.push(e));
         await settle();
      }

      function shapeSelect(): HTMLElement {
         return comp.nativeElement.querySelector("#rich-title-symbol-shape");
      }

      it("theShapeSelectFollowsTheOffers", async () => {
         await shapeRun({ shapeVisible: false, dotVisible: false });
         expect(shapeSelect()).toBeNull();
         await shapeRun({ dotVisible: false });
         expect(comp.nativeElement.querySelectorAll("#rich-title-symbol-shape").length).toBe(1);
         expect(pane.symbolShapeOptions.map(o => o.value)).toEqual(["Square", "Rounded"]);
         const label: HTMLLabelElement =
            comp.nativeElement.querySelector("label[for='rich-title-symbol-shape']");
         expect(label.textContent.trim()).toBe("_#(js:Shape)");
         await shapeRun();
         expect(pane.symbolShapeOptions.map(o => o.value)).toEqual(["Square", "Rounded", "Dot"]);
         expect(pane.shownSymbolShape).toBe("Square");
      });

      it("aShapeChangeEmitsItsFields", async () => {
         await shapeRun();
         pane.setSymbolShape("Dot");
         expect(edits).toEqual([{ legends, symbolDot: true }]);
         expect(edits[0].symbolRoundCorners).toBeUndefined();
         pane.setSymbolShape("Rounded");
         expect(edits[1]).toEqual({ legends, symbolRoundCorners: true });
         pane.symbolEdits = edits[1];
         pane.setSymbolShape("Square");
         expect(edits[2]).toBeNull();
      });

      it("aShapeEditAndASizeEditSurviveEachOther", async () => {
         await shapeRun();
         pane.setSymbolShape("Dot");
         pane.symbolEdits = edits[0];
         pane.setSymbolSize(20);
         expect(edits[1]).toEqual({ legends, symbolSize: 20, symbolDot: true });
         pane.symbolEdits = edits[1];
         pane.setSymbolShape("Square");
         expect(edits[2]).toEqual({ legends, symbolSize: 20 });
         pane.symbolEdits = edits[2];
         pane.setSymbolSize(12);
         expect(edits[3]).toBeNull();
      });

      it("theShapeShowsThePendingEdit", async () => {
         await shapeRun({ symbolRoundCorners: true }, { legends, symbolDot: true });
         expect(pane.shownSymbolShape).toBe("Dot");
         pane.symbolEdits = { legends, symbolRoundCorners: false };
         expect(pane.shownSymbolShape).toBe("Square");
         pane.symbolEdits = null;
         expect(pane.shownSymbolShape).toBe("Rounded");
      });

      it("theGroupSitsBetweenContentAndColour", async () => {
         await legendRun();
         expect(headings()).toEqual([
            "_#(js:Content)", heading, "_#(js:Colour)", "_#(js:Place in title)"
         ]);
      });

      it("theFieldsHaveAccessibleNames", async () => {
         await legendRun();
         const input = stepperInput();
         const label: HTMLLabelElement =
            comp.nativeElement.querySelector("label[for='rich-title-symbol-size']");
         expect(label.textContent.trim()).toBe("_#(js:Symbol Size)");
         expect(comp.nativeElement.querySelectorAll("#rich-title-symbol-size").length).toBe(1);
         expect(input.tagName).toBe("INPUT");
         const group = comp.nativeElement.querySelector("[aria-labelledby='rich-title-group-symbols']");
         expect(group.getAttribute("role")).toBe("group");
         expect(comp.nativeElement.querySelector("#rich-title-group-symbols").textContent.trim())
            .toBe(heading);
      });
   });

   describe("font and format popups", () => {
      const FORMAT_TYPE = "inetsoft.web.adhoc.model.FormatInfoModel";

      function font(size: string): FontInfo {
         return {
            fontFamily: "Default", fontSize: size, fontStyle: "normal", fontUnderline: "normal",
            fontStrikethrough: "normal", fontWeight: "normal"
         } as FontInfo;
      }

      function cards(): HTMLElement[] {
         return Array.from(document.body.querySelectorAll<HTMLElement>(".fixed-dropdown"));
      }

      // the field a choice reveals, on the rail under the choice's row
      function fieldUnder(id: string): HTMLElement {
         return kidsOf(id).querySelector<HTMLElement>(":scope > .form-floating > dropdown-view");
      }

      function triggerText(field: HTMLElement): string {
         return field.querySelector(".custom-select-trigger__text").textContent.trim();
      }

      // runs in fakeAsync: the card's view, then its stack entry and outside-press listeners
      function open(field: HTMLElement): HTMLElement {
         field.querySelector<HTMLElement>(".dropdown-button").click();
         comp.detectChanges();
         TestBed.inject(ApplicationRef).tick();
         tick();
         expect(cards().length).toBe(1);
         return cards()[0];
      }

      function press(el: Element): void {
         const init = { bubbles: true, cancelable: true, detail: 1 };
         el.dispatchEvent(new MouseEvent("mousedown", init));
         el.dispatchEvent(new MouseEvent("mouseup", init));
         el.dispatchEvent(new MouseEvent("click", init));
         tick();
         comp.detectChanges();
      }

      it("classicKeepsTheFontAndFormatPanesInline", () => {
         expect(document.body.classList.contains("viz-shell")).toBe(false);
         create(d => {
            d.cells[0].runs[0].font = font("14");
            d.cells[0].runs[0].format = {
               type: FORMAT_TYPE, color: null, backgroundColor: null, font: null, align: null,
               format: null
            };
         });
         const fontPane = kidsOf("rich-title-font-mode").querySelector("font-pane");
         expect(fontPane.querySelector(".popup-editor__button .submit-icon")).not.toBeNull();
         expect(fontPane.querySelector(".fp-footer")).toBeNull();
         const formatPane = kidsOf("rich-title-format-mode").querySelector("formatting-pane");
         expect(formatPane.querySelector(".popup-editor__button .submit-icon")).not.toBeNull();
         expect(formatPane.querySelector(".fp-footer")).toBeNull();
         expect(comp.debugElement.query(By.directive(FontPane)).componentInstance.footer).toBe(false);
         expect(comp.debugElement.query(By.directive(FormattingPane)).componentInstance.footer)
            .toBe(false);
         expect(comp.nativeElement.querySelector("dropdown-view")).toBeNull();
         expect(cards().length).toBe(0);
      });

      describe("in the modern look", () => {
         beforeEach(() => document.body.classList.add("viz-shell"));

         afterEach(() => {
            // teardown does not read the switch, so restore it first
            document.body.classList.remove("viz-shell");

            try {
               // an open card closes with its field
               comp?.destroy();
            }
            finally {
               document.body.querySelectorAll(".fixed-dropdown").forEach(e => e.remove());
            }
         });

         // a resize observer whose callbacks the spec fires for the elements it watches
         class FakeResizeObserver {
            static all: FakeResizeObserver[] = [];
            targets: Element[] = [];
            disconnected = false;

            constructor(private callback: () => void) {
               FakeResizeObserver.all.push(this);
            }

            observe(target: Element): void {
               this.targets.push(target);
            }

            unobserve(): void {
            }

            disconnect(): void {
               this.disconnected = true;
            }

            static resize(target: Element): void {
               FakeResizeObserver.all
                  .filter(o => !o.disconnected && o.targets.includes(target))
                  .forEach(o => o.callback());
            }
         }

         function rect(left: number, top: number, width: number, height: number): DOMRect {
            return { x: left, y: top, left, top, right: left + width, bottom: top + height, width,
                     height, toJSON: () => ({}) } as DOMRect;
         }

         // runs in fakeAsync: the open card stays 4 px under its field while the layout above the
         // pane moves the field (jsdom has no layout: the boxes are stubbed)
         function expectTheCardToFollow(field: HTMLElement, apply: (card: HTMLElement) => void) {
            FakeResizeObserver.all = [];
            vi.stubGlobal("ResizeObserver", FakeResizeObserver);

            try {
               const wrapper = field.parentElement;
               let top = 300;
               wrapper.getBoundingClientRect = () => rect(40, top, 300, 30);
               field.querySelector<HTMLElement>(".dropdown-button").click();
               // its class comes with its first check
               const card = document.body.querySelector<HTMLElement>(":scope > fixed-dropdown");
               // the card measures where its style puts it, as in a browser
               card.getBoundingClientRect = () =>
                  rect(parseFloat(card.style.left) || 0, parseFloat(card.style.top) || 0, 316, 275);
               comp.detectChanges();
               TestBed.inject(ApplicationRef).tick();
               tick();
               expect(cards()).toEqual([card]);
               expect(card.style.top).toBe("334px");
               expect(card.style.left).toBe("40px");
               const watching = FakeResizeObserver.all.filter(o => o.targets.includes(wrapper));
               // a taller preview answer pushes the panes, and the field, down
               top = 314;
               FakeResizeObserver.resize(comp.nativeElement);
               expect(card.style.top).toBe("348px");
               expect(card.style.left).toBe("40px");
               // a shorter one moves them back up
               top = 306;
               FakeResizeObserver.resize(comp.nativeElement);
               expect(card.style.top).toBe("340px");
               expect(cards()).toEqual([card]);
               apply(card);
               expect(cards().length).toBe(0);
               // the closed card stops watching
               expect(watching.length).toBe(1);
               expect(watching[0].disconnected).toBe(true);
            }
            finally {
               vi.unstubAllGlobals();
            }
         }

         it("customFontIsAFieldThatOpensTheFontCardUnderIt", fakeAsync(() => {
            create();
            choose("rich-title-font-mode", "custom");
            expect(changed).toBe(1);
            // the choice reveals the field; only a click on it opens the card
            expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
            expect(cards().length).toBe(0);
            const field = fieldUnder("rich-title-font-mode");
            expect(triggerText(field)).toBe("Default-11");
            const view: DropdownView =
               comp.debugElement.query(By.directive(DropdownView)).componentInstance;
            expect(view.bottomPlacement).toBe(true);
            expect(view.anchorElement).toBe(field.parentElement);
            // the default stacking puts the card above the modal
            expect(view.zIndex).toBeUndefined();
            const card = open(field);
            expect(card.parentElement).toBe(document.body);
            expect(comp.nativeElement.contains(card)).toBe(false);
            expect(card.querySelector("font-pane .popup-editor__container--panel")).not.toBeNull();
            expect(card.querySelector("font-pane .fp-footer .btn-primary").textContent.trim())
               .toBe("_#(Apply)");
            expect(card.querySelector(".popup-editor__button")).toBeNull();
            expect(changed).toBe(1);
            choose("rich-title-font-mode", "inherit");
            expect(pane.run.font).toBeNull();
            expect(nextOf("rich-title-font-mode")?.classList.contains("rich-title-kids")).toBeFalsy();
            expect(cards().length).toBe(0);
            flush();
         }));

         it("theFontCardEditsTheRunAndApplySendsItAndCloses", fakeAsync(() => {
            create(d => d.cells[0].runs[0].font = font("14"));
            const field = fieldUnder("rich-title-font-mode");
            expect(triggerText(field)).toBe("Default-14");
            const card = open(field);
            press(card.querySelector("button[title='_#(Bold)']"));
            expect(pane.run.font.fontWeight).toBe("bold");
            expect(changed).toBe(1);
            // a press inside keeps the card open
            expect(cards()).toEqual([card]);
            expect(triggerText(field)).toBe("Default-14-bold");
            press(card.querySelector(".fp-footer .btn-primary"));
            expect(changed).toBe(2);
            expect(cards().length).toBe(0);
            flush();
         }));

         it("aRunSwitchGivesAFreshFontCardReadingTheNewFont", fakeAsync(() => {
            const init = vi.spyOn(FontPane.prototype, "ngOnInit");

            try {
               create(d => {
                  d.cells[0].runs[0].font = font("14");
                  d.cells[1].runs[0].font = font("20");
               });
               const first = init.mock.contexts[init.mock.contexts.length - 1] as FontPane;
               expect(first.fontModel).toBe(draft.cells[0].runs[0].font);
               expect(first.footer).toBe(true);
               const card = open(fieldUnder("rich-title-font-mode"));
               press(card.querySelector("button[title='_#(Bold)']"));
               pane.run = draft.cells[1].runs[0];
               pane.cell = draft.cells[1];
               comp.detectChanges();
               // the open card goes with its run's field
               expect(cards().length).toBe(0);
               const second = init.mock.contexts[init.mock.contexts.length - 1] as FontPane;
               expect(second).not.toBe(first);
               expect(second._font.fontSize).toBe("20");
               expect(second._font.fontWeight).toBe("normal");
               expect(triggerText(fieldUnder("rich-title-font-mode"))).toBe("Default-20");
               expect(draft.cells[0].runs[0].font.fontWeight).toBe("bold");
               flush();
            }
            finally {
               init.mockRestore();
            }
         }));

         it("fontFindingsSitUnderTheFontFieldNotInTheCard", fakeAsync(() => {
            create(d => d.cells[0].runs[0].font = font("12"));
            pane.findings = [{ kind: "FONT", field: "FONT", family: "Zed" }];
            comp.detectChanges();
            expect(notesUnder("rich-title-font-mode")).toEqual([]);
            const kids = kidsOf("rich-title-font-mode");
            const note = kids.lastElementChild;
            expect(note.classList.contains("rich-title-field-note")).toBe(true);
            expect(note.textContent.replace(/\s+/g, " ").trim()).toBe(findingText(pane.findings[0]));
            expect(note.previousElementSibling.querySelector("dropdown-view")).not.toBeNull();
            const card = open(fieldUnder("rich-title-font-mode"));
            expect(card.querySelector(".rich-title-field-note")).toBeNull();
            expect(kids.lastElementChild).toBe(note);
            flush();
         }));

         it("formatIsAFieldThatOpensTheFormatCardUnderIt", fakeAsync(() => {
            create();
            choose("rich-title-format-mode", "format");
            expect(pane.run.format.type).toBe(FORMAT_TYPE);
            expect(comp.nativeElement.querySelector("formatting-pane")).toBeNull();
            expect(cards().length).toBe(0);
            const field = fieldUnder("rich-title-format-mode");
            expect(triggerText(field)).toBe(FormatTool.getFormatString(pane.run.format));
            const view: DropdownView =
               comp.debugElement.query(By.directive(DropdownView)).componentInstance;
            // the Format panel's 1039 would put the card under the modal
            expect(view.zIndex).toBeUndefined();
            const card = open(field);
            expect(card.querySelector("formatting-pane .popup-editor__container--panel"))
               .not.toBeNull();
            expect(card.querySelector("formatting-pane .fp-footer .btn-primary")).not.toBeNull();
            expect(card.querySelector(".popup-editor__button .submit-icon")).toBeNull();
            flush();
         }));

         it("aFormatTypePickIsSentWhenTheFormatCardCloses", fakeAsync(() => {
            create(d => d.cells[0].runs[0].format = {
               type: FORMAT_TYPE, color: null, backgroundColor: null, font: null, align: null,
               format: null
            });
            const field = fieldUnder("rich-title-format-mode");
            const card = open(field);
            press(card.querySelector("custom-select .custom-select-trigger"));
            // the Format Type list stacks on the card
            expect(cards().length).toBe(2);
            const number = Array.from(document.body.querySelectorAll<HTMLElement>(
               ".fixed-dropdown .custom-select-option")).find(o => /Number/.test(o.textContent));
            const before = changed;
            number.dispatchEvent(new MouseEvent("mousedown", { bubbles: true, cancelable: true, detail: 1 }));
            tick();
            comp.detectChanges();
            expect(pane.run.format.format).toBe("DecimalFormat");
            // the pick itself sends nothing and keeps the card open
            expect(changed).toBe(before);
            expect(cards()).toEqual([card]);
            press(comp.nativeElement.querySelector("#rich-title-null-text"));
            expect(cards().length).toBe(0);
            expect(changed).toBe(before + 1);
            expect(triggerText(field)).toBe(FormatTool.getFormatString(pane.run.format));
            expect(triggerText(field)).toContain("Number");
            flush();
         }));

         it("theFormatCardsApplySendsTheRunAndCloses", fakeAsync(() => {
            create(d => d.cells[0].runs[0].format = {
               type: FORMAT_TYPE, color: null, backgroundColor: null, font: null, align: null,
               format: "DecimalFormat"
            });
            const card = open(fieldUnder("rich-title-format-mode"));
            expect(changed).toBe(0);
            press(card.querySelector(".fp-footer .btn-primary"));
            // the press inside the pane, then the close
            expect(changed).toBe(2);
            expect(cards().length).toBe(0);
            flush();
         }));

         it("theOpenFontCardFollowsItsFieldWhenThePreviewAboveChangesHeight", fakeAsync(() => {
            create(d => d.cells[0].runs[0].font = font("14"));
            expectTheCardToFollow(fieldUnder("rich-title-font-mode"),
               card => press(card.querySelector(".fp-footer .btn-primary")));
            flush();
         }));

         it("theOpenFormatCardFollowsItsFieldWhenThePreviewAboveChangesHeight", fakeAsync(() => {
            create(d => d.cells[0].runs[0].format = {
               type: FORMAT_TYPE, color: null, backgroundColor: null, font: null, align: null,
               format: "DecimalFormat"
            });
            expectTheCardToFollow(fieldUnder("rich-title-format-mode"),
               card => press(card.querySelector(".fp-footer .btn-primary")));
            flush();
         }));
      });
   });

   describe("the Name field", () => {
      const field = (): HTMLInputElement =>
         comp.nativeElement.querySelector("#rich-title-name");
      const error = (): HTMLElement =>
         comp.nativeElement.querySelector("#rich-title-name-error .invalid-feedback");

      function type(value: string): void {
         field().value = value;
         field().dispatchEvent(new Event("input"));
         comp.detectChanges();
      }

      function names(d: RichTitleDraft): void {
         d.cells[0].runs[0].name = "delta";
         d.cells[1].runs[0].name = "goal";
      }

      it("comes first for every kind and has a label", () => {
         for(const kind of ["text", "symbol", "badge", "key", "progress"] as const) {
            comp?.nativeElement.remove();
            create(d => {
               names(d);
               d.cells[0].runs[0].type = kind;
               d.cells[0].runs[0].shape = kind === "symbol" ? "INFO" : null;
            });
            expect(field().value).toBe("delta");
            expect(comp.nativeElement.querySelector("input, select, textarea")).toBe(field());
            expect(comp.nativeElement.querySelector("label[for=rich-title-name]").textContent.trim())
               .toBe("_#(js:Name)");
            expect(field().title).toBe("_#(js:richTitle.name.hint)");
         }
      });

      it("writes the name as typed and trims it on blur", () => {
         create(names);
         type("change ");
         expect(pane.run.name).toBe("change ");
         expect(changed).toBe(1);
         field().dispatchEvent(new Event("blur"));
         comp.detectChanges();
         expect(pane.run.name).toBe("change");
         expect(field().value).toBe("change");
      });

      it("changes no other field of the run", () => {
         create(names);
         const before = { ...pane.run };
         type("change");
         expect(pane.run).toEqual({ ...before, name: "change" });
      });

      it("ties a blank or duplicate name's message to the field", () => {
         create(names);
         expect(error()).toBeNull();
         expect(field().getAttribute("aria-invalid")).toBe("false");
         expect(field().getAttribute("aria-describedby")).toBe("rich-title-name-error");

         for(const [value, message] of [
            ["", "_#(js:richTitle.name.blank)"], ["  ", "_#(js:richTitle.name.blank)"],
            [" goal", "_#(js:richTitle.name.duplicate)"]])
         {
            type(value);
            expect(error().textContent.trim()).toBe(message);
            expect(field().getAttribute("aria-invalid")).toBe("true");
            expect(error().parentElement.getAttribute("role")).toBe("alert");
            expect(field().classList).toContain("is-invalid");
         }

         type("Goal");
         expect(error()).toBeNull();
         expect(field().classList).not.toContain("is-invalid");
      });

      it("shows a run without a name as empty, with no error", () => {
         create(d => d.cells[0].runs[0].name = null);
         expect(field().value).toBe("");
         expect(error()).toBeNull();
         field().dispatchEvent(new Event("blur"));
         expect(pane.run.name).toBeNull();
      });
   });
});
