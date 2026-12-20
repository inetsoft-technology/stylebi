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
 * ComposerMainComponent: the Dashboard menu handlers (Bug #84644).
 * D18 / T7: Format... clears the selection and painter mode, switches the tab, adds no undo entry
 * and is a no-op when the Format tab is disabled or a layout is showing; Modernize and Revert reach
 * the focused tab's pane.
 */

import "@angular/compiler";
import { SidebarTab } from "./composer-main.component";
import { Viewsheet } from "../data/vs/viewsheet";
import { renderComponent } from "./composer-main.spec-helpers";

function viewsheetWithSelection(): Viewsheet {
   const vs = new Viewsheet();
   vs.localId = 1;
   vs.formatPainterMode = true;
   vs.painterFormat = {} as any;
   vi.spyOn(vs, "clearFocusedAssemblies");
   return vs;
}

describe("ComposerMainComponent: openDashboardFormat [T7, D18, M3a, M3b, M3c]", () => {
   it("M3a-c: clears the focused assemblies, ends painter mode and opens the Format tab", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheetWithSelection();
      (comp as any)._focusedSheet = vs;
      comp.formatPaneDisabled = false;
      comp.selectedTab = SidebarTab.TOOLBOX;

      comp.openDashboardFormat();

      expect(vs.clearFocusedAssemblies).toHaveBeenCalledTimes(1);
      expect(vs.formatPainterMode).toBe(false);
      expect(vs.painterFormat).toBeNull();
      expect(comp.selectedTab).toBe(SidebarTab.FORMAT);
   });

   it("D18: the sheet is cleared before the tab changes", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheetWithSelection();
      (comp as any)._focusedSheet = vs;
      comp.formatPaneDisabled = false;
      let tabWhenCleared: SidebarTab = null;
      (vs.clearFocusedAssemblies as any).mockImplementation(() => tabWhenCleared = comp.selectedTab);
      comp.selectedTab = SidebarTab.TOOLBOX;

      comp.openDashboardFormat();

      expect(tabWhenCleared).toBe(SidebarTab.TOOLBOX);
   });

   it("D18/M3e: adds no undo entry (no event is sent)", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheetWithSelection();
      const sendEvent = vi.fn();
      (vs as any).socketConnection = { sendEvent };
      (comp as any)._focusedSheet = vs;
      comp.formatPaneDisabled = false;

      comp.openDashboardFormat();

      expect(sendEvent).not.toHaveBeenCalled();
   });

   it("T7: no-op while the Format tab is disabled", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheetWithSelection();
      (comp as any)._focusedSheet = vs;
      comp.formatPaneDisabled = true;
      comp.selectedTab = SidebarTab.TOOLBOX;

      comp.openDashboardFormat();

      expect(vs.clearFocusedAssemblies).not.toHaveBeenCalled();
      expect(vs.formatPainterMode).toBe(true);
      expect(comp.selectedTab).toBe(SidebarTab.TOOLBOX);
   });

   it("T7: no-op while a layout is showing", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheetWithSelection();
      vs.currentLayout = {} as any;
      (comp as any)._focusedSheet = vs;
      comp.formatPaneDisabled = false;
      comp.selectedTab = SidebarTab.COMPONENTS;

      comp.openDashboardFormat();

      expect(vs.clearFocusedAssemblies).not.toHaveBeenCalled();
      expect(comp.selectedTab).toBe(SidebarTab.COMPONENTS);
   });

   it("T7: no-op with no focused viewsheet", async () => {
      const { comp } = await renderComponent();
      comp.formatPaneDisabled = false;
      comp.selectedTab = SidebarTab.ASSET_TREE;

      comp.openDashboardFormat();

      expect(comp.selectedTab).toBe(SidebarTab.ASSET_TREE);
   });

   it("D18: openFormatPane keeps its old behavior", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheetWithSelection();
      (comp as any)._focusedSheet = vs;

      comp.openFormatPane({} as any);

      expect(comp.selectedTab).toBe(SidebarTab.FORMAT);
      expect(vs.clearFocusedAssemblies).not.toHaveBeenCalled();
      expect(vs.formatPainterMode).toBe(true);
   });
});

describe("ComposerMainComponent: Modernize and Revert reach the focused pane [D17, M4b, M4c]", () => {
   function withPanes(comp: any, focused: Viewsheet, panes: any[]) {
      (comp as any)._focusedSheet = focused;
      comp.vsPanes = { find: (fn: (p: any) => boolean) => panes.find(fn) };
   }

   it("D17: openDashboardModernize and revertDashboard act on the pane of the focused sheet only", async () => {
      const { comp } = await renderComponent();
      const focused = new Viewsheet();
      focused.localId = 1;
      const other = new Viewsheet();
      other.localId = 2;
      const focusedPane = { vs: focused, openModernizeDialog: vi.fn(), revert: vi.fn() };
      const otherPane = { vs: other, openModernizeDialog: vi.fn(), revert: vi.fn() };
      withPanes(comp, focused, [otherPane, focusedPane]);

      comp.openDashboardModernize();
      comp.revertDashboard();

      expect(focusedPane.openModernizeDialog).toHaveBeenCalledTimes(1);
      expect(focusedPane.revert).toHaveBeenCalledTimes(1);
      expect(otherPane.openModernizeDialog).not.toHaveBeenCalled();
      expect(otherPane.revert).not.toHaveBeenCalled();
   });

   it("D17: no pane for the focused sheet (preview, worksheet) is a no-op", async () => {
      const { comp } = await renderComponent();
      const vs = new Viewsheet();
      vs.localId = 1;
      withPanes(comp, vs, []);

      expect(() => comp.openDashboardModernize()).not.toThrow();
      expect(() => comp.revertDashboard()).not.toThrow();
   });
});
