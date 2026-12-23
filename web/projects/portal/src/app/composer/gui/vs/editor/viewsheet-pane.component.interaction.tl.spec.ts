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
 * VSPane — Pass 1: Interaction
 *
 * Risk-first coverage:
 *   Group 1  [Risk 3] — processSetViewsheetInfoCommand: updates vs.label, vs.layouts,
 *                        vs.baseEntry, viewsheetBackground, vs.statusText, hasScript,
 *                        hideNotifications; sends bindingtree refresh event.
 *   Group 1b [Risk 2] — processOfferVizMarkCommand: mark offer replaces the Modernize bar;
 *                        switch-mark event, dismissal, withdrawn on a later page change.
 *   Group 2  [Risk 3] — @Output emitters: copyAssembly/cutAssembly/removeAssembly/
 *                        bringToFront/Forward/sendToBack/Backward emit correct outputs.
 *   Group 3  [Risk 3] — processAddVSObjectCommand: new object pushed; existing name →
 *                        replaceObject called; z-indexes updated.
 *   Group 4  [Risk 3] — processCloseSheetCommand: emits onSheetClose with vs.
 *   Group 5  [Risk 3] — processSaveSheetCommand: sets vs.newSheet=false, updates
 *                        vs.savePoint and vs.id, shows notifications.success,
 *                        emits onSaveViewsheet — gettingStarted=false path.
 *   Group 6  [Risk 3] — processUpdateUndoStateCommand: updates vs.points, vs.current,
 *                        vs.savePoint, emits onSheetChange.
 *   Group 7  [Risk 3] — processSetRuntimeIdCommand: sets vs.runtimeId,
 *                        viewsheetClient.runtimeId, dialogService.setSheetId.
 *   Group 8  [Risk 2] — processVSDependencyChangedCommand: emits onDependencyChanged.
 *   Group 9  [Risk 2] — processReopenSheetCommand: emits onSheetReload when id matches;
 *                        does NOT emit when ids differ.
 *   Group 10 [Risk 2] — processRenameVSObjectCommand: renames absoluteName in vsObjects;
 *                        updates variableNames.
 *   Group 11 [Risk 2] — processChangeCurrentLayoutCommand: null layout clears
 *                        vs.currentLayout; non-null sets vs.currentLayout to new VSLayoutModel.
 *   Group 12 [Risk 2] — processSetGrayedOutFieldsCommand: emits onGrayedOutFields.
 *   Group 13 [Risk 2] — processUpdateLayoutUndoStateCommand: when vs.currentLayout present,
 *                        updates vs.layoutPoint and emits onSheetChange.
 *   Group 14 [Risk 2] — onKeydown: Ctrl+A selects all; Esc clears focused assemblies.
 *   Group 15 [Risk 2] — zoom: increments/decrements vs.scale; boundary guards;
 *                        context-menu Zoom In/Out labels and actions (Bug #10350).
 *   Group 16 [Risk 2] — isInZone: returns false for ClearLoading/ShowLoadingMask; true otherwise.
 *   Group 17 [Risk 1] — getAssemblyName: returns null.
 *   Group 18 [Risk 1] — layoutToolbarVisible: true when layouts.length > 1.
 *   Group 19 [Risk 1] — trackByFn: returns object.absoluteName.
 *   Group 20 [Risk 1] — layoutName: returns currentLayout.name or "_#(js:Master)".
 *   Group 21 [Risk 1] — isFilterInMaxModeView: true when maxModeAssembly set + adhocFilter.
 *   Group 22 [Risk 3] — drop: rejects embedding self viewsheet (Bug #16088).
 */

import { makeMocks, renderComponent } from "./viewsheet-pane.component.test-helpers";
import { VSLayoutModel } from "../../../data/vs/vs-layout-model";
import { DashboardMenuRules } from "../dashboard-menu-rules";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { TestUtils } from "../../../../common/test/test-utils";
import { ComponentTool } from "../../../../common/util/component-tool";
import { By } from "@angular/platform-browser";
import { of, Subject, throwError } from "rxjs";
import { Tool } from "../../../../../../../shared/util/tool";

afterEach(() => vi.restoreAllMocks());

// ---------------------------------------------------------------------------
// Group 1: processSetViewsheetInfoCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — processSetViewsheetInfoCommand", () => {

   // Regression-sensitive: vs.label displayed in tab title; layouts drive the toolbar;
   // wrong background breaks guideLineColor computation.
   it("should update vs.label from assemblyInfo.name", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.label = "Old";

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "NewLabel" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#ffffff", statusText: "Ready", snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: false,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect(comp.vs.label).toBe("NewLabel");
   });

   it("should update vs.layouts from command.layouts", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: ["Layout1", "Layout2"],
         baseEntry: null,
         info: { viewsheetBackground: "#FFFFFF", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: true,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect(comp.vs.layouts).toEqual(["Layout1", "Layout2"]);
   });

   it("should set viewsheetBackground from command.info", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#aabbcc", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: false,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect((comp as any).viewsheetBackground).toBe("#aabbcc");
   });

   it("should set hasScript from command.hasScript", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      (comp as any).hasScript = false;

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#FFFFFF", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: true,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect((comp as any).hasScript).toBe(true);
   });

   it("should set hideNotifications from command.hideNotifications", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#FFFFFF", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: false,
         hideNotifications: true,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect((comp as any).hideNotifications).toBe(true);
   });

   it("should send bindingtree refresh event via sendEvent", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#FFFFFF", statusText: "ok", snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: false,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      // vs.socketConnection is set to viewsheetClient in ngOnInit, so both point to vsClient mock
      expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith(
         "/events/vs/bindingtree/gettreemodel",
         expect.anything(),
      );
   });

   it("should store the modernizable flag on the sheet", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#ffffff", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null, modernizable: true },
         linkUri: null,
         hasScript: false,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect(comp.vs.modernizable).toBe(true);
   });

   it("should treat a missing modernizable flag as false", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.modernizable = true;

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#ffffff", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null },
         linkUri: null,
         hasScript: false,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect(comp.vs.modernizable).toBe(false);
   });

   const modernizeEntry = (comp: any) => comp.menuActions
      .reduce((all: any[], group: any) => all.concat(group.actions), [])
      .find((action: any) => action.id() === "composer vspane modernize");

   it("shows Modernize... whenever modernization is available, even with nothing unmarked", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.modernizeAvailable = true;
      comp.vs.modernizable = false;
      comp.vs.newSheet = false;

      const entry = modernizeEntry(comp);

      expect(entry.label()).toBe("_#(js:composer.vs.modernize.menu)...");
      expect(entry.visible()).toBe(true);
   });

   it("hides Modernize... when deployed or unavailable", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.modernizable = true;
      comp.vs.modernizeAvailable = false;
      const entry = modernizeEntry(comp);

      expect(entry.visible()).toBe(false);

      comp.vs.modernizeAvailable = true;
      comp.deployed = true;
      expect(entry.visible()).toBe(false);
   });

   it("hides Modernize... when the sheet is fully modern and never saved", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.modernizeAvailable = true;
      comp.vs.modernizable = false;
      comp.vs.newSheet = true;

      expect(modernizeEntry(comp).visible()).toBe(false);
   });

   it("opens the dialog from the bar", async () => {
      const mocks = makeMocks();
      const { comp, fixture } = await renderComponent(mocks);
      const spy = vi.spyOn(comp, "openModernizeDialog").mockImplementation(() => {});
      comp.vs.modernizable = true;
      comp.vs.modernizeBarDismissed = false;
      comp.deployed = false;
      fixture.detectChanges();

      fixture.debugElement.query(By.css("modernize-bar")).triggerEventHandler("onModernize");

      expect(spy).toHaveBeenCalled();
   });

   const openWith = async (result: any) => {
      const mocks = makeMocks();
      mocks.modelService.getModel.mockReturnValue(of({ keepAvailable: true }));
      mocks.modalService.open.mockReturnValue({ result: Promise.resolve(result) });
      const { comp } = await renderComponent(mocks);
      comp.vs.runtimeId = "rt 1";
      comp.vs.modernizable = true;
      comp.openModernizeDialog();
      return { mocks, comp };
   };

   it("sends the modernize event for keep with the chosen mode", async () => {
      const { mocks } = await openWith({ choice: "keep", dark: true });

      await vi.waitFor(() => expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/modernize", { dark: true }));
      expect(mocks.modelService.getModel).toHaveBeenCalledWith(
         "../api/composer/vs/modernize-dialog-model/" + Tool.byteEncode("rt 1"));
   });

   it("sends the modernize event for keep with light", async () => {
      const { mocks } = await openWith({ choice: "keep", dark: false });

      await vi.waitFor(() => expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/modernize", { dark: false }));
   });

   it("sends the copy event with the name and the chosen mode", async () => {
      const { mocks } = await openWith({ choice: "copy", name: "S (modern)", dark: false });

      await vi.waitFor(() => expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/modernize-copy", { name: "S (modern)", dark: false }));
   });

   it("sends nothing when the dialog is cancelled", async () => {
      const mocks = makeMocks();
      mocks.modelService.getModel.mockReturnValue(of({ keepAvailable: true }));
      const { comp } = await renderComponent(mocks);

      comp.openModernizeDialog();
      await vi.waitFor(() => expect(mocks.modalService.open).toHaveBeenCalled());
      await Promise.resolve();

      expect(mocks.vsClient.sendEvent).not.toHaveBeenCalledWith(
         "/events/composer/viewsheet/modernize", expect.anything());
   });

   it("opens only one dialog when pressed twice before the model arrives", async () => {
      const mocks = makeMocks();
      const model = new Subject<any>();
      mocks.modelService.getModel.mockReturnValue(model);
      const { comp } = await renderComponent(mocks);

      comp.openModernizeDialog();
      comp.openModernizeDialog();
      model.next({ keepAvailable: true });

      expect(mocks.modelService.getModel).toHaveBeenCalledTimes(1);
      expect(mocks.modalService.open).toHaveBeenCalledTimes(1);
   });

   it("clears the guard when the model fetch fails", async () => {
      const mocks = makeMocks();
      mocks.modelService.getModel.mockReturnValueOnce(throwError(() => "boom"));
      const { comp } = await renderComponent(mocks);

      comp.openModernizeDialog();

      expect(mocks.modalService.open).not.toHaveBeenCalled();

      mocks.modelService.getModel.mockReturnValue(of({ keepAvailable: true }));
      comp.openModernizeDialog();

      expect(mocks.modalService.open).toHaveBeenCalledTimes(1);
   });

   it("clears the guard when opening the modal throws", async () => {
      const mocks = makeMocks();
      mocks.modelService.getModel.mockReturnValue(of({ keepAvailable: true }));
      mocks.modalService.open.mockImplementationOnce(() => { throw new Error("open failed"); });
      const errorSpy = vi.spyOn(console, "error").mockImplementation(() => {});
      const { comp } = await renderComponent(mocks);

      comp.openModernizeDialog();
      comp.openModernizeDialog();

      expect(errorSpy).toHaveBeenCalledWith(expect.objectContaining({ message: "open failed" }));
      expect(mocks.modelService.getModel).toHaveBeenCalledTimes(2);
      expect(mocks.modalService.open).toHaveBeenCalledTimes(2);
   });

   it("uses the copy wording in Revert's confirm on a copy", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.revertable = true;
      comp.vs.modernCopyOf = "A/B";
      const confirmSpy = vi.spyOn<any, any>(comp, "confirm").mockResolvedValue(false);
      const formatSpy = vi.spyOn(Tool, "formatCatalogString").mockReturnValue("copy wording A/B");

      await comp.revert();

      expect(formatSpy).toHaveBeenCalledWith("_#(js:composer.vs.revert.confirmCopy)", ["A/B"]);
      expect(confirmSpy).toHaveBeenCalledWith("copy wording A/B");
   });

   it("stores the modernizeAvailable and modernCopyOf info keys", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetViewsheetInfoCommand", {
         assemblyInfo: { name: "VS" },
         layouts: [],
         baseEntry: null,
         info: { viewsheetBackground: "#ffffff", statusText: null, snapGrid: 20,
                 templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
                 messageLevels: null, modernizeAvailable: true, modernCopyOf: "A/B" },
         linkUri: null,
         hasScript: false,
         hideNotifications: false,
         annotation: false,
         annotated: false,
         formTable: false,
      });

      expect(comp.vs.modernizeAvailable).toBe(true);
      expect(comp.vs.modernCopyOf).toBe("A/B");
   });

   it("should keep the menu entry after the bar is dismissed", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.modernizable = true;
      comp.vs.modernizeAvailable = true;
      comp.vs.modernizeBarDismissed = true;
      const entry = modernizeEntry(comp);

      expect(entry.visible()).toBe(true);
      expect(comp.modernizeOffered).toBe(false);
   });

   it("should hide both the bar and the menu entry as soon as modernize is pressed", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.modernizable = true;
      comp.vs.modernizeAvailable = true;
      comp.vs.newSheet = true;

      comp.modernize(false);

      const entry = comp.menuActions
         .reduce((all, group) => all.concat(group.actions), [])
         .find(action => action.id() === "composer vspane modernize");

      expect(comp.vs.modernizable).toBe(false);
      expect(entry.visible()).toBe(false);
   });

   it("should offer Revert in the canvas menu only where there is marked content", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const entry = comp.menuActions
         .reduce((all, group) => all.concat(group.actions), [])
         .find(action => action.id() === "composer vspane revert");

      comp.vs.revertable = false;
      expect(entry.visible()).toBe(false);

      comp.vs.revertable = true;
      expect(entry.visible()).toBe(true);
   });

   it("should not send the revert event when the confirmation is declined", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.revertable = true;
      const confirmSpy = vi.spyOn<any, any>(comp, "confirm").mockResolvedValue(false);

      await comp.revert();

      // the dialog text of a destructive action: an empty or wrong key would still resolve
      expect(confirmSpy).toHaveBeenCalledWith("_#(js:composer.vs.revert.confirm)");
      expect(mocks.vsClient.sendEvent).not.toHaveBeenCalledWith(
         "/events/composer/viewsheet/revert");
      expect(comp.vs.revertable).toBe(true);
   });

   it("should suppress the Modernize bar for the session once a sheet is reverted", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.revertable = true;
      comp.vs.modernizeBarDismissed = false;
      const confirmSpy = vi.spyOn<any, any>(comp, "confirm").mockResolvedValue(true);

      await comp.revert();

      expect(confirmSpy).toHaveBeenCalledWith("_#(js:composer.vs.revert.confirm)");
      expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/revert");
      expect(comp.vs.revertable).toBe(false);
      // modernizable is recomputed on every refresh, so a reverted sheet re-arms the bar
      // immediately; reusing the per-session dismissal is what stops it offering to undo this
      expect(comp.vs.modernizeBarDismissed).toBe(true);
   });

   const canvasEntries = (comp: any) => comp.menuActions
      .reduce((all: any[], group: any) => all.concat(group.actions), [])
      .filter((action: any) =>
         ["composer vspane modernize", "composer vspane revert"].includes(action.id()));

   it("gives a layout the canvas's own Modernize and Revert entries", async () => {
      const mocks = makeMocks();
      const { comp, fixture } = await renderComponent(mocks);
      comp.vs.currentLayout = new VSLayoutModel();
      fixture.detectChanges();

      const pane = fixture.debugElement.query(By.css("layout-pane"));
      const given = pane.properties["dashboardActions"];
      const canvas = canvasEntries(comp);

      expect(canvas.length).toBe(2);
      expect(given.length).toBe(2);
      expect(given[0]).toBe(canvas[0]);
      expect(given[1]).toBe(canvas[1]);
   });

   it("opens the dialog from a layout's Modernize entry", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const spy = vi.spyOn(comp, "openModernizeDialog").mockImplementation(() => {});

      comp.dashboardActions
         .find(action => action.id() === "composer vspane modernize").action(null);

      expect(spy).toHaveBeenCalled();
   });

   it("reverts from a layout's Revert entry", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const spy = vi.spyOn(comp, "revert").mockResolvedValue(undefined);

      comp.dashboardActions
         .find(action => action.id() === "composer vspane revert").action(null);

      expect(spy).toHaveBeenCalled();
   });

   // Bug #84644 D15/T1: the top bar's Dashboard menu reads the same rule source, so the two never
   // disagree. The expected values are the issue's rules, written out, not read from the rules.
   it("D15: the right-click's Options, Modernize and Revert follow the shared rules for every flag combination", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const entry = (id: string) => comp.menuActions
         .reduce((all, group) => all.concat(group.actions), [])
         .find(action => action.id() === id);
      const bools = [true, false];

      for(const deployed of bools) {
         comp.deployed = deployed;

         for(const available of bools) {
            for(const modernizable of bools) {
               for(const newSheet of bools) {
                  for(const revertable of bools) {
                     comp.vs.modernizeAvailable = available;
                     comp.vs.modernizable = modernizable;
                     comp.vs.newSheet = newSheet;
                     comp.vs.revertable = revertable;

                     const modernize = available && !deployed && (modernizable || !newSheet);
                     const revert = revertable && !deployed;

                     expect(!!entry("composer vspane modernize").visible()).toBe(modernize);
                     expect(!!entry("composer vspane revert").visible()).toBe(revert);
                     expect(!!entry("composer vspane options").visible()).toBe(!deployed);
                     expect(DashboardMenuRules.modernizeVisible(comp.vs, deployed)).toBe(modernize);
                     expect(DashboardMenuRules.revertVisible(comp.vs, deployed)).toBe(revert);
                     expect(DashboardMenuRules.optionsVisible(deployed)).toBe(!deployed);
                  }
               }
            }
         }
      }
   });
});

