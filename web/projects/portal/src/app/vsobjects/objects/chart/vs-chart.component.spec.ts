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

import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { Component, EventEmitter, NO_ERRORS_SCHEMA, Optional } from "@angular/core";
import { waitForAsync, TestBed } from "@angular/core/testing";
import { FormsModule } from "@angular/forms";
import { By } from "@angular/platform-browser";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { of as observableOf } from "rxjs";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { Dimension } from "../../../common/data/dimension";
import { Point } from "../../../common/data/point";
import { Rectangle } from "../../../common/data/rectangle";
import { DndService } from "../../../common/dnd/dnd.service";
import { FullScreenService } from "../../../common/services/full-screen.service";
import { TestUtils } from "../../../common/test/test-utils";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ChartService } from "../../../graph/services/chart.service";
import { ViewDataService } from "../../../viewer/services/view-data.service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { ModelService } from "../../../widget/services/model.service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import {
   ComposerToken,
   ContextProvider,
   EmbedToken,
   ViewerContextProviderFactory
} from "../../context-provider.service";
import { RichTextService } from "../../dialog/rich-text-dialog/rich-text.service";
import { VSChartModel } from "../../model/vs-chart-model";
import { ShowHyperlinkService } from "../../show-hyperlink.service";
import { VSTabService } from "../../util/vs-tab.service";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { MiniToolbar } from "../mini-toolbar/mini-toolbar.component";
import { VSChartService } from "./services/vs-chart.service";
import { VSChart } from "./vs-chart.component";

@Component({
   selector: "test-app",
   template: `<vs-chart [model]="mockObject">
              </vs-chart>
   `,
   standalone: true,
   imports: [VSChart]
})
class TestApp {
   mockObject: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
}

