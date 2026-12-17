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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule, UntypedFormGroup } from "@angular/forms";
import { CustomSelectComponent } from "../../widget/custom-select/custom-select.component";
import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
import { ChartPlotOptionsPaneModel } from "../model/dialog/chart-plot-options-pane-model";
import { ChartPlotOptionsPaneComponent } from "./chart-plot-options-pane.component";

function cornerModel(boxCornerOnly: boolean, barCornerRadius: number = 0.1): ChartPlotOptionsPaneModel {
   return <ChartPlotOptionsPaneModel> <any> {
      alpha: 100,
      alphaEnabled: true,
      showValuesVisible: true,
      barCornerRadius,
      barCornerRadiusVisible: true,
      boxCornerOnly,
      barRoundAllCornersVisible: false,
      mapboxStyles: []
   };
}

function render(model: ChartPlotOptionsPaneModel): ComponentFixture<ChartPlotOptionsPaneComponent> {
   const fixture = TestBed.createComponent(ChartPlotOptionsPaneComponent);
   fixture.componentInstance.model = model;
   fixture.componentInstance.form = new UntypedFormGroup({});
   fixture.detectChanges();
   return fixture;
}

function cornerLabel(fixture: ComponentFixture<ChartPlotOptionsPaneComponent>): string {
   const stepper: HTMLElement =
      fixture.nativeElement.querySelector("number-stepper[formcontrolname='barCornerRadius']");
   return stepper.parentElement.querySelector("label").textContent.trim();
}

describe("ChartPlotOptionsPaneComponent corner radius label", () => {
   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [ChartPlotOptionsPaneComponent] });
      // only the stepper is real: it is the form control's value accessor
      TestBed.overrideComponent(ChartPlotOptionsPaneComponent, {
         set: { imports: [FormsModule, ReactiveFormsModule, NumberStepperComponent], schemas: [NO_ERRORS_SCHEMA] }
      });
   });

   it("names the field after the box when it only rounds box plot boxes", () => {
      expect(cornerLabel(render(cornerModel(true)))).toBe("_#(Box Corner Radius)");
   });

   it("keeps the bar name when a bar-family type is present", () => {
      expect(cornerLabel(render(cornerModel(false)))).toBe("_#(Bar Corner Radius)");
   });

   it("names the box in the range warning of a box-only field", () => {
      const fixture = render(cornerModel(true, 0.8));

      expect(fixture.nativeElement.textContent).toContain("_#(viewer.viewsheet.chart.boxCornerRadius.rangeWarning)");
      expect(fixture.nativeElement.textContent).not.toContain("_#(viewer.viewsheet.chart.barCornerRadius.rangeWarning)");
   });

   it("keeps the bar range warning otherwise", () => {
      const fixture = render(cornerModel(false, 0.8));

      expect(fixture.nativeElement.textContent).toContain("_#(viewer.viewsheet.chart.barCornerRadius.rangeWarning)");
   });
});

describe("ChartPlotOptionsPaneComponent tree layout direction", () => {
   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [ChartPlotOptionsPaneComponent] });
      TestBed.overrideComponent(ChartPlotOptionsPaneComponent, {
         set: { imports: [FormsModule, ReactiveFormsModule, NumberStepperComponent, CustomSelectComponent], schemas: [NO_ERRORS_SCHEMA] }
      });
   });

   it("offers Auto first, followed by the four explicit directions", () => {
      const fixture = render(cornerModel(false));

      expect(fixture.componentInstance.treeLayoutOptions.map(o => o.value))
         .toEqual(["AUTO", "TOP_BOTTOM", "BOTTOM_TOP", "LEFT_RIGHT", "RIGHT_LEFT"]);
      expect(fixture.componentInstance.treeLayoutOptions[0].label).toBe("_#(Auto)");
   });

   it("shows the direction field only for a tree and passes the options to it", async () => {
      const hidden = render(cornerModel(false));
      expect(hidden.nativeElement.querySelector("custom-select.tree-layout")).toBeNull();

      const model = cornerModel(false);
      model.treeLayoutVisible = true;
      model.treeLayout = "AUTO";
      const shown = render(model);
      await shown.whenStable();
      shown.detectChanges();
      expect(shown.nativeElement.querySelector("custom-select.tree-layout")).not.toBeNull();
      expect(shown.nativeElement.querySelector("custom-select.tree-layout").textContent)
         .toContain("_#(Auto)");
      expect(model.treeLayout).toBe("AUTO");
   });
});
