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
 * ChartPropertyDialog - single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] - defaultTab and verifyLastTab: script-open priority, saved-tab reuse,
 *     composer fallback, and line-pane gating
 *   Group 2 [Risk 3] - closing(): reduced payload and trap check callbacks for commit/apply
 *   Group 3 [Risk 2] - ngOnInit and getScripts(): form scaffold and inherited script seed input
 *   Group 4 [Risk 2] - isValid(): form invalid and alphaInvalid guard paths
 *   Group 5 [Risk 1] - composer getter, linePaneVisible OR branches, and default-tab persistence
 *
 * Confirmed bugs (it.fails): none
 *
 * Out of scope:
 *   Template tab rendering is not exercised because the regression-prone logic is concentrated in
 *   class getters and closing payload construction rather than in standalone child rendering.
 *
 * Mocking strategy:
 *   - Direct class instantiation avoids heavy standalone child imports because the contracts under
 *     test are service wiring, form setup, and emitted payload shape.
 *   - UIContextService, PropertyDialogService, and VSTrapService are replaced with vi.fn() mocks.
 */

import { Subject } from "rxjs";

import { UntypedFormControl, UntypedFormGroup, Validators } from "@angular/forms";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { HttpClientTestingModule } from "@angular/common/http/testing";

import { TrapInfo } from "../../../common/data/trap-info";
import { UIContextService } from "../../../common/services/ui-context.service";
import { PropertyDialogService } from "../../util/property-dialog.service";
import { VSTrapService } from "../../util/vs-trap.service";
import { ContextProvider } from "../../context-provider.service";
import { ChartPropertyDialog } from "./chart-property-dialog.component";
import { ChartPropertyDialogModel } from "../../model/chart-property-dialog-model";
import { ChartGeneralPaneModel } from "../../model/chart-general-pane-model";
import { ChartAdvancedPaneModel } from "../../model/chart-advanced-pane-model";
import { ChartLinePaneModel } from "../../model/chart-line-pane-model";
import { HierarchyPropertyPaneModel } from "../../model/hierarchy-property-pane-model";
import { VSAssemblyScriptPaneModel } from "../../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane-model";
import { GeneralPropPaneModel } from "../../model/general-prop-pane-model";
import { BasicGeneralPaneModel } from "../../model/basic-general-pane-model";
import { ChartGeneralPane } from "./chart-general-pane.component";
import { VSAssemblyScriptPane } from "../../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane.component";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../../common/util/component-tool";

// The component exposes the behavior under test only through protected hooks inherited from
// PropertyDialog, so this narrow subclass is the least-invasive way to exercise those contracts.
class TestChartPropertyDialog extends ChartPropertyDialog {
   public callClosing(isApply: boolean, collapse: boolean = false) {
      super.closing(isApply, collapse);
   }

   public callGetScripts(): string[] {
      return super.getScripts();
   }
}

type MockUIContextService = Pick<UIContextService, "getDefaultTab" | "setDefaultTab" | "getObjectChange">;
type MockPropertyDialogService = Pick<PropertyDialogService, "checkScript">;
type MockTrapService = Pick<VSTrapService, "checkTrap">;
type MockContextProvider = Pick<ContextProvider, "composer" | "composerBinding">;

function makeBasicGeneralPaneModel(
   overrides: Partial<BasicGeneralPaneModel> = {}
): BasicGeneralPaneModel {
   return {
      name: "Revenue Chart",
      visible: "true",
      shadow: false,
      enabled: true,
      primary: false,
      refresh: false,
      editable: false,
      nameEditable: true,
      showShadowCheckbox: false,
      showEnabledCheckbox: true,
      showRefreshCheckbox: false,
      showEditableCheckbox: false,
      objectNames: [],
      ...overrides,
   };
}

function makeGeneralPropPaneModel(
   overrides: Partial<GeneralPropPaneModel> = {}
): GeneralPropPaneModel {
   return {
      basicGeneralPaneModel: makeBasicGeneralPaneModel(),
      showSubmitCheckbox: false,
      submitOnChange: false,
      showEnabledGroup: false,
      popLocation: null,
      ...overrides,
   };
}

