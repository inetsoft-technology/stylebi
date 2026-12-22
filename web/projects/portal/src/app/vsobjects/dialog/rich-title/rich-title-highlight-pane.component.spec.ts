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
import {
   ApplicationRef, Component, EventEmitter, Input, Output, TemplateRef
} from "@angular/core";
import { ComponentFixture, fakeAsync, flush, TestBed, tick } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { FontInfo } from "../../../common/data/format-info-model";
import { ConditionPipe } from "../../../widget/condition/condition.pipe";
import { DropdownView } from "../../../widget/dropdown-view/dropdown-view.component";
import { FontPane } from "../../../widget/font-pane/font-pane.component";
import { AddHighlightDialog } from "../../../widget/highlight/add-highlight-dialog.component";
import { VSConditionDialog } from "../vs-condition-dialog.component";
import { RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import { RichTitleColorField } from "./rich-title-color-field.component";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleFinding, RichTitleRuleDraft, RichTitleRunDraft, RichTitleRunPreview
} from "./rich-title-draft";
import { findingText } from "./rich-title-checks";
import { capMessage } from "./rich-title-draft-ops";
import { RichTitleHighlightPane } from "./rich-title-highlight-pane.component";
import { driverField, insertDirectionSymbol, insertStateBadge } from "./rich-title-rule-ops";
import { TONES } from "./rich-title-test-tones";

const LESS_THAN = 3;
const GREATER_THAN = 4;
const C11 = "_#(js:Thresholds can read parameters and other objects. To compare with this chart's data, put it in the Driver.)";
const RULE_CAP = "_#(js:A run can have at most 8 rules.)";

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
   @Input() checkTrap: any;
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

function textRun(id: string, rules: RichTitleRuleDraft[] | null,
                 driver: string | null = "=[x]"): RichTitleRunDraft
{
   return {
      type: "text", id, value: "Revenue", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, driver, highlights: rules
   };
}

function symbolRun(rules: RichTitleRuleDraft[]): RichTitleRunDraft {
   return {
      type: "symbol", id: "r1", value: "", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, shape: "AUTO", driver: "=[x]", background: null,
      highlights: rules
   };
}

function badgeRun(rules: RichTitleRuleDraft[]): RichTitleRunDraft {
   return {
      type: "badge", id: "r1", value: "=[v]", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, shape: null, driver: null, background: null,
      highlights: rules, showStateWord: false
   };
}

function twoRules(): RichTitleRunDraft {
   return textRun("r1", [
      rule("Low", [cond(LESS_THAN, 0)], "tone:bad"),
      rule("High", [cond(GREATER_THAN, 10)], "tone:good")
   ]);
}

function many(n: number): RichTitleRuleDraft[] {
   return Array.from({ length: n }, (_, i) => rule("R" + i, [cond(GREATER_THAN, i)]));
}

function preview(match: string | null, driverText: string | null = "-3.2",
                 driverType: string = "double"): RichTitleRunPreview
{
   return { id: "r1", match, driverType, driverText };
}

function rgb(hex: string): string {
   const n = parseInt(hex.substring(1), 16);
   return `rgb(${n >> 16}, ${(n >> 8) & 255}, ${n & 255})`;
}

const settle = () => new Promise(resolve => setTimeout(resolve, 0));

