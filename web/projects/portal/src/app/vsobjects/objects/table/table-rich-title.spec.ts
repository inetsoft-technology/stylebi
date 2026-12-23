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
import { CommonModule } from "@angular/common";
import { HttpClient } from "@angular/common/http";
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA, Renderer2, SimpleChange, Type } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { Router } from "@angular/router";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { NEVER, Subject, Subscription } from "rxjs";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { DndService } from "../../../common/dnd/dnd.service";
import { DropDownTestModule } from "../../../common/test/test-module";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ViewDataService } from "../../../viewer/services/view-data.service";
import { InteractService } from "../../../widget/interact/interact.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { DragService } from "../../../widget/services/drag.service";
import { ModelService } from "../../../widget/services/model.service";
import { DefaultScaleService } from "../../../widget/services/scale/default-scale-service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import {
   BindingContextProviderFactory, ComposerContextProviderFactory, ContextProvider,
   ViewerContextProviderFactory, VSWizardPreviewContextProviderFactory
} from "../../context-provider.service";
import { ViewsheetInfo } from "../../data/viewsheet-info";
import { RichTextService } from "../../dialog/rich-text-dialog/rich-text.service";
import { FocusObjectEventModel } from "../../model/focus-object-event-model";
import { ShowHyperlinkService } from "../../show-hyperlink.service";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { VSTabService } from "../../util/vs-tab.service";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { TimerService } from "../data-tip/timer.service";
import { NavigationKeys } from "../navigation-keys";
import { VSCalcTable } from "./vs-calctable.component";
import {
   createCalcTableComponent, makeCalcTableLoadCommand, makeMockCalcTableModel
} from "./vs-calctable.component.test-helpers";
import { VSCrosstab } from "./vs-crosstab.component";
import {
   createCrosstabComponent, makeLoadTableDataCommand as makeCrosstabLoadCommand,
   makeMockCrosstabModel
} from "./vs-crosstab.component.test-helpers";
import { VSTable } from "./vs-table.component";
import {
   createTableComponent, makeLoadTableDataCommand, makeMockTableModel
} from "./vs-table.component.test-helpers";

const PLAIN = 20;
const LANE = 60;
const HEADER = 20;
const PADDING = { top: 12, left: 10, bottom: 14, right: 6 };
const BODY = 200 - 12 - 14;

const info = (x: number): any => ({
   text: "", x, top: 0, width: 14, height: 14, ascent: 11, cssFont: "", color: "#111",
   kind: "symbol", path: "M0 0", tooltip: "About " + x
});

const rich = (offsetY = 4, infos = 0): any => ({
   width: 284, columnWidths: [284], rowHeights: [24, 20], columnGap: 0, rowGap: 0,
   contentHeight: 52, laneHeight: LANE, offsetY,
   cells: [{ row: 0, col: 0, rowSpan: 1, colSpan: 1, x: 0, y: 0, width: 284, height: 24, radius: 0,
             boxX: 0, boxY: 0, boxWidth: 0, boxHeight: 0,
             lines: [{ x: 0, top: 0, width: 284, height: 24, ascent: 11,
                       runs: Array.from({ length: infos }, (_, i) => info(i * 40)) }] }]
});

interface Kind {
   name: string;
   type: Type<any>;
   prefix: string;
   model: (o: any) => any;
   create: (o: any) => any;
   load: (o: any) => any;
   wrapper: string;
   body: string;
}

const KINDS: Kind[] = [
   { name: "table", type: VSTable, prefix: "table", model: makeMockTableModel,
     create: createTableComponent, load: makeLoadTableDataCommand,
     wrapper: ".vstable-wrapper", body: ".vstable-wrapper > .table-wrapper" },
   { name: "crosstab", type: VSCrosstab, prefix: "crosstab", model: makeMockCrosstabModel,
     create: createCrosstabComponent, load: makeCrosstabLoadCommand,
     wrapper: ".table-wrapper", body: ".left-bottom-table" },
   { name: "freehand table", type: VSCalcTable, prefix: "calc-table", model: makeMockCalcTableModel,
     create: createCalcTableComponent, load: makeCalcTableLoadCommand,
     wrapper: ".table-wrapper", body: null }
];

const viewer = () => ViewerContextProviderFactory(false);

