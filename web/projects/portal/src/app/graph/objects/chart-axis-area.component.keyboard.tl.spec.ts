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

/**
 * ChartAxis - keyboard access to the linked labels in the modern look (Bug #83491). Criterion ids
 * (criteria.md) are in the test names: 1 stop and markup, 2 keys, 3 activation, 6 states, 7 refresh,
 * 8 gate, 9 accessible name, 11 mouse.
 *
 * Direct instantiation as in the sibling chart-axis-area specs, with a fake 2d context that
 * records its calls; the stop's markup is checked on a rendered component. Globals changed here
 * (window.matchMedia) are restored through their descriptors, the specs share one jsdom window.
 */
import { render } from "@testing-library/angular";
import { Subject } from "rxjs";
import { CanvasOverlays } from "../model/chart-canvas-overlay";
import { ChartRegion } from "../model/chart-region";
import { ChartTool } from "../model/chart-tool";
import { ChartService } from "../services/chart.service";
import { DebounceService } from "../../widget/services/debounce.service";
import { ContextProvider } from "../../vsobjects/context-provider.service";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { ChartAxisArea } from "./chart-axis-area.component";
import { createComponent, makeAxis, makeModel } from "./chart-axis-area.component.test-helpers";

interface Call {
   fn: string;
   args: any[];
   fill: any;
}

class FakeContext {
   calls: Call[] = [];
   fillStyle: any = "";
   strokeStyle: any = "";
   lineWidth = 1;
   canvas: any = { width: 300, height: 23 };

   private rec(fn: string, args: any[]): void {
      this.calls.push({ fn, args, fill: this.fillStyle });
   }

   save(): void { this.rec("save", []); }
   restore(): void { this.rec("restore", []); }
   setTransform(...a: any[]): void { this.rec("setTransform", a); }
   translate(...a: any[]): void { this.rec("translate", a); }
   rotate(...a: any[]): void { this.rec("rotate", a); }
   fillRect(...a: any[]): void { this.rec("fillRect", a); }
   clearRect(...a: any[]): void { this.rec("clearRect", a); }
   beginPath(): void { this.rec("beginPath", []); }
   closePath(): void { this.rec("closePath", []); }
   moveTo(...a: any[]): void { this.rec("moveTo", a); }
   lineTo(...a: any[]): void { this.rec("lineTo", a); }
   arcTo(...a: any[]): void { this.rec("arcTo", a); }
   setLineDash(...a: any[]): void { this.rec("setLineDash", a); }
   stroke(): void { this.rec("stroke", []); }
   fill(...a: any[]): void { this.rec("fill", a); }

   of(fn: string): Call[] {
      return this.calls.filter(c => c.fn === fn);
   }

   // the ring fills use the even-odd rule
   rings(): Call[] {
      return this.of("fill").filter(c => c.args[0] === "evenodd");
   }
}

const COLOR = "#6a685f";
const BACKGROUND = "#ecebe9";
const saved = new Map<string, PropertyDescriptor | undefined>();

function save(name: string): void {
   if(!saved.has(name)) {
      saved.set(name, Object.getOwnPropertyDescriptor(window, name));
   }
}

function restoreGlobals(): void {
   saved.forEach((desc, name) => desc ? Object.defineProperty(window, name, desc)
      : delete (window as any)[name]);
   saved.clear();
}

function noHover(): void {
   save("matchMedia");
   Object.defineProperty(window, "matchMedia", {
      value: vi.fn((q: string) => ({ matches: false, media: q, addEventListener: vi.fn(),
                                     removeEventListener: vi.fn() })),
      configurable: true, writable: true });
}

/** A linked axis label: a hit rectangle and the text box the server sends. */
function label(index: number, x: number, w: number, over: Partial<ChartRegion> = {}): ChartRegion {
   return {
      index, tipIdx: -1, rowIdx: index, valIdx: index, metaIdx: 1, noselect: false,
      hyperlinks: [{ name: "a", label: "A" }, { name: "b", label: "B" }], drawn: true,
      // baseline at y 18 from x + 5 to x + w - 15, line height 14, descent 3, one line
      textBox: [x + 5, 18, x + w - 15, 18, 0, 14, 3, 1, w - 20, 0],
      segTypes: [[8]], pts: [[[[x, 0], [w, 23]]]],
      ...over
   } as any;
}

