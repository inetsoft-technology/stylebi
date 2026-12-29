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

import { TYPE_PHYSICAL_GRAPH_WEAK_CONNECTION }
   from "../../portal/data/model/datasources/database/physical-model/jsplumb-physical-graph.config";
import { JSPlumbUtil } from "./jsplumb-util";

// #85747: the modern join lines are styled from these classes
describe("JSPlumbUtil.setJoinStateClasses (#85747)", () => {
   function classesFor(type: string, color?: string): string[] {
      const classes = new Set(["physical-graph-connection--highlight"]);
      JSPlumbUtil.setJoinStateClasses({
         addClass: (name: string) => classes.add(name),
         removeClass: (name: string) => classes.delete(name)
      }, { type, data: color ? { color } : undefined });
      return Array.from(classes).sort();
   }

   it("[6] a plain join has no state class, and a stale one is removed", () => {
      expect(classesFor("plain")).toEqual([]);
   });

   it("[6, 13] marks highlighted and cycle joins from their colour", () => {
      expect(classesFor("plain", "#ed711c")).toEqual(["physical-graph-connection--highlight"]);
      expect(classesFor("plain", "red")).toEqual(["physical-graph-connection--cycle"]);
   });

   it("[13] keeps weak alongside the colour state", () => {
      expect(classesFor(`plain ${TYPE_PHYSICAL_GRAPH_WEAK_CONNECTION}`, "red"))
         .toEqual(["physical-graph-connection--cycle", "physical-graph-connection--weak"]);
   });
});
