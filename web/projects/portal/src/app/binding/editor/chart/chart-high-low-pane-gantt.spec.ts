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
import { By } from "@angular/platform-browser";
import { GraphTypes } from "../../../common/graph-types";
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

describe("ChartHighLowPane gantt slots", () => {
   let fixture: ComponentFixture<ChartHighLowPane>;

   function render(chartType: number, vizModern: boolean = true): string[] {
      fixture = TestBed.createComponent(ChartHighLowPane);
      fixture.componentInstance.bindingModel = <any> { chartType: chartType, vizModern: vizModern };
      fixture.detectChanges();
      return fixture.debugElement.queryAll(By.directive(StubFieldPane))
         .map(d => d.componentInstance.fieldType);
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [ChartHighLowPane] })
         .overrideComponent(ChartHighLowPane, {
            remove: { imports: [FieldPane, DropHighlightDirective] },
            add: { imports: [StubFieldPane] }
         });
   });

   it("renders a Progress row after Milestone for a Gantt", () => {
      const types = render(GraphTypes.CHART_GANTT);
      expect(types).toEqual(["start", "end", "milestone", "progress"]);

      const pane = fixture.debugElement.queryAll(By.directive(StubFieldPane))[3];
      expect(pane.componentInstance.displayLabel).toContain("Progress Measure");
   });

   it("does not render a Progress row for a classic Gantt", () => {
      expect(render(GraphTypes.CHART_GANTT, false)).toEqual(["start", "end", "milestone"]);
   });

   it("does not render it for a non-Gantt", () => {
      expect(render(GraphTypes.CHART_BAR)).not.toContain("progress");
   });
});
