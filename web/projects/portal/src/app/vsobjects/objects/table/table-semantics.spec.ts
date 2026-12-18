/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

/**
 * #84551: a rendered plain table in the modern look is a named table with its real size and a
 * size summary; a rendered crosstab or freehand table is a named group with the summary and keeps
 * the page's own table semantics; Classic gets none of the new attributes.
 */
import { CommonModule } from "@angular/common";
import { HttpClient } from "@angular/common/http";
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA, Renderer2 } from "@angular/core";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { Router } from "@angular/router";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { of as observableOf, Subject } from "rxjs";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { Tool } from "../../../../../../shared/util/tool";
import { DndService } from "../../../common/dnd/dnd.service";
import { DropDownTestModule } from "../../../common/test/test-module";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ViewDataService } from "../../../viewer/services/view-data.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { InteractService } from "../../../widget/interact/interact.service";
import { DragService } from "../../../widget/services/drag.service";
import { ModelService } from "../../../widget/services/model.service";
import { DefaultScaleService } from "../../../widget/services/scale/default-scale-service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { ContextProvider } from "../../context-provider.service";
import { RichTextService } from "../../dialog/rich-text-dialog/rich-text.service";
import { ShowHyperlinkService } from "../../show-hyperlink.service";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { VSTabService } from "../../util/vs-tab.service";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { TimerService } from "../data-tip/timer.service";
import { VSTableCell } from "./vs-table-cell.component";
import { VSTable } from "./vs-table.component";
import { makeMockTableModel } from "./vs-table.component.test-helpers";

const NEW_ATTRS = "[aria-rowcount],[aria-colcount],[aria-describedby],[aria-rowindex]," +
   "[aria-colindex],[aria-rowspan],[aria-colspan],[data-roving],.visually-hidden";

describe("rendered table semantics (#84551)", () => {
   beforeEach(waitForAsync(() => {
      vi.spyOn(Tool, "formatCatalogString").mockImplementation(
         (fmt: string, args: any[]) => fmt.replace(/^_#\(js:(.*)\)$/, "$1")
            .replace(/\{(\d)\}/g, (_m, i) => String(args[Number(i)])));
      const client: any = { sendEvent: vi.fn(), commands: observableOf([]), runtimeId: "vs1_111" };
      const dataTip: any = { isDataTip: vi.fn(() => false), isDataTipSource: vi.fn(),
                             scrolled: new Subject<void>() };

      TestBed.configureTestingModule({
         imports: [CommonModule, FormsModule, ReactiveFormsModule, NgbModule, DropDownTestModule,
                   HttpClientTestingModule, VSTable, VSTableCell],
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            Renderer2, PopComponentService, CheckFormDataService, HttpClient,
            { provide: ViewsheetClientService, useValue: client },
            { provide: DndService, useValue: {} },
            { provide: DataTipService, useValue: dataTip },
            { provide: DownloadService, useValue: { download: vi.fn() } },
            { provide: ContextProvider, useValue: { viewer: true } },
            { provide: ViewDataService, useValue: {} },
            { provide: DebounceService, useValue: { debounce: vi.fn() } },
            { provide: ScaleService, useClass: DefaultScaleService },
            { provide: ModelService, useValue: { sendModel: vi.fn() } },
            ShowHyperlinkService,
            { provide: AdhocFilterService, useValue: { showFilter: vi.fn(), adhocFilterShowing: false } },
            { provide: Router, useValue: { navigate: vi.fn(), events: new Subject<any>() } },
            { provide: DragService, useValue: null },
            { provide: RichTextService, useValue: { showAnnotationDialog: vi.fn() } },
            { provide: VSTabService, useValue: { tabDeselected: observableOf(null) } },
            AppInfoService,
            { provide: InteractService, useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn(), setInteractableProperty: vi.fn() } },
            { provide: TimerService, useValue: { defer: vi.fn((fn) => fn()) } },
         ]
      });
      TestBed.compileComponents();
   }));

   afterEach(() => vi.restoreAllMocks());

   function render(vizModern: boolean, extra: any = {}): ComponentFixture<VSTable> {
      const fixture = TestBed.createComponent(VSTable);
      fixture.componentInstance.model = makeMockTableModel({
         vizModern, title: "Sales", titleVisible: true, rowCount: 11, colCount: 3,
         headerRowCount: 1, headerColCount: 0, ...extra
      } as any);
      fixture.detectChanges();
      return fixture;
   }

   it("names a modern table by its title and gives its real size and summary", () => {
      const el: HTMLElement = render(true).nativeElement;
      const table = el.querySelector(".table-container");

      expect(table.getAttribute("role")).toBe("table");
      expect(table.getAttribute("aria-label")).toBe("Sales");
      expect(table.getAttribute("aria-rowcount")).toBe("11");
      expect(table.getAttribute("aria-colcount")).toBe("3");
      const summary = el.querySelector("#" + table.getAttribute("aria-describedby"));
      expect(summary.textContent).toBe("Table, 10 rows, 3 columns");
      expect(summary.getAttribute("aria-hidden")).toBe("true");
      // the layout tables carry no semantics of their own
      el.querySelectorAll("table").forEach(t => expect(t.getAttribute("role")).toBe("presentation"));
   });

   it("says 1 row, 1 column and no rows in the summary", () => {
      const text = (rowCount: number, colCount: number) => {
         const el: HTMLElement = render(true, { rowCount, colCount }).nativeElement;
         return el.querySelector(".visually-hidden").textContent;
      };

      expect(text(2, 2)).toBe("Table, 1 row, 2 columns");
      expect(text(1, 1)).toBe("Table, no rows, 1 column");
      expect(text(1, 0)).toBe("Table, no rows, no columns");
      expect(text(1, 2)).toBe("Table, no rows, 2 columns");
   });

   it("gives Classic none of the new attributes", () => {
      const el: HTMLElement = render(false).nativeElement;
      const table = el.querySelector(".table-container");

      expect(el.querySelectorAll(NEW_ATTRS).length).toBe(0);
      expect(table.hasAttribute("role")).toBe(false);
      expect(table.hasAttribute("aria-label")).toBe(false);
      el.querySelectorAll("table, tr, td").forEach(e => expect(e.hasAttribute("role")).toBe(false));
   });
});
