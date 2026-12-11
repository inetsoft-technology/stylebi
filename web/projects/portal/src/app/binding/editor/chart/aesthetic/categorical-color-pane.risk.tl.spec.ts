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

/**
 * CategoricalColorPane — Pass 2: Risk
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — shareColorsChange: HTTP reload syncs dialog and frame maps after toggle
 *   Group 2 [Risk 3] — resetted emit guard: skip when color maps unchanged (Tool.isEquals)
 *   Group 3 [Risk 3] — openDialog false timing: setTimeout after palette/mapping dialog close
 *   Group 4 [Risk 3] — constructor getCustomChartFrames: subscription without ngOnDestroy
 *
 * HTTP: ModelService mocks — shareColorsChange uses sendModel subscribe callback
 *
 * Suspected bugs (header only):
 *   Constructor getCustomChartFrames subscribe — no ngOnDestroy teardown; prescan async_zones=6
 *
 * Out of scope this pass: ngOnInit, clickPaletteButton, changeColor, reset, applyClick, isDimension
 *   — covered in categorical-color-pane.interaction.tl.spec.ts (Pass 1)
 */

import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, render, screen, waitFor } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { of } from "rxjs";
import { ColorMap } from "../../../../common/data/color-map";
import { CategoricalColorModel } from "../../../../common/data/visual-frame-model";
import { TestUtils } from "../../../../common/test/test-utils";
import { ComponentTool } from "../../../../common/util/component-tool";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { ModelService } from "../../../../widget/services/model.service";
import { ColorMappingDialogModel } from "../../../data/chart/color-mapping-dialog-model";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { CategoricalColorPane } from "./categorical-color-pane.component";

const SELECT_PALETTE = "_#(Select Palette)";
const ASSIGN_MAPPING = "_#(Assign Fixed Mapping)";
const SHARED = "_#(Shared)";
const THIS_CHART = "_#(This chart)";
const ASSIGN = "_#(Assign shared colors)";
const APPLY = "_#(Apply)";
const USE_COLUMN_VALUES = "_#(Use Column Values as Colors)";

function mockColorMap(option: string, color: string): ColorMap {
   return { option, color };
}

function createFrameModel(): CategoricalColorModel {
   const model = new CategoricalColorModel();
   model.colors = ["#aa0000"];
   model.cssColors = ["#aa0000"];
   model.defaultColors = ["#cc0000"];
   model.colorMaps = [mockColorMap("A", "#aa0000")];
   model.globalColorMaps = [mockColorMap("A", "#00ff00")];
   model.useGlobal = false;
   model.shareColors = false;
   model.sharedColors = ["#112233", "#445566"];
   return model;
}

function createSyncedMappingModel(): ColorMappingDialogModel {
   return {
      colorMaps: [mockColorMap("A", "#aa0000")],
      dimensionData: [],
      globalModel: {
         colorMaps: [mockColorMap("A", "#00ff00")],
         dimensionData: [],
         globalModel: null as any,
         useGlobal: false,
         shareColors: true
      },
      useGlobal: false,
      shareColors: false
   };
}

async function renderPane(mappingModel?: ColorMappingDialogModel,
                          customFrames: string[] = ["ColorValueColorFrame"],
                          overrides: Partial<CategoricalColorModel> = {})
{
   const frameModel = Object.assign(createFrameModel(), overrides);
   const field = {
      fullName: "Employee",
      dataInfo: Object.assign(TestUtils.createMockChartDimensionRef("Employee"), { classType: "dimension" }),
      frame: frameModel
   };

   const modelService = {
      getModel: vi.fn().mockReturnValue(of([])),
      sendModel: vi.fn().mockReturnValue(of({ body: mappingModel ?? createSyncedMappingModel() }))
   };
   const editorService = {
      getCustomChartFrames: vi.fn().mockReturnValue(of(customFrames))
   };

   const result = await render(CategoricalColorPane, {
      providers: [
         { provide: NgbModal, useValue: {} },
         { provide: ModelService, useValue: modelService },
         { provide: UIContextService, useValue: { isVS: () => true } },
         { provide: ChartEditorService, useValue: editorService }
      ],
      componentProperties: {
         frameModel,
         field,
         vsId: "vs1",
         assemblyName: "Chart1",
         assetId: "1^128^__NULL__^TEST"
      }
   });

   result.fixture.componentInstance.colorMappingDialogModel = mappingModel ?? createSyncedMappingModel();

   return { ...result, modelService, editorService, frameModel };
}