// one size for all three kinds
function overrides(kind: Kind, title: any, extra: any = {}): any {
   const base = kind.model({});
   const { titleFormat, objectFormat, ...rest } = extra;
   return {
      vizModern: true, padding: PADDING, title: "Sales", titleVisible: true, visible: true,
      enabled: true, rowCount: 200, headerRowPositions: [0, HEADER], scrollHeight: 199 * 18,
      objectFormat: { ...base.objectFormat, width: 300, height: 200, top: 50, left: 10,
                      ...objectFormat },
      titleFormat: { ...base.titleFormat, height: title ? LANE : PLAIN, ...titleFormat },
      ...(title ? { richTitle: title, richTitleSpoken: "Sales is up" } : {}),
      ...rest
   };
}

// a load command that leaves the model's sizes as overrides() set them
const rows = (kind: Kind, extra: any = {}): any => kind.load({
   rowCount: 200, headerRowPositions: [0, HEADER], scrollHeight: 199 * 18, ...extra
});

afterEach(() => vi.restoreAllMocks());

describe.each(KINDS)("rich title on a rendered $name", (kind) => {
   function render(context: ContextProvider, model: any, inputs: any = {},
                   loaded: any = {}): ComponentFixture<any>
   {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
         imports: [CommonModule, NgbModule, DropDownTestModule, HttpClientTestingModule, kind.type],
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            Renderer2, PopComponentService, CheckFormDataService, HttpClient, ShowHyperlinkService,
            AppInfoService,
            { provide: ViewsheetClientService,
              useValue: { sendEvent: vi.fn(), commands: NEVER, runtimeId: "vs1" } },
            { provide: DndService, useValue: {} },
            { provide: DialogService, useValue: {} },
            { provide: DataTipService,
              useValue: { isDataTip: () => false, isDataTipVisible: () => false,
                          isDataTipSource: () => false, scrolled: new Subject<void>() } },
            { provide: DownloadService, useValue: {} },
            { provide: ContextProvider, useValue: context },
            { provide: ViewDataService, useValue: {} },
            { provide: DebounceService, useValue: { debounce: vi.fn(), cancel: vi.fn() } },
            { provide: ScaleService, useClass: DefaultScaleService },
            { provide: ModelService, useValue: {} },
            { provide: AdhocFilterService, useValue: { adhocFilterShowing: false } },
            { provide: Router, useValue: { events: NEVER } },
            { provide: DragService, useValue: null },
            { provide: RichTextService, useValue: {} },
            { provide: VSTabService, useValue: { tabDeselected: NEVER } },
            { provide: InteractService,
              useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn(),
                          setInteractableProperty: vi.fn() } },
            { provide: TimerService, useValue: { defer: (fn: any) => fn() } }
         ]
      });
      const fixture = TestBed.createComponent(kind.type);
      fixture.componentRef.setInput("vsInfo", new ViewsheetInfo([], null, false, "vs1"));

      for(const name of Object.keys(inputs)) {
         fixture.componentRef.setInput(name, inputs[name]);
      }

      fixture.componentRef.setInput("model", kind.model(model));
      // also checks that a second pass changes nothing
      fixture.detectChanges();
      fixture.componentInstance.processLoadTableDataCommand0(rows(kind, loaded));
      fixture.detectChanges();
      return fixture;
   }

   const el = (fixture: ComponentFixture<any>, selector: string): HTMLElement =>
      fixture.nativeElement.querySelector(selector);

   // every element below or around the title, with its inline box
   function boxes(fixture: ComponentFixture<any>): string[] {
      return Array.from(fixture.nativeElement.querySelectorAll("*"))
         .filter((e: any) => !e.closest("vs-title"))
         .map((e: any) => `${e.tagName}.${e.className} ${e.style.cssText}`);
   }

   it("starts the header, the body and the scroll bar at the lane's lower edge", () => {
      const plain = render(viewer(), overrides(kind, null));
      const wrapper0 = parseFloat(el(plain, kind.wrapper).style.top);
      const bar0 = parseFloat(el(plain, ".vertical-scroll-wrapper").style.top);
      const table = render(viewer(), overrides(kind, rich()));
      const wrapper = el(table, kind.wrapper);
      const bar = el(table, ".vertical-scroll-wrapper");

      expect(el(table, "vs-title .vs-title").style.height).toBe(LANE + "px");
      // the grid shares the lane's last pixel
      expect(wrapper.style.top).toBe(LANE - 1 + "px");
      expect(parseFloat(wrapper.style.top) - wrapper0).toBe(LANE - PLAIN);
      expect(wrapper.style.height).toBe(BODY - LANE + 1 + "px");
      expect(bar.style.top).toBe(LANE + HEADER + "px");
      expect(parseFloat(bar.style.top) - bar0).toBe(LANE - PLAIN);
      expect(bar.style.height).toBe(BODY - LANE - HEADER + "px");

      if(kind.body) {
         expect(el(table, kind.body).style.height).toBe(BODY - LANE + 1 - HEADER + "px");
      }
   });

   it("keeps the table's own size and place", () => {
      const at = (f: ComponentFixture<any>) => {
         const s = el(f, ".table-container").style;
         return [s.left, s.top, s.width, s.height];
      };

      expect(at(render(viewer(), overrides(kind, rich())))).toEqual(["10px", "50px", "300px", "200px"]);
      expect(at(render(viewer(), overrides(kind, null)))).toEqual(["10px", "50px", "300px", "200px"]);
   });

   it("places everything around the title as a plain title of the same height does", () => {
      for(const context of [viewer(), ComposerContextProviderFactory(),
                            VSWizardPreviewContextProviderFactory(),
                            ViewerContextProviderFactory(true)])
      {
         const extra = { titleFormat: { height: LANE } };
         const twin = boxes(render(context, overrides(kind, null, extra)));
         expect(twin.length).toBeGreaterThan(10);
         expect(boxes(render(context, overrides(kind, rich(), extra)))).toEqual(twin);
      }
   });

   it("draws the rich title, raised by no more than its room above", () => {
      const margin = (offsetY: number) =>
         el(render(viewer(), overrides(kind, rich(offsetY))), "vs-rich-title").style.marginTop;

      expect(margin(4)).toBe("-4px");
      expect(margin(20)).toBe("-6px");
      expect(margin(0)).toBe("");
      expect(el(render(viewer(), overrides(kind, null)), "vs-rich-title")).toBeNull();
   });

   it("names the table by the title's sentence", () => {
      const label = (title: any, extra: any = {}) =>
         el(render(viewer(), overrides(kind, title, extra)), ".table-container")
            .getAttribute("aria-label");

      expect(label(rich())).toBe("Sales is up");
      expect(label(rich(), { richTitleSpoken: undefined })).toBe("Sales");
      expect(label(null)).toBe("Sales");
   });

   it("adds the taller lane to a shrunk card and draws no scroll range", () => {
      const card = (title: any) => {
         const extra = { shrink: true, scrollHeight: 36 };
         const table = render(viewer(), overrides(kind, title, extra), {}, extra);
         return [parseFloat(el(table, ".table-container").style.height),
                 parseFloat(el(table, ".vertical-scroll-wrapper").style.height)];
      };

      const chrome = PADDING.top + PADDING.bottom + HEADER;
      expect(card(null)).toEqual([chrome + PLAIN + 36, 36]);
      expect(card(rich())).toEqual([chrome + LANE + 36, 36]);
   });

   it("starts the body under the lane at the enlarged size", () => {
      const model = overrides(kind, rich(), {
         maxMode: true, maxModeOriginalWidth: 900, objectFormat: { width: 900, height: 700 }
      });
      const table = render(viewer(), model);

      expect(el(table, ".table-container").style.height).toBe("700px");
      expect(el(table, kind.wrapper).style.top).toBe(LANE - 1 + "px");
      expect(el(table, ".vertical-scroll-wrapper").style.height)
         .toBe(700 - PADDING.top - PADDING.bottom - LANE - HEADER + "px");
   });

   it("gives a hidden title no room in the viewer", () => {
      const table = render(viewer(), overrides(kind, null, { titleVisible: false }));

      expect(el(table, "vs-title")).toBeNull();
      expect(el(table, kind.wrapper).style.top).toBe("0px");
      expect(el(table, ".vertical-scroll-wrapper").style.top).toBe(HEADER + "px");
   });

   it("keeps every box inside a card the lane fills", () => {
      const model = overrides(kind, rich(0), { titleFormat: { height: BODY } });
      const table = render(viewer(), model);

      expect(el(table, "vs-title .vs-title").style.height).toBe(BODY + "px");
      expect(el(table, kind.wrapper).style.height).toBe("0px");
      expect(el(table, ".vertical-scroll-wrapper").style.height).toBe("0px");
      expect(table.componentInstance.tableDataWrapperHeight).toBe(0);
      expect(el(table, ".table-container").style.height).toBe("200px");

      if(kind.body) {
         expect(el(table, kind.body).style.height).toBe("0px");
      }

      const comp = table.componentInstance;
      comp.emptyResult = true;
      comp.model.sourceType = 0;
      expect(comp.showEmptyState).toBe(false);
      comp.model.titleFormat = { ...comp.model.titleFormat, height: LANE };
      expect(comp.showEmptyState).toBe(true);
   });

   it("leaves less than a header row without a negative height", () => {
      const model = overrides(kind, rich(0), { titleFormat: { height: BODY - 5 } });
      const table = render(viewer(), model);

      expect(el(table, kind.wrapper).style.height).toBe("6px");
      expect(table.componentInstance.tableDataWrapperHeight).toBe(0);

      if(kind.body) {
         expect(el(table, kind.body).style.height).toBe("0px");
      }
   });

   it("steps through the info buttons by Tab and lets go of focus", () => {
      const keys = new Subject<FocusObjectEventModel>();
      const model = overrides(kind, rich(4, 2));
      const table = render(viewer(), model, { keyNavigation: keys });
      const name = table.componentInstance.model.absoluteName;
      const root = document.createElement("div");
      root.className = "viewer-root";
      root.tabIndex = 0;
      root.appendChild(table.nativeElement);
      document.body.appendChild(root);

      try {
         const buttons = table.nativeElement.querySelectorAll("button.rich-title-info");
         expect(buttons.length).toBe(2);

         keys.next({ focused: <any> { absoluteName: name }, key: NavigationKeys.TAB, index: 0 });
         expect(document.activeElement).toBe(buttons[0]);
         keys.next({ focused: <any> { absoluteName: name }, key: NavigationKeys.TAB, index: 1 });
         expect(document.activeElement).toBe(buttons[1]);
         keys.next({ focused: <any> { absoluteName: "List1" }, key: NavigationKeys.TAB, index: -1 });
         expect(document.activeElement).toBe(root);
         expect(keys.observed).toBe(true);

         table.destroy();
         expect(keys.observed).toBe(false);
      }
      finally {
         document.body.removeChild(root);
      }
   });

   it("asks for the dialog on a double click in the composer only", () => {
      const ids = (context: ContextProvider) => {
         const actions = { onAssemblyActionEvent: new Subject<any>() };
         (actions.onAssemblyActionEvent as any).emit =
            (e: any) => actions.onAssemblyActionEvent.next(e);
         const events: any[] = [];
         actions.onAssemblyActionEvent.subscribe(e => events.push(e));
         const table = render(context, overrides(kind, rich()), { actions });
         el(table, "vs-title .title-content")
            .dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
         events.forEach(e => expect(e.model).toBe(table.componentInstance.model));
         return events.map(e => e.id);
      };

      expect(ids(ComposerContextProviderFactory())).toEqual([kind.prefix + " rich-title"]);
      expect(ids(viewer())).toEqual([]);
   });

   it("opens the dialog, not the text input, for a hidden rich title", () => {
      const open = (extra: any) => {
         const actions = { onAssemblyActionEvent: { emit: vi.fn(), subscribe: vi.fn(() => new Subscription()) } };
         const table = render(ComposerContextProviderFactory(),
            overrides(kind, null, { titleVisible: false, ...extra }), { actions });
         el(table, "vs-title .title-content")
            .dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
         table.detectChanges();
         return [actions.onAssemblyActionEvent.emit.mock.calls.map((c: any[]) => c[0].id),
                 !!el(table, "vs-title input")];
      };

      expect(open({ richTitleHidden: true })).toEqual([[kind.prefix + " rich-title"], false]);
      // a plain title, or a classic table's rich one
      expect(open({})).toEqual([[], true]);
   });

   it("does nothing without actions", () => {
      const table = render(ComposerContextProviderFactory(), overrides(kind, rich()));
      expect(() => table.componentInstance.openRichTitle()).not.toThrow();
   });

   it("draws a new title from the load command in the same pass", () => {
      const table = render(viewer(), overrides(kind, rich(), { shrink: true }));
      const comp = table.componentInstance;
      const title = rich(2, 1);
      comp.processLoadTableDataCommand0(rows(kind, { richTitle: title, titleHeight: 80 }));
      table.detectChanges();

      expect(el(table, "vs-title .vs-title").style.height).toBe("80px");
      expect(el(table, "button.rich-title-info")).not.toBeNull();
      expect(el(table, kind.wrapper).style.top).toBe("79px");
   });
});