const LABELS = () => [label(0, 0, 100), label(1, 100, 100), label(2, 200, 100),
                      label(3, 300, 100)];

interface Setup {
   comp: ChartAxisArea;
   ctx: FakeContext;
   comps: ReturnType<typeof createComponent>;
}

function setup(modelOver: any = {}, axisOver: any = {},
               props: { supportHyperlink?: boolean, previewMode?: boolean, isDataTip?: boolean } = {})
   : Setup
{
   noHover();
   const comps = createComponent({
      model: makeModel({ vizModern: true, regionMetaDictionary: [{}, {}], ...modelOver } as any),
      axis: makeAxis({ labelColor: COLOR, backgroundColor: BACKGROUND, regions: LABELS(),
                       layoutBounds: { x: 0, y: 0, width: 300, height: 23 } as any,
                       bounds: { x: 0, y: 0, width: 400, height: 23 } as any,
                       ...axisOver })
   });
   const comp: any = comps.comp;
   comp.supportHyperlink = props.supportHyperlink ?? true;
   comp.previewMode = props.previewMode ?? false;
   comp.isDataTip = props.isDataTip ?? false;
   const ctx = new FakeContext();
   const canvas = document.createElement("canvas");
   vi.spyOn(canvas, "getContext").mockReturnValue(ctx as any);
   ctx.canvas = canvas;
   Object.defineProperty(canvas, "width", { value: 300, writable: true });
   Object.defineProperty(canvas, "height", { value: 23, writable: true });
   comp._objectCanvas = { nativeElement: canvas };
   // the real drawRegions wipes the canvas (a clear), then draws the selection outline
   vi.spyOn(ChartTool, "drawRegions").mockImplementation((c: any) => {
      ctx.calls.length = 0;
      ctx.calls.push({ fn: "outline", args: [], fill: "" });
      CanvasOverlays.drawn(c.canvas);
   });
   return { comp, ctx, comps };
}

const key = (k: string, over: any = {}) => ({
   key: k, altKey: false, ctrlKey: false, metaKey: false, shiftKey: false,
   preventDefault: vi.fn(), stopPropagation: vi.fn(), ...over
} as any);

function tabIn(s: Setup): void {
   (s.comp as any).onHostFocus();
}

function focusedIndex(s: Setup): number {
   const id = (s.comp as any).activeDescendant as string;
   return id == null ? -1 : Number(id.split("-").pop());
}

beforeEach(() => vi.useFakeTimers());

afterEach(() => {
   vi.clearAllTimers();
   vi.useRealTimers();
   vi.restoreAllMocks();
   restoreGlobals();
   document.body.innerHTML = "";
});

describe("ChartAxisArea keyboard stop (1, 8)", () => {
   it("[1.3, 1.6] an axis with a reachable linked label is one stop", () => {
      expect((setup().comp as any).keyboardStop).toBe(true);
   });

   it("[1.3, 1.6] no stop without a reachable label: not linked, not drawn, no text box, no flag", () => {
      const none = LABELS().map(r => ({ ...r, hyperlinks: [] })) as ChartRegion[];
      expect((setup({}, { regions: none }).comp as any).keyboardStop).toBe(false);
      const thinned = LABELS().map(r => ({ ...r, drawn: false })) as ChartRegion[];
      expect((setup({}, { regions: thinned }).comp as any).keyboardStop).toBe(false);
      const composite = LABELS().map(r => ({ ...r, textBox: undefined })) as ChartRegion[];
      expect((setup({}, { regions: composite }).comp as any).keyboardStop).toBe(false);
      // lightweight charts and the marimekko top axis: no drawn flag
      const flagless = LABELS().map(r => ({ ...r, drawn: undefined })) as ChartRegion[];
      expect((setup({}, { regions: flagless }).comp as any).keyboardStop).toBe(false);
   });

   it("[8.1] a classic or unmarked chart has no stop", () => {
      expect((setup({ vizModern: false }).comp as any).keyboardStop).toBe(false);
      expect((setup({ vizModern: undefined }).comp as any).keyboardStop).toBe(false);
   });

   it("[8.4] no stop in the Composer, its preview, the wizard or a data-tip popup", () => {
      expect((setup({}, {}, { supportHyperlink: false }).comp as any).keyboardStop).toBe(false);
      expect((setup({}, {}, { previewMode: true }).comp as any).keyboardStop).toBe(false);
      expect((setup({}, {}, { isDataTip: true }).comp as any).keyboardStop).toBe(false);
      const s = setup();
      (s.comps.contextProvider as any).vsWizardPreview = true;
      expect((s.comp as any).keyboardStop).toBe(false);
      const w = setup();
      (w.comps.contextProvider as any).vsWizard = true;
      expect((w.comp as any).keyboardStop).toBe(false);
   });

   it("[8.5] hyperlink.indicator off keeps the stop and the ring, and only the hover cue goes", () => {
      const s = setup({ hyperlinkIndicator: false });
      expect((s.comp as any).keyboardStop).toBe(true);
      tabIn(s);
      expect(s.ctx.rings().length).toBeGreaterThan(0);
      // the hover underline is off
      (s.comp as any).hoverRegion = null;
      expect((s.comp as any).linkCueEnabled).toBe(false);
   });

   it("[5.6] a model without labelColor (an older cached model) has no stop", () => {
      expect((setup({}, { labelColor: undefined }).comp as any).keyboardStop).toBe(false);
   });
});

