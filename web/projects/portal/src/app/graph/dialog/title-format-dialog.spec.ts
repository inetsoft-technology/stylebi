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
import { waitForAsync, ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModal, NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { UIContextService } from "../../common/services/ui-context.service";
import { DropDownTestModule } from "../../common/test/test-module";
import { DynamicComboBox } from "../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { TitleFormatDialogModel } from "../model/dialog/title-format-dialog-model";
import { TitleFormatDialog } from "./title-format-dialog.component";
import { TitleFormatPane } from "./title-format-pane.component";
import { HttpClientTestingModule } from "@angular/common/http/testing";

describe("Title Format Dialog Unit Test", () => {
   let createMockTitleFormatDialogModel: (title?: string, labelGap?: number,
      labelGapFollowsDefault?: boolean, rotationHidden?: boolean) => TitleFormatDialogModel =
      (title?: string, labelGap: number = 0, labelGapFollowsDefault?: boolean,
       rotationHidden: boolean = false) => {
      return {
         titleFormatPaneModel: {
            title: title,
            currentTitle: title,
            rotationRadioGroupModel: {
               rotation: ""
            },
            rotationHidden: rotationHidden,
            labelGap: labelGap,
            labelGapFollowsDefault: labelGapFollowsDefault
         },
         oldTitle: ""
      };
   };
   let uiContextService: any;
   let fixture: ComponentFixture<TitleFormatDialog>;
   let titleFormatDialog: TitleFormatDialog;

   beforeEach(waitForAsync(() => {
      uiContextService = {
         isVS: vi.fn(),
         isAdhoc: vi.fn(),
         getDefaultTab: vi.fn(),
         setDefaultTab: vi.fn()
      };

      TestBed.configureTestingModule({
         imports: [
            
            HttpClientTestingModule,FormsModule,
            ReactiveFormsModule,
            NgbModule,
            DropDownTestModule,
            TitleFormatDialog,
            TitleFormatPane,
            DynamicComboBox,
         ],
         
         providers: [{
            provide: UIContextService, useValue: uiContextService
         }, NgbModal],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();
   }));

   //Bug #20473
   it("should revert to default title if clear title text", () => new Promise<void>((done) => {
      uiContextService.isAdhoc.mockImplementation(() => "false");
      let model = createMockTitleFormatDialogModel("state");
      fixture = TestBed.createComponent(TitleFormatDialog);
      titleFormatDialog = <TitleFormatDialog>fixture.componentInstance;
      titleFormatDialog.model = model;
      fixture.detectChanges();

      let titleInput: HTMLInputElement = fixture.nativeElement.querySelector(".axis_title_id dynamic-combo-box input");
      let okBtn: HTMLButtonElement = fixture.nativeElement.querySelector("button.ok_id");
      titleInput.value = "";
      titleInput.dispatchEvent(new Event("input"));
      fixture.detectChanges();

      titleFormatDialog.onCommit.subscribe((titleModel: TitleFormatDialogModel) => {
         expect(titleModel.titleFormatPaneModel.title).toEqual("state");

         done();
      });
      okBtn.click();
   }));

   it("shows the title distance disabled while the default is followed", () => {
      fixture = TestBed.createComponent(TitleFormatDialog);
      fixture.componentInstance.model = createMockTitleFormatDialogModel("state", 4, true);
      fixture.detectChanges();

      const stepper: HTMLInputElement = fixture.nativeElement.querySelector(
         "input[role=spinbutton][aria-label='_#(Title Distance from Axis)']");
      expect(stepper.disabled).toBe(true);
      expect(stepper.getAttribute("aria-valuemin")).toBe("0");
      expect(fixture.nativeElement.querySelector("#titleLabelGapFollowsDefault")).not.toBeNull();
   });

   // Bug #83488, criterion 13: the y and y2 title row of a modern chart is never rotated
   it("shows the rotation group of a title that can be rotated", () => {
      fixture = TestBed.createComponent(TitleFormatDialog);
      fixture.componentInstance.model = createMockTitleFormatDialogModel("state", 4, true, false);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector("rotation-radio-group")).not.toBeNull();
   });

   it("omits the rotation group when the rotation is hidden", () => {
      fixture = TestBed.createComponent(TitleFormatDialog);
      fixture.componentInstance.model = createMockTitleFormatDialogModel("state", 4, true, true);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector("rotation-radio-group")).toBeNull();
   });

   it("hides the follow-default box on a legacy chart", () => {
      fixture = TestBed.createComponent(TitleFormatDialog);
      fixture.componentInstance.model = createMockTitleFormatDialogModel("state", 0, undefined);
      fixture.detectChanges();

      const stepper: HTMLInputElement = fixture.nativeElement.querySelector(
         "input[role=spinbutton][aria-label='_#(Title Distance from Axis)']");
      expect(stepper).not.toBeNull();
      expect(stepper.disabled).toBe(false);
      expect(fixture.nativeElement.querySelector("#titleLabelGapFollowsDefault")).toBeNull();
   });

   it("shows the follow-default box unticked when the author set a value", () => {
      fixture = TestBed.createComponent(TitleFormatDialog);
      fixture.componentInstance.model = createMockTitleFormatDialogModel("state", 6, false);
      fixture.detectChanges();

      const stepper: HTMLInputElement = fixture.nativeElement.querySelector(
         "input[role=spinbutton][aria-label='_#(Title Distance from Axis)']");
      const box: HTMLInputElement =
         fixture.nativeElement.querySelector("#titleLabelGapFollowsDefault");
      expect(box).not.toBeNull();
      expect(box.checked).toBe(false);
      expect(stepper).not.toBeNull();
      expect(stepper.disabled).toBe(false);
   });
});