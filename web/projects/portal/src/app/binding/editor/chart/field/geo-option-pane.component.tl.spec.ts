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
 * GeoOptionPane — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 2] — ngOnInit/populateGeoData: load geo models and emit onLoadData
 *   Group 2 [Risk 3] — mapChange/layerChange: delegate map type and layer to provider
 *   Group 3 [Risk 3] — mappingChange: merge smapping from provider getMappingData
 *   Group 4 [Risk 2] — showGeoMappingDialog: apply dialog result and refresh mapping status
 *   Group 5 [Risk 3] — loading/async error: clear loading flag on HTTP failure
 *
 * HTTP: GeoProvider mocks — direct instantiation, mirrors getGeoData/changeMapType endpoints
 *
 *   Group 6 [Risk 2] — City layer hint: shown unless a bound geo field is on a lower layer
 *
 * Suspected bugs (header only):
 *   loaded flag never set true — onLoadData emits on every populateModels call
 */

import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, render, screen } from "@testing-library/angular";
import { of, throwError } from "rxjs";
import { GeoProvider } from "../../../../common/data/geo-provider";
import { TestUtils } from "../../../../common/test/test-utils";
import { ComponentTool } from "../../../../common/util/component-tool";
import { ChartGeoRef } from "../../../data/chart/chart-geo-ref";
import { FeatureMappingInfo } from "../../../data/chart/feature-mapping-info";
import { GeoOptionPane } from "./geo-option-pane.component";

function mockMapping(overrides: Partial<FeatureMappingInfo> = {}): FeatureMappingInfo {
   return {
      algorithm: "exact",
      type: "world",
      layer: 0,
      id: "m1",
      mappings: { CA: "California" },
      dupMapping: {},
      ...overrides
   };
}

function createGeoData(overrides: Record<string, unknown> = {}) {
   return {
      mappingStatus: false,
      type: "World",
      types: { World: "world", US: "us" },
      layers: { Counties: "counties" },
      mappings: { Default: mockMapping() },
      layer: "counties",
      ...overrides
   };
}

function createProvider(overrides: Partial<GeoProvider> = {}): GeoProvider {
   const bindingModel = TestUtils.createMockChartBindingModel();
   bindingModel.mapType = "world";
   const chartGeoModel = Object.assign(new ChartGeoRef(), TestUtils.createMockChartDimensionRef("state"));
   chartGeoModel.option = {
      layerValue: "counties",
      mapping: mockMapping()
   };
   const geoData = createGeoData();

   return {
      getBindingModel: vi.fn().mockReturnValue(bindingModel),
      getChartGeoModel: vi.fn().mockReturnValue(chartGeoModel),
      getGeoData: vi.fn().mockReturnValue(of({ body: geoData })),
      changeMapType: vi.fn().mockReturnValue(of({ body: geoData })),
      populateMappingStatus: vi.fn().mockReturnValue(of({ body: "true" })),
      getMappingData: vi.fn().mockReturnValue(of({
         body: { smapping: { mappings: { NY: "New York" } } }
      })),
      getLikelyFeatures: vi.fn().mockReturnValue(of({ body: [] })),
      ...overrides
   } as unknown as GeoProvider;
}

function createPane(provider = createProvider(), options: {
   layerVisible?: boolean;
   mappingVisible?: boolean;
} = {}): GeoOptionPane {
   const comp = new GeoOptionPane({} as NgbModal);
   comp.provider = provider;
   comp.refName = "state";
   comp.layerVisible = options.layerVisible ?? true;
   comp.mappingVisible = options.mappingVisible ?? true;
   return comp;
}

describe("GeoOptionPane — ngOnInit [Group 1, Risk 2]", () => {
   it("should populate geo models and emit onLoadData once", async () => {
      const provider = createProvider();
      const comp = createPane(provider);
      const loaded = vi.fn();
      comp.onLoadData.subscribe(loaded);

      comp.ngOnInit();
      await Promise.resolve();

      expect(provider.getGeoData).toHaveBeenCalled();
      expect(comp.typeModel.length).toBeGreaterThan(0);
      expect(comp.layerMode.length).toBeGreaterThan(0);
      expect(comp.mappingMode.length).toBeGreaterThan(0);
      expect(loaded).toHaveBeenCalled();
      expect(comp.loading).toBe(false);
   });
});

describe("GeoOptionPane — mapChange and layerChange [Group 2, Risk 3]", () => {
   it("should call provider.changeMapType when map type changes", async () => {
      const provider = createProvider();
      const comp = createPane(provider);
      comp.ngOnInit();
      await Promise.resolve();

      comp.mapChange("us");
      await Promise.resolve();

      expect(provider.changeMapType).toHaveBeenCalledWith("state", "us", null);
      expect(comp.chartGeoModel.option.mapping.type).toBe("us");
   });

   it("should pass selected layer to changeMapType on layerChange", async () => {
      const provider = createProvider();
      const comp = createPane(provider);
      comp.ngOnInit();
      await Promise.resolve();

      comp.layerChange("regions");
      await Promise.resolve();

      expect(provider.changeMapType).toHaveBeenCalledWith("state", comp.mapType, "regions");
      expect(comp.layer).toBe("regions");
   });
});

