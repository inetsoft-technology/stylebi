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

import { Component, NO_ERRORS_SCHEMA, Optional } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { TestUtils } from "../../../common/test/test-utils";
import {
   BindingContextProviderFactory, ComposerContextProviderFactory, ComposerToken,
   ContextProvider, EmbedToken, ViewerContextProviderFactory, VSWizardContextProviderFactory,
   VSWizardPreviewContextProviderFactory
} from "../../context-provider.service";
import { DomService } from "../../../widget/dom-service/dom.service";
import { InteractService } from "../../../widget/interact/interact.service";
import { VSRichTitle } from "./vs-rich-title.component";
import { VSTitle } from "./vs-title.component";

@Component({
   selector: "test-app",
   template: "<vs-title [titleFormat]='titleFormat' [titleVisible]='titleVisible' [titleContent]='titleContent' " +
      "[cornerRadius]='cornerRadius' [titleLift]='titleLift' [richTitle]='richTitle' [richTitleSpoken]='spoken' [richTitleHidden]='richTitleHidden' [selected]='selected' [titleSelected]='titleSelected' (editRichTitle)='edits = edits + 1'>" +
      "</vs-title>",
   standalone: true,
   imports: [VSTitle]
})
class TestApp {
   public titleFormat = TestUtils.createMockVSFormatModel();
   public titleVisible: boolean = true;
   public titleContent: string = null;
   public cornerRadius: string = null;
   public richTitle: any = null;
   public spoken: string = null;
   public richTitleHidden: boolean = undefined;
   public selected: boolean = undefined;
   public titleSelected: boolean = false;
   public edits: number = 0;
   public titleLift: number = 0;
}

