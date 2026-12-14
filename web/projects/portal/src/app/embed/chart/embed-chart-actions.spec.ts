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
import { TestUtils } from "../../common/test/test-utils";
import { EmbedAssemblyContextProviderFactory } from "../../vsobjects/context-provider.service";
import { VSChartModel } from "../../vsobjects/model/vs-chart-model";
import { EmbedChartActions } from "./embed-chart-actions";

/**
 * The "Show Enlarged / Actual Size" toggle of an embedded chart (wiz migration E84): it asks the
 * embedding page to show the chart full size, so it is shown only to a page that manages that
 * state, which it tells by setting the element's wizMaximized (wiz does on creation). Any other
 * embed shows the chart toolbar as it did without the toggle.
 */
describe("EmbedChartActions — wiz fullscreen toggle", () => {
   const createActions = (model: VSChartModel, wizHost: boolean, maximized = false,
                          toggle = vi.fn()) =>
      new EmbedChartActions(model, { getPopComponent: vi.fn() } as any,
         EmbedAssemblyContextProviderFactory(), false, null, null, null,
         () => maximized, toggle, () => wizHost);

   const find = TestUtils.findAction;

   it("is not shown to a page that does not manage the fullscreen state", () => {
      const actions = createActions(TestUtils.createMockVSChartModel("Chart1"), false);

      expect(find(actions.toolbarActions, "chart wiz-fullscreen").visible()).toBeFalsy();
   });

   it("is shown to a page that set wizMaximized, and toggles through it", () => {
      const toggle = vi.fn();
      const actions = createActions(TestUtils.createMockVSChartModel("Chart1"), true, false, toggle);
      const action = find(actions.toolbarActions, "chart wiz-fullscreen");

      expect(action.visible()).toBeTruthy();
      expect(action.label()).toBe("_#(js:Show Enlarged)");
      action.action(null);
      expect(toggle).toHaveBeenCalledTimes(1);
   });

   it("shows Actual Size while the page shows the chart enlarged", () => {
      const actions = createActions(TestUtils.createMockVSChartModel("Chart1"), true, true);

      expect(find(actions.toolbarActions, "chart wiz-fullscreen").label())
         .toBe("_#(js:Show Actual Size)");
   });
});