// ---------------------------------------------------------------------------
// Group 1b: processOfferVizMarkCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processOfferVizMarkCommand", () => {
   // the bar renders as a bare element under componentImports: [], so read its bound properties
   const bars = (fixture: any): any[] =>
      Array.from(fixture.nativeElement.querySelectorAll("modernize-bar"));

   const infoCommand = (background: string) => ({
      assemblyInfo: { name: "VS" },
      layouts: [],
      baseEntry: null,
      info: { viewsheetBackground: background, statusText: null, snapGrid: 20,
              templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
              messageLevels: null, modernizable: true },
      linkUri: null,
      hasScript: false,
      hideNotifications: false,
      annotation: false,
      annotated: false,
      formTable: false,
   });

   it("should show the dark offer in place of the Modernize bar", async () => {
      const mocks = makeMocks();
      const { fixture, comp } = await renderComponent(mocks);
      comp.vs.modernizable = true;
      fixture.detectChanges();
      expect(bars(fixture).map(bar => bar.message)).toEqual([comp.modernizeMessage]);

      mocks.dispatchCommand("OfferVizMarkCommand", { dark: true });
      fixture.detectChanges();

      const shown = bars(fixture);
      expect(shown).toHaveLength(1);
      expect(shown[0].message).toBe("_#(js:composer.vs.markOffer.toDark.message)");
      expect(shown[0].actionLabel).toBe("_#(js:composer.vs.markOffer.toDark.action)");
   });

   it("should show the light offer for a light target", async () => {
      const mocks = makeMocks();
      const { fixture } = await renderComponent(mocks);

      mocks.dispatchCommand("OfferVizMarkCommand", { dark: false });
      fixture.detectChanges();

      const shown = bars(fixture);
      expect(shown).toHaveLength(1);
      expect(shown[0].message).toBe("_#(js:composer.vs.markOffer.toLight.message)");
      expect(shown[0].actionLabel).toBe("_#(js:composer.vs.markOffer.toLight.action)");
   });

   it("should send the switch-mark event when the action is pressed", async () => {
      const mocks = makeMocks();
      const { fixture, comp } = await renderComponent(mocks);
      mocks.dispatchCommand("OfferVizMarkCommand", { dark: true });
      fixture.detectChanges();

      bars(fixture)[0].dispatchEvent(new CustomEvent("onModernize"));
      fixture.detectChanges();

      expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/switch-mark", { dark: true });
      expect(mocks.vsClient.sendEvent).not.toHaveBeenCalledWith(
         "/events/composer/viewsheet/modernize");
      expect(comp.markOffer).toBeNull();
      expect(bars(fixture)).toHaveLength(0);
   });

   it("should hide the offer when dismissed", async () => {
      const mocks = makeMocks();
      const { fixture, comp } = await renderComponent(mocks);
      mocks.dispatchCommand("OfferVizMarkCommand", { dark: true });
      fixture.detectChanges();

      bars(fixture)[0].dispatchEvent(new CustomEvent("onDismiss"));
      fixture.detectChanges();

      expect(comp.markOffer).toBeNull();
      expect(bars(fixture)).toHaveLength(0);
      expect(mocks.vsClient.sendEvent).not.toHaveBeenCalledWith(
         "/events/composer/viewsheet/switch-mark", expect.anything());
   });

   it("should withdraw the offer when the page background changes again", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      mocks.dispatchCommand("SetViewsheetInfoCommand", infoCommand("#000000"));
      mocks.dispatchCommand("OfferVizMarkCommand", { dark: true });

      mocks.dispatchCommand("SetViewsheetInfoCommand", infoCommand("#ffffff"));

      expect(comp.markOffer).toBeNull();
   });

   it("should keep the offer across a refresh that leaves the background alone", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      mocks.dispatchCommand("SetViewsheetInfoCommand", infoCommand("#000000"));
      mocks.dispatchCommand("OfferVizMarkCommand", { dark: true });

      mocks.dispatchCommand("SetViewsheetInfoCommand", infoCommand("#000000"));

      expect(comp.markOffer).toBe("dark");
   });
});

