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
import { Component, Input } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { GraphTypes } from "../../../common/graph-types";
import { TestUtils } from "../../../common/test/test-utils";
import { ChartBindingModel } from "../../data/chart/chart-binding-model";
import { ChartGeoRef } from "../../data/chart/chart-geo-ref";
import { ChartDataEditor } from "./chart-data-editor.component";
import { ChartDataPane } from "./chart-data-pane.component";

@Component({
   selector: "chart-data-editor",
   template: ""
})
class ChartDataEditorStub {
   @Input() fieldType: string;
   @Input() refs: unknown[];
   @Input() bindingModel: ChartBindingModel;
   @Input() grayedOutValues: string[];
}

// the bound field as the server sends it after a chart type switch, without layer and mapping
function geoField(name: string): ChartGeoRef {
   return Object.assign(new ChartGeoRef(), TestUtils.createMockChartDimensionRef(name), {
      name: name,
      option: {layerValue: null, mapping: null}
   });
}

function geoCol(name: string, layerValue: string, mapType: string = "U.S."): ChartGeoRef {
   return Object.assign(new ChartGeoRef(), {
      name: name,
      option: {layerValue: layerValue, mapping: {type: mapType} as any}
   });
}

function createModel(geoFields: ChartGeoRef[], geoCols: ChartGeoRef[]): ChartBindingModel {
   const model = TestUtils.createMockChartBindingModel();
   model.chartType = GraphTypes.CHART_MAP;
   model.mapType = "";
   model.geoFields = geoFields;
   model.geoCols = geoCols;
   return model;
}

describe("ChartDataPane city parent hint", () => {
   let fixture: ComponentFixture<ChartDataPane>;

   beforeEach(() => {
      TestBed.configureTestingModule({imports: [ChartDataPane]})
         .overrideComponent(ChartDataPane, {
            remove: {imports: [ChartDataEditor]},
            add: {imports: [ChartDataEditorStub]}
         });
      fixture = TestBed.createComponent(ChartDataPane);
   });

   function hint(model: ChartBindingModel): string {
      fixture.componentRef.setInput("bindingModel", model);
      fixture.detectChanges();
      const element = fixture.nativeElement.querySelector(".city-parent-hint");
      return element ? element.textContent : null;
   }

   it("should show the hint for a city field without a parent, and hide it once bound", () => {
      const cols = [geoCol("city", "1001"), geoCol("state", "2")];

      expect(hint(createModel([geoField("city")], cols))).toContain("add a state field");
      expect(hint(createModel([geoField("state"), geoField("city")], cols))).toBeNull();
      expect(hint(createModel([geoField("city")], cols))).toContain("add a state field");
   });

   it("should read the layer from the geographic column, not the bound field", () => {
      const state = geoField("state");
      state.option.layerValue = "1001";
      const model = createModel([state, geoField("city")],
         [geoCol("state", "2"), geoCol("city", "1001")]);

      expect(hint(model)).toBeNull();
   });

   it("should not treat a zip field as a parent", () => {
      const model = createModel([geoField("zip"), geoField("city")],
         [geoCol("zip", "1002"), geoCol("city", "1001")]);

      expect(hint(model)).toContain("add a state field");
   });

   it("should name the parent area by the mapping type of the city column", () => {
      expect(hint(createModel([geoField("city")], [geoCol("city", "1001", "Canada")])))
         .toContain("add a province field");
      expect(hint(createModel([geoField("city")], [geoCol("city", "1001", "World")])))
         .toContain("add a country field");
   });

   it("should show no hint without a city field or for a chart that is not a map", () => {
      expect(hint(createModel([geoField("state")], [geoCol("state", "2")]))).toBeNull();

      const model = createModel([geoField("city")], [geoCol("city", "1001")]);
      model.chartType = GraphTypes.CHART_BAR;
      expect(hint(model)).toBeNull();
   });
});
