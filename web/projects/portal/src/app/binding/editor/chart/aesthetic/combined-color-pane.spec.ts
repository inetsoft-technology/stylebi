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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { StaticColorModel } from "../../../../common/data/visual-frame-model";
import { CombinedColorPane } from "./combined-color-pane.component";
import { StaticColorEditor } from "./static-color-editor.component";
import { GradientColorEditor } from "./gradient-color-editor.component";
import { HslColorEditor } from "./hsl-color-editor.component";

describe("Combined Color Pane Unit Test", () => {
   let createMockStaticColorModel: (color: string) => StaticColorModel = (color: string) => {
      return {
         clazz: "inetsoft.web.binding.model.graph.aesthetic.StaticColorModel",
         name: null,
         field: null,
         summary: false,
         changed: false,
         color: color,
         cssColor: "",
         defaultColor: "#518db9",
      };
   };

   let fixture: ComponentFixture<CombinedColorPane>;
   let combinedColorPane: CombinedColorPane;

   beforeEach(waitForAsync(() => {
      TestBed.configureTestingModule({
         imports: [
            FormsModule,
            ReactiveFormsModule,
            NgbModule,
            CombinedColorPane,
            StaticColorEditor,
         ],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();
   }));

   //for Bug #19580, Bug #20376
   it("should display refresh button on combined color pane", () => {
      let colorFrame1 = createMockStaticColorModel("#d84d3f");
      let summaryFrame = createMockStaticColorModel("#FFCC00");
      summaryFrame.summary = true;
      summaryFrame.defaultColor = "#7030a0";
      fixture = TestBed.createComponent(CombinedColorPane);
      combinedColorPane = <CombinedColorPane>fixture.componentInstance;
      combinedColorPane.frameInfos = [{
         frame: colorFrame1,
         name: "Sum(id)"
      },
      {
         frame: summaryFrame,
         summary: true,
         name: "Summary"
      }];
      fixture.detectChanges();

      let resetBtn: Element = fixture.nativeElement.querySelector("i.reset-icon");
      expect(resetBtn).not.toBeNull();

      //Bug #20376
      combinedColorPane.reset();
      expect(combinedColorPane.frameInfos[0].frame.color).toEqual("#518db9");
      expect(combinedColorPane.frameInfos[1].frame.color).toEqual("#7030a0");
   });

   it("reset prefers the stylesheet colour", () => {
      let frame = createMockStaticColorModel("#d84d3f");
      frame.cssColor = "#123456";
      fixture = TestBed.createComponent(CombinedColorPane);
      combinedColorPane = <CombinedColorPane>fixture.componentInstance;
      combinedColorPane.frameInfos = [{ frame: frame, name: "Sum(id)" }];
      fixture.detectChanges();

      combinedColorPane.reset();
      expect(frame.color).toEqual("#123456");
      expect(frame.changed).toBe(false);
   });

   // B2, B4 of #83387: the arrow goes only from the combined pane, in the modern look
   describe("the swatch arrow", () => {
      afterEach(() => document.body.classList.remove("viz-shell"));

      function render(): HTMLElement {
         fixture = TestBed.createComponent(CombinedColorPane);
         fixture.componentInstance.frameInfos = [
            { frame: createMockStaticColorModel("#d84d3f"), name: "Sum(a)" },
            { frame: createMockStaticColorModel("#FFCC00"), name: "Sum(b)" }
         ];
         fixture.detectChanges();
         return fixture.nativeElement;
      }

      it("should render the combined swatches as the fill alone in the modern look", () => {
         document.body.classList.add("viz-shell");
         const el = render();
         const swatches = el.querySelectorAll("static-color-editor button.dropdown-toggle");
         expect(swatches.length).toBe(2);

         for(const b of Array.from(swatches)) {
            expect(b.classList).toContain("sce-flat");
            expect(b.querySelector(".tint-icon")).toBeNull();
         }

         expect(el.querySelector(".ccp-root")).not.toBeNull();
         expect(el.querySelectorAll(".popup-editor__button").length).toBe(2);
      });

      it("should keep the arrow of the combined swatches in the classic look", () => {
         const el = render();

         for(const b of Array.from(el.querySelectorAll("static-color-editor button.dropdown-toggle"))) {
            expect(b.classList).not.toContain("sce-flat");
            expect(b.querySelector(".tint-icon")).not.toBeNull();
         }

         expect(el.querySelector(".ccp-root")).toBeNull();
      });

      it("should keep the arrow on a static color editor that does not opt in", () => {
         document.body.classList.add("viz-shell");
         const f = TestBed.createComponent(StaticColorEditor);
         f.componentRef.setInput("color", "#d84d3f");
         f.detectChanges();
         expect(f.nativeElement.querySelector("button.dropdown-toggle .tint-icon")).not.toBeNull();
         expect(f.nativeElement.querySelector("button.sce-flat")).toBeNull();
      });

      // B4: the Linear custom-ramp From and To swatches and the HSL swatch keep their arrow
      it("should keep the arrow on the Linear gradient and HSL swatches", () => {
         document.body.classList.add("viz-shell");
         const g = TestBed.createComponent(GradientColorEditor);
         g.componentRef.setInput("frame", { clazz: "inetsoft.web.binding.model.graph.aesthetic.GradientColorModel", fromColor: "#000000", toColor: "#ffffff" });
         g.detectChanges();
         const gs = g.nativeElement.querySelectorAll("static-color-editor button.dropdown-toggle");
         expect(gs.length).toBe(2);

         for(const b of Array.from<Element>(gs)) {
            expect(b.querySelector(".tint-icon")).not.toBeNull();
            expect(b.classList).not.toContain("sce-flat");
         }

         const h = TestBed.createComponent(HslColorEditor);
         h.componentRef.setInput("frame", { clazz: "inetsoft.web.binding.model.graph.aesthetic.HSLColorModel", color: "#336699" });
         h.detectChanges();
         expect(h.nativeElement.querySelector("button.dropdown-toggle .tint-icon")).not.toBeNull();
      });
   });
});
