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
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { GraphTypes } from "../../common/graph-types";
import { TestUtils } from "../../common/test/test-utils";
import { DrillLevel } from "../../composer/data/vs/drill-level";
import { Axis } from "../../graph/model/axis";
import { ChartRegion } from "../../graph/model/chart-region";
import { Legend } from "../../graph/model/legend";
import { Plot } from "../../graph/model/plot";
import { Title } from "../../graph/model/title";
import {
   BindingContextProviderFactory, ComposerContextProviderFactory, ContextProvider,
   ViewerContextProviderFactory, VSWizardContextProviderFactory,
   VSWizardPreviewContextProviderFactory
} from "../context-provider.service";
import { VSChartModel } from "../model/vs-chart-model";
import { ChartActions } from "./chart-actions";

describe("ChartActions", () => {
   const createModel: () => VSChartModel = () => {
      return TestUtils.createMockVSChartModel("Chart1");
   };

   const popService: any = { getPopComponent: vi.fn() };
   const composerContext = ComposerContextProviderFactory();
   const bindingContext = BindingContextProviderFactory(false);
   const viewerContext = ViewerContextProviderFactory(false);
   popService.getPopComponent.mockImplementation(() => "");

   const createRegion: () => ChartRegion = () => {
      return {
         segTypes: [],
         pts: [],
         centroid: null,
         index: -1,
         tipIdx: -1,
         metaIdx: 0,
         rowIdx: 0,
         valIdx: -1,
         hyperlinks: [],
         noselect: false,
         grouped: false,
         boundaryIdx: -1,
         vertical: false,
      };
   };

   const createRegionWithMeasure: () => ChartRegion = () => {
      return {
         segTypes: [],
         pts: [],
         centroid: null,
         index: -1,
         tipIdx: -1,
         metaIdx: 0,
         rowIdx: 0,
         valIdx: -1,
         hyperlinks: [],
         noselect: false,
         grouped: false,
         boundaryIdx: -1,
         vertical: false,
      };
   };

   const selectMeasureBar: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Plot> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [],
            secondary: false,
            xboundaries: [],
            yboundaries: [],
            showReferenceLine: false,
            showPlotResizers: false,
         },
         regions: [ createRegionWithMeasure() ]
      };
      model.regionMetaDictionary = [{meaIdx: 0, hasMeasure: true}];
   };

   const selectXAxis: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "bottom_x_axis",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [ createRegion() ],
            secondary: false
         },
         regions: [
            createRegion()]
      };
      model.stringDictionary = ["Label"];
   };

   const selectMultiXAxis: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "bottom_x_axis",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [ createRegion() ],
            secondary: false
         },
         regions: [
            createRegion(),
            createRegion() ]
      };
      model.stringDictionary = ["Label"];
   };

   const selectLegendContent: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Legend> {
            areaName: "legend_content",
            titleLabel: "legend",
            aestheticType: ""
         },
         regions: [ createRegion() ]
      };
      model.stringDictionary = ["Label"];
   };

   const selectXTitle: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Title> {
            areaName: "x_title"
         },
         regions: [ createRegion() ]
      };
   };

   const selectPlot: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Plot> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [],
            secondary: false,
            xboundaries: [],
            yboundaries: [],
            showReferenceLine: false,
            showPlotResizers: false,
         },
          regions: [ ]
      };
   };

   const selectYAxis: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "left_y_axis",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [ ],
            secondary: false
         },
         regions: [
            createRegionWithMeasure() ]
      };
      model.regionMetaDictionary[0].hasMeasure = true;
   };

   const selectVO: (model: VSChartModel) => void = (model) => {
      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [],
            secondary: false
         },
         regions: []
      };
   };

   //Bug #10833 do not show hyperlink for measure axis
   //Bug #17156, group should be visible when select multi x axis label.
   it("should show hyperlink for dimension axes", () => {
      const model: VSChartModel = createModel();
      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "bottom_x_axis",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [ createRegion() ],
            secondary: false
         },
         regions: [
            createRegion(),
            createRegion()
         ]
      };
      model.stringDictionary = ["Label"];
      model.regionMetaDictionary = [{dimIdx: 0, meaIdx: -1, colIdx: 0}];
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      expect(menuActions[1].actions[0].id()).toBe("chart axis-hyperlink");
      expect(menuActions[1].actions[0].visible()).toBeTruthy();

      // for Bug #17156, group should be visible when select multi x axis label.
      expect(menuActions[3].actions[0].id()).toBe("chart group");
      expect(menuActions[3].actions[0].visible()).toBeTruthy();
   });

   // Bug #78481, group items isn't supported on a relation chart node color/size legend
   it("should hide group items on a node legend", () => {
      const model: VSChartModel = createModel();
      const legend = <Legend> {
         areaName: "legend_content",
         titleLabel: "State",
         aestheticType: "Color",
         nodeAesthetic: false
      };
      model.chartSelection = {
         chartObject: legend,
         regions: [ createRegion(), createRegion() ]
      };
      model.stringDictionary = ["State"];
      model.regionMetaDictionary = [{dimIdx: 0, meaIdx: -1, colIdx: 0}];
      const actions = new ChartActions(model, popService, viewerContext);
      const group = actions.menuActions[3].actions[0];
      expect(group.id()).toBe("chart group");
      expect(group.visible()).toBe(true);

      legend.nodeAesthetic = true;
      expect(group.visible()).toBe(false);
   });

   //Bug #16468 do not show hyperlink/highlight option if there is no measure field
   //Bug #20927
   it("should not show hyperlink/highlight on plot region not containing measure", () => {
      const model: VSChartModel = createModel();
      model.chartSelection = {
         chartObject: <Plot> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [],
            secondary: false,
            xboundaries: [],
            yboundaries: [],
            showReferenceLine: false,
            showPlotResizers: false,
         },
         regions: [ createRegion() ]
      };
      model.stringDictionary = ["Label"];
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      expect(menuActions[1].actions[1].visible()).toBeFalsy();
      // expect(menuActions[1].actions[2].visible()).toBeFalsy();
   });

   // Bug #76577, target line labels are non-interactive decorations and should not
   // offer the Highlight menu item since configuring it has no rendering effect.
   it("should not show highlight action when a target line label is selected", () => {
      const model: VSChartModel = createModel();
      model.chartType = GraphTypes.CHART_BAR;
      model.chartSelection = {
         chartObject: <Plot> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [],
            secondary: false,
            xboundaries: [],
            yboundaries: [],
            showReferenceLine: false,
            showPlotResizers: false,
         },
         regions: [ createRegion() ]
      };
      model.regionMetaDictionary = [{areaType: "label", hasMeasure: false}];
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      const action = menuActions[1].actions[3];
      expect(action.id()).toBe("chart highlight");
      expect(action.visible()).toBeFalsy();
   });

   // Bug #17179
   it("should have visible title property action when axis title is selected", () => {
      const model = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      expect(menuActions).toBeTruthy();

      const action = menuActions[0].actions[3];
      expect(action.id()).toBe("chart title-properties");
      expect(action.visible()).toBe(false);

      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "x2_title",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [ createRegion() ],
            secondary: false
         },
         regions: [
            createRegion(),
            createRegion()
         ]
      };

      expect(action.visible()).toBe(true);
   });

   // Bug #17201
   it("should not show the filter menu action on a stock, candle, or map chart when vo is selected", () => {
      const model = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      expect(menuActions).toBeTruthy();

      const action = menuActions[2].actions[1];
      expect(action.id()).toBe("chart filter");
      expect(action.visible()).toBe(false);

      model.chartType = GraphTypes.CHART_BAR;
      let region = createRegionWithMeasure();
      model.regionMetaDictionary = [{areaType: "vo", hasMeasure: true}];
      selectVO(model);
      model.chartSelection.regions = [region];

      model.adhocFilterEnabled = true;
      expect(action.visible()).toBe(true);

      model.chartType = GraphTypes.CHART_STOCK;
      model.plotHighlightEnabled = false;
      expect(action.visible()).toBe(false);

      model.chartType = GraphTypes.CHART_CANDLE;
      expect(action.visible()).toBe(false);
      //bug #18147, candle chart hyperlink menu
      expect(menuActions[1].actions[0].visible()).toBeFalsy();
      // unsupport now by milk
      // expect(menuActions[1].actions[1].visible()).toBeTruthy();

      model.chartType = GraphTypes.CHART_MAP;
      expect(action.visible()).toBe(false);
   });

   // Bug #17187 should display annotation action when in viewer and has security
   it("should display annotation action when in viewer with has security and not maximize mode", () => {
      const model = createModel();
      const actions = new ChartActions(model, popService, viewerContext, true);
      const menuActions = actions.menuActions;
      expect(menuActions).toBeTruthy();

      expect(TestUtils.toString(menuActions[5].actions[0].label())).toBe("Annotate Component");
      expect(menuActions[5].actions[0].visible()).toBeTruthy();

      model.chartType = GraphTypes.CHART_BAR;
      selectMeasureBar(model);
      expect(TestUtils.toString(menuActions[5].actions[0].label())).toBe("Annotate Point");
      expect(menuActions[5].actions[0].visible()).toBeTruthy();

      // Bug #18082 should not dispaly annotation action when in maximize mode
      model.maxMode = true;
      expect(menuActions[5].actions[0].visible()).toBeFalsy();

      // bug #18125 should display annotate component when select vo text
      model.maxMode = false;
      model.showValues = true;
      model.regionMetaDictionary = [{colIdx: 0, areaType: "text", hasMeasure: true}],
      model.chartSelection.regions = [{
         segTypes: [],
         pts: [],
         centroid: null,
         index: -1,
         tipIdx: -1,
         metaIdx: 0,
         rowIdx: 0,
         valIdx: -1,
         hyperlinks: [],
         noselect: false,
         grouped: false,
         boundaryIdx: -1,
      }];
      expect(TestUtils.toString(menuActions[5].actions[0].label())).toBe("Annotate Component");

      // Bug #21151 should not display annotate action when assembly is not enabled
      model.enabled = false;
      expect(menuActions[5].actions[0].visible()).toBeFalsy();
   });

   // Bug #16823
   it("should not show the filter menu action on a viewer when no container", () => {
      const model = createModel();
      const actions = new ChartActions(model, popService, viewerContext);
      const menuActions = actions.menuActions;
      const action = menuActions[2].actions[1];

      model.adhocFilterEnabled = false;
      selectPlot(model);
      expect(action.visible()).toBe(false);
   });

   // Bug #17718 Don't show filter if plot selection does not contain a measure
   it("should not show the filter menu action plot does not contain measure", () => {
      const model = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      expect(menuActions).toBeTruthy();

      const action = menuActions[2].actions[1];
      expect(action.id()).toBe("chart filter");
      expect(action.visible()).toBe(false);

      model.chartType = GraphTypes.CHART_BAR;
      model.chartSelection = {
         chartObject: <Axis> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [ createRegionWithMeasure() ],
            secondary: false
         },
         regions: [ createRegionWithMeasure() ]
      };

      model.regionMetaDictionary = [{dimIdx: -1, meaIdx: 1, colIdx: 1, hasMeasure: true}];
      model.adhocFilterEnabled = true;
      expect(action.visible()).toBe(true);

      model.regionMetaDictionary[0].hasMeasure = false;

      expect(action.visible()).toBe(false);
   });

   // broken chart menus test temporarily, the date comparison feature is doing.
   // will update this test after finish the feature
   it("check status of menu actions and toolbar actions in composer", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: true },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: true },
            { id: "vs-object cut", visible: true },
            { id: "vs-object remove", visible: true },
            { id: "vs-object group", visible: true },
            { id: "vs-object ungroup", visible: true }
         ],
         [
            { id: "vs-object bring-forward", visible: true },
            { id: "vs-object bring-to-front", visible: true },
            { id: "vs-object send-backward", visible: true },
            { id: "vs-object send-to-back", visible: true }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: true }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      model.regionMetaDictionary = [{dimIdx: 0, meaIdx: -1, colIdx: 0}];

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //bug #17528, #17902, should display filter and show details in composer when select xAxis
      selectXAxis(model);
      model.adhocFilterEnabled = true;
      expect(menuActions[2].actions[1].visible()).toBe(true);
      expect(toolbarActions[1].actions[6].visible()).toBe(true);

      //bug #18149, should not display hyperlink and highlight when select legend of map chart
      model.chartType = GraphTypes.CHART_MAP;
      selectLegendContent(model);
      expect(menuActions[1].actions[1].visible()).toBe(false);
      expect(menuActions[1].actions[3].visible()).toBe(false);
   });

   it("check status of menu actions and toolbar actions in binding", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: true },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: true },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, bindingContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //bug #20958
      model.maxMode = true;
      expect(toolbarActions[1].actions[9].visible()).toBeFalsy();
      expect(toolbarActions[1].actions[10].visible()).toBeTruthy();
   });

   it("check status of menu actions and toolbar actions in viewer and preview", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: true },
            { id: "chart show-format-pane", visible: true },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: true },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      //check status in viewer
      const model1 = createModel();
      const actions1 = new ChartActions(model1, popService, viewerContext);
      const menuActions1 = actions1.menuActions;
      const toolbarActions1 = actions1.toolbarActions;

      expect(menuActions1).toMatchSnapshot();
      expect(toolbarActions1).toMatchSnapshot();

      //bug #18563, chart Edit should support in viewer
      model1.enableAdhoc = true;
      // const editAction =
      //    toolbarActions1[0].actions.find((action) => action.id() === "chart edit");

      const editAction = toolbarActions1[0].actions[toolbarActions1[0].actions.length - 1];
      expect(editAction.visible()).toBeTruthy();

      const expectedMenu2 = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: true },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      //check status in preview
      const model = createModel();
      const actions2 = new ChartActions(model, popService, ViewerContextProviderFactory(true));
      const menuActions2 = actions2.menuActions;
      const toolbarActions2 = actions2.toolbarActions;

      expect(menuActions2).toMatchSnapshot();
      expect(toolbarActions2).toMatchSnapshot();

      //bug #18019, should display filter in preview when select bar
      model.adhocFilterEnabled = true;
      model.chartType = GraphTypes.CHART_BAR;
      selectMeasureBar(model);
      expect(menuActions2[2].actions[1].visible()).toBe(true);

      //Bug #71598, should display filter when in max mode
      model.maxMode = true;
      expect(menuActions2[2].actions[1].visible()).toBe(true);
   });

   it("check status of menu actions and toolbar actions in composer when select measure bar", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: true },
            { id: "chart highlight", visible: true },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: true },
            { id: "chart filter", visible: true }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: true },
            { id: "vs-object cut", visible: true },
            { id: "vs-object remove", visible: true },
            { id: "vs-object group", visible: true },
            { id: "vs-object ungroup", visible: true }
         ],
         [
            { id: "vs-object bring-forward", visible: true },
            { id: "vs-object bring-to-front", visible: true },
            { id: "vs-object send-backward", visible: true },
            { id: "vs-object send-to-back", visible: true }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: true },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: true },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: true },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: true },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: true }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      model.chartType = GraphTypes.CHART_BAR;
      selectMeasureBar(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //bug ##18553, setActionVisible function
      model.actionNames =
         ["Properties", "Filter", "Brush", "Zoom Chart", "Exclude Data", "Show Data", "Show Details"];
      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
      model.actionNames = [];

      //Bug #19225 add clear brush/zoom to right menu
      // model.brushed = true;
      // expect(menuActions[1].actions[4].visible()).toBe(true);
      model.brushed = false;
      model.zoomed = true;
      expect(menuActions[1].actions[3].visible()).toBe(true);
      model.zoomed = false;
   });

   //bug #17587, group should be visible when select multiple axis
   it("check status of menu actions and toolbar actions in viewer when select multiple bottom xAxis", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: true },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: true },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: true },
            { id: "chart show-format-pane", visible: true },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: true },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: true },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: true },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: true },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: true },
            { id: "chart open-max-mode", visible: true },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, viewerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      selectMultiXAxis(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions in preview when select xTitle", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: true },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: true },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: true },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: true },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, ViewerContextProviderFactory(true));
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      selectXTitle(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions in binding when select legend content", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: true },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: true },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: true },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: true },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: true },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: true },
            { id: "chart open-max-mode", visible: true },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: true },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, bindingContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      selectLegendContent(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions in viewer when select plot area", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: true },
            { id: "chart show-format-pane", visible: true },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: true },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, viewerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      selectPlot(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions in composer when select yAxis", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: true },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: true },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: true },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: true },
            { id: "vs-object cut", visible: true },
            { id: "vs-object remove", visible: true },
            { id: "vs-object group", visible: true },
            { id: "vs-object ungroup", visible: true }
         ],
         [
            { id: "vs-object bring-forward", visible: true },
            { id: "vs-object bring-to-front", visible: true },
            { id: "vs-object send-backward", visible: true },
            { id: "vs-object send-to-back", visible: true }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: true }
         ]
      ];

      const model = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      model.chartType = GraphTypes.CHART_BAR;
      selectYAxis(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("shows rich title only for the selected title of a marked chart in the composer", () => {
      const find = (actions: ChartActions) => actions.menuActions
         .reduce((all, g) => all.concat(g.actions), [])
         .find(a => a.id() === "chart rich-title");
      const make = (ctx: ContextProvider, titleSelected: boolean, vizModern: boolean) => {
         const model = createModel();
         model.titleSelected = titleSelected;
         model.vizModern = vizModern;
         return find(new ChartActions(model, popService, ctx));
      };

      const action = make(composerContext, true, true);
      expect(TestUtils.toString(action.label())).toEqual("Rich Title");
      expect(action.visible()).toBe(true);
      expect(make(composerContext, true, false).visible()).toBe(false);
      expect(make(composerContext, false, true).visible()).toBe(false);
      expect(make(viewerContext, true, true).visible()).toBe(false);
      expect(make(VSWizardContextProviderFactory(), true, true).visible()).toBe(false);
      expect(make(VSWizardPreviewContextProviderFactory(), true, true).visible()).toBe(false);
   });

   it("shows the footer for a marked chart in the composer, whatever is selected", () => {
      const make = (ctx: ContextProvider, vizModern: boolean, titleSelected = false) => {
         const model = createModel();
         model.titleSelected = titleSelected;
         model.vizModern = vizModern;
         return new ChartActions(model, popService, ctx);
      };
      const find = (actions: ChartActions) => actions.menuActions
         .reduce((all, g) => all.concat(g.actions), []).find(a => a.id() === "chart footer");

      expect(find(make(composerContext, true)).label()).toEqual("_#(js:chartFooter.menu)");
      expect(find(make(composerContext, true)).visible()).toBe(true);
      expect(find(make(composerContext, true, true)).visible()).toBe(true);
      expect(find(make(composerContext, false)).visible()).toBe(false);
      expect(find(make(viewerContext, true)).visible()).toBe(false);
      expect(find(make(ViewerContextProviderFactory(true), true)).visible()).toBe(false);
      expect(find(make(BindingContextProviderFactory(true), true)).visible()).toBe(false);
      expect(find(make(VSWizardContextProviderFactory(), true)).visible()).toBe(false);
      expect(find(make(VSWizardPreviewContextProviderFactory(), true)).visible()).toBe(false);

      const annotated = make(composerContext, true);
      vi.spyOn(<any> annotated, "annotationsSelected", "get").mockReturnValue(true);
      expect(find(annotated).visible()).toBe(false);

      const ids = make(composerContext, true).menuActions
         .reduce((all, g) => all.concat(g.actions), []).map(a => a.id());
      expect(ids.indexOf("chart footer")).toBe(ids.indexOf("chart rich-title") + 1);
   });

   //Bug #17710，#18532 should not show filter when click text measure
   it("should not show filter item when click text measure", () => {
      const model = createModel();
      const actions = new ChartActions(model, popService, ViewerContextProviderFactory(true));
      const menuActions = actions.menuActions;
      let filter = menuActions[2].actions[1];

      let region = createRegionWithMeasure();
      model.regionMetaDictionary = [{areaType: "text", hasMeasure: true}];
      selectVO(model);
      model.chartSelection.regions = [region];
      expect(TestUtils.toString(filter.label())).toEqual("Filter");
      expect(filter.visible()).toBeFalsy();
   });

   //bug #18553, setActionVisible function
   it("check status of menu actions and toolbar actions in viewer and preview when use setActionVisible", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: false },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: false },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: false },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      model.enableAdhoc = true;
      model.chartType = GraphTypes.CHART_BAR;
      selectMeasureBar(model);
      model.actionNames = ["Properties", "Save Image As", "Format", "Filter", "Brush",
         "Zoom Chart", "Exclude Data", "Show Data", "Show Details", "Open Max Mode", "Edit"];

      //check in viewer
      const actions1 = new ChartActions(model, popService, viewerContext);
      const menuActions1 = actions1.menuActions;
      const toolbarActions1 = actions1.toolbarActions;

      expect(menuActions1).toMatchSnapshot();
      expect(toolbarActions1).toMatchSnapshot();

      //check status in preview
      const actions2 = new ChartActions(model, popService, ViewerContextProviderFactory(true));
      const menuActions2 = actions2.menuActions;
      const toolbarActions2 = actions2.toolbarActions;

      expect(menuActions2).toMatchSnapshot();
      expect(toolbarActions2).toMatchSnapshot();
   });

   //bug #18521, should display highlight when select plot area in composer
   it("check status of menu actions and toolbar actions in composer when select plot area", () => {
      const expectedMenu = [
         [
            { id: "chart axis-properties", visible: false },
            { id: "chart legend-properties", visible: false },
            { id: "chart properties", visible: true },
            { id: "chart title-properties", visible: false },
            { id: "chart show-format-pane", visible: true },
            { id: "chart hide-title", visible: false },
            { id: "chart show-title", visible: false },
            { id: "chart hide-axis", visible: false },
            { id: "chart hide-legend", visible: false },
            { id: "chart save-image-as", visible: false },
            { id: "chart show-format-pane", visible: false },
            { id: "chart resize-plot", visible: false },
            { id: "chart reset-size", visible: false },
         ],
         [
            { id: "chart axis-hyperlink", visible: false },
            { id: "chart plot-hyperlink", visible: false },
            { id: "chart highlight", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart clear-brush", visible: false }
         ],
         [
            { id: "chart conditions", visible: true },
            { id: "chart filter", visible: false }
         ],
         [
            { id: "chart group", visible: false },
            { id: "chart rename", visible: false },
            { id: "chart ungroup", visible: false }
         ],
         [
            { id: "chart show-titles", visible: false },
            { id: "chart show-axes", visible: false },
            { id: "chart show-legends", visible: false }
         ],
         [
            { id: "chart annotate", visible: false }
         ],
         [
            { id: "vs-object copy", visible: true },
            { id: "vs-object cut", visible: true },
            { id: "vs-object remove", visible: true },
            { id: "vs-object group", visible: true },
            { id: "vs-object ungroup", visible: true }
         ],
         [
            { id: "vs-object bring-forward", visible: true },
            { id: "vs-object bring-to-front", visible: true },
            { id: "vs-object send-backward", visible: true },
            { id: "vs-object send-to-back", visible: true }
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: false },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: true }
         ]
      ];

      const model = createModel();
      selectPlot(model);
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   //Bug #19986 should not display menu action when as data tip component
   //Bug #20068 should not display some toolbar when as data tip component
   it("should not display menu action and some toolbar action when as data tip component", () => {
      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: true },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const dataTipService: any = { isDataTip: vi.fn() };
      dataTipService.isDataTip.mockImplementation(() => true);
      const model = createModel();
      selectMeasureBar(model);
      const actions = new ChartActions(model, popService, viewerContext, false, null, dataTipService);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions.length).toBe(0);
      expect(toolbarActions).toMatchSnapshot();
   });

   //Bug #20223 should not display Reset Size when size not changed
   //Bug #20764 should display Reset Size for facet pie chart
   //Bug #20611 should not display Reset Size for pie chart
   //Bug #20271
   it("check Reset Size menu action", () => {
      const dataTipService: any = { isDataTip: vi.fn() };
      dataTipService.isDataTip.mockImplementation(() => false);
      const model: VSChartModel = Object.assign({
         notAuto: false,
         maxMode: false,
         showValues: false,
         brushed: false,
         zoomed: false,
         hasFlyovers: false,
         flyOnClick: false,
         dataTipOnClick: false,
         axes: [],
         facets: [],
         legends: [],
         plot: null,
         titles: [],
         stringDictionary: [],
         regionMetaDictionary: [{colIdx: 0}],
         axisHidden: false,
         titleHidden: false,
         legendHidden: false,
         legendOption: null,
         chartSelection: null,
         initialWidthRatio: 1,
         widthRatio: 3,
         initialHeightRatio: 1,
         heightRatio: 2,
         resized: true,
         verticallyResizable: false,
         horizontallyResizable: false,
         plotHighlightEnabled: true,
         maxHorizontalResize: 20,
         maxVerticalResize: 20,
         mapInfo: false,
         hyperlinks: null,
         legendsBounds: null,
         contentBounds: null,
         titleLane: false,
         titleLaneHeight: 0,
         chartType: 0,
         multiStyles: false,
         adhocContainerPresent: false,
         enableAdhoc: false,
         showPlotResizers: false,
         showResizePreview: false,
         titleFormat: TestUtils.createMockVSFormatModel(),
         title: "",
         titleVisible: false,
         titleSelected: false,
         clearCanvasSubject: null,
         editedByWizard: false,
         filterFields: [],
         axisFields: [],
         aestheticFields: [],
         trendComparisonAggrNames: [],
         wordCloud: false,
         customPeriod: false,
         dateComparisonEnabled: false,
         dateComparisonDefined: false,
         appliedDateComparison: false,
         dateComparisonDescription: ""
      }, TestUtils.createMockVSObjectModel("VSChart", "chart1"));

      const actions = new ChartActions(model, popService, composerContext, false, null, dataTipService);
      const menuActions = actions.menuActions;

      expect(TestUtils.toString(menuActions[0].actions[11].label())).toBe("Show Hyperlinks");
      expect(menuActions[0].actions[11].visible()).toBe(false);

      //Bug #20611, Bug #20764
      model.chartType = 3;
      expect(menuActions[0].actions[11].visible()).toBe(false);

      model.facets = [
      {areaName: "facetTL", bounds: {x: 17, y: 16, width: 0, height: 73}, tiles: [], regions: [],
         layoutBounds: {x: 17, y: 16, width: 0, height: 73}},
      {areaName: "facetTR", bounds: {x: 349, y: 16, width: 0, height: 73}, tiles: [], regions: [],
         layoutBounds: {x: 349, y: 16, width: 0, height: 73}}];

      model.horizontallyResizable = true;
      expect(menuActions[0].actions[11].visible()).toBe(false);
   });

   //Bug #21381 disable some actions when chart is pop component
   it("disable all menu actions when chart is pop component", () => {
      const expectedMenu = [];

      const expectedToolbar = [
         [
            { id: "chart brush", visible: false },
            { id: "chart clear-brush", visible: false },
            { id: "chart zoom", visible: false },
            { id: "chart clear-zoom", visible: false },
            { id: "chart exclude-data", visible: false },
            { id: "chart show-data", visible: true },
            { id: "chart show-details", visible: true },
            { id: "chart open-max-mode", visible: false },
            { id: "chart close-max-mode", visible: false },
            { id: "chart manual-refresh", visible: false },
            { id: "chart auto-refresh", visible: false },
            { id: "chart refresh", visible: false },
            { id: "chart multi-select", visible: false },
            { id: "chart edit", visible: false }
         ]
      ];

      const model = createModel();
      popService.getPopComponent.mockImplementation(() => "Chart1");
      selectMeasureBar(model);
      const actions = new ChartActions(model, popService, viewerContext);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   function findMenuAction(actions: AssemblyActionGroup[], id: string) {
      for(const group of actions) {
         for(const action of group.actions) {
            if(action.id() === id) {
               return action;
            }
         }
      }

      return null;
   }

   it("exposes show-data and the max-mode pair in the context menu", () => {
      popService.getPopComponent.mockImplementation(() => "");
      const model: VSChartModel = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;

      expect(findMenuAction(menuActions, "chart show-data")).toBeTruthy();
      expect(findMenuAction(menuActions, "chart open-max-mode")).toBeTruthy();
      expect(findMenuAction(menuActions, "chart close-max-mode")).toBeTruthy();
   });

   it("shows only one side of the max-mode pair at a time", () => {
      popService.getPopComponent.mockImplementation(() => "");
      const model: VSChartModel = createModel();
      const actions = new ChartActions(model, popService, composerContext);
      const menuActions = actions.menuActions;
      const open = findMenuAction(menuActions, "chart open-max-mode");
      const close = findMenuAction(menuActions, "chart close-max-mode");

      model.maxMode = false;
      expect(open.visible()).toBe(true);
      expect(close.visible()).toBe(false);

      model.maxMode = true;
      expect(open.visible()).toBe(false);
      expect(close.visible()).toBe(true);
   });

   describe("menu reachability for the toolbar-only actions", () => {
      const menuIds = (actions: ChartActions): string[] =>
         actions.menuActions.reduce(
            (acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("exposes show data, max mode and Edit in the menu", () => {
         const actions = new ChartActions(createModel(), popService, viewerContext);
         const ids = menuIds(actions);

         expect(ids).toContain("chart show-data");
         expect(ids).toContain("chart open-max-mode");
         expect(ids).toContain("chart close-max-mode");
         expect(ids).toContain("chart edit");
      });

      // Edit is the viewer's only route into the binding editor, and the strip that used to carry
      // it is not drawn when the title lane is too short to hold it. Right-click has to work.
      it("makes Edit visible in the viewer's menu, not merely present", () => {
         const model = createModel();
         model.enableAdhoc = true;
         const actions = new ChartActions(model, popService, viewerContext);
         const edit = actions.menuActions
            .reduce((all, g) => all.concat(g.actions), [])
            .find(a => a.id() === "chart edit");

         expect(edit).toBeDefined();
         expect(edit.visible()).toBe(true);
      });

      // The route into the binding editor is named for what it opens. A bare "Edit" sits beside
      // Format and Properties, which also change the object.
      it("labels the way into the binding editor Binding..., in the menu and the toolbar", () => {
         const model = createModel();
         model.enableAdhoc = true;
         const actions = new ChartActions(model, popService, viewerContext);
         const all = (groups) => groups.reduce((a, g) => a.concat(g.actions), []);
         const labels = [...all(actions.menuActions), ...all(actions.toolbarActions)]
            .filter(a => a.id() === "chart edit")
            .map(a => a.label());

         expect(labels.length).toBeGreaterThan(0);
         expect(labels.every(l => l === "_#(js:Binding)...")).toBe(true);
      });

      it("appends them as the last group, so existing positional assertions do not shift", () => {
         const actions = new ChartActions(createModel(), popService, viewerContext);
         const groups = actions.menuActions;

         expect(groups[groups.length - 1].actions.map(a => a.id())).toEqual([
            "chart show-data",
            "chart open-max-mode",
            "chart close-max-mode",
            "chart edit"
         ]);
      });

      it("carries no glyph across, because menu rows render labels only", () => {
         const actions = new ChartActions(createModel(), popService, viewerContext);
         const group = actions.menuActions[actions.menuActions.length - 1];

         group.actions.forEach(a => expect(a.icon()).toBeNull());
      });
   });

   describe("toolbar order under the modern gate", () => {
      // The base class always prepends a "vs-assembly hide-mini-toolbar" wrapper action and
      // appends a "menu actions"/"more actions" wrapper — neither is part of what this task
      // orders, so only chart-prefixed ids are relevant to the assertions below.
      function toolbarIds(actions: AssemblyActionGroup[]): string[] {
         return actions.reduce((ids, group) =>
            ids.concat(group.actions.filter(a => a.visible()).map(a => a.id())), [] as string[])
            .filter(id => id.startsWith("chart "));
      }

      it("labels the way out of an enlarged chart 'Back to dashboard' when modern, 'Show Actual Size' otherwise", () => {
         const labelOf = (modern: boolean) => {
            const model = createModel();
            model.vizModern = modern;
            const actions = new ChartActions(model, popService, composerContext);
            const close = actions.toolbarActions.concat(actions.menuActions)
               .reduce((all, g) => all.concat(g.actions), [] as any[])
               .filter(a => a.id() === "chart close-max-mode");
            expect(close.length).toBeGreaterThan(0);
            return close.map(a => TestUtils.toString(a.label()));
         };

         expect(labelOf(true).every(l => l === "Back to dashboard")).toBe(true);
         expect(labelOf(false).every(l => l === "Show Actual Size")).toBe(true);
      });

      it("leaves the way back out of an enlarged modern chart's strip when the viewer toolbar draws it, and keeps it when not (#84760)", () => {
         const visibleIds = (groups: any[]) => groups.reduce(
            (acc, g) => acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), []);
         const make = (modern: boolean, context: any) => {
            const model = createModel();
            model.vizModern = modern;
            model.maxMode = true;
            return new ChartActions(model, popService, context);
         };

         // no host toolbar draws a Back control (hidden toolbar, embed, no permission): the strip has it
         const hidden = ViewerContextProviderFactory(false);
         expect(visibleIds(make(true, hidden).toolbarActions)).toContain("chart close-max-mode");

         const context = ViewerContextProviderFactory(false);
         context.maxModeBackInToolbar = () => true;
         const viewer = make(true, context);
         expect(visibleIds(viewer.toolbarActions)).not.toContain("chart close-max-mode");
         // the text item (right-click and kebab) stays, and Esc is the viewer's
         expect(visibleIds(viewer.menuActions)).toContain("chart close-max-mode");

         // classic keeps its strip button
         expect(visibleIds(make(false, context).toolbarActions))
            .toContain("chart close-max-mode");
      });

      it("puts the stable actions first when the gate is on", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, composerContext);
         const ids = toolbarIds(actions.toolbarActions);

         expect(ids[0]).toBe("chart show-data");
         expect(ids.slice(0, 4)).toContain("chart properties");
      });

      it("keeps the legacy order when the gate is off", () => {
         const model = createModel();
         model.chartType = GraphTypes.CHART_BAR;
         selectMeasureBar(model);
         model.plot = <Plot> {
            areaName: "plot_area",
            bounds: null,
            layoutBounds: null,
            tiles: null,
            regions: [],
            secondary: false,
            xboundaries: [],
            yboundaries: [],
            showReferenceLine: false,
            drillLevels: [DrillLevel.Leaf]
         };
         const actions = new ChartActions(model, popService, composerContext);
         const ids = toolbarIds(actions.toolbarActions);

         expect(ids.indexOf("chart show-data"))
            .toBeGreaterThan(ids.indexOf("chart drill-down"));
      });

      it("drops the duplicated clear entries from the toolbar under the gate", () => {
         const model = createModel();
         model.vizModern = true;
         model.brushed = true;
         model.zoomed = true;
         const actions = new ChartActions(model, popService, composerContext);
         const ids = toolbarIds(actions.toolbarActions);

         expect(ids).not.toContain("chart clear-brush");
         expect(ids).not.toContain("chart clear-zoom");
      });

      it("keeps the clear entries on the toolbar when the gate is off", () => {
         const model = createModel();
         model.brushed = true;
         model.zoomed = true;
         const actions = new ChartActions(model, popService, composerContext);
         const ids = toolbarIds(actions.toolbarActions);

         expect(ids).toContain("chart clear-brush");
         expect(ids).toContain("chart clear-zoom");
      });
   });

   describe("axis drill actions", () => {
      const axisOf = (fields: string[], ops: string[], overrides: any = {}) => ({
         axisType: "x", axisFields: fields, axisFieldOps: ops, axisOps: ops,
         axisLevels: fields.map(() => "Month"), axisUpLevels: fields.map(() => "Quarter"),
         axisDownLevels: fields.map(() => "Day"), ...overrides
      } as any);

      const axisDrillGroup = (groups: AssemblyActionGroup[]) =>
         groups.find(g => g.actions.some(a => a.id().startsWith("chart axis-drill")));

      it("puts the drill up and down of a single field in the toolbar and in the menu", () => {
         const model = createModel();
         model.vizModern = true;
         model.axes = [axisOf(["Month(OrderDate)"], ["-+"])];
         const actions = new ChartActions(model, popService, viewerContext);

         for(const groups of [actions.toolbarActions, actions.menuActions]) {
            const group = axisDrillGroup(groups);
            const visible = group.actions.filter(a => a.visible());

            expect(visible.map(a => a.id()))
               .toEqual(["chart axis-drill-up:0", "chart axis-drill-down:0"]);
            expect(visible.map(a => a.label()))
               .toEqual(["_#(js:Drill Up to) _#(js:Quarter)", "_#(js:Drill Down to) _#(js:Day)"]);
         }

         // the toolbar draws glyphs, the menu labels only
         expect(axisDrillGroup(actions.toolbarActions).actions.filter(a => a.visible())
            .map(a => a.icon())).toEqual(["minus-box-outline-icon", "plus-box-outline-icon"]);
         expect(axisDrillGroup(actions.menuActions).actions.filter(a => a.visible())
            .map(a => a.icon())).toEqual([null, null]);
      });

      it("shows only the direction the op allows", () => {
         const model = createModel();
         model.vizModern = true;
         model.axes = [axisOf(["Year(OrderDate)"], ["+"])];
         const actions = new ChartActions(model, popService, viewerContext);
         const visible = axisDrillGroup(actions.toolbarActions).actions.filter(a => a.visible());

         expect(visible.map(a => a.id())).toEqual(["chart axis-drill-down:0"]);
      });

      it("falls back to a label without a level when the server named no target", () => {
         const model = createModel();
         model.vizModern = true;
         model.axes = [axisOf(["Year(OrderDate)"], ["+"], { axisDownLevels: [""] })];
         const actions = new ChartActions(model, popService, viewerContext);
         const down = axisDrillGroup(actions.toolbarActions).actions
            .find(a => a.id() === "chart axis-drill-down:0");

         expect(down.label()).toBe("_#(js:Drill Down Axis)");
      });

      it("keeps several fields out of the toolbar and names each in the menu", () => {
         const model = createModel();
         model.vizModern = true;
         model.axes = [axisOf(["Month(OrderDate)", "Country"], ["-+", "+"])];
         const actions = new ChartActions(model, popService, viewerContext);

         const toolbar = axisDrillGroup(actions.toolbarActions).actions.filter(a => a.visible());
         expect(toolbar).toEqual([]);

         const menu = axisDrillGroup(actions.menuActions).actions.filter(a => a.visible());
         expect(menu.map(a => a.id())).toEqual(
            ["chart axis-drill-up:0", "chart axis-drill-down:0", "chart axis-drill-down:1"]);
         expect(menu[0].label()).toBe("OrderDate: _#(js:Drill Up to) _#(js:Quarter)");
         expect(menu[2].label()).toBe("Country: _#(js:Drill Down to) _#(js:Day)");
      });

      it("is hidden where the axis drill buttons are", () => {
         const model = createModel();
         model.vizModern = true;
         model.axes = [axisOf(["Month(OrderDate)"], ["-+"])];
         const actions = new ChartActions(model, popService, viewerContext);
         const visibleIds = () => axisDrillGroup(actions.toolbarActions).actions
            .filter(a => a.visible()).map(a => a.id());

         expect(visibleIds().length).toBe(2);

         model.dateComparisonDefined = true;
         expect(visibleIds()).toEqual([]);

         model.dateComparisonDefined = false;
         model.axes = [axisOf(["Month(OrderDate)"], [""])];
         expect(visibleIds()).toEqual([]);
      });

      it("reads the model when asked, not when the actions were built", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, viewerContext);
         const group = axisDrillGroup(actions.toolbarActions);

         expect(group.actions.filter(a => a.visible()).length).toBe(0);

         model.axes = [axisOf(["Month(OrderDate)"], ["-+"])];
         expect(group.actions.filter(a => a.visible()).length).toBe(2);
      });

      it("shows no axis drill action on a classic chart, in the toolbar or in the menu", () => {
         const model = createModel();
         model.vizModern = false;
         model.axes = [axisOf(["Month(OrderDate)"], ["-+"])];
         const actions = new ChartActions(model, popService, viewerContext);

         for(const groups of [actions.toolbarActions, actions.menuActions]) {
            const visibleIds = groups.flatMap(g => g.actions.filter(a => a.visible()))
               .map(a => a.id());

            expect(visibleIds.filter(id => id.startsWith("chart axis-drill"))).toEqual([]);
            expect(groups.filter(g => g.visible &&
               g.actions.some(a => a.id().startsWith("chart axis-drill")))).toEqual([]);
         }

         // the modern mark turns them on without rebuilding the lists
         model.vizModern = true;
         expect(axisDrillGroup(actions.toolbarActions).actions.filter(a => a.visible()).length)
            .toBe(2);
      });

      it("leaves the selection drill actions as they were", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, viewerContext);
         const ids = actions.toolbarActions.flatMap(g => g.actions.map(a => a.id()));

         expect(ids).toContain("chart drill-down");
         expect(ids).toContain("chart drill-up");
      });
   });

   describe("modern labels, tooltips and icons (#83894, #83895)", () => {
      function find(actions: AssemblyActionGroup[], id: string) {
         return findMenuAction(actions, id);
      }

      it("uses the new labels, tooltips and icons on a modern chart", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, composerContext);
         const zoom = find(actions.toolbarActions, "chart zoom");

         expect(zoom.label()).toBe("_#(js:Zoom to Selection)");
         expect(zoom.tooltip()).toBe("_#(js:Zooms this chart to the selected values)");
         expect(find(actions.toolbarActions, "chart drill-down").tooltip())
            .toBe("_#(js:Drills down on the selected values, here and in related components)");
         expect(find(actions.toolbarActions, "chart drill-up").tooltip())
            .toBe("_#(js:Drills up one level on the selected values, here and in related components)");
         expect(find(actions.menuActions, "chart properties").label())
            .toBe("_#(js:Chart Properties)...");
         expect(find(actions.menuActions, "chart properties").icon()).toBe("setting-icon");
         expect(find(actions.menuActions, "chart legend-properties").icon()).toBe("setting-icon");
         expect(find(actions.menuActions, "chart title-properties").icon()).toBe("setting-icon");
         expect(find(actions.menuActions, "chart show-title").icon()).toBe("eye-icon");
         expect(find(actions.menuActions, "chart filter").icon()).toBe("chart-funnel-icon");
         expect(find(actions.menuActions, "chart date-comparison").icon())
            .toBe("calendar-double-icon");
      });

      it("puts the selection verbs first while a mark is selected, modern only (#83913)", () => {
         const ids = (acts: ChartActions) => {
            acts.showingActions;
            return acts.toolbarActions[0].actions.filter(a => a.visible()).map(a => a.id());
         };
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, composerContext);
         const brushable = vi.spyOn(actions as any, "brushable", "get");

         brushable.mockReturnValue(false);
         expect(ids(actions)[0]).toBe("chart show-data");

         brushable.mockReturnValue(true);
         const selected = ids(actions);
         expect(selected.slice(0, 3)).toEqual(["chart brush", "chart zoom", "chart exclude-data"]);
         expect(selected).toContain("chart show-data");

         brushable.mockReturnValue(false);
         expect(ids(actions)[0]).toBe("chart show-data");
         expect(actions.selectionDriven).toBe(true);

         const classic = createModel();
         classic.vizModern = false;
         const classicActions = new ChartActions(classic, popService, composerContext);
         expect(classicActions.selectionDriven).toBe(false);
      });

      it("modern kebab with no strip puts every command in its scope, not in overflow order", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, composerContext);
         vi.spyOn(actions as any, "allowedActionsNum").mockReturnValue(0);
         const kebab = actions.getMoreActions();
         const ids = kebab.map(g => g.actions.map(a => a.id()));
         const chartStart = kebab.findIndex(g => g.heading === "_#(js:Chart)");

         expect(chartStart).toBeGreaterThanOrEqual(0);
         // nothing chart-level leads the list, as strip overflow used to
         expect(ids.slice(0, chartStart).flat()).not.toContain("chart edit");
         expect(ids.slice(0, chartStart).flat()).not.toContain("chart show-data");
         expect(ids.slice(0, chartStart).flat()).not.toContain("chart properties");
         // Data, then View, then Edit (Properties before Binding), then Export
         const at = (id: string) => ids.findIndex(g => g.indexOf(id) >= 0);
         expect(at("chart show-data")).toBeGreaterThanOrEqual(chartStart);
         expect(at("chart open-max-mode")).toBeGreaterThan(at("chart show-data"));
         expect(at("chart properties")).toBeGreaterThan(at("chart open-max-mode"));
         expect(ids[at("chart properties")].indexOf("chart edit"))
            .toBeGreaterThan(ids[at("chart properties")].indexOf("chart properties"));
         expect(at("chart save-image-as")).toBeGreaterThan(at("chart properties"));
         expect(ids[ids.length - 1]).toEqual(["vs-assembly hide-mini-toolbar"]);
         // each command once
         expect(new Set(ids.flat()).size).toBe(ids.flat().length);
      });

      it("modern menu drops the 'click on axes, titles...' hint; classic keeps it", () => {
         const find = (modern: boolean) => {
            const model = createModel();
            model.vizModern = modern;
            return new ChartActions(model, popService, composerContext).menuActions
               .flatMap(g => g.actions)
               .filter(a => a.id() === "chart MenuAction HelperText" && a.visible());
         };

         expect(find(true).length).toBe(0);
         expect(find(false).length).toBe(1);
      });

      it("modern menu sorts by scope: the target first, then the chart, then Hide Toolbar", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new ChartActions(model, popService, composerContext);
         const menu = actions.menuActions;
         const ids = menu.map(g => g.actions.map(a => a.id()));

         // the target: selection verbs first, its own Properties last in its last group
         expect(ids[0]).toEqual(["chart drill-down", "chart drill-up", "chart brush",
                                 "chart zoom", "chart exclude-data", "chart show-details"]);
         const chartStart = menu.findIndex(g => g.heading === "_#(js:Chart)");
         expect(chartStart).toBeGreaterThan(0);
         expect(ids[chartStart - 1].slice(-3)).toEqual(
            ["chart axis-properties", "chart legend-properties", "chart title-properties"]);

         // the chart's own commands follow, one divided group per function, under one heading
         const chartGroups = menu.slice(chartStart, -1);
         expect(chartGroups.slice(1).every(g => !g.heading)).toBe(true);
         expect(ids.flat().filter(i => i === "chart properties").length).toBe(1);
         expect(chartGroups.findIndex(g => g.actions.some(a => a.id() === "chart properties")))
            .toBeGreaterThan(chartGroups.findIndex(g => g.actions.some(a => a.id() === "chart open-max-mode")));

         // the toolbar's own setting is last
         expect(ids[ids.length - 1]).toEqual(["vs-assembly hide-mini-toolbar"]);
         expect(menu[ids.length - 1].heading).toBe("_#(js:Settings)");
         expect(menu[ids.length - 1].actions[0].label()).toBe("_#(js:Hide Toolbar)");
         const drillDown = menu[0].actions[0];
         expect(drillDown.suffix()).toBe("_#(js:related components)");
         expect(menu[0].actions[3].suffix()).toBe("_#(js:this chart)");

         const classic = createModel();
         classic.vizModern = false;
         const classicIds = new ChartActions(classic, popService, composerContext)
            .menuActions.map(g => g.actions.map(a => a.id()));
         expect(classicIds[0]).toContain("chart axis-properties");
      });

      it("keeps the classic labels and icons when the chart is not modern", () => {
         const model = createModel();
         model.vizModern = false;
         const actions = new ChartActions(model, popService, composerContext);
         const zoom = find(actions.toolbarActions, "chart zoom");

         expect(zoom.label()).toBe("_#(js:Zoom Chart)");
         expect(zoom.tooltip()).toBe("");
         expect(find(actions.menuActions, "chart properties").label())
            .toBe("_#(js:Properties)...");
         expect(find(actions.menuActions, "chart properties").icon()).toBe("slider-icon");
         expect(find(actions.menuActions, "chart show-title").icon()).toBe("eye-off-icon");
         expect(find(actions.menuActions, "chart filter").icon()).toBe("filter-conditions-icon");
         expect(find(actions.menuActions, "chart date-comparison").icon()).toBe("filter-conditions-icon");
      });
   });

   describe("hideEditActions", () => {
      beforeEach(() => popService.getPopComponent.mockImplementation(() => ""));

      const findAction = (actions: ChartActions, id: string) =>
         [...actions.menuActions, ...actions.toolbarActions]
            .reduce((all, group) => all.concat(group.actions), [])
            .find(a => a.id() === id);

      const create = (hide: boolean): ChartActions => {
         const model = createModel();
         selectYAxis(model);
         const actions = new ChartActions(model, popService, viewerContext);
         actions.hideEditActions = hide;
         return actions;
      };

      it("hides the properties dialogs but keeps the data actions when set", () => {
         const actions = create(true);

         expect(findAction(actions, "chart properties").visible()).toBe(false);
         expect(findAction(actions, "chart axis-properties").visible()).toBe(false);
         expect(findAction(actions, "chart legend-properties").visible()).toBe(false);
         expect(findAction(actions, "chart title-properties").visible()).toBe(false);
         expect(findAction(actions, "chart show-details")).toBeTruthy();
         expect(findAction(actions, "chart save-image-as")).toBeTruthy();
      });

      it("shows the properties dialogs by default", () => {
         const actions = create(false);

         expect(findAction(actions, "chart properties").visible()).toBe(true);
         expect(findAction(actions, "chart axis-properties").visible()).toBe(true);
      });
   });
});