// ---------------------------------------------------------------------------
// Group 2: @Output emitters [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — @Output emitters", () => {

   // Regression-sensitive: copyAssembly must call vs.selectAssembly before emitting so the
   // parent always sees the assembly selected when the onCopy event fires.
   it("copyAssembly should emit onCopy with model and call vs.selectAssembly", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const selectSpy = vi.spyOn(comp.vs, "selectAssembly");
      const emitSpy = vi.fn();
      comp.onCopy.subscribe(emitSpy);
      const model: any = { absoluteName: "Chart1", objectType: "VSChart" };

      comp.copyAssembly(model);

      expect(selectSpy).toHaveBeenCalledWith(model);
      expect(emitSpy).toHaveBeenCalledWith(model);
   });

   it("cutAssembly should emit onCut with model and call vs.selectAssembly", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const selectSpy = vi.spyOn(comp.vs, "selectAssembly");
      const emitSpy = vi.fn();
      comp.onCut.subscribe(emitSpy);
      const model: any = { absoluteName: "Chart1", objectType: "VSChart" };

      comp.cutAssembly(model);

      expect(selectSpy).toHaveBeenCalledWith(model);
      expect(emitSpy).toHaveBeenCalledWith(model);
   });

   it("removeAssembly should emit onRemove with model", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const emitSpy = vi.fn();
      comp.onRemove.subscribe(emitSpy);
      const model: any = { absoluteName: "Table1", objectType: "VSTable" };

      comp.removeAssembly(model);

      expect(emitSpy).toHaveBeenCalledWith(model);
   });

   it("bringAssemblyToFront should emit onBringToFront", async () => {
      const { comp } = await renderComponent();
      const emitSpy = vi.fn();
      comp.onBringToFront.subscribe(emitSpy);
      const model: any = { absoluteName: "Chart1" };

      comp.bringAssemblyToFront(model);

      expect(emitSpy).toHaveBeenCalledWith(model);
   });

   it("bringAssemblyForward should emit onBringForward", async () => {
      const { comp } = await renderComponent();
      const emitSpy = vi.fn();
      comp.onBringForward.subscribe(emitSpy);
      const model: any = { absoluteName: "Chart1" };

      comp.bringAssemblyForward(model);

      expect(emitSpy).toHaveBeenCalledWith(model);
   });

   it("sendAssemblyToBack should emit onSendToBack", async () => {
      const { comp } = await renderComponent();
      const emitSpy = vi.fn();
      comp.onSendToBack.subscribe(emitSpy);
      const model: any = { absoluteName: "Chart1" };

      comp.sendAssemblyToBack(model);

      expect(emitSpy).toHaveBeenCalledWith(model);
   });

   it("sendAssemblyBackward should emit onSendBackward", async () => {
      const { comp } = await renderComponent();
      const emitSpy = vi.fn();
      comp.onSendBackward.subscribe(emitSpy);
      const model: any = { absoluteName: "Chart1" };

      comp.sendAssemblyBackward(model);

      expect(emitSpy).toHaveBeenCalledWith(model);
   });
});

