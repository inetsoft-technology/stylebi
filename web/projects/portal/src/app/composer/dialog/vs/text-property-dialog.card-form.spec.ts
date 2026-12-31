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
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of } from "rxjs";
import { ComponentTool } from "../../../common/util/component-tool";
import { RichTitleDraft } from "../../../vsobjects/dialog/rich-title/rich-title-draft";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import { KpiCardModel, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { KpiCardPane } from "./kpi-card-pane.component";
import { BOUND, COLUMNS, newData, newGeneral, newPane, newPreview } from "./kpi-card-test-model";
import { TextPropertyDialog } from "./text-property-dialog.component";

const EDITED: RichTitleDraft = { columns: [], rows: [], cells: [], runIdMark: 9 };
const ROW = { table: "KPI Summary", column: "MRR Now", aggregate: "none", columnType: "double" };

/** The dialog and the real form together, as far as one waits for the other. */
describe("TextPropertyDialog with the form of a card", () => {
   let fixture: ComponentFixture<TextPropertyDialog>;
   let http: HttpTestingController;
   let pane: KpiCardPaneModel;
   let data: DataOutputPaneModel;
   let title: any;
   let sent: any[];
   let cancelled: number;
   let ask: any;

   const root = (): HTMLElement => fixture.nativeElement;
   const form = (): KpiCardPane => fixture.debugElement.query(By.directive(KpiCardPane)).componentInstance;
   const at = <E extends HTMLElement = HTMLInputElement>(name: string): E => root().querySelector("#" + form().uid + name);
   const tile = (layout: string): HTMLButtonElement => root().querySelector(`[data-layout="${layout}"]`);
   const on = () => root().querySelector(".kpi-card-layouts [aria-pressed=true]").getAttribute("data-layout");
   const footer = (name: string): HTMLButtonElement => root().querySelector("." + name);
   const usable = () => ["ok", "apply"].map(name => !footer(name).disabled);
   const titles = (): TestRequest[] => http.match(request => request.url.endsWith("/kpi-card/title"));
   const previews = (): TestRequest[] =>
      http.match(request => request.url.includes("/kpi-card/preview/")).filter(request => !request.cancelled);
   const columns = (): TestRequest[] => http.match(request => request.url.includes("columns"));
   const tick = () => new Promise(resolve => setTimeout(resolve, 2));
   const status = () => root().querySelector(".kpi-card-pane__status").textContent.trim();

   function draw(): void {
      fixture.changeDetectorRef.markForCheck();
      fixture.detectChanges();
   }

   function answer(): void {
      columns().forEach(request => request.flush(COLUMNS[request.request.params.get("table")] ?? []));
      draw();
   }

   async function settle(): Promise<void> {
      draw();
      await tick();
      answer();
      await tick();
      draw();
   }

   async function open(card: Partial<KpiCardModel> = {}, binding: Partial<DataOutputPaneModel> = BOUND,
                       extra: Partial<KpiCardPaneModel> = {}): Promise<void>
   {
      pane = newPane(card, extra);
      data = newData(binding);
      fixture = TestBed.createComponent(TextPropertyDialog);
      Object.assign(fixture.componentInstance, {
         runtimeId: "rt", assemblyName: "Text1", variableValues: ["$(p)"], model: {
            textGeneralPaneModel: newGeneral(), dataOutputPaneModel: data, cardPaneModel: pane,
            clickableScriptPaneModel: { scriptExpression: "", onClickExpression: "" }
         }
      });
      sent = [];
      cancelled = 0;
      fixture.componentInstance.onCommit.subscribe(model => sent.push(JSON.parse(JSON.stringify(
         { card: model.cardPaneModel.card, table: model.dataOutputPaneModel.table, column: model.dataOutputPaneModel.column }))));
      fixture.componentInstance.onCancel.subscribe(() => cancelled++);
      document.body.appendChild(root());
      await settle();
   }

   /** Opens Advanced and presses its OK; the answer to that is still to come. */
   async function takeOver(): Promise<TestRequest> {
      at("advanced").click();
      titles()[0].flush(newPane());
      title.onCommit.emit({ draft: EDITED, toPlain: false });
      await tick();
      draw();
      return titles()[0];
   }

   /** Shows another tab and back, which builds the form anew. */
   function tab(card: boolean): void {
      fixture.componentInstance.scriptTab = card ? "" : "other";
      draw();
   }

   beforeEach(() => {
      title = undefined;
      ask = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("cancel");
      const dialogs = { open: vi.fn(() => {
         let close: (value: any) => void;
         title = { onCommit: new EventEmitter<any>(), onCancel: new EventEmitter<any>() };
         const result = new Promise(resolve => close = resolve);
         return { componentInstance: title, result, close: (value: any) => close(value), dismiss: vi.fn() };
      }) };
      TestBed.overrideComponent(TextPropertyDialog, { set: { imports: [KpiCardPane], schemas: [NO_ERRORS_SCHEMA],
         template: `@if (scriptTab !== 'other') {
               <kpi-card-pane [pane]="model.cardPaneModel" [data]="model.dataOutputPaneModel" [memory]="cardMemory"
                  [general]="model.textGeneralPaneModel" [busy]="cardBusy" [advancedFailed]="advancedFailed"
                  [runtimeId]="runtimeId" [assemblyName]="assemblyName" [variableValues]="variableValues"
                  (openAdvanced)="openAdvanced()"></kpi-card-pane>
            }
            <button class="ok" (click)="ok()" [disabled]="!formValid()"></button>
            <button class="apply" (click)="apply(false)" [disabled]="!formValid()"></button>
            <button class="cancel" (click)="close()"></button>` } });
      TestBed.configureTestingModule({
         imports: [TextPropertyDialog, KpiCardPane],
         providers: [
            provideHttpClient(), provideHttpClientTesting(),
            { provide: NgbModal, useValue: { hasOpenModals: () => false } },
            { provide: VSTrapService, useValue: { checkTrap: (info: any, submit: () => void) => submit() } },
            { provide: PropertyDialogService, useValue: {} }, { provide: DialogService, useValue: dialogs },
            { provide: ModelService, useValue: { getModel: () => of(null) } }
         ]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      fixture?.destroy();
      fixture = null;
   });

   describe("while the answer to Advanced is awaited", () => {
      it("should leave the layout alone, and ask once the edits are there", async () => {
         await open();
         const request = await takeOver();
         expect(tile("CENTRED").getAttribute("aria-disabled")).toBe("true");
         tile("CENTRED").focus();
         tile("CENTRED").click();
         await settle();
         expect([on(), ask.mock.calls.length]).toEqual(["TREND_BESIDE", 0]);
         // a keyboard user doesn't lose the place
         expect(document.activeElement).toBe(tile("CENTRED"));

         request.flush({ ...newPane(), title: EDITED, edited: true });
         await settle();
         expect(tile("CENTRED").getAttribute("aria-disabled")).toBeNull();
         tile("CENTRED").click();
         await settle();
         expect([on(), ask.mock.calls.length]).toEqual(["TREND_BESIDE", 1]);
         expect([pane.edited, pane.title]).toEqual([true, EDITED]);
      });

      it("should do so until a request has failed, too", async () => {
         await open();
         const request = await takeOver();
         tile("CENTRED").click();
         request.flush(null, { status: 500, statusText: "x" });
         await settle();
         expect([on(), pane.edited, usable()]).toEqual(["TREND_BESIDE", true, [true, true]]);
         tile("CENTRED").click();
         await settle();
         expect(ask).toHaveBeenCalledTimes(1);
      });

      it("should leave the boxes of deleted pieces alone, and take what is typed elsewhere", async () => {
         const card: Partial<KpiCardModel> = { trend: "LINE", dateField: "Signup Date" };
         await open(card, BOUND, { missing: ["trend"] });
         const request = await takeOver();
         at("piece-trend").click();
         draw();
         expect([at("piece-trend").checked, pane.restored]).toEqual([false, []]);
         at("label").value = "Typed";
         at("label").dispatchEvent(new Event("input"));
         request.flush({ ...newPane(card), missing: ["trend"], edited: true });
         await settle();
         expect([pane.card.label, at("piece-trend").checked]).toEqual(["Typed", false]);
         at("piece-trend").click();
         await settle();
         expect([pane.restored, at("piece-trend").checked]).toEqual([["trend"], true]);
      });

      it("should keep a piece that was switched off and on meanwhile", async () => {
         const card: Partial<KpiCardModel> = { trend: "LINE", dateField: "Signup Date" };

         for(const fail of [false, true]) {
            await open(card, BOUND, { missing: ["trend"] });
            const request = await takeOver();
            form().set("trend", "NONE");
            form().set("trend", "AREA");

            if(fail) {
               request.flush(null, { status: 500, statusText: "x" });
            }
            else {
               request.flush({ ...newPane(card), missing: ["trend"], edited: true });
            }

            await settle();
            expect([pane.card.trend, pane.restored, at("piece-trend").checked], String(fail)).toEqual(["AREA", ["trend"], true]);
            fixture.destroy();
         }
      });

      it("should leave a target alone that is being typed", async () => {
         await open({ mode: "ROW", target: "50000" }, ROW);
         const field = (): HTMLInputElement => root().querySelector("input[aria-labelledby$=target-label]");
         const type = (text: string) => {
            field().value = text;
            field().dispatchEvent(new Event("input", { bubbles: true }));
         };
         const request = await takeOver();
         type("5000");
         await settle();
         request.flush({ ...newPane({ mode: "ROW", target: "50000", label: "New" }), edited: true });
         await settle();
         expect([field().value, pane.card.target, pane.card.label]).toEqual(["5000", "5000", "New"]);
         type("50001");
         await settle();
         expect([pane.card.target, usable()]).toEqual(["50001", [true, true]]);
         field().dispatchEvent(new Event("change", { bubbles: true }));
         await settle();
         expect(field().value).toBe("50,001");

         // one that is another now is shown
         pane.card = { ...pane.card, target: "7000" };
         await settle();
         expect(field().value).toBe("7,000");
      });

      it("should not open Advanced a second time, and say what is awaited", async () => {
         await open();
         expect(status()).toBe("");
         const request = await takeOver();
         expect(status()).toBe("_#(composer.vs.kpiCard.hint.working)");
         expect(root().querySelector(".kpi-card-pane__status").getAttribute("role")).toBe("status");
         expect([at("advanced").getAttribute("aria-disabled"), at<HTMLButtonElement>("advanced").disabled]).toEqual(["true", false]);
         at("advanced").click();
         expect(titles()).toEqual([]);
         request.flush(newPane());
         await settle();
         expect([status(), at("advanced").getAttribute("aria-disabled")]).toEqual(["", null]);
      });

      it("should not wait for ever, neither for the edits nor for Advanced to open", async () => {
         await open();
         vi.useFakeTimers();
         at("advanced").click();
         titles()[0].flush(newPane());
         title.onCommit.emit({ draft: EDITED, toPlain: false });
         await vi.advanceTimersByTimeAsync(0);
         const [request] = titles();
         draw();
         expect(usable()).toEqual([false, false]);
         await vi.advanceTimersByTimeAsync(30000);
         draw();
         expect(request.cancelled).toBe(true);
         expect([usable(), pane.title, pane.edited]).toEqual([[true, true], EDITED, true]);

         at("advanced").click();
         draw();
         expect(usable()).toEqual([false, false]);
         await vi.advanceTimersByTimeAsync(30000);
         draw();
         expect([usable(), fixture.componentInstance.advancedFailed]).toEqual([[true, true], true]);
      });

      it("should close all the same", async () => {
         await open();
         const request = await takeOver();
         footer("cancel").click();
         expect(cancelled).toBe(1);
         fixture.destroy();
         expect(request.cancelled).toBe(true);
      });
   });

   describe("a hidden field that had a wrong value", () => {
      it("should show the target that is saved", async () => {
         await open({ mode: "ROW", target: "50000" }, ROW);
         const field = (): HTMLInputElement => root().querySelector("input[aria-labelledby$=target-label]");
         field().value = "60k";
         field().dispatchEvent(new Event("input", { bubbles: true }));
         field().dispatchEvent(new Event("change", { bubbles: true }));
         await settle();
         expect(usable()).toEqual([false, false]);
         form().set("targetColumn", "MRR Goal");
         await settle();
         form().set("targetColumn", null);
         await settle();
         expect([field().value, pane.card.target, usable()]).toEqual(["50,000", "50000", [true, true]]);
      });

      it("should show the date that is saved", async () => {
         await open({ dateField: "Signup Date", comparison: "LAST_YEAR", thisPeriod: "DATE", date: "2026-06-15" });
         const field = (): HTMLInputElement => root().querySelector("dynamic-value-editor input");
         field().value = "";
         field().dispatchEvent(new Event("input"));
         await settle();
         expect(usable()).toEqual([false, false]);
         form().set("thisPeriod", "TODAY");
         await settle();
         form().set("thisPeriod", "DATE");
         await settle();
         expect([field().value, pane.card.date, usable()]).toEqual(["2026-06-15", "2026-06-15", [true, true]]);
      });
   });

   describe("while the columns of another table are read", () => {
      const card: Partial<KpiCardModel> = { dateField: "Signup Date", comparison: "LAST_YEAR" };
      const enter = () => fixture.componentInstance.formValid();

      it("should not save the card without its value", async () => {
         await open(card);
         form().setTable("Copy");
         draw();
         expect([usable(), enter(), status()]).toEqual([[false, false], false, "_#(composer.vs.kpiCard.hint.readingColumns)"]);
         footer("ok").click();
         expect(sent).toEqual([]);
         answer();
         expect([usable(), enter(), status()]).toEqual([[true, true], true, ""]);
         footer("ok").click();
         expect(sent).toMatchObject([{ table: "Copy", column: "Amount", card: { dateField: "Signup Date" } }]);
      });

      it("should wait for the trend's table, too", async () => {
         await open({ mode: "ROW", trend: "LINE" }, ROW);
         form().setTrendTable("MRR by Month");
         draw();
         expect(usable()).toEqual([false, false]);
         answer();
         expect(usable()).toEqual([true, true]);
         expect(pane.card).toMatchObject({ trendDateField: "Month", trendMeasure: "MRR" });
      });

      it("should end the wait when the columns can't be read, or don't come at all", async () => {
         for(const mode of ["CALCULATE", "ROW"] as const) {
            await open({ ...card, mode, trend: "LINE" }, mode === "ROW" ? ROW : BOUND);
            const choose = (table: string) => mode === "ROW" ? form().setTrendTable(table) : form().setTable(table);
            choose("Copy");
            columns()[0].flush(null, { status: 500, statusText: "x" });
            draw();
            expect(usable(), mode).toEqual([true, true]);

            vi.useFakeTimers();
            choose("Others");
            draw();
            expect(usable(), mode).toEqual([false, false]);
            const [request] = columns();
            await vi.advanceTimersByTimeAsync(30000);
            draw();
            expect([usable(), form().columns.failed || form().trendColumns.failed], mode).toEqual([[true, true], true]);
            // late, but still in time for an empty form
            request.flush(COLUMNS["Copy"]);
            draw();
            expect(mode === "ROW" ? [pane.card.trendDateField, pane.card.trendMeasure] : [pane.card.dateField, data.column])
               .toEqual(["Signup Date", "Amount"]);
            vi.useRealTimers();
            fixture.destroy();
         }
      });

      it("should close all the same", async () => {
         await open(card);
         form().setTable("Copy");
         draw();
         footer("cancel").click();
         expect(cancelled).toBe(1);
      });

      it("should wait on another tab as well, and fill the form there", async () => {
         await open(card);
         form().setTable("Copy");
         tab(false);
         expect(usable()).toEqual([false, false]);
         answer();
         expect([usable(), data.column, pane.card.dateField]).toEqual([[true, true], "Amount", "Signup Date"]);
      });

      it("should go on with it when the form is shown again", async () => {
         await open(card, { ...BOUND, aggregate: "Max" });
         form().setTable("Copy");
         tab(false);
         const [first] = columns();
         tab(true);
         expect(usable()).toEqual([false, false]);
         // a third table keeps what the first one had
         form().setTable("Subscriptions");
         answer();
         expect([data.column, data.aggregate, pane.card.dateField]).toEqual(["Amount", "Max", "Signup Date"]);
         first.flush(COLUMNS["Copy"]);
         expect([data.table, data.column, usable()]).toEqual(["Subscriptions", "Amount", [true, true]]);
      });

      it("should keep the fields over a change of the source", async () => {
         await open(card);
         form().setTable("Copy");
         form().setMode("ROW");
         draw();
         expect(usable()).toEqual([false, false]);
         await settle();
         // the row takes over what the calculation was about to have
         expect([data.table, data.column, data.aggregate]).toEqual(["Copy", "Amount", "none"]);
         footer("ok").click();
         expect(sent[0].card.dateField).toBe("Signup Date");
         form().setMode("CALCULATE");
         await settle();
         expect(data).toMatchObject({ table: "Copy", column: "Amount", aggregate: "Sum" });
         expect([pane.card.dateField, usable()]).toEqual(["Signup Date", [true, true]]);
      });

      it("should keep the mapped columns over a change of the source", async () => {
         await open({ mode: "ROW", previousColumn: "MRR Before", dateField: "Signup Date" }, ROW);
         form().setTable("MRR by Month");
         form().setMode("CALCULATE");
         await settle();
         expect(pane.card.previousColumn).toBe("MRR Before");
         form().setMode("ROW");
         form().setTable("KPI Summary");
         await settle();
         expect([data.column, pane.card.previousColumn]).toEqual(["MRR Now", "MRR Before"]);
      });

      it("should ask for no preview, and drop the one of the old table", async () => {
         await open(card);
         previews()[0].flush(newPreview());
         vi.useFakeTimers();
         form().set("label", "Edited twice");
         draw();
         await vi.advanceTimersByTimeAsync(400);
         const [old] = previews();
         form().setTable("Copy");
         draw();
         expect(old.cancelled).toBe(true);
         await vi.advanceTimersByTimeAsync(2000);
         expect(previews()).toEqual([]);
         expect(root().querySelector(".kpi-card-preview").getAttribute("aria-busy")).toBe("true");
         answer();
         await vi.advanceTimersByTimeAsync(400);
         const [request] = previews();
         expect(request.request.body.data).toMatchObject({ table: "Copy", column: "Amount" });
         request.flush(newPreview());
         draw();
         expect(root().querySelector(".kpi-card-preview").getAttribute("aria-busy")).toBe("false");
      });

      it("should not open Advanced on the way", async () => {
         await open(card);
         form().setTable("Copy");
         draw();
         at("advanced").click();
         expect([titles(), at("advanced").getAttribute("aria-disabled")]).toEqual([[], "true"]);
         answer();

         // the table is chosen while the title is worked out
         at("advanced").click();
         form().setTable("Others");
         titles()[0].flush(newPane());
         draw();
         expect([titles(), title, fixture.componentInstance.advancedFailed]).toEqual([[], undefined, true]);
         answer();
         expect(usable()).toEqual([true, true]);
      });
   });
});
