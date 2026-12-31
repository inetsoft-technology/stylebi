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
import { EventEmitter, NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting, TestRequest } from "@angular/common/http/testing";
import { of } from "rxjs";
import { KPI_CARD } from "../../../vsobjects/dialog/rich-title/rich-title-capabilities";
import { RichTitleDraft } from "../../../vsobjects/dialog/rich-title/rich-title-draft";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { KpiCardModel, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { BOUND, newCard, newData, newGeneral, newPane } from "./kpi-card-test-model";
import { hasOwnText, missingAt } from "./kpi-card-checks";
import { TextPropertyDialog } from "./text-property-dialog.component";

const URL = "../api/composer/vs/kpi-card/title";

function draft(mark: number, ...ids: string[]): RichTitleDraft {
   return {
      columns: [], rows: [], runIdMark: mark,
      cells: [{ row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs: ids.map(id => ({ id }) as any) }]
   };
}

describe("Advanced of a card", () => {
   let fixture: ComponentFixture<TextPropertyDialog>;
   let http: HttpTestingController;
   let dialog: TextPropertyDialog;
   let pane: KpiCardPaneModel;
   let title: any;
   let opened: number;
   let close: (value: any) => void;

   const titles = (): TestRequest[] => http.match(request => request.url === URL);
   const ok = (): HTMLButtonElement => fixture.nativeElement.querySelector(".modal-footer .btn-primary");
   const later = () => new Promise(resolve => setTimeout(resolve, 2));

   function render(card: Partial<KpiCardModel> = {}, extra: Partial<KpiCardPaneModel> = {}): void {
      pane = newPane(card, { title: draft(1, "label", "value"), ...extra });
      fixture = TestBed.createComponent(TextPropertyDialog);
      dialog = fixture.componentInstance;
      Object.assign(dialog, {
         runtimeId: "rt", assemblyName: "Text1", variableValues: ["$(p)"], model: {
            textGeneralPaneModel: newGeneral(), dataOutputPaneModel: newData(BOUND), cardPaneModel: pane,
            clickableScriptPaneModel: { scriptExpression: "", onClickExpression: "" }
         }
      });
      fixture.detectChanges();
   }

   /** Opens it on a title worked out by the server. */
   function open(answered: RichTitleDraft = draft(2, "label", "value")): any {
      dialog.openAdvanced();
      const [request] = titles();
      request.flush({ ...newPane(), title: answered });
      return request.request.body;
   }

   async function commit(edited: RichTitleDraft): Promise<TestRequest> {
      title.onCommit.emit({ draft: edited, toPlain: false, plainValue: null, flatText: "x" });
      await later();
      const [request] = titles();
      return request;
   }

   beforeEach(() => {
      opened = 0;
      const dialogs = {
         open: vi.fn(() => {
            opened++;
            title = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<any>() };
            const result = new Promise((resolve, reject) => close = resolve);
            return { componentInstance: title, result, close: (value: any) => close(value), dismiss: vi.fn() };
         })
      };
      TestBed.overrideComponent(TextPropertyDialog, { set: { imports: [], schemas: [NO_ERRORS_SCHEMA],
         template: `<div class="modal-footer"><button class="btn-primary" (click)="ok()" [disabled]="!formValid()"></button></div>` } });
      TestBed.configureTestingModule({
         imports: [TextPropertyDialog],
         providers: [
            provideHttpClient(), provideHttpClientTesting(),
            { provide: VSTrapService, useValue: { checkTrap: (info: any, submit: () => void) => submit() } },
            { provide: PropertyDialogService, useValue: {} }, { provide: DialogService, useValue: dialogs },
            { provide: ModelService, useValue: { getModel: () => of(null) } }
         ]
      });
      http = TestBed.inject(HttpTestingController);
   });

   it("should open on the title of the unsaved settings, with a card's choices", () => {
      render({ accent: "#112233" }, { restored: ["trend"], scriptRunNames: ["mine"], scriptSetsTitle: true });
      pane.card.unit = "/mo";
      const body = open();
      expect(body).toEqual({ pane: { card: pane.card, baseCard: pane.baseCard, title: draft(1, "label", "value"), restored: ["trend"] } });
      expect(title.draft).toEqual(draft(2, "label", "value"));
      expect(title).toMatchObject({ rich: true, caps: KPI_CARD, scriptSetsTitle: true, scriptRunNames: ["mine"],
         runtimeId: "rt", objectId: "Text1", variableValues: ["$(p)"], accent: "#112233" });
      // its own preview draws with the unsaved settings and data, too
      expect(title.overrides).toMatchObject({ pane: { card: { unit: "/mo" }, restored: ["trend"] }, data: BOUND,
         width: 220, height: 100, followContent: true, padding: { top: 12 } });
      // opening alone changes nothing
      expect([pane.title, pane.restored]).toEqual([draft(1, "label", "value"), ["trend"]]);
   });

   it("should use the palette's colour where the card has none", () => {
      render();
      open();
      expect(title.accent).toBe("#0490FF");
   });

   it("should make the answer to OK the form's new base, with its marks", async () => {
      render({ comparison: "LAST_YEAR", dateField: "Signup Date" }, { restored: ["trend"], ownRules: ["change"] });
      open();
      const request = await commit(draft(3, "label", "own"));
      expect(request.request.body).toEqual({
         pane: { card: pane.card, baseCard: pane.baseCard, title: draft(1, "label", "value"), restored: ["trend"] },
         advanced: draft(3, "label", "own")
      });
      const card = newCard({ ...pane.card, label: "Net MRR" });
      request.flush({ ...newPane(), card, baseCard: { ...card }, title: draft(3, "label", "own"), edited: true,
         missing: ["direction"], ownText: ["change"], restored: ["x"] });
      expect(pane).toMatchObject({ card, baseCard: card, title: draft(3, "label", "own"), edited: true,
         missing: ["direction"], ownText: ["change"], ownRules: [], restored: [], marked: true });
      expect(hasOwnText(pane, "change")).toBe(true);
      expect(missingAt(pane, "change")).toEqual(["direction"]);
   });

   it("should change nothing on Cancel", async () => {
      render();
      const before = JSON.stringify(pane);
      open();
      title.onCancel.emit("cancel");
      await later();
      expect(titles()).toEqual([]);
      expect(JSON.stringify(pane)).toBe(before);
      fixture.changeDetectorRef.markForCheck();
      fixture.detectChanges();
      expect(ok().disabled).toBe(false);
   });

   it("should keep OK off until the settings are worked out", async () => {
      render();
      const off = () => {
         fixture.changeDetectorRef.markForCheck();
         fixture.detectChanges();
         return ok().disabled;
      };
      expect(off()).toBe(false);
      dialog.openAdvanced();
      expect(off()).toBe(true);
      titles()[0].flush({ ...newPane(), title: draft(2) });
      expect(off()).toBe(false);
      const request = await commit(draft(3));
      expect(off()).toBe(true);
      request.flush(newPane());
      expect(off()).toBe(false);
   });

   it("should keep what was typed while the answer was awaited", async () => {
      render({ label: "Old", unit: "a" });
      open();
      const request = await commit(draft(3));
      pane.card.unit = "typed";
      const card = newCard({ label: "New", unit: "a" });
      request.flush({ ...newPane(), card, baseCard: { ...card }, title: draft(3) });
      expect(pane.card).toMatchObject({ label: "New", unit: "typed" });
      expect(pane.baseCard.unit).toBe("a");
   });

   it("should keep the edits when the request fails or answers nothing, and know what was deleted", async () => {
      for(const fail of [(r: TestRequest) => r.flush(null, { status: 500, statusText: "x" }), (r: TestRequest) => r.flush(null)]) {
         render({ comparison: "LAST_YEAR", target: "5" }, { edited: false, ownText: ["label"], restored: ["trend"] });
         open();
         fail(await commit(draft(3, "value", "change", "direction", "compareLabel", "target")));
         expect(pane).toMatchObject({ title: draft(3, "value", "change", "direction", "compareLabel", "target"), edited: true,
            missing: ["label", "targetLabel"], restored: [], ownText: [], ownRules: [] });
         expect(pane.baseCard).toEqual(pane.card);
         expect(pane.baseCard).not.toBe(pane.card);
         expect(dialog.formValid()).toBe(true);
      }
   });

   it("should tell when it can't be opened, and try again on the next click", () => {
      render();
      dialog.openAdvanced();
      titles()[0].flush(null, { status: 500, statusText: "x" });
      expect([dialog.advancedFailed, dialog.cardBusy, opened]).toEqual([true, false, 0]);
      open();
      expect([dialog.advancedFailed, opened]).toEqual([false, 1]);
   });

   it("should ask again when a field changed before it opened", () => {
      render();
      dialog.openAdvanced();
      pane.card.trend = "LINE";
      titles()[0].flush({ ...newPane(), title: draft(2) });
      expect(opened).toBe(0);
      const [second] = titles();
      expect(second.request.body.pane.card.trend).toBe("LINE");
      second.flush({ ...newPane(), title: draft(4) });
      expect([opened, title.draft.runIdMark]).toEqual([1, 4]);
   });

   it("should open one window only, and none for a wrong field or a card that isn't drawn", () => {
      render();
      dialog.openAdvanced();
      dialog.openAdvanced();
      expect(titles().length).toBe(1);
      fixture.destroy();

      render({ comparison: "LAST_N", count: 0 });
      dialog.openAdvanced();
      render({}, { marked: false });
      dialog.openAdvanced();
      expect(titles()).toEqual([]);
   });

   it("should not open after the dialog was closed", () => {
      render();
      dialog.openAdvanced();
      const [request] = titles();
      fixture.destroy();
      expect(request.cancelled).toBe(true);
   });
});
