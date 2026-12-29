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
import {
   TYPE_PHYSICAL_GRAPH_CONNECTION_COLOR,
   TYPE_PHYSICAL_GRAPH_WEAK_CONNECTION
} from "../../portal/data/model/datasources/database/physical-model/jsplumb-physical-graph.config";

const HIGHLIGHT_COLOR = "#ed711c";
const CYCLE_COLOR = "red";

export class JSPlumbUtil {
   /**
    * Mark a connection with its join state, so a diagram can style it in CSS. Derived from the
    * type and data the make*JoinConnection methods build.
    */
   static setJoinStateClasses(connection: any, style: {type: string, data?: any}): void {
      const states = {
         "physical-graph-connection--highlight": style.data?.color === HIGHLIGHT_COLOR,
         "physical-graph-connection--cycle": style.data?.color === CYCLE_COLOR,
         "physical-graph-connection--weak":
            style.type.split(" ").includes(TYPE_PHYSICAL_GRAPH_WEAK_CONNECTION)
      };

      for(const name of Object.keys(states)) {
         if(states[name]) {
            connection?.addClass?.(name);
         }
         else {
            connection?.removeClass?.(name);
         }
      }
   }

   /**
    * Make thumbnail connection style of weak join
    */
   static makeWeakJoinConnection(connection: any): void {
      connection.type += ` ${TYPE_PHYSICAL_GRAPH_WEAK_CONNECTION}`;
   }

   /**
    * Make thumbnail connection style of cycle join
    */
   static makeCycleJoinConnection(connection: any): void {
      connection.type += ` ${TYPE_PHYSICAL_GRAPH_CONNECTION_COLOR}`;
      connection["data"] = {
         color: CYCLE_COLOR
      };
   }

   /**
    * Make thumbnail connection style of highlight join
    */
   static makeHighlightJoinConnection(connection: any): void {
      connection.type += ` ${TYPE_PHYSICAL_GRAPH_CONNECTION_COLOR}`;
      connection["data"] = {
         color: HIGHLIGHT_COLOR
      };
   }
}