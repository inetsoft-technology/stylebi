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
 * GeoOptionPane Edit Mapping control. Modern look: a named, focusable <button> that opens the
 * mapping dialog from the keyboard; Classic keeps the bare icon (markup as on main).
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render, screen } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { of } from "rxjs";
import { GeoProvider } from "../../../../common/data/geo-provider";
import { GeoOptionPane } from "./geo-option-pane.component";

function provider(): GeoProvider {
   const mapping = { algorithm: "exact", type: "world", layer: 0, id: "m1", mappings: {}, dupMapping: {} };
   const geoData = { mappingStatus: false, type: "World", types: { World: "world" },
                     layers: { City: "city" }, mappings: { Default: mapping }, layer: "city" };

   return {
      getBindingModel: vi.fn().mockReturnValue({ mapType: "world" }),
      getChartGeoModel: vi.fn().mockReturnValue({ classType: "geo",
         option: { layerValue: "city", mapping } }),
      getGeoData: vi.fn().mockReturnValue(of({ body: geoData })),
      changeMapType: vi.fn().mockReturnValue(of({ body: geoData })),
      populateMappingStatus: vi.fn().mockReturnValue(of({ body: "false" })),
   } as unknown as GeoProvider;
}

async function renderPane() {
   const { fixture } = await render(GeoOptionPane, {
      componentInputs: { provider: provider(), refName: "city", mapVisible: true,
                         layerVisible: true, mappingVisible: true },
      providers: [{ provide: NgbModal, useValue: {} }],
      schemas: [NO_ERRORS_SCHEMA],
   });

   return fixture;
}

describe("GeoOptionPane Edit Mapping control", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("is a named button that opens the mapping dialog with Enter in the modern look", async () => {
      document.body.classList.add("viz-shell");
      const fixture = await renderPane();
      const open = vi.spyOn(fixture.componentInstance, "showGeoMappingDialog").mockImplementation(() => {});
      const button = screen.getByRole("button", { name: /Edit Mapping/ });

      expect(button.tagName).toBe("BUTTON");
      expect(button.getAttribute("type")).toBe("button");
      expect(button.querySelector(".geo-mapping-icon").getAttribute("aria-hidden")).toBe("true");

      button.focus();
      await userEvent.keyboard("{Enter}");
      expect(open).toHaveBeenCalledTimes(1);
   });

   it("keeps the bare icon in Classic", async () => {
      const fixture = await renderPane();
      const icon = fixture.nativeElement.querySelector("i.geo-mapping-icon");

      expect(icon).toBeTruthy();
      expect(fixture.nativeElement.querySelector("button.geo-mapping-btn")).toBeNull();
      expect(icon.getAttribute("title")).toContain("Edit Mapping");
   });
});
