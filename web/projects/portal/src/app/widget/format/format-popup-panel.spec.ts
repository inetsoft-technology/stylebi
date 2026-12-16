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
 * The five Format panel popups (font-pane, binding-alignment-pane, binding-border-pane,
 * formatting-pane, format-css-pane) - #84086 criteria G-3, C-2b, C-2c, C-3, C-13, C-15.
 *
 * Expected values come from the issue: the footer (a text "Apply" primary button, "Auto" in
 * Alignment and "Default" in Border as a secondary button left of it) renders only when
 * footer && Modern visualization; otherwise the main markup is rendered verbatim, with the corner
 * Apply icon and no panel class. footer defaults to false.
 */
import { NO_ERRORS_SCHEMA, Type } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { of } from "rxjs";
import { BindingAlignmentPane } from "../../format/objects/binding-alignment-pane.component";
import { BindingBorderPane } from "../../format/objects/binding-border-pane.component";
import { FormattingPane } from "../../format/objects/formatting-pane.component";
import { ColorDropdown } from "../color-picker/color-dropdown.component";
import { FontService } from "../services/font.service";
import { FontPane } from "../font-pane/font-pane.component";
import { FormatCSSPane } from "./format-css-pane.component";

const PANEL = "popup-editor__container--panel";
const FONT_SERVICE = { getAllFonts: vi.fn(() => of(["Arial"])), defaultFont: "Roboto" };

const PANES: { name: string, type: Type<any>, setup?: (pane: any) => void }[] = [
   { name: "font-pane", type: FontPane },
   { name: "binding-alignment-pane", type: BindingAlignmentPane,
     setup: (p) => {
        p.alignmentInfo = { halign: "Left", valign: "Top" };
        p.enableHAlign = true;
        p.enableVAlign = true;
     } },
   { name: "binding-border-pane", type: BindingBorderPane,
     setup: (p) => p.formatModel = <any> { borderTopColor: "#000000" } },
   { name: "formatting-pane", type: FormattingPane, setup: (p) => p.formatModel = <any> {} },
   { name: "format-css-pane", type: FormatCSSPane }
];

