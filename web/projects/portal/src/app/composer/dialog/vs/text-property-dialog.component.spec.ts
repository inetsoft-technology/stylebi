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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { UIContextService } from "../../../common/services/ui-context.service";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { NgbNav, NgbNavContent, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { ApplyButtonComponent } from "../../../widget/slide-out/apply-button.component";
import { KpiCardModel } from "../../data/vs/kpi-card-model";
import { BOUND, newData, newPane } from "./kpi-card-test-model";
import { TextPropertyDialog } from "./text-property-dialog.component";

describe("TextPropertyDialog of a card", () => {
   let trap: any;
   let fixture: ComponentFixture<TextPropertyDialog>;
   let sent: any[];

   const tabs = () => Array.from(fixture.nativeElement.querySelectorAll("a.nav-link") as NodeListOf<HTMLElement>);
   const names = () => tabs().map(tab => tab.firstChild.textContent.trim());
   const active = () => tabs().find(tab => tab.classList.contains("active"))?.firstChild.textContent.trim();
   const ok = (): HTMLButtonElement => fixture.nativeElement.querySelector(".modal-footer .btn-primary");

   function go(name: string): void {
      tabs().find(tab => tab.firstChild.textContent.trim() === name).click();
      fixture.detectChanges();
   }

   function open(card: Partial<KpiCardModel> | null, extra: Partial<TextPropertyDialog> = {}): any {
      fixture?.destroy();
      fixture = TestBed.createComponent(TextPropertyDialog);
      const model: any = {
         textGeneralPaneModel: {}, dataOutputPaneModel: newData(BOUND),
         clickableScriptPaneModel: { scriptExpression: "", onClickExpression: "" },
         ...(card ? { cardPaneModel: newPane(card) } : {})
      };
      Object.assign(fixture.componentInstance, { model, runtimeId: "rt", assemblyName: "Text1" }, extra);
      sent = [];
      fixture.componentInstance.onCommit.subscribe(value => sent.push(value));
      fixture.componentInstance.onApply.subscribe(value => sent.push(value));
      fixture.detectChanges();
      return model;
   }

   beforeEach(() => {
      trap = { checkTrap: vi.fn((info: any, submit: () => void) => submit()) };
      TestBed.overrideComponent(TextPropertyDialog, { set: {
         imports: [NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet, ApplyButtonComponent],
         schemas: [NO_ERRORS_SCHEMA]
      } });
      TestBed.configureTestingModule({
         imports: [TextPropertyDialog],
         providers: [UIContextService, { provide: VSTrapService, useValue: trap },
            { provide: PropertyDialogService, useValue: {} }]
      });
   });

   afterEach(() => {
      fixture?.destroy();
      fixture = null;
   });

   it("should have the Card tab in the place of Data, and a title of its own", () => {
      open({});
      expect(names()).toEqual(["_#(General)", "_#(Card)", "_#(Script)"]);
      expect(active()).toBe("_#(Card)");
      expect(fixture.nativeElement.querySelector("modal-header").title ??
         fixture.nativeElement.querySelector("modal-header").getAttribute("title")).toBe("_#(js:composer.vs.kpiCard.title)");
      expect(fixture.nativeElement.querySelector("kpi-card-pane")).not.toBeNull();

      open(null);
      expect(names()).toEqual(["_#(General)", "_#(Data)", "_#(Script)"]);
      expect(active()).toBe("_#(General)");
   });

   it("should remember the last tab of a card apart from that of a normal text", () => {
      open({});
      go("_#(Card)");
      open(null);
      expect(active()).toBe("_#(General)");
      go("_#(Data)");
      open({});
      expect(active()).toBe("_#(Card)");
      go("_#(Script)");
      open({});
      expect(active()).toBe("_#(Script)");
      open(null);
      expect(active()).toBe("_#(Data)");
   });

   it("should open the Card tab when asked, and the Script tab for a script", () => {
      open({});
      go("_#(General)");
      open({}, { openToCard: true });
      expect(active()).toBe("_#(Card)");
      open({}, { openToScript: true });
      expect(active()).toBe("_#(Script)");
   });

   it("should show General alone in a print layout, and save the settings back", () => {
      const model = open({ comparison: "LAST_N", count: 0 }, { layoutObject: true });
      expect(active()).toBe("_#(General)");
      expect(tabs()[1].classList.contains("disabled")).toBe(true);
      expect(ok().disabled).toBe(false);
      ok().click();
      expect(sent).toEqual([model]);
   });

   it("should not save a wrong field, from any tab, and mark the tab", () => {
      const model = open({ comparison: "LAST_N", count: 0 });
      expect(ok().disabled).toBe(true);
      expect(fixture.componentInstance.formValid()).toBe(false);
      go("_#(General)");
      expect(ok().disabled).toBe(true);
      expect(tabs()[1].textContent).toContain("_#(composer.vs.kpiCard.invalid.tab)");

      model.cardPaneModel.card.count = 5;
      fixture.detectChanges();
      expect(ok().disabled).toBe(false);
      expect(tabs()[1].textContent.trim()).toBe("_#(Card)");
   });

   it("should wait while the settings are worked out", () => {
      open({});
      fixture.componentInstance.cardBusy = true;
      expect(fixture.componentInstance.formValid()).toBe(false);
   });

   it("should send the whole model once, with the pane as it is, and nothing on Cancel", () => {
      const model = open({});
      ok().click();
      expect(sent).toEqual([model]);
      expect(trap.checkTrap.mock.calls[0][0].body ?? model).toBe(model);

      open({});
      const cancel = vi.fn();
      fixture.componentInstance.onCancel.subscribe(cancel);
      (fixture.nativeElement.querySelector(".modal-footer .btn-default[data-dismiss]") as HTMLElement).click();
      expect(cancel).toHaveBeenCalledTimes(1);
      expect(sent).toEqual([]);
   });
});
