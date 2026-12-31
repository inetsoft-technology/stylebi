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
import { readFileSync } from "fs";
import { resolve } from "path";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting, TestRequest } from "@angular/common/http/testing";
import { VSKpiCard } from "../../../vsobjects/objects/output/text/vs-kpi-card.component";
import { By } from "@angular/platform-browser";
import { KpiCardModel, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { KpiCardPreviewModel } from "../../data/vs/kpi-card-preview-model";
import { KpiCardPreview } from "./kpi-card-preview.component";
import { BOUND, newCard, newData, newGeneral, newPane, newPreview } from "./kpi-card-test-model";

const URL = "../api/composer/vs/kpi-card/preview/";
const GONE = "_#(js:The preview is not available.)";

describe("KpiCardPreview", () => {
   let fixture: ComponentFixture<KpiCardPreview>;
   let http: HttpTestingController;
   let pane: KpiCardPaneModel;
   let data: any;
   let general: any;
   let answers: KpiCardPreviewModel[];

   const one = (css: string): HTMLElement => fixture.nativeElement.querySelector(css);
   const text = () => one(".rich-title-run")?.textContent.trim();
   const alert = () => one("[role=alert]")?.textContent.trim() ?? null;
   const open = (): TestRequest[] => http.match(request => request.url.startsWith(URL)).filter(r => !r.cancelled);
   const busy = () => one(".kpi-card-preview").getAttribute("aria-busy") === "true";

   function wait(ms: number): void {
      vi.advanceTimersByTime(ms);
      fixture.detectChanges();
   }

   function render(card: Partial<KpiCardModel> = {}, extra: Partial<KpiCardPaneModel> = {}): void {
      pane = newPane(card, extra);
      data = newData(BOUND);
      general = newGeneral();
      fixture = TestBed.createComponent(KpiCardPreview);
      const inputs = { pane, data, general, runtimeId: "rt/1", assemblyName: "Folder/Text1" };
      Object.keys(inputs).forEach(key => fixture.componentRef.setInput(key, inputs[key]));
      answers = [];
      fixture.componentInstance.answered.subscribe(answer => answers.push(answer));
      fixture.detectChanges();
      wait(0);
   }

   function flush(model: KpiCardPreviewModel | null = newPreview()): any {
      const requests = open();
      expect(requests.length).toBe(1);
      requests[0].flush(model, { status: 200, statusText: "OK" });
      fixture.detectChanges();
      return requests[0].request.body;
   }

   function change(card: Partial<KpiCardModel>): void {
      Object.assign(pane.card, card);
      fixture.detectChanges();
   }

   beforeEach(() => {
      vi.useFakeTimers();
      TestBed.configureTestingModule({
         imports: [KpiCardPreview], providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      fixture?.destroy();
      vi.useRealTimers();
   });

   describe("the request", () => {
      it("should send the whole form at once when it opens", () => {
         render({ comparison: "LAST_YEAR" }, { restored: ["trend"], title: { columns: [], rows: [], cells: [], runIdMark: 7 } });
         const requests = open();
         expect(requests.length).toBe(1);
         expect(requests[0].request.method).toBe("POST");
         expect(requests[0].request.url).toBe(URL + "Folder/Text1/rt~_2f_~1");
         expect(requests[0].request.body).toEqual({
            pane: { card: pane.card, baseCard: pane.baseCard, restored: ["trend"], title: { columns: [], rows: [], cells: [], runIdMark: 7 } },
            data: { table: "Subscriptions", column: "Amount", aggregate: "Sum", with: null, num: null, magnitude: 1, columnType: "double" },
            width: 220, height: 100, followContent: true, padding: { top: 12, left: 12, bottom: 12, right: 12 }
         });
      });

      it("should wait 400 ms after the last edit, and send only that one", () => {
         render();
         flush();
         change({ label: "a" });
         wait(200);
         change({ label: "ab" });
         wait(199);
         change({ label: "abc" });
         wait(399);
         expect(open()).toEqual([]);
         wait(1);
         expect(flush().pane.card.label).toBe("abc");
         wait(5000);
         expect(open()).toEqual([]);
      });

      it("should send what the form held then, not what it holds when a slow server reads it", () => {
         render({ label: "first" });
         const [first] = open();
         change({ label: "second" });
         expect(first.request.body.pane.card.label).toBe("first");
      });

      it("should follow the binding, a piece put back, the size and the padding", () => {
         render({}, { missing: ["label"] });
         flush();

         for(const edit of [
            () => data.table = "Copy", () => pane.restored = ["label"], () => general.sizePositionPaneModel.width = 300,
            () => general.sizePositionPaneModel.sizeFollowsDensity = false, () => general.paddingPaneModel.top = 2
         ]) {
            edit();
            fixture.detectChanges();
            wait(400);
            flush();
         }
      });

      it("should ask again for a title from Advanced with the same settings", () => {
         render();
         flush();
         pane.title = { ...pane.title, runIdMark: 9 };
         fixture.detectChanges();
         wait(400);
         expect(flush().pane.title.runIdMark).toBe(9);
      });

      it("should not ask while a field is wrong, and say that it waits", () => {
         render({ comparison: "LAST_N", count: 5 });
         flush();
         change({ count: null });
         wait(1000);
         expect(open()).toEqual([]);
         expect(one(".kpi-card-preview__waiting").textContent).toBe("_#(composer.vs.kpiCard.hint.waiting)");
         expect(text()).toBe("$41,200");

         change({ count: 6 });
         wait(400);
         expect(flush().pane.card.count).toBe(6);
         expect(one(".kpi-card-preview__waiting")).toBeNull();
      });

      it("should not ask without a size", () => {
         render();
         flush();
         general.sizePositionPaneModel.width = null;
         fixture.detectChanges();
         wait(400);
         expect(open()).toEqual([]);
      });

      it("should be given up with the dialog", () => {
         render();
         const [request] = http.match(() => true);
         fixture.destroy();
         expect(request.cancelled).toBe(true);
         change({ label: "x" });
         vi.advanceTimersByTime(1000);
         expect(open()).toEqual([]);
         fixture = null;
      });
   });

   describe("the answer", () => {
      it("should be drawn by the viewer's own card, at the size OK will give it", () => {
         render();
         flush(newPreview("$41,200", { width: 600, height: 126 }));
         const card = fixture.debugElement.query(By.directive(VSKpiCard));
         expect(card.componentInstance.look.stripes).toEqual(["left"]);
         expect(card.componentInstance.interactive).toBe(false);
         expect(text()).toBe("$41,200");
         const { width, height, borderRadius } = one(".kpi-card-preview__card").style;
         expect([width, height, borderRadius]).toEqual(["600px", "126px", "6px"]);
         expect(card.nativeElement.getAttribute("aria-label")).toBe("New MRR, $41,200");
         expect(card.nativeElement.getAttribute("role")).toBe("img");
         expect(answers.length).toBe(1);
      });

      it("should stand on the dashboard's colour", () => {
         render();
         flush(newPreview("a", { backdrop: "rgb(20, 20, 20)" }));
         expect(one(".kpi-card-preview__scroll").style.background).toBe("rgb(20, 20, 20)");
      });

      it("should be repainted with the composer's page while that has its default colour", () => {
         const css = readFileSync(resolve(__dirname, "../../../../scss/_themeable.scss"), "utf8");
         const selector = /:is\(([^)]*\.vs-pane-container[^)]*)\)(\[style\*="rgb\(248, 247, 244\)"\])/.exec(css);
         render();
         flush(newPreview("a", { backdrop: "rgba(248,247,244,1.0)" }));
         expect(one(`:is(${selector[1]})${selector[2]}`)).toBe(one(".kpi-card-preview__scroll"));
      });

      it("should keep the last picture, marked as old, while the next one is awaited", () => {
         render();
         expect(busy()).toBe(true);
         flush();
         expect(busy()).toBe(false);
         change({ label: "b" });
         fixture.detectChanges();
         expect(busy()).toBe(true);
         expect(text()).toBe("$41,200");
         wait(400);
         flush(newPreview("$5"));
         expect([busy(), text()]).toEqual([false, "$5"]);
      });

      it("should drop an answer that a newer edit has overtaken, a failing one too", () => {
         render();
         const [slow] = http.match(() => true);
         change({ label: "b" });
         expect(slow.cancelled).toBe(true);
         wait(400);
         flush(newPreview("$5"));
         expect(text()).toBe("$5");
         expect(alert()).toBeNull();
      });

      it("should tell of a failing query beside the picture, until it is repaired", () => {
         render();
         flush(newPreview("\u2014", { error: "Column 'x' not found" }));
         expect([text(), alert()]).toEqual(["\u2014", "Column 'x' not found"]);
         change({ label: "b" });
         wait(400);
         flush();
         expect(alert()).toBeNull();
      });

      it("should keep the last picture when the request fails, and never show a page of HTML", () => {
         render();
         flush();

         for(const [body, shown] of [
            [{ message: "No permission" }, "No permission"], ["plain words", "plain words"], [null, GONE],
            ["<html><body>500</body></html>", GONE], [{ status: 500 }, GONE]
         ] as [any, string][]) {
            change({ label: pane.card.label + "x" });
            wait(400);
            open()[0].flush(body, { status: 500, statusText: "Server Error" });
            fixture.detectChanges();
            expect([alert(), text(), busy()]).toEqual([shown, "$41,200", false]);
         }
      });

      it("should say so when there is no card any more", () => {
         render();
         flush();
         change({ label: "b" });
         wait(400);
         flush(null);
         expect([alert(), text()]).toEqual([GONE, "$41,200"]);
         expect(answers.length).toBe(1);
      });

      it("should ask once more after a cancelled read, and then keep the last picture", () => {
         render();
         flush();
         change({ label: "b" });
         wait(400);
         const none = () => {
            open()[0].flush(null, { status: 204, statusText: "No Content" });
            fixture.detectChanges();
         };
         none();
         expect([busy(), alert()]).toEqual([true, null]);
         wait(400);
         none();
         wait(5000);
         expect(open()).toEqual([]);
         expect([busy(), alert(), text()]).toEqual([false, null, "$41,200"]);
      });

      it("should say that there is no preview when every read was cancelled", () => {
         render();

         for(let i = 0; i < 2; i++) {
            open()[0].flush(null, { status: 204, statusText: "No Content" });
            wait(400);
         }

         expect(alert()).toBe(GONE);
      });
   });

   describe("the hints", () => {
      const notes = () => Array.from(fixture.nativeElement.querySelectorAll(".kpi-card-preview__note") as NodeListOf<HTMLElement>)
         .map(note => note.textContent.trim());
      const DATA = "_#(composer.vs.kpiCard.hint.composerData)";

      it("should always say whose data it is, and tell of a row limit only when it applies", () => {
         render();
         expect(notes()).toEqual([DATA]);
         flush();
         expect(notes()).toEqual([DATA]);
         change({ label: "b" });
         wait(400);
         flush(newPreview("a", { limited: true }));
         expect(notes()).toEqual(["_#(composer.vs.kpiCard.hint.limited)", DATA]);
      });

      it("should show an unmarked card's plain text, and why", () => {
         render({}, { marked: false });
         flush(newPreview("a", { look: undefined, title: undefined, unmarkedText: "New MRR\n$41,200" }));
         expect(fixture.debugElement.query(By.directive(VSKpiCard))).toBeNull();
         expect(one(".kpi-card-preview__plain").textContent).toBe("New MRR\n$41,200");
         expect(notes()).toEqual(["_#(composer.vs.kpiCard.unmarked)", DATA]);
      });
   });
});