function makeChartGeneralPaneModel(
   overrides: Partial<ChartGeneralPaneModel> = {}
): ChartGeneralPaneModel {
   return {
      generalPropPaneModel: makeGeneralPropPaneModel(),
      tipPaneModel: {} as ChartGeneralPaneModel["tipPaneModel"],
      titlePropPaneModel: {} as ChartGeneralPaneModel["titlePropPaneModel"],
      sizePositionPaneModel: {} as ChartGeneralPaneModel["sizePositionPaneModel"],
      paddingPaneModel: {} as ChartGeneralPaneModel["paddingPaneModel"],
      ...overrides,
   };
}

function makeChartAdvancedPaneModel(
   overrides: Partial<ChartAdvancedPaneModel> = {}
): ChartAdvancedPaneModel {
   return {
      glossyEffect: false,
      enableAdhocEditing: false,
      sparkline: false,
      enableDrilling: false,
      chartPlotOptionsPaneModel: {} as ChartAdvancedPaneModel["chartPlotOptionsPaneModel"],
      chartTargetLinesPaneModel: {} as ChartAdvancedPaneModel["chartTargetLinesPaneModel"],
      ...overrides,
   };
}

function makeChartLinePaneModel(
   overrides: Partial<ChartLinePaneModel> = {}
): ChartLinePaneModel {
   return {
      xGridLineStyle: 0,
      xGridLineColor: "",
      yGridLineStyle: 0,
      yGridLineColor: "",
      gridLineVisible: false,
      quadrantGridLineStyle: 0,
      quadrantGridLineColor: "",
      diagonalLineStyle: 0,
      diagonalLineColor: "",
      innerLineVisible: false,
      trendLineType: "",
      trendPerColor: false,
      trendLineStyle: 0,
      trendLineColor: "",
      trendLineVisible: false,
      projectForward: 0,
      projectForwardEnabled: false,
      lineTabVisible: false,
      facetGrid: false,
      facetGridColor: "",
      facetGridVisible: false,
      facetGridEnabled: false,
      trendLineMeasures: [],
      measures: [],
      ...overrides,
   };
}

function makeHierarchyPropertyPaneModel(
   overrides: Partial<HierarchyPropertyPaneModel> = {}
): HierarchyPropertyPaneModel {
   return {
      isCube: true,
      hierarchyEditorModel: {} as HierarchyPropertyPaneModel["hierarchyEditorModel"],
      columnList: [{ attribute: "order_date" } as HierarchyPropertyPaneModel["columnList"][number]],
      dimensions: [{ members: [] }],
      grayedOutFields: [],
      ...overrides,
   };
}

function makeScriptPaneModel(
   overrides: Partial<VSAssemblyScriptPaneModel> = {}
): VSAssemblyScriptPaneModel {
   return {
      expression: "sum(price)",
      scriptEnabled: true,
      ...overrides,
   };
}

function makeModel(overrides: Partial<ChartPropertyDialogModel> = {}): ChartPropertyDialogModel {
   return {
      chartGeneralPaneModel: makeChartGeneralPaneModel(),
      chartAdvancedPaneModel: makeChartAdvancedPaneModel(),
      chartLinePaneModel: makeChartLinePaneModel(),
      hierarchyPropertyPaneModel: makeHierarchyPropertyPaneModel(),
      vsAssemblyScriptPaneModel: makeScriptPaneModel(),
      ...overrides,
   };
}

function createComponent(options: {
   lastTab?: string | null;
   contextProvider?: Partial<MockContextProvider>;
   model?: ChartPropertyDialogModel;
} = {}) {
   const objectChange$ = new Subject<{ action: string }>();
   const uiContextService: MockUIContextService = {
      getDefaultTab: vi.fn().mockReturnValue(options.lastTab ?? null),
      setDefaultTab: vi.fn(),
      getObjectChange: vi.fn().mockReturnValue(objectChange$),
   };
   const propertyDialogService: MockPropertyDialogService = {
      checkScript: vi.fn(),
   };
   const trapService: MockTrapService = {
      checkTrap: vi.fn(),
   };
   const contextProvider: MockContextProvider = {
      composer: false,
      composerBinding: null,
      ...options.contextProvider,
   };

   const comp = new TestChartPropertyDialog(
      uiContextService as UIContextService,
      propertyDialogService as PropertyDialogService,
      trapService as VSTrapService,
      contextProvider as ContextProvider,
      {} as NgbModal
   );
   comp.model = options.model ?? makeModel();
   comp.runtimeId = "runtime-1";

   return {
      comp,
      uiContextService,
      propertyDialogService,
      trapService,
      objectChange$,
   };
}

