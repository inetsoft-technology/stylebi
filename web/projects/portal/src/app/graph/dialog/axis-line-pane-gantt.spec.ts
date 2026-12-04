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
import { CommonModule } from "@angular/common";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { FormGroup, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { By } from "@angular/platform-browser";
import { NgbModal, NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { DropDownTestModule } from "../../common/test/test-module";
import { RecentColorService } from "../../widget/color-picker/recent-color.service";
import { AxisLinePaneModel } from "../model/dialog/axis-line-pane-model";
import { AxisLinePane } from "./axis-line-pane.component";

/**
 * The time axis of a Gantt takes a date minimum, a date maximum and a major increment. The
 * model keeps the bounds as yyyy-MM-dd calendar dates with no time zone; the server converts
 * them to epoch milliseconds in its own zone.
 */
const createModel: () => AxisLinePaneModel = () => ({
   ignoreNull: false,
   truncate: false,
   logarithmicScale: false,
   showAxisLine: true,
   showAxisLineEnabled: true,
   showTicks: true,
   lineColorEnabled: true,
   reverse: false,
   shared: false,
   lineColor: "#000000",
   minimum: null,
   maximum: null,
   minorIncrement: null,
   increment: null,
   axisType: "bottom_x_axis"
});

describe("AxisLinePane Gantt time axis", () => {
   let fixture: ComponentFixture<AxisLinePane>;

   beforeEach(waitForAsync(() => {
      TestBed.configureTestingModule({
         imports: [
            CommonModule,
            NgbModule,
            FormsModule,
            ReactiveFormsModule,
            DropDownTestModule,
            AxisLinePane
         ],
         providers: [
            NgbModal,
            RecentColorService
         ]
      });
      TestBed.compileComponents();

      fixture = TestBed.createComponent(AxisLinePane);
      fixture.componentInstance.model = createModel();
      fixture.componentInstance.form = new FormGroup({});
      fixture.componentInstance.linear = false;
      fixture.componentInstance.timeSeries = false;
      fixture.componentInstance.outer = false;
      fixture.componentInstance.ganttTime = true;
      fixture.componentInstance.incrementValid = true;
      fixture.componentInstance.minmaxValid = true;
   }));

   it("shows date minimum, date maximum and major increment", () => {
      fixture.detectChanges();

      expect(fixture.debugElement.query(By.css("#ganttMinimum[type=date]"))).toBeTruthy();
      expect(fixture.debugElement.query(By.css("#ganttMaximum[type=date]"))).toBeTruthy();
      expect(fixture.debugElement.query(
         By.css("number-stepper[ng-reflect-name=majorIncrement]"))).toBeTruthy();
      // the numeric (linear) bounds and the minor increment are not shown
      expect(fixture.debugElement.query(
         By.css("number-stepper[ng-reflect-name=minimum]"))).toBeFalsy();
      expect(fixture.debugElement.query(
         By.css("number-stepper[ng-reflect-name=maximum]"))).toBeFalsy();
      expect(fixture.debugElement.query(
         By.css("number-stepper[ng-reflect-name=minorIncrement]"))).toBeFalsy();
      expect(fixture.componentInstance.form.contains("majorIncrement")).toBe(true);
   });

   it("writes a picked date to the model as a yyyy-MM-dd string", () => {
      fixture.detectChanges();
      const min: HTMLInputElement =
         fixture.debugElement.query(By.css("#ganttMinimum")).nativeElement;
      const max: HTMLInputElement =
         fixture.debugElement.query(By.css("#ganttMaximum")).nativeElement;

      min.value = "2026-03-02";
      min.dispatchEvent(new Event("input"));
      max.value = "2026-05-01";
      max.dispatchEvent(new Event("input"));
      fixture.detectChanges();

      expect(<any> fixture.componentInstance.model.minimum).toBe("2026-03-02");
      expect(<any> fixture.componentInstance.model.maximum).toBe("2026-05-01");
   });

   it("shows a stored bound as its date and clears it to null", async () => {
      fixture.componentInstance.model.maximum = <any> "2026-05-01";
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      const max: HTMLInputElement =
         fixture.debugElement.query(By.css("#ganttMaximum")).nativeElement;

      expect(max.value).toBe("2026-05-01");

      max.value = "";
      max.dispatchEvent(new Event("input"));
      fixture.detectChanges();

      expect(fixture.componentInstance.model.maximum).toBeNull();
   });

   it("passes calendar dates through with no time zone shift", () => {
      expect(AxisLinePane.toDateInput("2026-01-09")).toBe("2026-01-09");
      expect(AxisLinePane.toDateInput(null)).toBe("");
      expect(AxisLinePane.toDateInput("")).toBe("");
      expect(AxisLinePane.toDateInput("not a date")).toBe("");
      expect(AxisLinePane.fromDateInput("2026-01-09")).toBe("2026-01-09");
      expect(AxisLinePane.fromDateInput("")).toBeNull();
   });

   it("hides ignore null and truncate on a Gantt time axis", () => {
      fixture.detectChanges();

      expect(fixture.debugElement.query(By.css("#ignoreNull"))).toBeFalsy();
      expect(fixture.debugElement.query(By.css("#truncateLong"))).toBeFalsy();
   });

   it("leaves a non-Gantt time-series axis with only the major increment", () => {
      fixture.componentInstance.ganttTime = false;
      fixture.componentInstance.timeSeries = true;
      fixture.detectChanges();

      expect(fixture.debugElement.query(By.css("#ganttMinimum"))).toBeFalsy();
      expect(fixture.debugElement.query(By.css("#ganttMaximum"))).toBeFalsy();
      expect(fixture.debugElement.query(
         By.css("number-stepper[ng-reflect-name=majorIncrement]"))).toBeTruthy();
   });
});
