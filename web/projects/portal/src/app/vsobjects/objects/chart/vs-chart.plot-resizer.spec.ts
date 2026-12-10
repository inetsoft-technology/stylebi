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

import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA, Optional } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { ChartArea } from "../../../graph/objects/chart-area.component";
import { FormsModule } from "@angular/forms";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { readFileSync } from "fs";
import { join } from "path";
import { of as observableOf, Subject } from "rxjs";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { DndService } from "../../../common/dnd/dnd.service";
import { FullScreenService } from "../../../common/services/full-screen.service";
import { TestUtils } from "../../../common/test/test-utils";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ChartService } from "../../../graph/services/chart.service";
import { ViewDataService } from "../../../viewer/services/view-data.service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { InteractService } from "../../../widget/interact/interact.service";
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
import { plotResizerValueText } from "./plot-resizer-percent";
import { VSChartService } from "./services/vs-chart.service";
import { VSChart } from "./vs-chart.component";

// The build replaces _#(text) with the translation; the specs run on the template as written.
const LABEL_WIDTH = "_#(Plot width)";
const LABEL_HEIGHT = "_#(Plot height)";

// Issue 83768, Resize Plot sliders: a small pill with a symbol, anchored to the plot.
const scss = readFileSync(join(__dirname, "vs-chart.component.scss"), "utf-8").replace(/\r\n/g, "\n");

/** The text of the top-level block that starts with the given selector line. */
function block(css: string, head: string, from: number = 0): string {
   const start = css.indexOf(head, from);
   expect(start).toBeGreaterThanOrEqual(0);
   let depth = 0;

   for(let i = css.indexOf("{", start); i < css.length; i++) {
      if(css[i] == "{") {
         depth++;
      }
      else if(css[i] == "}" && --depth == 0) {
         return css.substring(start, i + 1);
      }
   }

   throw new Error("unbalanced block " + head);
}

describe("plotResizerValueText (criterion 10b)", () => {
   it("is the value as a percent of the slider minimum", () => {
      expect(plotResizerValueText(1.2, 1)).toBe("120%");
      expect(plotResizerValueText(1, 1)).toBe("100%");
      expect(plotResizerValueText(3, 2)).toBe("150%");
   });

   it("accepts the string value an input event delivers", () => {
      expect(plotResizerValueText("1.5", 1)).toBe("150%");
   });

   it("rounds to a whole percent", () => {
      expect(plotResizerValueText(1.234, 1)).toBe("123%");
      expect(plotResizerValueText(1.236, 1)).toBe("124%");
   });

   it("is omitted when the minimum is undefined, null or 0", () => {
      expect(plotResizerValueText(1.2, undefined)).toBeNull();
      expect(plotResizerValueText(1.2, null)).toBeNull();
      expect(plotResizerValueText(1.2, 0)).toBeNull();
   });

   it("is omitted when a number is missing or not finite", () => {
      expect(plotResizerValueText(undefined, 1)).toBeNull();
      expect(plotResizerValueText(null, 1)).toBeNull();
      expect(plotResizerValueText(NaN, 1)).toBeNull();
      expect(plotResizerValueText("abc", 1)).toBeNull();
      expect(plotResizerValueText(1, Infinity)).toBeNull();
   });
});

