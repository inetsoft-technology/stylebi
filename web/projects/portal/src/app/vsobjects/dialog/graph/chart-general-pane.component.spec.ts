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
import { TestBed } from "@angular/core/testing";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { ChartGeneralPaneModel } from "../../model/chart-general-pane-model";
import { draftFromPlain, newFooter } from "../rich-title/rich-title-draft-ops";
import { RichTitleDialogResult } from "../rich-title/rich-title-dialog.component";
import { ChartGeneralPane } from "./chart-general-pane.component";

const launcher = { open: vi.fn() };

function pane(model: Partial<ChartGeneralPaneModel> = {}) {
   const comp = new ChartGeneralPane({} as ModelService, {} as DialogService);
   comp.openRichTitle = launcher.open;
   comp.vsId = "rt-1";
   comp.assemblyName = "Chart1";
   comp.variableValues = ["v1"];
   comp.model = {
      generalPropPaneModel: {} as any,
      tipPaneModel: {} as any,
      titlePropPaneModel: {visible: true, title: "Plain", richTitleMarked: true},
      sizePositionPaneModel: {
         top: 0, left: 0, width: 640, height: 300, container: false, locked: false,
         titleHeight: 41, cellHeight: 0, titleHeightFollowsDensity: false
      },
      paddingPaneModel: {top: 1, left: 2, bottom: 3, right: 4},
      ...model
   };
   return comp;
}

function result(over: Partial<RichTitleDialogResult>): RichTitleDialogResult {
   return {draft: null, toPlain: false, plainValue: null, flatText: null, ...over};
}

describe("ChartGeneralPane rich title", () => {
   beforeEach(() => { launcher.open.mockReset(); });

   it("seeds the dialog from the plain title and passes the unsaved layout", () => {
      const comp = pane();

      comp.editRichTitle();

      const [, args] = launcher.open.mock.calls[0];
      expect(args.runtimeId).toBe("rt-1");
      expect(args.objectId).toBe("Chart1");
      expect(args.variableValues).toEqual(["v1"]);
      expect(args.seed).toEqual({draft: draftFromPlain("Plain"), rich: false});
      expect(args.overrides).toEqual({
         width: 640,
         padding: {top: 1, left: 2, bottom: 3, right: 4},
         userTitleHeight: true,
         titleHeight: 41
      });
   });

   it("leaves userTitleHeight unset when the height has no follow flag", () => {
      const comp = pane();
      delete comp.model.sizePositionPaneModel.titleHeightFollowsDensity;

      comp.editRichTitle();

      expect(launcher.open.mock.calls[0][1].overrides.userTitleHeight).toBeUndefined();
   });

   it("a converted draft switches the title height to follow density", () => {
      const comp = pane();
      const follow = vi.fn();
      comp.sizePositionPane = {titleHeightFollowChanged: follow} as any;
      const draft = draftFromPlain("A");
      launcher.open.mockImplementation((...a: any[]) => {
         a[2](result({draft, flatText: "A flat"}));
      });

      comp.editRichTitle();

      const tp = comp.model.titlePropPaneModel;
      expect(tp.richTitle).toBe(draft);
      expect(tp.flatTitle).toBe("A flat");
      expect(follow).toHaveBeenCalledWith(true);
   });

   it("applyRichTitleResult keeps hideColorLegend on the title pane model", () => {
      const comp = pane();
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("A"), flatText: "A", hideColorLegend: true})));

      comp.editRichTitle();

      expect(comp.model.titlePropPaneModel.hideColorLegend).toBe(true);
   });

   it("reopens with the pending Hide legend, which a later OK keeps", () => {
      const comp = pane();

      comp.editRichTitle();
      expect(launcher.open.mock.calls[0][1].hideColorLegend).toBe(false);

      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("A"), flatText: "A", hideColorLegend: true})));
      comp.editRichTitle();
      expect(comp.model.titlePropPaneModel.hideColorLegend).toBe(true);

      // the dialog opens with the flag and its OK sends it back
      launcher.open.mockImplementation((...a: any[]) => a[2](result({
         draft: draftFromPlain("B"), flatText: "B",
         hideColorLegend: a[1].hideColorLegend ? true : undefined
      })));
      comp.editRichTitle();
      expect(launcher.open.mock.calls[2][1].hideColorLegend).toBe(true);
      expect(comp.model.titlePropPaneModel.hideColorLegend).toBe(true);

      // Undo in the dialog drops it
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("C"), flatText: "C"})));
      comp.editRichTitle();
      expect(launcher.open.mock.calls[3][1].hideColorLegend).toBe(true);
      expect(comp.model.titlePropPaneModel.hideColorLegend).toBeUndefined();
   });

   const EDITS = {
      legends: [{type: "color", field: "R", targets: ["C"], node: false, dimension: true}],
      symbolSize: 20
   };

   it("aResultsLegendEditsArePending", () => {
      const comp = pane();
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("A"), flatText: "A", legendSymbols: EDITS})));

      comp.editRichTitle();

      expect(comp.model.titlePropPaneModel.legendSymbols).toEqual(EDITS);
   });

   it("pendingLegendEditsReachTheLauncherAgain", () => {
      const comp = pane();
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("A"), flatText: "A", legendSymbols: EDITS})));
      comp.editRichTitle();

      launcher.open.mockReset();
      comp.editRichTitle();

      expect(launcher.open.mock.calls[0][1].legendSymbols).toEqual(EDITS);
   });

   it("toPlainDropsPendingLegendEdits", () => {
      const comp = pane();
      comp.model.titlePropPaneModel.legendSymbols = EDITS;
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({toPlain: true, plainValue: "P"})));

      comp.editRichTitle();

      expect(comp.model.titlePropPaneModel.legendSymbols).toBeUndefined();
   });

   it("reopenedOkKeepsThePendingEdit", () => {
      const comp = pane();
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("A"), flatText: "A", legendSymbols: EDITS})));
      comp.editRichTitle();

      launcher.open.mockImplementation((...a: any[]) => a[2](result({
         draft: draftFromPlain("B"), flatText: "B", legendSymbols: a[1].legendSymbols
      })));
      comp.editRichTitle();

      expect(comp.model.titlePropPaneModel.legendSymbols).toEqual(EDITS);
   });

   it("does not touch the title height when the chart was already rich", () => {
      const existing = draftFromPlain("old");
      const comp = pane({
         titlePropPaneModel: {visible: true, title: "t", richTitle: existing,
                              richTitleMarked: true, flatTitle: "old"}
      });
      const follow = vi.fn();
      comp.sizePositionPane = {titleHeightFollowChanged: follow} as any;
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({draft: draftFromPlain("new"), flatText: "new"})));

      comp.editRichTitle();

      expect(follow).not.toHaveBeenCalled();
   });

   it("carries the script flag into the seed", () => {
      const comp = pane({
         titlePropPaneModel: {visible: true, title: "Plain", richTitleMarked: true,
                              scriptSetsTitle: true}
      });

      comp.editRichTitle();

      expect(launcher.open.mock.calls[0][1].seed.scriptSetsTitle).toBe(true);
   });

   it("converting to plain stores the plain value and drops the rich fields", () => {
      const comp = pane({
         titlePropPaneModel: {visible: true, title: "t", richTitle: draftFromPlain("old"),
                              richTitleMarked: true, flatTitle: "old"}
      });
      launcher.open.mockImplementation((...a: any[]) => a[2](
         result({toPlain: true, plainValue: "Plain text"})));

      comp.editRichTitle();

      const tp = comp.model.titlePropPaneModel;
      expect(tp.richTitle).toBeNull();
      expect(tp.title).toBe("Plain text");
      expect(tp.flatTitle).toBeNull();
   });

   it("keeps the draft when the nested dialog is cancelled", () => {
      const comp = pane({
         titlePropPaneModel: {visible: true, title: "t", richTitle: draftFromPlain("old"),
                              richTitleMarked: true, flatTitle: "old"}
      });
      const before = JSON.parse(JSON.stringify(comp.model.titlePropPaneModel));
      launcher.open.mockImplementation(() => {});

      comp.editRichTitle();

      expect(comp.model.titlePropPaneModel).toEqual(before);
   });

   it("carries the script's run names into the seed", () => {
      const comp = pane({
         titlePropPaneModel: {visible: true, title: "Plain", richTitleMarked: true,
                              scriptRunNames: ["delta"]}
      });

      comp.editRichTitle();

      const seed = launcher.open.mock.calls[0][1].seed;
      expect(seed.scriptRunNames).toEqual(["delta"]);
      expect(seed.draft.cells[0].runs[0].name).toBe("title");
   });
});