describe("Format panel popups: footer only with footer and Modern [#84086]", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   function create(type: Type<any>, footer: boolean | undefined, modern: boolean,
                   setup?: (pane: any) => void, imports: any[] = []): ComponentFixture<any>
   {
      document.body.classList.toggle("viz-shell", modern);
      TestBed.configureTestingModule({
         imports: [type],
         providers: [{ provide: FontService, useValue: FONT_SERVICE }]
      });
      TestBed.overrideComponent(type, { set: type === FormatCSSPane ?
         { schemas: [NO_ERRORS_SCHEMA] } : { imports, schemas: [NO_ERRORS_SCHEMA] } });
      const fixture = TestBed.createComponent(type);

      if(footer !== undefined) {
         fixture.componentInstance.footer = footer;
      }

      setup?.(fixture.componentInstance);
      fixture.detectChanges();
      return fixture;
   }

   for(const pane of PANES) {
      describe(pane.name, () => {
         it("footer defaults to false (G-3)", () => {
            document.body.classList.add("viz-shell");
            TestBed.configureTestingModule({ imports: [pane.type],
               providers: [{ provide: FontService, useValue: FONT_SERVICE }] });
            TestBed.overrideComponent(pane.type, { set: { schemas: [NO_ERRORS_SCHEMA] } });
            expect(TestBed.createComponent(pane.type).componentInstance.footer).toBe(false);
         });

         it("renders the footer with a text Apply and no corner icon with footer and Modern " +
            "(C-2b, C-2c)", () => {
               const el: HTMLElement = create(pane.type, true, true, pane.setup).nativeElement;
               const footer = el.querySelector(".popup-editor__container > .fp-footer");

               expect(el.querySelector(".popup-editor__container")!.classList).toContain(PANEL);
               expect(footer).not.toBeNull();
               const apply = footer!.querySelector<HTMLButtonElement>(".btn-primary");
               expect(apply!.textContent!.trim()).toBe("_#(Apply)");
               expect(apply!.type).toBe("button");
               expect(footer!.lastElementChild).toBe(apply);
               expect(el.querySelector(".submit-icon")).toBeNull();
            });

         it("renders the old markup with the corner Apply icon in the classic look (C-13)", () => {
            const el: HTMLElement = create(pane.type, true, false, pane.setup).nativeElement;

            expect(el.querySelector(".fp-footer")).toBeNull();
            expect(el.querySelector(".popup-editor__container")!.classList).not.toContain(PANEL);
            expect(el.querySelector(".popup-editor__button .submit-icon")).not.toBeNull();
         });

         it("renders the old markup when footer is not set, even in the Modern look (C-14, C-15)",
            () => {
               const el: HTMLElement = create(pane.type, undefined, true, pane.setup).nativeElement;

               expect(el.querySelector(".fp-footer")).toBeNull();
               expect(el.querySelector(".popup-editor__container")!.classList).not.toContain(PANEL);
               expect(el.querySelector(".popup-editor__button .submit-icon")).not.toBeNull();
            });

         it("emits onApply from the footer Apply button (C-3)", () => {
            const fixture = create(pane.type, true, true, pane.setup);
            const applied: boolean[] = [];
            fixture.componentInstance.onApply.subscribe((v: boolean) => applied.push(v));
            fixture.nativeElement.querySelector(".fp-footer .btn-primary").click();

            expect(applied).toEqual([true]);
         });
      });
   }

   it("Alignment: Auto is a secondary button left of Apply in the footer and calls setAuto (C-2b, C-3)",
      () => {
         const fixture = create(BindingAlignmentPane, true, true, PANES[1].setup);
         const buttons = fixture.nativeElement.querySelectorAll(".fp-footer button");

         expect(Array.from<HTMLElement>(buttons).map(b => b.textContent!.trim()))
            .toEqual(["_#(Auto)", "_#(Apply)"]);
         expect(buttons[0].classList).toContain("btn-default");
         buttons[0].click();
         expect(fixture.componentInstance.alignmentInfo.halign).toBeNull();
         expect(fixture.componentInstance.alignmentInfo.valign).toBeNull();
         // the old full-width Auto button at the top is gone
         expect(fixture.nativeElement.querySelector(".popup-editor__container > .auto_id"))
            .toBeNull();
      });

   it("Alignment: the old top Auto button stays without footer (C-13)", () => {
      const fixture = create(BindingAlignmentPane, false, true, PANES[1].setup);

      expect(fixture.nativeElement.querySelector(".popup-editor__container > button.auto_id"))
         .not.toBeNull();
   });

   it("Border: Default is a secondary button left of Apply in the footer and calls setDefault " +
      "(C-2b, C-3)", () => {
         const fixture = create(BindingBorderPane, true, true, PANES[2].setup);
         const setDefault = vi.spyOn(fixture.componentInstance, "setDefault")
            .mockImplementation(() => {});
         const buttons = fixture.nativeElement.querySelectorAll(".fp-footer button");

         expect(Array.from<HTMLElement>(buttons).map(b => b.textContent!.trim()))
            .toEqual(["_#(Default)", "_#(Apply)"]);
         expect(buttons[0].classList).toContain("btn-default");
         buttons[0].click();
         expect(setDefault).toHaveBeenCalledTimes(1);
         expect(fixture.nativeElement.querySelector(".popup-editor__container > button.w-100"))
            .toBeNull();
      });

   it("Border: the nested color popup is anchored to the whole card (the .dropdown-pane that holds " +
      "the pane, not the style and color row) and framed (B-2, #84170 criterion 26)", () => {
         const fixture = create(BindingBorderPane, true, true, (p) => {
            p.formatModel = <any> { borderTopColor: "#ABCDEF" };
            p.currentColor = { colorString: "#ABCDEF" };
            p.composerPane = true;
            // the dropdown host's card around the projected pane
            p.host.nativeElement.parentElement.classList.add("dropdown-pane");
         }, [ColorDropdown]);
         const card = fixture.nativeElement.parentElement;
         const dropdown: ColorDropdown = fixture.debugElement.query(By.directive(ColorDropdown))
            .componentInstance;

         expect(card.classList).toContain("dropdown-pane");
         expect(dropdown.popupAnchor).toBe(card);
         expect(dropdown.popupAnchor).not.toBe(fixture.nativeElement.querySelector(".shell-form-row"));
         expect(dropdown.framed).toBe(true);
         // the model holds an upper case hex, the palette cells are lower case
         expect(dropdown.color).toBe("#abcdef");
      });

   it("Border: the Format panel's other four popups keep their shared chrome (#84170 criterion 31)",
      () => {
         for(const pane of [PANES[0], PANES[1], PANES[3], PANES[4]]) {
            TestBed.resetTestingModule();
            const el: HTMLElement = create(pane.type, true, true, pane.setup).nativeElement;

            expect(el.querySelector(".popup-editor__container")!.classList).toContain(PANEL);
            expect(el.querySelector(".popup-editor__container > .fp-footer")).not.toBeNull();
            // nothing of the Border popup's labelled sides leaks into them
            expect(el.querySelector("[role=radiogroup], .border-popup__sides")).toBeNull();
         }
      });

   it("Border: renders the labelled sides, not the 3 x 3 grid, with footer and Modern (#84170)", () => {
      const el: HTMLElement = create(BindingBorderPane, true, true, PANES[2].setup).nativeElement;

      expect(el.querySelector(".border-popup__sides[role=radiogroup]")).not.toBeNull();
      expect(el.querySelector("table.binding-border-table, canvas")).toBeNull();
   });

   it("Border: the nested color popup of any other host keeps today's color popup (C-15)", () => {
      const fixture = create(BindingBorderPane, false, true, (p) => {
         p.formatModel = <any> { borderTopColor: "#ABCDEF" };
         p.currentColor = { colorString: "#ABCDEF" };
         p.composerPane = true;
      }, [ColorDropdown]);
      const dropdown: ColorDropdown = fixture.debugElement.query(By.directive(ColorDropdown))
         .componentInstance;

      expect(dropdown.popupAnchor).toBeNull();
      expect(dropdown.framed).toBe(false);
      expect(dropdown.color).toBe("#ABCDEF");
   });

   it("Format: the decimal chips stay, without the corner Apply (C-2c)", () => {
      const el: HTMLElement = create(FormattingPane, true, true, PANES[3].setup).nativeElement;

      expect(el.querySelector("[data-test='increase-decimal-button']")).not.toBeNull();
      expect(el.querySelector("[data-test='decrease-decimal-button']")).not.toBeNull();
      expect(el.querySelector(".submit-icon")).toBeNull();
   });

   it("Font and CSS: Apply is the only footer button (C-2b)", () => {
      for(const pane of [PANES[0], PANES[4]]) {
         TestBed.resetTestingModule();
         const el: HTMLElement = create(pane.type, true, true, pane.setup).nativeElement;

         expect(el.querySelectorAll(".fp-footer button")).toHaveLength(1);
      }
   });
});