describe.each(KINDS)("rich title height and rows of a $name", (kind) => {
   const DEBOUNCE = { debounce: vi.fn(), cancel: vi.fn() };
   beforeEach(() => {
      DEBOUNCE.debounce.mockReset();
      DEBOUNCE.cancel.mockReset();
   });

   function create(title: any, extra: any = {}): any {
      const ctx = kind.create({ debounceService: DEBOUNCE, model: overrides(kind, title, extra) });
      const comp = ctx.comp;
      comp.cells = Object.assign([], { changes: NEVER });

      for(const name of ["verticalScrollWrapper", "horizontalScrollWrapper"]) {
         const wrapper = document.createElement("div");
         wrapper.appendChild(document.createElement("div"));
         comp[name] = { nativeElement: wrapper };
      }

      // the first pass takes the lane as it is
      comp.ngOnChanges(null);
      return comp;
   }

   function refresh(comp: any, title: any, extra: any = {}): void {
      const old = comp.model;
      comp.model = kind.model(overrides(kind, title, extra));
      comp.ngOnChanges({ model: new SimpleChange(old, comp.model, false) });
   }

   const reloads = () => DEBOUNCE.debounce.mock.calls
      .filter((c: any[]) => String(c[0]).endsWith("_updateData")).length;

   // rows that fill the body under a 60px lane and not one more
   const rowsUnder = (comp: any) => {
      comp.updateLayout(false);
      return comp.lastVisibleRow + 1;
   };

   it("asks once for the rows a shorter title uncovers", () => {
      const comp = create(rich());
      comp.loadedRows = { start: 0, end: rowsUnder(comp) };
      DEBOUNCE.debounce.mockClear();

      refresh(comp, rich(), { titleFormat: { height: LANE } });
      expect(reloads()).toBe(0);

      refresh(comp, rich(), { titleFormat: { height: PLAIN } });
      expect(reloads()).toBe(1);

      refresh(comp, rich(), { titleFormat: { height: PLAIN } });
      expect(reloads()).toBe(1);

      refresh(comp, rich(), { titleFormat: { height: LANE } });
      expect(reloads()).toBe(1);
   });

   it("asks when a rich title turns into a shorter plain one", () => {
      const comp = create(rich());
      comp.loadedRows = { start: 0, end: rowsUnder(comp) };
      DEBOUNCE.debounce.mockClear();

      refresh(comp, null);
      expect(reloads()).toBe(1);
   });

   it("asks for nothing when the rows are there", () => {
      const comp = create(rich());
      comp.loadedRows = { start: 0, end: 200 };

      refresh(comp, rich(), { titleFormat: { height: PLAIN } });
      expect(reloads()).toBe(0);
   });

   it("never asks for a plain title", () => {
      const comp = create(null, { titleFormat: { height: LANE } });
      comp.loadedRows = { start: 0, end: rowsUnder(comp) };
      DEBOUNCE.debounce.mockClear();

      refresh(comp, null, { titleFormat: { height: PLAIN } });
      expect(reloads()).toBe(0);
   });

   it("takes the command's title before it lays the table out", () => {
      const comp = create(rich(), { shrink: true });
      const seen: number[] = [];
      const updateLayout = comp.updateLayout.bind(comp);
      comp.updateLayout = (load: boolean) => {
         seen.push(comp.model.titleFormat.height);
         updateLayout(load);
      };
      const format = comp.model.titleFormat;
      const title = rich(1);

      comp.processLoadTableDataCommand0(rows(kind, { richTitle: title, titleHeight: 80 }));

      expect(seen).toEqual([80]);
      expect(comp.model.richTitle).toBe(title);
      expect(comp.model.richTitleSpoken).toBe("Sales is up");
      expect(comp.tableHeight).toBe(BODY - HEADER - 80);
      // a new object, so the title is checked
      expect(comp.model.titleFormat).not.toBe(format);
      expect(format.height).toBe(LANE);

      // the same lane in the next model is no change
      comp.loadedRows = { start: 0, end: rowsUnder(comp) };
      DEBOUNCE.debounce.mockClear();
      refresh(comp, title, { shrink: true, titleFormat: { height: 80 } });
      expect(reloads()).toBe(0);
   });

   it("asks once when the command's shorter title leaves rows missing", () => {
      const comp = create(rich(), { shrink: true });
      const command = () => rows(kind, { richTitle: rich(), titleHeight: PLAIN });
      comp.processLoadTableDataCommand0(command());
      expect(reloads()).toBe(1);

      // the answer still short of rows does not ask again
      comp.processLoadTableDataCommand0(command());
      expect(reloads()).toBe(1);
   });

   it("keeps title and height when the command has none", () => {
      const comp = create(rich());
      const { richTitle, titleFormat } = comp.model;
      comp.processLoadTableDataCommand0(rows(kind));

      expect(comp.model.richTitle).toBe(richTitle);
      expect(comp.model.titleFormat).toBe(titleFormat);
   });

   it("ignores a late command's title once the table is enlarged or not shrunk", () => {
      for(const extra of [{ shrink: true, maxMode: true }, { shrink: false }]) {
         const comp = create(rich(), extra);
         const { richTitle, titleFormat } = comp.model;
         comp.processLoadTableDataCommand0(rows(kind, { richTitle: rich(1), titleHeight: 80 }));

         expect(comp.model.richTitle).toBe(richTitle);
         expect(comp.model.titleFormat).toBe(titleFormat);
      }
   });

   it("does not bring a rich title back onto a plain model", () => {
      const comp = create(null);
      const format = comp.model.titleFormat;
      comp.processLoadTableDataCommand0(rows(kind, { richTitle: rich(), titleHeight: LANE }));

      expect(comp.model.richTitle).toBeUndefined();
      expect(comp.model.titleFormat).toBe(format);
   });
});