describe("VSChart Tests", () => {
   let chartService: any;
   let dialogService: any;
   let adhocFilterService: any;
   let richTextService: any;
   let viewDataService: any;
   let vSTabService: any;
   let fullscreenService: any;

   beforeEach(waitForAsync(() => {
      let modelService: any = { getModel: vi.fn() };
      let viewsheetClientService: any = { sendEvent: vi.fn() };
      viewsheetClientService.commands = observableOf([]);
      let dndService = {};
      let dataTipService = {
         showDataTip: vi.fn(),
         isDataTip: vi.fn(),
         isDataTipVisible: vi.fn(),
         isDataTipSource: vi.fn(),
         isFrozen: vi.fn(),
         hideDataTip: vi.fn(),
         scrolled: observableOf(null)
      };
      let dropdownService = {};
      let downloadService = { download: vi.fn() };
      chartService = {
         getXTitle: vi.fn(),
         getX2Title: vi.fn(),
         getYTitle: vi.fn(),
         getY2Title: vi.fn(),
         getXBottomAxis: vi.fn(),
         getXTopAxis: vi.fn(),
         getYLeftAxis: vi.fn(),
         getYRightAxis: vi.fn()
      };
      const scaleService = { getScale: vi.fn(), setScale: vi.fn() };
      scaleService.getScale.mockImplementation(() => observableOf(1));
      dialogService = { open: vi.fn() };
      adhocFilterService = {
         showFilter: vi.fn(),
         adhocFilterShowing: false
      };
      richTextService = {
         showAnnotationDialog: vi.fn()
      };
      vSTabService = {}

      TestBed.configureTestingModule({
         imports: [
            FormsModule,
            NgbModule,
            HttpClientTestingModule,
            TestApp,
            VSChart,
            MiniToolbar,
         ],
         
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            VSChartService,
            { provide: ModelService, useValue: modelService },
            { provide: ViewsheetClientService, useValue: viewsheetClientService },
            { provide: DndService, useValue: dndService },
            { provide: DataTipService, useValue: dataTipService },
            { provide: VSChartService, useValue: chartService },
            { provide: ChartService, useValue: chartService },
            { provide: FixedDropdownService, useValue: dropdownService },
            { provide: DownloadService, useValue: downloadService },
            {
               provide: ContextProvider,
               useFactory: ViewerContextProviderFactory,
               deps: [[new Optional(), ComposerToken], [new Optional(), EmbedToken]]
            },
            { provide: ScaleService, useValue: scaleService },
            PopComponentService,
            ShowHyperlinkService,
            { provide: DialogService, useValue: dialogService },
            { provide: AdhocFilterService, useValue: adhocFilterService },
            { provide: RichTextService, useValue: richTextService },
            { provide: ViewDataService, useValue: viewDataService },
            AppInfoService,
            VSTabService,
            { provide: FullScreenService, useValue: fullscreenService }
         ]
      });

      TestBed.compileComponents();
   }));

   // Bug #76703: cloneNode() (used to snapshot the chart so it stays visible while tiles
   // reload) does not preserve live scroll state, so every scrollable descendant in the
   // clone used to render at scrollLeft/Top 0 even when the real chart was scrolled --
   // making the whole plot visibly jump to the unscrolled position while the snapshot was
   // shown, then jump back once it cleared.
   it("should preserve scroll position of scrollable containers in the loading snapshot", () => {
      let fixture = TestBed.createComponent(VSChart);
      let chartComponent: any = fixture.componentInstance;

      const container = document.createElement("div");
      container.innerHTML = `<chart-area><div class="chart-plot-area-scroll-container"></div></chart-area>`;
      document.body.appendChild(container);

      try {
         const originalScrollEl =
            container.querySelector(".chart-plot-area-scroll-container") as HTMLElement;
         originalScrollEl.scrollLeft = 42;
         originalScrollEl.scrollTop = 17;

         chartComponent.chartContainer = { nativeElement: container };
         chartComponent.captureChartSnapshot();

         const clone = chartComponent.chartSnapshot as HTMLElement;
         const cloneScrollEl = clone.querySelector(".chart-plot-area-scroll-container") as HTMLElement;

         expect(cloneScrollEl.scrollLeft).toBe(42);
         expect(cloneScrollEl.scrollTop).toBe(17);

         chartComponent.clearChartSnapshot();
      }
      finally {
         document.body.removeChild(container);
      }
   });

   // Bug #85522: the max mode size is measured from the container, which is empty while the
   // composer pane holding the chart is hidden.
   it("should wait for a hidden container to be shown before loading a max mode chart", () => {
      const fixture = TestBed.createComponent(VSChart);
      const chart: any = fixture.componentInstance;
      const sendEvent = TestBed.inject(ViewsheetClientService).sendEvent as any;
      const container = document.createElement("div");
      const rects = vi.fn(() => [] as any);
      container.getClientRects = rects;
      document.body.appendChild(container);
      const maxSize = vi.spyOn(GuiTool, "getChartMaxModeSize")
         .mockReturnValue(new Dimension(800, 600));

      try {
         // only the request is under test, not the chart area it would render
         chart.detectChanges = vi.fn();
         chart.container = container;
         const model = TestUtils.createMockVSChartModel("Chart1");
         model.maxMode = true;
         chart.model = model;
         chart.ngAfterViewChecked();

         expect(sendEvent).not.toHaveBeenCalled();

         rects.mockReturnValue([{}]);
         chart.ngAfterViewChecked();
         chart.ngAfterViewChecked();

         expect(sendEvent).toHaveBeenCalledTimes(1);
      }
      finally {
         maxSize.mockRestore();
         document.body.removeChild(container);
      }
   });

   it("should open max mode only once a hidden container is shown", () => {
      const fixture = TestBed.createComponent(VSChart);
      const chart: any = fixture.componentInstance;
      const container = document.createElement("div");
      const rects = vi.fn(() => [] as any);
      container.getClientRects = rects;
      document.body.appendChild(container);

      try {
         chart.openMaxMode = vi.fn();
         chart.container = container;
         const model = TestUtils.createMockVSChartModel("Chart1");
         model.maxMode = true;
         chart._model = model;
         chart.ngOnInit();
         chart.ngAfterViewChecked();

         expect(chart.openMaxMode).not.toHaveBeenCalled();

         rects.mockReturnValue([{}]);
         chart.ngAfterViewChecked();
         chart.ngAfterViewChecked();

         expect(chart.openMaxMode).toHaveBeenCalledTimes(1);
      }
      finally {
         document.body.removeChild(container);
      }
   });

   // Bug #76631: the annotation overlay positions/hides chart data annotations using
   // model.annotationScrollLeft/Top, which are only ever written by onScroll() and must
   // survive the model setter replacing the whole model object on every server refresh.
   it("should restore the scroll offset onto a newly assigned model", () => {
      let fixture = TestBed.createComponent(VSChart);
      let chartComponent = fixture.componentInstance;

      // sheetMaxMode (with maxMode/dataTip both falsy) skips the CHART_AREAS_URI
      // round-trip in the model setter, keeping this test focused on the scroll
      // restoration logic instead of the full chart rendering pipeline.
      let firstModel: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      firstModel.sheetMaxMode = true;
      chartComponent.model = firstModel;

      chartComponent.onScroll(new Point(37, 52));

      let newModel: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      newModel.sheetMaxMode = true;
      expect(newModel.annotationScrollLeft).toBeUndefined();
      expect(newModel.annotationScrollTop).toBeUndefined();

      chartComponent.model = newModel;

      expect(newModel.annotationScrollLeft).toBe(37);
      expect(newModel.annotationScrollTop).toBe(52);
   });

   // OnPush: the sliders must draw when Resize Plot is picked, not at the next event inside the chart
   it("should draw the plot resizers as soon as Resize Plot is chosen", () => {
      let fixture = TestBed.createComponent(VSChart);
      let chartComponent: any = fixture.componentInstance;
      let model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.sheetMaxMode = true;
      chartComponent.model = model;
      let actions: any = { onAssemblyActionEvent: new EventEmitter<any>() };
      chartComponent.actions = actions;
      let detectChanges = vi.spyOn(chartComponent.changeDetectorRef, "detectChanges")
         .mockImplementation(() => {});

      actions.onAssemblyActionEvent.emit({ id: "chart resize-plot" });

      expect(model.showPlotResizers).toBe(true);
      expect(detectChanges).toHaveBeenCalled();
   });

   it.skip("should run callbacks for visible icons", () => {
      let fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.mockObject.axes.push({
         areaName: "axis",
         bounds: new Rectangle(0, 0, 0, 0),
         layoutBounds: new Rectangle(0, 0, 0, 0),
         tiles: [],
         regions: [],
         axisType: "",
         sortOp: "",
         axisOps: [],
         axisFields: [],
         axisSizes: [],
         secondary: false,
         sortField: "",
         drillLevels: []
      });
      fixture.detectChanges();

      let miniToolbar = fixture.debugElement.query(By.directive(MiniToolbar));
      let chartComponent = fixture.debugElement.query(By.directive(VSChart));
      let actions: AssemblyAction[]  = chartComponent.componentInstance.getActions();

      // Spy on getActions and stub out callback
      let getActionsSpy = vi.spyOn(chartComponent.componentInstance, "getActions")
         .mockImplementation(() => actions.map((action) => {
               action.action = vi.fn();
               return action;
         }));

      // Detect changes so getActions spy gets called
      fixture.detectChanges();

      // Click all buttons on the minitoolbar
      let buttons = miniToolbar.queryAll(By.css("i"));
      buttons.forEach((button) => {
         button.nativeElement.click();
      });

      // Check that the correct callbacks are called
      let chartActions: AssemblyAction[] = getActionsSpy.mock.results[getActionsSpy.mock.results.length - 1].value;
      chartActions
         .filter((action) => action.visible())
         .forEach((action) => {
            let iconClass = "." + action.icon();
            let iconElement = miniToolbar.query(By.css(iconClass));

            // Jasmine bug, can't use DebugElement directly in expect
            expect(iconElement != null).toBe(true);
            expect(action.action).toHaveBeenCalled();
      });
   });

   it.skip("should not run callbacks for invisible icons", () => {
      let fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.mockObject.axes.push({
         areaName: "axis",
         bounds: new Rectangle(0, 0, 0, 0),
         layoutBounds: new Rectangle(0, 0, 0, 0),
         tiles: [],
         regions: [],
         axisType: "",
         sortOp: "",
         axisOps: [],
         axisFields: [],
         axisSizes: [],
         secondary: false,
         sortField: "",
         drillLevels: []
      });
      fixture.detectChanges();

      let miniToolbar = fixture.debugElement.query(By.directive(MiniToolbar));
      let chartComponent = fixture.debugElement.query(By.directive(VSChart));
      let actions: AssemblyAction[]  = chartComponent.componentInstance.getActions();

      // Spy on getActions and stub out callback
      let getActionsSpy = vi.spyOn(chartComponent.componentInstance, "getActions")
         .mockImplementation(() => actions.map((action) => {
            action.action = vi.fn();
            return action;
         }));

      // Detect changes so getActions spy gets called
      fixture.detectChanges();

      // Click all buttons on the minitoolbar
      let buttons = miniToolbar.queryAll(By.css("i"));
      buttons.forEach((button) => {
         button.nativeElement.click();
      });

      // Check that the correct callbacks are called
      let chartActions: AssemblyAction[] = getActionsSpy.mock.results[getActionsSpy.mock.results.length - 1].value;
      chartActions
         .filter((action) => !action.visible())
         .forEach((action) => {
            let iconClass = "." + action.icon();
            let iconElement = miniToolbar.query(By.css(iconClass));

            // Jasmine bug, can't use DebugElement directly in expect
            expect(iconElement == null).toBe(true);
            expect(action.action).not.toHaveBeenCalled();
      });
   });

   // Bug #82566: the tooltip of a point of a chart with too many points is not in the chart
   // areas, it is requested from the server when the point is hovered.
   describe("tooltip of a point of a large chart", () => {
      const lazyRegion: any = { tipIdx: -1, tipKey: 12, rowIdx: 3, hyperlinks: null };

      function createChart(tipVersion: number = 7): any {
         const fixture = TestBed.createComponent(VSChart);
         const chart: any = fixture.componentInstance;
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.sheetMaxMode = true;
         model.tipVersion = tipVersion;
         model.lazyTips = true;
         chart.model = model;
         chart.viewsheetClient.runtimeId = "rid";
         chart.chartArea = { axisLoaded: vi.fn(), resetScrollPosition: vi.fn() };
         // the chart is not rendered here
         vi.spyOn(chart.changeDetectorRef, "detectChanges").mockImplementation(() => {});
         return chart;
      }

      function noRequest(): void {
         TestBed.inject(HttpTestingController).expectNone((r) => r.url == "../vschart/tooltip");
      }

      function request(): any {
         const http = TestBed.inject(HttpTestingController);
         return http.expectOne((r) => r.url == "../vschart/tooltip");
      }

      it("should request the tooltip of the key for the version of the chart areas", () => {
         const chart = createChart(7);
         let tip: string = undefined;
         chart.loadTooltip({ ...lazyRegion, tipSub: 2 }).subscribe((t: string) => tip = t);

         const req = request();
         expect(req.request.method).toBe("GET");
         expect(req.request.params.get("chartName")).toBe("Chart1");
         expect(req.request.params.get("version")).toBe("7");
         expect(req.request.params.get("tipKey")).toBe("12");
         expect(req.request.params.get("tipSub")).toBe("2");
         req.flush({ tip: "amount: 1", stale: false });

         expect(tip).toBe("amount: 1");
         noRequest();
      });

      it("should send -1 as the label index of a point", () => {
         const chart = createChart();
         chart.loadTooltip(lazyRegion).subscribe();

         const req = request();
         expect(req.request.params.get("tipSub")).toBe("-1");
         req.flush({ tip: "x" });
      });

      it("should emit null when there is no tooltip, or no key or version", () => {
         const chart = createChart();
         const tips: string[] = [];
         chart.loadTooltip(lazyRegion).subscribe((t: string) => tips.push(t));
         request().flush({ tip: null, stale: false });
         chart.loadTooltip({ ...lazyRegion, tipKey: undefined }).subscribe((t: string) => tips.push(t));
         chart.model.tipVersion = undefined;
         chart.loadTooltip(lazyRegion).subscribe((t: string) => tips.push(t));

         expect(tips).toEqual([null, null, null]);
         noRequest();
      });

      it("should emit null and not show an error when the request fails", () => {
         const chart = createChart();
         let tip: string = undefined;
         let failed = false;
         chart.loadTooltip(lazyRegion).subscribe((t: string) => tip = t, () => failed = true);

         request().flush("error", { status: 500, statusText: "Server Error" });

         expect(failed).toBe(false);
         expect(tip).toBeNull();
      });

      it("should request the chart areas again once when the graph was replaced", () => {
         const chart = createChart(7);
         const send = chart.viewsheetClient.sendEvent;
         send.mockClear();
         const tips: string[] = [];

         chart.loadTooltip(lazyRegion).subscribe((t: string) => tips.push(t));
         request().flush({ stale: true });
         expect(tips).toEqual([null]);
         expect(send).toHaveBeenCalledTimes(1);
         expect(send.mock.calls[0][0]).toBe("/events/vschart/areas");

         // the areas are on their way: another stale reply does not ask again
         chart.loadTooltip(lazyRegion).subscribe();
         request().flush({ stale: true });
         expect(send).toHaveBeenCalledTimes(1);
      });

      it("should ask again after the new chart areas arrived and the graph was replaced again", () => {
         const chart = createChart(7);
         const send = chart.viewsheetClient.sendEvent;
         send.mockClear();

         chart.loadTooltip(lazyRegion).subscribe();
         request().flush({ stale: true });
         expect(send).toHaveBeenCalledTimes(1);

         chart.processSetChartAreasCommand({
            axes: [], titles: [], legends: [], facets: [], plot: null, completed: false,
            tipVersion: 8, lazyTips: true
         });
         expect(chart.model.tipVersion).toBe(8);

         chart.loadTooltip(lazyRegion).subscribe();
         request().flush({ stale: true });
         expect(send).toHaveBeenCalledTimes(2);
      });

      it("should not ask for chart areas for a reply that is for an older version", () => {
         const chart = createChart(7);
         const send = chart.viewsheetClient.sendEvent;
         send.mockClear();

         chart.loadTooltip(lazyRegion).subscribe();
         // the chart areas of the next version arrive before the reply
         chart.model.tipVersion = 8;
         request().flush({ stale: true });

         expect(send).not.toHaveBeenCalled();
      });

      it("should stop asking after the number of retries when the graph keeps being replaced", () => {
         const chart = createChart(7);
         const send = chart.viewsheetClient.sendEvent;
         send.mockClear();

         for(let i = 0; i < 10; i++) {
            chart.loadTooltip(lazyRegion).subscribe();
            request().flush({ stale: true });
            // new chart areas arrive, but a tooltip request is stale again
            chart.tipRefreshPending = false;
         }

         expect(send.mock.calls.length).toBeLessThanOrEqual(5);
         expect(send.mock.calls.length).toBeGreaterThan(0);
      });

      it("should drop the version of the previous chart areas when the new ones have none", () => {
         const chart = createChart(7);

         chart.processSetChartAreasCommand({
            axes: [], titles: [], legends: [], facets: [], plot: null, completed: false
         });

         expect(chart.model.tipVersion).toBeUndefined();
         expect(chart.model.lazyTips).toBeUndefined();
      });

      describe("annotation dialog", () => {
         function select(chart: any, regions: any[]): void {
            chart.model.chartSelection = {
               chartObject: { areaName: "plot_area" }, regions: regions
            };
         }

         it("should prefill the dialog with the tooltip text requested for the selected point", () => {
            const chart = createChart();
            const dialog: any = { initialContent: "" };
            richTextService.showAnnotationDialog.mockReturnValue(observableOf(dialog));
            select(chart, [lazyRegion]);

            chart.showAnnotationDialog({} as MouseEvent);
            request().flush({ tip: "amount: 1\r\nprice: 2" });

            expect(dialog.initialContent).toBe("<p>amount: 1</p><p>price: 2</p>");
         });

         it("should leave the dialog empty, without an error, when there is no tooltip", () => {
            const chart = createChart();
            const dialog: any = { initialContent: "" };
            richTextService.showAnnotationDialog.mockReturnValue(observableOf(dialog));
            select(chart, [lazyRegion]);

            expect(() => chart.showAnnotationDialog({} as MouseEvent)).not.toThrow();
            request().flush({ tip: null });

            expect(dialog.initialContent).toBe("");
         });

         it("should not fail for a selected point that has neither a dictionary tooltip nor a key", () => {
            const chart = createChart();
            const dialog: any = { initialContent: "" };
            richTextService.showAnnotationDialog.mockReturnValue(observableOf(dialog));
            select(chart, [{ tipIdx: -1, rowIdx: 1 }]);

            expect(() => chart.showAnnotationDialog({} as MouseEvent)).not.toThrow();

            expect(dialog.initialContent).toBe("");
            noRequest();
         });

         it("should still use the string dictionary for a point that has a tooltip there", () => {
            const chart = createChart();
            chart.model.stringDictionary = ["", "amount:&nbsp;5"];
            const dialog: any = { initialContent: "" };
            richTextService.showAnnotationDialog.mockReturnValue(observableOf(dialog));
            select(chart, [{ tipIdx: 1, rowIdx: 1 }]);

            chart.showAnnotationDialog({} as MouseEvent);

            expect(dialog.initialContent).toBe("<p>amount:&nbsp;5</p>");
            noRequest();
         });

         it("should not change the order of the selected regions", () => {
            const chart = createChart();
            const dialog: any = { initialContent: "" };
            richTextService.showAnnotationDialog.mockReturnValue(observableOf(dialog));
            chart.model.stringDictionary = ["", "a", "b"];
            const regions = [{ tipIdx: 1, rowIdx: 1 }, { tipIdx: 2, rowIdx: 2 }];
            select(chart, regions);

            chart.showAnnotationDialog({} as MouseEvent);

            expect(regions.map(r => r.tipIdx)).toEqual([1, 2]);
            // the last selected region with a tooltip
            expect(dialog.initialContent).toBe("<p>b</p>");
         });
      });
   });

   // Regression coverage for the stylebi-side half of bug-75975: a consumer embedding
   // <inetsoft-chart> as a plain custom element (e.g. wiz) had no DOM event to learn when the
   // chart actually finished rendering, only a fixed client-side timeout. onChartLoaded is the
   // new @Output that makes clearChartLoading()'s existing "tiles have settled" signal (already
   // driving this component's own chartLoading/chartLoadingIcon state) observable from outside.
   //
   // clearChartLoading() calls this.detectChanges(), which forces a real
   // ChangeDetectorRef.detectChanges() - triggering the SAME broken template render every other
   // test in this suite is .skip'd for (VSDataTipDirective.ngOnInit needs a real Observable on
   // the stubbed dataTipService.scrolled, which isn't set up here). That gap is pre-existing and
   // orthogonal to onChartLoaded, so it's stubbed out here rather than fixing the whole suite's
   // template-rendering setup.
   it("emits onChartLoaded when clearChartLoading transitions loading to not-loading", () => {
      let fixture = TestBed.createComponent(VSChart);
      // Stub BEFORE setting .model: the model setter itself calls showChartLoading(), which
      // calls detectChanges() synchronously - this must be in place first or that earlier call
      // hits the same template-rendering gap.
      vi.spyOn(fixture.componentInstance as any, "detectChanges").mockImplementation(() => {});
      fixture.componentInstance.model = TestUtils.createMockVSChartModel("Chart1");
      let spy = vi.fn();
      fixture.componentInstance.onChartLoaded.subscribe(spy);

      fixture.componentInstance.chartLoading = true;
      fixture.componentInstance.clearChartLoading();

      expect(spy).toHaveBeenCalledTimes(1);
      expect(fixture.componentInstance.chartLoading).toBe(false);
   });

   it("does not emit onChartLoaded when clearChartLoading runs while already not loading", () => {
      let fixture = TestBed.createComponent(VSChart);
      // Stub BEFORE setting .model: the model setter itself calls showChartLoading(), which
      // calls detectChanges() synchronously - this must be in place first or that earlier call
      // hits the same template-rendering gap.
      vi.spyOn(fixture.componentInstance as any, "detectChanges").mockImplementation(() => {});
      fixture.componentInstance.model = TestUtils.createMockVSChartModel("Chart1");
      let spy = vi.fn();
      fixture.componentInstance.onChartLoaded.subscribe(spy);

      fixture.componentInstance.chartLoading = false;
      fixture.componentInstance.clearChartLoading();

      expect(spy).not.toHaveBeenCalled();
   });
});