afterEach(() => vi.restoreAllMocks());

describe("ChartPropertyDialog - Group 1: defaultTab and verifyLastTab", () => {
   it("should prefer the script tab when openToScript is true", () => {
      const { comp } = createComponent({ lastTab: "advanced-tab" });
      comp.openToScript = true;

      expect(comp.defaultTab).toBe(comp.scriptTab);
   });

   it("should reuse the saved line tab when the line pane is visible", () => {
      const { comp } = createComponent({
         lastTab: "line-tab",
         model: makeModel({
            chartLinePaneModel: makeChartLinePaneModel({ trendLineVisible: true }),
         }),
      });

      expect(comp.defaultTab).toBe(comp.lineTab);
   });

   it("should fall back to the advanced tab when the saved tab is invalid and composer is unavailable", () => {
      const { comp } = createComponent({ lastTab: "general-tab" });

      expect(comp.defaultTab).toBe(comp.advancedTab);
   });

   it("should fall back to the general tab when the saved tab is invalid and composer is available", () => {
      const { comp } = createComponent({
         lastTab: "line-tab",
         contextProvider: { composer: true },
      });

      expect(comp.defaultTab).toBe(comp.generalTab);
   });

   it("should persist the selected default tab through UIContextService", () => {
      const { comp, uiContextService } = createComponent();

      comp.defaultTab = comp.hierarchyTab;

      expect(uiContextService.setDefaultTab).toHaveBeenCalledWith(
         "chart-property-dialog",
         comp.hierarchyTab
      );
   });

   it("should reject a falsy saved tab", () => {
      const { comp } = createComponent();

      expect(comp.verifyLastTab("")).toBe(false);
   });

   it("should reject the line tab when the line pane is hidden", () => {
      const { comp } = createComponent();

      expect(comp.verifyLastTab(comp.lineTab)).toBe(false);
   });

   it("should allow the line tab when the line pane is visible", () => {
      const { comp } = createComponent({
         model: makeModel({
            chartLinePaneModel: makeChartLinePaneModel({ facetGridVisible: true }),
         }),
      });

      expect(comp.verifyLastTab(comp.lineTab)).toBe(true);
   });

   it("should require composer mode for the general tab", () => {
      const { comp } = createComponent({
         contextProvider: { composerBinding: true },
      });

      expect(comp.verifyLastTab(comp.generalTab)).toBe(true);
   });

   it("should require composer mode for the script tab", () => {
      const { comp } = createComponent({
         contextProvider: { composerBinding: true },
      });

      expect(comp.verifyLastTab(comp.scriptTab)).toBe(true);
   });

   it("should require composer mode for the hierarchy tab", () => {
      const { comp } = createComponent({
         contextProvider: { composerBinding: true },
      });

      expect(comp.verifyLastTab(comp.hierarchyTab)).toBe(true);
   });

   it("should always allow the advanced tab", () => {
      const { comp } = createComponent();

      expect(comp.verifyLastTab(comp.advancedTab)).toBe(true);
   });
});

