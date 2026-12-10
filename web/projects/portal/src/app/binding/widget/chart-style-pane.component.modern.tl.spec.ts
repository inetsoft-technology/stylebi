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

/**
 * ChartStylePane — modern look (body.viz-shell): styles listed under headings as cards, options and
 * Apply in a footer. The main look is covered by the display and interaction specs and must not
 * change, so the last block checks that it still has no headings and no footer.
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render, screen } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { GraphTypes } from "../../common/graph-types";
import { UIContextService } from "../../common/services/ui-context.service";
import { ModelService } from "../../widget/services/model.service";
import { ChartStylePane, ChartStylesModel } from "./chart-style-pane.component";

const STYLES: ChartStylesModel = {
   styles: [
      { label: "Auto", data: GraphTypes.CHART_AUTO },
      { label: "Bar", data: GraphTypes.CHART_BAR },
      { label: "Pie", data: GraphTypes.CHART_PIE },
      { label: "Donut", data: GraphTypes.CHART_DONUT },
      { label: "Map", data: GraphTypes.CHART_MAP },
      { label: "Custom", data: 999, custom: true }
   ],
   stackStyles: [
      { label: "Stack Bar", data: GraphTypes.CHART_BAR_STACK },
      { label: "Stack Line", data: GraphTypes.CHART_LINE_STACK },
      { label: "Donut", data: GraphTypes.CHART_DONUT }
   ]
};

async function renderPane(overrides: Record<string, unknown> = {}) {
   return render(ChartStylePane, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         { provide: UIContextService, useValue: { isVS: () => true } },
         { provide: ModelService, useValue: {} }
      ],
      componentProperties: {
         chartType: GraphTypes.CHART_BAR,
         multiStyles: false,
         chartStyles: STYLES,
         customChartTypes: ["999"],
         refName: null,
         stackMeasures: false,
         stackMeasuresVisible: false,
         stackMeasuresEnabled: true,
         popup: true,
         ...overrides
      }
   });
}

function groupOf(label: string): string {
   return screen.getByText(label).closest(".chart-style-group")
      .querySelector(".chart-style-group__title").textContent.trim();
}

describe("ChartStylePane — modern look", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should list the styles under their headings", async () => {
      await renderPane();

      expect(groupOf("Auto")).toBe("_#(Common)");
      expect(groupOf("Bar")).toBe("_#(Common)");
      expect(groupOf("Pie")).toBe("_#(Common)");
      expect(groupOf("Donut")).toBe("_#(Part of Whole)");
      expect(groupOf("Map")).toBe("_#(Geographic)");
   });

   it("should put a style no group lists under Other", async () => {
      await renderPane();

      expect(groupOf("Custom")).toBe("_#(Other)");
   });

   it("should keep a stacked style with its plain style when Stack is on", async () => {
      await renderPane({ chartType: GraphTypes.CHART_BAR_STACK });

      expect(groupOf("Stack Bar")).toBe("_#(Common)");
      expect(groupOf("Stack Line")).toBe("_#(Common)");
   });

   it("should skip empty groups", async () => {
      const { container } = await renderPane();

      expect(container.querySelectorAll(".chart-style-group")).toHaveLength(4);
   });

   it("should omit the headings when every style is in one group", async () => {
      const { container } = await renderPane({
         chartStyles: { styles: STYLES.styles.slice(0, 3), stackStyles: [] }
      });

      expect(container.querySelectorAll(".chart-style-group")).toHaveLength(1);
      expect(container.querySelector(".chart-style-group__title")).toBeNull();
   });

   it("should mark only the current style as selected", async () => {
      const { container } = await renderPane({ chartType: GraphTypes.CHART_PIE });

      const selected = container.querySelectorAll(".chart-style-item--selected");
      expect(selected).toHaveLength(1);
      expect(selected[0].textContent.trim()).toBe("Pie");
      expect(selected[0].getAttribute("aria-pressed")).toBe("true");
      expect(screen.getByText("Bar").closest(".chart-style-item").getAttribute("aria-pressed"))
         .toBe("false");
   });

   it("should emit the style when its card is clicked, not only its icon", async () => {
      const changed = vi.fn();
      const { fixture } = await renderPane();
      fixture.componentInstance.changeChartType.subscribe(changed);

      await userEvent.click(screen.getByText("Donut"));

      expect(changed).toHaveBeenCalledWith(GraphTypes.CHART_DONUT);
   });

   it("should select a style from the keyboard with Enter and Space", async () => {
      const changed = vi.fn();
      const { fixture } = await renderPane();
      fixture.componentInstance.changeChartType.subscribe(changed);

      screen.getByText("Pie").closest<HTMLElement>(".chart-style-item").focus();
      await userEvent.keyboard("{Enter}");
      screen.getByText("Donut").closest<HTMLElement>(".chart-style-item").focus();
      await userEvent.keyboard(" ");

      expect(changed).toHaveBeenNthCalledWith(1, GraphTypes.CHART_PIE);
      expect(changed).toHaveBeenNthCalledWith(2, GraphTypes.CHART_DONUT);
   });

   it("should apply from the footer button and show no corner icon", async () => {
      const applied = vi.fn();
      const { fixture, container } = await renderPane();
      fixture.componentInstance.apply.subscribe(applied);

      await userEvent.click(screen.getByRole("button", { name: "_#(Apply)" }));

      expect(applied).toHaveBeenCalledWith(false);
      expect(container.querySelector(".popup-editor__button-group")).toBeNull();
   });

   it("should not show Apply when the pane is not a popup", async () => {
      await renderPane({ popup: false });

      expect(screen.queryByRole("button", { name: "_#(Apply)" })).toBeNull();
   });

   it("should keep the option checkboxes in the footer", async () => {
      const { container } = await renderPane();

      const footer = container.querySelector(".chart-style-footer");
      expect(footer.querySelector("#multi")).toBeTruthy();
      expect(footer.querySelector("#stack")).toBeTruthy();
   });

   it("should cover the grid once while multiple styles are on", async () => {
      const { container } = await renderPane({ multiStyles: true });

      expect(container.querySelectorAll(".multi-style-pane")).toHaveLength(1);
   });
});

describe("ChartStylePane — main look is unchanged", () => {
   it("should have no headings, footer or cards", async () => {
      const { container } = await renderPane();

      expect(container.querySelector(".chart-style-group__title")).toBeNull();
      expect(container.querySelector(".chart-style-footer")).toBeNull();
      expect(container.querySelector(".chart-style-item--tile")).toBeNull();
      expect(container.querySelector(".popup-editor__button-group")).toBeTruthy();
   });
});
