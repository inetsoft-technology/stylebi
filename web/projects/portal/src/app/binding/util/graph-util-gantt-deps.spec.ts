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
import { GraphTypes } from "../../common/graph-types";
import { TestUtils } from "../../common/test/test-utils";
import { GraphUtil } from "./graph-util";

describe("GraphUtil Gantt dependency slots", () => {
   it("isRefConvertEnabled is false for the dependency slots", () => {
      const field = TestUtils.createMockChartDimensionRef("Task");

      for(const slot of ["taskId", "predecessor", "linkType", "lag"]) {
         expect(GraphUtil.isRefConvertEnabled(GraphTypes.CHART_GANTT, field, slot)).toBe(false);
      }
   });

   it("getAllBindingRefs lists the dependency fields of a Gantt", () => {
      const model = <any> {
         chartType: GraphTypes.CHART_GANTT,
         taskIdField: { name: "t" }, predecessorField: { name: "p" },
         linkTypeField: { name: "k" }, lagField: { name: "l" }
      };

      expect(GraphUtil.getAllBindingRefs(model, false).map(r => r.name)).toEqual(["t", "p", "k", "l"]);
   });
});