describe("ChartPropertyDialog - Group 2: closing", () => {
   it("should emit a reduced model through onCommit after trap validation succeeds", () => {
      const model = makeModel({
         hierarchyPropertyPaneModel: makeHierarchyPropertyPaneModel({
            columnList: [
               { attribute: "order_date" } as HierarchyPropertyPaneModel["columnList"][number],
               { attribute: "ship_date" } as HierarchyPropertyPaneModel["columnList"][number],
            ],
         }),
      });
      const { comp, trapService } = createComponent({ model });
      const committed: unknown[] = [];
      comp.onCommit.subscribe(payload => committed.push(payload));

      vi.mocked(trapService.checkTrap).mockImplementation(
         (trapInfo: TrapInfo, onOk: () => void) => {
            expect(trapInfo.controllerURI).toBe(
               "../api/composer/vs/chart-property-dialog-model/checkTrap/Revenue Chart/runtime-1"
            );
            expect(trapInfo.payload).toEqual({
               chartGeneralPaneModel: model.chartGeneralPaneModel,
               chartAdvancedPaneModel: model.chartAdvancedPaneModel,
               chartLinePaneModel: model.chartLinePaneModel,
               hierarchyPropertyPaneModel: {
                  isCube: true,
                  hierarchyEditorModel: model.hierarchyPropertyPaneModel.hierarchyEditorModel,
                  columnList: [],
                  dimensions: model.hierarchyPropertyPaneModel.dimensions,
               },
               vsAssemblyScriptPaneModel: model.vsAssemblyScriptPaneModel,
            });
            onOk();
         }
      );

      comp.callClosing(false);

      expect(committed).toEqual([
         {
            chartGeneralPaneModel: model.chartGeneralPaneModel,
            chartAdvancedPaneModel: model.chartAdvancedPaneModel,
            chartLinePaneModel: model.chartLinePaneModel,
            hierarchyPropertyPaneModel: {
               isCube: true,
               hierarchyEditorModel: model.hierarchyPropertyPaneModel.hierarchyEditorModel,
               columnList: [],
               dimensions: model.hierarchyPropertyPaneModel.dimensions,
            },
            vsAssemblyScriptPaneModel: model.vsAssemblyScriptPaneModel,
         },
      ]);
   });

   it("should emit apply payload with collapse through the no-trap callback path", () => {
      const { comp, trapService } = createComponent();
      const applied: Array<{ collapse: boolean; result: unknown }> = [];
      comp.onApply.subscribe(payload => applied.push(payload));

      vi.mocked(trapService.checkTrap).mockImplementation(
         (_trapInfo: TrapInfo, _onOk: () => void, _onCancel: () => void, onNoTrap: () => void) => {
            onNoTrap();
         }
      );

      comp.callClosing(true, true);

      expect(applied).toEqual([
         {
            collapse: true,
            result: {
               chartGeneralPaneModel: comp.model.chartGeneralPaneModel,
               chartAdvancedPaneModel: comp.model.chartAdvancedPaneModel,
               chartLinePaneModel: comp.model.chartLinePaneModel,
               hierarchyPropertyPaneModel: {
                  isCube: comp.model.hierarchyPropertyPaneModel.isCube,
                  hierarchyEditorModel: comp.model.hierarchyPropertyPaneModel.hierarchyEditorModel,
                  columnList: [],
                  dimensions: comp.model.hierarchyPropertyPaneModel.dimensions,
               },
               vsAssemblyScriptPaneModel: comp.model.vsAssemblyScriptPaneModel,
            },
         },
      ]);
   });
});

describe("ChartPropertyDialog - Group 3: ngOnInit and getScripts", () => {
   it("should create all pane form groups during ngOnInit", () => {
      const { comp } = createComponent();

      comp.ngOnInit();

      expect(comp.form.controls["chartGeneralPaneForm"]).toBeInstanceOf(UntypedFormGroup);
      expect(comp.form.controls["chartAdvancePaneForm"]).toBeInstanceOf(UntypedFormGroup);
      expect(comp.form.controls["chartLinePaneForm"]).toBeInstanceOf(UntypedFormGroup);
   });

   it("should expose the current script expression through getScripts", () => {
      const { comp } = createComponent({
         model: makeModel({
            vsAssemblyScriptPaneModel: makeScriptPaneModel({ expression: "avg(discount)" }),
         }),
      });

      expect(comp.callGetScripts()).toEqual(["avg(discount)"]);
   });
});

describe("ChartPropertyDialog - Group 4: isValid", () => {
   it("should return true when the form is valid and alpha is valid", () => {
      const { comp } = createComponent();
      comp.ngOnInit();

      expect(comp.isValid()).toBe(true);
   });

   it("should return false when the form is invalid", () => {
      const { comp } = createComponent();
      comp.ngOnInit();
      comp.form.setErrors({ invalid: true });

      expect(comp.isValid()).toBe(false);
   });

   it("should return false when the chart general pane reports alphaInvalid", () => {
      const { comp } = createComponent();
      comp.ngOnInit();
      // The ViewChild is not created in this direct-instantiation spec, so inject the minimal
      // shape needed to drive the alphaInvalid guard deterministically.
      comp.chartGeneralPane = { alphaInvalid: true } as ChartGeneralPane;

      expect(comp.isValid()).toBe(false);
   });
});