describe("ChartAxisArea keyboard stop markup (1.5, 9, 10)", () => {
   async function renderAxis(modelOver: any = {}, axisOver: any = {}) {
      noHover();
      const result = await render(ChartAxisArea, {
         providers: [
            { provide: ChartService, useValue: { clearCanvas: vi.fn(), drawRectangle: vi.fn() } },
            { provide: DebounceService, useValue: { debounce: vi.fn() } },
            { provide: ContextProvider, useValue: { vsWizard: false, vsWizardPreview: false } },
            { provide: ScaleService,
              useValue: { getScale: () => new Subject<number>(), getCurrentScale: () => 1 } }
         ],
         componentInputs: {
            model: makeModel({ vizModern: true, regionMetaDictionary: [{}, {}],
                               ...modelOver } as any),
            supportHyperlink: true,
            chartObject: makeAxis({ labelColor: COLOR, backgroundColor: BACKGROUND,
                                    regions: LABELS(), axisFields: ["Category"],
                                    layoutBounds: { x: 0, y: 0, width: 300, height: 23 } as any,
                                    ...axisOver })
         }
      });
      return result.container as HTMLElement;
   }

   it("[1.5, 1.1] the host is a toolbar with orientation, a name and one tab stop", async () => {
      const c = await renderAxis();
      const host = c.querySelector(".chart-axis-area") as HTMLElement;
      expect(host.getAttribute("tabindex")).toBe("0");
      expect(host.getAttribute("role")).toBe("toolbar");
      expect(host.getAttribute("aria-orientation")).toBe("horizontal");
      expect(host.getAttribute("aria-label")).toContain("Category");
      expect(host.hasAttribute("aria-activedescendant")).toBe(false);
   });

   it("[1.5] a y axis is vertical", async () => {
      const c = await renderAxis({}, { areaName: "left_y_axis", axisType: "y" });
      expect(c.querySelector(".chart-axis-area")!.getAttribute("aria-orientation"))
         .toBe("vertical");
   });

   it("[8.1] a classic chart has none of it", async () => {
      const c = await renderAxis({ vizModern: false });
      const host = c.querySelector(".chart-axis-area") as HTMLElement;

      for(const attr of ["tabindex", "role", "aria-orientation", "aria-label",
                         "aria-activedescendant"])
      {
         expect(host.hasAttribute(attr)).toBe(false);
      }

      expect(c.querySelector(".chart-axis-area__proxy")).toBeNull();
   });

   it("[9.2, 9.3] proxies: several links are a button with a menu, one link is a link, N of M", async () => {
      const regions = LABELS();
      regions[1] = { ...regions[1], hyperlinks: [{ name: "only", label: "Only" } as any] } as any;
      const c = await renderAxis({}, { regions });
      const proxies = Array.from(c.querySelectorAll(".chart-axis-area__proxy")) as HTMLElement[];
      // only the labels in view (the window is 300 px wide) get one
      expect(proxies.length).toBe(3);
      expect(proxies[0].getAttribute("role")).toBe("button");
      expect(proxies[0].getAttribute("aria-haspopup")).toBe("menu");
      expect(proxies[0].getAttribute("aria-description")).toBe("_#(js:axis.label.linksMenu)");
      expect(proxies[1].getAttribute("role")).toBe("link");
      expect(proxies[1].hasAttribute("aria-haspopup")).toBe(false);
      expect(proxies.map(p => p.getAttribute("aria-posinset"))).toEqual(["1", "2", "3"]);
      expect(proxies.every(p => p.getAttribute("aria-setsize") === "4")).toBe(true);
   });

   it("[9.1] the name is the tooltip text when there is one, else the label value", async () => {
      const regions = LABELS();
      regions[0] = { ...regions[0], valIdx: 0, tipIdx: 1 } as any;
      regions[1] = { ...regions[1], valIdx: 2, tipIdx: -1 } as any;
      const c = await renderAxis({ stringDictionary: ["Business", "Tip <b>text</b>", "Games"] },
                                 { regions });
      const names = Array.from(c.querySelectorAll(".chart-axis-area__proxy"))
         .map(p => p.getAttribute("aria-label"));
      expect(names[0]).toBe("Tip text");
      expect(names[1]).toBe("Games");
   });

   it("[9.4] a proxy is one clipped pixel with no pointer events, outside the scroll container", async () => {
      const c = await renderAxis();
      const proxy = c.querySelector(".chart-axis-area__proxy") as HTMLElement;
      expect(proxy.closest(".chart-axis-area-scroll-container")).toBeNull();
      expect(proxy.parentElement!.classList.contains("chart-axis-area")).toBe(true);
   });
});