describe("RichTitleHighlightPane", () => {
   let comp: ComponentFixture<RichTitleHighlightPane>;
   let pane: RichTitleHighlightPane;
   let draft: RichTitleDraft;
   let changed: number;
   let answers: Answer[];
   let opened: { content: any, options: any, instance: any }[];

   function create(target: RichTitleRunDraft = twoRules(), others: RichTitleRunDraft[] = [],
                   view: RichTitleRunPreview | null = preview(null)): void
   {
      const cell: RichTitleCellDraft = {
         row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null,
         runs: [target, ...others]
      };
      draft = {
         columns: [{ width: "FILL", align: "START" }],
         rows: [{ height: 0, vAlign: "BASELINE" }],
         cells: [cell],
         runIdMark: 1
      };
      comp = TestBed.createComponent(RichTitleHighlightPane);
      pane = comp.componentInstance;
      pane.draft = draft;
      pane.cell = cell;
      pane.run = target;
      pane.tones = TONES;
      pane.dark = false;
      pane.preview = view;
      pane.runtimeId = "rt1";
      pane.objectId = "Chart1";
      pane.variableValues = ["region"];
      changed = 0;
      pane.changed.subscribe(() => changed++);
      comp.detectChanges();
   }

   function rows(): HTMLElement[] {
      return Array.from(comp.nativeElement.querySelectorAll(".rich-title-rule"));
   }

   function names(): string[] {
      return rows().map(r => r.querySelector(".rich-title-rule-chip").textContent.trim());
   }

   function conditionTexts(): string[] {
      return rows().map(r => r.querySelector(".rich-title-rule-condition").textContent.trim());
   }

   function button(text: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .find(b => b.textContent.trim() === text);
   }

   function text(selector: string): string | undefined {
      return comp.nativeElement.querySelector(selector)?.textContent.trim();
   }

   function choose(id: string, value: string): void {
      const el: HTMLSelectElement = comp.nativeElement.querySelector("#" + id);
      el.value = value;
      el.dispatchEvent(new Event("change"));
      comp.detectChanges();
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
         imports: [RichTitleHighlightPane, HttpClientTestingModule],
         providers: [{ provide: NgbModal, useValue: modal }]
      }).overrideComponent(RichTitleHighlightPane, {
         remove: { imports: [VSConditionDialog] },
         add: { imports: [ConditionDialogStub] }
      });
   });

   it("listsRulesWithTheirConditionText", () => {
      create();
      const pipe = new ConditionPipe();
      expect(text(".rich-title-scope-title")).toBe("_#(js:Highlight)");
      expect(text(".rich-title-scope-note")).toBe("_#(js:this run)");
      expect(rows().length).toBe(2);
      expect(names()).toEqual(["Low", "High"]);
      expect(conditionTexts()).toEqual([
         pipe.transform(cond(LESS_THAN, 0)), pipe.transform(cond(GREATER_THAN, 10))]);
      expect(conditionTexts()[0]).toContain("[Driver]");
   });

   it("aJunctionReadsBetweenConditions", () => {
      const pipe = new ConditionPipe();
      const low = cond(GREATER_THAN, 0);
      const high = cond(LESS_THAN, 10);
      create(textRun("r1", [rule("Band", [low, { jsonType: "junction", type: 0, level: 0 }, high])]));
      expect(conditionTexts()).toEqual([
         `${pipe.transform(low)} [and] ${pipe.transform(high)}`]);
   });

   it("up and down say that the first matching rule is used", () => {
      create();
      const order = "_#(js:Rules are tried in order, and the first one that matches is used.)";
      expect(button("_#(js:Up)").title).toBe(order);
      expect(button("_#(js:Down)").title).toBe(order);
   });

   it("aRuleWithoutAConditionSaysSo", () => {
      create(textRun("r1", [rule("Empty")]));
      expect(conditionTexts()).toEqual(["(_#(js:no condition))"]);
   });

   it("theMatchingRuleIsMarkedNow", () => {
      create(twoRules(), [], preview("High"));
      expect(comp.nativeElement.querySelectorAll(".rich-title-rule-now").length).toBe(1);
      expect(rows()[1].classList).toContain("rich-title-rule-now");
      expect(rows()[1].textContent).toContain("_#(js:now)");
      expect(rows()[1].querySelector<HTMLElement>(".rich-title-rule-now-mark").title)
         .toBe("_#(js:This rule matches the current data.)");
      expect(rows()[0].textContent).not.toContain("_#(js:now)");
      pane.preview = preview(null);
      comp.detectChanges();
      expect(comp.nativeElement.querySelectorAll(".rich-title-rule-now").length).toBe(0);
      expect(comp.nativeElement.textContent).not.toContain("_#(js:now)");
   });

   it("theDriverLineReadsThePreview", () => {
      create(twoRules(), [], preview(null, "-3.2"));
      expect(text(".rich-title-driver-now")).toBe("_#(js:Driver now:) -3.2");
      pane.preview = preview(null, null);
      comp.detectChanges();
      expect(text(".rich-title-driver-now")).toBe("_#(js:Driver is empty)");
      pane.preview = null;
      comp.detectChanges();
      expect(text(".rich-title-driver-now")).toBe("_#(js:Driver is empty)");
   });

   it("addAsksForANameThenConditions", async () => {
      create(textRun("r1", [rule("Low", [cond(LESS_THAN, 0)], "tone:bad")]));
      const conditions = [cond(GREATER_THAN, 10)];
      answers.push({ value: { name: "High", renameIndex: -1 } },
                   { value: { tableName: null, fields: [], conditionList: conditions } });
      button("+ _#(js:Add)").click();
      expect(opened[0].content).toBe(AddHighlightDialog);
      expect(opened[0].options.backdrop).toBe("static");
      expect(opened[0].instance.renameIndex).toBe(-1);
      expect(opened[0].instance.highlights).toEqual([{ name: "Low" }]);
      await settle();
      comp.detectChanges();
      expect(opened.length).toBe(2);
      expect(opened[1].content).toBeInstanceOf(TemplateRef);
      expect(opened[1].options).toEqual(
         { size: "lg", backdrop: "static", windowClass: "condition-dialog" });
      expect(pane.run.highlights.map(r => r.name)).toEqual(["Low", "High"]);
      expect(pane.run.highlights[1].conditions).toEqual(conditions);
      expect(changed).toBeGreaterThan(0);
      expect(names()).toEqual(["Low", "High"]);
      expect(rows()[1].classList).toContain("selected");
   });

   it("cancellingConditionsKeepsTheNamedRule", async () => {
      create(textRun("r1", []));
      answers.push({ value: { name: "High", renameIndex: -1 } }, { cancel: true });
      button("+ _#(js:Add)").click();
      await settle();
      comp.detectChanges();
      expect(opened.length).toBe(2);
      expect(pane.run.highlights).toEqual([rule("High")]);
      expect(conditionTexts()).toEqual(["(_#(js:no condition))"]);
      expect(changed).toBe(1);
   });

   it("aTakenNameAddsNothing", async () => {
      create();
      answers.push({ value: { name: "Low", renameIndex: -1 } });
      button("+ _#(js:Add)").click();
      await settle();
      expect(opened.length).toBe(1);
      expect(pane.run.highlights.map(r => r.name)).toEqual(["Low", "High"]);
      expect(changed).toBe(0);
   });

   it("aSeededRuleShowsItsTranslatedName", () => {
      create(badgeRun([rule("Better", [cond(GREATER_THAN, 0)]), rule("Behind")]));
      expect(names()).toEqual(["_#(js:Better)", "Behind"]);
   });

   it("renamingASeededRuleToItsShownNameKeepsTheStoredWord", async () => {
      create(badgeRun([rule("Better", [cond(GREATER_THAN, 0)]), rule("Worse")]));
      answers.push({ value: { name: "_#(js:Better)", renameIndex: 0 } });
      button("_#(js:Rename)").click();
      expect(opened[0].instance.highlights).toEqual([{ name: "_#(js:Better)" }, { name: "_#(js:Worse)" }]);
      await settle();
      comp.detectChanges();
      expect(pane.run.highlights.map(r => r.name)).toEqual(["Better", "Worse"]);
      expect(changed).toBe(0);
   });

   it("renamingASeededRuleToNewTextStoresIt", async () => {
      create(badgeRun([rule("Better", [cond(GREATER_THAN, 0)]), rule("Worse")]));
      answers.push({ value: { name: "Ahead", renameIndex: 0 } });
      button("_#(js:Rename)").click();
      await settle();
      comp.detectChanges();
      expect(pane.run.highlights.map(r => r.name)).toEqual(["Ahead", "Worse"]);
      expect(names()).toEqual(["Ahead", "_#(js:Worse)"]);
      expect(changed).toBe(1);
   });

   it("addStopsAtEightRules", () => {
      create(textRun("r1", many(7)));
      const add = button("+ _#(js:Add)");
      expect(add.disabled).toBe(false);
      expect(add.hasAttribute("title")).toBe(false);
      pane.run.highlights.push(rule("R7"));
      comp.detectChanges();
      expect(rows().length).toBe(8);
      expect(add.disabled).toBe(true);
      expect(add.getAttribute("title")).toBe(RULE_CAP);
      pane.add();
      expect(opened.length).toBe(0);
   });

   it("aRunLoadedWithNineRulesShowsAll", () => {
      create(textRun("r1", many(9)));
      expect(rows().length).toBe(9);
      expect(button("+ _#(js:Add)").disabled).toBe(true);
      expect(button("+ _#(js:Add)").getAttribute("title")).toBe(RULE_CAP);
   });

   it("editConditionsSendsOneDriverField", async () => {
      create(twoRules(), [], preview(null, "Q3", "string"));
      let release: (value: any) => void;
      answers.push({ wait: new Promise(resolve => release = resolve) });
      button("_#(js:Edit conditions)…").click();
      const model = pane.conditionModel;
      expect(model.tableName).toBeNull();
      expect(model.fields.length).toBe(1);
      expect(model.fields[0].name).toBe("Driver");
      expect(model.fields[0].dataType).toBe("string");
      expect(model.fields[0]).toEqual(driverField("string"));
      const stored = pane.run.highlights[0].conditions;
      expect(model.conditionList).toEqual(stored);
      expect(model.conditionList).not.toBe(stored);
      model.conditionList[0].values[0].value = 99;
      model.conditionList.push({ jsonType: "junction", type: 1, level: 0 });
      expect(pane.run.highlights[0].conditions).toEqual([cond(LESS_THAN, 0)]);
      expect(changed).toBe(0);
      const committed = [cond(GREATER_THAN, 5)];
      release({ tableName: null, fields: [], conditionList: committed });
      await settle();
      expect(pane.run.highlights[0].conditions).toEqual(committed);
      expect(changed).toBe(1);

      pane.preview = null;
      comp.detectChanges();
      answers.push({ cancel: true });
      button("_#(js:Edit conditions)…").click();
      expect(pane.conditionModel.fields).toEqual([driverField("double")]);
      await settle();
      expect(pane.run.highlights[0].conditions).toEqual(committed);
      expect(changed).toBe(1);
   });

   it("theConditionDialogOpensAsTheHighlightDialogOpensIt", () => {
      create();
      answers.push({ wait: new Promise(() => {}) });
      button("_#(js:Edit conditions)…").click();
      const close = vi.fn();
      const dismiss = vi.fn();
      const view = (opened[0].content as TemplateRef<any>).createEmbeddedView({ close, dismiss });
      view.detectChanges();
      const stub = ConditionDialogStub.last;
      expect(stub).not.toBeNull();
      expect(stub.model).toBe(pane.conditionModel);
      expect(stub.runtimeId).toBe("rt1");
      expect(stub.assemblyName).toBe("Chart1");
      expect(stub.variableValues).toEqual(["region"]);
      expect(stub.supportApply).toBe(false);
      expect(stub.isHighlight).toBe(true);
      expect(stub.nonSupportBrowseFields).toEqual(["Driver"]);
      expect(stub.checkTrap).toBeUndefined();
      const result = { tableName: null, fields: [], conditionList: [] };
      stub.onCommit.emit(result);
      expect(close).toHaveBeenCalledWith(result);
      stub.onCancel.emit("cancel");
      expect(dismiss).toHaveBeenCalledWith("cancel");
      view.destroy();
   });

   it("theConditionsButtonSaysWhereThresholdsRun", () => {
      create(textRun("r1", []));
      expect(button("_#(js:Edit conditions)…").getAttribute("title")).toBe(C11);
      expect(button("_#(js:Edit conditions)…").disabled).toBe(true);
      create();
      expect(button("_#(js:Edit conditions)…").getAttribute("title")).toBe(C11);
      expect(button("_#(js:Edit conditions)…").disabled).toBe(false);
   });

   it("fieldsFollowTheRunKind", () => {
      const fontOptions = () => Array.from<HTMLOptionElement>(
         comp.nativeElement.querySelectorAll("#rich-title-rule-font-mode option"))
         .map(o => o.textContent.trim());
      const colourFields = () => comp.debugElement.queryAll(By.directive(RichTitleColorField));
      const badgeField = () => comp.debugElement.query(By.directive(RichTitleBadgeColorField));

      create();
      expect(colourFields().length).toBe(1);
      const colour = colourFields()[0].componentInstance as RichTitleColorField;
      expect(colour.nullLabel).toBe("_#(js:Unchanged)");
      expect(colour.color).toBe("tone:bad");
      expect(colour.role).toBe("text");
      expect(colour.tones).toBe(TONES);
      expect(badgeField()).toBeNull();
      expect(fontOptions()).toEqual(["_#(js:Unchanged)", "_#(js:Custom font)"]);
      colour.colorChange.emit("#aa0000");
      expect(pane.run.highlights[0].foreground).toBe("#aa0000");
      expect(changed).toBe(1);

      create(symbolRun([rule("Up", [cond(GREATER_THAN, 0)], "tone:good")]));
      expect(colourFields().length).toBe(1);
      expect(colourFields()[0].componentInstance.nullLabel).toBe("_#(js:Unchanged)");
      expect(badgeField()).toBeNull();
      expect(comp.nativeElement.querySelector("#rich-title-rule-font-mode")).toBeNull();

      create(badgeRun([rule("Worse", [cond(GREATER_THAN, 0)], "tone:bad", "tone:bad")]));
      pane.dark = true;
      comp.detectChanges();
      const badge = badgeField().componentInstance as RichTitleBadgeColorField;
      expect(badge.noneLabel).toBe("_#(js:Unchanged)");
      expect(badge.background).toBe("tone:bad");
      expect(badge.foreground).toBe("tone:bad");
      expect(badge.tones).toBe(TONES);
      expect(badge.dark).toBe(true);
      expect(colourFields().length).toBe(0);
      expect(fontOptions()).toEqual(["_#(js:Unchanged)", "_#(js:Custom font)"]);
      badge.colorsChange.emit({ background: "tone:warning", foreground: "tone:warning" });
      expect(pane.run.highlights[0].background).toBe("tone:warning");
      expect(pane.run.highlights[0].foreground).toBe("tone:warning");
      expect(changed).toBe(1);
   });

   it("aRuleCustomColourSeedsWhatUnchangedShows", () => {
      const colour = () => comp.debugElement.query(By.directive(RichTitleColorField))
         .componentInstance as RichTitleColorField;
      const badgeField = () => comp.debugElement.query(By.directive(RichTitleBadgeColorField))
         .componentInstance as RichTitleBadgeColorField;
      const clickCustom = () => {
         Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
            .find(b => b.textContent.trim() === "_#(js:Custom colour)…").click();
         comp.detectChanges();
      };
      const darkLook = () => {
         pane.dark = true;
         pane.titleInk = "#e6e1e5";
         comp.detectChanges();
      };

      const toned = textRun("r1", [rule("Low", [cond(LESS_THAN, 0)])]);
      toned.foreground = "tone:good";
      create(toned);
      darkLook();
      expect(colour().darkLook).toBe(true);
      expect(colour().inherited).toBe("#3fbfb2");
      clickCustom();
      expect(pane.run.highlights[0].foreground).toBe("#3fbfb2");

      create(textRun("r1", [rule("Low", [cond(LESS_THAN, 0)])]));
      darkLook();
      expect(colour().inherited).toBe("#e6e1e5");

      const bound = textRun("r1", [rule("Low", [cond(LESS_THAN, 0)])]);
      bound.foreground = "series:f=Region;v=East";
      create(bound);
      pane.series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      darkLook();
      expect(colour().inherited).toBe("#aa0000");

      const badge = badgeRun([rule("Worse", [cond(GREATER_THAN, 0)])]);
      badge.background = "tone:good";
      badge.foreground = "tone:good";
      create(badge);
      darkLook();
      expect(badgeField().baseBackground).toBe("tone:good");
      expect(badgeField().baseForeground).toBe("tone:good");
      expect(badgeField().inherited).toBe("#e6e1e5");
      clickCustom();
      expect(pane.run.highlights[0].background).toBe("#2a4344");
      expect(pane.run.highlights[0].foreground).toBe("#3fbfb2");
   });

   describe("progress run", () => {
      function progressRun(rules: RichTitleRuleDraft[] | null,
                           extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft
      {
         return {
            type: "progress", id: "r1", value: "=Text1.value", target: "100", nullText: null,
            format: null, font: null, foreground: null, breakBefore: false, barWidth: 0,
            barHeight: 8, track: null, driver: null, highlights: rules, hideWhenEmpty: false,
            ...extra
         };
      }

      const colourFields = () => comp.debugElement.queryAll(By.directive(RichTitleColorField))
         .map(f => f.componentInstance as RichTitleColorField);

      it("startsEmptyAndAddAddsARule", async () => {
         create(progressRun(null), [], preview(null, "0.72"));
         expect(rows()).toEqual([]);
         answers.push({ value: { name: "Good", renameIndex: -1 } },
                      { value: { tableName: null, fields: [], conditionList: [cond(GREATER_THAN, 1)] } });
         button("+ _#(js:Add)").click();
         expect(opened[0].content).toBe(AddHighlightDialog);
         await settle();
         comp.detectChanges();
         expect(pane.run.highlights.map(r => r.name)).toEqual(["Good"]);
         expect(names()).toEqual(["Good"]);
         expect(text(".rich-title-driver-now")).toBe("_#(js:Driver now:) 0.72");
      });

      it("aRuleSetsTheFillColourOnly", () => {
         create(progressRun([rule("Good", [cond(GREATER_THAN, 1)], "tone:good")]));
         expect(colourFields().length).toBe(1);
         const colour = colourFields()[0];
         expect([colour.nullLabel, colour.role, colour.series]).toEqual(
            ["_#(js:Unchanged)", "text", null]);
         expect(comp.debugElement.query(By.directive(RichTitleBadgeColorField))).toBeNull();
         expect(comp.nativeElement.querySelector("#rich-title-rule-font-mode")).toBeNull();
         expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
         expect(comp.nativeElement.querySelector("#rich-title-state-word")).toBeNull();
         expect(comp.nativeElement.textContent).not.toContain("_#(js:Series)");
         colour.colorChange.emit("#ffb000");
         expect(pane.run.highlights[0].foreground).toBe("#ffb000");
         expect(pane.run.highlights[0].background).toBeNull();
         expect(pane.run.highlights[0].font).toBeNull();
         expect(changed).toBe(1);
      });

      it("unchangedShowsTheDefaultBlueOrTheBarsColour", () => {
         create(progressRun([rule("Good", [cond(GREATER_THAN, 1)])]));
         expect(colourFields()[0].inherited).toBe("#0490ff");
         pane.dark = true;
         pane.titleInk = "#e6e1e5";
         comp.detectChanges();
         expect(colourFields()[0].inherited).toBe("#4fa5ff");
         create(progressRun([rule("Good", [cond(GREATER_THAN, 1)])], { foreground: "tone:good" }));
         expect(colourFields()[0].inherited).toBe(TONES.find(t => t.name === "good").lightInk);
      });

      it("aChipWithoutARuleColourShowsTheDefaultBlueOrTheBarsColour", () => {
         const bad = TONES.find(t => t.name === "bad");
         const good = TONES.find(t => t.name === "good");
         const chips = () => rows().map(r => r.querySelector<HTMLElement>(".rich-title-rule-chip"));
         create(progressRun([rule("Plain"), rule("Bad", [], "tone:bad")]));
         expect(chips()[0].style.color).toBe(rgb("#0490ff"));
         expect(chips()[1].style.color).toBe(rgb(bad.lightInk));
         expect(chips()[0].style.backgroundColor).toBe("");
         pane.dark = true;
         comp.detectChanges();
         expect(chips()[0].style.color).toBe(rgb("#4fa5ff"));
         expect(chips()[1].style.color).toBe(rgb(bad.darkInk));
         create(progressRun([rule("Plain")], { foreground: "tone:good" }));
         expect(chips()[0].style.color).toBe(rgb(good.lightInk));
         create(progressRun([rule("Plain")], { foreground: "#123456" }));
         expect(chips()[0].style.color).toBe(rgb("#123456"));
      });

      it("aColouredRuleGetsNoColourAloneHint", () => {
         create(progressRun([rule("Good", [cond(GREATER_THAN, 1)], "tone:good")],
                            { driver: "=x" }));
         expect(comp.nativeElement.querySelector(".rich-title-hint")).toBeNull();
      });
   });

   it("aRuleFontIsUnchangedOrCustom", () => {
      const runFont = {
         fontFamily: "Roboto", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "bold"
      } as FontInfo;
      const target = twoRules();
      target.font = runFont;
      create(target);
      expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
      choose("rich-title-rule-font-mode", "custom");
      const font = pane.run.highlights[0].font;
      expect(font).toEqual(runFont);
      expect(font).not.toBe(runFont);
      expect(comp.debugElement.query(By.directive(FontPane)).componentInstance.fontModel)
         .toBe(font);
      choose("rich-title-rule-font-mode", "inherit");
      expect(pane.run.highlights[0].font).toBeNull();
      expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
      expect(changed).toBe(2);
   });

   it("ruleFindingsShowUnderTheRuleFont", () => {
      const font = {
         fontFamily: "Roboto", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "bold"
      } as FontInfo;
      const behind = { ...rule("Behind", [cond(LESS_THAN, 0)]), font };
      const view: RichTitleRunPreview = {
         ...preview(null),
         findings: [
            { kind: "FONT", field: "RULE", rule: "Behind", family: "Roboto" },
            { kind: "FONT", field: "FONT", family: "Arial" }
         ]
      };
      create(textRun("r1", [rule("Ahead"), behind]), [], view);
      pane.findings = view.findings;
      comp.detectChanges();
      const notes = () => Array.from<HTMLElement>(
         comp.nativeElement.querySelectorAll(".rich-title-field-note")).map(n => n.textContent.trim());
      expect(notes()).toEqual([]);
      rows()[1].click();
      comp.detectChanges();
      expect(notes()).toEqual([findingText(view.findings[0])]);
      expect(notes()[0]).toContain("Roboto");
      rows()[0].click();
      comp.detectChanges();
      expect(notes()).toEqual([]);
      pane.findings = null;
      rows()[1].click();
      comp.detectChanges();
      expect(notes()).toEqual([]);
   });

   it("aRuleWithFindingsIsMarked", () => {
      const view: RichTitleRunPreview = {
         ...preview(null),
         findings: [
            { kind: "FONT", field: "RULE", rule: "Behind", family: "Lato" },
            { kind: "FONT", field: "FONT", family: "Arial" }
         ]
      };
      create(textRun("r1", [rule("Ahead"), rule("Behind")]), [], view);
      pane.findings = view.findings;
      comp.detectChanges();
      const [ahead, behind] = rows();
      expect(ahead.querySelector(".rich-title-run-mark")).toBeNull();
      expect(ahead.querySelector(".visually-hidden")).toBeNull();
      const mark = behind.querySelector(".rich-title-run-mark");
      expect(mark.textContent).toBe("!");
      expect(mark.getAttribute("aria-hidden")).toBe("true");
      const hidden = behind.querySelector(".visually-hidden");
      expect(hidden.textContent).toBe(" _#(js:has warnings)");
      expect(names()).toEqual(["Ahead", "Behind"]);
      pane.findings = [];
      comp.detectChanges();
      expect(rows()[1].querySelector(".rich-title-run-mark")).toBeNull();
   });

   it("theRuleFontPaneApplySendsTheRule", () => {
      create(textRun("r1", [{ ...rule("A"), font: {
         fontFamily: "Roboto", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "bold"
      } as FontInfo }]));
      const apply: HTMLButtonElement =
         comp.nativeElement.querySelector("font-pane .popup-editor__button");
      apply.click();
      expect(changed).toBe(1);
   });

   it("theFontPaneIsRecreatedPerRule", () => {
      const font = () => ({
         fontFamily: "Roboto", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
         fontStrikethrough: "normal", fontWeight: "bold"
      } as FontInfo);
      create(textRun("r1", [
         { ...rule("A"), font: font() }, { ...rule("B"), font: font() }
      ]));
      const first = comp.debugElement.query(By.directive(FontPane)).componentInstance;
      expect(first.fontModel).toBe(pane.run.highlights[0].font);
      rows()[1].click();
      comp.detectChanges();
      const second = comp.debugElement.query(By.directive(FontPane)).componentInstance;
      expect(second).not.toBe(first);
      expect(second.fontModel).toBe(pane.run.highlights[1].font);
   });

   it("theButtonsEditTheSelectedRule", async () => {
      create(textRun("r1", [rule("A"), rule("B"), rule("C")]));
      expect(rows()[0].classList).toContain("selected");
      expect(button("_#(js:Up)").disabled).toBe(true);
      expect(button("_#(js:Down)").disabled).toBe(false);
      rows()[1].click();
      comp.detectChanges();
      expect(rows()[1].classList).toContain("selected");
      button("_#(js:Up)").click();
      comp.detectChanges();
      expect(names()).toEqual(["B", "A", "C"]);
      expect(rows()[0].classList).toContain("selected");
      button("_#(js:Down)").click();
      comp.detectChanges();
      expect(names()).toEqual(["A", "B", "C"]);
      expect(rows()[1].classList).toContain("selected");
      button("_#(js:Delete)").click();
      comp.detectChanges();
      expect(names()).toEqual(["A", "C"]);
      expect(rows()[1].classList).toContain("selected");
      expect(changed).toBe(3);

      answers.push({ value: { name: "Z", renameIndex: 1 } });
      button("_#(js:Rename)").click();
      expect(opened[0].content).toBe(AddHighlightDialog);
      expect(opened[0].instance.renameIndex).toBe(1);
      expect(opened[0].instance.highlights).toEqual([{ name: "A" }, { name: "C" }]);
      await settle();
      comp.detectChanges();
      expect(names()).toEqual(["A", "Z"]);
      expect(changed).toBe(4);

      button("_#(js:Delete)").click();
      comp.detectChanges();
      expect(names()).toEqual(["A"]);
      expect(rows()[0].classList).toContain("selected");
      button("_#(js:Delete)").click();
      comp.detectChanges();
      expect(rows().length).toBe(0);
      ["_#(js:Rename)", "_#(js:Up)", "_#(js:Down)", "_#(js:Delete)"].forEach(label => {
         const b = button(label);
         expect(!b || b.disabled).toBe(true);
      });
   });

   it("theChipShowsTheRuleInTheChartsLook", () => {
      const bad = TONES.find(t => t.name === "bad");
      const neutral = TONES.find(t => t.name === "neutral");
      const chips = () => rows().map(r => r.querySelector<HTMLElement>(".rich-title-rule-chip"));

      create(textRun("r1", [rule("Bad", [], "tone:bad"), rule("Fixed", [], "#123456"),
                            rule("Plain")]));
      expect(chips()[0].style.color).toBe(rgb(bad.lightInk));
      expect(chips()[1].style.color).toBe(rgb("#123456"));
      expect(chips()[2].style.color).toBe("");
      expect(chips()[0].classList).not.toContain("rich-title-rule-pill");
      pane.dark = true;
      comp.detectChanges();
      expect(chips()[0].style.color).toBe(rgb(bad.darkInk));

      create(badgeRun([rule("Worse", [], "tone:bad", "tone:bad"), rule("Plain")]));
      expect(chips()[0].classList).toContain("rich-title-rule-pill");
      expect(chips()[0].style.backgroundColor).toBe(rgb(bad.lightFill));
      expect(chips()[0].style.color).toBe(rgb(bad.lightInk));
      expect(chips()[1].style.backgroundColor).toBe(rgb(neutral.lightFill));
      expect(chips()[1].style.color).toBe(rgb(neutral.lightInk));
   });

   it("hintInsertsASymbolAndABadge", () => {
      create();
      expect(text(".rich-title-hint")).toContain("_#(js:Only colour shows what this rule means.)");
      let expected: RichTitleDraft = JSON.parse(JSON.stringify(draft));
      insertDirectionSymbol(expected, expected.cells[0], expected.cells[0].runs[0]);
      button("+ _#(js:Up/down symbol)").click();
      expect(draft).toEqual(expected);
      expect(draft.cells[0].runs.map(r => r.type)).toEqual(["symbol", "text"]);
      expect(changed).toBe(1);
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-hint")).toBeNull();

      create();
      expected = JSON.parse(JSON.stringify(draft));
      insertStateBadge(expected, expected.cells[0], expected.cells[0].runs[0]);
      button("+ _#(js:State badge)").click();
      expect(draft).toEqual(expected);
      expect(draft.cells[0].runs.map(r => r.type)).toEqual(["text", "badge"]);
      expect(changed).toBe(1);
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-hint")).toBeNull();
   });

   it("aBarKeepsTheHintUntilASymbolOrBadgeShowsTheState", () => {
      const kinds: ["+ _#(js:Up/down symbol)" | "+ _#(js:State badge)", string][] =
         [["+ _#(js:Up/down symbol)", "symbol"], ["+ _#(js:State badge)", "badge"]];

      for(const [name, type] of kinds) {
         create();
         const cell = draft.cells[0];
         cell.runs.push({ ...textRun("p1", null, null), type: "progress", target: "100",
                          driver: cell.runs[0].driver });
         comp.detectChanges();
         expect(text(".rich-title-hint")).toContain("_#(js:Only colour shows what this rule means.)");
         button(name).click();
         comp.detectChanges();
         expect(changed).toBe(1);
         expect(comp.nativeElement.querySelector(".rich-title-hint")).toBeNull();

         // the hint returns with the cue gone
         cell.runs.splice(cell.runs.findIndex(r => r.type === type), 1);
         comp.detectChanges();
         expect(comp.nativeElement.querySelector(".rich-title-hint")).not.toBeNull();
      }
   });

   it("hintShowsTheCapMessageWhenFull", () => {
      create(twoRules(), Array.from({ length: 11 }, (_, i) => textRun("o" + i, null, null)));
      expect(text(".rich-title-hint")).not.toContain(capMessage("runs"));
      button("+ _#(js:Up/down symbol)").click();
      comp.detectChanges();
      expect(draft.cells[0].runs.length).toBe(12);
      expect(text(".rich-title-hint")).toContain(capMessage("runs"));
      button("+ _#(js:State badge)").click();
      comp.detectChanges();
      expect(draft.cells[0].runs.length).toBe(12);
      expect(text(".rich-title-hint")).toContain(capMessage("runs"));
      expect(changed).toBe(0);
   });

   it("theCapMessageClearsOnceTheCellHasRoom", () => {
      create(twoRules(), Array.from({ length: 11 }, (_, i) => textRun("o" + i, null, null)));
      button("+ _#(js:Up/down symbol)").click();
      comp.detectChanges();
      expect(text(".rich-title-hint")).toContain(capMessage("runs"));
      draft.cells[0].runs.pop();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-hint")).not.toBeNull();
      expect(text(".rich-title-hint")).not.toContain(capMessage("runs"));
   });

   it("aTextHintKeepsItsTwoButtons", () => {
      create();
      const hint: HTMLElement = comp.nativeElement.querySelector(".rich-title-hint");
      expect(Array.from(hint.querySelectorAll("button")).map(b => b.textContent.trim()))
         .toEqual(["+ _#(js:Up/down symbol)", "+ _#(js:State badge)"]);
   });

   // the Show state word check box sits right below, so the hint has no button of its own
   it("aBadgeHintLeavesTheStateWordToItsCheckBox", () => {
      create(badgeRun([rule("Worse", [cond(GREATER_THAN, 0)], "tone:bad", "tone:bad")]));
      const hint: HTMLElement = comp.nativeElement.querySelector(".rich-title-hint");
      expect(hint.textContent.trim()).toBe("_#(js:Only colour shows the state.)");
      expect(hint.querySelectorAll("button").length).toBe(0);
      expect(button("_#(js:Show state word)")).toBeUndefined();
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-state-word");
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      expect(pane.run.showStateWord).toBe(true);
      expect(changed).toBe(1);
      comp.detectChanges();
      expect(comp.nativeElement.querySelector(".rich-title-hint")).toBeNull();
   });

   it("nestsTheSelectedRule", () => {
      create();
      const buttons: HTMLElement = comp.nativeElement.querySelector(".rich-title-rule-buttons");
      const kids = buttons.nextElementSibling as HTMLElement;
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelector("rich-title-color-field")).not.toBeNull();
      expect(kids.querySelector("#rich-title-rule-font-mode")).not.toBeNull();
   });

   it("aBadgeShowsStateWordHere", () => {
      const hint = "_#(js:Adds the matching rule's name after the badge's text, such as Better or Worse, so the state doesn't rely on colour alone.)";
      create(badgeRun([rule("Worse", [cond(GREATER_THAN, 0)], "tone:bad", "tone:bad")]));
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-state-word");
      expect(box.title).toBe(hint);
      expect(box.labels[0].title).toBe(hint);
      expect(box.labels[0].textContent.trim()).toBe("_#(js:Show state word)");
      // right under the colour-alone hint
      expect(comp.nativeElement.querySelector(".rich-title-hint").nextElementSibling)
         .toBe(box.closest(".form-check"));
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      expect(pane.run.showStateWord).toBe(true);
      expect(changed).toBe(1);
      const finding: RichTitleFinding = { kind: "FONT", field: "STATE_WORD", family: "Roboto" };
      pane.findings = [finding, { ...finding, rule: "Other" }];
      comp.detectChanges();
      const notes = Array.from<HTMLElement>(
         comp.nativeElement.querySelectorAll(".rich-title-field-note"))
         .map(n => n.textContent.trim());
      expect(notes).toContain(findingText(finding));
      expect(notes.length).toBe(1);
      create(textRun("r1", [rule("Ahead")]));
      expect(comp.nativeElement.querySelector("#rich-title-state-word")).toBeNull();
   });

   it("aSymbolGetsNoHint", () => {
      create(symbolRun([rule("Up", [cond(GREATER_THAN, 0)], "tone:good")]));
      expect(comp.nativeElement.querySelector(".rich-title-hint")).toBeNull();
   });

   describe("rule font popup", () => {
      function ruleFont(): FontInfo {
         return {
            fontFamily: "Roboto", fontSize: "14", fontStyle: "normal", fontUnderline: "normal",
            fontStrikethrough: "normal", fontWeight: "bold"
         } as FontInfo;
      }

      function cards(): HTMLElement[] {
         return Array.from(document.body.querySelectorAll<HTMLElement>(".fixed-dropdown"));
      }

      // the rail under the rule's Font row
      function fontKids(): HTMLElement {
         const row = comp.nativeElement.querySelector("#rich-title-rule-font-mode")
            .closest(".shell-form-row--field");
         const kids = row.nextElementSibling as HTMLElement;
         expect(kids?.classList.contains("rich-title-kids")).toBe(true);
         return kids;
      }

      function fontField(): HTMLElement {
         return fontKids().querySelector<HTMLElement>(":scope > .form-floating > dropdown-view");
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

      it("classicKeepsTheRuleFontPaneInline", () => {
         expect(document.body.classList.contains("viz-shell")).toBe(false);
         create(textRun("r1", [{ ...rule("A"), font: ruleFont() }]));
         const fontPane = fontKids().querySelector("font-pane");
         expect(fontPane.querySelector(".popup-editor__button .submit-icon")).not.toBeNull();
         expect(fontPane.querySelector(".fp-footer")).toBeNull();
         expect(comp.debugElement.query(By.directive(FontPane)).componentInstance.footer).toBe(false);
         expect(comp.nativeElement.querySelector("dropdown-view")).toBeNull();
         expect(cards().length).toBe(0);
      });

      describe("in the modern look", () => {
         let init: { mock: { contexts: unknown[] }, mockRestore(): void };

         function lastPane(): FontPane {
            return init.mock.contexts[init.mock.contexts.length - 1] as FontPane;
         }

         beforeEach(() => {
            document.body.classList.add("viz-shell");
            init = vi.spyOn(FontPane.prototype, "ngOnInit");
         });

         afterEach(() => {
            // teardown does not read the switch, so restore it first
            document.body.classList.remove("viz-shell");

            try {
               // an open card closes with its field
               comp?.destroy();
            }
            finally {
               document.body.querySelectorAll(".fixed-dropdown").forEach(e => e.remove());
               init.mockRestore();
            }
         });

         it("aRuleCustomFontIsAFieldThatOpensTheFontCardUnderIt", fakeAsync(() => {
            const target = twoRules();
            target.font = ruleFont();
            create(target);
            choose("rich-title-rule-font-mode", "custom");
            const font = pane.run.highlights[0].font;
            expect(font).toEqual(target.font);
            expect(font).not.toBe(target.font);
            // the choice reveals the field; only a click on it opens the card
            expect(comp.nativeElement.querySelector("font-pane")).toBeNull();
            expect(cards().length).toBe(0);
            const field = fontField();
            expect(triggerText(field)).toBe("Roboto-14-bold");
            expect(lastPane().fontModel).toBe(font);
            expect(lastPane().footer).toBe(true);
            const view: DropdownView =
               comp.debugElement.query(By.directive(DropdownView)).componentInstance;
            // the default stacking puts the card above the modal
            expect(view.zIndex).toBeUndefined();
            const card = open(field);
            expect(card.parentElement).toBe(document.body);
            expect(card.querySelector("font-pane .popup-editor__container--panel")).not.toBeNull();
            expect(card.querySelector("font-pane .fp-footer .btn-primary").textContent.trim())
               .toBe("_#(Apply)");
            expect(card.querySelector(".popup-editor__button")).toBeNull();
            press(card.querySelector("button[title='_#(Bold)']"));
            expect(font.fontWeight).toBe("normal");
            expect(target.font.fontWeight).toBe("bold");
            expect(changed).toBe(2);
            // a press inside keeps the card open
            expect(cards()).toEqual([card]);
            expect(triggerText(field)).toBe("Roboto-14");
            press(card.querySelector(".fp-footer .btn-primary"));
            expect(changed).toBe(3);
            expect(cards().length).toBe(0);
            choose("rich-title-rule-font-mode", "inherit");
            expect(pane.run.highlights[0].font).toBeNull();
            expect(comp.nativeElement.querySelector("dropdown-view")).toBeNull();
            flush();
         }));

         it("aRuleSwitchGivesAFreshFontCardReadingTheNewRule", fakeAsync(() => {
            const fontB = { ...ruleFont(), fontSize: "20" };
            create(textRun("r1", [
               { ...rule("A"), font: ruleFont() }, { ...rule("B"), font: fontB }
            ]));
            const first = lastPane();
            expect(first.fontModel).toBe(pane.run.highlights[0].font);
            open(fontField());
            press(rows()[1]);
            // the open card goes with its rule's field
            expect(cards().length).toBe(0);
            const second = lastPane();
            expect(second).not.toBe(first);
            expect(second.fontModel).toBe(fontB);
            expect(second._font.fontSize).toBe("20");
            expect(triggerText(fontField())).toBe("Roboto-20-bold");
            flush();
         }));

         it("ruleFindingsSitUnderTheFontFieldNotInTheCard", fakeAsync(() => {
            const view: RichTitleRunPreview = {
               ...preview(null),
               findings: [{ kind: "FONT", field: "RULE", rule: "A", family: "Roboto" }]
            };
            create(textRun("r1", [{ ...rule("A"), font: ruleFont() }]), [], view);
            pane.findings = view.findings;
            comp.detectChanges();
            const kids = fontKids();
            const note = kids.nextElementSibling;
            expect(note.classList.contains("rich-title-field-note")).toBe(true);
            expect(note.textContent.trim()).toBe(findingText(view.findings[0]));
            const card = open(fontField());
            expect(card.querySelector(".rich-title-field-note")).toBeNull();
            expect(kids.nextElementSibling).toBe(note);
            flush();
         }));

         it("theOpenRuleFontCardFollowsItsFieldWhenThePreviewAboveChangesHeight", fakeAsync(() => {
            const observers: { targets: Element[], callback: () => void }[] = [];
            vi.stubGlobal("ResizeObserver", class {
               targets: Element[] = [];

               constructor(public callback: () => void) {
                  observers.push(this);
               }

               observe(target: Element): void {
                  this.targets.push(target);
               }

               unobserve(): void {
               }

               disconnect(): void {
                  observers.splice(observers.indexOf(this), 1);
               }
            });

            try {
               create(textRun("r1", [{ ...rule("A"), font: ruleFont() }]));
               const field = fontField();
               const wrapper = field.parentElement;
               const rect = (left: number, top: number, width: number, height: number) => ({
                  x: left, y: top, left, top, right: left + width, bottom: top + height, width,
                  height, toJSON: () => ({})
               } as DOMRect);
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
               // a taller preview answer pushes the panes, and the field, down
               top = 318;
               observers.filter(o => o.targets.includes(comp.nativeElement))
                  .forEach(o => o.callback());
               expect(card.style.top).toBe("352px");
               expect(card.style.left).toBe("40px");
               expect(observers.filter(o => o.targets.includes(wrapper)).length).toBe(1);
               press(card.querySelector(".fp-footer .btn-primary"));
               expect(cards().length).toBe(0);
               // the closed card stops watching
               expect(observers.filter(o => o.targets.includes(wrapper))).toEqual([]);
               flush();
            }
            finally {
               vi.unstubAllGlobals();
            }
         }));
      });
   });
});
