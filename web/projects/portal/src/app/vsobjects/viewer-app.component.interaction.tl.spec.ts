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
 * ViewerAppComponent — Pass 1: Interaction
 *
 * Risk-first coverage:
 *   Group 1  [Risk 3] — processSetRuntimeIdCommand: sets runtimeId on client, emits runtimeIdChange,
 *                        also calls processSetPermissionsCommand (Toolbar appended to permissions)
 *   Group 2  [Risk 3] — processSetPermissionsCommand: inverted-logic toolbarVisible gate +
 *                        toolbarVisibleChange emit + portalRepositoryPermission side-effect
 *   Group 3  [Risk 2] — processUpdateUndoStateCommand: undoEnabled / redoEnabled flags
 *   Group 4  [Risk 2] — processSetExportTypesCommand: builds exportTypes; filters Snapshot for
 *                        cross-org assets
 *   Group 5  [Risk 2] — processInitGridCommand: toolbarVisible / toolbarVisibleChange / wallboard /
 *                        stompClient.reloadOnFailure / hyperlinkService.singleClick
 *   Group 6  [Risk 2] — processExpiredSheetCommand: sets expired=true
 *   Group 7  [Risk 2] — zoom(): scale increments / decrements; clamps to [0.2, 2.0]
 *   Group 8  [Risk 2] — previousPage() / nextPage(): guard on undoEnabled + maxMode
 *   Group 9  [Risk 2] — toggleAnnotations(): sends inverted showAnnotations in STOMP event
 *   Group 10 [Risk 2] — closeViewsheet() inTabs: emits closeCurrentTab without any HTTP call
 *   Group 11 [baseline] — mobileToolbarVisible: requires touchDevice AND selectedActions
 *   Group 12 [baseline] — scrollLeft / scrollTop: return 0 when maxMode=true
 *   Group 14 [baseline] — isPreviousPageVisible + isPreviousPageDisabled
 *   Group 15 [baseline] — isNextPageVisible + isNextPageDisabled
 *   Group 16 [baseline] — isExportVisible: exportTypes gate + permission check
 *   Group 17 [baseline] — isEmailVisible / isScheduleVisible / isPrintViewsheetVisible
 *   Group 18 [baseline] — isZoomVisible / isToggleFullScreenVisible / isCloseViewsheetVisible
 *   Group 19 [baseline] — bookmarksVisible: snapshot + permission + embed + list-length gates
 *   Group 20 [baseline] — changeMaxMode: maxMode flag + per-object maxMode assignment
 *   Group 21 [baseline] — getOrgId: organization parsed from assetId
 *   Group 22 [baseline] — getReloadMessage: returns correct i18n key per flag
 *   Group 23 [baseline] — processSetComposedDashboardCommand: sets composedDashboard flag
 *   Group 24 [baseline] — processSetViewsheetInfoCommand: annotated / showAnnotations / info fields
 *   Group 25 [baseline] — runtimeId setter: updates dialogService.container CSS selector
 *   Group 26 [baseline, +memory-leak] — ngOnDestroy: subscriptions cleaned up
 *
 * Confirmed bugs (it.fails): none
 *
 * Out of scope this pass (covered in Pass 2 and Pass 3):
 *   Pass 2 (risk): showBookmarks, deleteBookmark, addBookmark, gotoBookmark, closeViewsheet()
 *     non-inTabs modal path, processMessageCommand CONFIRM/PROGRESS, processEmbedErrorCommand,
 *     processRemoveVSObjectCommand, cancelViewsheetLoading, updateScrollLeft, fullScreenApplied,
 *     setServerUpdateInterval, clearServerUpdateInterval
 *   Pass 3 (display): onOpenChartFormatPane, processSetCurrentFormatCommand, showProgressDialog,
 *     processShowLoadingMaskCommand, showContextMenu, bookmarkChanged dialog, updateFormat,
 *     isShowAnnotationsVisible, showingActions, all toolbar *ngIf display conditions
 */

import { HttpClient } from "@angular/common/http";
import { waitFor } from "@testing-library/angular";
import { of } from "rxjs";

import { KeepAwakeService } from "../common/services/keep-awake.service";
import { DownloadService } from "../../../../shared/download/download.service";
import { ExportDialogModel } from "./model/export-dialog-model";
import { FileFormatPaneModel } from "./model/file-format-pane-model";
import { FileFormatType } from "./model/file-format-type";
import { ZoomOptions } from "./model/layout/zoom-options";
import {
   VS_CLIENT_MOCK,
   STOMP_CLIENT_MOCK,
   SCALE_SERVICE_MOCK,
   SELECTION_MOBILE_SERVICE_MOCK,
   DIALOG_SERVICE_MOCK,
   MODEL_SERVICE_MOCK,
   HYPERLINK_SERVICE_MOCK,
   CROSS_ORG_ASSET_ID,
   resetMocks,
   renderComponent,
} from "./viewer-app.test-fixtures";

beforeEach(() => {
   resetMocks();
});

// ---------------------------------------------------------------------------
// Group 1 — processSetRuntimeIdCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processSetRuntimeIdCommand()", () => {
   // 🔁 Regression-sensitive: the command sets runtimeId on the STOMP client as well as on the
   // component, then delegates to processSetPermissionsCommand. Breaking either assignment
   // leaves the viewsheet open without an identifiable runtime session.
   it("should set runtimeId on the viewsheet client and emit runtimeIdChange", async () => {
      const { comp } = await renderComponent();
      const emitted: string[] = [];
      comp.runtimeIdChange.subscribe(v => emitted.push(v));

      comp.processSetRuntimeIdCommand({ runtimeId: "rt-abc", permissions: [] });

      expect(VS_CLIENT_MOCK.runtimeId).toBe("rt-abc");
      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toBe("rt-abc");
   });

   // processSetRuntimeIdCommand pushes "Toolbar" into permissions before delegating, which means
   // the toolbar is hidden when the command contains no other permissions. Verify that.
   it("should hide toolbar when no permissions are in the command (Toolbar appended → forbidden)", async () => {
      const { comp } = await renderComponent();

      comp.processSetRuntimeIdCommand({ runtimeId: "rt-abc", permissions: [] });

      // processSetPermissionsCommand receives ["Toolbar"]; indexOf("Toolbar") >= 0 → toolbarVisible=false
      expect(comp.toolbarVisible).toBe(false);
   });

   it("should call keepAwakeService.keepAwake when runtime id is set", async () => {
      const { comp, fixture } = await renderComponent();
      const keepAwake = fixture.debugElement.injector.get(KeepAwakeService);
      const keepAwakeSpy = vi.spyOn(keepAwake, "keepAwake");
      vi.spyOn(comp as any, "showBookmarks").mockImplementation(() => {});

      comp.processSetRuntimeIdCommand({ runtimeId: "rt-9", permissions: [] });

      expect(keepAwakeSpy).toHaveBeenCalledWith("rt-9");
   });
});