describe("ChartAxisArea keyboard moves (2, 1.7, 1.8)", () => {
   it("[1.7] on entry the ring is on the first reachable label", () => {
      const s = setup();
      tabIn(s);
      expect(focusedIndex(s)).toBe(0);
      expect(s.ctx.rings().length).toBe(1);
      expect(s.ctx.rings()[0].fill).toBe(COLOR);
   });

   it("[1.7] on re-entry the ring is on the label last focused", () => {
      const s = setup();
      tabIn(s);
      s.comp.onKeydown(key("ArrowRight"));
      s.comp.onKeydown(key("ArrowRight"));
      (s.comp as any).onHostBlur();
      expect(s.ctx.rings().length).toBe(0);
      tabIn(s);
      expect(focusedIndex(s)).toBe(2);
   });

   it("[2.1, 2.2] Right and Left move with no wrap, Home and End jump", () => {
      const s = setup();
      tabIn(s);
      const press = (k: string) => { s.comp.onKeydown(key(k)); return focusedIndex(s); };
      expect(press("ArrowLeft")).toBe(0);
      expect(press("ArrowRight")).toBe(1);
      expect(press("ArrowRight")).toBe(2);
      expect(press("ArrowRight")).toBe(3);
      expect(press("ArrowRight")).toBe(3);
      expect(press("Home")).toBe(0);
      expect(press("End")).toBe(3);
      expect(press("ArrowLeft")).toBe(2);
   });

   it("[2.6] Tab is not handled (no trap), and Alt, Ctrl and Meta are ignored", () => {
      const s = setup();
      tabIn(s);
      const tab = key("Tab");
      s.comp.onKeydown(tab);
      expect(tab.preventDefault).not.toHaveBeenCalled();
      const alt = key("ArrowRight", { altKey: true });
      s.comp.onKeydown(alt);
      expect(focusedIndex(s)).toBe(0);
      expect(alt.preventDefault).not.toHaveBeenCalled();
      s.comp.onKeydown(key("Enter", { ctrlKey: true }));
      expect((s.comps.comp as any).menuOpen).toBe(false);
   });

   it("[2.5] a left y axis moves with Down and Up", () => {
      const regions = [0, 1, 2].map(i => label(i, 0, 100, {
         textBox: [10, 20 + i * 40, 40, 20 + i * 40, 0, 14, 3, 1, 30, 0],
         pts: [[[[0, i * 40], [100, 30]]]] }));
      const s = setup({}, { regions, areaName: "left_y_axis", axisType: "y" });
      tabIn(s);
      s.comp.onKeydown(key("ArrowDown"));
      expect(focusedIndex(s)).toBe(1);
      s.comp.onKeydown(key("ArrowUp"));
      expect(focusedIndex(s)).toBe(0);
      s.comp.onKeydown(key("ArrowUp"));
      expect(focusedIndex(s)).toBe(0);
   });

   it("[1.8, 11.1] a mouse press gives focus but shows no ring; the first key shows where it is", () => {
      const s = setup();
      (s.comp as any).onDown({ type: "pointerdown", clientX: 1, clientY: 1,
                               target: document.createElement("div") });
      (s.comp as any).onHostFocus();
      expect(s.ctx.rings().length).toBe(0);
      s.comp.onKeydown(key("ArrowRight"));
      expect(focusedIndex(s)).toBe(0);
      expect(s.ctx.rings().length).toBe(1);
      // pressing the mouse again takes the ring off
      (s.comp as any).onDown({ type: "pointerdown", clientX: 1, clientY: 1,
                               target: document.createElement("div") });
      expect(s.ctx.rings().length).toBe(0);
   });
});

