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
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { Component, EventEmitter, Input, Output, TemplateRef } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { AddHighlightDialog } from "../../../widget/highlight/add-highlight-dialog.component";
import { VSConditionDialog } from "../vs-condition-dialog.component";
import { RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import { insertBoxStateBadge } from "./rich-title-box-ops";
import { RichTitleBoxHighlightPane } from "./rich-title-box-highlight-pane.component";
import {
   RichTitleBoxDraft, RichTitleBoxPreview, RichTitleCellDraft, RichTitleDraft, RichTitleRuleDraft,
   RichTitleRunDraft
} from "./rich-title-draft";
import { trapText } from "./rich-title-checks";
import { capMessage, deleteRun, moveRunToColumn, runLabel } from "./rich-title-draft-ops";
import { driverField } from "./rich-title-rule-ops";
import { TONES } from "./rich-title-test-tones";

const LESS_THAN = 3;
const GREATER_THAN = 4;
const BOX_CAP = "_#(js:A box can have at most 8 rules.)";
const DELETED = "_#(js:The run this box followed was deleted. Pick a run or use a different number.)";
const MOVED = "_#(js:The run this box followed is now in another cell. Pick a run or use a different number.)";
const UNFOLLOWABLE = "_#(js:The run this box followed can no longer be followed. Pick a run or use a different number.)";

@Component({ selector: "vs-condition-dialog", template: "" })
class ConditionDialogStub {
   static last: ConditionDialogStub = null;
   @Input() model: any;
   @Input() runtimeId: string;
   @Input() assemblyName: string;
   @Input() variableValues: string[];
   @Input() supportApply: boolean;
   @Input() isHighlight: boolean;
   @Input() resizeable: boolean;
   @Input() nonSupportBrowseFields: string[];
   @Output() onCommit = new EventEmitter<any>();
   @Output() onCancel = new EventEmitter<string>();

   constructor() {
      ConditionDialogStub.last = this;
   }
}

interface Answer {
   value?: any;
   cancel?: boolean;
   wait?: Promise<any>;
}

function cond(operation: number, value: number, type: string = "double"): any {
   return {
      jsonType: "condition", field: driverField(type), operation,
      values: [{ value, type: "VALUE" }], level: 0, equal: false, negated: false
   };
}

function rule(name: string, conditions: any[] = [], foreground: string | null = null,
              background: string | null = null): RichTitleRuleDraft
{
   return { name, conditions, foreground, background, font: null };
}

function run(id: string, value: string, over: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id, value, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false, driver: null, ...over
   };
}

function box(over: Partial<RichTitleBoxDraft> = {}): RichTitleBoxDraft {
   return {
      background: null, foreground: null, radius: 0,
      padding: { top: 0, left: 0, bottom: 0, right: 0 }, fill: false, id: null, follow: null,
      driver: null, highlights: [], ...over
   };
}

// a caption, a count and a muted caption: only the count can be followed
function ticketsCell(over: Partial<RichTitleBoxDraft> = {}): RichTitleCellDraft {
   return {
      row: 0, col: 1, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: box(over),
      runs: [
         run("r1", "Open tickets"), run("r2", "=count"),
         run("r3", "muted", { foreground: "muted" })
      ]
   };
}

function slaRules(): RichTitleRuleDraft[] {
   return [
      rule("Critical", [cond(LESS_THAN, 99)], "tone:bad", "tone:bad"),
      rule("Warning", [cond(LESS_THAN, 99.5)], "tone:warning", "tone:warning")
   ];
}

function many(n: number): RichTitleRuleDraft[] {
   return Array.from({ length: n }, (_, i) => rule("R" + i, [cond(GREATER_THAN, i)]));
}

function preview(match: string | null, driverText: string | null = "99.3",
                 driverType: string = "double"): RichTitleBoxPreview
{
   return { row: 0, col: 1, match, driverType, driverText };
}

function rgb(hex: string): string {
   const n = parseInt(hex.substring(1), 16);
   return `rgb(${n >> 16}, ${(n >> 8) & 255}, ${n & 255})`;
}

const settle = () => new Promise(resolve => setTimeout(resolve, 0));

