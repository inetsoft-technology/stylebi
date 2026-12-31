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
import { EventEmitter, NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EMPTY, Subject } from "rxjs";
import { TestUtils } from "../../../../common/test/test-utils";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../../widget/services/debounce.service";
import { ContextProvider } from "../../../context-provider.service";
import { RichTextService } from "../../../dialog/rich-text-dialog/rich-text.service";
import { KpiCardLookModel, KpiCardSide, VSTextModel } from "../../../model/output/vs-text-model";
import { RichTitleModel, RichTitleRunModel } from "../../../model/rich-title-model";
import { ShowHyperlinkService } from "../../../show-hyperlink.service";
import { DataTipService } from "../../data-tip/data-tip.service";
import { PopComponentService } from "../../data-tip/pop-component.service";
import { VSRichTitle } from "../../title/vs-rich-title.component";
import { VSKpiCard } from "./vs-kpi-card.component";
import { VSText } from "./vs-text.component";

const ACCENT = "rgb(4, 144, 255)";
const FILL = "rgba(4, 144, 255, 0.12)";
const TEXT = "New MRR\n$41,200";
const SPOKEN = "New MRR, $41,200";
const LETTERS: { [letter: string]: KpiCardSide } = {
   T: "top", L: "left", B: "bottom", R: "right"
};

// content "x,y WxH" of a 220 x 100 card for stripes of 1, 4 and 12 px, with a border of 1 px
const BORDER_CONTENT: [string, string, string, string][] = [
   ["", "13,13 194x74", "13,13 194x74", "13,13 194x74"],
   ["T", "13,14 194x73", "13,17 194x70", "13,25 194x62"],
   ["L", "14,13 193x74", "17,13 190x74", "25,13 182x74"],
   ["B", "13,13 194x73", "13,13 194x70", "13,13 194x62"],
   ["R", "13,13 193x74", "13,13 190x74", "13,13 182x74"],
   ["TL", "14,14 193x73", "17,17 190x70", "25,25 182x62"],
   ["TB", "13,14 194x72", "13,17 194x66", "13,25 194x50"],
   ["TR", "13,14 193x73", "13,17 190x70", "13,25 182x62"],
   ["LB", "14,13 193x73", "17,13 190x70", "25,13 182x62"],
   ["LR", "14,13 192x74", "17,13 186x74", "25,13 170x74"],
   ["BR", "13,13 193x73", "13,13 190x70", "13,13 182x62"],
   ["TLB", "14,14 193x72", "17,17 190x66", "25,25 182x50"],
   ["TLR", "14,14 192x73", "17,17 186x70", "25,25 170x62"],
   ["TBR", "13,14 193x72", "13,17 190x66", "13,25 182x50"],
   ["LBR", "14,13 192x73", "17,13 186x70", "25,13 170x62"],
   ["TLBR", "14,14 192x72", "17,17 186x66", "25,25 170x50"],
];

// the same card without a border
const BARE_CONTENT: [string, string, string, string][] = [
   ["", "12,12 196x76", "12,12 196x76", "12,12 196x76"],
   ["T", "12,13 196x75", "12,16 196x72", "12,24 196x64"],
   ["L", "13,12 195x76", "16,12 192x76", "24,12 184x76"],
   ["B", "12,12 196x75", "12,12 196x72", "12,12 196x64"],
   ["R", "12,12 195x76", "12,12 192x76", "12,12 184x76"],
   ["TL", "13,13 195x75", "16,16 192x72", "24,24 184x64"],
   ["TB", "12,13 196x74", "12,16 196x68", "12,24 196x52"],
   ["TR", "12,13 195x75", "12,16 192x72", "12,24 184x64"],
   ["LB", "13,12 195x75", "16,12 192x72", "24,12 184x64"],
   ["LR", "13,12 194x76", "16,12 188x76", "24,12 172x76"],
   ["BR", "12,12 195x75", "12,12 192x72", "12,12 184x64"],
   ["TLB", "13,13 195x74", "16,16 192x68", "24,24 184x52"],
   ["TLR", "13,13 194x75", "16,16 188x72", "24,24 172x64"],
   ["TBR", "12,13 195x74", "12,16 192x68", "12,24 184x52"],
   ["LBR", "13,12 194x75", "16,12 188x72", "24,12 172x64"],
   ["TLBR", "13,13 194x74", "16,16 188x68", "24,24 172x52"],
];

