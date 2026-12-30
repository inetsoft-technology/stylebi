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
import { ChartBindingModel } from "../data/chart/chart-binding-model";
import { ChartGeoRef } from "../data/chart/chart-geo-ref";
import { GeographicOptionInfo } from "../data/chart/geographic-option-info";

// layer ids, see mapdata.xml
export const CITY_LAYER = 1001;

export type CityParentType = "state" | "province" | "country";

/**
 * The geographic option a bound geo field is drawn with. It is the option of the geographic
 * column, the copy on the bound field may be stale or unset.
 */
export function getEffectiveGeoOption(bindingModel: ChartBindingModel,
                                      field: ChartGeoRef): GeographicOptionInfo
{
   const geoCols = (bindingModel.geoCols || []) as ChartGeoRef[];
   const col = geoCols.find((c) => c.name === field.name);
   return col?.option ?? field.option;
}

/**
 * Check if a bound geo field can act as the parent of a city field, i.e. it is on a lower layer.
 *
 * @param excludeName the name of the city field itself, if it is not identified by its layer.
 */
export function hasParentGeoField(bindingModel: ChartBindingModel, excludeName?: string): boolean {
   return ((bindingModel.geoFields || []) as ChartGeoRef[]).some((field) => {
      if(excludeName !== undefined &&
         [field.fullName, field.name, field.columnValue].includes(excludeName))
      {
         return false;
      }

      const layer = getEffectiveGeoOption(bindingModel, field)?.layerValue;

      if(layer == null || layer === "") {
         return false;
      }

      // a variable or expression layer is unknown here, don't warn about it
      return isNaN(Number(layer)) || Number(layer) < CITY_LAYER;
   });
}

/**
 * The kind of parent area to suggest for the cities of a map.
 */
export function getCityParentType(mapType: string): CityParentType {
   switch(mapType) {
   case "U.S.":
      return "state";
   case "Canada":
   case "Mexico":
      return "province";
   default:
      return "country";
   }
}

/**
 * The kind of parent area to suggest when a bound geo field is on the City layer and no other
 * one can act as its parent, so city names are matched alone. Null if no hint is needed.
 */
export function getMissingCityParent(bindingModel: ChartBindingModel): CityParentType {
   const city = ((bindingModel.geoFields || []) as ChartGeoRef[]).find(
      (field) => Number(getEffectiveGeoOption(bindingModel, field)?.layerValue) === CITY_LAYER);

   if(!city || hasParentGeoField(bindingModel)) {
      return null;
   }

   // right after a chart type switch only the column has the mapping, the map type of the
   // chart is still the default
   const col = ((bindingModel.geoCols || []) as ChartGeoRef[]).find((c) => c.name === city.name);
   return getCityParentType(
      col?.option?.mapping?.type ?? city.option?.mapping?.type ?? bindingModel.mapType);
}