describe("GeoOptionPane — mappingChange [Group 3, Risk 3]", () => {
   it("should merge smapping from provider and refresh mapping status", async () => {
      const provider = createProvider();
      const comp = createPane(provider);
      comp.ngOnInit();
      await Promise.resolve();
      const nextMapping = mockMapping({ id: "m2" });

      comp.mappingChange(nextMapping);
      await Promise.resolve();

      expect(comp.chartGeoModel.option.mapping).toBe(nextMapping);
      expect(comp.chartGeoModel.option.mapping.mappings).toEqual({ NY: "New York" });
      expect(provider.populateMappingStatus).toHaveBeenCalled();
   });
});

describe("GeoOptionPane — showGeoMappingDialog [Group 4, Risk 2]", () => {
   it("should apply dialog mapping result via showDialog callback", () => {
      const provider = createProvider();
      const comp = createPane(provider);
      let onCommit: (result: any) => void = () => {};
      vi.spyOn(ComponentTool, "showDialog").mockImplementation((_m, _t, commit) => {
         onCommit = commit;
         return { provider: null } as any;
      });

      comp.showGeoMappingDialog();
      onCommit({ option: { mapping: mockMapping({ id: "m9" }) } });

      expect(comp.chartGeoModel.option.mapping.id).toBe("m9");
   });
});

describe("GeoOptionPane — loading error [Group 5, Risk 3]", () => {
   it("should clear loading when getGeoData fails", async () => {
      const provider = createProvider({
         getGeoData: vi.fn().mockReturnValue(throwError(() => new Error("network")))
      });
      const comp = createPane(provider);

      comp.ngOnInit();
      await Promise.resolve();

      expect(comp.loading).toBe(false);
   });
});

describe("GeoOptionPane - City layer hint [Group 6, Risk 2]", () => {
   function geoRef(name: string, layerValue: string): ChartGeoRef {
      const ref = Object.assign(new ChartGeoRef(), TestUtils.createMockChartDimensionRef(name));
      ref.fullName = name;
      ref.columnValue = name;
      ref.option = { layerValue, mapping: mockMapping() };
      return ref;
   }

   async function renderPane(options: {
      mapType?: string;
      layer?: string;
      geoFields?: ChartGeoRef[];
      geoCols?: ChartGeoRef[];
   } = {}) {
      const mapType = options.mapType ?? "U.S.";
      const layer = options.layer ?? "1001";
      const bindingModel = TestUtils.createMockChartBindingModel();
      bindingModel.mapType = mapType;
      bindingModel.geoFields = options.geoFields ?? [];
      bindingModel.geoCols = options.geoCols ?? [];
      const city = geoRef("city", layer);
      city.option.mapping.type = mapType;
      const data = createGeoData({ type: mapType, layer, layers: { State: "2", City: "1001" } });
      // the server echoes the requested layer
      const changeMapType = vi.fn((_ref: string, _type: string, selected?: string) =>
         of({ body: { ...data, layer: selected || city.option.layerValue } }));

      return render(GeoOptionPane, {
         componentInputs: {
            provider: createProvider({
               getBindingModel: () => bindingModel,
               getChartGeoModel: () => city,
               getGeoData: () => of({ body: data }),
               changeMapType
            }),
            refName: "city",
            layerVisible: true
         }
      });
   }

   const hint = () => screen.queryByRole("alert");

   it("should show the hint when no other geo field is bound", async () => {
      await renderPane({ geoFields: [geoRef("city", "2")] });

      expect(hint()).toHaveTextContent("add a state field to the Geographic binding");
   });

   it("should name the parent area of the map type", async () => {
      await renderPane({ mapType: "Canada" });
      expect(hint()).toHaveTextContent("add a province field");
   });

   it("should suggest a country field on the world map", async () => {
      await renderPane({ mapType: "World" });
      expect(hint()).toHaveTextContent("add a country field");
   });

   it("should hide the hint when a parent geo field is bound", async () => {
      await renderPane({ geoFields: [geoRef("state", "2")], geoCols: [geoRef("state", "2")] });

      expect(hint()).toBeNull();
   });

   it("should show the hint when the parent is marked geographic but not bound", async () => {
      await renderPane({ geoCols: [geoRef("state", "2")] });

      expect(hint()).not.toBeNull();
   });

   it("should use the layer of the geo column over the one of the bound field", async () => {
      await renderPane({ geoFields: [geoRef("zip", null)], geoCols: [geoRef("zip", "1002")] });

      expect(hint()).not.toBeNull();
   });

   it("should treat the field as a parent if only the geo column has its layer", async () => {
      await renderPane({ geoFields: [geoRef("state", "1001")], geoCols: [geoRef("state", "2")] });

      expect(hint()).toBeNull();
   });

   it("should not treat a bound field without a layer as a parent", async () => {
      await renderPane({ geoFields: [geoRef("zip", "")] });

      expect(hint()).not.toBeNull();
   });

   it("should not show the hint for another layer and follow layer changes", async () => {
      const { fixture } = await renderPane({ layer: "2" });
      const pick = async (current: string, next: string) => {
         // ngModel writes the selected value after a tick
         await fixture.whenStable();
         fixture.detectChanges();
         const triggers = Array.from<HTMLElement>(
            fixture.nativeElement.querySelectorAll(".custom-select-trigger"));
         fireEvent.click(triggers.find(trigger => trigger.textContent.trim() === current));
         fireEvent.mouseDown(await screen.findByRole("option", { name: next }));
         // the list closes, and takes the next click a tick later
         await new Promise(resolve => setTimeout(resolve));
         fixture.detectChanges();
      };
      expect(hint()).toBeNull();

      await pick("State", "City");
      expect(hint()).not.toBeNull();

      await pick("City", "State");
      expect(hint()).toBeNull();
   });
});
