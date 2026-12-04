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

import { TestUtils } from "../../common/test/test-utils";
import { VSChartModel } from "../model/vs-chart-model";
import { VSUtil } from "./vs-util";

describe("VSUtil.computeBottomTabSelectionTop", () => {
   const tabTop = 500;
   const titleHeight = 20;
   const bodyHeight = 100;

   it("collapsed without search bar: shifts up by titleHeight only", () => {
      expect(VSUtil.computeBottomTabSelectionTop(tabTop, titleHeight, false, bodyHeight, false))
         .toBe(tabTop - titleHeight);
   });

   it("collapsed with search bar: shifts up by titleHeight + searchBar so search clears the tab strip", () => {
      expect(VSUtil.computeBottomTabSelectionTop(tabTop, titleHeight, false, bodyHeight, true))
         .toBe(tabTop - titleHeight - titleHeight);
   });

   it("expanded without search bar: shifts up by titleHeight + bodyHeight", () => {
      expect(VSUtil.computeBottomTabSelectionTop(tabTop, titleHeight, true, bodyHeight, false))
         .toBe(tabTop - titleHeight - bodyHeight);
   });

   it("expanded with search bar: shifts up by titleHeight + bodyHeight + searchBar", () => {
      expect(VSUtil.computeBottomTabSelectionTop(tabTop, titleHeight, true, bodyHeight, true))
         .toBe(tabTop - titleHeight - bodyHeight - titleHeight);
   });
});

describe("VSUtil.replaceObject for a chart", () => {
   // Bug #82566: the tooltip of a point of a large chart is requested with the version of the
   // graph the chart areas were created from, which is not sent again with a new model.
   it("keeps the tooltip version and the lazy tooltip flag of the chart areas", () => {
      const oldModel = TestUtils.createMockVSChartModel("Chart1");
      oldModel.tipVersion = 42;
      oldModel.lazyTips = true;
      const newModel = TestUtils.createMockVSChartModel("Chart1");
      expect(newModel.tipVersion).toBeUndefined();

      const result = <VSChartModel> VSUtil.replaceObject(oldModel, newModel);

      expect(result.tipVersion).toBe(42);
      expect(result.lazyTips).toBe(true);
   });

   it("keeps the string dictionary together with them", () => {
      const oldModel = TestUtils.createMockVSChartModel("Chart1");
      oldModel.stringDictionary = ["a", "b"];
      oldModel.tipVersion = 1;
      const newModel = TestUtils.createMockVSChartModel("Chart1");

      const result = <VSChartModel> VSUtil.replaceObject(oldModel, newModel);

      expect(result.stringDictionary).toEqual(["a", "b"]);
   });
});