describe("VSChart plot resize sliders (criteria 8, 10, 13, 17, D8, D11, D13)", () => {
   let matchMediaDescriptor: PropertyDescriptor | undefined;

   afterEach(() => {
      if(matchMediaDescriptor) {
         Object.defineProperty(window, "matchMedia", matchMediaDescriptor);
      }
      else {
         delete (<any> window).matchMedia;
      }
   });

   beforeEach(() => {
      // jsdom has no matchMedia; ChartArea reads the device pixel ratio through it
      matchMediaDescriptor = Object.getOwnPropertyDescriptor(window, "matchMedia");
      Object.defineProperty(window, "matchMedia", {
         configurable: true, writable: true,
         value: () => ({matches: false, addEventListener: vi.fn(), removeEventListener: vi.fn()})
      });

      const scaleService = { getScale: vi.fn(), setScale: vi.fn() };
      scaleService.getScale.mockImplementation(() => observableOf(1));
      const chartService = {
         getXTitle: vi.fn(), getX2Title: vi.fn(), getYTitle: vi.fn(), getY2Title: vi.fn(),
         getXBottomAxis: vi.fn(), getXTopAxis: vi.fn(), getYLeftAxis: vi.fn(),
         getYRightAxis: vi.fn(),
         // the chart subscribes to a dashboard Refresh when it is created (Bug #83789)
         refreshRequested: new Subject<void>()
      };

      stubChartArea();
      TestBed.configureTestingModule({
         imports: [FormsModule, NgbModule, HttpClientTestingModule, VSChart],
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            { provide: ModelService, useValue: { getModel: vi.fn() } },
            { provide: ViewsheetClientService,
              useValue: { sendEvent: vi.fn(), commands: observableOf([]) } },
            { provide: DndService, useValue: {} },
            { provide: DataTipService, useValue: {
               showDataTip: vi.fn(), isDataTip: vi.fn(), isDataTipVisible: vi.fn(),
               isDataTipSource: vi.fn(), isFrozen: vi.fn(), hideDataTip: vi.fn(), isCurrentDataTip: vi.fn(() => false),
               scrolled: observableOf(null) } },
            { provide: VSChartService, useValue: chartService },
            { provide: ChartService, useValue: chartService },
            { provide: FixedDropdownService, useValue: {} },
            { provide: DownloadService, useValue: { download: vi.fn() } },
            {
               provide: ContextProvider,
               useFactory: ViewerContextProviderFactory,
               deps: [[new Optional(), ComposerToken], [new Optional(), EmbedToken]]
            },
            { provide: ScaleService, useValue: scaleService },
            PopComponentService,
            ShowHyperlinkService,
            { provide: DialogService, useValue: { open: vi.fn() } },
            { provide: AdhocFilterService, useValue: { showFilter: vi.fn(),
                                                       adhocFilterShowing: false } },
            { provide: RichTextService, useValue: { showAnnotationDialog: vi.fn() } },
            { provide: ViewDataService, useValue: {} },
            AppInfoService,
            VSTabService,
            { provide: InteractService, useValue: new Proxy({}, {get: () => vi.fn()}) },
            { provide: FullScreenService, useValue: {} }
         ]
      });
   });

   // the sliders are projected into chart-area; an element without its component renders them
   // as plain children, which keeps the tile and axis machinery out of this test
   function stubChartArea(): void {
      TestBed.overrideComponent(VSChart, {
         remove: {imports: [ChartArea]},
         add: {schemas: [NO_ERRORS_SCHEMA]}
      });
   }

   // a plot 400 x 300 at (30, 20) with both sliders on and room for both
   function render(modern: boolean, patch: Partial<VSChartModel> = {}) {
      const fixture = TestBed.createComponent(VSChart);
      const model = TestUtils.createMockVSChartModel("Chart1");
      model.sheetMaxMode = true;
      model.vizModern = modern;
      model.vizDark = false;
      model.showPlotResizers = true;
      // a chart with axes is not the empty-chart placeholder, so chart-area projects the sliders
      model.axes = <any> [{}];
      model.horizontallyResizable = true;
      model.verticallyResizable = true;
      model.widthRatio = 1.2;
      model.initialWidthRatio = 1;
      model.maxHorizontalResize = 3;
      model.heightRatio = 1.5;
      model.initialHeightRatio = 1;
      model.maxVerticalResize = 3;
      model.plot = <any> {
         ...(model.plot || {}),
         bounds: {x: 30, y: 20, width: 900, height: 300},
         layoutBounds: {x: 30, y: 20, width: 400, height: 300}
      };
      Object.assign(model, patch);
      fixture.componentInstance.model = model;
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      return {fixture, model, el,
              h: el.querySelector("#horizontal-resize-slider") as HTMLInputElement,
              v: el.querySelector("#vertical-resize-slider") as HTMLInputElement};
   }

   it("[13] keeps the element ids of both sliders", () => {
      const {h, v} = render(true);
      expect(h).not.toBeNull();
      expect(v).not.toBeNull();
      expect(h.getAttribute("type")).toBe("range");
      expect(v.getAttribute("type")).toBe("range");
   });

   it("[10a, D13] names the sliders Plot width and Plot height, modern and classic", () => {
      for(const modern of [true, false]) {
         const {h, v} = render(modern);
         expect(h.getAttribute("aria-label")).toBe(LABEL_WIDTH);
         expect(v.getAttribute("aria-label")).toBe(LABEL_HEIGHT);
      }
   });

   it("[10b] aria-valuetext is the percent of the original size", () => {
      const {h, v} = render(true);
      expect(h.getAttribute("aria-valuetext")).toBe("120%");
      expect(v.getAttribute("aria-valuetext")).toBe("150%");
   });

   it("[10b] aria-valuetext is omitted when the minimum is 0 or undefined", () => {
      const zero = render(true, {initialWidthRatio: 0, initialHeightRatio: undefined});
      expect(zero.h.hasAttribute("aria-valuetext")).toBe(false);
      expect(zero.v.hasAttribute("aria-valuetext")).toBe(false);
   });

   it("[10c, N1] aria-valuetext follows the drag and resets when the model changes", () => {
      const {fixture, h, v, model} = render(true);
      const chart = fixture.componentInstance;

      // a drag fires input events on the slider; the template handler marks the view dirty
      h.value = "2";
      h.dispatchEvent(new Event("input"));
      v.value = "1.75";
      v.dispatchEvent(new Event("input"));
      fixture.detectChanges();
      expect(h.getAttribute("aria-valuetext")).toBe("200%");
      expect(v.getAttribute("aria-valuetext")).toBe("175%");

      // the server reply is a new model carrying the committed value
      const next = TestUtils.createMockVSChartModel("Chart1");
      Object.assign(next, model, {widthRatio: 1.9, heightRatio: 1.7});
      fixture.componentRef.setInput("model", next);
      fixture.detectChanges();
      expect(h.getAttribute("aria-valuetext")).toBe("190%");
      expect(v.getAttribute("aria-valuetext")).toBe("170%");
   });

   it("[8a] each pill starts with an aria-hidden max-width-icon before the input", () => {
      const {el} = render(true);

      for(const cls of ["horizontal", "vertical"]) {
         const pill = el.querySelector(".chart-plot-resizer-" + cls + "-container");
         const first = pill.firstElementChild;
         expect(first.tagName).toBe("I");
         expect(first.classList.contains("max-width-icon")).toBe(true);
         expect(first.getAttribute("aria-hidden")).toBe("true");
         expect(first.nextElementSibling.tagName).toBe("INPUT");
      }
   });

   it("[8e] a modern chart titles the pills Plot width and Plot height", () => {
      const {el} = render(true);
      expect(el.querySelector(".chart-plot-resizer-horizontal-container").getAttribute("title"))
         .toBe(LABEL_WIDTH);
      expect(el.querySelector(".chart-plot-resizer-vertical-container").getAttribute("title"))
         .toBe(LABEL_HEIGHT);
   });

   it("[17c, N6] a classic chart gets no title tooltip but keeps the symbol element", () => {
      const {el} = render(false);
      expect(el.querySelector(".chart-plot-resizer-horizontal-container").hasAttribute("title"))
         .toBe(false);
      expect(el.querySelector(".chart-plot-resizer-vertical-container").hasAttribute("title"))
         .toBe(false);
      expect(el.querySelectorAll(".max-width-icon").length).toBe(2);
   });

   it("[D8] binds the plot's visible window (layoutBounds) as --rs-* on both wrappers", () => {
      const {el} = render(true);

      for(const cls of ["horizontal", "vertical"]) {
         const style = (el.querySelector(".chart-plot-resizer-" + cls) as HTMLElement).style;
         expect(style.getPropertyValue("--rs-left")).toBe("30px");
         expect(style.getPropertyValue("--rs-top")).toBe("20px");
         expect(style.getPropertyValue("--rs-width")).toBe("400px");
         expect(style.getPropertyValue("--rs-height")).toBe("300px");
      }
   });

   it("[D8] the bound window is the visible one, not the scrollable content", () => {
      const {el} = render(true);
      const style = (el.querySelector(".chart-plot-resizer-horizontal") as HTMLElement).style;
      // plot.bounds is 900 wide, layoutBounds 400
      expect(style.getPropertyValue("--rs-width")).toBe("400px");
   });

   it("[17a, D11] a classic chart's wrappers carry the same inline properties and no visual style",
      () =>
   {
      const {el} = render(false);
      const wrapper = el.querySelector(".chart-plot-resizer-horizontal") as HTMLElement;
      // only the custom properties; nothing the classic look would read
      expect(wrapper.style.length).toBe(4);
      expect(wrapper.style.getPropertyValue("--rs-width")).toBe("400px");
      expect(wrapper.style.position).toBe("");
      expect(wrapper.style.pointerEvents).toBe("");
   });

   it("Resize Plot draws the sliders at once, without the pointer entering the chart", () => {
      const {fixture, model, el} = render(true, {showPlotResizers: false});
      const events = new Subject<any>();
      fixture.componentInstance.actions = <any> {onAssemblyActionEvent: events};
      expect(el.querySelector("#horizontal-resize-slider")).toBeNull();

      // the menu is outside the chart: no event inside it runs, so no fixture.detectChanges()
      events.next({id: "chart resize-plot"});

      expect(model.showPlotResizers).toBe(true);
      expect(el.querySelector("#horizontal-resize-slider")).not.toBeNull();
      expect(el.querySelector("#vertical-resize-slider")).not.toBeNull();
   });

   it("[12b] renders no slider when the plot edge is under the length floor", () => {
      const {h, v} = render(true, <any> {
         plot: {bounds: {x: 0, y: 0, width: 133, height: 133},
                layoutBounds: {x: 0, y: 0, width: 133, height: 133}}
      });
      expect(h).toBeNull();
      expect(v).toBeNull();
   });
});

