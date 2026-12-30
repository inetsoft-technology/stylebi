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
import { By } from "@angular/platform-browser";
import { SizePositionPaneModel } from "../model/size-position-pane-model";
import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
import { SizePositionPane } from "./size-position-pane.component";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";

describe("size position pane unit case", () => {
   let fixture: ComponentFixture<SizePositionPane>;
   let sizePosiitonPane: SizePositionPane;
   let model: SizePositionPaneModel;
   let createModel: (overrides?: Partial<SizePositionPaneModel>) => SizePositionPaneModel = (overrides = {}) => {
      return Object.assign({
         top: 46,
         left: 157,
         width: 210,
         height: 216,
         container: false,
         titleHeight: null,
         cellHeight: null,
         locked: false,
         scaleVertical: false
      }, overrides) as SizePositionPaneModel;
   };

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [ReactiveFormsModule, FormsModule, NgbModule, SizePositionPane]
      }).compileComponents();

      fixture = TestBed.createComponent(SizePositionPane);
      sizePosiitonPane = <SizePositionPane>fixture.componentInstance;
      model = createModel();
   });

   //Bug #18453 size position pane validator.
   it("check the size position pane valid", () => {
      sizePosiitonPane.model = model;
      fixture.detectChanges();
      expect(sizePosiitonPane.form.valid).toBeTruthy();
   });

   //Bug #18354
   it("postion size value valid check", () => {
      model.height = 22.5;
      model.left = 10.5;
      model.width = 23.6;
      model.top = 10.5;
      sizePosiitonPane.model = model;
      fixture.detectChanges();
      let errors = fixture.debugElement.queryAll(By.css("div.shell-alert--danger"));
      expect(errors[0].nativeElement.textContent).toContain("viewer.viewsheet.layout.topValid");
      expect(errors[1].nativeElement.textContent).toContain("viewer.viewsheet.layout.leftValid");
      expect(errors[2].nativeElement.textContent).toContain("viewer.viewsheet.layout.widthValid");
      expect(errors[3].nativeElement.textContent).toContain("viewer.viewsheet.layout.heightValid");
   });

   //Bug #18804
   it("layout pane of image and text should be disable on layout", () => {
      sizePosiitonPane.layoutObject = true;
      sizePosiitonPane.model = model;
      fixture.detectChanges();
      expect(sizePosiitonPane.layoutEnabled).toBeFalsy();

      fixture.debugElement.queryAll(By.css("fieldset input")).forEach(input => {
         expect(input.nativeElement.disabled).toBeTruthy();
      });
   });

   it("should not render a follow-density checkbox when the model does not offer one", () => {
      fixture.componentInstance.model = createModel({titleHeight: 20});
      fixture.detectChanges();
      expect(fixture.debugElement.query(By.css("#titleHeightFollowsDensity"))).toBeNull();
   });

   it("should render the checkbox and disable the stepper while following", () => {
      fixture.componentInstance.model = createModel({titleHeight: 26, titleHeightFollowsDensity: true});
      fixture.detectChanges();
      expect(fixture.debugElement.query(By.css("#titleHeightFollowsDensity"))).not.toBeNull();
      expect(fixture.componentInstance.form.controls["titleHeight"].disabled).toBeTruthy();
   });

   it("should keep the displayed height when the checkbox is cleared", () => {
      fixture.componentInstance.model = createModel({titleHeight: 26, titleHeightFollowsDensity: true});
      fixture.detectChanges();

      fixture.componentInstance.titleHeightFollowChanged(false);
      fixture.detectChanges();

      expect(fixture.componentInstance.model.titleHeightFollowsDensity).toBeFalsy();
      expect(fixture.componentInstance.model.titleHeight).toBe(26);
      expect(fixture.componentInstance.form.controls["titleHeight"].disabled).toBeFalsy();
   });

   it("should keep the stepper disabled when titleHeightEnable is toggled back on while following", () => {
      fixture.componentInstance.model = createModel({titleHeight: 26, titleHeightFollowsDensity: true});
      fixture.componentInstance.titleHeightEnable = true;
      fixture.detectChanges();
      expect(fixture.componentInstance.form.controls["titleHeight"].disabled).toBeTruthy();

      fixture.componentInstance.titleHeightEnable = false;
      fixture.componentInstance.titleHeightEnable = true;

      expect(fixture.componentInstance.form.controls["titleHeight"].disabled).toBeTruthy();
   });

   it("should not render the size checkbox when the model does not offer one", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: null});
      fixture.detectChanges();
      expect(fixture.debugElement.query(By.css("#sizeFollowsDensity"))).toBeNull();
   });

   it("should toggle the model and the width and height controls from the size checkbox", async () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: false});
      fixture.detectChanges();
      await fixture.whenStable();

      const input = fixture.debugElement.query(By.css("#sizeFollowsDensity")).nativeElement;
      const form = fixture.componentInstance.form;
      expect(input.checked).toBe(false);
      expect(form.controls["width"].disabled).toBeFalsy();
      expect(form.controls["height"].disabled).toBeFalsy();

      input.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(fixture.componentInstance.model.sizeFollowsDensity).toBe(true);
      expect(form.controls["width"].disabled).toBeTruthy();
      expect(form.controls["height"].disabled).toBeTruthy();

      input.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(fixture.componentInstance.model.sizeFollowsDensity).toBe(false);
      expect(form.controls["width"].disabled).toBeFalsy();
      expect(form.controls["height"].disabled).toBeFalsy();
   });

   it("should disable width and height while the size follows the density", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: true});
      fixture.detectChanges();
      expect(fixture.debugElement.query(By.css("#sizeFollowsDensity"))).not.toBeNull();
      expect(fixture.componentInstance.form.controls["width"].disabled).toBeTruthy();
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeTruthy();
   });

   it("should re-enable width and height when the size checkbox is cleared", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: true});
      fixture.detectChanges();

      fixture.componentInstance.sizeFollowChanged(false);
      fixture.detectChanges();

      expect(fixture.componentInstance.model.sizeFollowsDensity).toBe(false);
      expect(fixture.componentInstance.form.controls["width"].disabled).toBeFalsy();
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeFalsy();
   });

   it("should keep width and height disabled in a container when the size checkbox is cleared", () => {
      fixture.componentInstance.model = createModel({container: true, sizeFollowsDensity: true});
      fixture.detectChanges();

      fixture.componentInstance.sizeFollowChanged(false);

      expect(fixture.componentInstance.form.controls["width"].disabled).toBeTruthy();
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeTruthy();
   });

   it("should keep width editable while a height-only size follows the density", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: true, densityHeightOnly: true});
      fixture.detectChanges();

      expect(fixture.componentInstance.form.controls["width"].disabled).toBeFalsy();
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeTruthy();
   });

   it("should leave width editable when a height-only size checkbox is ticked", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: false, densityHeightOnly: true});
      fixture.detectChanges();

      fixture.componentInstance.sizeFollowChanged(true);

      expect(fixture.componentInstance.form.controls["width"].disabled).toBeFalsy();
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeTruthy();
   });

   it("should name the checkbox after the content for a card and keep its width editable", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: true, card: true});
      fixture.detectChanges();
      const label = () => fixture.nativeElement
         .querySelector("label[for=sizeFollowsDensity]").textContent.trim();

      expect(label()).toBe("_#(js:composer.vs.followContent)");
      expect(fixture.componentInstance.form.controls["width"].disabled).toBeFalsy();
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeTruthy();

      fixture.componentInstance.sizeFollowChanged(false);
      expect(fixture.componentInstance.form.controls["height"].disabled).toBeFalsy();
   });

   it("should keep the density label of any other object", () => {
      fixture.componentInstance.model = createModel({sizeFollowsDensity: true});
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector("label[for=sizeFollowsDensity]")
         .textContent.trim()).toBe("_#(js:composer.vs.followDefaultDensity)");
   });
});
