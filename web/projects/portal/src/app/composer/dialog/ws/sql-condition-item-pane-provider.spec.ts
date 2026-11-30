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

import { Condition } from "../../../common/data/condition/condition";
import { ConditionOperation } from "../../../common/data/condition/condition-operation";
import { SQLConditionItemPaneProvider } from "./sql-condition-item-pane-provider";

describe("SQLConditionItemPaneProvider", () => {
   // Bug #82270: the SQL query dialog keeps the value as typed, so a text operator on a
   // number column stays available there
   it("offers starting with, contains and like on a number column", () => {
      const provider = new SQLConditionItemPaneProvider({} as any);

      for(let type of ["integer", "double", "long", "float"]) {
         const condition = <Condition> {
            field: {attribute: "col", dataType: type},
            operation: ConditionOperation.EQUAL_TO, values: []
         };
         const ops = provider.getConditionOperations(condition);
         expect(ops).toContain(ConditionOperation.STARTING_WITH);
         expect(ops).toContain(ConditionOperation.CONTAINS);
         expect(ops).toContain(ConditionOperation.LIKE);
      }
   });
});
