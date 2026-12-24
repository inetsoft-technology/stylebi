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
/*
 * Feature #85352: the embedded viewer writes no class to the host page's body; it says what it would
 * have written (criteria 14a, D24, D25, C21) and sends the host's theme in the open request (D23).
 * The standalone viewer page keeps writing the body (N10).
 */
import { VS_CLIENT_MOCK, resetMocks, renderComponent } from "./viewer-app.test-fixtures";

beforeEach(() => {
   resetMocks();
   document.body.className = "";
});

afterEach(() => {
   document.body.className = "";
   vi.restoreAllMocks();
});

const infoCommand = (info: any = {}): any => ({
   annotated: false,
   annotation: false,
   info,
   assemblyInfo: { name: "TestVS" },
   linkUri: "",
   baseEntry: null,
   layouts: [],
   formTable: false,
});

describe("ViewerAppComponent - embedded viewer and the host body (#85352)", () => {
   it("14a: leaves the body class list unchanged and reports its shell state instead", async () => {
      const { comp } = await renderComponent();
      comp.embedViewer = true;
      const states: any[] = [];
      comp.embedShellState.subscribe(s => states.push(s));
      const before = document.body.className;

      comp.processSetViewsheetInfoCommand(infoCommand({
         modernVisualization: true, vizDensity: "compact", darkMode: true, accessible: true
      }));

      expect(document.body.className).toBe(before);
      expect(states).toEqual([{ modern: true, density: "compact", accessible: true, darkGate: true }]);
   });

   it("D25: a classic gate is reported as not modern, an unknown density as none", async () => {
      const { comp } = await renderComponent();
      comp.embedViewer = true;
      const states: any[] = [];
      comp.embedShellState.subscribe(s => states.push(s));

      comp.processSetViewsheetInfoCommand(infoCommand({ modernVisualization: false, vizDensity: "huge" }));

      expect(states).toEqual([{ modern: false, density: null, accessible: false, darkGate: false }]);
   });

   it("C21: the standalone viewer page keeps writing the body classes", async () => {
      const { comp } = await renderComponent();
      comp.embedViewer = false;
      const states: any[] = [];
      comp.embedShellState.subscribe(s => states.push(s));

      comp.processSetViewsheetInfoCommand(infoCommand({
         modernVisualization: true, vizDensity: "compact", darkMode: true, accessible: true
      }));

      const body = document.body.classList;
      expect(body.contains("viz-shell")).toBe(true);
      expect(body.contains("viz-density-compact")).toBe(true);
      expect(body.contains("viz-shell-dark")).toBe(true);
      expect(body.contains("accessible")).toBe(true);
      expect(states).toEqual([]);
   });

   it("D23: the embedded viewer passes the host theme in the open request", async () => {
      const { comp } = await renderComponent();
      comp.embedViewer = true;
      comp.embedTheme = "dark";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      (comp as any).openViewsheet0();

      const open = VS_CLIENT_MOCK.sendEvent.mock.calls.find((c: any[]) => c[0] === "/events/open");
      expect(open[1].embedTheme).toBe("dark");
   });

   it("11: no theme, no embedTheme in the open request; the standalone page never sends one", async () => {
      const { comp } = await renderComponent();
      comp.embedViewer = true;
      VS_CLIENT_MOCK.sendEvent.mockClear();
      (comp as any).openViewsheet0();
      expect(VS_CLIENT_MOCK.sendEvent.mock.calls.find((c: any[]) => c[0] === "/events/open")[1].embedTheme)
         .toBeNull();

      comp.embedViewer = false;
      comp.embedTheme = "dark";
      VS_CLIENT_MOCK.sendEvent.mockClear();
      (comp as any).openViewsheet0();
      expect(VS_CLIENT_MOCK.sendEvent.mock.calls.find((c: any[]) => c[0] === "/events/open")[1].embedTheme)
         .toBeNull();
   });

   it("8a: the classic warning is logged once from the open reply's flag", async () => {
      const { comp } = await renderComponent();
      comp.embedViewer = true;
      const warn = vi.spyOn(console, "warn").mockImplementation(() => {});

      const emitted = vi.fn();
      comp.embedThemeIgnored.subscribe(emitted);

      comp.processSetRuntimeIdCommand({ runtimeId: "rt1", permissions: [] });
      expect(warn).not.toHaveBeenCalled();
      expect(emitted).not.toHaveBeenCalled();

      comp.processSetRuntimeIdCommand({ runtimeId: "rt2", permissions: [], themeIgnoredClassic: true });
      expect(warn).toHaveBeenCalledTimes(1);
      expect(emitted).toHaveBeenCalledTimes(1);
      expect(warn).toHaveBeenCalledWith(
         "inetsoft element: theme ignored; the dashboard has no modern look; modernize it to use theme.");
   });
});
