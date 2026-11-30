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
import { StaticColorModel, StaticTextureModel } from "../../common/data/visual-frame-model";
import { TestUtils } from "../../common/test/test-utils";
import { ChartAggregateRef } from "../data/chart/chart-aggregate-ref";
import { ChartBindingModel } from "../data/chart/chart-binding-model";
import { GraphUtil } from "./graph-util";

function color(value: string): StaticColorModel {
   const model = new StaticColorModel();
   model.color = value;
   model.defaultColor = value;
   return model;
}

function waterfall(): ChartBindingModel {
   const aref: ChartAggregateRef = TestUtils.createMockChartAggregateRef("Sum(v)");
   aref.view = "Sum(v)";
   aref.colorFrame = color("#518db9");
   aref.summaryColorFrame = color("#7030a0");
   aref.textureFrame = new StaticTextureModel();
   aref.summaryTextureFrame = new StaticTextureModel();

   const model = TestUtils.createMockChartBindingModel();
   model.chartType = GraphTypes.CHART_WATERFALL;
   model.rtchartType = GraphTypes.CHART_WATERFALL;
   model.yfields = [aref];
   return model;
}

// the server localizes a "_#(js:id)" token in the served bundle; a plain string skips the catalog
describe("GraphUtil waterfall summary frame names", () => {
   it("names the waterfall summary colour entry with a catalog token", () => {
      const frames = GraphUtil.getVisualFrames("colorFrame", waterfall());

      expect(frames.map(f => f.name)).toEqual(["Sum(v)", "_#(js:Summary)"]);
      expect(frames[1].summary).toBe(true);
   });

   it("names the waterfall summary texture entry with a catalog token", () => {
      const frames = GraphUtil.getVisualFrames("shapeFrame", waterfall());

      expect(frames.map(f => f.name)).toEqual(["Sum(v)", "_#(js:Summary)"]);
      expect(frames[1].summary).toBe(true);
   });
});