// ---------------------------------------------------------------------------
// Group 3: processAddVSObjectCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — processAddVSObjectCommand", () => {

   // Regression-sensitive: new objects must be pushed and z-indexes updated immediately;
   // if name already exists the array entry must be replaced in-place, not doubled.
   it("should push a new object to vs.vsObjects when name not present", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.vsObjects = [];
      const model: any = {
         absoluteName: "Chart1", objectType: "VSChart",
         objectFormat: { zIndex: 1, left: 0, top: 0, width: 100, height: 100 },
      };

      mocks.dispatchCommand("AddVSObjectCommand", { name: "Chart1", model, parent: null });

      expect(comp.vs.vsObjects).toHaveLength(1);
      expect(comp.vs.vsObjects[0].absoluteName).toBe("Chart1");
   });

   it("should replace existing object by absoluteName when name already present", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const oldModel: any = {
         absoluteName: "Chart1", objectType: "VSChart",
         objectFormat: { zIndex: 1, left: 0, top: 0, width: 100, height: 100 },
      };
      comp.vs.vsObjects = [oldModel];
      const newModel: any = {
         absoluteName: "Chart1", objectType: "VSChart",
         objectFormat: { zIndex: 2, left: 10, top: 10, width: 200, height: 200 },
      };

      mocks.dispatchCommand("AddVSObjectCommand", { name: "Chart1", model: newModel, parent: null });

      expect(comp.vs.vsObjects).toHaveLength(1);
   });

   it("should call composerObjectService.updateLayerMovement for each object after add", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.vsObjects = [];
      const model: any = {
         absoluteName: "Chart1", objectType: "VSChart",
         objectFormat: { zIndex: 1, left: 0, top: 0, width: 100, height: 100 },
      };

      mocks.dispatchCommand("AddVSObjectCommand", { name: "Chart1", model, parent: null });

      expect(mocks.composerObjectService.updateLayerMovement).toHaveBeenCalled();
   });

   describe("scrolling a clicked-in object into view", () => {
      const tallChart = (): any => ({
         absoluteName: "Chart1", objectType: "VSChart",
         objectFormat: { zIndex: 1, left: 10, top: 2000, width: 300, height: 200 },
      });

      const scrollTopAfterAdd = async (reveal: boolean, scale: number = 1, model = tallChart()) => {
         vi.useFakeTimers();

         try {
            const mocks = makeMocks();
            mocks.composerObjectService.consumeRevealRequest.mockReturnValue(reveal);
            const { comp } = await renderComponent(mocks);
            const pane: HTMLElement = comp.vsPane.nativeElement;
            Object.defineProperty(pane, "clientHeight", { value: 600, configurable: true });
            pane.scrollTop = 0;
            comp.vs.vsObjects = [];
            comp.vs.scale = scale;

            mocks.dispatchCommand("AddVSObjectCommand",
                                  { name: "Chart1", model, parent: null });
            vi.runAllTimers();

            return pane.scrollTop;
         }
         finally {
            vi.useRealTimers();
         }
      };

      it("should scroll to the new object when a reveal was requested", async () => {
         // bottom edge 2200 + 10 margin - view height 600
         expect(await scrollTopAfterAdd(true)).toBe(1610);
      });

      it("should scroll by the zoomed position of the object when zoomed out", async () => {
         // bottom edge 2200 * 0.5 + 10 margin - view height 600
         expect(await scrollTopAfterAdd(true, 0.5)).toBe(510);
      });

      it("should scroll by the zoomed position of the object when zoomed in", async () => {
         // bottom edge 2200 * 2 + 10 margin - view height 600
         expect(await scrollTopAfterAdd(true, 2)).toBe(3810);
      });

      it("should not scroll for an object inside a container", async () => {
         const inContainer = { ...tallChart(), container: "Tab1" };

         expect(await scrollTopAfterAdd(true, 1, inContainer)).toBe(0);
      });

      it("should leave the scroll position alone for an add without a request", async () => {
         expect(await scrollTopAfterAdd(false)).toBe(0);
      });
   });
});