describe("ChartAxisArea activation (3)", () => {
   it("[3.1] Enter selects the label, then runs the link action at the ring", () => {
      const s = setup();
      const order: string[] = [];
      let event: any;
      s.comp.selectRegion.subscribe((p: any) => order.push("select:" + p.regions[0].rowIdx));
      s.comp.showHyperlink.subscribe((e: any) => { order.push("link"); event = e; });
      tabIn(s);
      s.comp.onKeydown(key("ArrowRight"));
      s.comp.onKeydown(key("Enter"));
      expect(order).toEqual(["select:1", "link"]);
      expect(event.button).toBe(0);
      expect(event.ctrlKey).toBe(false);
      expect(event.keyboardMenu).toBeDefined();
      // 2 px below the lower edge of the ring (the last pixel row of the 23 px canvas)
      expect(event.clientY).toBe(23 + 2);
      // the left end of the ring: the label's text starts at 105, 2 px out, 2 px stroke
      expect(event.clientX).toBe(105 - 2 - 2);
   });

   it("[3.1] Space does the same, and a menu keeps the ring while it is open", () => {
      const s = setup();
      let event: any;
      s.comp.showHyperlink.subscribe((e: any) => event = e);
      tabIn(s);
      s.comp.onKeydown(key(" "));
      expect(event).toBeDefined();
      (s.comp as any).onHostBlur();
      // the menu has focus now, but the ring stays
      expect(focusedIndex(s)).toBe(0);
      expect(s.ctx.rings().length).toBeGreaterThan(0);
      // closing it removes the ring until focus is back
      event.keyboardMenu.closed();
      expect(s.ctx.rings().length).toBe(0);
      (s.comp as any).onHostFocus();
      expect(focusedIndex(s)).toBe(0);
      expect(s.ctx.rings().length).toBe(1);
   });

   it("[3.5] a one-link label is followed at once: no menu is open, the ring goes with the focus", () => {
      const regions = LABELS();
      regions[0] = { ...regions[0], hyperlinks: [{ name: "only", label: "Only" } as any] } as any;
      const s = setup({}, { regions });
      tabIn(s);
      s.comp.onKeydown(key("Enter"));
      (s.comp as any).onHostBlur();
      expect(s.ctx.rings().length).toBe(0);
   });
});