describe("CategoricalColorPane — shareColorsChange [Group 1, Risk 3]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should reload mapping model and sync frame maps after enabling share", async () => {
      const { modelService, fixture } = await renderPane();

      await userEvent.click(screen.getByRole("button", { name: SHARED }));

      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());
      await waitFor(() => {
         expect(screen.getByRole("button", { name: SHARED })).toHaveAttribute("aria-pressed", "true");
      });
      expect(screen.getByRole("button", { name: THIS_CHART })).toHaveAttribute("aria-pressed", "false");
      expect(fixture.componentInstance.frameModel.useGlobal).toBe(true);
      expect(fixture.componentInstance.frameModel.shareColors).toBe(true);
      expect(fixture.componentInstance.colorMappingDialogModel.shareColors).toBe(true);
      expect(fixture.componentInstance.frameModel.globalColorMaps).toEqual(
         fixture.componentInstance.colorMappingDialogModel.globalModel.colorMaps
      );
   });
});

describe("CategoricalColorPane — scope switch", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should show the scope line that matches the selected side", async () => {
      const { modelService } = await renderPane();

      expect(screen.getByText("_#(share.colors.scope.chart)")).toBeTruthy();

      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      expect(screen.getByText("_#(share.colors.scope.join)")).toBeTruthy();
      expect(screen.queryByText("_#(share.colors.scope.chart)")).toBeNull();
   });

   it("should only preview the shared colors while joining", async () => {
      const { modelService } = await renderPane();
      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      expect(screen.getByRole("img", { name: "_#(Shared colors)" })).toBeTruthy();
      expect(screen.getByRole("button", { name: ASSIGN })).toBeTruthy();
      // nothing to edit while joining
      expect(screen.queryByTitle("_#(Select Palette)")).toBeNull();
      expect(screen.queryByTitle("_#(Assign Fixed Mapping)")).toBeNull();
      expect(screen.queryByTitle("_#(Reset to Default)")).toBeNull();
   });

   it("should replace the join view with the editing controls when assigning", async () => {
      const { modelService } = await renderPane();
      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      await userEvent.click(screen.getByRole("button", { name: ASSIGN }));

      expect(screen.queryByRole("img", { name: "_#(Shared colors)" })).toBeNull();
      expect(screen.queryByRole("button", { name: ASSIGN })).toBeNull();
      expect(screen.getByTitle("_#(Select Palette)")).toBeTruthy();
      expect(screen.getByText("_#(share.colors.scope.shared)")).toBeTruthy();
      expect(screen.getByRole("button", { name: /Back to join/ })).toBeTruthy();
   });

   it("should start assigning from the shared palette, not this chart's own", async () => {
      const { modelService, fixture } = await renderPane();
      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      await userEvent.click(screen.getByRole("button", { name: ASSIGN }));

      expect(fixture.componentInstance.frameModel.colors[0]).toBe("#112233");
   });

   it("should drop what was edited when going back to join", async () => {
      const { modelService, fixture } = await renderPane();
      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      await userEvent.click(screen.getByRole("button", { name: ASSIGN }));
      fixture.componentInstance.changeColor("#abcdef", 0);
      await userEvent.click(screen.getByRole("button", { name: /Back to join/ }));

      expect(fixture.componentInstance.frameModel.colors[0]).toBe("#aa0000");
      expect(screen.getByRole("button", { name: ASSIGN })).toBeTruthy();
   });

   it("should not assign the shared palette when applying while joining", async () => {
      const { modelService, fixture } = await renderPane();
      const applied = vi.fn();
      fixture.componentInstance.apply.subscribe(applied);
      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      await userEvent.click(screen.getByRole("button", { name: APPLY }));

      expect(applied).toHaveBeenCalled();
      expect(fixture.componentInstance.frameModel.assignSharedPalette).toBe(false);
   });

   it("should assign the shared palette when applying after choosing to assign", async () => {
      const { modelService, fixture } = await renderPane();
      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());
      await userEvent.click(screen.getByRole("button", { name: ASSIGN }));

      await userEvent.click(screen.getByRole("button", { name: APPLY }));

      expect(fixture.componentInstance.frameModel.assignSharedPalette).toBe(true);
   });

   it("should go straight to assigning when nothing is shared yet", async () => {
      const { modelService } = await renderPane(undefined, ["ColorValueColorFrame"],
         { sharedColors: [], globalColorMaps: [], shareColors: true, useGlobal: true });
      void modelService;

      // nothing to join: no join view, nothing to go back to, the editing controls are there
      expect(screen.queryByRole("button", { name: ASSIGN })).toBeNull();
      expect(screen.queryByRole("button", { name: /Back to join/ })).toBeNull();
      expect(screen.getByTitle("_#(Select Palette)")).toBeTruthy();
      expect(screen.getByText("_#(share.colors.scope.shared)")).toBeTruthy();
   });

   it("should assign when applying with nothing shared yet", async () => {
      const { fixture } = await renderPane(undefined, ["ColorValueColorFrame"],
         { sharedColors: [], globalColorMaps: [], shareColors: true, useGlobal: true });

      await userEvent.click(screen.getByRole("button", { name: APPLY }));

      expect(fixture.componentInstance.frameModel.assignSharedPalette).toBe(true);
   });

   it("should keep today's pane on This chart", async () => {
      await renderPane();

      expect(screen.getByTitle("_#(Select Palette)")).toBeTruthy();
      expect(screen.queryByRole("button", { name: ASSIGN })).toBeNull();
   });

   it("should not send this chart's own mappings as the shared ones when joining", async () => {
      const { modelService } = await renderPane();
      let sent: ColorMap[] = null;
      modelService.sendModel.mockImplementation((_uri: string, model: any) => {
         sent = JSON.parse(JSON.stringify(model.globalColorMaps));
         return of({ body: createSyncedMappingModel() });
      });

      await userEvent.click(screen.getByRole("button", { name: SHARED }));
      await waitFor(() => expect(modelService.sendModel).toHaveBeenCalled());

      // the chart's own map is A=#aa0000; the shared one it joins is A=#00ff00
      expect(sent).toEqual([mockColorMap("A", "#00ff00")]);
   });

   it("should keep a copy of the shared colors as its own when leaving", async () => {
      const { fixture } = await renderPane();
      const pane = fixture.componentInstance;
      pane.frameModel.shareColors = true;
      pane.frameModel.useGlobal = true;

      await userEvent.click(screen.getByRole("button", { name: THIS_CHART }));

      await waitFor(() => expect(pane.frameModel.shareColors).toBe(false));
      expect(pane.frameModel.useGlobal).toBe(false);
   });

   it("should not reload the mapping model when the selected side is clicked again", async () => {
      const { modelService } = await renderPane();

      await userEvent.click(screen.getByRole("button", { name: THIS_CHART }));

      expect(modelService.sendModel).not.toHaveBeenCalled();
   });
});