describe("vs-chart.component.scss gate and rules (criteria 5-9, 14, 15, 17, 18, 20, D10-D12, D19)", () => {
   const modern = block(scss, ":host-context(.viz-modern) {");
   const dark = block(scss, ":host-context(.viz-dark) {", scss.indexOf(":host-context(.viz-modern) {"));
   const forced = block(scss, "@media (forced-colors: active) {");
   const coarse = block(scss, "@media (pointer: coarse) {");
   // the base rules are everything outside the gated blocks
   const base = [modern, dark, forced, coarse].reduce((css, b) => css.replace(b, ""), scss);

   it("[D11, 17a] no base rule reads the --rs-* custom properties", () => {
      expect(base).not.toContain("--rs-");
      expect(modern).toContain("var(--rs-left");
      expect(modern).toContain("var(--rs-top");
      expect(modern).toContain("var(--rs-width");
      expect(modern).toContain("var(--rs-height");
   });

   it("the vertical pill stacks above the chart tiles it overlaps, in the modern block only", () => {
      // without it the tiles take the press: the slider cannot be dragged and the release
      // clears the resizers (the horizontal container has z-index in the base rules)
      expect(modern).toMatch(/\.chart-plot-resizer-vertical-container\s*\{\s*z-index:\s*1;/);
      expect(base).not.toMatch(/\.chart-plot-resizer-vertical-container\s*\{[^}]*z-index/);
   });

   it("[D12, 8f] the symbol is hidden by a base rule and shown only in the modern block", () => {
      expect(base).toMatch(/\.max-width-icon,?\s*[^{]*\{\s*display:\s*none;/);
      expect(modern).toMatch(/\.max-width-icon \{[^}]*display:\s*inline-block/);
   });

   it("[D10, D9, 16c] anchoring, display:block and pointer-events are modern-only", () => {
      expect(base).not.toContain("pointer-events: auto");
      expect(base).not.toMatch(/\.chart-plot-resizer[^{]*\{[^}]*pointer-events: none/);
      expect(modern).toMatch(/chart-plot-resizer-horizontal \{[^}]*pointer-events: none/);
      expect(modern).toMatch(/chart-plot-resizer-vertical \{[^}]*pointer-events: none/);
      expect(modern).toMatch(/pointer-events: auto/);
      expect(modern).toMatch(/input\[type=range\] \{[^}]*display: block/);
      expect(modern).toMatch(/chart-plot-resizer-vertical \{[^}]*height: auto/);
   });

   it("[N5, 8c] the pill containers are flex with the symbol-to-track gap", () => {
      expect(modern).toMatch(/-container \{[^}]*display: flex;[^}]*align-items: center;[^}]*gap: var\(--inet-space-2\)/);
   });

   it("[5a-5e] the pill surface, border, radius, padding and shadow are the issue's tokens", () => {
      const pill = block(modern, ".chart-plot-resizer-horizontal-container,");
      expect(pill).toContain("padding: var(--inet-space-2)");
      expect(pill).toContain("border: 1px solid var(--inet-default-border-color)");
      expect(pill).toContain("border-radius: var(--inet-radius-pill)");
      expect(pill).toContain("background: var(--inet-shell-surface-default)");
      expect(pill).toContain("box-shadow: var(--inet-shadow-low)");
      const darkPill = block(dark, ".chart-plot-resizer-horizontal-container,");
      expect(darkPill).toContain("border-color: var(--inet-viz-hairline-dark)");
      expect(darkPill).toContain("background: var(--inet-viz-surface-dark)");
   });

   it("[6b, 8b] track and symbol colours, light and dark", () => {
      expect(modern).toMatch(/slider-runnable-track \{\s*background: var\(--inet-text-muted-color\)/);
      expect(modern).toMatch(/\.max-width-icon \{[^}]*font-size: var\(--inet-icon-size-sm\)/);
      expect(modern).toMatch(/\.max-width-icon \{[^}]*color: var\(--inet-text-muted-color\)/);
      expect(dark).toMatch(/slider-runnable-track \{\s*background: var\(--inet-viz-text-subtle-dark\)/);
      expect(dark).toMatch(/\.max-width-icon \{\s*color: var\(--inet-viz-text-subtle-dark\)/);
   });

   it("[7b-7d, 9a, N9] thumb rest, ring, hover and focus, each in the modern and dark blocks", () => {
      expect(modern).toMatch(/slider-thumb \{[^}]*background: var\(--inet-text-color\);\s*box-shadow: 0 0 0 2px var\(--inet-shell-surface-default\)/);
      expect(dark).toMatch(/slider-thumb \{\s*background: var\(--inet-viz-text-dark\);\s*box-shadow: 0 0 0 2px var\(--inet-viz-surface-dark\)/);

      for(const css of [modern, dark]) {
         expect(css).toMatch(/:hover::-webkit-slider-thumb,\s*input\[type=range\]:active::-webkit-slider-thumb \{\s*background: var\(--inet-primary-color-dark\)/);
         expect(css).toMatch(/:hover::-moz-range-thumb,\s*input\[type=range\]:active::-moz-range-thumb \{\s*background: var\(--inet-primary-color-dark\)/);
      }

      expect(modern).toMatch(/focus-visible::-webkit-slider-thumb \{\s*box-shadow: 0 0 0 2px var\(--inet-shell-surface-default\),\s*0 0 0 4px var\(--inet-text-color\)/);
      expect(dark).toMatch(/focus-visible::-webkit-slider-thumb \{\s*box-shadow: 0 0 0 2px var\(--inet-viz-surface-dark\),\s*0 0 0 4px var\(--inet-viz-text-dark\)/);
   });

   it("[20] every webkit track and thumb rule has a ::-moz-range twin", () => {
      for(const css of [modern, dark, forced]) {
         const count = (re: RegExp) => (css.match(re) || []).length;
         expect(count(/::-moz-range-track/g)).toBe(count(/::-webkit-slider-runnable-track/g));
         expect(count(/::-moz-range-thumb/g)).toBe(count(/::-webkit-slider-thumb/g));
      }

      // same declarations on the moz thumb as on the webkit one in the modern block
      expect(modern).toMatch(/::-moz-range-thumb \{[^}]*background: var\(--inet-text-color\);\s*box-shadow: 0 0 0 2px var\(--inet-shell-surface-default\)/);
      expect(modern).toMatch(/focus-visible::-moz-range-thumb \{\s*box-shadow: 0 0 0 2px var\(--inet-shell-surface-default\),\s*0 0 0 4px var\(--inet-text-color\)/);
   });

   it("[14, 14f] forced colours use system colours and a focus outline outside the Highlight thumb", () => {
      expect(forced).toContain(":host-context(.viz-modern)");
      expect(forced).toMatch(/border-color: CanvasText;\s*background: Canvas/);
      expect(forced).toMatch(/slider-runnable-track \{\s*background: CanvasText/);
      expect(forced).toMatch(/slider-thumb,[^{]*\{\s*background: Highlight;[^}]*outline: 1px solid ButtonText/);
      expect(forced).toMatch(/\.max-width-icon \{\s*color: CanvasText/);
      expect(forced).toMatch(/focus-visible::-webkit-slider-thumb \{[^}]*outline: 2px solid Highlight;\s*outline-offset: 2px/);
      expect(forced).toMatch(/focus-visible::-moz-range-thumb \{[^}]*outline: 2px solid Highlight;\s*outline-offset: 2px/);
   });

   it("[15a] a coarse pointer keeps the 44px input box", () => {
      expect(coarse).toMatch(/height: var\(--inet-control-height-touch\)/);
   });

   it("[D19, 18] dark rules sit in the .viz-dark block after the modern block", () => {
      expect(scss.indexOf(dark)).toBeGreaterThan(scss.indexOf(modern));
      expect(scss.indexOf(forced)).toBeGreaterThan(scss.indexOf(dark));
   });

   it("[9c] the shared focus ring token and the base outline rule are not touched", () => {
      expect(base).toContain("input[type=range]:focus {\n  outline: var(--inet-focus-ring-outline);");
      expect(scss).not.toContain("--inet-focus-ring-color:");
   });
});