describe("rich title outside the lane", () => {
   const composer = {
      viewer: false, preview: false, binding: false, composer: true,
      vsWizard: false, vsWizardPreview: false, embedAssembly: false
   };
   const over = (comp: any, binding = false) => {
      comp.isBinding = binding;
      comp.drawDropRect({ clientX: 50, clientY: 5, currentTarget: document.createElement("div") }, 0);
   };

   it("starts a table's drop area under the lane", () => {
      const comp: any = createTableComponent(
         { contextProvider: composer, model: overrides(KINDS[0], rich()) }).comp;
      over(comp);

      expect(comp.dropRect.top).toBe(LANE);
      expect(comp.dropRect.height).toBe(BODY - LANE);

      over(comp, true);
      expect(comp.dropRect.top).toBe(0);
      expect(comp.dropRect.height).toBe(BODY);
   });

   it("subtracts no rich lane from a crosstab in the binding pane, which draws none", () => {
      const heights = (title: any) => [BindingContextProviderFactory(true),
                                       ComposerContextProviderFactory(),
                                       VSWizardPreviewContextProviderFactory()]
         .map(contextProvider => createCrosstabComponent(
            { contextProvider, model: overrides(KINDS[1], title) }).comp.tableHeight);

      expect(heights(rich())).toEqual([BODY - HEADER, BODY - HEADER - LANE, BODY - HEADER - LANE]);
      // a plain title as before
      expect(heights(null)).toEqual([BODY - HEADER - PLAIN, BODY - HEADER - PLAIN, BODY - HEADER - PLAIN]);
   });

   it("lets a crosstab fill the binding pane's body", () => {
      const comp = createCrosstabComponent({
         contextProvider: BindingContextProviderFactory(true),
         model: overrides(KINDS[1], rich())
      }).comp;

      expect(comp.tableWrapperTop).toBe(0);
      expect(comp.tableWrapperHeight).toBe(BODY);
      expect(comp.getLBTableHeight(comp.getObjectHeight())).toBe(BODY - comp.rtTableHeight);
   });
});