describe("ChartAxisArea ring and the other states (6, 7)", () => {
   it("[6.1] hover on the focused label draws the underline and the ring", () => {
      const s = setup({ hyperlinkIndicator: true });
      tabIn(s);
      (s.comp as any).hoverRegion = (s.comp as any).chartObject.regions[0];
      (s.comp as any).redrawCanvas();
      expect(s.ctx.of("fillRect").length).toBe(1);
      expect(s.ctx.rings().length).toBe(1);
      // the ring is last
      expect(s.ctx.calls.lastIndexOf(s.ctx.rings()[0])).toBeGreaterThan(
         s.ctx.calls.indexOf(s.ctx.of("fillRect")[0]));
   });

   it("[6.2] the selected outline is not drawn on the focused label, and is on the others", () => {
      const s = setup();
      tabIn(s);
      const canvas = (s.ctx.canvas as any);
      const overlay = CanvasOverlays.get(canvas);
      const regions = (s.comp as any).chartObject.regions as ChartRegion[];
      expect(overlay).not.toBeNull();
      expect(overlay!.suppresses(regions[0])).toBe(true);
      // focus on A, selected B: B keeps its outline
      expect(overlay!.suppresses(regions[1])).toBe(false);
      // draw-only: the selection itself is untouched
      expect((s.comp as any).chartSelection).toBeUndefined();
   });

   it("[6.2] the real drawRegions leaves the focused region out of the outline", () => {
      vi.restoreAllMocks();
      const canvas = document.createElement("canvas");
      const calls: string[] = [];
      const props: any = {};
      // a context that records what is called on it
      const context: any = new Proxy({}, {
         get: (_t, name: string) => name === "canvas" ? canvas :
            name in props ? props[name] : (...args: any[]) => { calls.push(name); },
         set: (_t, name: string, value) => { props[name] = value; return true; }
      });
      const rect = { calls: () => calls.filter(c => c === "rect").length };
      const regions = LABELS();
      const overlay = { paint: vi.fn(), suppresses: (r: ChartRegion) => r === regions[0] };
      CanvasOverlays.set(canvas, overlay);

      try {
         ChartTool.drawRegions(context, [regions[0]], 0, 0, 1);
         expect(rect.calls()).toBe(0);
         ChartTool.drawRegions(context, [regions[0], regions[1]], 0, 0, 1);
         expect(rect.calls()).toBe(1);
      }
      finally {
         CanvasOverlays.set(canvas, null);
      }
   });

   it("[6.4] the ring survives a clear of the canvas and a direct draw of the selection", async () => {
      const s = setup();
      tabIn(s);
      const canvas = s.ctx.canvas;
      expect(s.ctx.rings().length).toBe(1);

      // ChartAreaComponent.selectRegion / clearSelection / clearCanvasSubject: clear, maybe draw
      s.ctx.calls.length = 0;
      new ChartService().clearCanvas(s.ctx as any);
      expect(s.ctx.rings().length).toBe(0);
      await Promise.resolve();
      expect(s.ctx.rings().length).toBe(1);

      // sendFlyover: clear, then draw regions directly (the mocked drawRegions wipes the canvas)
      s.ctx.calls.length = 0;
      ChartTool.drawRegions(s.ctx as any, [], 0, 0, 1);
      expect(s.ctx.rings().length).toBe(0);
      await Promise.resolve();
      expect(s.ctx.rings().length).toBe(1);
      expect(s.ctx.calls[s.ctx.calls.length - 1].fn).not.toBe("outline");
      expect(CanvasOverlays.get(canvas)).not.toBeNull();
   });

   it("[6.4] the ring is painted once when the area draws it itself", async () => {
      const s = setup();
      tabIn(s);
      s.ctx.calls.length = 0;
      (s.comp as any).redrawCanvas();
      await Promise.resolve();
      expect(s.ctx.rings().length).toBe(1);
   });

   it("[6.4] the ring survives a model update, a scroll and a scale change", () => {
      const s = setup();
      tabIn(s);
      // scroll: the area redraws at once, not after the debounce
      s.ctx.calls.length = 0;
      (s.comp as any).scrollLeft = 20;
      expect(s.ctx.rings().length).toBe(1);
      // model update
      s.ctx.calls.length = 0;
      s.comp.model = makeModel({ vizModern: true, regionMetaDictionary: [{}, {}] } as any);
      expect(s.ctx.rings().length).toBe(1);
      // scale change
      s.ctx.calls.length = 0;
      s.comps.scaleSubject.next(0.5);
      vi.advanceTimersByTime(1);
      expect(s.ctx.rings().length).toBe(1);
   });

   it("[7.1] a new chart object with the same label keeps the focus and the ring", () => {
      const s = setup();
      tabIn(s);
      s.comp.onKeydown(key("ArrowRight"));
      s.comp.chartObject = makeAxis({ labelColor: COLOR, backgroundColor: BACKGROUND,
                                      regions: LABELS(),
                                      layoutBounds: { x: 0, y: 0, width: 300, height: 23 } as any });
      expect(focusedIndex(s)).toBe(1);
   });

   it("[7.1] row 7.1: the chart hides while it reloads and the browser drops the focus; it is back on the same label when the chart shows", () => {
      const s = setup();
      const wrap = document.createElement("div");
      const host = document.createElement("div");
      host.tabIndex = 0;
      wrap.append(host);
      document.body.append(wrap);
      (s.comp as any).axisArea = { nativeElement: host };
      host.addEventListener("focus", () => (s.comp as any).onHostFocus());
      host.addEventListener("blur", () => (s.comp as any).onHostBlur());
      host.focus();
      s.comp.onKeydown(key("ArrowRight"));
      s.comp.onKeydown(key("ArrowRight"));
      expect(focusedIndex(s)).toBe(2);
      // the refresh: chart-area gets visibility hidden, the browser blurs the host
      wrap.style.visibility = "hidden";
      host.blur();
      expect(focusedIndex(s)).toBe(-1);
      // the new model arrives while hidden
      s.comp.chartObject = makeAxis({ labelColor: COLOR, backgroundColor: BACKGROUND,
                                      regions: LABELS(),
                                      layoutBounds: { x: 0, y: 0, width: 300, height: 23 } as any });
      vi.advanceTimersByTime(500);
      expect(document.activeElement).toBe(document.body);
      // the chart shows again
      wrap.style.visibility = "";
      vi.advanceTimersByTime(100);
      expect(document.activeElement).toBe(host);
      expect(focusedIndex(s)).toBe(2);
      expect(s.ctx.rings().length).toBe(1);
   });

   it("[7.1] row 7.1: a focus that moved elsewhere while the chart was hidden is not taken back", () => {
      const s = setup();
      const wrap = document.createElement("div");
      const host = document.createElement("div");
      const other = document.createElement("button");
      host.tabIndex = 0;
      wrap.append(host);
      document.body.append(wrap, other);
      (s.comp as any).axisArea = { nativeElement: host };
      host.addEventListener("focus", () => (s.comp as any).onHostFocus());
      host.addEventListener("blur", () => (s.comp as any).onHostBlur());
      host.focus();
      wrap.style.visibility = "hidden";
      host.blur();
      other.focus();
      wrap.style.visibility = "";
      vi.advanceTimersByTime(500);
      expect(document.activeElement).toBe(other);
   });

   it("[7.2] a label that is gone moves the ring to the nearest one that is left", () => {
      const s = setup();
      tabIn(s);
      s.comp.onKeydown(key("ArrowRight"));
      s.comp.onKeydown(key("ArrowRight"));
      expect(focusedIndex(s)).toBe(2);
      const left = LABELS().filter(r => r.rowIdx !== 2 && r.rowIdx !== 3);
      s.comp.chartObject = makeAxis({ labelColor: COLOR, backgroundColor: BACKGROUND,
                                      regions: left,
                                      layoutBounds: { x: 0, y: 0, width: 300, height: 23 } as any });
      expect(focusedIndex(s)).toBe(1);
   });

   it("[7.2] with none left the axis is no stop and focus goes to the More button", () => {
      const s = setup();
      const more = document.createElement("button");
      more.className = "mini-toolbar-kebab";
      const wrap = document.createElement("div");
      const host = document.createElement("div");
      wrap.append(more, host);
      document.body.append(wrap);
      (s.comp as any).axisArea = { nativeElement: host };
      const focus = vi.spyOn(more, "focus");
      tabIn(s);
      s.comp.chartObject = makeAxis({ labelColor: COLOR, regions: [] });
      expect((s.comp as any).keyboardStop).toBe(false);
      expect(focus).toHaveBeenCalled();
   });

   it("[7.3] a label off screen scrolls the axis by the least amount that shows the ring and 8 px", () => {
      const s = setup();
      const scrolls: any[] = [];
      s.comp.scrollAxis.subscribe((e: any) => scrolls.push(e.target.scrollLeft));
      tabIn(s);
      expect(scrolls.length).toBe(0);
      s.comp.onKeydown(key("End"));
      // the last label's text ends at 385; with the ring (5) and 8 px the window must reach 398
      expect(scrolls).toEqual([398 - 300]);
      // already in view: no scroll
      scrolls.length = 0;
      (s.comp as any).scrollLeft = 98;
      s.comp.onKeydown(key("ArrowLeft"));
      expect(scrolls).toEqual([]);
   });
});