const BORDER_STRIPES: { [side: string]: [string, string, string] } = {
   top: ["1,1 218x1", "1,1 218x4", "1,1 218x12"],
   left: ["1,1 1x98", "1,1 4x98", "1,1 12x98"],
   bottom: ["1,98 218x1", "1,95 218x4", "1,87 218x12"],
   right: ["218,1 1x98", "215,1 4x98", "207,1 12x98"],
};

const BARE_STRIPES: { [side: string]: [string, string, string] } = {
   top: ["0,0 220x1", "0,0 220x4", "0,0 220x12"],
   left: ["0,0 1x100", "0,0 4x100", "0,0 12x100"],
   bottom: ["0,99 220x1", "0,96 220x4", "0,88 220x12"],
   right: ["219,0 1x100", "216,0 4x100", "208,0 12x100"],
};

function look(sides: string, width: number): KpiCardLookModel {
   const inset = (letter: string) => 12 + (sides.includes(letter) ? width : 0);

   return {
      stripes: sides.split("").map(letter => LETTERS[letter]),
      stripeWidth: width,
      stripeColor: ACCENT,
      innerCorner: 5,
      padding: { top: inset("T"), left: inset("L"), bottom: inset("B"), right: inset("R") },
   };
}

function run(text: string, x: number, more: Partial<RichTitleRunModel> = {}): RichTitleRunModel {
   return {
      text, x, top: 0, width: 50, height: 16, ascent: 12, cssFont: "12px Roboto", color: "#111",
      ...more
   };
}

function title(runs = [run("New MRR", 0), run("$41,200", 60)]): RichTitleModel {
   return {
      width: 194, columnWidths: [194], rowHeights: [16], columnGap: 0, rowGap: 0,
      contentHeight: 16, laneHeight: 74, offsetY: 0,
      cells: [{
         row: 0, col: 0, rowSpan: 1, colSpan: 1, x: 0, y: 0, width: 194, height: 16, radius: 0,
         boxX: 0, boxY: 0, boxWidth: 0, boxHeight: 0,
         lines: [{ x: 0, top: 0, width: 194, height: 16, ascent: 12, runs }]
      }]
   };
}

function plainModel(overrides: Partial<VSTextModel> = {}, border = "1px solid #dddddd"): VSTextModel {
   const model = TestUtils.createMockVSTextModel("Text1");

   return Object.assign(model, {
      text: TEXT, hyperlinks: [], visible: true, enabled: true, tooltipVisible: true,
      emptyBinding: true,
      objectFormat: {
         ...TestUtils.createMockVSFormatModel(),
         width: 220, height: 100, background: FILL, roundCorner: 6, font: "12px Roboto",
         wrapping: { whiteSpace: "normal", wordWrap: "break-word" },
         border: { top: border, left: border, bottom: border, right: border },
      },
   }, overrides) as VSTextModel;
}

function cardModel(overrides: Partial<VSTextModel> = {}, border?: string): VSTextModel {
   return plainModel({
      kpiCard: true, vizModern: true, cardLook: look("", 4), richTitle: title(),
      richTitleSpoken: SPOKEN, ...overrides
   }, border);
}