describe("ChartPropertyDialog - Group 5: lightweight getters", () => {
   it("should detect composer mode from either composer object or composerBinding", () => {
      const composerDialog = createComponent({
         contextProvider: { composer: true },
      }).comp;
      const bindingDialog = createComponent({
         contextProvider: { composerBinding: true },
      }).comp;
      const plainDialog = createComponent().comp;

      expect(composerDialog.composer).toBe(true);
      expect(bindingDialog.composer).toBe(true);
      expect(plainDialog.composer).toBe(false);
   });

   it("should make the line pane visible from gridLineVisible", () => {
      const { comp } = createComponent({
         model: makeModel({
            chartLinePaneModel: makeChartLinePaneModel({ gridLineVisible: true }),
         }),
      });

      expect(comp.linePaneVisible).toBe(true);
   });

   it("should make the line pane visible from innerLineVisible", () => {
      const { comp } = createComponent({
         model: makeModel({
            chartLinePaneModel: makeChartLinePaneModel({ innerLineVisible: true }),
         }),
      });

      expect(comp.linePaneVisible).toBe(true);
   });

   it("should make the line pane visible from facetGridVisible", () => {
      const { comp } = createComponent({
         model: makeModel({
            chartLinePaneModel: makeChartLinePaneModel({ facetGridVisible: true }),
         }),
      });

      expect(comp.linePaneVisible).toBe(true);
   });

   it("should make the line pane visible from trendLineVisible", () => {
      const { comp } = createComponent({
         model: makeModel({
            chartLinePaneModel: makeChartLinePaneModel({ trendLineVisible: true }),
         }),
      });

      expect(comp.linePaneVisible).toBe(true);
   });

   it("should hide the line pane when all visibility flags are false", () => {
      const { comp } = createComponent();

      expect(comp.linePaneVisible).toBe(false);
   });
});

describe("ChartPropertyDialog - Group 6: replacing a rich title on an unmarked chart", () => {
   function unmarkedRich(title: string) {
      const model = makeModel({
         chartGeneralPaneModel: makeChartGeneralPaneModel({
            titlePropPaneModel: {
               visible: true, title, richTitleMarked: false, flatTitle: "Flat text"
            },
         }),
      });
      const ctx = createComponent({ model });
      vi.mocked(ctx.trapService.checkTrap).mockImplementation(
         (_info: TrapInfo, onOk: () => void) => onOk());
      return { ...ctx, model };
   }

   it("asks before replacing a rich title on an unmarked chart", async () => {
      const { comp, model } = unmarkedRich("Typed over");
      const ask = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("no");
      const committed: any[] = [];
      comp.onCommit.subscribe(payload => committed.push(payload));

      comp.callClosing(false);
      await vi.waitFor(() => expect(committed.length).toBe(1));

      expect(ask).toHaveBeenCalledTimes(1);
      expect(ask.mock.calls[0][2]).toBe("_#(js:Replace the rich title with this plain title?)");
      expect(model.chartGeneralPaneModel.titlePropPaneModel.title).toBe("Flat text");
      expect(committed[0].chartGeneralPaneModel.titlePropPaneModel.title).toBe("Flat text");
   });

   it("keeps the typed title when the answer is yes", async () => {
      const { comp } = unmarkedRich("Typed over");
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("yes");
      const committed: any[] = [];
      comp.onCommit.subscribe(payload => committed.push(payload));

      comp.callClosing(false);
      await vi.waitFor(() => expect(committed.length).toBe(1));

      expect(committed[0].chartGeneralPaneModel.titlePropPaneModel.title).toBe("Typed over");
   });

   it("Apply with yes sends the new title and a second Apply does not ask again", async () => {
      const { comp, model } = unmarkedRich("Typed over");
      const ask = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("yes");
      const applied: any[] = [];
      comp.onApply.subscribe(payload => applied.push(payload));

      comp.callClosing(true);
      await vi.waitFor(() => expect(applied.length).toBe(1));
      comp.callClosing(true);
      await vi.waitFor(() => expect(applied.length).toBe(2));

      expect(ask).toHaveBeenCalledTimes(1);
      expect(applied[0].result.chartGeneralPaneModel.titlePropPaneModel.title)
         .toBe("Typed over");
      expect(applied[1].result.chartGeneralPaneModel.titlePropPaneModel.title)
         .toBe("Typed over");
      expect(model.chartGeneralPaneModel.titlePropPaneModel.flatTitle).toBeNull();
   });

   it("Apply with no restores the flat title and sends it", async () => {
      const { comp } = unmarkedRich("Typed over");
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("no");
      const applied: any[] = [];
      comp.onApply.subscribe(payload => applied.push(payload));

      comp.callClosing(true);
      await vi.waitFor(() => expect(applied.length).toBe(1));

      expect(applied[0].result.chartGeneralPaneModel.titlePropPaneModel.title)
         .toBe("Flat text");
   });

   it("does not ask when the field is unchanged", () => {
      const { comp } = unmarkedRich("Flat text");
      const ask = vi.spyOn(ComponentTool, "showConfirmDialog");
      const committed: any[] = [];
      comp.onCommit.subscribe(payload => committed.push(payload));

      comp.callClosing(false);

      expect(ask).not.toHaveBeenCalled();
      expect(committed.length).toBe(1);
   });
});

