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
import { of as observableOf, Subject } from "rxjs";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { Point } from "../../../common/data/point";
import { Dimension } from "../../../common/data/dimension";
import { Rectangle } from "../../../common/data/rectangle";
import { DndService } from "../../../common/dnd/dnd.service";
import { FullScreenService } from "../../../common/services/full-screen.service";
import { TestUtils } from "../../../common/test/test-utils";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ChartService } from "../../../graph/services/chart.service";
import { InteractService } from "../../../widget/interact/interact.service";
import { ViewDataService } from "../../../viewer/services/view-data.service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { ModelService } from "../../../widget/services/model.service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { SetChartAreasCommand } from "../../command/set-chart-areas-command";
import {
   ComposerToken,
   ContextProvider,
   EmbedToken,
   ViewerContextProviderFactory
} from "../../context-provider.service";
import { RichTextService } from "../../dialog/rich-text-dialog/rich-text.service";
import { CHART_FOOTER } from "../../dialog/rich-title/rich-title-capabilities";
import { FocusObjectEventModel } from "../../model/focus-object-event-model";
import { VSChartModel } from "../../model/vs-chart-model";
import { ShowHyperlinkService } from "../../show-hyperlink.service";
import { VSTabService } from "../../util/vs-tab.service";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { MiniToolbar } from "../mini-toolbar/mini-toolbar.component";
import { NavigationKeys } from "../navigation-keys";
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
         refreshRequested: new Subject<void>(),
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
            { provide: InteractService, useValue: new Proxy({}, {get: () => vi.fn()}) },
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

   // Every inline SVG tile carries its own <style> with document-wide selectors. Cloning
   // those into the snapshot added a stylesheet per chart to the page, and each one made the
   // browser re-match styles across the whole doubled page (a dashboard Refresh spent over a
   // minute in style recalculation). The static snapshot needs none of them, while the
   // picture itself (the marks and their inline attributes) must stay.
   it("should leave stylesheets out of the loading snapshot but keep the chart picture", () => {
      let fixture = TestBed.createComponent(VSChart);
      let chartComponent: any = fixture.componentInstance;

      const container = document.createElement("div");
      container.innerHTML = `<chart-area><div class="tile"><svg><defs><style>.inetsoft-bar{opacity:1}</style></defs>` +
         `<g class="inetsoft-bar"><path d="M0 0 L1 1" fill="#0a84ff"></path></g></svg></div></chart-area>`;
      document.body.appendChild(container);

      try {
         chartComponent.chartContainer = { nativeElement: container };
         chartComponent.captureChartSnapshot();

         const clone = chartComponent.chartSnapshot as HTMLElement;

         expect(clone.querySelectorAll("style").length).toBe(0);
         expect(clone.querySelector(".inetsoft-bar path").getAttribute("fill")).toBe("#0a84ff");
         // the live chart keeps its own stylesheet
         expect(container.querySelectorAll("chart-area style").length).toBe(1);

         chartComponent.clearChartSnapshot();
      }
      finally {
         document.body.removeChild(container);
      }
   });

   // A chart update keeps the old picture on screen while the new tiles load, but a user
   // Refresh requeries the data, so the chart it produces starts over to show the data is new.
   describe("snapshot while the chart reloads", () => {
      let container: HTMLElement;
      let chartComponent: any;

      // sheetMaxMode (with maxMode/dataTip both falsy) skips the CHART_AREAS_URI round-trip and
      // the loading render in the model setter, leaving only the Refresh bookkeeping to test.
      function setModel(): void {
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.sheetMaxMode = true;
         chartComponent.model = model;
      }

      beforeEach(() => {
         const fixture = TestBed.createComponent(VSChart);
         chartComponent = fixture.componentInstance;
         container = document.createElement("div");
         container.innerHTML = `<chart-area><div class="tile"></div></chart-area>`;
         document.body.appendChild(container);
         chartComponent.chartContainer = { nativeElement: container };
      });

      afterEach(() => {
         chartComponent.clearChartSnapshot();
         document.body.removeChild(container);
      });

      it("should keep the old chart visible when the model is replaced by an update", () => {
         setModel();
         chartComponent.captureChartSnapshot();

         expect(chartComponent.chartSnapshot).not.toBeNull();
      });

      // the setter of a maxMode model renders (it asks for chart areas), so the switch is
      // started directly with the old and the new model
      function switchMaxMode(oldMax: boolean, newMax: boolean, oldW: number, newW: number): void {
         const make = (maxMode: boolean, w: number) =>
            ({ maxMode, objectFormat: { width: w, height: w * 0.75 } }) as any;
         chartComponent.beginMaxModeSwitch(make(oldMax, oldW), make(newMax, newW));
         chartComponent._model = make(newMax, newW);
      }

      it("should stretch the old chart to the new size and hold back the spinner on maximize", () => {
         vi.useFakeTimers();
         chartComponent.detectChanges = vi.fn();

         try {
            switchMaxMode(false, true, 400, 800);
            chartComponent.captureChartSnapshot();

            expect(chartComponent.maxModeSwitching).toBe(true);
            expect(chartComponent.chartSnapshot.style.transform).toBe("scale(2, 2)");

            // slow tiles: the spinner comes after a delay
            vi.advanceTimersByTime(700);
            expect(chartComponent.maxModeSwitching).toBe(false);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("should end the maximize state when loading is cleared", () => {
         switchMaxMode(false, true, 400, 800);
         expect(chartComponent.maxModeSwitching).toBe(true);

         chartComponent.clearChartLoading();

         expect(chartComponent.maxModeSwitching).toBe(false);
         expect(chartComponent.maxSwitchTimer).toBeNull();
      });

      it("should keep its tiles and old picture when the server reloads the chart for its own maximize", () => {
         const clearTiles = vi.fn();
         chartComponent.chartArea = { clearTiles };
         chartComponent.markMaxToggleRequested();

         chartComponent.processChartReloadingCommand({});

         expect(clearTiles).not.toHaveBeenCalled();
         expect(chartComponent.reloadRequested).toBe(false);
         clearTimeout(chartComponent.maxToggleTimer);
      });

      it("should show the picture of a maximize without the entrance animation, then lift it", () => {
         vi.useFakeTimers();
         chartComponent.detectChanges = vi.fn();

         try {
            chartComponent.markMaxToggleRequested();
            expect(chartComponent.suppressEntrance).toBe(true);

            chartComponent.chartLoading = true;
            chartComponent.model = chartComponent.model ?? <any> { objectFormat: {}, noData: false };
            chartComponent.clearChartLoading();
            expect(chartComponent.suppressEntrance).toBe(true);

            vi.advanceTimersByTime(3100);
            expect(chartComponent.suppressEntrance).toBe(false);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("should not treat a model of the same mode as a switch", () => {
         switchMaxMode(false, false, 400, 400);

         expect(chartComponent.maxModeSwitching).toBe(false);
      });

      it("should not keep the old chart visible after a user Refresh", () => {
         chartService.refreshGeneration = 1;
         setModel();
         chartComponent.captureChartSnapshot();

         expect(chartComponent.chartSnapshot).toBeNull();
      });

      it("should empty its tiles when the user asks for a Refresh", () => {
         const clearTiles = vi.fn();
         chartComponent.chartArea = { clearTiles };

         chartService.refreshRequested.next();

         expect(clearTiles).toHaveBeenCalledTimes(1);
      });

      it("should empty its tiles and handle its next model like a Refresh when the server says it is reloading", () => {
         const clearTiles = vi.fn();
         chartComponent.chartArea = { clearTiles };

         chartComponent.processChartReloadingCommand({});
         expect(clearTiles).toHaveBeenCalledTimes(1);

         setModel();
         chartComponent.captureChartSnapshot();

         expect(chartComponent.chartSnapshot).toBeNull();
         // only that one model: the next update of the chart keeps the old picture again
         expect(chartComponent.reloadRequested).toBe(false);
      });

      it("should handle the reloading command outside the zone, so it costs no page-wide change detection", () => {
         expect((<any> chartComponent).isInZone("ChartReloadingCommand")).toBe(false);
         expect((<any> chartComponent).isInZone("SetChartAreasCommand")).toBe(true);
         expect((<any> chartComponent).isInZone("ClearChartLoadingCommand")).toBe(true);
      });

      it("should forget a reload whose model never arrives", () => {
         vi.useFakeTimers();

         try {
            chartComponent.chartArea = { clearTiles: vi.fn() };
            chartComponent.processChartReloadingCommand({});
            expect(chartComponent.reloadRequested).toBe(true);

            vi.advanceTimersByTime(61000);
            expect(chartComponent.reloadRequested).toBe(false);

            // a later, unrelated model keeps the old picture
            setModel();
            chartComponent.captureChartSnapshot();
            expect(chartComponent.chartSnapshot).not.toBeNull();
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("should not touch the other charts when one chart is told it is reloading", () => {
         const clearTiles = vi.fn();
         chartComponent.chartArea = { clearTiles };

         // no reloading command for this chart: neither Refresh bookkeeping nor tiles change
         setModel();
         chartComponent.captureChartSnapshot();

         expect(clearTiles).not.toHaveBeenCalled();
         expect(chartComponent.chartSnapshot).not.toBeNull();
      });

      it("should hold the reveal of a Refresh until its chart areas are applied", () => {
         vi.useFakeTimers();

         try {
            setModel();
            vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
            const clear = vi.spyOn(chartComponent, "clearChartLoading");
            chartService.refreshGeneration = 1;
            setModel();
            chartComponent.chartLoading = true;

            // tiles of the previous layout load first
            chartComponent.chartAreaLoaded();
            expect(clear).not.toHaveBeenCalled();

            // the chart areas arrive and their tiles load
            chartComponent.refreshAreasApplied = true;
            chartComponent.chartAreaLoaded();
            expect(clear).toHaveBeenCalledTimes(1);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("should stop holding the reveal when the chart areas never arrive", () => {
         vi.useFakeTimers();

         try {
            setModel();
            vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
            chartService.refreshGeneration = 1;
            setModel();
            chartComponent.chartLoading = true;
            const clear = vi.spyOn(chartComponent, "clearChartLoading");

            vi.advanceTimersByTime(8000);

            expect(clear).toHaveBeenCalledTimes(1);
            expect(chartComponent.discardSnapshot).toBe(false);
            expect(chartComponent.refreshAreasApplied).toBe(false);
         }
         finally {
            vi.useRealTimers();
         }
      });

      it("should not hold the reveal for an update that is not a Refresh", () => {
         setModel();
         const clear = vi.spyOn(chartComponent, "clearChartLoading");

         chartComponent.chartAreaLoaded();

         expect(clear).toHaveBeenCalledTimes(1);
      });

      it("should replay the entrance animations when a Refresh finishes loading", () => {
         const restartAnimations = vi.fn();
         chartComponent.chartArea = { restartAnimations };
         setModel();
         vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
         chartComponent.chartLoading = true;
         chartComponent.chartLoadingIcon = true;
         chartComponent.refreshAreasApplied = true;

         chartComponent.clearChartLoading();

         expect(restartAnimations).toHaveBeenCalledTimes(1);
      });

      it("should not replay the animations when the plot arrived while the chart was shown", () => {
         const restartAnimations = vi.fn();
         chartComponent.chartArea = { restartAnimations };
         setModel();
         vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
         chartComponent.chartLoading = true;
         chartComponent.chartLoadingIcon = false;
         chartComponent.plotArrived();
         // the loading icon came up afterwards and hid the chart again
         chartComponent.chartLoadingIcon = true;
         chartComponent.refreshAreasApplied = true;

         chartComponent.clearChartLoading();

         expect(restartAnimations).not.toHaveBeenCalled();
      });

      it("should replay the animations when the plot arrived while the chart was hidden", () => {
         const restartAnimations = vi.fn();
         chartComponent.chartArea = { restartAnimations };
         setModel();
         vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
         chartComponent.chartLoading = true;
         chartComponent.chartLoadingIcon = true;
         chartComponent.plotArrived();
         chartComponent.refreshAreasApplied = true;

         chartComponent.clearChartLoading();

         expect(restartAnimations).toHaveBeenCalledTimes(1);
      });

      it("should not replay the animations of a chart that was never hidden", () => {
         const restartAnimations = vi.fn();
         chartComponent.chartArea = { restartAnimations };
         setModel();
         vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
         chartComponent.chartLoadingIcon = false;
         chartComponent.chartLoading = true;
         chartComponent.refreshAreasApplied = true;

         chartComponent.clearChartLoading();

         expect(restartAnimations).not.toHaveBeenCalled();
      });

      it("should not replay the animations when loading ends for another update", () => {
         const restartAnimations = vi.fn();
         chartComponent.chartArea = { restartAnimations };
         setModel();
         vi.spyOn(chartComponent as any, "detectChanges").mockImplementation(() => {});
         chartComponent.chartLoading = true;

         chartComponent.clearChartLoading();

         expect(restartAnimations).not.toHaveBeenCalled();
      });

      it("should keep discarding snapshots when loading ends before the chart areas arrive", () => {
         chartService.refreshGeneration = 1;
         setModel();
         chartComponent.clearChartLoading();
         chartComponent.captureChartSnapshot();

         expect(chartComponent.chartSnapshot).toBeNull();
      });

      it("should keep the old chart visible again once the Refresh has finished loading", () => {
         chartService.refreshGeneration = 1;
         setModel();
         // the chart areas of the Refresh were applied, then loading ended
         chartComponent.refreshAreasApplied = true;
         chartComponent.clearChartLoading();

         // same generation as before: this update did not come from a Refresh
         setModel();
         chartComponent.captureChartSnapshot();

         expect(chartComponent.chartSnapshot).not.toBeNull();
      });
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

   it("keyNavigation focuses the indexed info button", () => {
      const fixture = TestBed.createComponent(VSChart);
      const chartComponent: any = fixture.componentInstance;
      const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.sheetMaxMode = true;
      chartComponent.model = model;

      const container = document.createElement("div");
      container.innerHTML = `<button class="rich-title-info"></button>` +
         `<button class="rich-title-info"></button><button class="other"></button>`;
      document.body.appendChild(container);

      try {
         const buttons = container.querySelectorAll("button.rich-title-info");
         const keys = new Subject<FocusObjectEventModel>();
         chartComponent.chartContainer = { nativeElement: container };
         chartComponent.keyNavigation = keys;

         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.TAB, index: 1 });
         expect(document.activeElement).toBe(buttons[1]);

         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.SHIFT_TAB,
                     index: 0 });
         expect(document.activeElement).toBe(buttons[0]);

         // another key or no button leaves focus where it is
         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.DOWN, index: 1 });
         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.TAB, index: 5 });
         keys.next({ focused: <any> { absoluteName: "Chart2" }, key: NavigationKeys.DOWN, index: 1 });
         expect(document.activeElement).toBe(buttons[0]);

         fixture.destroy();
         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.TAB, index: 1 });
         expect(document.activeElement).toBe(buttons[0]);
      }
      finally {
         document.body.removeChild(container);
      }
   });

   it("Tab out of the chart lets go of its focused info button", () => {
      const fixture = TestBed.createComponent(VSChart);
      const chartComponent: any = fixture.componentInstance;
      const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.sheetMaxMode = true;
      chartComponent.model = model;

      const container = document.createElement("div");
      container.innerHTML = `<button class="rich-title-info"></button>`;
      const other = document.createElement("button");
      document.body.appendChild(container);
      document.body.appendChild(other);

      try {
         const button = container.querySelector<HTMLElement>("button.rich-title-info");
         const blurred = vi.fn();
         button.addEventListener("blur", blurred);
         const keys = new Subject<FocusObjectEventModel>();
         chartComponent.chartContainer = { nativeElement: container };
         chartComponent.keyNavigation = keys;

         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.TAB, index: 0 });
         expect(document.activeElement).toBe(button);

         // Shift+Tab to another object
         keys.next({ focused: <any> { absoluteName: "List1" }, key: NavigationKeys.SHIFT_TAB,
                     index: -1 });
         expect(document.activeElement).not.toBe(button);
         expect(blurred).toHaveBeenCalledTimes(1);

         // Tab past the last object
         button.focus();
         keys.next({ focused: null, key: NavigationKeys.TAB, index: -1 });
         expect(document.activeElement).not.toBe(button);

         // focus elsewhere on the page is left alone
         other.focus();
         keys.next({ focused: <any> { absoluteName: "List1" }, key: NavigationKeys.TAB, index: -1 });
         expect(document.activeElement).toBe(other);
      }
      finally {
         document.body.removeChild(container);
         document.body.removeChild(other);
      }
   });

   it("leavingTheChartHandsFocusToTheViewer", () => {
      const fixture = TestBed.createComponent(VSChart);
      const chartComponent: any = fixture.componentInstance;
      const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.sheetMaxMode = true;
      chartComponent.model = model;

      const root = document.createElement("div");
      root.className = "viewer-root";
      root.tabIndex = 0;
      const container = document.createElement("div");
      container.innerHTML = `<button class="rich-title-info"></button>` +
         `<button class="rich-title-info"></button>`;
      root.appendChild(container);
      const other = document.createElement("button");
      document.body.appendChild(root);
      document.body.appendChild(other);

      try {
         const button = container.querySelector<HTMLElement>("button.rich-title-info");
         const keys = new Subject<FocusObjectEventModel>();
         chartComponent.chartContainer = { nativeElement: container };
         chartComponent.keyNavigation = keys;

         keys.next({ focused: <any> { absoluteName: "Chart1" }, key: NavigationKeys.TAB, index: 0 });
         expect(document.activeElement).toBe(button);

         keys.next({ focused: <any> { absoluteName: "List1" }, key: NavigationKeys.SHIFT_TAB,
                     index: -1 });
         expect(document.activeElement).toBe(root);

         // focus elsewhere on the page is left alone
         other.focus();
         keys.next({ focused: <any> { absoluteName: "List1" }, key: NavigationKeys.TAB, index: -1 });
         expect(document.activeElement).toBe(other);
      }
      finally {
         document.body.removeChild(root);
         document.body.removeChild(other);
      }
   });

   // The axis drill actions: a slot of the drillable fields drills the field as its axis button does.
   describe("axis drill actions", () => {
      const withAxes = (chartComponent: VSChart): void => {
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.sheetMaxMode = true;
         model.axes = [{
            axisType: "x", axisFields: ["Region", "Month(OrderDate)"], axisFieldOps: ["", "-+"],
            axisOps: ["-+", ""]
         } as any];
         chartComponent.model = model;
      };

      it("drills the field of the slot down or up through the chart's drill", () => {
         chartService.drill = vi.fn();
         const fixture = TestBed.createComponent(VSChart);
         const chartComponent = fixture.componentInstance;
         withAxes(chartComponent);

         chartComponent.drillAxisField("+", 0);
         expect(chartService.drill).toHaveBeenLastCalledWith(
            chartComponent.model,
            { axisType: "x", field: "Month(OrderDate)", drillOp: "+" },
            expect.anything(), expect.anything());

         chartComponent.drillAxisField("-", 0);
         expect(chartService.drill.mock.calls[1][1]).toEqual(
            { axisType: "x", field: "Month(OrderDate)", drillOp: "-" });
      });

      it("does nothing for a slot with no field or a direction the field cannot drill", () => {
         chartService.drill = vi.fn();
         const fixture = TestBed.createComponent(VSChart);
         const chartComponent = fixture.componentInstance;
         withAxes(chartComponent);
         (chartComponent.model.axes[0] as any).axisFieldOps = ["", "+"];

         chartComponent.drillAxisField("-", 0);
         chartComponent.drillAxisField("+", 1);
         chartComponent.drillAxisField("+", 3);

         expect(chartService.drill).not.toHaveBeenCalled();
      });
   });

   // OnPush: the sliders must draw when Resize Plot is picked, not at the next event inside the chart
   it("should draw the plot resizers as soon as Resize Plot is chosen", () => {
      let fixture = TestBed.createComponent(VSChart);
      let chartComponent: any = fixture.componentInstance;
      let model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.sheetMaxMode = true;
      // Resize Plot only turns the sliders on for a plot that has room for one
      model.horizontallyResizable = true;
      model.plot = { ...(model.plot as any), layoutBounds: { x: 0, y: 0, width: 400, height: 300 } } as any;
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
   // Bug #83687: an enlarged chart in the Portal viewer keeps the shape it has on the dashboard.
   describe("enlarged chart box", () => {
      const PANE_W = 1068;
      const PANE_H = 783;
      let sendEvent: any;
      let matchMediaDescriptor: PropertyDescriptor;

      beforeEach(() => {
         vi.useFakeTimers();
         sendEvent = (<any> TestBed.inject(ViewsheetClientService)).sendEvent;
         sendEvent.mockClear();
         adhocFilterService.hideAdhocFilter = vi.fn();
         (<any> TestBed.inject(DataTipService)).isCurrentDataTip = vi.fn();
         // the chart area of an enlarged chart listens to the pixel ratio
         matchMediaDescriptor = Object.getOwnPropertyDescriptor(window, "matchMedia");
         Object.defineProperty(window, "matchMedia", {configurable: true, writable: true,
            value: () => ({matches: false, addEventListener: vi.fn(),
                           removeEventListener: vi.fn()})});
      });

      afterEach(() => {
         vi.useRealTimers();
         vi.restoreAllMocks();

         if(matchMediaDescriptor) {
            Object.defineProperty(window, "matchMedia", matchMediaDescriptor);
         }
         else {
            delete (<any> window).matchMedia;
         }
      });

      const mockPane = (width: number, height: number): HTMLElement => {
         const pane = document.createElement("div");
         pane.getClientRects = () => <any> [{width, height, top: 0, left: 0, right: width,
                                            bottom: height}];
         Object.defineProperty(pane, "offsetWidth", {configurable: true, value: width});
         Object.defineProperty(pane, "offsetHeight", {configurable: true, value: height});
         // the page body caps the pane
         vi.spyOn(document.body, "clientWidth", "get").mockReturnValue(3000);
         vi.spyOn(document.body, "clientHeight", "get").mockReturnValue(3000);
         return pane;
      };

      const createChart = (original: [number, number] = [320, 240]) => {
         const fixture = TestBed.createComponent(VSChart);
         const chart = fixture.componentInstance;
         chart.container = mockPane(PANE_W, PANE_H);
         const model = TestUtils.createMockVSChartModel("Chart1");
         model.sheetMaxMode = true;
         model.originalWidth = original[0];
         model.originalHeight = original[1];
         model.objectFormat = <any> {width: original[0], height: original[1], top: 40, left: 30,
                                     border: {}};
         chart.model = model;
         sendEvent.mockClear();
         return chart;
      };

      const enlargedModel = (w: number, h: number): VSChartModel => {
         const model = TestUtils.createMockVSChartModel("Chart1");
         model.sheetMaxMode = true;
         model.maxMode = true;
         model.originalWidth = 320;
         model.originalHeight = 240;
         model.objectFormat = <any> {width: w, height: h, top: 0, left: 0, border: {}};
         return model;
      };

      const maxModeEvents = () => sendEvent.mock.calls
         .filter((c: any[]) => c[0].indexOf("toggle-max-mode") >= 0);

      it("measures once on enlarge, holds the box and sends it as the size", () => {
         const chart = createChart();
         const measure = vi.spyOn(GuiTool, "getMaxModeSize");
         chart.openMaxMode();
         vi.advanceTimersByTime(100);

         // criterion 1 (320x240, P 1068x783), criterion 8 (one measurement, the event carries
         // the box) and b6
         expect(chart.model.maxBox).toEqual(
            {width: 1018, height: 764, left: 25, top: 9, applied: undefined});
         expect(measure).toHaveBeenCalledTimes(1);
         const events = maxModeEvents();
         expect(events.length).toBe(1);
         expect(events[0][1].maxSize).toEqual(new Dimension(1018, 764));
      });

      it("sends no lead for the way back: the viewer toolbar carries it, not the card (#84760)", () => {
         const chart = createChart();
         chart.tipsInStrip = true;
         chart.model.richTitle = <any> { cells: [] };
         const measure = vi.spyOn(GuiTool, "measureText");
         chart.openMaxMode();
         vi.advanceTimersByTime(100);

         const events = maxModeEvents();
         expect(events.length).toBe(1);
         expect("maxModeLead" in events[0][1]).toBe(false);
         expect(events[0][1].maxSize).toEqual(new Dimension(1018, 764));
         expect(measure).not.toHaveBeenCalled();
      });

      it("writes the offset to a model that arrives with the size of the box", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);

         const arriving = enlargedModel(1018, 764);
         chart.model = arriving;

         expect(arriving.maxBox).toBe(chart.model.maxBox);
         expect(arriving.objectFormat.left).toBe(25);
         expect(arriving.objectFormat.top).toBe(9);
         // the chart areas request of the arriving model carries the same box
         const areas = sendEvent.mock.calls.filter((c: any[]) => c[0].indexOf("vschart/areas") >= 0);
         expect(areas.length).toBe(1);
         expect(areas[0][1].maxSize).toEqual(new Dimension(1018, 764));
      });

      // criterion 11 and b7: the old size does not get the new offset
      it("keeps the held offset for a model of the old size after the box changed", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         chart.model = enlargedModel(1018, 764);

         // the window becomes tall: P 939x1251 gives 920x690 at (9, 280)
         chart.container = mockPane(939, 1251);
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toMatchObject({width: 920, height: 690, left: 9, top: 280});

         // the server re-applies the old stored size during the refresh
         const old = enlargedModel(1018, 764);
         chart.model = old;
         expect(old.objectFormat.left).toBe(25);
         expect(old.objectFormat.top).toBe(9);

         // the model of the new size gets the new offset, together with the size
         const fresh = enlargedModel(920, 690);
         chart.model = fresh;
         expect(fresh.objectFormat.left).toBe(9);
         expect(fresh.objectFormat.top).toBe(280);

         // a replayed old model after that keeps the offset held now, not the corner
         const replay = enlargedModel(1018, 764);
         chart.model = replay;
         expect(replay.objectFormat.left).toBe(9);
         expect(replay.objectFormat.top).toBe(280);
      });

      // criterion 8: one tile set per enlarge or resize; the tile urls take the size of the box
      // only once the chart areas laid out for it arrive
      it("gives the tile urls the box size only when its chart areas arrive", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox.tileSize).toBeUndefined();

         chart.model = enlargedModel(1018, 764);
         expect(chart.model.maxBox.tileSize).toBeUndefined();

         chart.processSetChartAreasCommand(<any> {completed: true, genTime: 5, axes: []});
         expect(chart.model.maxBox.tileSize).toEqual({width: 1018, height: 764});

         // a resize measures a new box; the tiles keep the old size until its areas arrive
         chart.container = mockPane(939, 1251);
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toMatchObject({width: 920, height: 690});
         expect(chart.model.maxBox.tileSize).toEqual({width: 1018, height: 764});

         // the model of the new size arrives: no tile is asked with the old max size and the
         // new genTime, nothing until the areas laid out for the new box arrive
         const fresh = enlargedModel(920, 690);
         chart.model = fresh;
         expect(fresh.maxBox.tileSize).toBeUndefined();
         chart.processSetChartAreasCommand(<any> {completed: true, genTime: 6, axes: []});
         expect(chart.model.maxBox.tileSize).toEqual({width: 920, height: 690});
      });

      it("keeps the old tile size for a model of the old size during a resize", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         chart.model = enlargedModel(1018, 764);
         chart.processSetChartAreasCommand(<any> {completed: true, genTime: 5, axes: []});
         chart.container = mockPane(939, 1251);
         chart.openMaxMode();
         vi.advanceTimersByTime(100);

         const old = enlargedModel(1018, 764);
         chart.model = old;
         expect(old.maxBox.tileSize).toEqual({width: 1018, height: 764});
      });

      // criterion b14, rework: the title host is a block as wide as the title inside the box,
      // so it never ends past the box (the viewer scroll range); not enlarged: markup as before
      it("makes the title host a block inside the box when enlarged and leaves it otherwise", () => {
         const fixture = TestBed.createComponent(VSChart);
         const chart = fixture.componentInstance;
         chart.container = mockPane(PANE_W, PANE_H);
         const m = TestUtils.createMockVSChartModel("Chart1");
         m.sheetMaxMode = true;
         m.titleVisible = true;
         m.title = "Title";
         m.titleFormat = <any> {height: 24, padding: {}, border: {top: "", left: "", bottom: "", right: ""}, wrapping: {}};
         m.padding = <any> {left: 12, right: 5, top: 3, bottom: 0};
         m.originalWidth = 320;
         m.originalHeight = 240;
         m.objectFormat = <any> {width: 320, height: 240, top: 40, left: 30, border: {}};
         chart.model = m;
         fixture.detectChanges();
         let host: HTMLElement = fixture.nativeElement.querySelector("vs-title");
         expect(host.style.display).toBe("");
         expect(host.style.width).toBe("");

         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         const big = enlargedModel(1018, 764);
         big.titleVisible = true;
         big.title = "Title";
         big.titleFormat = <any> {height: 24, padding: {}, border: {top: "", left: "", bottom: "", right: ""}, wrapping: {}};
         big.padding = <any> {left: 12, right: 5, top: 3, bottom: 0};
         chart.model = big;
         fixture.detectChanges();
         host = fixture.nativeElement.querySelector("vs-title");
         expect(host.style.display).toBe("block");
         expect(host.style.width).toBe((1018 - 12 - 5) + "px");
      });

      it("does not give an unknown size an offset", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         const other = enlargedModel(500, 400);
         chart.model = other;
         expect(other.objectFormat.left).toBe(0);
         expect(other.objectFormat.top).toBe(0);
      });

      it("leaves no box on the model that arrives after the chart is closed", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         chart.model = enlargedModel(1018, 764);
         chart.closeMaxMode();

         const closed = TestUtils.createMockVSChartModel("Chart1");
         closed.sheetMaxMode = true;
         closed.objectFormat = <any> {width: 320, height: 240, top: 40, left: 30};
         chart.model = closed;
         expect(closed.maxBox).toBeUndefined();
         expect(closed.objectFormat.left).toBe(30);
         expect(closed.objectFormat.top).toBe(40);
      });

      it("enlarging again gives the same box", () => {
         const chart = createChart();
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         const first = {...chart.model.maxBox};
         chart.model = enlargedModel(1018, 764);
         chart.closeMaxMode();
         const closed = TestUtils.createMockVSChartModel("Chart1");
         closed.sheetMaxMode = true;
         closed.originalWidth = 320;
         closed.originalHeight = 240;
         closed.objectFormat = <any> {width: 320, height: 240, top: 40, left: 30, border: {}};
         chart.model = closed;

         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toMatchObject({width: first.width, height: first.height,
                                                  left: first.left, top: first.top});
      });

      it("uses today's pane-filling box when the original size is missing", () => {
         const chart = createChart([0, 0]);
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toMatchObject({width: 1049, height: 764, left: 0, top: 0});
      });

      it("uses today's pane-filling box when the content area would be under 1 px", () => {
         const chart = createChart([400, 20]);
         chart.container = mockPane(300, 250);
         chart.model.titleVisible = true;
         chart.model.titleFormat = <any> {height: 24};
         chart.model.objectFormat.border = <any> {top: "1px solid #000", bottom: "1px solid #000",
                                                  left: "1px solid #000", right: "1px solid #000"};
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toMatchObject({width: 281, height: 231, left: 0, top: 0});
      });

      // criterion 23 and b1: the other contexts fill the pane as before
      it.each([
         ["the composer preview", new ContextProvider(false, false, true, false, false, false,
                                                      false, false, false, false, false)],
         ["the binding pane", new ContextProvider(true, false, false, true, false, false,
                                                  false, false, false, false, false)],
         ["the wizard preview", new ContextProvider(false, true, false, false, false, false,
                                                    false, true, false, false, false)],
         ["the embedded chart", new ContextProvider(true, false, false, false, false, false,
                                                    false, false, false, false, true, true)]
      ])("holds no box in %s", (name, context) => {
         const chart = createChart();
         (<any> chart).contextProvider = context;
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toBeUndefined();
         const events = maxModeEvents();
         expect(events.length).toBe(1);
         // no held box: the container based size of today (the pane minus 19 px)
         expect(events[0][1].maxSize).toEqual(
            new Dimension(PANE_W - 19, PANE_H - 19));
      });

      it("holds no box without a container", () => {
         const chart = createChart();
         chart.container = null;
         chart.openMaxMode();
         vi.advanceTimersByTime(100);
         expect(chart.model.maxBox).toBeUndefined();
      });

      it("a chart-areas reply replaces the rich title", () => {
         const chart = createChart();
         (<any> chart).chartArea = { axisLoaded: vi.fn(), resetScrollPosition: vi.fn() };
         const reply = { width: 100, cells: [], contentHeight: 14 };
         chart.model.richTitle = <any> { width: 50, cells: [], contentHeight: 14 };
         chart.processSetChartAreasCommand(
            <any> {completed: true, genTime: 5, axes: [], richTitle: reply});
         expect(chart.model.richTitle).toBe(<any> reply);
      });

      it("a chart-areas reply replaces the spoken title", () => {
         const chart = createChart();
         (<any> chart).chartArea = { axisLoaded: vi.fn(), resetScrollPosition: vi.fn() };
         chart.model.richTitleSpoken = "Sales";
         const reply: Partial<SetChartAreasCommand> =
            { completed: true, axes: [], richTitleSpoken: "Sales Legend: East, West" };
         chart.processSetChartAreasCommand(<SetChartAreasCommand> reply);
         expect(chart.model.richTitleSpoken).toBe("Sales Legend: East, West");

         // a reply without a rich title keeps it
         chart.processSetChartAreasCommand(<any> { completed: true, genTime: 5, axes: [] });
         expect(chart.model.richTitleSpoken).toBe("Sales Legend: East, West");
      });
   });

   describe("footer", () => {
      const BAND = 32;
      let matchMedia: PropertyDescriptor;

      beforeEach(() => {
         Object.assign(TestBed.inject(DataTipService),
                       { isCurrentDataTip: vi.fn(), unfreeze: vi.fn() });
         adhocFilterService.hideAdhocFilter = vi.fn();
         // the chart area listens to the pixel ratio
         matchMedia = Object.getOwnPropertyDescriptor(window, "matchMedia");
         Object.defineProperty(window, "matchMedia", { configurable: true, writable: true,
            value: () => ({ matches: false, addEventListener: vi.fn(),
                            removeEventListener: vi.fn() }) });
      });

      afterEach(() => {
         vi.restoreAllMocks();

         if(matchMedia) {
            Object.defineProperty(window, "matchMedia", matchMedia);
         }
         else {
            delete (<any> window).matchMedia;
         }
      });

      const footerModel = (text: string, width: number = 565): any => {
         const run = (t: string, x: number) => ({
            text: t, x, top: 0, width: 60, height: 12, ascent: 9, cssFont: "9px Roboto",
            color: "#6b7280"
         });
         const cell = (row: number, col: number, x: number, runs: any[]) => ({
            row, col, rowSpan: 1, colSpan: 1, x, y: row * 16, width: 200, height: 12, radius: 0,
            boxX: 0, boxY: 0, boxWidth: 0, boxHeight: 0,
            lines: [{ x: 0, top: 0, width: 60, height: 12, ascent: 9, runs }]
         });
         return {
            width, columnWidths: [300, 200], rowHeights: [12, 12], columnGap: 16, rowGap: 4,
            contentHeight: 28, laneHeight: 28, offsetY: 0,
            cells: [cell(0, 0, 0, [run(text, 0)]), cell(0, 1, 365, [run("Source", 0)]),
                    cell(1, 0, 0, [{ ...run(null, 0), kind: "symbol", path: "M0 0h10v10z" },
                                   run("Forecast", 14)])]
         };
      };

      const chartModel = (footer: boolean): VSChartModel => {
         const model = TestUtils.createMockVSChartModel("Chart1");
         model.sheetMaxMode = true;
         model.chartType = 1;
         model.objectFormat = <any> {
            width: 600, height: 400, top: 40, left: 30, zIndex: 5,
            border: { top: "3px solid #000", left: "1px solid #000", bottom: "2px solid #000",
                      right: "3px solid #000" }
         };
         model.padding = <any> { top: 3, left: 10, bottom: 5, right: 12 };
         model.titleVisible = true;
         model.title = "Sales";
         model.titleFormat = <any> { height: 24, padding: {}, wrapping: {},
                                     border: { top: "", left: "", bottom: "", right: "" } };

         if(footer) {
            model.footer = footerModel("Updated 10:00");
            model.footerSpoken = "Updated 10:00. Source. Forecast";
            model.footerBand = BAND;
         }

         return model;
      };

      const render = (model: VSChartModel) => {
         const fixture = TestBed.createComponent(VSChart);
         fixture.componentInstance.model = model;
         fixture.detectChanges();
         return { chart: fixture.componentInstance, el: <HTMLElement> fixture.nativeElement,
                  fixture };
      };

      const footers = (el: HTMLElement) =>
         <HTMLElement[]> Array.from(el.querySelectorAll(".vs-chart > .chart-footer"));
      const plots = (el: HTMLElement) =>
         <HTMLElement[]> Array.from(el.querySelectorAll("chart-area .chart-container"));

      it("lies at the bottom inside the padding and the border", () => {
         const [footer] = footers(render(chartModel(true)).el);

         expect(footer.tagName.toLowerCase()).toBe("vs-rich-title");
         expect(footer.style.left).toBe("11px");
         expect(footer.style.bottom).toBe("7px");
         expect(footer.style.width).toBe("565px");
         expect(footer.style.height).toBe("28px");
         expect(footer.style.zIndex).toBe("6");
      });

      it("draws nothing outside its box", () => {
         const { el, fixture } = render(chartModel(true));
         document.body.appendChild(el);

         try {
            const style = getComputedStyle(footers(el)[0]);
            expect(style.position).toBe("absolute");
            expect(style.overflow).toBe("hidden");
         }
         finally {
            fixture.destroy();
            el.remove();
         }
      });

      it("ends the plot's container a gap above it", () => {
         const { el } = render(chartModel(true));
         const [footer] = footers(el);
         expect(plots(el).length).toBeGreaterThan(0);

         for(const plot of plots(el)) {
            const top = 400 - parseFloat(footer.style.bottom) - parseFloat(footer.style.height);
            expect(parseFloat(plot.style.top)).toBe(30);
            expect(parseFloat(plot.style.top) + parseFloat(plot.style.height)).toBe(top - 4);
         }
      });

      it("takes only its band off the plot, with and without a title", () => {
         for(const title of [true, false]) {
            const boxes = [false, true].map(footer => {
               const model = chartModel(footer);
               model.titleVisible = title;
               const { el } = render(model);
               expect(footers(el).length).toBe(footer ? 1 : 0);
               return plots(el).map(p => ({ top: p.style.top, left: p.style.left,
                  width: p.style.width, height: parseFloat(p.style.height) }));
            });
            expect(boxes[1]).toEqual(boxes[0].map(b => ({ ...b, height: b.height - BAND })));
         }
      });

      it("comes after the title and the plot, and is read once", () => {
         const { el } = render(chartModel(true));
         const children = Array.from(el.querySelector(".vs-chart").children)
            .map(c => c.tagName.toLowerCase());
         expect(children.indexOf("vs-title")).toBeGreaterThanOrEqual(0);
         expect(children.indexOf("chart-area")).toBeGreaterThan(children.indexOf("vs-title"));
         expect(children.indexOf("vs-rich-title")).toBe(children.indexOf("chart-area") + 1);

         const [footer] = footers(el);
         const read = <HTMLElement> footer.cloneNode(true);
         read.querySelectorAll("[aria-hidden=true]").forEach(e => e.remove());
         expect(read.textContent.trim()).toBe("Updated 10:00. Source. Forecast");
         expect(footer.textContent).toContain("Updated 10:00");
         expect(footer.querySelectorAll("button, [tabindex], [aria-live], [role]").length).toBe(0);
         expect(footer.closest("[aria-live]")).toBeNull();
      });

      it("leaves a chart without one as it was", () => {
         const { el, chart } = render(chartModel(false));
         expect(el.querySelector("vs-rich-title")).toBeNull();
         const keys = Object.keys(chart.model);
         (<any> chart).chartArea = { axisLoaded: vi.fn(), resetScrollPosition: vi.fn() };
         (<any> chart).detectChanges = vi.fn();
         chart.processSetChartAreasCommand(<any> { completed: true, axes: [] });
         const added = Object.keys(chart.model).filter(k => keys.indexOf(k) < 0);
         expect(added.filter(k => k.startsWith("footer"))).toEqual([]);
      });

      const reply = (chart: VSChart, command: any) => {
         vi.spyOn(chart.chartArea, "axisLoaded").mockImplementation(() => {});
         vi.spyOn(chart.chartArea, "resetScrollPosition").mockImplementation(() => {});
         chart.processSetChartAreasCommand(<any> { completed: true, axes: [], ...command });
      };

      it("follows each chart areas reply, and goes when a reply has none", () => {
         const { el, chart } = render(chartModel(true));
         reply(chart, { footer: footerModel("Updated 10:05"), footerBand: BAND,
                        footerSpoken: "Updated 10:05" });
         expect(footers(el)[0].textContent).toContain("Updated 10:05");
         expect(footers(el)[0].textContent).not.toContain("10:00");
         const height = parseFloat(plots(el)[0].style.height);

         reply(chart, {});
         expect(footers(el)).toEqual([]);
         expect(chart.model.footerSpoken).toBeUndefined();
         expect(parseFloat(plots(el)[0].style.height)).toBe(height + BAND);

         reply(chart, { footer: footerModel("Updated 10:09"), footerBand: BAND });
         expect(footers(el).length).toBe(1);
      });

      it("takes the time of the areas that came before their model", () => {
         const { el, chart } = render(chartModel(true));
         reply(chart, { footer: footerModel("Updated 10:05"), footerBand: BAND });
         const model = chartModel(true);
         model.sheetMaxMode = false;
         chart.model = model;
         (<any> chart).detectChanges();
         expect(chart.model).toBe(model);
         expect(footers(el)[0].textContent).toContain("Updated 10:05");

         // areas without one belong to a chart that lost it
         reply(chart, {});
         const last = chartModel(true);
         last.sheetMaxMode = false;
         chart.model = last;
         (<any> chart).detectChanges();
         expect(chart.model).toBe(last);
         expect(footers(el)).toEqual([]);
      });

      it("stays at the bottom of an enlarged chart", () => {
         const model = chartModel(true);
         model.maxMode = true;
         model.objectFormat.width = 1000;
         model.objectFormat.height = 700;
         model.footer.width = 965;
         const { el } = render(model);
         expect(footers(el)[0].style.width).toBe("965px");
         expect(footers(el)[0].style.bottom).toBe("7px");
         const plot = plots(el)[0];
         expect(parseFloat(plot.style.top) + parseFloat(plot.style.height))
            .toBe(700 - 7 - 28 - 4);
      });

      // viewer, composer, preview, binding, vsWizard, vsWizardPreview
      it.each([
         ["the composer", [false, true, false, false, false, false], true],
         ["a classic chart", [false, true, false, false, false, false], false],
         ["the binding pane", [false, false, false, true, false, false], true],
         ["the binding pane of the viewer", [true, false, false, true, false, false], true],
         ["the viewer", [true, false, false, false, false, false], false],
         ["the preview", [false, false, true, false, false, false], false],
         ["the wizard", [false, true, false, false, true, false], false],
         ["the wizard's preview", [false, true, false, false, false, true], false]
      ])("a double click on it in %s", (name, [viewer, composer, preview, binding, wizard,
                                              wizardPreview], opens) =>
      {
         const { chart, el } = render(chartModel(true));
         chart.model.vizModern = name !== "a classic chart";
         (<any> chart).context = new ContextProvider(
            viewer, composer, preview, binding, false, false, wizard, wizardPreview, false, false,
            false);
         const client: any = TestBed.inject(ViewsheetClientService);
         client.runtimeId = "rvs1";
         client.sendEvent.mockClear();
         const model: any = TestBed.inject(ModelService);
         model.getModel.mockReturnValue(observableOf({ draft: { runs: [] }, rich: true }));
         const dialog: any = {};
         const show = vi.spyOn(ComponentTool, "showDialog").mockReturnValue(dialog);
         footers(el)[0].dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));

         expect(show).toHaveBeenCalledTimes(opens ? 1 : 0);

         if(opens) {
            expect(model.getModel.mock.calls[0][0]).toContain("rich-title/footer-model/Chart1/");
            expect(dialog.caps).toBe(CHART_FOOTER);
            expect(dialog.runtimeId).toBe("rvs1");
            expect(dialog.objectId).toBe("Chart1");
            const draft: any = { runs: [1] };
            show.mock.calls[0][2]({ draft });
            expect(client.sendEvent).toHaveBeenCalledWith(
               "/events/composer/viewsheet/objects/changeChartFooter",
               expect.objectContaining({ name: "Chart1", draft }));
         }
         else {
            expect(model.getModel).not.toHaveBeenCalled();
         }
      });

      it("a press on it lets go of the title in the composer, and does nothing in the viewer", () => {
         const composer = new ContextProvider(false, true, false, false, false, false,
                                              false, false, false, false, false);

         for(const context of [null, composer]) {
            const { chart, el } = render(chartModel(true));
            chart.model.titleSelected = true;
            chart.model.selectedRegions = <any> ["title"];

            if(context) {
               (<any> chart).context = context;
            }

            footers(el)[0].dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
            expect(!!chart.model.titleSelected).toBe(!context);
            expect(chart.model.selectedRegions.length).toBe(context ? 0 : 1);
         }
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