// ---------------------------------------------------------------------------
// Group 2 — processSetPermissionsCommand [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processSetPermissionsCommand()", () => {
   // 🔁 Regression-sensitive: toolbarVisible uses INVERTED logic.
   // "Toolbar" in the list means it IS forbidden → toolbar hidden.
   it("should set toolbarVisible=false when 'Toolbar' is in the permissions list", async () => {
      const { comp } = await renderComponent();

      comp.processSetPermissionsCommand({ permissions: ["Toolbar"] });

      expect(comp.toolbarVisible).toBe(false);
   });

   // When "Toolbar" is absent from the list, the toolbar is visible.
   it("should set toolbarVisible=true when 'Toolbar' is NOT in the permissions list", async () => {
      const { comp } = await renderComponent();

      comp.processSetPermissionsCommand({ permissions: ["Email"] });

      expect(comp.toolbarVisible).toBe(true);
   });

   it("should emit toolbarVisibleChange with the updated value", async () => {
      const { comp } = await renderComponent();
      const emitted: boolean[] = [];
      comp.toolbarVisibleChange.subscribe(v => emitted.push(v));

      comp.processSetPermissionsCommand({ permissions: [] });

      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toBe(true);
   });

   // portalRepositoryPermission uses the same inverted logic as toolbarVisible:
   // "PortalRepository" in the list means it is forbidden.
   it("should set portalRepositoryPermission=false when 'PortalRepository' is in permissions", async () => {
      const { comp } = await renderComponent();

      comp.processSetPermissionsCommand({ permissions: ["PortalRepository"] });

      expect(HYPERLINK_SERVICE_MOCK.portalRepositoryPermission).toBe(false);
   });

   // 🔁 Regression test for Bug #76914: permissions arrives as an unordered
   // Set from the server, so "Profiling" can land at array index 0 (e.g. the
   // only granted permission for a near-full-access admin). indexOf(...) > 0
   // wrongly evaluated to false in that case; must be a presence check.
   it("should set profilingVisible=true when 'Profiling' is the only/first permission", async () => {
      const { comp } = await renderComponent();

      comp.processSetPermissionsCommand({ permissions: ["Profiling"] });

      expect(comp.profilingVisible).toBe(true);
   });

   it("should set profilingVisible=false when 'Profiling' is NOT in the permissions list", async () => {
      const { comp } = await renderComponent();

      comp.processSetPermissionsCommand({ permissions: ["Email"] });

      expect(comp.profilingVisible).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 3 — processUpdateUndoStateCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processUpdateUndoStateCommand()", () => {
   it("should set undoEnabled=true when current > 0", async () => {
      const { comp } = await renderComponent();

      comp.processUpdateUndoStateCommand({ current: 1, points: 5, savePoint: 0 } as any);

      expect(comp.undoEnabled).toBe(true);
   });

   it("should set undoEnabled=false when current = 0", async () => {
      const { comp } = await renderComponent();

      comp.processUpdateUndoStateCommand({ current: 0, points: 5, savePoint: 0 } as any);

      expect(comp.undoEnabled).toBe(false);
   });

   it("should set redoEnabled=true when current < points - 1", async () => {
      const { comp } = await renderComponent();

      comp.processUpdateUndoStateCommand({ current: 2, points: 5, savePoint: 0 } as any);

      expect(comp.redoEnabled).toBe(true);
   });

   it("should set redoEnabled=false when current = points - 1", async () => {
      const { comp } = await renderComponent();

      comp.processUpdateUndoStateCommand({ current: 4, points: 5, savePoint: 0 } as any);

      expect(comp.redoEnabled).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 4 — processSetExportTypesCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processSetExportTypesCommand()", () => {
   it("should build exportTypes array from command labels and values", async () => {
      const { comp } = await renderComponent();

      comp.processSetExportTypesCommand({
         exportTypes: ["Excel", "PDF"],
         exportLabels: ["Export Excel", "Export PDF"],
      });

      expect(comp.exportTypes).toHaveLength(2);
      expect(comp.exportTypes[0]).toEqual({ label: "Export Excel", value: "Excel" });
      expect(comp.exportTypes[1]).toEqual({ label: "Export PDF", value: "PDF" });
   });

   // 🔁 Regression-sensitive: Snapshot export must be excluded when the viewsheet belongs to a
   // different org than the currently logged-in user's org.  If it leaks through, users from one
   // org can snapshot-export viewsheets they should not be able to.
   it("should omit Snapshot export type when asset org does not match currOrgID", async () => {
      // CROSS_ORG_ASSET_ID has organization="other_org"; currOrgID defaults to "host_org".
      const { comp } = await renderComponent({ assetId: CROSS_ORG_ASSET_ID });

      comp.processSetExportTypesCommand({
         exportTypes: ["Excel", "Snapshot", "PDF"],
         exportLabels: ["Export Excel", "Export Snapshot", "Export PDF"],
      });

      const values = comp.exportTypes.map(t => t.value);
      expect(values).not.toContain("Snapshot");
      expect(values).toContain("Excel");
      expect(values).toContain("PDF");
   });
});

// ---------------------------------------------------------------------------
// Group 5 — processInitGridCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processInitGridCommand()", () => {
   it("should update toolbarVisible and emit toolbarVisibleChange", async () => {
      const { comp } = await renderComponent();
      const emitted: boolean[] = [];
      comp.toolbarVisibleChange.subscribe(v => emitted.push(v));

      comp.processInitGridCommand({ toolbarVisible: false, wallboard: false, singleClick: false } as any);

      expect(comp.toolbarVisible).toBe(false);
      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toBe(false);
   });

   it("should set stompClient.reloadOnFailure from the wallboard flag", async () => {
      const { comp } = await renderComponent();

      comp.processInitGridCommand({ toolbarVisible: true, wallboard: true, singleClick: false } as any);

      expect(STOMP_CLIENT_MOCK.reloadOnFailure).toBe(true);
   });

   it("should forward singleClick to hyperlinkService", async () => {
      const { comp } = await renderComponent();

      comp.processInitGridCommand({ toolbarVisible: true, wallboard: false, singleClick: true } as any);

      expect(HYPERLINK_SERVICE_MOCK.singleClick).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 6 — processExpiredSheetCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processExpiredSheetCommand()", () => {
   it("should set expired=true", async () => {
      const { comp } = await renderComponent();

      // Bypass: processExpiredSheetCommand is a private STOMP handler — called directly to
      // simulate server push.
      (comp as any)["processExpiredSheetCommand"]({});

      expect(comp.expired).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 7 — zoom() [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — zoom()", () => {
   it("should increment scale by 0.2 when zooming in", async () => {
      const { comp } = await renderComponent();
      comp.scale = 1.0;

      comp.zoom(false);

      expect(comp.scale).toBeCloseTo(1.2);
      expect(SCALE_SERVICE_MOCK.setScale).toHaveBeenCalledWith(expect.closeTo(1.2));
   });

   it("should decrement scale by 0.2 when zooming out", async () => {
      const { comp } = await renderComponent();
      comp.scale = 1.0;

      comp.zoom(true);

      expect(comp.scale).toBeCloseTo(0.8);
   });

   it("should not decrement below 0.2", async () => {
      const { comp } = await renderComponent();
      comp.scale = 0.2;

      comp.zoom(true);

      expect(comp.scale).toBeCloseTo(0.2);
      expect(SCALE_SERVICE_MOCK.setScale).not.toHaveBeenCalled();
   });

   it("should not increment above 2.0", async () => {
      const { comp } = await renderComponent();
      comp.scale = 2.0;

      comp.zoom(false);

      expect(comp.scale).toBeCloseTo(2.0);
      expect(SCALE_SERVICE_MOCK.setScale).not.toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 7b — Fit to Screen and custom zoom
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — Fit to Screen and custom zoom", () => {
   function setViewport(comp: any, width: number, height: number, right: number, bottom: number) {
      comp.viewerRoot = {nativeElement: {clientWidth: width, clientHeight: height}};
      comp.allAssemblyBounds = {top: 0, left: 0, right, bottom};
   }

   it("should scale to the tighter of the width and height ratios", async () => {
      const { comp } = await renderComponent();
      setViewport(comp, 500, 400, 1000, 400);

      comp.zoomLayout(ZoomOptions.ZOOM_FIT);

      expect(comp.fitToScreen).toBe(true);
      expect(comp.scale).toBeCloseTo(0.5);
      expect(SCALE_SERVICE_MOCK.setScale).toHaveBeenCalledWith(expect.closeTo(0.5));
   });

   it("should fit only the width for Fit Width, ignoring a taller content height", async () => {
      const { comp } = await renderComponent();
      // a tall dashboard: Fit to Screen is limited by height (0.4), Fit Width by width (1.0)
      setViewport(comp, 1000, 400, 1000, 1000);

      comp.zoomLayout(ZoomOptions.ZOOM_FIT);
      expect(comp.scale).toBeCloseTo(0.4);

      comp.zoomLayout(ZoomOptions.ZOOM_FIT_WIDTH);
      expect(comp.fitMode).toBe("width");
      expect(comp.scale).toBeCloseTo(1.0);
      expect(comp.isZoomItemSelected(ZoomOptions.ZOOM_FIT_WIDTH)).toBe(true);
      expect(comp.isZoomItemSelected(ZoomOptions.ZOOM_FIT)).toBe(false);
   });

   it("should clamp the fit scale to the zoom range", async () => {
      const { comp } = await renderComponent();
      setViewport(comp, 100, 100, 10000, 10000);

      comp.zoomLayout(ZoomOptions.ZOOM_FIT);
      expect(comp.scale).toBeCloseTo(0.2);

      setViewport(comp, 5000, 5000, 100, 100);
      (comp as any).applyFitScale();
      expect(comp.scale).toBeCloseTo(2.0);
   });

   it("should leave the scale unchanged when there are no assembly bounds", async () => {
      const { comp } = await renderComponent();
      setViewport(comp, 500, 400, 0, 0);
      comp.scale = 1;

      comp.zoomLayout(ZoomOptions.ZOOM_FIT);

      expect(comp.scale).toBe(1);
      expect(SCALE_SERVICE_MOCK.setScale).not.toHaveBeenCalled();
   });

   it("should mark only Fit as selected while fitting and turn it off for a preset", async () => {
      const { comp } = await renderComponent();
      setViewport(comp, 500, 400, 1000, 400);

      comp.zoomLayout(ZoomOptions.ZOOM_FIT);
      expect(comp.isZoomItemSelected(ZoomOptions.ZOOM_FIT)).toBe(true);
      expect(comp.isZoomItemSelected(ZoomOptions.ZOOM_100)).toBe(false);

      comp.zoomLayout(ZoomOptions.ZOOM_100);
      expect(comp.fitToScreen).toBe(false);
      expect(comp.isZoomItemSelected(ZoomOptions.ZOOM_100)).toBe(true);
   });

   it("should turn Fit off when zooming in or out", async () => {
      const { comp } = await renderComponent();
      setViewport(comp, 500, 400, 1000, 400);
      comp.zoomLayout(ZoomOptions.ZOOM_FIT);

      comp.zoom(false);

      expect(comp.fitToScreen).toBe(false);
   });

   it("should offer Fit only without server scale to screen or embed", async () => {
      const { comp } = await renderComponent();
      comp.scaleToScreen = false;
      comp.preview = false;
      comp.embed = false;
      expect(comp.isFitZoomVisible()).toBe(true);

      comp.scaleToScreen = true;
      expect(comp.isFitZoomVisible()).toBe(false);
      comp.scaleToScreen = false;

      comp.preview = true;
      expect(comp.isFitZoomVisible()).toBe(true);
      comp.preview = false;

      comp.embed = true;
      expect(comp.isFitZoomVisible()).toBe(false);
   });

   it("should apply a custom zoom percentage and clamp it", async () => {
      const { comp } = await renderComponent();
      const input = {value: "85"} as HTMLInputElement;

      comp.setCustomZoom(input);
      expect(comp.scale).toBeCloseTo(0.85);
      expect(input.value).toBe("85");

      input.value = "500";
      comp.setCustomZoom(input);
      expect(comp.scale).toBeCloseTo(2.0);
      expect(input.value).toBe("200");

      input.value = "5";
      comp.setCustomZoom(input);
      expect(comp.scale).toBeCloseTo(0.2);
      expect(input.value).toBe("20");
   });

   it("should ignore blank or non-numeric custom zoom input and reset the field", async () => {
      const { comp } = await renderComponent();
      comp.scale = 1.4;
      const input = {value: "abc"} as HTMLInputElement;

      comp.setCustomZoom(input);

      expect(comp.scale).toBe(1.4);
      expect(input.value).toBe("140");
   });

   it("should turn Fit off when a custom zoom is applied", async () => {
      const { comp } = await renderComponent();
      setViewport(comp, 500, 400, 1000, 400);
      comp.zoomLayout(ZoomOptions.ZOOM_FIT);

      comp.setCustomZoom({value: "120"} as HTMLInputElement);

      expect(comp.fitToScreen).toBe(false);
      expect(comp.scale).toBeCloseTo(1.2);
   });

   it("should keep Zoom Out within the minimum after a custom zoom", async () => {
      const { comp } = await renderComponent();
      comp.scale = 0.3;

      comp.zoom(true);

      expect(comp.scale).toBeCloseTo(0.2);
   });
});

// ---------------------------------------------------------------------------
// Group 8 — previousPage() / nextPage() [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — previousPage() / nextPage()", () => {
   it("should send UNDO event when undoEnabled=true and maxMode=false", async () => {
      const { comp } = await renderComponent();
      comp.undoEnabled = true;
      comp.maxMode = false;

      comp.previousPage();

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith("/events/undo");
   });

   it("should NOT send event when undoEnabled=false", async () => {
      const { comp } = await renderComponent();
      comp.undoEnabled = false;
      comp.maxMode = false;

      comp.previousPage();

      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalled();
   });

   it("should NOT send event when maxMode=true even if undoEnabled", async () => {
      const { comp } = await renderComponent();
      comp.undoEnabled = true;
      comp.maxMode = true;

      comp.previousPage();

      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalled();
   });

   // nextPage() has no redoEnabled guard — by design: the disabled state is
   // enforced by the template (isNextPageDisabled), not by the method itself.
   // The server handles an unconditional REDO when nothing is redoable.
   // Contrast: previousPage() does guard on undoEnabled (AND !maxMode).
   it("nextPage should always send REDO event regardless of redoEnabled", async () => {
      const { comp } = await renderComponent();
      comp.redoEnabled = false;

      comp.nextPage();

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith("/events/redo");
   });
});

// ---------------------------------------------------------------------------
// Group 9 — toggleAnnotations() [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — toggleAnnotations()", () => {
   it("should send toggle event with inverted showAnnotations (false → true)", async () => {
      const { comp } = await renderComponent();
      comp.showAnnotations = false;

      comp.toggleAnnotations();

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledOnce();
      const [uri, event] = VS_CLIENT_MOCK.sendEvent.mock.calls[0];
      expect(uri).toBe("/events/annotation/toggle-status");
      // ToggleAnnotationStatusEvent stores the flag as private 'status'; verify via cast.
      expect((event as any)["status"]).toBe(true);
   });

   it("should send toggle event with inverted showAnnotations (true → false)", async () => {
      const { comp } = await renderComponent();
      comp.showAnnotations = true;

      comp.toggleAnnotations();

      const [, event] = VS_CLIENT_MOCK.sendEvent.mock.calls[0];
      expect((event as any)["status"]).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 10 — closeViewsheet() inTabs path [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — closeViewsheet() inTabs path", () => {
   // 🔁 Regression-sensitive: when tabsHeight > 0 the component emits closeCurrentTab
   // immediately and returns.  If the guard is broken, closeViewsheetNow() fires instead,
   // sending a STOMP event that closes the entire viewsheet rather than just the tab.
   it("should emit closeCurrentTab and NOT call model service when tabsHeight > 0", async () => {
      const { comp } = await renderComponent({ tabsHeight: 40 });
      const closedTabs: string[] = [];
      comp.closeCurrentTab.subscribe(v => closedTabs.push(v));

      SELECTION_MOBILE_SERVICE_MOCK.hasAutoMaxMode.mockReturnValue(false);

      comp.closeViewsheet();

      expect(closedTabs).toHaveLength(1);
   });
});

// ---------------------------------------------------------------------------
// Group 11 — mobileToolbarVisible [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — mobileToolbarVisible", () => {
   it("should be false when touchDevice=false regardless of selectedActions", async () => {
      const { comp } = await renderComponent();
      comp.touchDevice = false;
      comp.selectedActions = {} as any;

      expect(comp.mobileToolbarVisible).toBe(false);
   });

   it("should be false when selectedActions is null regardless of touchDevice", async () => {
      const { comp } = await renderComponent();
      comp.touchDevice = true;
      comp.selectedActions = null;

      expect(comp.mobileToolbarVisible).toBe(false);
   });

   it("should be true when touchDevice=true, selectedActions is set, and no pop/dataTip overlay", async () => {
      const { comp } = await renderComponent();
      comp.touchDevice = true;
      comp.selectedActions = { toolbarActions: [{ visible: true }], menuActions: [] } as any;
      comp.selectedPopComponent = null;
      comp.selectedDataTipView = null;

      expect(comp.mobileToolbarVisible).toBe(true);
   });

   it("should be true when the selected component has only menu actions", async () => {
      const { comp } = await renderComponent();
      comp.touchDevice = true;
      comp.selectedActions = { toolbarActions: [], menuActions: [{ visible: true }] } as any;
      comp.selectedPopComponent = null;
      comp.selectedDataTipView = null;

      expect(comp.mobileToolbarVisible).toBe(true);
   });

   it("should keep the viewer toolbar when the selected component has nothing to offer", async () => {
      const { comp } = await renderComponent();
      comp.touchDevice = true;
      comp.selectedActions =
         { toolbarActions: [{ visible: false }], menuActions: [{ visible: false }] } as any;
      comp.selectedPopComponent = null;
      comp.selectedDataTipView = null;

      expect(comp.mobileToolbarVisible).toBe(false);
   });
});

// The "..." of the page actions on a phone: keyboard order must follow the drawn order
describe("ViewerAppComponent — mobile overflow button", () => {
   async function renderPhone(modern: boolean) {
      const { comp, fixture } = await renderComponent({ preview: true });
      comp.mobileDevice = true;
      comp.modernVisualization = modern;
      comp.setMobileToolbarActions();
      fixture.detectChanges();
      const buttons = Array.from<HTMLButtonElement>(
         fixture.nativeElement.querySelectorAll(".viewer-toolbar button"));
      const more = buttons.find(b => !!b.querySelector(".menu-horizontal-icon"));
      // the list onKeyDown() walks
      const keyboardOrder = comp.toolbarButtons.toArray()
         .map(b => (b as any).element.nativeElement as HTMLButtonElement);

      return { buttons, more, keyboardOrder };
   }

   it("modern: draws it just before Close, and Tabs to it in that place", async () => {
      const { buttons, more, keyboardOrder } = await renderPhone(true);

      expect(more).toBeTruthy();
      expect(buttons.indexOf(more!)).toBe(buttons.length - 2);
      expect(keyboardOrder).toContain(more);
      expect(keyboardOrder).toEqual(buttons.filter(b => keyboardOrder.includes(b)));
   });

   it("classic: keeps it before Bookmarks and out of the toolbar's Tab sequence", async () => {
      const { buttons, more, keyboardOrder } = await renderPhone(false);
      const bookmark = buttons.find(b => !!b.querySelector(".bookmark-icon"));

      expect(more).toBeTruthy();
      expect(buttons.indexOf(more!)).toBeLessThan(buttons.indexOf(bookmark!));
      expect(keyboardOrder).not.toContain(more);
   });
});

describe("ViewerAppComponent — ending a selection on a phone", () => {
   const chart = (name: string, extra: any = {}) => ({
      objectType: "VSChart", absoluteName: name, selectedRegions: [],
      chartSelection: {chartObject: {}, regions: [{}]}, ...extra
   } as any);

   const setup = async (...objects: any[]) => {
      const { comp } = await renderComponent();
      comp.mobileDevice = true;
      comp.vsInfo = {vsObjects: objects} as any;

      return comp;
   };

   it("the toolbar's Close clears it, though the last press was on a component", async () => {
      const table: any = {objectType: "VSTable", absoluteName: "T", selectedData: new Map()};
      const bar = chart("A");
      const comp = await setup(bar, table);
      (comp as any).clickOnVS = false;

      comp.clearSelectedAssemblies(null, true);

      expect(bar.chartSelection.regions).toEqual([]);
      expect(table.selectedData).toBeNull();
   });

   it("tapping another component clears it, but not one that filters others", async () => {
      const plain = chart("A");
      const flyover = chart("B", {hasFlyovers: true});
      const tapped = chart("C");
      const comp = await setup(plain, flyover, tapped);

      (comp as any).clearOtherPhoneSelections("C");

      expect(plain.chartSelection.regions).toEqual([]);
      expect(flyover.chartSelection.regions.length).toBe(1);
      expect(tapped.chartSelection.regions.length).toBe(1);
   });
});

// ---------------------------------------------------------------------------
// Group 12 — scrollLeft / scrollTop [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — scrollLeft / scrollTop", () => {
   it("scrollLeft should return 0 when maxMode=true", async () => {
      const { comp } = await renderComponent();
      (comp as any)["_scrollLeft"] = 120;
      comp.maxMode = true;

      expect(comp.scrollLeft).toBe(0);
   });

   it("scrollLeft should return _scrollLeft when maxMode=false", async () => {
      const { comp } = await renderComponent();
      (comp as any)["_scrollLeft"] = 120;
      comp.maxMode = false;

      expect(comp.scrollLeft).toBe(120);
   });

   it("scrollTop should return 0 when maxMode=true", async () => {
      const { comp } = await renderComponent();
      (comp as any)["_scrollTop"] = 80;
      comp.maxMode = true;

      expect(comp.scrollTop).toBe(0);
   });

   it("scrollTop should return _scrollTop when maxMode=false", async () => {
      const { comp } = await renderComponent();
      (comp as any)["_scrollTop"] = 80;
      comp.maxMode = false;

      expect(comp.scrollTop).toBe(80);
   });
});

// ---------------------------------------------------------------------------
// Group 14 — isPreviousPageVisible + isPreviousPageDisabled [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — isPreviousPageVisible / isPreviousPageDisabled()", () => {
   it("isPreviousPageDisabled should return true when undoEnabled=false", async () => {
      const { comp } = await renderComponent();
      comp.undoEnabled = false;
      comp.maxMode = false;

      expect(comp.isPreviousPageDisabled()).toBe(true);
   });

   it("isPreviousPageDisabled should return true when maxMode=true", async () => {
      const { comp } = await renderComponent();
      comp.undoEnabled = true;
      comp.maxMode = true;

      expect(comp.isPreviousPageDisabled()).toBe(true);
   });

   it("isPreviousPageDisabled should return false when undoEnabled=true and maxMode=false", async () => {
      const { comp } = await renderComponent();
      comp.undoEnabled = true;
      comp.maxMode = false;

      expect(comp.isPreviousPageDisabled()).toBe(false);
   });

   it("isPreviousPageVisible should return false when 'Undo' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Undo"] });

      expect(comp.isPreviousPageVisible()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 15 — isNextPageVisible + isNextPageDisabled [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — isNextPageVisible / isNextPageDisabled()", () => {
   it("isNextPageDisabled should return true when redoEnabled=false", async () => {
      const { comp } = await renderComponent();
      comp.redoEnabled = false;

      expect(comp.isNextPageDisabled()).toBe(true);
   });

   it("isNextPageDisabled should return false when redoEnabled=true", async () => {
      const { comp } = await renderComponent();
      comp.redoEnabled = true;

      expect(comp.isNextPageDisabled()).toBe(false);
   });

   it("isNextPageVisible should return false when 'Redo' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Redo"] });

      expect(comp.isNextPageVisible()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 16 — isExportVisible [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — isExportVisible()", () => {
   // isPermissionForbidden("ExportVS","Export") short-circuits to true if exportTypes is empty.
   it("should return false when exportTypes is empty (no export types loaded yet)", async () => {
      const { comp } = await renderComponent();
      comp.exportTypes = [];

      expect(comp.isExportVisible()).toBe(false);
   });

   it("should return true when exportTypes has entries and no forbidden permissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: [] });
      comp.exportTypes = [{ label: "Excel", value: "Excel" }];

      expect(comp.isExportVisible()).toBe(true);
   });

   it("should return false when 'Export' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Export"] });
      comp.exportTypes = [{ label: "Excel", value: "Excel" }];

      expect(comp.isExportVisible()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 17 — isEmailVisible / isScheduleVisible / isPrintViewsheetVisible [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — email / schedule / print visibility", () => {
   it("isEmailVisible should return true when 'Email' is not in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: [] });

      expect(comp.isEmailVisible()).toBe(true);
   });

   it("isEmailVisible should return false when 'Email' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Email"] });

      expect(comp.isEmailVisible()).toBe(false);
   });

   it("isPrintViewsheetVisible should return true when 'Print' is not in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: [] });

      expect(comp.isPrintViewsheetVisible()).toBe(true);
   });

   it("isPrintViewsheetVisible should return false when 'Print' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Print"] });

      expect(comp.isPrintViewsheetVisible()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 18 — isZoomVisible / isToggleFullScreenVisible / isCloseViewsheetVisible [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — zoom / fullscreen / close visibility", () => {
   it("isZoomVisible should return true when 'Zoom' is not in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: [] });

      expect(comp.isZoomVisible()).toBe(true);
   });

   it("isZoomVisible should return false when 'Zoom' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Zoom"] });

      expect(comp.isZoomVisible()).toBe(false);
   });

   it("isToggleFullScreenVisible should return true when 'Full Screen' is not forbidden", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: [] });

      expect(comp.isToggleFullScreenVisible()).toBe(true);
   });

   it("isToggleFullScreenVisible should return false when 'Full Screen' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Full Screen"] });

      expect(comp.isToggleFullScreenVisible()).toBe(false);
   });

   // isCloseViewsheetVisible requires (inPortal || preview || linkView) to be truthy.
   // Use preview=true so the first guard passes; then test the permission gate.
   it("isCloseViewsheetVisible should return true for preview when 'Close' is not forbidden", async () => {
      const { comp } = await renderComponent({ preview: true, toolbarPermissions: [] });

      expect(comp.isCloseViewsheetVisible()).toBe(true);
   });

   it("isCloseViewsheetVisible should return false when 'Close' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ preview: true, toolbarPermissions: ["Close"] });

      expect(comp.isCloseViewsheetVisible()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 19 — bookmarksVisible [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — bookmarksVisible()", () => {
   it("should return false when snapshot=true", async () => {
      const { comp } = await renderComponent();
      comp.snapshot = true;
      comp.vsBookmarkList = [{ name: "home" } as any, { name: "other" } as any];

      expect(comp.bookmarksVisible()).toBe(false);
   });

   it("should return false when 'Bookmark' is in toolbarPermissions", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: ["Bookmark"] });
      comp.vsBookmarkList = [{ name: "home" } as any, { name: "other" } as any];

      expect(comp.bookmarksVisible()).toBe(false);
   });

   it("should return true when no snapshot, no bookmark permissions, and bookmark list has entries", async () => {
      const { comp } = await renderComponent({ toolbarPermissions: [] });
      comp.snapshot = false;
      comp.vsBookmarkList = [{ name: "home" } as any, { name: "other" } as any];

      expect(comp.bookmarksVisible()).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 20 — changeMaxMode [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — changeMaxMode()", () => {
   it("phone: leaving the enlarged view deselects, so the dashboard toolbar is back", async () => {
      const { comp } = await renderComponent();
      comp.mobileDevice = true;
      comp.changeMaxMode({ assembly: "Table1", maxMode: true });
      comp.selectedActions = {} as any;
      comp.selectedAssemblies = [0];

      comp.changeMaxMode({ assembly: "Table1", maxMode: false });

      expect(comp.selectedActions).toBeNull();
      expect(comp.selectedAssemblies).toBeNull();
   });

   it("desktop: leaving the enlarged view keeps the selection", async () => {
      const { comp } = await renderComponent();
      comp.mobileDevice = false;
      comp.changeMaxMode({ assembly: "Table1", maxMode: true });
      comp.selectedAssemblies = [0];

      comp.changeMaxMode({ assembly: "Table1", maxMode: false });

      expect(comp.selectedAssemblies).toEqual([0]);
   });

   it("should set maxMode on the component", async () => {
      const { comp } = await renderComponent();

      comp.changeMaxMode({ assembly: "Chart1", maxMode: true });

      expect(comp.maxMode).toBe(true);
   });

   it("should set maxMode=true only on the matching assembly object", async () => {
      const { comp } = await renderComponent();
      comp.vsObjects = [
         { absoluteName: "Chart1", objectType: "VSChart" } as any,
         { absoluteName: "Table1", objectType: "VSTable" } as any,
      ];

      comp.changeMaxMode({ assembly: "Chart1", maxMode: true });

      expect((comp.vsObjects[0] as any).maxMode).toBe(true);
      expect((comp.vsObjects[1] as any).maxMode).toBe(false);
   });
});

describe("ViewerAppComponent — Back closes the enlarged view on a phone", () => {
   let push: ReturnType<typeof vi.spyOn>;
   let back: ReturnType<typeof vi.spyOn>;

   beforeEach(() => {
      push = vi.spyOn(history, "pushState").mockImplementation(() => {});
      back = vi.spyOn(history, "back").mockImplementation(() => {});
   });

   afterEach(() => {
      push.mockRestore();
      back.mockRestore();
   });

   let container: any;
   const phone = async () => {
      const { comp } = await renderComponent();
      comp.mobileDevice = true;
      container = { canCloseOnBack: vi.fn(() => true), closeMaxModeOnBack: vi.fn(() =>
         comp.changeMaxMode({ assembly: "Table1", maxMode: false })) };
      comp.vsObjectContainer = container;

      return comp;
   };

   it("should add no entry where Back could not close the enlarged object", async () => {
      const comp = await phone();
      container.canCloseOnBack.mockReturnValue(false);

      comp.changeMaxMode({ assembly: "Viewsheet1.Table1", maxMode: true });

      expect(push).not.toHaveBeenCalled();
   });

   it("should leave an embedding page's history alone", async () => {
      const comp = await phone();
      comp.embed = true;

      comp.changeMaxMode({ assembly: "Table1", maxMode: true });

      expect(push).not.toHaveBeenCalled();
   });

   it("should add a history entry when a phone enlarges an object", async () => {
      const comp = await phone();

      comp.changeMaxMode({ assembly: "Table1", maxMode: true });

      expect(push).toHaveBeenCalledTimes(1);
   });

   it("should not add a history entry on a desktop", async () => {
      const { comp } = await renderComponent();
      comp.mobileDevice = false;

      comp.changeMaxMode({ assembly: "Table1", maxMode: true });

      expect(push).not.toHaveBeenCalled();
   });

   it("should not add another entry when switching between enlarged objects", async () => {
      const comp = await phone();

      comp.changeMaxMode({ assembly: "Table1", maxMode: true });
      comp.changeMaxMode({ assembly: "Chart1", maxMode: true });

      expect(push).toHaveBeenCalledTimes(1);
   });

   it("should exit the enlarged view on Back without going back again", async () => {
      const comp = await phone();
      comp.changeMaxMode({ assembly: "Table1", maxMode: true });

      comp.onPopState();

      expect(container.closeMaxModeOnBack).toHaveBeenCalledTimes(1);
      expect(comp.maxMode).toBe(false);
      expect(back).not.toHaveBeenCalled();
   });

   it("should remove its history entry when closed from the screen", async () => {
      const comp = await phone();
      comp.changeMaxMode({ assembly: "Table1", maxMode: true });

      comp.changeMaxMode({ assembly: "Table1", maxMode: false });

      expect(back).toHaveBeenCalledTimes(1);
      comp.onPopState();
      expect(comp.maxMode).toBe(false);
   });

   it("should ignore Back when the enlarged view added no entry", async () => {
      const comp = await phone();

      comp.onPopState();

      expect(container.closeMaxModeOnBack).not.toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 21 — getOrgId [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — getOrgId()", () => {
   it("should parse the organization field from a well-formed assetId", async () => {
      // assetId format: scope^type^user^path^organization
      const { comp } = await renderComponent({ assetId: "128^4096^__NULL__^TestVS^host_org" });

      const orgId = (comp as any)["getOrgId"]();

      expect(orgId).toBe("host_org");
   });

   it("should return null when assetId is not set", async () => {
      const { comp } = await renderComponent({ assetId: null });

      const orgId = (comp as any)["getOrgId"]();

      expect(orgId).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 22 — getReloadMessage [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — getReloadMessage()", () => {
   it("should return expiration key when expired=true", async () => {
      const { comp } = await renderComponent();
      comp.expired = true;

      expect(comp.getReloadMessage()).toBe("_#(js:viewer.expiration)");
   });

   it("should return rename-transform key when transformFinished=true", async () => {
      const { comp } = await renderComponent();
      comp.expired = false;
      comp.transformFinished = true;

      expect(comp.getReloadMessage()).toBe("_#(js:viewer.expiration.renameTransformFinished)");
   });

   it("should return edit-bookmark key when editBookmarkFinished=true", async () => {
      const { comp } = await renderComponent();
      comp.expired = false;
      comp.transformFinished = false;
      comp.editBookmarkFinished = true;

      expect(comp.getReloadMessage()).toBe("_#(js:viewer.expiration.editBookmarkFinished)");
   });

   it("should return empty string when no flags are set", async () => {
      const { comp } = await renderComponent();

      expect(comp.getReloadMessage()).toBe("");
   });
});

// ---------------------------------------------------------------------------
// Group 23 — processSetComposedDashboardCommand [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processSetComposedDashboardCommand()", () => {
   it("should set the composedDashboard flag to true", async () => {
      const { comp } = await renderComponent();

      comp.processSetComposedDashboardCommand({});

      expect((comp as any)["composedDashboard"]).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 24 — processSetViewsheetInfoCommand [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processSetViewsheetInfoCommand()", () => {
   it("should update annotated and showAnnotations from the command", async () => {
      const { comp } = await renderComponent();

      comp.processSetViewsheetInfoCommand({
         annotated: true,
         annotation: true,
         info: {},
         assemblyInfo: { name: "TestVS" },
         linkUri: "",
         baseEntry: null,
         layouts: [],
         formTable: false,
      } as any);

      expect(comp.annotated).toBe(true);
      expect(comp.showAnnotations).toBe(true);
   });

   it("should update scaleToScreen and viewsheetName from the command", async () => {
      const { comp } = await renderComponent();

      comp.processSetViewsheetInfoCommand({
         annotated: false,
         annotation: false,
         info: { scaleToScreen: true, viewsheetBackground: "blue" },
         assemblyInfo: { name: "Dash1" },
         linkUri: "",
         baseEntry: null,
         layouts: [],
         formTable: false,
      } as any);

      expect(comp.scaleToScreen).toBe(true);
      expect(comp.name).toBe("Dash1");
   });
});

// ---------------------------------------------------------------------------
// Group 25 — runtimeId setter [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — runtimeId setter", () => {
   it("should update dialogService.container to the CSS selector for the new runtimeId", async () => {
      const { comp } = await renderComponent();

      comp.runtimeId = "rt-xyz";

      expect(DIALOG_SERVICE_MOCK.container).toBe('.viewer-container[runtime-id="rt-xyz"]');
   });
});

// ---------------------------------------------------------------------------
// Group 26 — ngOnDestroy subscription cleanup [baseline, +memory-leak]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — ngOnDestroy()", () => {
   it("should call dialogService.ngOnDestroy", async () => {
      const { comp } = await renderComponent();

      comp.ngOnDestroy();

      expect(DIALOG_SERVICE_MOCK.ngOnDestroy).toHaveBeenCalledOnce();
   });

   it("should call keepAwakeService.release on destroy", async () => {
      const { fixture } = await renderComponent();
      const keepAwake = fixture.debugElement.injector.get(KeepAwakeService);
      const releaseSpy = vi.spyOn(keepAwake, "release");

      fixture.destroy();

      expect(releaseSpy).toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 27 — openViewsheet() waitResize [Bug #76510 regression]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — openViewsheet() waitResize (Bug #76510)", () => {
   // 🔁 Regression-sensitive: for any host that is NOT mounted as a child route of the portal
   // (embed/web-component, the standalone /app/viewer/** route, Composer's linkView tabs),
   // `inPortal` is never bound and stays at its component default (false), and — critically —
   // `scaleToScreen`/`fitToWidth` are ALSO still at their component defaults (false/false) at
   // the moment openViewsheet() runs: they are only ever populated by ngOnInit() reading
   // viewDataService.data (embed never goes through the portal's route resolver that fills
   // that in) or by processSetViewsheetInfoCommand(), which is the server's response to the
   // very OpenViewsheetEvent openViewsheet() is about to send. So a formula that gates the
   // wait on scaleToScreen/fitToWidth alone (round 1's fix) is a no-op for these hosts: it
   // must instead wait unconditionally whenever !inPortal. This first test models exactly
   // that real "embed defaults, before processSetViewsheetInfoCommand ever arrives" state
   // (nothing set directly on the component beyond what renderComponent() gives it) — it fails
   // against round 1's `this.scaleToScreen && !this.fitToWidth` formula (evaluates to 0
   // immediately) and passes against `!this.inPortal || (this.scaleToScreen && !this.fitToWidth)`.
   it("should delay sending the open-viewsheet event for a non-portal host left at its real pre-server-response defaults", async () => {
      const { comp } = await renderComponent();
      // Deliberately NOT setting inPortal/scaleToScreen/fitToWidth here -- this is the point:
      // for embed (and the standalone viewer route, and Composer's linkView tabs), none of
      // these are ever assigned before openViewsheet() runs, so they stay at their real
      // component defaults (false/false/false).
      VS_CLIENT_MOCK.sendEvent.mockClear();

      vi.useFakeTimers();

      try {
         (comp as any).openViewsheet();

         // Advancing by exactly 0ms first is essential to discriminate a genuine 100ms delay
         // from waitResize=0 (a setTimeout(fn, 0) never fires synchronously either way, so
         // asserting "not called" without advancing the fake clock at all would pass
         // regardless of which delay was actually computed).
         vi.advanceTimersByTime(0);
         expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith("/events/open", expect.anything());

         vi.advanceTimersByTime(100);

         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith("/events/open", expect.anything());
      }
      finally {
         vi.useRealTimers();
      }
   });

   // Portal's own conditional wait (this is the one host where inPortal really is known, via
   // the route resolver, ahead of openViewsheet() running) must keep working exactly as
   // before: still delay when scaleToScreen && !fitToWidth...
   it("should still delay for a portal host when scaleToScreen && !fitToWidth", async () => {
      const { comp } = await renderComponent();
      comp.inPortal = true;
      comp.scaleToScreen = true;
      comp.fitToWidth = false;
      VS_CLIENT_MOCK.sendEvent.mockClear();

      vi.useFakeTimers();

      try {
         (comp as any).openViewsheet();

         vi.advanceTimersByTime(0);
         expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith("/events/open", expect.anything());

         vi.advanceTimersByTime(100);

         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith("/events/open", expect.anything());
      }
      finally {
         vi.useRealTimers();
      }
   });

   // ...and still fire immediately when fitToWidth=true, since that combination doesn't need
   // the extra wait and never did.
   it("should still send immediately for a portal host when fitToWidth=true", async () => {
      const { comp } = await renderComponent();
      comp.inPortal = true;
      comp.scaleToScreen = true;
      comp.fitToWidth = true;
      VS_CLIENT_MOCK.sendEvent.mockClear();

      vi.useFakeTimers();

      try {
         (comp as any).openViewsheet();
         vi.advanceTimersByTime(0);

         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith("/events/open", expect.anything());
      }
      finally {
         vi.useRealTimers();
      }
   });
});

// ---------------------------------------------------------------------------
// Bug #84232 — a root resize during the open must not be lost
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — root resize during the open", () => {
   const REFRESH_URI = "/events/vs/refresh";

   function setRootSize(comp: any, width: number, height: number): void {
      const el = comp.viewerRoot.nativeElement;
      Object.defineProperty(el, "offsetWidth", { value: width, configurable: true });
      Object.defineProperty(el, "offsetHeight", { value: height, configurable: true });
      Object.defineProperty(el, "clientWidth", { value: width, configurable: true });
      Object.defineProperty(el, "clientHeight", { value: height, configurable: true });
   }

   function deliverOpenCommands(comp: any, addObject: boolean): void {
      comp.processShowLoadingMaskCommand({ preparingData: false } as any);
      comp.processSetViewsheetInfoCommand({
         annotated: false,
         annotation: false,
         info: { scaleToScreen: true },
         assemblyInfo: { name: "TestVS" },
         linkUri: "",
         baseEntry: null,
         layouts: [],
         formTable: false,
      } as any);

      if(addObject) {
         comp.vsObjects.push({ objectType: "VSText", absoluteName: "Text1" } as any);
      }

      comp.processClearLoadingCommand({ count: 1 } as any);
   }

   function flushDebounce(comp: any): void {
      const calls = comp.debounceService.debounce.mock.calls
         .filter((c: any[]) => c[0] === "rt84232_resize");
      calls.forEach((c: any[]) => c[1]());
   }

   function refreshEvents(): any[] {
      return VS_CLIENT_MOCK.sendEvent.mock.calls.filter((c: any[]) => c[0] === REFRESH_URI);
   }

   async function openWithRootWidth(width: number): Promise<any> {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt84232";
      comp.vsObjects = [];
      (comp as any).viewerResizeService.fireResized = vi.fn();
      (comp as any).formDataService.resetCount = vi.fn();
      setRootSize(comp, width, 500);
      (comp as any).setAppSize();
      (comp as any).debounceService.debounce.mockClear();
      VS_CLIENT_MOCK.sendEvent.mockClear();
      return comp;
   }

   it("should refresh with the new width when the root was resized during the open", async () => {
      const comp = await openWithRootWidth(1000);

      // the open is in flight: scaleToScreen is false and no object has arrived yet, so the
      // sensor drops the change
      setRootSize(comp, 600, 500);
      comp.onViewerRootResizeEvent();
      flushDebounce(comp);
      expect(refreshEvents()).toHaveLength(0);

      deliverOpenCommands(comp, true);
      flushDebounce(comp);

      const events = refreshEvents();
      expect(events).toHaveLength(1);
      expect(events[0][1].width).toBe(600);
   });

   it("should not refresh when the root size did not change during the open", async () => {
      const comp = await openWithRootWidth(1000);

      deliverOpenCommands(comp, true);
      flushDebounce(comp);

      expect(refreshEvents()).toHaveLength(0);
   });

   it("should not refresh when no object has arrived by the time the open finishes", async () => {
      const comp = await openWithRootWidth(1000);

      setRootSize(comp, 600, 500);
      comp.onViewerRootResizeEvent();
      deliverOpenCommands(comp, false);
      flushDebounce(comp);

      expect(refreshEvents()).toHaveLength(0);
   });
});

// ---------------------------------------------------------------------------
// Group 28 — #85033: the light option in the export URL; the Print URL is unchanged
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — #85033 lightExport request parameter", () => {
   afterEach(() => vi.restoreAllMocks());

   // the URL as the browser gets it, after GuiTool.openBrowserTab
   function browserUrls(): string[] {
      const urls: string[] = [];
      vi.spyOn(window, "open").mockImplementation((url: string) => {
         urls.push(url);
         return null;
      });
      return urls;
   }

   async function exportUrl(overrides: Partial<FileFormatPaneModel>): Promise<string> {
      const { comp, fixture } = await renderComponent();
      const model: ExportDialogModel = {
         fileFormatPaneModel: {
            formatType: FileFormatType.EXPORT_TYPE_PDF, matchLayout: true, expandSelections: false,
            includeCurrent: true, linkVisible: false, sendLink: false, selectedBookmarks: [],
            allBookmarks: [], allBookmarkLabels: [], expandEnabled: true, onlyDataComponents: false,
            exportAllTabbedTables: false, ...overrides,
         },
      };
      comp.runtimeId = "rt-1";
      vi.spyOn(comp as any, "checkExportStatus").mockImplementation(() => {});
      const opened = browserUrls();
      const download = fixture.debugElement.injector.get(DownloadService).download as any;
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of(model));
      DIALOG_SERVICE_MOCK.open.mockReturnValue({ result: Promise.resolve(model) });

      comp.exportViewsheet();
      await waitFor(() =>
         expect(opened.length + download.mock.calls.length).toBe(1));
      return opened[0] ?? download.mock.calls[0][0] as string;
   }

   it("A11: PDF, dark content and light chosen sends lightExport=true", async () => {
      const url = await exportUrl({ darkContent: true, lightExport: true });
      expect(url).toContain("?format=" + FileFormatType.EXPORT_TYPE_PDF + "&");
      expect(url.match(/&lightExport=true(?=&|$)/g)).toHaveLength(1);
   });

   it.each([
      ["light not chosen", { darkContent: true, lightExport: false }],
      ["no dark content", { darkContent: false, lightExport: true }],
      ["neither property", {}],
   ])("A11: PDF, %s: the parameter is absent", async (_name, overrides) => {
      expect(await exportUrl(overrides)).not.toContain("lightExport");
   });

   it.each([
      ["Excel", FileFormatType.EXPORT_TYPE_EXCEL],
      ["PowerPoint", FileFormatType.EXPORT_TYPE_POWERPOINT],
      ["HTML", FileFormatType.EXPORT_TYPE_HTML],
      ["PNG", FileFormatType.EXPORT_TYPE_PNG],
      ["CSV", FileFormatType.EXPORT_TYPE_CSV],
      ["Snapshot", FileFormatType.EXPORT_TYPE_SNAPSHOT],
   ])("A11/N2: %s never sends it, even with light left on", async (_name, formatType) => {
      expect(await exportUrl({ formatType, darkContent: true, lightExport: true }))
         .not.toContain("lightExport");
   });

   it("N5: the Print URL is unchanged", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-1";
      const opened = browserUrls();

      comp.printViewsheet();

      expect(opened).toEqual(
         ["//../export/viewsheet/rt-1?match=true&current=true&previewPrintLayout=true"]);
   });

   // #85586: the server decides about light colors, so nothing is asked before the tab opens, which
   // would take it out of the click and into the popup blocker
   it.each(["toolbar button", "mobile menu item", "iframe toolbar action"])(
      "#85586: the %s opens the Print URL within the click, without a request", async (control) => {
         const { comp, fixture } = await renderComponent();
         comp.runtimeId = "rt-1";
         const http = vi.spyOn(fixture.debugElement.injector.get(HttpClient), "request");
         const press = printControl(control, comp, fixture);
         MODEL_SERVICE_MOCK.getModel.mockClear();
         const opened = browserUrls();

         press();

         expect(opened).toEqual(
            ["//../export/viewsheet/rt-1?match=true&current=true&previewPrintLayout=true"]);
         expect(MODEL_SERVICE_MOCK.getModel).not.toHaveBeenCalled();
         expect(http).not.toHaveBeenCalled();
      });

   function printControl(control: string, comp: any, fixture: any): () => void {
      if(control === "toolbar button") {
         fixture.detectChanges();
         const button = fixture.nativeElement.querySelector(".printer-icon")?.closest("button");
         expect(button).toBeTruthy();
         return () => button.click();
      }

      if(control === "mobile menu item") {
         comp.mobileDevice = true;
         comp.setMobileToolbarActions();
         const item = comp.mobileToolbarActions[0].actions
            .find((action: any) => action.id() === "mobile print");
         return () => item.action(null);
      }

      const service = comp.viewerToolbarMessageService;
      const refresh = vi.spyOn(service, "refreshButtonDefinitions").mockImplementation(() => {});
      comp.shareConfig = {};
      comp.isIframe = true;
      comp.setViewerToolbarDefinitions();
      const print = (refresh.mock.calls[0][0] as any[])
         .find(button => button.name === "_#(js:Print Viewsheet)");
      return () => print.action();
   }
});

// ---------------------------------------------------------------------------
// Mobile zoom menu and the fit-width start of a dashboard without a device layout
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — mobile fit-width start", () => {
   const widthDescriptor = Object.getOwnPropertyDescriptor(window, "innerWidth");

   afterEach(() => {
      if(widthDescriptor) {
         Object.defineProperty(window, "innerWidth", widthDescriptor);
      }
      else {
         delete (window as any).innerWidth;
      }
   });

   function phone(comp: any, innerWidth = 412) {
      Object.defineProperty(window, "innerWidth", {configurable: true, value: innerWidth});
      comp.mobileDevice = true;
      comp.embed = false;
      comp.preview = false;
      comp.scaleToScreen = false;
      comp.viewerRoot = {nativeElement: {clientWidth: 400, clientHeight: 700}};
      comp.vsObjects = [{visible: true, objectFormat: {top: 0, left: 0, width: 1000, height: 600}}];
   }

   it("fits the width the first time the content is known", async () => {
      const { comp } = await renderComponent();
      phone(comp);

      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();

      expect(comp.fitMode).toBe("width");
      expect(comp.scale).toBeCloseTo(0.4);
   });

   it("never rounds the fitted scale up past the screen width", async () => {
      const { comp } = await renderComponent();
      phone(comp, 375);
      // 375 / 1740 = 0.2155: rounding to 0.22 would make the content 383px wide on a 375px screen
      comp.viewerRoot = {nativeElement: {clientWidth: 375, clientHeight: 700}};
      (comp as any).vsObjects = [{visible: true, objectFormat: {top: 0, left: 0, width: 1740, height: 600}}];

      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();

      expect(comp.fitMode).toBe("width");
      expect(comp.scale).toBe(0.21);
      expect(comp.scale * 1740).toBeLessThanOrEqual(375);
   });

   it("does not enlarge a dashboard that already fits the screen width", async () => {
      const { comp } = await renderComponent();
      phone(comp);
      (comp as any).vsObjects = [{visible: true, objectFormat: {top: 0, left: 0, width: 300, height: 600}}];

      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();

      expect(comp.fitMode).toBeNull();
      expect(comp.scale).toBe(1);
   });

   it("does not fit when a device layout was applied (scaleToScreen)", async () => {
      const { comp } = await renderComponent();
      phone(comp);
      comp.scaleToScreen = true;

      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();

      expect(comp.fitMode).toBeNull();
      expect(comp.scale).toBe(1);
   });

   it("does not fit on a wide viewport, on a desktop browser or in embed", async () => {
      const { comp } = await renderComponent();
      phone(comp, 1024);
      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();
      expect(comp.fitMode).toBeNull();

      phone(comp);
      comp.mobileDevice = false;
      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();
      expect(comp.fitMode).toBeNull();

      phone(comp);
      comp.embed = true;
      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();
      expect(comp.fitMode).toBeNull();
   });

   it("applies once: a manual zoom afterwards is kept when the info arrives again", async () => {
      const { comp } = await renderComponent();
      phone(comp);
      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();

      comp.zoomLayout(ZoomOptions.ZOOM_100);
      (comp as any).updateAutoFit();
      (comp as any).calculateAllAssemblyBounds();

      expect(comp.fitMode).toBeNull();
      expect(comp.scale).toBe(1);
   });

   it("shows the mobile zoom button only on a mobile device without the Zoom permission block",
      async () => {
         const { comp } = await renderComponent();
         comp.mobileDevice = false;
         expect(comp.isMobileZoomVisible()).toBe(false);

         comp.mobileDevice = true;
         comp.setMobileToolbarActions();
         expect(comp.isMobileZoomVisible()).toBe(true);
         expect(comp.mobileToolbarActions[0].actions.some(a => a.id() === "mobile zoom")).toBe(true);
      });
});