describe("ChartGeneralPane footer", () => {
   const open = vi.fn();
   const footerPane = (model: Partial<ChartGeneralPaneModel>) => {
      const comp = pane({footerMarked: true, ...model});
      comp.openFooter = open;
      return comp;
   };

   beforeEach(() => { open.mockReset(); });

   it("seeds the dialog with a new or the pending footer and the unsaved layout", () => {
      const comp = footerPane({});
      comp.editFooter();

      const [, args] = open.mock.calls[0];
      expect(args.runtimeId).toBe("rt-1");
      expect(args.objectId).toBe("Chart1");
      expect(args.seed).toEqual({draft: newFooter(), rich: false});
      expect(args.overrides).toEqual({
         width: 640, height: 300, padding: {top: 1, left: 2, bottom: 3, right: 4},
         titleVisible: true, userTitleHeight: true, titleHeight: 41
      });

      const footer = newFooter();
      open.mockImplementation((...a: any[]) => a[2](result({draft: footer})));
      comp.editFooter();
      expect(comp.model.footer).toBe(footer);
      expect(comp.model.titlePropPaneModel.title).toBe("Plain");

      open.mockImplementation((...a: any[]) => a[2](result({draft: null})));
      comp.editFooter();
      expect(open.mock.calls[2][1].seed).toEqual({draft: footer, rich: true});
      expect(comp.model.footer).toBeNull();
   });

   it("cancel leaves the pending footer", () => {
      const footer = newFooter();
      const comp = footerPane({footer});
      comp.editFooter();
      expect(comp.model.footer).toBe(footer);
   });

   it("shows its button only for a marked chart", () => {
      for(const marked of [true, undefined]) {
         TestBed.configureTestingModule({
            imports: [ChartGeneralPane],
            providers: [{provide: ModelService, useValue: {}}, {provide: DialogService, useValue: {}}]
         });
         TestBed.overrideComponent(
            ChartGeneralPane, {set: {imports: [], schemas: [NO_ERRORS_SCHEMA]}});
         const fixture = TestBed.createComponent(ChartGeneralPane);
         fixture.componentInstance.model = pane({footerMarked: marked}).model;
         fixture.componentInstance.openFooter = open;
         fixture.detectChanges();
         const button = fixture.nativeElement.querySelector("#chart-footer-button");
         expect(!!button).toBe(!!marked);
         button?.click();
         TestBed.resetTestingModule();
      }

      expect(open).toHaveBeenCalledTimes(1);
   });
});
