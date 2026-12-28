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

import { ViewsheetClientService } from "../common/viewsheet-client";
import { VSChartBrushEvent, VSChartZoomEvent } from "./event/vs-chart-event";
import { VSChartModel } from "./model/vs-chart-model";
import { VSObjectModel } from "./model/vs-object-model";

/**
 * One interaction state active on a component, as the server lists it in
 * VSObjectModel.activeStates.
 */
export interface ActiveStateModel {
   /** drill, level, brush, zoom or exclude */
   kind: string;
   /** the values the state holds, e.g. "Year = 2023" */
   text: string;
   /** "dashboard" when other components share the state, "chart" for the one it is on */
   scope: string;
   /** the chart whose gesture caused it; absent for a drill filter */
   source?: string;
   /** true when the state was set on this component, false when it reaches it from another */
   own?: boolean;
}

export const CLEAR_INTERACTIONS_URI = "/events/vs/clear-interactions";
const BRUSH_URI = "/events/vschart/brush";
const ZOOM_URI = "/events/vschart/zoom";

/**
 * The states of one component, or of the whole dashboard with each state counted once: a brush
 * or drill filter is listed on every component it reaches but is a single state.
 */
export function distinctStates(objects: VSObjectModel[]): ActiveStateModel[] {
   const seen = new Set<string>();
   const result: ActiveStateModel[] = [];

   for(const object of objects || []) {
      for(const state of object?.activeStates || []) {
         const key = stateKey(state);

         if(!seen.has(key)) {
            seen.add(key);
            result.push(state);
         }
      }
   }

   return result;
}

/**
 * Zoom and exclusion are cleared by one event, so they are one entry per chart; a drill filter is
 * one for the dashboard; a brush is one per brushing chart.
 */
function stateKey(state: ActiveStateModel): string {
   switch(state.kind) {
   case "drill":
   case "level":
      // a drill and the level it moved the component to are cleared together
      return "drill";
   case "zoom":
   case "exclude":
      return "zoom:" + state.source;
   default:
      return state.kind + ":" + state.source;
   }
}

/**
 * The states the dashboard's Clear filters pill counts and clears: those that reach other
 * components (a drill filter or its level, a brush). A chart's own zoom or exclusion stays in that
 * chart and is cleared from its own marker, so it is not counted here.
 */
export function dashboardStates(objects: VSObjectModel[]): ActiveStateModel[] {
   return distinctStates(objects).filter(state => state.scope === "dashboard");
}

/**
 * Returns what the state describes to its authored state: the shared drill filter, a brush, or a
 * chart's zoom and exclusion. Selection lists and parameters are never touched.
 */
export function clearState(client: ViewsheetClientService, objects: VSObjectModel[],
                           state: ActiveStateModel): void
{
   if(state.kind === "drill" || state.kind === "level") {
      client.sendEvent(CLEAR_INTERACTIONS_URI, { kind: "drill" });
      return;
   }

   // a chart inside an embedded viewsheet ("Viewsheet1.Chart1") is not in the viewer's own list,
   // and the events only need its name
   const chart = <VSChartModel> ((objects || []).find(o => o.absoluteName === state.source) ||
      (state.source?.includes(".") ? {absoluteName: state.source} : null));

   if(!chart) {
      return;
   }

   if(state.kind === "brush") {
      client.sendEvent(BRUSH_URI, new VSChartBrushEvent(chart, null, false));
   }
   else {
      client.sendEvent(ZOOM_URI, new VSChartZoomEvent(chart, null, false, false));
   }
}

/**
 * Clears every given state, each once. States reached through several components are sent only
 * once, and zoom with exclusion for one chart is one event.
 */
export function clearStates(client: ViewsheetClientService, objects: VSObjectModel[],
                            states: ActiveStateModel[]): void
{
   const sent = new Set<string>();

   for(const state of states || []) {
      const key = stateKey(state);

      if(!sent.has(key)) {
         sent.add(key);
         clearState(client, objects, state);
      }
   }
}

/**
 * The marker's one-line text, and the popover row label, for a state kind.
 */
export function stateLabel(state: ActiveStateModel): string {
   switch(state.kind) {
   case "drill":
      return "_#(js:Drill filter)";
   case "level":
      return "_#(js:Drill level)";
   case "brush":
      return "_#(js:Brush)";
   case "zoom":
      return "_#(js:Zoomed to)";
   default:
      return "_#(js:Excluded)";
   }
}
