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
import { Component, TemplateRef, ViewChild } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ConditionPipe } from "../../../widget/condition/condition.pipe";
import { AddHighlightDialog } from "../../../widget/highlight/add-highlight-dialog.component";
import { RichTitleRuleDraft } from "./rich-title-draft";
import { chipColor, RichTitleRuleChip, RichTitleRuleList } from "./rich-title-rule-list.component";
import { driverField, RichTitleRuleOwner } from "./rich-title-rule-ops";
import { TONES } from "./rich-title-test-tones";

const LESS_THAN = 3;
const GREATER_THAN = 4;
const CAP = "_#(js:A list can have at most 8 rules.)";
const C11 = "_#(js:Thresholds can read parameters and other objects. To compare with this chart's data, put it in the Driver.)";

function cond(operation: number, value: number): any {
   return {
      jsonType: "condition", field: driverField("double"), operation,
      values: [{ value, type: "VALUE" }], level: 0, equal: false, negated: false
   };
}

function rule(name: string, conditions: any[] = []): RichTitleRuleDraft {
   return { name, conditions, foreground: null, background: null, font: null };
}

@Component({
   template: `
      <rich-title-rule-list [owner]="owner" [capTitle]="cap" [match]="match" [chip]="chip"
        [marked]="marked" [driverType]="driverType" [conditionDialog]="conditions"
        [actionsAtEnd]="atEnd" (adding)="onAdding()" (changed)="changes = changes + 1">
        <ng-template let-rule><div class="rule-fields">{{rule.name}}</div></ng-template>
      </rich-title-rule-list>
      <ng-template #conditions><span class="condition-body"></span></ng-template>`,
   imports: [RichTitleRuleList]
})
class Host {
   @ViewChild(RichTitleRuleList) list: RichTitleRuleList;
   @ViewChild("conditions") conditions: TemplateRef<any>;
   owner: RichTitleRuleOwner = { highlights: [] };
   cap = CAP;
   match: string | null = null;
   atEnd = false;
   type = "double";
   changes = 0;
   addingSaw: number[] = [];
   marked: ((rule: RichTitleRuleDraft) => boolean) | null = null;
   chip = (r: RichTitleRuleDraft): RichTitleRuleChip =>
      ({ ink: r.foreground, fill: r.background, pill: !!r.background });
   driverType = () => this.type;
   onAdding: () => void = () => this.addingSaw.push((this.owner.highlights || []).length);
}

interface Answer {
   value?: any;
   cancel?: boolean;
   wait?: Promise<any>;
}

const settle = () => new Promise(resolve => setTimeout(resolve, 0));

function rgb(hex: string): string {
   const n = parseInt(hex.substring(1), 16);
   return `rgb(${n >> 16}, ${(n >> 8) & 255}, ${n & 255})`;
}

