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
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting, TestRequest } from "@angular/common/http/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { of } from "rxjs";
import { RichTitleDialog } from "../../../vsobjects/dialog/rich-title/rich-title-dialog.component";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { KpiCardPane } from "./kpi-card-pane.component";
import { TextPropertyDialog } from "./text-property-dialog.component";

// KpiCardDialogTest writes the server's answers and reads the browser's requests
const FOLDER = join(__dirname, "../../../../../../../../core/src/test/resources/inetsoft/web/composer/vs/kpicard");
const SERVER = JSON.parse(readFileSync(join(FOLDER, "server.json"), "utf-8"));

describe("The form of a card and the real server's answers", () => {
   let fixture: ComponentFixture<TextPropertyDialog>;
   let advanced: ComponentFixture<RichTitleDialog>;
   let http: HttpTestingController;
   let saved: any;

   const copy = <T>(value: T): T => JSON.parse(JSON.stringify(value));
   const root = (): HTMLElement => fixture.nativeElement;
   const form = (): KpiCardPane => fixture.debugElement.query(By.directive(KpiCardPane)).componentInstance;
   const at = <E extends HTMLElement = HTMLInputElement>(name: string): E => root().querySelector("#" + form().uid + name);
   const pane = (): KpiCardPaneModel => fixture.componentInstance.model.cardPaneModel;
   const wait = (time: number) => new Promise(resolve => setTimeout(resolve, time));
   const picture = (): HTMLElement => root().querySelector(".kpi-card-preview__card");
   const has = (name: string) => !!root().querySelector(name);

   function draw(): void {
      [fixture, advanced].filter(Boolean).forEach(shown => {
         shown.changeDetectorRef.markForCheck();
         shown.detectChanges();
      });
   }

   /** Answers the next request to an address, and gives back what it sent. */
   async function answer(url: string, model: any): Promise<any> {
      let request: TestRequest;

      // an edit is sent after a delay
      for(let i = 0; i < 100 && !request; i++) {
         await wait(10);
         draw();
         request = http.match(sent => sent.url.includes(url)).find(sent => !sent.cancelled);
      }

      request.flush(copy(model));
      await wait(5);
      draw();
      return copy(request.request.body);
   }

   async function open(): Promise<void> {
      fixture = TestBed.createComponent(TextPropertyDialog);
      Object.assign(fixture.componentInstance, {
         runtimeId: "rt", assemblyName: "Card1", variableValues: [], model: copy(SERVER.model)
      });
      fixture.componentInstance.onCommit.subscribe(model => saved = copy(model));
      document.body.appendChild(root());
      draw();
      http.match(sent => sent.url.includes("table/columns")).forEach(sent => sent.flush(copy(SERVER.columns)));
      await wait(5);
      draw();
   }

   beforeEach(() => {
      saved = null;
      advanced = null;
      const dialogs = { open: () => {
         let close: (value: any) => void;
         const result = new Promise(resolve => close = resolve);
         advanced = TestBed.createComponent(RichTitleDialog);
         // the new one took its place on the page
         document.body.appendChild(root());
         return { componentInstance: advanced.componentInstance, result, close: (value: any) => close(value), dismiss: vi.fn() };
      } };
      TestBed.overrideComponent(TextPropertyDialog, { set: { imports: [KpiCardPane], schemas: [NO_ERRORS_SCHEMA],
         template: `<kpi-card-pane [pane]="model.cardPaneModel" [data]="model.dataOutputPaneModel" [memory]="cardMemory"
               [general]="model.textGeneralPaneModel" [busy]="cardBusy" [advancedFailed]="advancedFailed"
               [runtimeId]="runtimeId" [assemblyName]="assemblyName" [variableValues]="variableValues"
               (openAdvanced)="openAdvanced()"></kpi-card-pane>
            <button class="ok" (click)="ok()" [disabled]="!formValid()"></button>` } });
      TestBed.configureTestingModule({
         imports: [TextPropertyDialog, KpiCardPane, RichTitleDialog],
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
      advanced?.destroy();
      fixture?.destroy();
      fixture = null;
   });

   it("should go through a whole session, and send what the server reads", async () => {
      const requests: any = {};
      await open();
      expect([at("label").value, at("unit").value]).toEqual(["New MRR", "h"]);
      expect(root().querySelector<HTMLInputElement>("input[aria-labelledby$=target-label]").value).toBe("50,000");
      expect(form().errors).toEqual({});
      expect(form().tables.map(option => option.value)).toEqual([null, SERVER.model.dataOutputPaneModel.table]);
      // every stored column is one of the table's
      const options = [form().valueColumns, form().dateFields, form().targetColumns, form().trendDates, form().trendMeasures];
      expect(options.flat().filter(option => option.label.includes("composer.vs.kpiCard.missing"))).toEqual([]);
      expect(form().aggregates.map(option => option.value)).toContain(SERVER.model.dataOutputPaneModel.aggregate);

      requests.preview = await answer("/kpi-card/preview/", SERVER.preview);
      expect(picture().textContent).toContain("New MRR");
      expect(picture().querySelector("[role=img]").getAttribute("aria-label")).toBe(SERVER.preview.spoken);
      expect([picture().style.width, picture().style.height]).toEqual([SERVER.preview.width + "px", SERVER.preview.height + "px"]);

      form().set("trend", "LINE");
      draw();
      at("advanced").click();
      requests.title = await answer("/kpi-card/title", SERVER.title);
      const dialog = advanced.componentInstance;
      expect(dialog.draft).toEqual(SERVER.title.title);
      await answer("/kpi-card/advanced-preview/", SERVER.advancedPreview);
      expect([dialog.previewError, dialog.preview.flatText]).toEqual([null, SERVER.advancedPreview.flatText]);
      expect(advanced.nativeElement.querySelector("vs-rich-title").textContent).toContain("MRR");

      const runs = () => dialog.draft.cells.flatMap(cell => cell.runs.map(run => ({ cell, run })));

      for(const id of ["unit", "targetLabel"]) {
         const { cell, run } = runs().find(entry => entry.run.id === id);
         dialog.selectRun(cell, run);
         dialog.deleteSelectedRun();
      }

      runs().find(entry => entry.run.id === "label").run.value = "Net MRR";
      dialog.edited();
      requests.advancedPreview = await answer("/kpi-card/advanced-preview/", SERVER.advancedPreview);
      dialog.ok();
      requests.advanced = await answer("/kpi-card/title", SERVER.advanced);
      advanced.destroy();
      advanced = null;

      expect(at("label").value).toBe("Net MRR");
      expect(pane()).toMatchObject({ edited: true, missing: ["unit", "targetLabel"], restored: [], marked: true });
      expect(pane().title).toEqual(SERVER.advanced.title);

      expect(at("piece-unit").checked).toBe(false);
      at("piece-unit").click();
      draw();
      root().querySelector<HTMLButtonElement>(".ok").click();
      requests.saved = saved;
      expect(saved.cardPaneModel.restored).toEqual(["unit"]);

      // written anew when the file is gone
      await expect(JSON.stringify(requests, null, 1) + "\n").toMatchFileSnapshot(join(FOLDER, "browser.json"));
   });

   it("should show each kind of preview", async () => {
      await open();
      const notes = () => [has(".kpi-card-preview__limited"), has(".kpi-card-preview__unmarked"), form().moreRows];
      const show = async (model: any) => {
         form().set("unit", form().card.unit + "h");
         draw();
            await answer("/kpi-card/preview/", model);
      };

      await answer("/kpi-card/preview/", SERVER.preview);
      expect([has(".kpi-card-preview__error"), notes()]).toEqual([false, [false, false, false]]);

      await show(SERVER.failed);
      expect(root().querySelector(".kpi-card-preview__error").textContent).toBe(SERVER.failed.error);
      expect(picture().textContent).toContain("Source: CRM & <b>");

      await show(SERVER.limited);
      expect([has(".kpi-card-preview__error"), notes()]).toEqual([false, [true, false, false]]);

      await show(SERVER.moreRows);
      expect(notes()).toEqual([false, false, true]);

      await show(SERVER.unmarked);
      expect(notes()).toEqual([false, true, false]);
      expect(root().querySelector(".kpi-card-preview__plain").textContent).toBe(SERVER.unmarked.unmarkedText);
   });
});
