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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { GraphTypes } from "../../../common/graph-types";
import { ColorPicker } from "../../../widget/color-picker/color-picker.component";
import { ChartEditorService } from "../../services/chart/chart-editor.service";
import { DropHighlightDirective } from "../../widget/drophighlight.directive";
import { ChartHighLowPane } from "./chart-high-low-pane.component";
import { FieldPane } from "./field-pane.component";

@Component({
   selector: "field-pane",
   template: "",
   standalone: true
})
class StubFieldPane {
   @Input() field: any;
   @Input() fieldType: string;
   @Input() isPrimaryField: boolean;
   @Input() displayLabel: string;
   @Input() binding: any;
   @Input() grayedOutValues: string[];
}

@Component({
   selector: "cp-color-picker",
   template: "",
   standalone: true
})
class StubColorPicker {
   @Input() color: string;
   @Output() colorChanged = new EventEmitter<string>();
}

describe("ChartHighLowPane gantt slots", () => {
   let fixture: ComponentFixture<ChartHighLowPane>;
   let editorService: any;

   function render(chartType: number, vizModern: boolean = true, extra: any = {}): string[] {
      fixture = TestBed.createComponent(ChartHighLowPane);
      fixture.componentInstance.bindingModel =
         <any> { chartType: chartType, vizModern: vizModern, ...extra };
      fixture.detectChanges();
      return fixture.debugElement.queryAll(By.directive(StubFieldPane))
         .map(d => d.componentInstance.fieldType);
   }

   function modeSelect(): HTMLSelectElement {
      return fixture.nativeElement.querySelector("select.baseline-mode");
   }

   beforeEach(() => {
      editorService = { changeChartAesthetic: vi.fn() };
      TestBed.configureTestingModule({
         imports: [ChartHighLowPane],
         providers: [{ provide: ChartEditorService, useValue: editorService }]
      })
         .overrideComponent(ChartHighLowPane, {
            remove: { imports: [FieldPane, DropHighlightDirective, ColorPicker] },
            add: { imports: [StubFieldPane, StubColorPicker] }
         });
   });

   it("renders Baseline Start and Baseline End after Progress for a modern Gantt", () => {
      const types = render(GraphTypes.CHART_GANTT);
      expect(types.slice(0, 6)).toEqual(
         ["start", "end", "milestone", "progress", "baselineStart", "baselineEnd"]);

      const panes = fixture.debugElement.queryAll(By.directive(StubFieldPane));
      expect(panes[3].componentInstance.displayLabel).toContain("Progress Measure");
      expect(panes[4].componentInstance.displayLabel).toContain("Date Measure");
      expect(panes[5].componentInstance.displayLabel).toContain("Date Measure");
   });

   it("renders Task ID, Predecessor, Link Type and Lag after Baseline End for a modern Gantt", () => {
      const types = render(GraphTypes.CHART_GANTT);
      expect(types).toEqual(["start", "end", "milestone", "progress", "baselineStart",
         "baselineEnd", "taskId", "predecessor", "linkType", "lag"]);

      const panes = fixture.debugElement.queryAll(By.directive(StubFieldPane));

      for(const i of [6, 7, 8, 9]) {
         expect(panes[i].componentInstance.displayLabel).toContain("Dimension");
      }
   });

   it("does not render the dependency slots on a classic Gantt or a non-Gantt", () => {
      const slots = ["taskId", "predecessor", "linkType", "lag"];

      for(const type of render(GraphTypes.CHART_GANTT, false)) {
         expect(slots).not.toContain(type);
      }

      for(const type of render(GraphTypes.CHART_BAR)) {
         expect(slots).not.toContain(type);
      }
   });

   it("does not render them on a classic Gantt or a non-Gantt", () => {
      expect(render(GraphTypes.CHART_GANTT, false)).toEqual(["start", "end", "milestone"]);
      expect(modeSelect()).toBeNull();
      expect(render(GraphTypes.CHART_BAR)).not.toContain("baselineStart");
      expect(modeSelect()).toBeNull();
   });

   it("shows the color control with Fixed and Same as bar, muted", () => {
      render(GraphTypes.CHART_GANTT, true, { baselineColor: "#336699" });

      const options = Array.from(modeSelect().options).map(o => o.value);
      expect(options).toEqual(["fixed", "follows"]);
      expect(modeSelect().value).toBe("fixed");

      const picker = fixture.debugElement.query(By.directive(StubColorPicker));
      expect(picker.componentInstance.color).toBe("#336699");
   });

   it("uses the default gray in the picker when no color is set", () => {
      render(GraphTypes.CHART_GANTT);
      const picker = fixture.debugElement.query(By.directive(StubColorPicker));
      expect(picker.componentInstance.color).toBe("#999999");
   });

   it("changing the mode or color updates the binding model", () => {
      render(GraphTypes.CHART_GANTT, true, { baselineColor: "#336699" });
      const model: any = fixture.componentInstance.bindingModel;

      fixture.debugElement.query(By.directive(StubColorPicker))
         .componentInstance.colorChanged.emit("#ff0000");
      expect(model.baselineColor).toBe("#ff0000");
      expect(editorService.changeChartAesthetic).toHaveBeenCalledWith("baselineColor");

      fixture.nativeElement.querySelector("button.baseline-reset").click();
      expect(model.baselineColor).toBeNull();

      modeSelect().value = "follows";
      modeSelect().dispatchEvent(new Event("change"));
      fixture.detectChanges();
      expect(model.baselineFollowsBar).toBe(true);
      expect(fixture.debugElement.query(By.directive(StubColorPicker))).toBeNull();

      modeSelect().value = "fixed";
      modeSelect().dispatchEvent(new Event("change"));
      expect(model.baselineFollowsBar).toBe(false);
   });
});