describe("RichTitleRuleList", () => {
   let comp: ComponentFixture<Host>;
   let host: Host;
   let answers: Answer[];
   let opened: { content: any, options: any, instance: any }[];

   function create(rules: RichTitleRuleDraft[] = [rule("A"), rule("B"), rule("C")],
                   setup: (h: Host) => void = () => {}): void
   {
      comp = TestBed.createComponent(Host);
      host = comp.componentInstance;
      host.owner = { highlights: rules };
      setup(host);
      comp.detectChanges();
   }

   function rows(): HTMLElement[] {
      return Array.from(comp.nativeElement.querySelectorAll(".rich-title-rule"));
   }

   function names(): string[] {
      return rows().map(r => r.querySelector(".rich-title-rule-chip").textContent.trim());
   }

   function button(text: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .find(b => b.textContent.trim() === text);
   }

   function click(text: string): void {
      button(text).click();
      comp.detectChanges();
   }

   beforeEach(() => {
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
         imports: [Host],
         providers: [{ provide: NgbModal, useValue: modal }]
      });
   });

   it("listsEachRuleWithItsShownNameAndConditionText", () => {
      const pipe = new ConditionPipe();
      const low = cond(LESS_THAN, 0);
      const high = cond(GREATER_THAN, 10);
      create([rule("Better", [low]), rule("Band", [low, { jsonType: "junction", type: 0, level: 0 }, high]),
              rule("Empty")]);
      expect(names()).toEqual(["_#(js:Better)", "Band", "Empty"]);
      expect(rows().map(r => r.querySelector(".rich-title-rule-condition").textContent.trim()))
         .toEqual([pipe.transform(low), `${pipe.transform(low)} [and] ${pipe.transform(high)}`,
                   "(_#(js:no condition))"]);
   });

   it("drawsTheChipThePaneSupplies", () => {
      const red = { ...rule("Red"), foreground: "#aa0000", background: "#ffeeee" };
      create([red, rule("Plain")]);
      const chips = rows().map(r => r.querySelector<HTMLElement>(".rich-title-rule-chip"));
      expect(chips[0].style.color).toBe(rgb("#aa0000"));
      expect(chips[0].style.backgroundColor).toBe(rgb("#ffeeee"));
      expect(chips[0].classList).toContain("rich-title-rule-pill");
      expect(chips[1].style.color).toBe("");
      expect(chips[1].style.backgroundColor).toBe("");
      expect(chips[1].classList).not.toContain("rich-title-rule-pill");
   });

   it("marksTheRulesThePaneMarks", () => {
      create();
      expect(comp.nativeElement.querySelector(".rich-title-run-mark")).toBeNull();
      host.marked = r => r.name === "B";
      comp.detectChanges();
      expect(rows()[0].querySelector(".rich-title-run-mark")).toBeNull();
      const mark = rows()[1].querySelector(".rich-title-run-mark");
      expect(mark.textContent).toBe("!");
      expect(mark.getAttribute("aria-hidden")).toBe("true");
      expect(rows()[1].querySelector(".visually-hidden").textContent).toBe(" _#(js:has warnings)");
   });

   it("marksTheMatchingRuleNow", () => {
      create(undefined, h => h.match = "B");
      expect(rows()[1].classList).toContain("rich-title-rule-now");
      expect(rows()[1].querySelector<HTMLElement>(".rich-title-rule-now-mark").title)
         .toBe("_#(js:This rule matches the current data.)");
      expect(comp.nativeElement.querySelectorAll(".rich-title-rule-now").length).toBe(1);
      host.match = null;
      comp.detectChanges();
      expect(comp.nativeElement.querySelectorAll(".rich-title-rule-now").length).toBe(0);
      expect(comp.nativeElement.textContent).not.toContain("_#(js:now)");
   });

   it("theSelectedRulesFieldsFollowTheButtons", () => {
      create();
      expect(rows()[0].classList).toContain("selected");
      expect(rows()[0].getAttribute("aria-pressed")).toBe("true");
      expect(rows()[1].getAttribute("aria-pressed")).toBe("false");
      const fields = () => comp.nativeElement.querySelector(".rich-title-rule-buttons").nextElementSibling;
      expect(fields().classList).toContain("rule-fields");
      expect(fields().textContent).toBe("A");
      rows()[2].click();
      comp.detectChanges();
      expect(rows()[2].classList).toContain("selected");
      expect(fields().textContent).toBe("C");
   });

   it("upDownAndDeleteEditTheSelectedRule", () => {
      create();
      const order = "_#(js:Rules are tried in order, and the first one that matches is used.)";
      expect(button("_#(js:Up)").title).toBe(order);
      expect(button("_#(js:Down)").title).toBe(order);
      expect(button("_#(js:Up)").disabled).toBe(true);
      rows()[1].click();
      comp.detectChanges();
      click("_#(js:Up)");
      expect(names()).toEqual(["B", "A", "C"]);
      expect(rows()[0].classList).toContain("selected");
      click("_#(js:Down)");
      expect(names()).toEqual(["A", "B", "C"]);
      expect(rows()[1].classList).toContain("selected");
      rows()[2].click();
      comp.detectChanges();
      expect(button("_#(js:Down)").disabled).toBe(true);
      click("_#(js:Delete)");
      expect(names()).toEqual(["A", "B"]);
      expect(rows()[1].classList).toContain("selected");
      click("_#(js:Delete)");
      click("_#(js:Delete)");
      expect(rows().length).toBe(0);
      expect(host.changes).toBe(5);
      expect(comp.nativeElement.querySelector(".rule-fields")).toBeNull();
      ["_#(js:Rename)", "_#(js:Up)", "_#(js:Down)", "_#(js:Delete)", "_#(js:Edit conditions)…"]
         .forEach(label => expect(button(label).disabled).toBe(true));
   });

   it("addAsksForANameThenEditsTheNewRulesConditions", async () => {
      create([rule("A")], h => h.onAdding = () => {
         h.addingSaw.push(h.owner.highlights.length);
         h.type = "string";
      });
      const conditions = [cond(GREATER_THAN, 5)];
      answers.push({ value: { name: "B", renameIndex: -1 } },
                   { value: { tableName: null, fields: [], conditionList: conditions } });
      click("+ _#(js:Add)");
      expect(opened[0].content).toBe(AddHighlightDialog);
      expect(opened[0].options).toEqual({ backdrop: "static" });
      expect(opened[0].instance.renameIndex).toBe(-1);
      expect(opened[0].instance.highlights).toEqual([{ name: "A" }]);
      await settle();
      comp.detectChanges();
      expect(host.addingSaw).toEqual([1]);
      expect(opened[1].content).toBeInstanceOf(TemplateRef);
      expect(opened[1].content.elementRef.nativeElement)
         .toBe(host.conditions.elementRef.nativeElement);
      expect(opened[1].options).toEqual(
         { size: "lg", backdrop: "static", windowClass: "condition-dialog" });
      expect(host.list.conditionModel.fields).toEqual([driverField("string")]);
      expect(host.owner.highlights.map(r => r.name)).toEqual(["A", "B"]);
      expect(host.owner.highlights[1].conditions).toEqual(conditions);
      expect(rows()[1].classList).toContain("selected");
      expect(host.changes).toBe(2);
   });

   it("aTakenNameAddsNothing", async () => {
      create([rule("A")]);
      answers.push({ value: { name: "A", renameIndex: -1 } });
      click("+ _#(js:Add)");
      await settle();
      expect(opened.length).toBe(1);
      expect(host.owner.highlights.map(r => r.name)).toEqual(["A"]);
      expect(host.changes).toBe(0);
   });

   it("cancellingTheNameAddsNothing", async () => {
      create([]);
      click("+ _#(js:Add)");
      await settle();
      expect(host.addingSaw).toEqual([]);
      expect(host.owner.highlights).toEqual([]);
      expect(host.changes).toBe(0);
   });

   it("addStopsAtTheCapWithThePanesTitle", () => {
      create(Array.from({ length: 7 }, (_, i) => rule("R" + i)));
      const add = button("+ _#(js:Add)");
      expect(add.disabled).toBe(false);
      expect(add.hasAttribute("title")).toBe(false);
      expect(add.parentElement.hasAttribute("title")).toBe(false);
      host.owner.highlights.push(rule("R7"));
      comp.detectChanges();
      expect(add.disabled).toBe(true);
      expect(add.getAttribute("title")).toBe(CAP);
      expect(add.parentElement.getAttribute("title")).toBe(CAP);
      host.list.add();
      expect(opened.length).toBe(0);
   });

   it("renameKeepsTheSelection", async () => {
      create();
      rows()[1].click();
      comp.detectChanges();
      answers.push({ value: { name: "Z", renameIndex: 1 } });
      click("_#(js:Rename)");
      expect(opened[0].content).toBe(AddHighlightDialog);
      expect(opened[0].instance.renameIndex).toBe(1);
      expect(opened[0].instance.highlights).toEqual([{ name: "A" }, { name: "B" }, { name: "C" }]);
      await settle();
      comp.detectChanges();
      expect(names()).toEqual(["A", "Z", "C"]);
      expect(rows()[1].classList).toContain("selected");
      expect(host.changes).toBe(1);
   });

   it("editConditionsSendsACopyTypedByThePane", async () => {
      const stored = [cond(LESS_THAN, 0)];
      create([rule("A", stored)], h => h.type = "string");
      const edit = button("_#(js:Edit conditions)…");
      expect(edit.title).toBe(C11);
      expect(edit.parentElement.title).toBe(C11);
      let release: (value: any) => void;
      answers.push({ wait: new Promise(resolve => release = resolve) });
      click("_#(js:Edit conditions)…");
      const model = host.list.conditionModel;
      expect(model.tableName).toBeNull();
      expect(model.fields).toEqual([driverField("string")]);
      expect(model.conditionList).toEqual(stored);
      expect(model.conditionList).not.toBe(stored);
      model.conditionList[0].values[0].value = 99;
      expect(host.owner.highlights[0].conditions[0].values[0].value).toBe(0);
      const committed = [cond(GREATER_THAN, 5)];
      release({ tableName: null, fields: [], conditionList: committed });
      await settle();
      expect(host.owner.highlights[0].conditions).toEqual(committed);
      expect(host.changes).toBe(1);

      host.type = "double";
      answers.push({ cancel: true });
      click("_#(js:Edit conditions)…");
      expect(host.list.conditionModel.fields).toEqual([driverField("double")]);
      await settle();
      expect(host.owner.highlights[0].conditions).toEqual(committed);
      expect(host.changes).toBe(1);
   });

   it("putsTheActionsAtTheEndOnlyWhenAsked", () => {
      create();
      const actions = () => comp.nativeElement.querySelector(".rich-title-highlight-actions");
      expect(comp.nativeElement.querySelector(".rich-title-highlight-header")).toBeNull();
      expect(actions().nextElementSibling.classList).toContain("rich-title-rules");
      host.atEnd = true;
      comp.detectChanges();
      expect(actions().parentElement.classList).toContain("rich-title-highlight-header");
      expect(actions().parentElement.nextElementSibling.classList).toContain("rich-title-rules");
   });

   it("rendersActionsRulesButtonsThenTheSelectedFields", () => {
      create();
      const list = comp.debugElement.query(By.directive(RichTitleRuleList)).nativeElement;
      expect(Array.from<Element>(list.children).map(e => e.className)).toEqual([
         "rich-title-highlight-actions", "rich-title-rules", "rich-title-rule-buttons", "rule-fields"
      ]);
   });
});

describe("chipColor", () => {
   it("resolvesAToneByItsRoleAndLook", () => {
      const bad = TONES.find(t => t.name === "bad");
      expect(chipColor("tone:bad", false, TONES, false)).toBe(bad.lightInk);
      expect(chipColor("tone:bad", true, TONES, false)).toBe(bad.lightFill);
      expect(chipColor("tone:bad", false, TONES, true)).toBe(bad.darkInk);
      expect(chipColor("tone:bad", true, TONES, true)).toBe(bad.darkFill);
   });

   it("keepsAnyOtherColourAsStoredAndAnUnknownToneIsNone", () => {
      expect(chipColor("#123456", true, TONES, true)).toBe("#123456");
      expect(chipColor(null, false, TONES, false)).toBeNull();
      expect(chipColor("", false, TONES, false)).toBeNull();
      expect(chipColor("tone:nosuch", false, TONES, false)).toBeNull();
      expect(chipColor("tone:bad", false, [], false)).toBeNull();
   });
});