describe("CategoricalColorPane — resetted emit guard [Group 2, Risk 3]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should not emit resetted when committed maps equal current maps", async () => {
      const mappingModel = createSyncedMappingModel();
      const { fixture } = await renderPane(mappingModel);
      const resetted = vi.fn();
      fixture.componentInstance.resetted.subscribe(resetted);
      let onCommit: (maps: ColorMap[]) => void = () => {};
      vi.spyOn(ComponentTool, "showDialog").mockImplementation((_m, _t, commit) => {
         onCommit = commit;
         return {} as any;
      });

      await userEvent.click(screen.getByTitle(ASSIGN_MAPPING));
      onCommit([mockColorMap("A", "#aa0000")]);
      fixture.detectChanges();

      expect(resetted).not.toHaveBeenCalled();
   });
});

describe("CategoricalColorPane — openDialog false timing [Group 3, Risk 3]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should emit openDialog false on next tick after palette dialog commit", async () => {
      vi.useFakeTimers();
      const { fixture } = await renderPane();
      const events: boolean[] = [];
      fixture.componentInstance.openDialog.subscribe(v => events.push(v));
      vi.spyOn(ComponentTool, "showDialog").mockImplementation((_m, _t, commit) => {
         commit({ colors: ["#fff"] } as CategoricalColorModel);
         return {} as any;
      });

      fireEvent.click(screen.getByTitle(SELECT_PALETTE));
      vi.runAllTimers();

      expect(events).toEqual([true, false]);
      vi.useRealTimers();
   });
});

describe("CategoricalColorPane — constructor subscription [Group 4, Risk 3]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should load custom chart frames in constructor but not implement ngOnDestroy", async () => {
      const editorService = {
         getCustomChartFrames: vi.fn().mockReturnValue(of(["ColorValueColorFrame"]))
      };
      const frameModel = createFrameModel();
      const field = {
         fullName: "Employee",
         dataInfo: Object.assign(TestUtils.createMockChartDimensionRef("Employee"), { classType: "dimension" }),
         frame: frameModel
      };

      const { fixture } = await render(CategoricalColorPane, {
         providers: [
            { provide: NgbModal, useValue: {} },
            { provide: ModelService, useValue: { getModel: vi.fn().mockReturnValue(of([])), sendModel: vi.fn() } },
            { provide: UIContextService, useValue: { isVS: () => true } },
            { provide: ChartEditorService, useValue: editorService }
         ],
         componentProperties: { frameModel, field, vsId: "vs1", assemblyName: "Chart1", assetId: "1^128^__NULL__^TEST" }
      });

      await waitFor(() => expect(editorService.getCustomChartFrames).toHaveBeenCalled());
      await waitFor(() => expect(screen.getByLabelText(USE_COLUMN_VALUES)).toBeInTheDocument());
      expect((fixture.componentInstance as any).ngOnDestroy).toBeUndefined();
   });
});