describe("VSText as a KPI card", () => {
   let client: any;
   let popService: any;
   let links: any;
   let commands: Subject<any>;

   function render(model: VSTextModel, context: any = { viewer: true },
                   actions: any = null): ComponentFixture<VSText>
   {
      commands = new Subject<any>();
      client = { sendEvent: vi.fn(), runtimeId: "vs1", commands };
      popService = {
         setPopLocation: vi.fn(), toggle: vi.fn(), registerOnClickFlagged: vi.fn(),
         isPopSource: vi.fn(() => false), componentRegistered: vi.fn(() => EMPTY)
      };
      links = { singleClick: true, clickLink: vi.fn(), showHyperlinks: vi.fn() };
      TestBed.overrideComponent(VSText, {
         set: { imports: [VSKpiCard], schemas: [NO_ERRORS_SCHEMA] }
      });
      TestBed.configureTestingModule({
         imports: [VSText],
         providers: [
            { provide: ViewsheetClientService, useValue: client },
            { provide: PopComponentService, useValue: popService },
            { provide: DataTipService, useValue: { isDataTip: () => false, isDataTipSource: () => false } },
            { provide: NgbModal, useValue: {} },
            { provide: FixedDropdownService, useValue: {} },
            { provide: ContextProvider, useValue: {
               viewer: false, preview: false, binding: false, composer: false, vsWizard: false,
               vsWizardPreview: false, embedAssembly: false, ...context
            } },
            { provide: ShowHyperlinkService, useValue: links },
            { provide: DebounceService, useValue: {
               debounce: vi.fn((_: string, fn: () => void) => fn()) } },
            { provide: RichTextService, useValue: {} },
         ]
      });
      const fixture = TestBed.createComponent(VSText);
      fixture.componentRef.setInput("vsInfo", { vsObjects: [], linkUri: "", selectAssembly: vi.fn() });
      fixture.componentRef.setInput("model", model);

      if(actions) {
         fixture.componentRef.setInput("actions", actions);
      }

      fixture.detectChanges();
      return fixture;
   }

   const all = (fixture: ComponentFixture<VSText>, css: string): HTMLElement[] =>
      Array.from(fixture.nativeElement.querySelectorAll(css));
   const one = (fixture: ComponentFixture<VSText>, css: string): HTMLElement =>
      fixture.nativeElement.querySelector(css);

   // the box a browser gives an element pinned inside the border
   function box(element: HTMLElement, border: number): string {
      const px = (value: string) => value === "" ? null : parseFloat(value);
      const s = element.style;
      const [top, left, bottom, right] = [s.top, s.left, s.bottom, s.right].map(px);
      const [innerWidth, innerHeight] = [220 - 2 * border, 100 - 2 * border];
      const width = px(s.width) ?? innerWidth - left - right;
      const height = px(s.height) ?? innerHeight - top - bottom;
      const x = border + (left ?? innerWidth - right - width);
      const y = border + (top ?? innerHeight - bottom - height);
      return `${x},${y} ${width}x${height}`;
   }

   describe("stripes and content", () => {
      const places: [string, number, string, typeof BORDER_CONTENT, typeof BORDER_STRIPES][] = [
         ["a border", 1, "1px solid #dddddd", BORDER_CONTENT, BORDER_STRIPES],
         ["no border", 0, null, BARE_CONTENT, BARE_STRIPES],
      ];

      for(const [name, border, css, contents, stripes] of places) {
         for(const [sides, ...boxes] of contents) {
            it(`with ${name}: ${sides || "none"}`, () => {
               const fixture = render(cardModel({ cardLook: look(sides, 1) }, css));

               [1, 4, 12].forEach((width, i) => {
                  fixture.componentRef.setInput("model",
                     cardModel({ cardLook: look(sides, width) }, css));
                  fixture.detectChanges();
                  const drawn = all(fixture, ".kpi-card__stripe");

                  expect(drawn.map(s => s.dataset["side"]))
                     .toEqual(sides.split("").map(letter => LETTERS[letter]));
                  drawn.forEach(stripe => {
                     expect(box(stripe, border)).toBe(stripes[stripe.dataset["side"]][i]);
                     expect(stripe.style.backgroundColor).toBe(ACCENT);
                     expect(stripe.getAttribute("aria-hidden")).toBe("true");
                     expect(stripe.textContent).toBe("");
                  });
                  expect(box(one(fixture, ".kpi-card__content"), border)).toBe(boxes[i]);
               });
            });
         }
      }

      it("fills the inside of the border once, with the inner corner", () => {
         const fixture = render(cardModel({ cardLook: look("TL", 4) }));
         const card = one(fixture, ".border-div > .kpi-card");

         expect(card.style.backgroundColor).toBe(FILL);
         expect(card.style.borderRadius).toBe("5px");
         expect(one(fixture, ".border-div").style.borderRadius).toBe("6px");
         expect(all(fixture, "*").filter(e => e.style.backgroundColor === FILL)).toEqual([card]);
      });

      it("is clipped to that corner", () => {
         const styles: string = ((VSText as any).\u0275cmp.styles as string[]).join("");
         const rule = /\.kpi-card\[[^\]]*\][^{]*\{([^}]*)\}/.exec(styles)[1];

         expect(rule).toMatch(/position:\s*absolute/);
         expect(rule).toMatch(/overflow:\s*hidden/);
      });

      it("follows a live resize without a new model", () => {
         const model = cardModel({ cardLook: look("R", 4) });
         const fixture = render(model);
         model.objectFormat.width = 300;
         fixture.detectChanges();
         const stripe = one(fixture, ".kpi-card__stripe").style;

         expect([stripe.right, stripe.left, stripe.width]).toEqual(["0px", "", "4px"]);
      });
   });

   describe("text", () => {
      it("is one spoken sentence", () => {
         const fixture = render(cardModel({ cardLook: look("TLBR", 4) }));
         const card = one(fixture, ".kpi-card").cloneNode(true) as HTMLElement;
         card.querySelectorAll("[aria-hidden=true]").forEach(e => e.remove());

         expect(card.textContent.trim()).toBe(SPOKEN);
         expect(fixture.nativeElement.querySelectorAll("[aria-label]").length).toBe(0);
      });

      it("is not measured or drawn as a plain text", () => {
         const measure = vi.spyOn(VSText.prototype, "getEllipsisText");
         const fixture = render(cardModel());

         expect(measure).not.toHaveBeenCalled();
         expect(one(fixture, ".text-content")).toBeNull();
         measure.mockRestore();
      });

      it("draws the look when there is no title", () => {
         const fixture = render(cardModel({ richTitle: null, cardLook: look("T", 4) }));

         expect(all(fixture, ".kpi-card__stripe").length).toBe(1);
         expect(one(fixture, "vs-rich-title")).toBeNull();
      });

      it("is the tooltip only when the title is shortened", () => {
         expect(render(cardModel()).componentInstance.tooltip).toBe("");
         TestBed.resetTestingModule();
         expect(render(cardModel({ richTitle: { ...title(), shortened: true } }))
            .componentInstance.tooltip).toBe(TEXT);
      });

      it("gives way to the other tooltips in the usual order", () => {
         const shortened = { richTitle: { ...title(), shortened: true } };
         const tip = (more: Partial<VSTextModel>) => {
            TestBed.resetTestingModule();
            return render(cardModel({ ...shortened, ...more })).componentInstance.tooltip;
         };
         const hyperlinks: any = [{ tooltip: "link" }];

         expect(tip({ customTooltipString: "own", hyperlinks, defaultAnnotationContent: "note" }))
            .toBe("own");
         expect(tip({ hyperlinks, defaultAnnotationContent: "note" })).toBe("link");
         expect(tip({ defaultAnnotationContent: "note" })).toBe("note");
         expect(tip({ tooltipVisible: false })).toBe("");
      });

      it("lets info symbols work in the viewer and the preview only", () => {
         const info = run("", 0, { kind: "symbol", path: "M0 0", tooltip: "more", label: "MRR" });
         const tabIndex = (context: any) => {
            TestBed.resetTestingModule();
            return one(render(cardModel({ richTitle: title([info]) }), context), ".rich-title-info")
               .getAttribute("tabindex");
         };

         expect(tabIndex({ viewer: true })).toBe("0");
         expect(tabIndex({ preview: true })).toBe("0");
         expect(tabIndex({ composer: true })).toBe("-1");
         expect(tabIndex({ viewer: true, binding: true })).toBe("-1");
      });
   });

   describe("mouse", () => {
      it("follows the link from anywhere on the card, a stripe included", () => {
         const fixture = render(cardModel({
            cardLook: look("T", 4), hyperlinks: [{ link: "a" }] as any }));
         one(fixture, ".kpi-card__stripe").click();
         one(fixture, ".kpi-card").click();

         expect(links.clickLink).toHaveBeenCalledTimes(2);
         expect(one(fixture, ".kpi-card").classList).toContain("cursor-pointer");
      });

      it("opens the pop component and runs the script", () => {
         const fixture = render(cardModel({ popComponent: "Chart1", hasOnClick: true }));
         one(fixture, ".kpi-card").click();

         expect(popService.toggle).toHaveBeenCalledTimes(1);
         expect(client.sendEvent.mock.calls[0][0]).toMatch("/events/onclick/Text1/");
      });

      const DRAWN: [string, () => VSTextModel, string][] = [
         ["marked", () => cardModel(), ".kpi-card"],
         ["unmarked", () => plainModel({ kpiCard: true }), ".text-view-wrapper"],
      ];

      for(const [name, create, css] of DRAWN) {
         it(`opens the properties by a double click on a ${name} card, never the inline editor`, () => {
            const actions = { onAssemblyActionEvent: new EventEmitter<any>() };
            const seen = vi.fn();
            const model = create();
            const fixture = render(model, { composer: true }, actions);
            actions.onAssemblyActionEvent.subscribe(seen);
            one(fixture, css).dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
            fixture.detectChanges();

            expect(seen).toHaveBeenCalledTimes(1);
            expect(seen.mock.calls[0][0].id).toBe("text properties");
            expect(seen.mock.calls[0][0].model).toBe(model);
            expect(model.editing).toBeFalsy();
            expect(one(fixture, "auto-complete-text")).toBeNull();
         });

         it(`does nothing by a double click on a ${name} card outside the composer`, () => {
            for(const context of [{ viewer: true }, { preview: true },
                                  { composer: true, vsWizard: true },
                                  { composer: true, vsWizardPreview: true }])
            {
               TestBed.resetTestingModule();
               const actions = { onAssemblyActionEvent: new EventEmitter<any>() };
               const seen = vi.fn();
               const model = create();
               const fixture = render(model, context, actions);
               actions.onAssemblyActionEvent.subscribe(seen);
               one(fixture, css).dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));

               expect(seen).not.toHaveBeenCalled();
               expect(model.editing).toBeFalsy();
            }
         });
      }
   });

   describe("the flattened text", () => {
      it("is never sent as the text's own", () => {
         const model = cardModel();
         const comp = render(model, { composer: true }).componentInstance;
         comp.changeText("typed");
         comp.ngOnDestroy();

         expect(client.sendEvent).not.toHaveBeenCalled();
         expect(model.text).toBe(TEXT);
      });

      it("is not replaced by a text that was being typed when the text became a card", () => {
         const fixture = render(plainModel({ editing: true, text: "typed" }), { composer: true });
         fixture.componentRef.setInput("model", cardModel());

         expect(fixture.componentInstance.model.text).toBe(TEXT);
      });

      it("is not opened by the command that starts editing", () => {
         const model = cardModel();
         const comp = render(model, { composer: true }).componentInstance;
         (comp as any).processForceEditModeCommand({});

         expect(model.editing).toBeFalsy();
         expect(model.text).toBe(TEXT);
      });
   });

   describe("a text that is not drawn as a card", () => {
      for(const [name, create] of [
         ["a normal text", () => plainModel()],
         ["an unmarked card", () => plainModel({ kpiCard: true })]] as [string, () => VSTextModel][])
      {
         it(`${name} keeps the plain content`, () => {
            const fixture = render(create());

            expect(one(fixture, ".kpi-card")).toBeNull();
            expect(one(fixture, "vs-rich-title")).toBeNull();
            expect(one(fixture, ".border-div > .text-content > .text-view-wrapper > .text-view")
               .textContent).toContain("New MRR");
         });
      }

      it("still opens the inline editor of a normal text", () => {
         const fixture = render(plainModel(), { composer: true });
         one(fixture, ".text-view-wrapper").dispatchEvent(new MouseEvent("dblclick"));
         fixture.detectChanges();

         expect(fixture.debugElement.query(By.css("auto-complete-text"))).not.toBeNull();
      });
   });
});