// ---------------------------------------------------------------------------
// Group 4: processCloseSheetCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — processCloseSheetCommand", () => {

   // Regression-sensitive: onSheetClose must emit so the parent removes the tab;
   // missing emit leaves an orphaned non-functional tab.
   it("should emit onSheetClose with the current vs", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const emitSpy = vi.fn();
      comp.onSheetClose.subscribe(emitSpy);

      mocks.dispatchCommand("CloseSheetCommand", {});

      expect(emitSpy).toHaveBeenCalledWith(comp.vs);
   });
});

// ---------------------------------------------------------------------------
// Group 5: processSaveSheetCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — processSaveSheetCommand", () => {

   // Regression-sensitive: vs.newSheet must be cleared after first save so subsequent
   // saves use the update code path.
   it("should set vs.newSheet=false on save", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.newSheet = true;

      mocks.dispatchCommand("SaveSheetCommand", { savePoint: 5, id: "saved-vs" });

      expect(comp.vs.newSheet).toBe(false);
   });

   it("should update vs.id and vs.savePoint from command", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SaveSheetCommand", { savePoint: 7, id: "new-vs-id" });

      expect(comp.vs.savePoint).toBe(7);
      expect(comp.vs.id).toBe("new-vs-id");
   });

   it("should show success notification", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SaveSheetCommand", { savePoint: 1, id: "vs" });

      expect(mocks.notifications.success).toHaveBeenCalledWith(
         "_#(js:common.viewsheet.saveSuccess)",
      );
   });

   // the modern copy reports its own save with a "Created" message
   it("should update the sheet without the success notification for a quiet save", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SaveSheetCommand", { savePoint: 4, id: "copy-vs", quiet: true });

      expect(comp.vs.id).toBe("copy-vs");
      expect(comp.vs.savePoint).toBe(4);
      expect(mocks.notifications.success).not.toHaveBeenCalled();
   });

   it("should NOT emit onOpenVSOnPortal when vs.gettingStarted=false", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.gettingStarted = false;
      const portalSpy = vi.fn();
      comp.onOpenVSOnPortal.subscribe(portalSpy);

      mocks.dispatchCommand("SaveSheetCommand", { savePoint: 1, id: "vs" });

      expect(portalSpy).not.toHaveBeenCalled();
   });

   it("should emit onOpenVSOnPortal with vs.id when vs.gettingStarted=true", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.gettingStarted = true;
      const portalSpy = vi.fn();
      comp.onOpenVSOnPortal.subscribe(portalSpy);

      mocks.dispatchCommand("SaveSheetCommand", { savePoint: 1, id: "portal-vs-id" });

      expect(portalSpy).toHaveBeenCalledWith("portal-vs-id");
   });
});

// Group 5b: SetAgentActiveCommand is ignored [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane -- SetAgentActiveCommand (Bug #82242)", () => {

   // The pairing belongs to the whole Composer tab, so a late per-sheet command must not mark
   // the sheet itself.
   it("should not record per-sheet agent state", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetAgentActiveCommand", { active: true, ownerLabel: "alice" });

      expect((comp.vs as any).agentConnected).toBeUndefined();
      expect((comp.vs as any).agentOwnerLabel).toBeUndefined();
   });
});