describe("VSTitle", () => {
   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [
            TestApp,
            VSTitle
         ],
         providers: [
            {
               provide: ContextProvider,
               useFactory: ViewerContextProviderFactory,
               deps: [[new Optional(), ComposerToken], [new Optional(), EmbedToken]]
            },
            { provide: InteractService, useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn() } }
         ],
         schemas: [NO_ERRORS_SCHEMA]
      });
   });

   // Bug #18906 should not display title row when title not visible
   it("should hide title in viewer when title is not visible", () => {
      const fixture = TestBed.createComponent(TestApp);
      const testApp = fixture.componentInstance;
      testApp.titleVisible = true;
      fixture.detectChanges();

      const titleDiv = fixture.debugElement.query(By.css(".vs-title")).nativeElement;
      expect(titleDiv.style.display).toBe("flex");

      testApp.titleVisible = false;
      fixture.detectChanges();
      expect(titleDiv.style["display"]).toBe("none");
   });

   it("takes the title format's radius when its host sets no corners", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.titleFormat.roundCorner = 4;
      fixture.detectChanges();

      const titleDiv = fixture.debugElement.query(By.css(".vs-title")).nativeElement;
      expect(titleDiv.style.borderRadius).toBe("4px");
   });

   it("takes the corners its host sets over the title format's radius", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.titleFormat.roundCorner = 4;
      fixture.componentInstance.cornerRadius = "6px 6px 4px 4px";
      fixture.detectChanges();

      const titleDiv = fixture.debugElement.query(By.css(".vs-title")).nativeElement;
      expect(titleDiv.style.borderRadius).toBe("6px 6px 4px 4px");
   });

   const richTitle = () => ({
      width: 100, columnWidths: [100], rowHeights: [14], columnGap: 16, rowGap: 4,
      contentHeight: 14, laneHeight: 20, offsetY: 0,
      cells: [{ row: 0, col: 0, rowSpan: 1, colSpan: 1, x: 0, y: 0, width: 100, height: 14,
                background: null, radius: 0, lines: [] }]
   });

   describe("hover text", () => {
      let overflow: boolean;
      const saved = Object.getOwnPropertyDescriptor(Element.prototype, "scrollWidth");

      beforeEach(() => {
         overflow = true;
         Object.defineProperty(Element.prototype, "scrollWidth", {
            configurable: true, get: () => overflow ? 1000 : 0
         });
         // the overflow check runs at once instead of on the next frame
         TestBed.overrideProvider(DomService, { useValue: {
            requestRead: (cb: () => void) => cb(), requestWrite: (cb: () => void) => cb(),
            cancelAnimationFrame: () => {}
         }});
      });

      afterEach(() => Object.defineProperty(Element.prototype, "scrollWidth", saved));

      const titles = (fixture: any) => ["vs-title > div", ".title-content", "vs-rich-title"]
         .map(s => fixture.nativeElement.querySelector(s)?.getAttribute("title") ?? null);

      const render = (rich: any, text = "Revenue · $4.82M") => {
         const fixture = TestBed.createComponent(TestApp);
         fixture.componentInstance.titleContent = text;
         fixture.componentInstance.richTitle = rich;
         fixture.componentInstance.spoken = "Revenue, 4.82 million";
         fixture.detectChanges();
         fixture.detectChanges();
         return fixture;
      };

      it("a shortened rich title shows its one-line text, never the screen reader text", () => {
         const fixture = render({ ...richTitle(), shortened: true });
         expect(titles(fixture)).toEqual([null, null, "Revenue · $4.82M"]);
      });

      it("a rich title that shows all of itself has none, overflowing or not", () => {
         expect(titles(render(richTitle()))).toEqual([null, null, null]);
         overflow = false;
         expect(titles(render(richTitle()))).toEqual([null, null, null]);
      });

      it("a plain title shows its text only when it overflows", () => {
         expect(titles(render(null, "Revenue"))).toEqual(["Revenue", "Revenue", null]);
         overflow = false;
         expect(titles(render(null, "Revenue"))).toEqual([null, null, null]);
      });

      it("a title that turns plain again is checked again", () => {
         overflow = false;
         const fixture = render(null, "Revenue");
         fixture.componentInstance.richTitle = richTitle();
         fixture.detectChanges();
         fixture.detectChanges();
         fixture.componentInstance.richTitle = null;
         fixture.detectChanges();
         fixture.detectChanges();
         expect(titles(fixture)).toEqual([null, null, null]);
      });
   });

   // the ring is drawn over the title, so its content does not move
   it("marks a selected title without a border", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.detectChanges();
      const title = fixture.nativeElement.querySelector(".vs-title") as HTMLElement;
      expect(title.classList.contains("selected-cell")).toBe(false);

      fixture.componentInstance.titleSelected = true;
      fixture.detectChanges();
      expect(title.classList.contains("selected-cell")).toBe(true);
      expect(title.classList.contains("bd-selected-cell")).toBe(false);
   });

   it("passes the sentence and interactive to the rich title", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.richTitle = richTitle();
      fixture.componentInstance.spoken = "Revenue is 4.82M";
      fixture.detectChanges();

      const rich = fixture.debugElement.query(By.directive(VSRichTitle)).componentInstance;
      expect(rich.spoken).toBe("Revenue is 4.82M");
      expect(rich.interactive).toBe(true);
   });

   it("is not interactive in the composer or the binding editor", () => {
      for(const ctx of [ComposerContextProviderFactory(), BindingContextProviderFactory(false)]) {
         TestBed.resetTestingModule();
         TestBed.configureTestingModule({
            imports: [TestApp, VSTitle],
            providers: [
               { provide: ContextProvider, useValue: ctx },
               { provide: InteractService, useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn() } }
            ],
            schemas: [NO_ERRORS_SCHEMA]
         });
         const fixture = TestBed.createComponent(TestApp);
         fixture.componentInstance.richTitle = richTitle();
         fixture.detectChanges();

         const rich = fixture.debugElement.query(By.directive(VSRichTitle)).componentInstance;
         expect(rich.interactive).toBe(false);
      }
   });

   it("draws vs-rich-title instead of the HTML text when it has a rich title", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.richTitle = richTitle();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector("vs-rich-title")).not.toBeNull();
      expect(fixture.nativeElement.querySelector(".title-text")).toBeNull();
   });

   it("insets the rich content by nothing when the title has no padding", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.richTitle = richTitle();
      fixture.detectChanges();

      const content = fixture.nativeElement.querySelector(".title-content") as HTMLElement;
      expect(getComputedStyle(content).paddingLeft).toBe("0px");
      expect(getComputedStyle(content).paddingTop).toBe("0px");
   });

   it("insets the rich content by the title padding", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.titleFormat.padding = { top: 4, left: 8, bottom: 6, right: 10 };
      fixture.componentInstance.richTitle = richTitle();
      fixture.detectChanges();

      const content = fixture.nativeElement.querySelector(".title-content") as HTMLElement;
      expect(getComputedStyle(content).paddingLeft).toBe("8px");
      expect(getComputedStyle(content).paddingTop).toBe("4px");
   });

   it("lifts a rich title by its margin and a plain one by its bottom padding", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.titleFormat.padding = { top: 4, left: 8, bottom: 6, right: 10 };
      fixture.componentInstance.titleLift = 5;
      fixture.componentInstance.richTitle = richTitle();
      fixture.detectChanges();

      const content = () => fixture.nativeElement.querySelector(".title-content") as HTMLElement;
      const rich = fixture.nativeElement.querySelector("vs-rich-title") as HTMLElement;
      expect(rich.style.marginTop).toBe("-5px");
      expect(content().style.paddingBottom).toBe("6px");

      fixture.componentInstance.titleLift = 0;
      fixture.detectChanges();
      expect(rich.style.marginTop).toBe("");

      fixture.componentInstance.titleLift = 5;
      fixture.componentInstance.richTitle = null;
      fixture.detectChanges();
      expect(content().style.paddingBottom).toBe("16px");
   });

   it("keeps a plain title's 2px left padding", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.detectChanges();

      const content = fixture.nativeElement.querySelector(".title-content") as HTMLElement;
      expect(content.style.paddingLeft).toBe("");
      expect(getComputedStyle(content).paddingLeft).toBe("2px");
   });

   it("does not open the inline editor on a rich title", () => {
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.richTitle = richTitle();
      fixture.detectChanges();

      const content = fixture.nativeElement.querySelector(".title-content") as HTMLElement;
      content.dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector("input")).toBeNull();
   });

   const dblclickRich = (ctx: ContextProvider) => {
      TestBed.overrideProvider(ContextProvider, { useValue: ctx });
      const fixture = TestBed.createComponent(TestApp);
      fixture.componentInstance.richTitle = richTitle();
      fixture.detectChanges();
      const content = fixture.nativeElement.querySelector(".title-content") as HTMLElement;
      content.dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
      fixture.detectChanges();
      return fixture;
   };

   it("double-click on a rich title asks for the dialog in the composer", () => {
      const fixture = dblclickRich(ComposerContextProviderFactory());

      expect(fixture.componentInstance.edits).toBe(1);
      expect(fixture.nativeElement.querySelector("input")).toBeNull();
   });

   it("double-click on a hidden rich title asks for the dialog in the composer only", () => {
      for(const [ctx, edits] of [[ComposerContextProviderFactory(), 1],
                                 [VSWizardPreviewContextProviderFactory(), 0]] as [ContextProvider, number][])
      {
         for(const target of [".title-content", ".title-move-zone"]) {
            TestBed.resetTestingModule();
            TestBed.configureTestingModule({
               imports: [TestApp, VSTitle],
               providers: [
                  { provide: InteractService, useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn() } },
                  { provide: ContextProvider, useValue: ctx }
               ],
               schemas: [NO_ERRORS_SCHEMA]
            });
            const fixture = TestBed.createComponent(TestApp);
            fixture.componentInstance.titleVisible = false;
            fixture.componentInstance.richTitleHidden = true;
            fixture.componentInstance.selected = true;
            fixture.detectChanges();
            fixture.nativeElement.querySelector(target)
               .dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
            fixture.detectChanges();

            expect(fixture.componentInstance.edits).toBe(edits);
            expect(fixture.nativeElement.querySelector("input")).toBeNull();
         }
      }
   });

   it("double-click on a rich title does nothing in the viewer and the binding editor", () => {
      for(const ctx of [ViewerContextProviderFactory(false), BindingContextProviderFactory(true),
                        ViewerContextProviderFactory(true), VSWizardContextProviderFactory(),
                        VSWizardPreviewContextProviderFactory()])
      {
         TestBed.resetTestingModule();
         TestBed.configureTestingModule({
            imports: [TestApp, VSTitle],
            providers: [
               { provide: InteractService, useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn() } }
            ],
            schemas: [NO_ERRORS_SCHEMA]
         });
         const fixture = dblclickRich(ctx);

         expect(fixture.componentInstance.edits).toBe(0);
         expect(fixture.nativeElement.querySelector("input")).toBeNull();
      }
   });
});
