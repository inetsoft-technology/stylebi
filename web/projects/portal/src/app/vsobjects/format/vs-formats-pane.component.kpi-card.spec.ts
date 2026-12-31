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
import { TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of } from "rxjs";
import { TestUtils } from "../../common/test/test-utils";
import { DebounceService } from "../../widget/services/debounce.service";
import { FontService } from "../../widget/services/font.service";
import { ModelService } from "../../widget/services/model.service";
import { VSFormatsPane } from "./vs-formats-pane.component";

describe("VSFormatsPane of a KPI card", () => {
   const text = (extra: any = {}) => ({ objectType: "VSText", absoluteName: "Text1", ...extra });
   const card = () => text({ kpiCard: true, cardLook: {} });
   const ALL = ["_#(Alignment)", "_#(Wrap Text)", "_#(Presenter)"];

   function render(objects: any[]): { shown: string[], all: string[], pane: VSFormatsPane } {
      TestBed.resetTestingModule();
      TestBed.overrideComponent(VSFormatsPane, { set: { schemas: [NO_ERRORS_SCHEMA] } });
      TestBed.configureTestingModule({
         imports: [VSFormatsPane],
         providers: [
            { provide: ModelService, useValue: { getModel: () => of(null) } },
            { provide: FontService, useValue: { getAllFonts: () => of([]) } },
            { provide: DebounceService, useValue: { debounce: (_: string, fn: () => void) => fn(), cancel: () => {} } },
            { provide: NgbModal, useValue: {} }]
      });
      const fixture = TestBed.createComponent(VSFormatsPane);
      const objectFormat = { width: 100, height: 50, top: 0, left: 0 };
      fixture.componentRef.setInput("vsId", "rt");
      fixture.componentRef.setInput("focusedAssemblies", objects.map(object => ({ objectFormat, ...object })));
      fixture.componentRef.setInput("format", { ...TestUtils.createMockVSObjectFormatInfoModel(),
         align: { halign: "Right", valign: "Bottom" }, wrapText: true, presenter: "a.B", presenterLabel: "B" } as any);
      fixture.detectChanges();
      const all = Array.from(fixture.nativeElement.querySelectorAll("label"))
         .map((label: HTMLElement) => label.textContent.trim());
      return { shown: ALL.filter(name => all.includes(name)), all, pane: fixture.componentInstance };
   }

   afterEach(() => document.body.classList.remove("viz-shell"));

   for(const modern of [true, false]) {
      it("should hide what a drawn card can't use, and nothing else: modern shell " + modern, () => {
         document.body.classList.toggle("viz-shell", modern);
         const normal = render([text()]);
         expect(normal.shown).toEqual(ALL);
         expect(render([card()]).all).toEqual(normal.all.filter(name => !ALL.includes(name)));
         expect(render([card(), { ...card(), absoluteName: "Text2" }]).shown).toEqual([]);
         expect(render([text({ kpiCard: true })]).shown).toEqual(["_#(Alignment)", "_#(Wrap Text)"]);
         expect(render([card(), { ...text(), absoluteName: "Text2" }]).shown).toEqual(["_#(Alignment)", "_#(Wrap Text)"]);
         expect(render([]).pane.cardsOnly).toBe(false);
      });
   }

   it("should send the hidden values back as they are", () => {
      const { pane } = render([card()]);
      const sent: any[] = [];
      pane.onChangeFormat.subscribe((value: any) => sent.push(value));
      pane.updateFormat();

      expect(sent.length).toBe(1);
      expect(sent[0]).toMatchObject({ align: { halign: "Right", valign: "Bottom" }, wrapText: true, presenter: "a.B" });
   });
});