// ---------------------------------------------------------------------------
// Group 6: processUpdateUndoStateCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — processUpdateUndoStateCommand", () => {

   it("should update vs.points, vs.current, vs.savePoint and emit onSheetChange", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const changeSpy = vi.fn();
      comp.onSheetChange.subscribe(changeSpy);

      mocks.dispatchCommand("UpdateUndoStateCommand", {
         points: 10,
         current: 3,
         savePoint: 2,
      });

      expect(comp.vs.points).toBe(10);
      expect(comp.vs.current).toBe(3);
      expect(comp.vs.savePoint).toBe(2);
      expect(changeSpy).toHaveBeenCalledWith(comp.vs);
   });
});

// ---------------------------------------------------------------------------
// Group 7: processSetRuntimeIdCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — processSetRuntimeIdCommand", () => {

   // Regression-sensitive: vs.runtimeId drives HTTP routing; viewsheetClient.runtimeId
   // must also be set so heartbeats use the correct id; dialogService.setSheetId ties
   // dialogs to this sheet.
   it("should set vs.runtimeId, viewsheetClient.runtimeId and call dialogService.setSheetId", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);

      mocks.dispatchCommand("SetRuntimeIdCommand", {
         runtimeId: "rt-123",
         permissions: [],
      });

      expect(comp.vs.runtimeId).toBe("rt-123");
      expect(mocks.vsClient.runtimeId).toBe("rt-123");
      expect(mocks.dialogService.setSheetId).toHaveBeenCalledWith("rt-123");
   });
});

// ---------------------------------------------------------------------------
// Group 8: processVSDependencyChangedCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processVSDependencyChangedCommand", () => {

   it("should emit onDependencyChanged with [vs, command.wizard]", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const emitSpy = vi.fn();
      comp.onDependencyChanged.subscribe(emitSpy);

      mocks.dispatchCommand("VSDependencyChangedCommand", { wizard: true });

      expect(emitSpy).toHaveBeenCalledWith([comp.vs, true]);
   });
});

// ---------------------------------------------------------------------------
// Group 9: processReopenSheetCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processReopenSheetCommand", () => {

   it("should emit onSheetReload when command.id matches vs.id", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.id = "1^1^__NULL^TestVS";
      const reloadSpy = vi.fn();
      comp.onSheetReload.subscribe(reloadSpy);

      mocks.dispatchCommand("ReopenSheetCommand", { id: "1^1^__NULL^TestVS" });

      expect(reloadSpy).toHaveBeenCalledWith(comp.vs);
   });

   it("should NOT emit onSheetReload when command.id differs from vs.id", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.id = "1^1^__NULL^TestVS";
      const reloadSpy = vi.fn();
      comp.onSheetReload.subscribe(reloadSpy);

      mocks.dispatchCommand("ReopenSheetCommand", { id: "different-id" });

      expect(reloadSpy).not.toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 10: processRenameVSObjectCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processRenameVSObjectCommand", () => {

   it("should rename absoluteName in vs.vsObjects", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const obj: any = {
         absoluteName: "OldChart",
         objectType: "VSChart",
         objectFormat: { zIndex: 1, left: 0, top: 0, width: 100, height: 100 },
      };
      comp.vs.vsObjects = [obj];

      mocks.dispatchCommand("RenameVSObjectCommand", {
         oldName: "OldChart",
         newName: "NewChart",
      });

      expect(comp.vs.vsObjects[0].absoluteName).toBe("NewChart");
   });

   it("should call uiContextService.objectRenamed with oldName", async () => {
      const mocks = makeMocks();
      const { comp, fixture } = await renderComponent(mocks);
      // uiContextService is accessed via the injector — get it through the comp's injector
      const uiContext = fixture.debugElement.injector.get(UIContextService);
      const obj: any = {
         absoluteName: "OldChart",
         objectType: "VSChart",
         objectFormat: { zIndex: 1, left: 0, top: 0, width: 100, height: 100 },
      };
      comp.vs.vsObjects = [obj];

      mocks.dispatchCommand("RenameVSObjectCommand", {
         oldName: "OldChart",
         newName: "NewChart",
      });

      expect((uiContext as any).objectRenamed).toHaveBeenCalledWith("OldChart");
   });
});

// ---------------------------------------------------------------------------
// Group 11: processChangeCurrentLayoutCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processChangeCurrentLayoutCommand", () => {

   it("should clear vs.currentLayout when command.layout is null", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      (comp.vs as any).currentLayout = { name: "Layout1" } as any;

      mocks.dispatchCommand("ChangeCurrentLayoutCommand", { layout: null });

      expect(comp.vs.currentLayout).toBeNull();
   });

   it("should set vs.currentLayout to a new VSLayoutModel when command.layout is non-null", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.currentLayout = null;

      mocks.dispatchCommand("ChangeCurrentLayoutCommand", {
         layout: { name: "MyLayout", objects: [], focusedObjects: [], printLayout: false },
      });

      expect(comp.vs.currentLayout).not.toBeNull();
      expect(comp.vs.currentLayout).toBeInstanceOf(VSLayoutModel);
      expect(comp.vs.currentLayout.name).toBe("MyLayout");
   });

   it("should emit onSheetChange after layout change", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const changeSpy = vi.fn();
      comp.onSheetChange.subscribe(changeSpy);

      mocks.dispatchCommand("ChangeCurrentLayoutCommand", { layout: null });

      expect(changeSpy).toHaveBeenCalledWith(comp.vs);
   });
});

// ---------------------------------------------------------------------------
// Group 12: processSetGrayedOutFieldsCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processSetGrayedOutFieldsCommand", () => {

   it("should emit onGrayedOutFields with fields from command", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const emitSpy = vi.fn();
      comp.onGrayedOutFields.subscribe(emitSpy);
      const fields = [{ name: "col1" }, { name: "col2" }] as any[];

      mocks.dispatchCommand("SetGrayedOutFieldsCommand", { fields });

      expect(emitSpy).toHaveBeenCalledWith(fields);
   });
});