describe("RichTitleBoxHighlightPane", () => {
   let comp: ComponentFixture<RichTitleBoxHighlightPane>;
   let pane: RichTitleBoxHighlightPane;
   let draft: RichTitleDraft;
   let cell: RichTitleCellDraft;
   let changed: number;
   let answers: Answer[];
   let opened: { content: any, options: any, instance: any }[];
   const trees = <ScriptPaneTreeModel> <any> {
      columnTree: { label: "columns" }, functionTree: { label: "functions" },
      operatorTree: { label: "operators" }, scriptDefinitions: { defs: true }
   };

   function create(target: RichTitleCellDraft = ticketsCell({ follow: "r2", highlights: slaRules() }),
                   view: RichTitleBoxPreview | null = preview(null)): void
   {
      cell = target;
      draft = {
         columns: [{ width: "FILL", align: "START" }, { width: "AUTO", align: "END" }],
         rows: [{ height: 0, vAlign: "BASELINE" }],
         cells: [cell],
         runIdMark: 10
      };
      comp = TestBed.createComponent(RichTitleBoxHighlightPane);
      pane = comp.componentInstance;
      pane.draft = draft;
      pane.cell = cell;
      pane.tones = TONES;
      pane.dark = false;
      pane.preview = view;
      pane.vsId = "rt1";
      pane.objectId = "Chart1";
      pane.variableValues = ["region"];
      pane.scriptTreeModel = trees;
      changed = 0;
      pane.changed.subscribe(() => changed++);
      comp.detectChanges();
   }

   function q<T extends Element = HTMLElement>(selector: string): T | null {
      return comp.nativeElement.querySelector(selector);
   }

   function text(selector: string): string | undefined {
      return q(selector)?.textContent.trim();
   }

   function rows(): HTMLElement[] {
      return Array.from(comp.nativeElement.querySelectorAll(".rich-title-rule"));
   }

   function names(): string[] {
      return rows().map(r => r.querySelector(".rich-title-rule-chip").textContent.trim());
   }

   function button(label: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .find(b => b.textContent.trim() === label);
   }

   function follows(): HTMLSelectElement {
      return q<HTMLSelectElement>("#rich-title-box-follow");
   }

   function driverBox(): DynamicComboBox | null {
      return comp.debugElement.query(By.css("#rich-title-box-driver"))?.componentInstance ?? null;
   }

   beforeEach(() => {
      ConditionDialogStub.last = null;
      answers = [];
      opened = [];
      const modal = {
         open: vi.fn((content: any, options: any) => {
            const instance: any = {};
            const answer = answers.shift() ?? { cancel: true };
            opened.push({ content, options, instance });
            const result = answer.wait ??
               (answer.cancel ? Promise.reject("cancel") : Promise.resolve(answer.value));
            return { componentInstance: instance, result };
         })
      };
      TestBed.configureTestingModule({
         imports: [RichTitleBoxHighlightPane, HttpClientTestingModule],
         providers: [{ provide: NgbModal, useValue: modal }]
      }).overrideComponent(RichTitleBoxHighlightPane, {
         remove: { imports: [VSConditionDialog] },
         add: { imports: [ConditionDialogStub] }
      });
   });

   afterEach(() => comp?.nativeElement.remove());

   it("isAbsentWithoutABoxAndPresentWithOne", () => {
      const target = ticketsCell();
      target.box = null;
      create(target, null);
      expect(q(".rich-title-scope")).toBeNull();
      expect(comp.nativeElement.textContent.trim()).toBe("");
      target.box = box();
      comp.detectChanges();
      expect(text(".rich-title-scope-title")).toBe("_#(js:Highlight)");
      expect(text(".rich-title-scope-note")).toBe("_#(js:this box)");
   });

   it("theFollowsSelectListsOnlyTheRunsThatCanBeFollowed", () => {
      create();
      const select = follows();
      expect(select.labels[0].textContent.trim()).toBe("_#(js:Follows)");
      expect(Array.from(select.options).map(o => o.value)).toEqual(["r2"]);
      expect(select.options[0].textContent.trim()).toBe(runLabel(cell.runs[1], 1));
      expect(select.value).toBe("r2");
      expect(driverBox()).toBeNull();
      expect(button("_#(js:Use a different number)")).toBeDefined();
      expect(button("_#(js:Follow a run)")).toBeUndefined();
   });

   it("aFollowsOptionShowsTheRunsShownTextAndFallsBackWithoutAPreview", () => {
      create();
      expect(follows().options[0].textContent.trim()).toBe(runLabel(cell.runs[1], 1));
      pane.runPreviews = [{ id: "r2", match: null, driverType: "double", driverText: "99.3",
                            text: "99.3%" }];
      comp.detectChanges();
      expect(follows().options[0].textContent.trim()).toBe("99.3%");
      pane.runPreviews = [{ id: "r2", match: null, driverType: "double", driverText: null,
                            text: "" }];
      comp.detectChanges();
      expect(follows().options[0].textContent.trim()).toBe(runLabel(cell.runs[1], 1));
   });

   it("theFirstRulesConditionDialogIsTypedByTheBoxPreview", () => {
      create(ticketsCell({ follow: "r2", highlights: [] }), preview(null, "Online", "string"));
      const first = rule("Healthy");
      cell.box.highlights = [first];
      answers.push({ cancel: true });
      pane.editConditions(first);
      expect(pane.conditionModel.fields).toEqual([driverField("string")]);
   });

   it("aBoxThatFollowsNothingYetOffersABlankChoice", () => {
      create(ticketsCell(), null);
      const select = follows();
      expect(Array.from(select.options).map(o => o.value)).toEqual(["", "r2"]);
      expect(select.value).toBe("");
      select.value = "r2";
      select.dispatchEvent(new Event("change"));
      comp.detectChanges();
      expect(cell.box.follow).toBe("r2");
      expect(cell.box.driver).toBeNull();
      expect(changed).toBe(1);
      expect(Array.from(follows().options).map(o => o.value)).toEqual(["r2"]);
   });

   it("useADifferentNumberShowsTheDriverFieldAndClearsFollow", () => {
      create();
      document.body.appendChild(comp.nativeElement);
      const own = button("_#(js:Use a different number)");
      expect(own.getAttribute("type")).toBe("button");
      own.click();
      comp.detectChanges();
      expect(cell.box.follow).toBeNull();
      expect(cell.box.driver).toBe("");
      expect(changed).toBe(1);
      expect(follows()).toBeNull();
      const field = driverBox();
      expect(field).not.toBeNull();
      expect(text("#rich-title-box-driver-label")).toBe("_#(js:richTitle.driver)");
      expect(field.ariaLabelledby).toBe("rich-title-box-driver-label");
      expect(field.vsId).toBe("rt1");
      expect(field.assemblyName).toBe("Chart1");
      expect(field.variables).toEqual(["region"]);
      expect(field.isCondition).toBe(true);
      expect(field.columnTreeRoot).toBe(trees.columnTree);
      expect(field.functionTreeRoot).toBe(trees.functionTree);
      expect(field.operatorTreeRoot).toBe(trees.operatorTree);
      expect(field.scriptDefinitions).toBe(trees.scriptDefinitions);
      expect(document.activeElement).toBe(q("#rich-title-box-driver input"));
      expect(button("_#(js:Use a different number)")).toBeUndefined();
   });

   it("anOwnDriverScriptFindingShowsUnderTheDriverField", () => {
      const view: RichTitleBoxPreview = {
         ...preview(null, null),
         findings: [{ kind: "SCRIPT", field: "DRIVER", message: "nosuch is not defined" }]
      };
      create(ticketsCell({ driver: "=nosuch.value", highlights: slaRules() }), view);
      expect(comp.nativeElement.querySelector(".shell-form-row--field").textContent)
         .toContain("nosuch is not defined");
   });

   it("followARunRestoresFollow", () => {
      create(ticketsCell({ driver: "=[x]", highlights: slaRules() }));
      document.body.appendChild(comp.nativeElement);
      expect(follows()).toBeNull();
      expect(driverBox().value).toBe("=[x]");
      button("_#(js:Follow a run)").click();
      comp.detectChanges();
      expect(cell.box.follow).toBe("r2");
      expect(cell.box.driver).toBeNull();
      expect(changed).toBe(1);
      expect(driverBox()).toBeNull();
      expect(follows().value).toBe("r2");
      expect(document.activeElement).toBe(follows());
   });

   it("theDriverFieldWritesTheBoxDriverAndStaysWhenCleared", () => {
      create(ticketsCell({ driver: "", highlights: slaRules() }));
      driverBox().valueChange.emit("=[x]");
      comp.detectChanges();
      expect(cell.box.driver).toBe("=[x]");
      driverBox().valueChange.emit("   ");
      comp.detectChanges();
      expect(cell.box.driver).toBe("");
      expect(cell.box.follow).toBeNull();
      expect(driverBox()).not.toBeNull();
      expect(changed).toBe(2);
   });

   it("theDriverFieldWarnsOfATrap", () => {
      create(ticketsCell({ driver: "=sum(Orders, 'Amount', 'Status')" }));
      const notes = Array.from(comp.nativeElement.querySelectorAll(".rich-title-field-note"))
         .map((n: HTMLElement) => n.textContent.trim());
      expect(notes).toEqual([trapText("aggregate")]);
   });

   it("withoutARunToFollowTheOwnFieldShows", () => {
      const target = ticketsCell();
      target.runs = [target.runs[0]];
      create(target, null);
      expect(follows()).toBeNull();
      expect(driverBox()).not.toBeNull();
      expect(button("_#(js:Follow a run)")).toBeUndefined();
   });

   it("addAsksForANameThenStartsTheBoxRules", async () => {
      create(ticketsCell(), null);
      const conditions = [cond(LESS_THAN, 99)];
      answers.push({ value: { name: "Critical", renameIndex: -1 } },
                   { value: { tableName: null, fields: [], conditionList: conditions } });
      button("+ _#(js:Add)").click();
      expect(opened[0].content).toBe(AddHighlightDialog);
      expect(opened[0].options.backdrop).toBe("static");
      expect(opened[0].instance.renameIndex).toBe(-1);
      expect(opened[0].instance.highlights).toEqual([]);
      await settle();
      comp.detectChanges();
      expect(cell.box.follow).toBe("r2");
      expect(cell.box.highlights.map(r => r.name)).toEqual(["Critical"]);
      expect(opened.length).toBe(2);
      expect(opened[1].content).toBeInstanceOf(TemplateRef);
      expect(opened[1].options).toEqual(
         { size: "lg", backdrop: "static", windowClass: "condition-dialog" });
      expect(cell.box.highlights[0].conditions).toEqual(conditions);
      expect(changed).toBe(2);
      expect(names()).toEqual(["Critical"]);
      expect(rows()[0].classList).toContain("selected");
      expect(follows().value).toBe("r2");
   });

   describe("addTypesTheDriverField", () => {
      const runPreview = (driverType: string) =>
         [{ id: "r2", match: null, driverType, driverText: "Delayed", text: "Delayed" }];

      async function addFirstRule(view: RichTitleBoxPreview | null,
                                  previews: any[]): Promise<void>
      {
         create(ticketsCell(), view);
         pane.runPreviews = previews;
         answers.push({ value: { name: "Critical", renameIndex: -1 } }, { cancel: true });
         button("+ _#(js:Add)").click();
         await settle();
      }

      it("fromTheFollowedRunWithoutABoxPreview", async () => {
         await addFirstRule(null, runPreview("string"));
         expect(cell.box.follow).toBe("r2");
         expect(pane.conditionModel.fields).toEqual([driverField("string")]);
      });

      it("fromTheBoxPreviewWhenThereIsOne", async () => {
         await addFirstRule(preview(null, "5", "double"), runPreview("string"));
         expect(pane.conditionModel.fields).toEqual([driverField("double")]);
      });

      it("toDoubleWithNeither", async () => {
         await addFirstRule(null, []);
         expect(pane.conditionModel.fields).toEqual([driverField("double")]);
      });
   });

   it("addKeepsAnOwnDriver", async () => {
      create(ticketsCell({ driver: "" }), null);
      answers.push({ value: { name: "Critical", renameIndex: -1 } }, { cancel: true });
      button("+ _#(js:Add)").click();
      await settle();
      comp.detectChanges();
      expect(cell.box.follow).toBeNull();
      expect(cell.box.driver).toBe("");
      expect(cell.box.highlights.map(r => r.name)).toEqual(["Critical"]);
      expect(driverBox()).not.toBeNull();
      expect(changed).toBe(1);
   });

   it("addKeepsTheRunAlreadyFollowed", async () => {
      const target = ticketsCell({ follow: "r4" });
      target.runs.push(run("r4", "$(goal)"));
      create(target, null);
      answers.push({ value: { name: "Critical", renameIndex: -1 } }, { cancel: true });
      button("+ _#(js:Add)").click();
      await settle();
      expect(cell.box.follow).toBe("r4");
   });

   it("theButtonsEditTheBoxRules", async () => {
      create();
      expect(names()).toEqual(["Critical", "Warning"]);
      rows()[1].click();
      comp.detectChanges();
      expect(rows()[1].classList).toContain("selected");
      button("_#(js:Up)").click();
      comp.detectChanges();
      expect(cell.box.highlights.map(r => r.name)).toEqual(["Warning", "Critical"]);
      expect(rows()[0].classList).toContain("selected");
      expect(changed).toBe(1);
      button("_#(js:Down)").click();
      comp.detectChanges();
      expect(cell.box.highlights.map(r => r.name)).toEqual(["Critical", "Warning"]);
      expect(changed).toBe(2);
      expect(button("_#(js:Down)").disabled).toBe(true);
      answers.push({ value: { name: "Amber", renameIndex: 1 } });
      button("_#(js:Rename)").click();
      expect(opened[0].content).toBe(AddHighlightDialog);
      expect(opened[0].instance.renameIndex).toBe(1);
      expect(opened[0].instance.highlights).toEqual([{ name: "Critical" }, { name: "Warning" }]);
      await settle();
      comp.detectChanges();
      expect(cell.box.highlights.map(r => r.name)).toEqual(["Critical", "Amber"]);
      expect(changed).toBe(3);
      button("_#(js:Delete)").click();
      comp.detectChanges();
      expect(cell.box.highlights.map(r => r.name)).toEqual(["Critical"]);
      expect(rows()[0].classList).toContain("selected");
      expect(changed).toBe(4);
      button("_#(js:Delete)").click();
      comp.detectChanges();
      expect(cell.box.highlights).toEqual([]);
      expect(button("_#(js:Delete)").disabled).toBe(true);
      expect(button("_#(js:Rename)").disabled).toBe(true);
      expect(changed).toBe(5);
   });

   it("theWarningChipSetsBothColours", () => {
      create(ticketsCell({ follow: "r2", background: "tone:neutral", foreground: "#222222",
                          highlights: [rule("Late", [cond(GREATER_THAN, 300)])] }));
      const field = comp.debugElement.query(By.directive(RichTitleBadgeColorField))
         .componentInstance as RichTitleBadgeColorField;
      expect(field.noneLabel).toBe("_#(js:Unchanged)");
      expect(field.label).toBe("_#(js:Colour)");
      expect(field.tones).toBe(TONES);
      expect(field.baseBackground).toBe("tone:neutral");
      expect(field.baseForeground).toBe("#222222");
      expect(field.background).toBeNull();
      expect(field.foreground).toBeNull();
      const warning = Array.from<HTMLButtonElement>(
         comp.nativeElement.querySelectorAll(".rich-title-badge-choice"))
         .find(b => b.textContent.trim() === "_#(js:Warning)");
      warning.click();
      comp.detectChanges();
      expect(cell.box.highlights[0].background).toBe("tone:warning");
      expect(cell.box.highlights[0].foreground).toBe("tone:warning");
      expect(changed).toBe(1);
      expect(field.background).toBe("tone:warning");
      button("_#(js:Unchanged)").click();
      expect(cell.box.highlights[0].background).toBeNull();
      expect(cell.box.highlights[0].foreground).toBeNull();
      expect(changed).toBe(2);
   });

   it("theRuleColourOffersNeutral", () => {
      create(ticketsCell({ follow: "r2", background: "tone:warning", foreground: "#222222",
                          highlights: [rule("Late", [cond(GREATER_THAN, 300)])] }));
      const field = comp.debugElement.query(By.directive(RichTitleBadgeColorField))
         .componentInstance as RichTitleBadgeColorField;
      expect(field.neutralTone).toBe(true);
      const neutral = Array.from<HTMLButtonElement>(
         comp.nativeElement.querySelectorAll(".rich-title-badge-choice"))
         .find(b => b.textContent.trim() === "_#(js:Neutral)");
      neutral.click();
      comp.detectChanges();
      expect(cell.box.highlights[0].background).toBe("tone:neutral");
      expect(cell.box.highlights[0].foreground).toBe("tone:neutral");
   });

   it("aBoxRuleHasNoFontPolarityOrStateWord", () => {
      create();
      expect(q("font-pane")).toBeNull();
      expect(q("#rich-title-rule-font-mode")).toBeNull();
      expect(q("#rich-title-polarity")).toBeNull();
      expect(q("#rich-title-state-word")).toBeNull();
      expect(comp.nativeElement.textContent).not.toContain("_#(js:Font)");
   });

   it("nestsTheSelectedRuleColour", () => {
      create();
      const kids = q(".rich-title-rule-buttons").nextElementSibling as HTMLElement;
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelector("rich-title-badge-color-field")).not.toBeNull();
      expect(kids.querySelector("label").textContent.trim()).toBe("_#(js:Colour)");
   });

   it("theRuleChipShowsTheRuleColours", () => {
      create();
      const warning = TONES.find(t => t.name === "warning");
      const chip = rows()[1].querySelector<HTMLElement>(".rich-title-rule-chip");
      expect(chip.style.backgroundColor).toBe(rgb(warning.lightFill));
      expect(chip.style.color).toBe(rgb(warning.lightInk));
      expect(chip.classList).toContain("rich-title-rule-pill");
   });

   it("theNowMarkSitsOnThePreviewMatch", () => {
      create(undefined, preview("Warning"));
      expect(comp.nativeElement.querySelectorAll(".rich-title-rule-now").length).toBe(1);
      expect(rows()[1].classList).toContain("rich-title-rule-now");
      expect(rows()[1].textContent).toContain("_#(js:now)");
      expect(rows()[0].textContent).not.toContain("_#(js:now)");
      pane.preview = preview(null);
      comp.detectChanges();
      expect(comp.nativeElement.querySelectorAll(".rich-title-rule-now").length).toBe(0);
   });

   it("theDriverLineReadsThePreview", () => {
      create(undefined, preview(null, "99.3"));
      expect(text(".rich-title-driver-now")).toBe("_#(js:Driver now:) 99.3");
      pane.preview = preview(null, null);
      comp.detectChanges();
      expect(text(".rich-title-driver-now")).toBe("_#(js:Driver is empty)");
      pane.preview = null;
      comp.detectChanges();
      expect(text(".rich-title-driver-now")).toBe("_#(js:Driver is empty)");
   });

   // the preview reads only a box whose rules have a condition
   it("theDriverLineWaitsForARuleWithACondition", () => {
      create(ticketsCell({ follow: "r2", highlights: [rule("Late")] }), null);
      expect(q(".rich-title-driver-now")).toBeNull();
      cell.box.highlights[0].conditions = [cond(GREATER_THAN, 300)];
      comp.detectChanges();
      expect(q(".rich-title-driver-now")).not.toBeNull();
   });

   it("theDeletedRunNoteShowsAfterDeleteRun", () => {
      create();
      expect(comp.nativeElement.textContent).not.toContain(DELETED);
      deleteRun(draft, cell, cell.runs[1]);
      comp.detectChanges();
      expect(cell.box.follow).toBe("r2");
      expect(text(".rich-title-box-follow-note")).toBe(DELETED);
      expect(follows().value).toBe("");
      expect(button("_#(js:Use a different number)")).toBeDefined();
   });

   it("aRunMovedToAnotherCellGetsTheMovedNote", () => {
      create();
      expect(moveRunToColumn(draft, cell, cell.runs[1], 0)).toBe(true);
      comp.detectChanges();
      expect(text(".rich-title-box-follow-note")).toBe(MOVED);
   });

   it("aRunThatTurnsIntoACaptionGetsTheUnfollowableNote", () => {
      create();
      cell.runs[1].value = "412";
      comp.detectChanges();
      expect(text(".rich-title-box-follow-note")).toBe(UNFOLLOWABLE);
   });

   it("stateBadgeAddsTheBadgeAndTheHintGoes", () => {
      create();
      const hint = q(".rich-title-hint");
      expect(hint.querySelector("span").textContent.trim()).toBe("_#(js:Only colour shows the state.)");
      expect(Array.from(hint.querySelectorAll("button")).map(b => b.textContent.trim()))
         .toEqual(["+ _#(js:State badge)"]);
      const expected: RichTitleDraft = JSON.parse(JSON.stringify(draft));
      insertBoxStateBadge(expected, expected.cells[0]);
      button("+ _#(js:State badge)").click();
      expect(draft).toEqual(expected);
      expect(cell.runs.map(r => r.type)).toEqual(["text", "text", "text", "badge"]);
      expect(cell.runs[3].driver).toBe("=count");
      expect(changed).toBe(1);
      comp.detectChanges();
      expect(q(".rich-title-hint")).toBeNull();
   });

   it("noHintWithoutAColour", () => {
      create(ticketsCell({ follow: "r2", highlights: [rule("Late", [cond(GREATER_THAN, 300)])] }));
      expect(q(".rich-title-hint")).toBeNull();
   });

   it("aFullCellShowsTheCapMessage", () => {
      const target = ticketsCell({ follow: "r2", highlights: slaRules() });
      target.runs.push(...Array.from({ length: 9 }, (_, i) => run("o" + i, "x")));
      create(target);
      button("+ _#(js:State badge)").click();
      comp.detectChanges();
      expect(cell.runs.length).toBe(12);
      expect(text(".rich-title-hint")).toContain(capMessage("runs"));
      expect(changed).toBe(0);
   });

   it("addStopsAtEightRules", () => {
      create(ticketsCell({ follow: "r2", highlights: many(7) }));
      const add = button("+ _#(js:Add)");
      expect(add.disabled).toBe(false);
      expect(add.hasAttribute("title")).toBe(false);
      cell.box.highlights.push(rule("R7"));
      comp.detectChanges();
      expect(add.disabled).toBe(true);
      expect(add.getAttribute("title")).toBe(BOX_CAP);
      pane.add();
      expect(opened.length).toBe(0);
   });

   it("editConditionsSendsOneDriverFieldTypedByThePreview", async () => {
      create(undefined, preview(null, "Q3", "string"));
      let release: (value: any) => void;
      answers.push({ wait: new Promise(resolve => release = resolve) });
      button("_#(js:Edit conditions)…").click();
      const model = pane.conditionModel;
      expect(model.tableName).toBeNull();
      expect(model.fields).toEqual([driverField("string")]);
      const stored = cell.box.highlights[0].conditions;
      expect(model.conditionList).toEqual(stored);
      expect(model.conditionList).not.toBe(stored);
      const committed = [cond(GREATER_THAN, 5)];
      release({ tableName: null, fields: [], conditionList: committed });
      await settle();
      expect(cell.box.highlights[0].conditions).toEqual(committed);
      expect(changed).toBe(1);

      pane.preview = null;
      comp.detectChanges();
      answers.push({ cancel: true });
      button("_#(js:Edit conditions)…").click();
      expect(pane.conditionModel.fields).toEqual([driverField("double")]);
      await settle();
      expect(cell.box.highlights[0].conditions).toEqual(committed);
      expect(changed).toBe(1);
   });

   it("theConditionDialogGetsTheChartAndItsVariables", () => {
      create();
      answers.push({ wait: new Promise(() => {}) });
      button("_#(js:Edit conditions)…").click();
      const view = (opened[0].content as TemplateRef<any>)
         .createEmbeddedView({ close: vi.fn(), dismiss: vi.fn() });
      view.detectChanges();
      const stub = ConditionDialogStub.last;
      expect(stub.model).toBe(pane.conditionModel);
      expect(stub.runtimeId).toBe("rt1");
      expect(stub.assemblyName).toBe("Chart1");
      expect(stub.variableValues).toEqual(["region"]);
      expect(stub.supportApply).toBe(false);
      expect(stub.isHighlight).toBe(true);
      expect(stub.nonSupportBrowseFields).toEqual(["Driver"]);
      view.destroy();
   });
});