// #84567: the footer reason line, on the real dialog with its real panes. Expected texts are the
// issue's text table (the test build keeps the _#(js:...) markup, so js() adds it back).
describe("ChartPropertyDialog - Group 6: footer reason line (#84567)", () => {
   const MAX = 2147483647;
   const js = (t: string) => t === "" ? "" : "_#(js:" + t + ")";
   const ADV_X = "Advanced tab: banding X size must be a whole number from 1 to 2147483647.";
   const ADV_Y = "Advanced tab: banding Y size must be a whole number from 1 to 2147483647.";
   let fixture: ComponentFixture<ChartPropertyDialog>;
   let comp: ChartPropertyDialog;
   let composer: boolean;
   let tab: string;

   function plotModel(): any {
      return {
         alpha: 100, alphaEnabled: true, bandingXVisible: true, bandingXSize: 10,
         bandingYVisible: true, bandingYSize: 10, hasXDimension: true, hasYDimension: true,
         bandingXColorEnabled: true, bandingYColorEnabled: true, bandingXSizeEnabled: true,
         bandingYSizeEnabled: true, lineTabVisible: true, mapboxStyles: [], contourEnabled: false
      };
   }

   function dialogModel(): ChartPropertyDialogModel {
      return makeModel({
         chartGeneralPaneModel: {
            generalPropPaneModel: makeGeneralPropPaneModel({
               enabled: "True",
               basicGeneralPaneModel: makeBasicGeneralPaneModel({objectNames: ["Taken"]})
            }),
            tipPaneModel: {
               chart: true, tipOption: true, tipView: "Chart2", alpha: "80", flyOverViews: [],
               flyOnClick: false, tipOnClick: false, popComponents: ["Chart2"],
               flyoverComponents: [], dataViewEnabled: true,
               tipCustomizeDialogModel: {customTip: false} as any
            },
            titlePropPaneModel: {visible: true, title: "T"},
            sizePositionPaneModel: {
               top: 0, left: 0, width: 400, height: 300, container: false, locked: false,
               titleHeight: 30, cellHeight: 20
            },
            paddingPaneModel: {top: 0, left: 0, bottom: 0, right: 0}
         },
         hierarchyPropertyPaneModel: makeHierarchyPropertyPaneModel({
            isCube: false, columnList: [], dimensions: []
         }),
         chartAdvancedPaneModel: makeChartAdvancedPaneModel({
            chartPlotOptionsPaneModel: plotModel(),
            chartTargetLinesPaneModel: {
               mapInfo: false, supportsTarget: false, chartTargets: [], newTargetInfo: null,
               availableFields: [], deletedIndexList: []
            }
         })
      });
   }

   async function open(inComposer: boolean, startTab: string): Promise<void> {
      composer = inComposer;
      tab = startTab;
      document.body.classList.add("viz-shell");
      const uiContext = {
         getDefaultTab: vi.fn(() => tab), setDefaultTab: vi.fn(),
         getObjectChange: vi.fn(() => new Subject()), isVS: vi.fn(), isAdhoc: vi.fn()
      };

      await TestBed.configureTestingModule({
         imports: [ChartPropertyDialog, HttpClientTestingModule],
         providers: [
            NgbModal,
            {provide: UIContextService, useValue: uiContext},
            {provide: ContextProvider, useValue: {composer, composerBinding: false}},
            {provide: PropertyDialogService, useValue: {checkScript: vi.fn()}},
            {provide: VSTrapService, useValue: {checkTrap: vi.fn()}}
         ],
         schemas: [NO_ERRORS_SCHEMA]
      })
         // the Script tab hosts a CodeMirror editor, which jsdom cannot create; it has no part in the footer
         .overrideComponent(VSAssemblyScriptPane, {set: {template: "", imports: []}})
         .compileComponents();

      fixture = TestBed.createComponent(ChartPropertyDialog);
      comp = fixture.componentInstance;
      comp.model = dialogModel();
      comp.scriptTreeModel = <any> {
         columnTree: {children: []}, functionTree: {children: []}, operatorTree: {children: []},
         scriptDefinitions: {}
      };
      comp.runtimeId = "rt-1";
      render();
   }

   // one pass and the dev-mode check pass, so NG0100 on the footer is not swallowed (#80818)
   function render(): void {
      fixture.detectChanges();
      fixture.changeDetectorRef.detectChanges();
      (fixture.changeDetectorRef as any).checkNoChanges?.();
   }

   const span = (): HTMLElement => fixture.nativeElement.querySelector(".modal-footer .dialog-footer-reason");
   const ok = (): HTMLButtonElement => fixture.nativeElement.querySelector(".modal-footer .btn-primary");
   const apply = (): HTMLButtonElement =>
      fixture.nativeElement.querySelector(".modal-footer apply-button button");
   const advanced = (): any => comp.form.get("chartAdvancePaneForm.chartPlotOptionsPaneForm");
   const general = (): any => comp.form.get("chartGeneralPaneForm");

   function set(control: any, v: any): void {
      control.setValue(v);
      render();
   }

   function expectReason(text: string): void {
      render();
      expect(span().textContent).toBe(js(text));
      expect(ok().disabled).toBe(text !== "");
      expect(apply().disabled).toBe(text !== "");
      expect(comp.isValid()).toBe(text === "");
   }

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture?.destroy();
   });

   describe("viewer (Advanced tab)", () => {
      beforeEach(async () => open(false, "advanced-tab"));

      it("D7, D11: the span is the first child of the footer, live and empty when valid", () => {
         const footer = fixture.nativeElement.querySelector(".modal-footer");
         expect(footer.firstElementChild).toBe(span());
         expect(span().getAttribute("aria-live")).toBe("polite");
         expect(span().textContent).toBe("");
         expect(ok().hasAttribute("aria-describedby")).toBe(false);
         expectReason("");
      });

      [["0", ADV_X], ["-3", ADV_X], ["2.5", ADV_X], [String(MAX + 1), ADV_X], ["", ADV_X],
       ["abc", ADV_X], [String(MAX), ""], ["1", ""]].forEach(([v, text]) => {
         it("A1: banding X size '" + v + "' " + (text ? "names the X size" : "is valid"), () => {
            set(advanced().get("bandingXSize"), v === "" ? "" : v);
            expectReason(text);
         });
      });

      it("A1: banding Y size is named like the X size, X first when both fail (A5)", () => {
         set(advanced().get("bandingYSize"), "0");
         expectReason(ADV_Y);
         set(advanced().get("bandingXSize"), String(MAX + 1));
         expectReason(ADV_X);
         set(advanced().get("bandingXSize"), "5");
         expectReason(ADV_Y);
         set(advanced().get("bandingYSize"), String(MAX));
         expectReason("");
      });

      it("T12: another invalid Advanced control with no text of its own gets the Advanced fallback", () => {
         advanced().addControl("other", new UntypedFormControl("", Validators.required));
         expectReason("Advanced tab: a value is not valid.");
         set(advanced().get("bandingXSize"), "0");
         expectReason(ADV_X);
      });

      it("A6: the span is the same node across a state change; OK points at it only with text", () => {
         const first = span();
         set(advanced().get("bandingXSize"), "0");
         expect(span()).toBe(first);
         expect(ok().getAttribute("aria-describedby")).toBe(first.id);
         set(advanced().get("bandingXSize"), "10");
         expect(span()).toBe(first);
         expect(ok().hasAttribute("aria-describedby")).toBe(false);
      });

      it("A16d: the footer reads no child flag that changes after it was checked", () => {
         expect(() => {
            set(advanced().get("bandingXSize"), "0");
            set(advanced().get("bandingXSize"), "7");
         }).not.toThrow();
      });

      it("A11: Classic has no span and no aria-describedby, the buttons still follow the check", () => {
         document.body.classList.remove("viz-shell");
         set(advanced().get("bandingXSize"), "0");
         expect(span()).toBeNull();
         expect(ok().hasAttribute("aria-describedby")).toBe(false);
         expect(ok().disabled).toBe(true);
         expect(apply().disabled).toBe(true);
      });
   });

   describe("Composer (General tab)", () => {
      beforeEach(async () => open(true, "general-tab"));

      const cases: [string, string, any, string][] = [
         ["name", "basicGeneralPaneForm.name", "",
            "General tab: the chart name is empty, already used, or not allowed."],
         ["name used", "basicGeneralPaneForm.name", "Taken",
            "General tab: the chart name is empty, already used, or not allowed."],
         ["name not allowed", "basicGeneralPaneForm.name", "a/b",
            "General tab: the chart name is empty, already used, or not allowed."],
         ["Top", "top", "-1", "General tab: Top must be a whole number from 0 to 2147483647."],
         ["Top 2147483648", "top", String(MAX + 1),
            "General tab: Top must be a whole number from 0 to 2147483647."],
         ["Left", "left", "x", "General tab: Left must be a whole number from 0 to 2147483647."],
         ["Width 0", "width", "0", "General tab: Width must be a whole number from 1 to 2147483647."],
         ["Height 2.5", "height", "2.5",
            "General tab: Height must be a whole number from 1 to 2147483647."],
         ["Title height", "titleHeight", String(MAX + 1),
            "General tab: Title height must be a whole number from 1 to 2147483647."],
         ["Cell height", "cellHeight", "0",
            "General tab: Cell height must be a whole number from 1 to 2147483647."]
      ];

      cases.forEach(([name, path, v, text]) => {
         it("A3: " + name + " says its own General tab text", () => {
            const control = general().get(path);
            expect(control).toBeTruthy();
            set(control, v);
            expectReason(text);
         });
      });

      it("A3: Top and Left accept 0 and 2147483647, the size fields accept 1 and 2147483647", () => {
         set(general().get("top"), "0");
         set(general().get("left"), String(MAX));
         set(general().get("width"), "1");
         set(general().get("height"), String(MAX));
         expectReason("");
      });

      it("A3: an emptied tip Alpha says so", () => {
         const tipPane = (comp.chartGeneralPane as any).tipPane;
         tipPane.alphaInvalid = true;
         expectReason("General tab: Alpha cannot be empty.");
         tipPane.alphaInvalid = false;
         expectReason("");
      });

      it("A5: the order is name, Top, Left, Width, Height, Title height, Cell height, Alpha, Advanced", () => {
         (comp.chartGeneralPane as any).tipPane.alphaInvalid = true;
         set(advanced().get("bandingXSize"), "0");
         set(general().get("cellHeight"), "0");
         set(general().get("titleHeight"), "0");
         set(general().get("height"), "0");
         set(general().get("width"), "0");
         set(general().get("left"), "-1");
         set(general().get("top"), "-1");
         set(general().get("basicGeneralPaneForm.name"), "");
         const order = [];

         for(const [path, v] of [["basicGeneralPaneForm.name", "n1"], ["top", "1"], ["left", "1"],
            ["width", "1"], ["height", "1"], ["titleHeight", "1"], ["cellHeight", "1"]])
         {
            order.push(span().textContent);
            set(general().get(path), v);
         }

         order.push(span().textContent);
         (comp.chartGeneralPane as any).tipPane.alphaInvalid = false;
         order.push((render(), span().textContent));
         expect(order.map(t => t.replace(/^_#\(js:(.*)\)$/, "$1").split(" ")[0] + " " +
            t.replace(/^_#\(js:/, "").split(": ")[1].split(" ")[0])).toEqual([
            "General the", "General Top", "General Left", "General Width", "General Height",
            "General Title", "General Cell", "General Alpha", "Advanced banding"]);
      });

      it("T11: another invalid General control with no text of its own gets the General fallback", () => {
         general().addControl("other", new UntypedFormControl("", Validators.required));
         expectReason("General tab: a value is not valid.");
         set(advanced().get("bandingXSize"), "0");
         // General comes first in tab order
         expectReason("General tab: a value is not valid.");
      });

      it("A4: the prefix is the same whichever tab is open", () => {
         set(advanced().get("bandingXSize"), "0");
         expectReason(ADV_X);
         comp.defaultTab = "general-tab";
         render();
         expectReason(ADV_X);
      });
   });
});