// ---------------------------------------------------------------------------
// Group 13: processUpdateLayoutUndoStateCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — processUpdateLayoutUndoStateCommand", () => {

   it("should update vs.layoutPoint and emit onSheetChange when vs.currentLayout is set", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.currentLayout = { name: "L1", focusedObjects: [] } as any;
      const changeSpy = vi.fn();
      comp.onSheetChange.subscribe(changeSpy);

      comp.processUpdateLayoutUndoStateCommand({ layoutPoint: 3, layoutPoints: 5 } as any);

      expect(comp.vs.layoutPoint).toBe(3);
      expect(changeSpy).toHaveBeenCalledWith(comp.vs);
   });

   it("should NOT emit onSheetChange when vs.currentLayout is null", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.currentLayout = null;
      const changeSpy = vi.fn();
      comp.onSheetChange.subscribe(changeSpy);

      comp.processUpdateLayoutUndoStateCommand({ layoutPoint: 3, layoutPoints: 5 } as any);

      expect(changeSpy).not.toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 14: onKeydown [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — onKeydown", () => {

   it("Ctrl+A should set vs.currentFocusedAssemblies to all vsObjects when no modal/layout", async () => {
      const { comp } = await renderComponent();
      const obj1: any = { absoluteName: "Chart1", objectType: "VSChart" };
      const obj2: any = { absoluteName: "Table1", objectType: "VSTable" };
      comp.vs.vsObjects = [obj1, obj2];
      comp.vs.currentLayout = null;

      const event = {
         keyCode: 65,
         ctrlKey: true,
         metaKey: false,
         target: document.body,
         preventDefault: vi.fn(),
         stopPropagation: vi.fn(),
      } as any;
      comp.onKeydown(event);

      expect(comp.vs.currentFocusedAssemblies).toHaveLength(2);
   });

   it("Esc should clear focused assemblies", async () => {
      const { comp } = await renderComponent();
      const obj1: any = { absoluteName: "Chart1" };
      comp.vs.currentFocusedAssemblies = [obj1];
      comp.vs.currentLayout = null;

      const event = {
         keyCode: 27,
         ctrlKey: false,
         metaKey: false,
         target: document.body,
         preventDefault: vi.fn(),
         stopPropagation: vi.fn(),
      } as any;
      comp.onKeydown(event);

      expect(comp.vs.currentFocusedAssemblies).toHaveLength(0);
   });
});

// ---------------------------------------------------------------------------
// Group 15: zoom [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — zoom", () => {

   it("zoom(false) should increment vs.scale by 0.2", async () => {
      const { comp } = await renderComponent();
      comp.vs.scale = 1.0;

      comp.zoom(false);

      expect(Number(comp.vs.scale.toFixed(2))).toBe(1.2);
   });

   it("zoom(true) should decrement vs.scale by 0.2", async () => {
      const { comp } = await renderComponent();
      comp.vs.scale = 1.0;

      comp.zoom(true);

      expect(Number(comp.vs.scale.toFixed(2))).toBe(0.8);
   });

   it("zoom(false) should do nothing when already at max (2.0)", async () => {
      const { comp } = await renderComponent();
      comp.vs.scale = 2.0;

      comp.zoom(false);

      expect(Number(comp.vs.scale.toFixed(2))).toBe(2.0);
   });

   it("zoom(true) should do nothing when already at min (0.2)", async () => {
      const { comp } = await renderComponent();
      comp.vs.scale = 0.2;

      comp.zoom(true);

      expect(Number(comp.vs.scale.toFixed(2))).toBe(0.2);
   });

   // 🔁 Regression-sensitive (Bug #10350): context menu must expose Zoom In/Out and
   //    wire them to the same scale adjustment as zoom().
   it("should expose Zoom In/Out menu actions that adjust vs.scale", async () => {
      const { comp } = await renderComponent();
      comp.vs.scale = 1.2;

      expect(TestUtils.toString(comp.menuActions[1].actions[1].label())).toBe("Zoom In");
      expect(TestUtils.toString(comp.menuActions[1].actions[2].label())).toBe("Zoom Out");

      comp.menuActions[1].actions[1].action(null);
      expect(comp.vs.scale).toBe(1.4);
   });
});

// ---------------------------------------------------------------------------
// Group 16: isInZone [Risk 2]
// ---------------------------------------------------------------------------

