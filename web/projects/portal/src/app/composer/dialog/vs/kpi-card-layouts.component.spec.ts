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
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../../common/util/component-tool";
import { KpiCardLayout, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { KpiCardLayouts } from "./kpi-card-layouts.component";
import { newPane } from "./kpi-card-test-model";

describe("KpiCardLayouts", () => {
   let fixture: ComponentFixture<KpiCardLayouts>;
   let pane: KpiCardPaneModel;
   let chosen: KpiCardLayout[];
   let answer: (button: any) => void;
   let dismiss: () => void;
   let ask: any;

   const tile = (layout: KpiCardLayout): HTMLButtonElement => fixture.nativeElement.querySelector(`[data-layout="${layout}"]`);
   const tick = () => new Promise(resolve => setTimeout(resolve));

   async function click(layout: KpiCardLayout): Promise<void> {
      tile(layout).click();
      await tick();
      fixture.detectChanges();
   }

   async function reply(button: string): Promise<void> {
      answer(button);
      await tick();
      fixture.detectChanges();
   }

   function render(extra: Partial<KpiCardPaneModel> = {}): void {
      pane = newPane({}, extra);
      chosen = [];
      fixture = TestBed.createComponent(KpiCardLayouts);
      fixture.componentRef.setInput("pane", pane);
      fixture.componentInstance.layoutChange.subscribe(layout => {
         chosen.push(layout);
         pane.card.layout = layout;
      });
      fixture.detectChanges();
   }

   beforeEach(() => {
      ask = vi.spyOn(ComponentTool, "showConfirmDialog").mockImplementation(() => new Promise((resolve, reject) => {
         answer = resolve;
         dismiss = () => reject("esc");
      }));
      TestBed.configureTestingModule({
         imports: [KpiCardLayouts], providers: [{ provide: NgbModal, useValue: {} }]
      });
   });

   afterEach(() => vi.restoreAllMocks());

   it("should offer four named layouts and tell which one is on", async () => {
      render();
      const tiles = Array.from(fixture.nativeElement.querySelectorAll("button") as NodeListOf<HTMLButtonElement>);
      expect(tiles.map(button => button.textContent.trim())).toEqual(
         ["trendBeside", "trendBelow", "changeBeside", "centred"].map(key => `_#(js:composer.vs.kpiCard.layout.${key})`));
      expect(tiles.map(button => button.getAttribute("aria-pressed"))).toEqual(["true", "false", "false", "false"]);
      expect(tiles.every(button => button.type === "button" &&
         button.querySelector(".kpi-card-layouts__picture").getAttribute("aria-hidden") === "true")).toBe(true);
      await click("CENTRED");
      expect(tiles.map(button => button.getAttribute("aria-pressed"))).toEqual(["false", "false", "false", "true"]);
   });

   it("should not ask when nothing was edited in Advanced, nor for the layout that is on", async () => {
      render();
      await click("TREND_BELOW");
      await click("TREND_BELOW");
      expect(chosen).toEqual(["TREND_BELOW"]);
      render({ edited: true });
      await click("TREND_BESIDE");
      expect(chosen).toEqual([]);
      expect(ask).not.toHaveBeenCalled();
   });

   it("should ask before an edited card is built anew, with Cancel as the default", async () => {
      render({ edited: true });
      await click("CENTRED");
      expect(ask.mock.calls[0][2]).toBe("_#(js:composer.vs.kpiCard.layoutConfirm)");
      expect(ask.mock.calls[0][6]).toEqual({ focusSymbol: "cancel" });
      expect(chosen).toEqual([]);
      await reply("ok");
      expect(chosen).toEqual(["CENTRED"]);
   });

   it("should leave the layout after Cancel and Esc, and ask again the next time", async () => {
      render({ edited: true });
      await click("CENTRED");
      await reply("cancel");
      await click("CENTRED");
      dismiss();
      await tick();
      expect(tile("TREND_BESIDE").getAttribute("aria-pressed")).toBe("true");
      await click("TREND_BELOW");
      expect(ask).toHaveBeenCalledTimes(3);
      expect(chosen).toEqual([]);
   });

   it("should ask once for a double click", async () => {
      render({ edited: true });
      tile("CENTRED").click();
      tile("CENTRED").click();
      tile("TREND_BELOW").click();
      await reply("ok");
      expect(ask).toHaveBeenCalledTimes(1);
      expect(chosen).toEqual(["CENTRED"]);
   });

   it("should not ask for a third layout, nor on the way back to the edits", async () => {
      render({ edited: true });
      await click("CENTRED");
      await reply("ok");
      await click("TREND_BELOW");
      await click("TREND_BESIDE");
      expect(chosen).toEqual(["CENTRED", "TREND_BELOW", "TREND_BESIDE"]);
      expect(ask).toHaveBeenCalledTimes(1);
      // the edits are back, so they can be lost again
      await click("CENTRED");
      expect(ask).toHaveBeenCalledTimes(2);
   });
});