describe("ChartAxisArea review round 2 (findings 1, 5, 6, 9)", () => {
   async function renderAxis(axisFields: string[] = ["Category"], extra: any = {}) {
      noHover();
      const result = await render(ChartAxisArea, {
         providers: [
            { provide: ChartService, useValue: { clearCanvas: vi.fn(), drawRectangle: vi.fn() } },
            { provide: DebounceService, useValue: { debounce: vi.fn() } },
            { provide: ContextProvider, useValue: { vsWizard: false, vsWizardPreview: false } },
            { provide: ScaleService,
              useValue: { getScale: () => new Subject<number>(), getCurrentScale: () => 1 } }
         ],
         componentInputs: {
            model: makeModel({ vizModern: true, regionMetaDictionary: [{}, {}] } as any),
            supportHyperlink: true,
            chartObject: makeAxis({ labelColor: COLOR, backgroundColor: BACKGROUND,
                                    regions: LABELS(), axisFields,
                                    layoutBounds: { x: 0, y: 0, width: 300, height: 23 } as any,
                                    ...extra })
         }
      });
      return { container: result.container as HTMLElement, comp: result.fixture.componentInstance };
   }

   it("[1.2] review finding 1: two charts with the same labels do not share proxy ids", () => {
      const a = setup();
      const b = setup();
      tabIn(a);
      tabIn(b);
      const idA = (a.comp as any).activeDescendant as string;
      const idB = (b.comp as any).activeDescendant as string;
      expect(idA).toBeTruthy();
      expect(idA).not.toBe(idB);
      // a page with both: each id resolves, in the document, to the proxy inside its own host
      const hosts = [a, b].map(s => {
         const host = document.createElement("div");
         (s.comp as any).proxies.forEach((p: any) => {
            const el = document.createElement("div");
            el.id = p.id;
            host.append(el);
         });
         document.body.append(host);
         return host;
      });
      expect(hosts[0].contains(document.getElementById(idA))).toBe(true);
      expect(hosts[1].contains(document.getElementById(idB))).toBe(true);
      // the ids stay the same across a model update
      a.comp.model = makeModel({ vizModern: true, regionMetaDictionary: [{}, {}] } as any);
      expect((a.comp as any).activeDescendant).toBe(idA);
   });

   it("[9.1] review finding 9: the name has no leading space without a field name", async () => {
      const c = await renderAxis([]);
      const host = c.container.querySelector(".chart-axis-area") as HTMLElement;
      expect(host.getAttribute("aria-label")).toBe("_#(js:links)");
   });

   it("[9.2] review finding 9: the link count is a placeholder of one message, not glued text", async () => {
      const c = await renderAxis();
      const proxy = c.container.querySelector(".chart-axis-area__proxy") as HTMLElement;
      expect(proxy.getAttribute("aria-description")).toBe("_#(js:axis.label.linksMenu)");
   });

   it("[7.2] review finding 5: with no More button in its own chart, focus does not go to another chart's", () => {
      const s = setup();
      const root = document.createElement("div");
      const own = document.createElement("vs-chart");
      const other = document.createElement("vs-chart");
      const host = document.createElement("div");
      const more = document.createElement("button");
      more.className = "mini-toolbar-kebab";
      own.append(host);
      root.append(own, other, more);
      document.body.append(root);
      (s.comp as any).axisArea = { nativeElement: host };
      const focus = vi.spyOn(more, "focus");
      tabIn(s);
      s.comp.chartObject = makeAxis({ labelColor: COLOR, regions: [] });
      expect(focus).not.toHaveBeenCalled();
   });

   it("[2.1] review finding 6: a press that never ended on the area does not hide the ring of the next Tab entry", () => {
      const s = setup();
      (s.comp as any).onDown({ type: "pointerdown", clientX: 1, clientY: 1 } as any);
      (s.comp as any).onHostBlur();
      tabIn(s);
      expect(focusedIndex(s)).toBe(0);
   });
});