describe("VSPane — isInZone", () => {

   it("should return false for ClearLoadingCommand", async () => {
      const { comp } = await renderComponent();
      expect((comp as any).isInZone("ClearLoadingCommand")).toBe(false);
   });

   it("should return false for ShowLoadingMaskCommand", async () => {
      const { comp } = await renderComponent();
      expect((comp as any).isInZone("ShowLoadingMaskCommand")).toBe(false);
   });

   it("should return true for any other command type", async () => {
      const { comp } = await renderComponent();
      expect((comp as any).isInZone("SetViewsheetInfoCommand")).toBe(true);
      expect((comp as any).isInZone("SaveSheetCommand")).toBe(true);
      expect((comp as any).isInZone("AddVSObjectCommand")).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 17: getAssemblyName [Risk 1]
// ---------------------------------------------------------------------------

describe("VSPane — getAssemblyName", () => {

   // getAssemblyName()=null is the contract for "global command processor";
   // changing this would break STOMP routing (handleGlobal=true depends on null return).
   it("should return null", async () => {
      const { comp } = await renderComponent();
      expect(comp.getAssemblyName()).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 18: layoutToolbarVisible [Risk 1]
// ---------------------------------------------------------------------------

describe("VSPane — layoutToolbarVisible", () => {

   it("should return true when vs.layouts.length > 1", async () => {
      const { comp } = await renderComponent();
      comp.vs.layouts = ["Master", "Mobile"];

      expect(comp.layoutToolbarVisible).toBe(true);
   });

   it("should return false when vs.layouts.length <= 1", async () => {
      const { comp } = await renderComponent();
      comp.vs.layouts = ["Master"];

      expect(comp.layoutToolbarVisible).toBe(false);
   });

   it("should return false when vs.layouts is empty", async () => {
      const { comp } = await renderComponent();
      comp.vs.layouts = [];

      expect(comp.layoutToolbarVisible).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 19: trackByFn [Risk 1]
// ---------------------------------------------------------------------------

describe("VSPane — trackByFn", () => {

   it("should return object.absoluteName", async () => {
      const { comp } = await renderComponent();
      const obj: any = { absoluteName: "Chart1" };

      expect(comp.trackByFn(0, obj)).toBe("Chart1");
   });
});

// ---------------------------------------------------------------------------
// Group 20: layoutName [Risk 1]
// ---------------------------------------------------------------------------

describe("VSPane — layoutName", () => {

   it("should return currentLayout.name when currentLayout is set", async () => {
      const { comp } = await renderComponent();
      comp.vs.currentLayout = { name: "Mobile", focusedObjects: [] } as any;

      expect(comp.layoutName).toBe("Mobile");
   });

   it("should return _#(js:Master) when currentLayout is null", async () => {
      const { comp } = await renderComponent();
      comp.vs.currentLayout = null;

      expect(comp.layoutName).toBe("_#(js:Master)");
   });
});

// ---------------------------------------------------------------------------
// Group 21: isFilterInMaxModeView [Risk 1]
// ---------------------------------------------------------------------------

describe("VSPane — isFilterInMaxModeView", () => {

   it("should return true when maxModeAssembly is set and vsObject.adhocFilter=true", async () => {
      const { comp } = await renderComponent();
      (comp as any).maxModeAssembly = "Chart1";
      const obj: any = { absoluteName: "Filter1", adhocFilter: true };

      expect(comp.isFilterInMaxModeView(obj)).toBe(true);
   });

   it("should return false when maxModeAssembly is not set", async () => {
      const { comp } = await renderComponent();
      (comp as any).maxModeAssembly = null;
      const obj: any = { absoluteName: "Filter1", adhocFilter: true };

      expect(comp.isFilterInMaxModeView(obj)).toBe(false);
   });

   it("should return false when vsObject.adhocFilter is false", async () => {
      const { comp } = await renderComponent();
      (comp as any).maxModeAssembly = "Chart1";
      const obj: any = { absoluteName: "Filter1", adhocFilter: false };

      expect(comp.isFilterInMaxModeView(obj)).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 22: drop [Risk 3]
// ---------------------------------------------------------------------------

describe("VSPane — drop", () => {
   // 🔁 Regression-sensitive (Bug #16088): dropping the same viewsheet into itself must
   //    show an error dialog and must NOT call addNewObject.
   it("should not add a new object when dropping the same viewsheet", async () => {
      const { comp, mocks } = await renderComponent();
      const vs = comp.vs;
      vs.id = "MockID01";
      vs.vsObjects = [];
      const clientRect = { left: 0, top: 0 };
      (comp as any).element = {
         nativeElement: { getBoundingClientRect: () => clientRect },
      };
      (comp as any).vsPane = {
         nativeElement: { scrollLeft: 0, scrollTop: 0 },
      };

      const event = {
         preventDefault: vi.fn(),
         pageX: 20,
         pageY: 20,
         dataTransfer: {
            getData: vi.fn(() => JSON.stringify({
               dragName: "viewsheet",
               viewsheet: [{ identifier: "MockID01" }],
            })),
         },
      } as any;

      const showMessageDialog = vi.spyOn(ComponentTool, "showMessageDialog")
         .mockImplementation(() => Promise.resolve("ok"));

      comp.drop(event);

      expect(mocks.composerObjectService.addNewObject).not.toHaveBeenCalled();
      expect(showMessageDialog).toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 23: snap grid follows the dashboard background
// ---------------------------------------------------------------------------

// The string the pane built before the dot colour was a parameter, for a 20px grid.
const LIGHT_GRID_20 = "url" + "(data:image/svg+xml;charset=UTF-8,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%20width%3D%22"
   + 20 + "%22%20height%3D%22" + 20 + "%22%3E%3Ccircle%20cx%3D%220.5%22%20cy%3D%220.5%22%20r%3D%220.5%22%20stroke-width%3D%220%22%20fill%3D%22%23999%22%2F%3E%3C%2Fsvg%3E)";

// Wraps getComputedStyle call-through. The two grid tokens read as #999 / #FFFFFF4D inside
// a .vs-pane (or "" when the page is themed); each read is counted per token name.
function stubGridTokens(themed = false) {
   const orig = window.getComputedStyle.bind(window);
   const reads: {[name: string]: number} = {
      "--inet-composer-snap-grid-light": 0,
      "--inet-composer-snap-grid-dark": 0,
   };
   const values: {[name: string]: string} = {
      "--inet-composer-snap-grid-light": "#999",
      "--inet-composer-snap-grid-dark": "#FFFFFF4D",
   };

   vi.spyOn(window, "getComputedStyle").mockImplementation((el: Element, pseudo?: string) => {
      const real = orig(el, pseudo);
      const inPane = el instanceof Element && !!el.closest(".vs-pane");

      return new Proxy(real, {
         get(target, prop) {
            if(prop === "getPropertyValue") {
               return (name: string) => {
                  if(name in reads) {
                     reads[name]++;
                     return inPane && !themed ? values[name] : "";
                  }

                  return target.getPropertyValue(name);
               };
            }

            const value = Reflect.get(target, prop);
            return typeof value === "function" ? value.bind(target) : value;
         },
      });
   });

   return reads;
}

function setBackground(mocks: any, viewsheetBackground: string) {
   mocks.dispatchCommand("SetViewsheetInfoCommand", {
      assemblyInfo: { name: "VS" },
      layouts: [],
      baseEntry: null,
      info: { viewsheetBackground, statusText: null, snapGrid: 20,
              templateWidth: 0, templateHeight: 0, templateEnabled: false, metadata: false,
              messageLevels: null },
      linkUri: null,
      hasScript: false,
      hideNotifications: false,
      annotation: false,
      annotated: false,
      formTable: false,
   });
}

describe("VSPane — snap grid colour", () => {
   it("snapGridFollowsTheBackgroundOnTheSamePass", async () => {
      const mocks = makeMocks();
      const { comp, fixture } = await renderComponent(mocks);
      stubGridTokens();
      comp.snapToGrid = true;
      const pane = () => fixture.nativeElement.querySelector("#vsPane") as HTMLElement;

      setBackground(mocks, "#1C1B1F");
      fixture.detectChanges();
      expect(pane().classList.contains("composer-surface--dark")).toBe(true);
      expect(comp.getSnapGridStyle()["background-image"]).toContain("%23FFFFFF4D");

      setBackground(mocks, "#F8F7F4");
      fixture.detectChanges();
      expect(pane().classList.contains("composer-surface--dark")).toBe(false);
      const light = comp.getSnapGridStyle()["background-image"];
      expect(light).toContain("%23999");
      expect(light).toBe(LIGHT_GRID_20);
   });

   it("gridTokensReadOnce", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      const reads = stubGridTokens();
      comp.snapToGrid = true;

      setBackground(mocks, "#1C1B1F");
      for(let i = 0; i < 5; i++) {
         comp.getSnapGridStyle();
      }
      setBackground(mocks, "#F8F7F4");
      comp.getSnapGridStyle();

      expect(reads["--inet-composer-snap-grid-light"]).toBe(1);
      expect(reads["--inet-composer-snap-grid-dark"]).toBe(1);
   });

   it("gridFallsBackOnAThemedPage", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      stubGridTokens(true);
      comp.snapToGrid = true;

      setBackground(mocks, "#1C1B1F");
      expect(comp.getSnapGridStyle()["background-image"]).toContain("%23999");
   });
});
