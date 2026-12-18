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
import { CommonModule } from "@angular/common";
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModal, NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { UIContextService } from "../../common/services/ui-context.service";
import { DropDownTestModule } from "../../common/test/test-module";
import { RecentColorService } from "../../widget/color-picker/recent-color.service";
import { FixedDropdownDirective } from "../../widget/fixed-dropdown/fixed-dropdown.directive";
import { DebounceService } from "../../widget/services/debounce.service";
import { FontService } from "../../widget/services/font.service";
import { LegendFormatDialogModel } from "../model/dialog/legend-format-dialog-model";
import { LegendFormatDialog } from "./legend-format-dialog.component";

// #84567: the footer reason line of the Legend Properties dialog. The only control that can fail
// is the symbol size (6 to 50, the stepper clamps it in the UI), so this is verified here.
const createModel = (): LegendFormatDialogModel => ({
   aliasPaneModel: {aliasList: []},
   legendScalePaneModel: <any> {},
   legendFormatGeneralPaneModel: {
      title: "",
      titleValue: "",
      style: 0,
      fillColor: "",
      position: "",
      alignment: "Start",
      visible: false,
      notShowNull: false,
      notShowNullVisible: false,
      symbolSize: 20,
      gap: 0,
      roundCorners: false,
      symbolRoundCorners: false,
      symbolRoundCornersVisible: true,
      symbolDot: false,
      symbolDotVisible: false,
      padding: {top: 0, left: 4, bottom: 1, right: 4, followsDefault: true}
   },
   dimension: false,
   time: true
});

describe("Legend Format Dialog footer reason (#84567)", () => {
   const TEXT = "_#(js:General tab: symbol size must be between 6 and 50.)";
   let fixture: ComponentFixture<LegendFormatDialog>;
   let dialog: LegendFormatDialog;

   const reasonEl = (): HTMLElement => fixture.nativeElement.querySelector(".dialog-footer-reason");
   const apply = (): HTMLButtonElement =>
      fixture.nativeElement.querySelector(".modal-footer apply-button button");
   const ok = (): HTMLButtonElement =>
      fixture.nativeElement.querySelector(".modal-footer button.btn-primary");

   function setSymbolSize(value: any): void {
      dialog.form.get("formatForm.symbolSize").setValue(value);
      fixture.detectChanges();
   }

   beforeEach(async () => {
      document.body.classList.add("viz-shell");

      await TestBed.configureTestingModule({
         imports: [CommonModule, HttpClientTestingModule, NgbModule, FormsModule,
            ReactiveFormsModule, DropDownTestModule, LegendFormatDialog, FixedDropdownDirective],
         providers: [NgbModal, RecentColorService, FontService, DebounceService, {
            provide: UIContextService,
            useValue: {
               isVS: vi.fn(), isAdhoc: vi.fn().mockReturnValue(false),
               getDefaultTab: vi.fn().mockReturnValue("generalTab"), setDefaultTab: vi.fn()
            }
         }],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();

      fixture = TestBed.createComponent(LegendFormatDialog);
      dialog = fixture.componentInstance;
      dialog.model = createModel();
      fixture.detectChanges();
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
   });

   it("D11: the span is first in the footer, live, and empty when the dialog is valid", () => {
      const footer: HTMLElement = fixture.nativeElement.querySelector(".modal-footer");
      expect(footer.firstElementChild).toBe(reasonEl());
      expect(reasonEl().getAttribute("aria-live")).toBe("polite");
      expect(reasonEl().textContent).toBe("");
      expect(ok().hasAttribute("aria-describedby")).toBe(false);
      expect(ok().disabled).toBe(false);
      expect(apply().disabled).toBe(false);
   });

   [5, 51].forEach(value => {
      it("A2: symbol size " + value + " disables OK and Apply and says why", () => {
         setSymbolSize(value);
         expect(reasonEl().textContent).toBe(TEXT);
         expect(ok().disabled).toBe(true);
         expect(apply().disabled).toBe(true);
         expect(ok().getAttribute("aria-describedby")).toBe(reasonEl().id);
         expect(dialog.isValid()).toBe(false);
      });
   });

   [6, 50].forEach(value => {
      it("A2: symbol size " + value + " is valid, no line", () => {
         setSymbolSize(value);
         expect(reasonEl().textContent).toBe("");
         expect(ok().disabled).toBe(false);
         expect(apply().disabled).toBe(false);
      });
   });

   it("A6: the span is the same node across a state change and OK points at it only with text", () => {
      const span = reasonEl();
      setSymbolSize(5);
      expect(reasonEl()).toBe(span);
      expect(span.textContent).toBe(TEXT);
      expect(ok().getAttribute("aria-describedby")).toBe(span.id);
      setSymbolSize(20);
      expect(reasonEl()).toBe(span);
      expect(span.textContent).toBe("");
      expect(ok().hasAttribute("aria-describedby")).toBe(false);
   });

   it("A11: Classic has no span and no aria-describedby, buttons still follow the check", () => {
      document.body.classList.remove("viz-shell");
      setSymbolSize(5);
      expect(reasonEl()).toBeNull();
      expect(ok().hasAttribute("aria-describedby")).toBe(false);
      expect(ok().disabled).toBe(true);
      expect(apply().disabled).toBe(true);
   });
});
