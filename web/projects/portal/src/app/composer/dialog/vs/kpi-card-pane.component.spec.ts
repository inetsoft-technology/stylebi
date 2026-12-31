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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import { KpiCardModel, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { KpiCardPane } from "./kpi-card-pane.component";
import { KpiCardPreviewModel } from "../../data/vs/kpi-card-preview-model";
import { newMemory } from "./kpi-card-memory";
import { BOUND, COLUMNS, newCard, newData, newGeneral, newPane, newPreview } from "./kpi-card-test-model";

const K = "_#(js:composer.vs.kpiCard.";
const T = "_#(composer.vs.kpiCard.";

describe("KpiCardPane", () => {
   let fixture: ComponentFixture<KpiCardPane>;
   let http: HttpTestingController;
   let pane: KpiCardPaneModel;
   let data: DataOutputPaneModel;
   let requests: string[];
   let modals: { hasOpenModals: () => boolean };

   const root = (): HTMLElement => fixture.nativeElement;
   const id = (name: string) => fixture.componentInstance.uid + name;
   const at = <E extends HTMLElement = HTMLInputElement>(name: string): E => root().querySelector("#" + id(name));
   const tick = () => new Promise(resolve => setTimeout(resolve, 2));
   const labelText = (name: string) => at(name)?.textContent.trim();

   /** Answers every open request for columns. */
   function answer(fail: boolean = false): void {
      http.match(request => request.url.includes("columns")).forEach(request => {
         const table = request.request.params.get("table");
         requests.push(table);

         if(fail) {
            request.flush(null, { status: 500, statusText: "x" });
         }
         else {
            request.flush(COLUMNS[table] ?? []);
         }
      });
      fixture.detectChanges();
   }

   async function settle(): Promise<void> {
      fixture.detectChanges();
      await tick();
      answer();
      await tick();
      fixture.detectChanges();
   }

   async function render(card: Partial<KpiCardModel> = {}, binding: Partial<DataOutputPaneModel> = {},
                         extra: Partial<KpiCardPaneModel> = {}, memory = newMemory()): Promise<void>
   {
      pane = newPane(card, extra);
      data = newData(binding);
      await show(memory);
   }

   async function show(memory = newMemory()): Promise<void> {
      fixture?.destroy();
      fixture = TestBed.createComponent(KpiCardPane);
      const inputs = { pane, data, memory, runtimeId: "rt", assemblyName: "Text1", variableValues: ["$(p)"] };
      Object.keys(inputs).forEach(key => fixture.componentRef.setInput(key, inputs[key]));
      document.body.appendChild(root());
      await settle();
   }

   /** A select by the id of its button, or by the id of its label. */
   const select = (name: string): HTMLButtonElement => at<HTMLButtonElement>(name) ??
      root().querySelector(`custom-select button[aria-labelledby="${id(name + "-label")}"]`);

   const press = (key: string) => document.activeElement.dispatchEvent(
      new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true }));

   async function openList(name: string): Promise<HTMLButtonElement[]> {
      select(name).focus();
      press("ArrowDown");
      fixture.detectChanges();
      await tick();
      return Array.from(document.querySelectorAll<HTMLButtonElement>(
         "#" + select(name).getAttribute("aria-controls") + " [role=option]"));
   }

   async function options(name: string): Promise<string[]> {
      const labels = (await openList(name)).map(option =>
         option.textContent.trim() + (option.disabled ? " (off)" : ""));
      press("Escape");
      fixture.detectChanges();
      return labels;
   }

   /** Chooses with the keys alone. */
   async function pick(name: string, label: string): Promise<void> {
      const option = (await openList(name)).find(o => o.textContent.trim() === label);
      expect(option, `${label} in ${name}`).toBeDefined();
      expect(option.disabled, `${label} in ${name}`).toBe(false);

      for(let i = 0; i < 50 && document.activeElement !== option; i++) {
         press("ArrowDown");
      }

      expect(document.activeElement).toBe(option);
      press("Enter");
      await tick();
      await settle();
   }

   async function check(name: string): Promise<void> {
      at(name).click();
      await settle();
   }

   async function type(name: string, text: string): Promise<void> {
      at(name).value = text;
      at(name).dispatchEvent(new Event("input", { bubbles: true }));
      await settle();
   }

   const target = (): HTMLInputElement =>
      root().querySelector(`input[aria-labelledby="${id("target-label")}"]`);

   async function typeTarget(text: string, leave: boolean = true): Promise<void> {
      target().value = text;
      target().dispatchEvent(new Event("input", { bubbles: true }));

      if(leave) {
         target().dispatchEvent(new Event("change", { bubbles: true }));
      }

      await settle();
   }

   beforeEach(() => {
      requests = [];
      document.body.classList.add("viz-shell");
      modals = { hasOpenModals: () => false };
      TestBed.configureTestingModule({
         imports: [KpiCardPane],
         providers: [provideHttpClient(), provideHttpClientTesting(), { provide: NgbModal, useValue: modals }]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      fixture?.destroy();
      fixture = null;
      document.body.classList.remove("viz-shell");
   });

   describe("from the toolbox to a card", () => {
      it("should make a card with comparison, target and trend by keys, without an expression", async () => {
         await render();
         await pick("table", "Subscriptions");
         expect(data).toMatchObject({ table: "Subscriptions", column: "Amount", aggregate: "Sum", columnType: "double" });
         await pick("aggregate", "_#(js:Average)");
         await pick("date-field", "Signup Date");
         await type("label", "New MRR");
         await pick("comparison", K + "previousPeriod)");
         await pick("comparison-unit", "_#(js:Quarter)");
         await typeTarget("50,000");
         await pick("trend", "_#(js:richTitle.trend.area)");

         expect(data.aggregate).toBe("Average");
         expect(pane.card).toEqual(newCard({
            label: "New MRR", dateField: "Signup Date", comparison: "PREVIOUS_PERIOD", comparisonUnit: "QUARTER",
            target: "50000", trend: "AREA"
         }));
         expect(JSON.stringify([pane.card, { ...data, targetTree: null }])).not.toMatch(/"=|\$\(/);
      });

      it("should change nothing by being opened", async () => {
         const full: Partial<KpiCardModel> = {
            dateField: "Signup Date", comparison: "LAST_N", count: 26, comparisonUnit: "WEEK", thisPeriod: "DATE",
            date: "$(asOf)", likeWithLike: false, changeDisplay: "BOTH", polarity: "HIGHER_WORSE",
            compareLabel: "vs then", target: "1234.5", targetDisplay: "DIFFERENCE", targetPolarity: "HIGHER_BETTER",
            trend: "BARS", trendUnit: "DAY", trendPoints: 30, trendEndDot: false, accent: "#112233",
            stripes: ["LEFT"], stripeWidth: 7, tinted: true, icon: "unicorn", iconCircle: true, unit: "h",
            previousColumn: "Gone", targetColumn: "Gone"
         };
         await render(full, { ...BOUND, magnitude: 1000 });
         expect(pane).toEqual(newPane(full));
         expect(data).toEqual(newData({ ...BOUND, magnitude: 1000 }));
         expect(requests).toEqual(["Subscriptions"]);

         await render({ ...full, mode: "ROW", trendTable: "MRR by Month", trendDateField: "Month", trendMeasure: "MRR" },
            { table: "KPI Summary", column: "MRR Now", aggregate: "none", columnType: "double" });
         expect(pane).toEqual(newPane({ ...full, mode: "ROW", trendTable: "MRR by Month", trendDateField: "Month",
            trendMeasure: "MRR" }));
         expect(requests).toEqual(["Subscriptions", "KPI Summary", "MRR by Month"]);
      });
   });

   describe("what is offered", () => {
      it("should list tables and cubes for a calculation, and no cubes for a row", async () => {
         await render();
         expect(await options("table")).toEqual(["_#(js:None)", "Subscriptions", "Copy", "Others", "KPI Summary",
            "MRR by Month", "Cubes / Sales"]);
         await check("row");
         expect((await options("table")).includes("Cubes / Sales")).toBe(false);
      });

      it("should offer date columns as the date field, numbers as mapped columns, and each value once", async () => {
         await render({}, BOUND);
         expect(await options("date-field")).toEqual(["_#(js:None)", "Signup Date", "Loaded"]);
         expect(await options("value")).toEqual(["Region", "Amount", "Signup Date", "Loaded", "Clock", "Seats", "Rate"]);

         await render({ mode: "ROW" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         expect(await options("previous")).toEqual(["_#(js:None)", "MRR Now", "MRR Before", "MRR Goal"]);
         expect(await options("target-column")).toEqual([K + "targetTyped)", "MRR Now", "MRR Before", "MRR Goal"]);
         expect(await options("value")).toEqual(["Name", "MRR Now", "MRR Before", "MRR Goal"]);
      });

      it("should offer days, weeks and months only for the last periods", async () => {
         await render({ dateField: "Signup Date", comparison: "PREVIOUS_PERIOD" }, BOUND);
         expect((await options("comparison-unit")).length).toBe(5);
         await pick("comparison", K + "lastPeriods)");
         expect(await options("comparison-unit")).toEqual(["_#(js:Day)", "_#(js:Week)", "_#(js:Month)"]);
      });

      it("should show a field only where it means something", async () => {
         const shown = (...names: string[]) => names.filter(name => !!at(name));
         const compare = ["count", "comparison-unit", "this-period", "show-as", "better", "like", "compare-text"];
         await render({}, BOUND);
         expect(shown(...compare, "previous", "points", "trend-unit", "end-dot", "trend-table", "scale")).toEqual([]);

         await render({ dateField: "Signup Date", comparison: "LAST_YEAR", trend: "LINE" }, BOUND);
         expect(shown(...compare, "points", "trend-unit", "end-dot", "trend-table")).toEqual(
            ["comparison-unit", "this-period", "show-as", "better", "like", "compare-text", "points", "trend-unit", "end-dot"]);

         await render({ mode: "ROW", previousColumn: "MRR Before", trend: "LINE" },
            { table: "KPI Summary", column: "MRR Now", aggregate: "none", magnitude: 1000 });
         expect(shown(...compare, "comparison", "date-field", "previous", "trend-table", "trend-date",
            "trend-measure", "trend-aggregate", "scale")).toEqual(
            ["show-as", "better", "compare-text", "previous", "trend-table", "trend-date", "trend-measure",
               "trend-aggregate", "scale"]);
         expect(select("aggregate")).toBeNull();
      });

      it("should show the second column and N only to an aggregate that needs them", async () => {
         await render({}, BOUND);
         expect(select("with")).toBeNull();
         await pick("aggregate", "_#(js:Correlation)");
         expect(data.with).toBe("Region");
         await pick("with", "Seats");
         expect(data.with).toBe("Seats");
         await pick("aggregate", "_#(js:NthLargest)");
         expect([data.with, data.num]).toEqual([null, "1"]);
         expect(root().querySelector("#" + id("num-label")).textContent).toBe("_#(js:N)");
      });

      it("should keep a stored scale in sight, and offer none otherwise", async () => {
         await render({}, { ...BOUND, magnitude: 1000 });
         await pick("scale", "_#(js:As Is)");
         expect(data.magnitude).toBe(1);
         expect(at("scale")).not.toBeNull();
      });
   });

   describe("another period", () => {
      it("should be greyed with its reason, and keep a stored comparison", async () => {
         await render({}, BOUND);
         expect(select("comparison").disabled).toBe(true);
         expect(select("trend").disabled).toBe(true);
         expect(labelText("block")).toBe(K + "hint.dateField)");
         expect(select("comparison").getAttribute("aria-describedby")).toBe(id("block"));
         expect(labelText("trend-block")).toBe(T + "hint.trendNeeds)");

         await render({ dateField: "Signup Date" }, { ...BOUND, aggregate: "none" });
         expect(labelText("block")).toBe(K + "hint.aggregate)");

         await render({ comparison: "PREVIOUS_PERIOD", trend: "LINE" }, BOUND);
         expect(select("comparison").disabled).toBe(false);
         expect(await options("comparison")).toEqual(["_#(js:None)", K + "previousPeriod)",
            K + "lastPeriods) (off)", K + "lastYear) (off)"]);
         expect(pane.card.comparison).toBe("PREVIOUS_PERIOD");
      });

      it("should not exist on a cube, nor where the table has no date", async () => {
         await render({ dateField: "Signup Date" }, { table: "cube:Sales", column: "[Measures].[Revenue]" });
         expect(labelText("block")).toBe(K + "hint.cube)");
         expect(select("date-field").disabled).toBe(true);
         expect(select("aggregate").disabled).toBe(true);

         await render({}, { table: "KPI Summary", column: "MRR Now", aggregate: "Sum" });
         expect(labelText("no-dates")).toBe(T + "hint.noDates)");
         expect(await options("date-field")).toEqual(["_#(js:None)"]);
      });

      it("should warn of filters beside the date field while a comparison or a trend is on", async () => {
         await render({ dateField: "Signup Date" }, BOUND);
         expect(at("filter")).toBeNull();

         for(const card of [{ comparison: "LAST_YEAR" }, { trend: "LINE" }] as Partial<KpiCardModel>[]) {
            await render({ dateField: "Signup Date", ...card }, BOUND);
            expect(labelText("filter")).toBe(T + "hint.filter)");
            expect(select("date-field").getAttribute("aria-describedby")).toBe(id("filter"));
         }

         await render({ dateField: "Signup Date", mode: "ROW", trend: "LINE" }, BOUND);
         expect(at("filter")).toBeNull();
      });

      it("should grey like with like for the last periods and the end dot for bars, with their values", async () => {
         await render({ dateField: "Signup Date", comparison: "PREVIOUS_PERIOD", trend: "LINE" }, BOUND);
         expect([at("like").disabled, at("end-dot").disabled]).toEqual([false, false]);
         await pick("comparison", K + "lastPeriods)");
         await pick("trend", "_#(js:richTitle.trend.bars)");
         expect([at("like").disabled, at("end-dot").disabled]).toEqual([true, true]);
         expect([at("like").checked, pane.card.likeWithLike, pane.card.trendEndDot]).toEqual([true, true, true]);
      });

      it("should say that a trend's last point is a whole period", async () => {
         await render({ dateField: "Signup Date", trend: "LINE" }, BOUND);
         expect(labelText("trend-hint")).toBe(T + "hint.trend)");
      });

      it("should say what a trend without room needs, only while the preview says so", async () => {
         const answer = async (extra: Partial<KpiCardPreviewModel>) => {
            fixture.componentRef.setInput("general", newGeneral({ width: 300 + Math.random() }));
            fixture.detectChanges();
            await new Promise(resolve => setTimeout(resolve, 420));
            http.match(request => request.url.includes("/kpi-card/preview/")).filter(r => !r.cancelled)
               .forEach(request => request.flush(newPreview("1", extra)));
            await settle();
         };
         await render({ dateField: "Signup Date", trend: "LINE" }, BOUND);
         await answer({});
         expect(at("trend-room")).toBeNull();
         expect(select("trend").getAttribute("aria-describedby")).toBe(id("trend-hint"));

         await answer({ trendRoom: "WIDTH" });
         expect(labelText("trend-room")).toBe(T + "hint.trendWidth)");
         expect(at("trend-room").className).toBe("kpi-card-pane__note");
         expect(select("trend").getAttribute("aria-describedby")).toBe(id("trend-room") + " " + id("trend-hint"));
         await answer({ trendRoom: "HEIGHT" });
         expect(labelText("trend-room")).toBe(T + "hint.trendHeight)");

         // the preview is still the one before
         fixture.componentInstance.errors = { target: "wrong" };
         fixture.changeDetectorRef.markForCheck();
         await settle();
         expect(at("trend-room")).toBeNull();
         fixture.componentInstance.errors = {};

         await answer({});
         expect(at("trend-room")).toBeNull();
         await answer({ trendRoom: "WIDTH" });
         await pick("table", "KPI Summary");
         expect(at("trend-room")).toBeNull();
      });

      it("should not speak of the room once the trend is off", async () => {
         await render({ dateField: "Signup Date", trend: "LINE" }, BOUND);
         fixture.componentInstance.takeAnswer(newPreview("1", { trendRoom: "WIDTH" }));
         fixture.changeDetectorRef.markForCheck();
         await settle();
         expect(at("trend-room")).not.toBeNull();
         await pick("trend", "_#(js:None)");
         expect(at("trend-room")).toBeNull();
      });
   });

   describe("a row", () => {
      const previews = () => http.match(request => request.url.includes("/kpi-card/preview/")).filter(r => !r.cancelled);

      it("should say when the table has more rows, and only then", async () => {
         await render({ mode: "ROW" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         expect(previews()).toEqual([]);
         fixture.componentRef.setInput("general", newGeneral({ width: 333 }));
         await settle();
         expect(at("more-rows")).toBeNull();
         const [request] = previews();
         expect(request.request.body).toMatchObject({ width: 333, data: { table: "KPI Summary" } });
         request.flush(newPreview("1", { moreRows: true }));
         await settle();
         expect(labelText("more-rows")).toBe(T + "hint.moreRows)");
         await check("calculate");
         expect(at("more-rows")).toBeNull();
      });

      it("should not say so of another table, not even when its preview fails", async () => {
         const more = async () => {
            fixture.componentRef.setInput("general", newGeneral({ width: 300 + Math.random() }));
            fixture.detectChanges();
            await new Promise(resolve => setTimeout(resolve, 420));
            previews()[0].flush(newPreview("1", { moreRows: true }));
            await settle();
            expect(at("more-rows")).not.toBeNull();
         };
         await render({ mode: "ROW" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         await more();
         expect(select("table").getAttribute("aria-describedby")).toBe(id("more-rows"));
         await pick("table", "Copy");
         expect(at("more-rows")).toBeNull();
         await more();
         await check("calculate");
         await check("row");
         expect(at("more-rows")).toBeNull();
      });

      it("should take a typed target, or a column, which wins and hides the typed one", async () => {
         await render({ mode: "ROW" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         expect(select("target-show").disabled).toBe(true);
         await typeTarget("50,000");
         expect(select("target-show").disabled).toBe(false);
         await pick("target-column", "MRR Goal");
         expect(target()).toBeNull();
         expect([pane.card.target, pane.card.targetColumn]).toEqual(["50000", "MRR Goal"]);
         await pick("target-column", K + "targetTyped)");
         expect(target().value).toBe("50,000");
         expect([pane.card.target, pane.card.targetColumn]).toEqual(["50000", null]);
      });

      it("should read its trend from a table of its own, which returns with the old table", async () => {
         await render({ mode: "ROW", trend: "AREA" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         expect(labelText("trend-from")).toBe(T + "hint.trendFrom)");
         expect(await options("trend-table")).not.toContain("Cubes / Sales");
         await pick("trend-table", "MRR by Month");
         expect(pane.card).toMatchObject({ trendDateField: "Month", trendMeasure: "MRR", trendAggregate: "Sum" });
         expect(at("trend-from")).toBeNull();
         await pick("trend-aggregate", "_#(js:Max)");
         await pick("trend-table", "Others");
         expect([pane.card.trendDateField, pane.card.trendMeasure]).toEqual([null, null]);
         await pick("trend-table", "MRR by Month");
         expect(pane.card).toMatchObject({ trendDateField: "Month", trendMeasure: "MRR", trendAggregate: "Max" });
      });
   });

   describe("typed values", () => {
      it("should tell of a wrong number at its field while it is typed, and never clamp it", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_N", trend: "LINE", stripes: ["TOP"] }, BOUND);

         for(const [name, key, wrong, error] of [["count", "count", "1000", "count"],
            ["points", "trendPoints", "1", "points"], ["stripe-width", "stripeWidth", "13", "stripeWidth"]] as const)
         {
            await type(name, wrong);
            at(name).dispatchEvent(new Event("blur"));
            await settle();
            expect(at(name).value, name).toBe(wrong);
            expect(pane.card[key], name).toBe(Number(wrong));
            expect(labelText(name + "-error"), name).toBe(K + `invalid.${error})`);
            expect(at(name + "-error").getAttribute("role")).toBe("alert");
            expect(at(name).getAttribute("aria-invalid")).toBe("true");
            expect(at(name).getAttribute("aria-describedby")).toBe(id(name + "-error"));

            await type(name, "");
            expect(pane.card[key], name).toBeNull();
            expect(at(name + "-error"), name).not.toBeNull();
            await type(name, "5");
            expect(pane.card[key], name).toBe(5);
            expect(at(name + "-error"), name).toBeNull();
            expect(at(name).getAttribute("aria-invalid"), name).toBeNull();
         }
      });

      it("should bring back the last valid number of a field that was hidden with a wrong one", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_N", count: 26 }, BOUND);
         await type("count", "0");
         await pick("comparison", K + "lastYear)");
         expect(fixture.componentInstance.errors).toEqual({});
         await pick("comparison", K + "lastPeriods)");
         expect(at("count").value).toBe("26");
      });

      it("should show the target with the author's grouping and store it plain", async () => {
         await render({ target: "50000" }, BOUND, { locale: "de_DE" });
         expect(target().value).toBe("50.000");
         await typeTarget("60.000,5");
         expect([target().value, pane.card.target]).toEqual(["60.000,5", "60000.5"]);
         await typeTarget("50,000");
         expect(labelText("target-error")).toBe(K + "invalid.target)");
         expect(target().value).toBe("50,000");
         expect(target().getAttribute("aria-invalid")).toBe("true");
         await typeTarget("");
         expect(pane.card.target).toBeNull();
         expect(at("target-error")).toBeNull();
      });

      it("should not take a point for the decimal mark of an author who may mean thousands", async () => {
         await render({}, BOUND, { locale: "fr_FR" });
         await typeTarget("50.000");
         expect(labelText("target-error")).toBe(K + "invalid.target)");
         expect(target().value.trim()).toBe("50.000");
         await typeTarget("50.5");
         expect([pane.card.target, at("target-error")]).toEqual(["50.5", null]);
      });

      it("should not put back text while the target is typed, not even a parameter", async () => {
         await render({}, BOUND);

         for(const text of ["$", "$(", "$(goal)", "1", "1,", "1,000"]) {
            const field = target();
            await typeTarget(text, false);
            expect(target()).toBe(field);
            expect(field.value).toBe(text);
         }

         expect(pane.card.target).toBe("1000");
      });

      it("should ask for the date that is to be set", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_YEAR" }, BOUND);
         await pick("this-period", K + "setDate)");
         expect(labelText("date-error")).toBe(K + "invalid.date)");
         const field: HTMLInputElement = root().querySelector("dynamic-value-editor input");
         field.value = "2026-06-15";
         field.dispatchEvent(new Event("input"));
         await settle();
         expect(pane.card.date).toBe("2026-06-15");
         expect(at("date-error")).toBeNull();
         await pick("this-period", "_#(js:Today)");
         await pick("this-period", K + "setDate)");
         expect(root().querySelector<HTMLInputElement>("dynamic-value-editor input").value).toBe("2026-06-15");
      });

      it("should store emptied texts as none, with the automatic text as the hint", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_YEAR", unit: "h", compareLabel: "x" }, BOUND);

         for(const [name, key] of [["label", "label"], ["unit", "unit"], ["compare-text", "compareLabel"]] as const) {
            await type(name, "");
            expect(pane.card[key], key).toBeNull();
         }

         expect(at("compare-text").placeholder).toBe(K + "automatic)");
      });
   });

   describe("what follows something else", () => {
      it("should let the trend's unit follow the comparison's until another one is chosen", async () => {
         await render({ dateField: "Signup Date", comparison: "PREVIOUS_PERIOD", trend: "LINE" }, BOUND);
         await pick("comparison-unit", "_#(js:Week)");
         expect(select("trend-unit").textContent.trim()).toBe("_#(js:Week)");
         expect(pane.card.trendUnit).toBeNull();
         await pick("trend-unit", "_#(js:Quarter)");
         await pick("comparison-unit", "_#(js:Day)");
         expect(pane.card.trendUnit).toBe("QUARTER");
         await pick("trend-unit", "_#(js:Day)");
         expect(pane.card.trendUnit).toBeNull();
      });

      it("should let the target's direction follow the change's until the author chooses one, even the same", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_YEAR", target: "5" }, BOUND);
         await pick("better", "_#(js:composer.vs.kpiCard.lower)");
         expect(select("target-better").textContent.trim()).toBe("_#(js:composer.vs.kpiCard.lower)");
         expect(pane.card.targetPolarity).toBeNull();
         await pick("better", "_#(js:composer.vs.kpiCard.higher)");
         await pick("target-better", "_#(js:composer.vs.kpiCard.higher)");
         await pick("better", "_#(js:composer.vs.kpiCard.lower)");
         expect(pane.card.targetPolarity).toBe("HIGHER_BETTER");
      });
   });

   describe("switching and back", () => {
      it("should keep both sources as they were filled", async () => {
         await render({ dateField: "Signup Date", comparison: "PREVIOUS_PERIOD", comparisonUnit: "QUARTER",
            target: "50000", trend: "AREA" }, { ...BOUND, aggregate: "Average" });
         const calculate = [{ ...pane.card }, { ...data }];
         await check("row");
         expect([data.table, data.column, data.aggregate]).toEqual(["Subscriptions", "Amount", "none"]);
         await pick("table", "KPI Summary");
         await pick("value", "MRR Now");
         await pick("previous", "MRR Before");
         await pick("target-column", "MRR Goal");
         await pick("trend-table", "MRR by Month");
         const row = [{ ...pane.card }, { ...data }];

         for(let i = 0; i < 2; i++) {
            await check("calculate");
            expect(data).toEqual(calculate[1]);
            expect(pane.card).toEqual({ ...row[0], mode: "CALCULATE" });
            expect(pane.card).toMatchObject({ dateField: "Signup Date", comparison: "PREVIOUS_PERIOD",
               comparisonUnit: "QUARTER", target: "50000", trend: "AREA" });
            await check("row");
            expect(pane.card).toEqual(row[0]);
            expect(data).toEqual(row[1]);
         }
      });

      it("should not guess an aggregate for a stored row that is turned into a calculation", async () => {
         await render({ mode: "ROW", dateField: "Signup Date", comparison: "LAST_YEAR" },
            { table: "Subscriptions", column: "Amount", aggregate: "none", columnType: "double" });
         await check("calculate");
         expect([data.table, data.column, data.aggregate]).toEqual(["Subscriptions", "Amount", "none"]);
         expect(pane.card).toMatchObject({ dateField: "Signup Date", comparison: "LAST_YEAR" });
         expect(labelText("block")).toBe(K + "hint.aggregate)");
      });

      it("should leave a cube for a row, and return to it", async () => {
         await render({}, { table: "cube:Sales", column: "[Measures].[Revenue]" });
         await check("row");
         expect([data.table, data.column]).toEqual([null, null]);
         await check("calculate");
         expect([data.table, data.column]).toEqual(["cube:Sales", "[Measures].[Revenue]"]);
      });

      it("should leave a calculated aggregate for a row, and return to it", async () => {
         await render({}, { ...BOUND, column: "Rate", aggregate: "none" });
         await check("row");
         expect(data.column).toBeNull();
         expect(root().textContent).not.toContain("missing");
         await check("calculate");
         expect(data.column).toBe("Rate");
      });

      it("should keep a unit for the calendar and one for the last periods", async () => {
         await render({ dateField: "Signup Date" }, BOUND);
         await pick("comparison", K + "previousPeriod)");
         await pick("comparison-unit", "_#(js:Quarter)");
         await pick("comparison", K + "lastPeriods)");
         expect(pane.card.comparisonUnit).toBe("MONTH");
         await pick("comparison-unit", "_#(js:Week)");
         await type("count", "26");
         await pick("comparison", K + "lastYear)");
         expect(pane.card.comparisonUnit).toBe("QUARTER");
         await pick("comparison", "_#(js:None)");
         await pick("comparison", K + "previousPeriod)");
         expect(pane.card.comparisonUnit).toBe("QUARTER");
         await pick("comparison", K + "lastPeriods)");
         expect([pane.card.comparisonUnit, pane.card.count]).toEqual(["WEEK", 26]);
      });

      it("should keep what None hides", async () => {
         const kept: Partial<KpiCardModel> = { dateField: "Signup Date", comparison: "PREVIOUS_PERIOD",
            changeDisplay: "BOTH", polarity: "HIGHER_WORSE", compareLabel: "vs then", trend: "AREA",
            trendUnit: "QUARTER", trendPoints: 24, trendEndDot: false };
         await render(kept, BOUND);
         await pick("comparison", "_#(js:None)");
         await pick("trend", "_#(js:None)");
         await pick("comparison", K + "previousPeriod)");
         await pick("trend", "_#(js:richTitle.trend.area)");
         expect(pane.card).toEqual(newCard(kept));
      });

      it("should remember it all while another tab is open", async () => {
         const memory = newMemory();
         await render({ dateField: "Signup Date" }, BOUND, {}, memory);
         await check("row");
         await pick("table", "KPI Summary");
         await show(memory);
         await check("calculate");
         expect([data.table, data.column, data.aggregate]).toEqual(["Subscriptions", "Amount", "Sum"]);
      });
   });

   describe("another table", () => {
      it("should keep what has the same name and type there, and empty the rest until the old table is back", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_YEAR" }, { ...BOUND, aggregate: "Max" });
         await pick("table", "Copy");
         expect(data).toMatchObject({ table: "Copy", column: "Amount", aggregate: "Max" });
         expect(pane.card.dateField).toBe("Signup Date");

         await pick("table", "Others");
         // the same name is a text there
         expect([data.column, data.aggregate, pane.card.dateField]).toEqual([null, null, null]);
         expect(pane.card.comparison).toBe("LAST_YEAR");
         expect(root().textContent).not.toContain("missing");

         await pick("table", "Subscriptions");
         expect(data).toMatchObject({ table: "Subscriptions", column: "Amount", aggregate: "Max" });
         expect(pane.card.dateField).toBe("Signup Date");
      });

      it("should do so for the mapped columns, and leave the other source's fields alone", async () => {
         await render({ mode: "ROW", previousColumn: "MRR Before", targetColumn: "MRR Goal", dateField: "Signup Date" },
            { table: "KPI Summary", column: "MRR Now", aggregate: "none", columnType: "double" });
         await pick("table", "Copy");
         expect(pane.card).toMatchObject({ previousColumn: null, targetColumn: null, dateField: "Signup Date" });
         expect([data.column, data.aggregate]).toEqual([null, "none"]);
         await pick("table", "KPI Summary");
         expect(pane.card).toMatchObject({ previousColumn: "MRR Before", targetColumn: "MRR Goal" });
         expect(data.column).toBe("MRR Now");
      });

      it("should never pair the new table with a column of the old one, not even while it is read", async () => {
         await render({ dateField: "Signup Date" }, BOUND);
         fixture.componentInstance.setTable("Copy");
         expect([data.table, data.column, data.aggregate, pane.card.dateField]).toEqual(["Copy", null, null, null]);
         answer(true);
         expect([data.column, pane.card.dateField]).toEqual([null, null]);
         expect(labelText("columns-failed")).toBe(T + "hint.columnsFailed)");
      });

      it("should ignore the answer for a table that was left again", async () => {
         await render({}, BOUND);
         fixture.componentInstance.setTable("Copy");
         const late = http.expectOne(request => request.params.get("table") === "Copy");
         fixture.componentInstance.setTable("KPI Summary");
         answer();
         late.flush(COLUMNS["Copy"]);
         expect(data).toMatchObject({ table: "KPI Summary", column: null });
         expect(fixture.componentInstance.columns.columns.map(column => column.value)).toContain("MRR Now");
      });

      it("should keep a parameter or an expression", async () => {
         await render({}, { ...BOUND, column: "$(p)", aggregate: "=x" });
         await pick("table", "Copy");
         expect(data).toMatchObject({ table: "Copy", column: "$(p)", aggregate: "=x" });
      });

      it("should empty all with None and ask for each table's columns once", async () => {
         await render({ dateField: "Signup Date" }, BOUND);
         await pick("table", "_#(js:None)");
         expect([data.table, data.column, data.aggregate, pane.card.dateField]).toEqual([null, null, null, null]);
         await pick("table", "Subscriptions");
         expect([data.column, pane.card.dateField]).toEqual(["Amount", "Signup Date"]);
         expect(requests).toEqual(["Subscriptions"]);
      });

      it("should try a table again whose columns could not be read, with what the last table had", async () => {
         await render({ dateField: "Signup Date" }, { ...BOUND, aggregate: "Max" });
         const complete = ["Amount", "Max", "Signup Date"];
         const now = () => [data.column, data.aggregate, pane.card.dateField];
         fixture.componentInstance.setTable("Copy");
         answer(true);
         expect(now()).toEqual([null, null, null]);
         await settle();
         await pick("table", "Subscriptions");
         expect(now()).toEqual(complete);
         await pick("table", "Copy");
         expect(now()).toEqual(complete);
      });

      it("should remember what was chosen in spite of a failed read", async () => {
         await render({ dateField: "Signup Date" }, BOUND);
         fixture.componentInstance.setTable("Copy");
         answer(true);
         fixture.componentInstance.setColumn("$(p)");
         await settle();
         await pick("table", "Subscriptions");
         expect(data.column).toBe("Amount");
         await pick("table", "Copy");
         expect(data.column).toBe("$(p)");
      });

      it("should do so for the trend's table", async () => {
         await render({ mode: "ROW", trend: "LINE", trendTable: "Subscriptions", trendDateField: "Loaded", trendMeasure: "Seats",
            trendAggregate: "Max" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         fixture.componentInstance.setTrendTable("MRR by Month");
         answer(true);
         expect([pane.card.trendDateField, pane.card.trendMeasure]).toEqual([null, null]);
         fixture.componentInstance.setTrendTable("Subscriptions");
         expect(pane.card).toMatchObject({ trendDateField: "Loaded", trendMeasure: "Seats", trendAggregate: "Max" });
         // as if it hadn't failed: neither name exists there, and nothing is guessed
         fixture.componentInstance.setTrendTable("MRR by Month");
         answer();
         expect(pane.card).toMatchObject({ trendDateField: null, trendMeasure: null, trendAggregate: "Max" });
      });

      it("should give a chosen column its usual aggregate", async () => {
         await render({}, BOUND);
         await pick("value", "Region");
         expect(data).toMatchObject({ column: "Region", columnType: "string", aggregate: "Count" });
         await pick("value", "Rate");
         expect(data.aggregate).toBe("none");
         expect(select("aggregate").disabled).toBe(true);
      });
   });

   describe("what is gone", () => {
      it("should keep a stored table and columns, marked, until the author chooses others", async () => {
         vi.spyOn(console, "error").mockImplementation(() => {});
         await render({ dateField: "Old Date", previousColumn: "x" }, { ...BOUND, column: "Old", with: "Old2" });
         expect(select("value").textContent).toContain(K + "missing)");
         expect(select("date-field").textContent).toContain(K + "missing)");
         expect([data.column, pane.card.dateField]).toEqual(["Old", "Old Date"]);
         expect(fixture.componentInstance.errors).toEqual({});

         await render({ mode: "ROW", previousColumn: "x", targetColumn: "y", trend: "LINE", trendTable: "Gone",
            trendDateField: "d", trendMeasure: "m" }, { table: "Dropped", column: "z", aggregate: "none" });

         for(const name of ["table", "value", "previous", "target-column", "trend-table", "trend-date", "trend-measure"]) {
            expect(select(name).textContent, name).toContain(K + "missing)");
         }

         await type("label", "New");
         expect(data).toMatchObject({ table: "Dropped", column: "z" });
         expect(pane.card).toMatchObject({ previousColumn: "x", targetColumn: "y", trendTable: "Gone", trendMeasure: "m" });
      });

      it("should not call a column missing when the columns couldn't be read", async () => {
         pane = newPane({ dateField: "Signup Date" });
         data = newData(BOUND);
         fixture = TestBed.createComponent(KpiCardPane);
         Object.entries({ pane, data, runtimeId: "rt" }).forEach(([key, value]) => fixture.componentRef.setInput(key, value));
         fixture.detectChanges();
         answer(true);
         await tick();
         fixture.detectChanges();

         expect(select("value").textContent.trim()).toBe("Amount");
         expect(select("date-field").textContent.trim()).toBe("Signup Date");
         expect(labelText("columns-failed")).toBe(T + "hint.columnsFailed)");
      });
   });

   describe("look", () => {
      it("should keep the stripes in one order, with their thickness once there is one", async () => {
         await render();
         expect(at("stripe-width").disabled).toBe(true);
         await check("stripe-RIGHT");
         await check("stripe-TOP");
         await check("stripe-LEFT");
         expect(pane.card.stripes).toEqual(["TOP", "LEFT", "RIGHT"]);
         expect(at("stripe-width").disabled).toBe(false);
         await check("stripe-TOP");
         expect(pane.card.stripes).toEqual(["LEFT", "RIGHT"]);
      });

      it("should keep the default accent as none, and take any other colour", async () => {
         await render({}, {}, { defaultAccent: "#4FA5FF" });
         const button: HTMLButtonElement = root().querySelector(".kpi-card-pane__default");
         expect(button.getAttribute("aria-pressed")).toBe("true");
         expect((button.querySelector(".kpi-card-pane__swatch") as HTMLElement).style.backgroundColor)
            .toBe("rgb(79, 165, 255)");
         fixture.componentInstance.setAccent("#112233");
         await settle();
         expect([pane.card.accent, button.getAttribute("aria-pressed")]).toEqual(["#112233", "false"]);
         button.click();
         expect(pane.card.accent).toBeNull();
      });

      it("should move the focus into the colour popup", async () => {
         await render();
         root().querySelector<HTMLElement>(".color-picker__trigger").click();
         await settle();
         expect(document.activeElement.id).toBe("color");
         document.querySelectorAll("fixed-dropdown").forEach(popup => popup.remove());
      });

      it("should offer a circle with an icon only, and a tint always", async () => {
         await render();
         expect([at("circle").disabled, at("tinted").disabled]).toEqual([true, false]);
         fixture.componentInstance.set("icon", "coin");
         await settle();
         await check("circle");
         await check("tinted");
         expect(pane.card).toMatchObject({ icon: "coin", iconCircle: true, tinted: true });
      });
   });

   describe("after Advanced", () => {
      const full: Partial<KpiCardModel> = { dateField: "Signup Date", comparison: "LAST_YEAR", target: "5", trend: "LINE" };

      it("should show a deleted piece as an unticked box that puts it back", async () => {
         await render(full, BOUND, { missing: ["direction", "trend"] });
         expect(at("piece-direction").checked).toBe(false);
         expect(root().querySelector(`label[for="${id("piece-direction")}"]`).textContent).toBe(K + "piece.direction)");
         await check("piece-direction");
         expect(pane.restored).toEqual(["direction"]);
         expect(at("piece-direction").checked).toBe(true);
         await check("piece-direction");
         expect(pane.restored).toEqual([]);
      });

      it("should put it back when its setting is switched off and on, and not before", async () => {
         await render(full, BOUND, { missing: ["direction", "trend"] });
         await check("piece-direction");
         await pick("trend", "_#(js:richTitle.trend.area)");
         expect(pane.restored).toEqual(["direction"]);
         await pick("trend", "_#(js:None)");
         expect(at("piece-trend")).toBeNull();
         await pick("trend", "_#(js:richTitle.trend.line)");
         expect(pane.restored).toEqual(["direction", "trend"]);
         await pick("comparison", "_#(js:None)");
         expect(pane.restored).toEqual(["trend"]);
      });

      it("should say which field would replace a text, and which one can't set the colours", async () => {
         await render(full, BOUND, { ownText: ["change", "label"], ownRules: ["target"] });
         expect(labelText("show-as-own")).toBe(T + "ownText)");
         expect(select("show-as").getAttribute("aria-describedby")).toBe(id("show-as-own"));
         expect(labelText("label-own")).toBe(T + "ownText)");
         expect(labelText("target-better-own")).toBe(T + "ownRules)");
         expect([at("unit-own"), at("compare-text-own"), at("target-show-own"), at("better-own")])
            .toEqual([null, null, null, null]);
         await pick("show-as", K + "both)");
         expect(at("show-as-own")).toBeNull();
      });

      it("should read the settings anew when they are replaced", async () => {
         await render({ target: "5" }, BOUND);
         pane.card = newCard({ target: "7000", label: "From Advanced" });
         await settle();
         expect(target().value).toBe("7,000");
         expect(at("label").value).toBe("From Advanced");
      });

      it("should drop the pieces put back when another layout is chosen, and the marks with it", async () => {
         await render(full, BOUND, { missing: ["direction", "trend"], ownText: ["change"] });
         await check("piece-direction");
         const tile = (layout: string) => root().querySelector<HTMLElement>(`[data-layout="${layout}"]`);
         tile("CENTRED").click();
         await settle();
         expect([pane.card.layout, pane.restored, pane.baseCard.layout]).toEqual(["CENTRED", [], "TREND_BESIDE"]);
         expect([at("piece-direction"), at("show-as-own")]).toEqual([null, null]);
         tile("TREND_BESIDE").click();
         await settle();
         expect([pane.card.layout, at("piece-direction").checked]).toEqual(["TREND_BESIDE", false]);
      });

      it("should not open with a wrong field, and tell when it could not be opened", async () => {
         await render({ stripes: ["TOP"] });
         fixture.componentInstance.setNumber("stripeWidth", null);
         await settle();
         expect(at("advanced").disabled).toBe(true);
         expect(at("advanced").getAttribute("aria-describedby").split(" ")).toContain(id("advanced-invalid"));
         expect(labelText("advanced-invalid")).toBe(T + "hint.advancedInvalid)");

         fixture.componentRef.setInput("advancedFailed", true);
         await settle();
         expect(root().querySelector(".kpi-card-pane__advanced [role=alert]").textContent).toBe(T + "advancedFailed)");
      });

      it("should not open on a card that is drawn as plain text, and say so", async () => {
         await render();
         const opened = vi.fn();
         fixture.componentInstance.openAdvanced.subscribe(opened);
         at("advanced").click();
         expect(opened).toHaveBeenCalledTimes(1);

         await render({}, {}, { marked: false });
         expect(at("advanced").disabled).toBe(true);
         expect(labelText("advanced-note")).toBe(K + "unmarked)");
         expect(at("label").disabled).toBe(false);
      });
   });

   describe("Esc", () => {
      const esc = (type: string) => {
         const event = new KeyboardEvent(type, { key: "Escape", bubbles: true, cancelable: true });
         document.activeElement.dispatchEvent(event);
         return event.defaultPrevented;
      };

      it("should close an open list and leave the dialog open", async () => {
         await render();
         const toggle: HTMLElement = root().querySelector(".type-toggle:not([disabled])");
         toggle.click();
         fixture.detectChanges();
         await tick();
         esc("keydown");
         // the dialog ignores a key up that was taken
         expect(esc("keyup")).toBe(true);
         expect(document.querySelector("fixed-dropdown")).toBeNull();
         expect(document.activeElement).toBe(toggle);

         esc("keydown");
         expect(esc("keyup")).toBe(false);
      });

      it("should leave the dialog open when it closes a window above", async () => {
         await render();
         modals.hasOpenModals = () => true;
         esc("keydown");
         modals.hasOpenModals = () => false;
         expect(esc("keyup")).toBe(true);
         esc("keydown");
         expect(esc("keyup")).toBe(false);
      });

      it("should not listen any longer when the pane is gone", async () => {
         await render();
         const removed = vi.spyOn(document, "removeEventListener");
         fixture.destroy();
         expect(removed.mock.calls.filter(call => call[2] === true).map(call => call[0]))
            .toEqual(expect.arrayContaining(["keydown", "keyup"]));
      });
   });

   describe("names", () => {
      async function namesOf(): Promise<string[]> {
         const controls = Array.from(root().querySelectorAll<HTMLElement>("input, button:not([tabindex='-1']), select"));
         return controls.map(control => {
            const by = control.getAttribute("aria-labelledby");
            const name = by ? by.split(" ").map(part => {
               const element = document.getElementById(part);
               expect(element, part).not.toBeNull();
               return element === control ? control.getAttribute("aria-label") ?? "" : element.textContent.trim();
            }).join(" ") : (control as HTMLInputElement).labels?.[0]?.textContent.trim() ||
               control.getAttribute("aria-label") || control.textContent.trim() || control.title;
            expect(name.trim(), control.outerHTML.substring(0, 200)).not.toBe("");
            return name.trim();
         });
      }

      it("should give every control a name of its own, in both sources", async () => {
         const rest: Partial<KpiCardModel> = { trend: "AREA", target: "5", stripes: ["TOP"], icon: "coin",
            thisPeriod: "DATE", date: "2026-01-01" };
         await render({ ...rest, dateField: "Signup Date", comparison: "LAST_N" }, { ...BOUND, magnitude: 1000, aggregate: "=x" },
            { missing: ["value", "direction", "target"] });
         const calculate = (await namesOf()).filter(name => !/Decrease|Increase/.test(name));
         expect(calculate.length).toBeGreaterThan(40);
         expect(calculate.filter((name, i) => calculate.indexOf(name) !== i && !/Select a Date|Formula Editor/.test(name)))
            .toEqual([]);

         await render({ ...rest, mode: "ROW", previousColumn: "MRR Before", trendTable: "MRR by Month" },
            { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         const row = (await namesOf()).filter(name => !/Decrease|Increase/.test(name));
         expect(row.length).toBeGreaterThan(30);
         expect(row.filter((name, i) => row.indexOf(name) !== i)).toEqual([]);
      });

      it("should have unique ids, and a control behind every label and description", async () => {
         await render({ dateField: "Signup Date", comparison: "LAST_N", count: 0, trend: "AREA", stripes: ["TOP"] }, BOUND);
         const ids = Array.from(root().querySelectorAll("[id]")).map(element => element.id);
         expect(ids.filter((name, i) => ids.indexOf(name) !== i)).toEqual([]);

         for(const label of Array.from(root().querySelectorAll("label[for]"))) {
            expect(document.getElementById(label.getAttribute("for")), label.outerHTML).not.toBeNull();
         }

         for(const element of Array.from(root().querySelectorAll("[aria-describedby]"))) {
            element.getAttribute("aria-describedby").split(" ").forEach(
               name => expect(document.getElementById(name), name).not.toBeNull());
         }
      });

      it("should tell a table's notes with its field", async () => {
         await render({ mode: "ROW", trend: "LINE" }, { table: "KPI Summary", column: "MRR Now", aggregate: "none" });
         expect(select("trend-table").getAttribute("aria-describedby")).toBe(id("trend-from"));
         fixture.componentInstance.setTrendTable("MRR by Month");
         fixture.componentInstance.setTable("Copy");
         answer(true);
         expect(select("trend-table").getAttribute("aria-describedby")).toBe(id("trend-failed") + " " + id("trend-from"));
         expect(select("table").getAttribute("aria-describedby")).toBe(id("columns-failed"));
      });

      it("should call the target as the card does", async () => {
         await render();
         expect(labelText("target-label")).toBe(T + "piece.target)");
      });

      it("should group its fields, and name the preview and the layouts", async () => {
         await render();
         expect(Array.from(root().querySelectorAll("fieldset > legend")).map(legend => legend.textContent))
            .toEqual(["_#(Data)", T + "compare)", T + "look)"]);
         expect(Array.from(root().querySelectorAll("section")).map(section => [
            document.getElementById(section.getAttribute("aria-labelledby")).textContent, section.lastElementChild.localName]))
            .toEqual([["_#(Preview)", "kpi-card-preview"], ["_#(Layout)", "kpi-card-layouts"]]);
      });
   });
});
