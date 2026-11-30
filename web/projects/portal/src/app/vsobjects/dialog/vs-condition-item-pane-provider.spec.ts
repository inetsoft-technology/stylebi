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

import { Condition } from "../../common/data/condition/condition";
import { ConditionOperation } from "../../common/data/condition/condition-operation";
import { ExpressionType } from "../../common/data/condition/expression-type";
import { VSConditionItemPaneProvider } from "./vs-condition-item-pane-provider";

describe("VSConditionItemPaneProvider", () => {
   // Bug #81532: a highlight condition value must not offer the SQL expression type.
   const types = (isHighlight: boolean) => {
      const provider = new VSConditionItemPaneProvider(
         {} as any, "rt1", "Table1", "Table1", [], isHighlight, []);
      const condition = <Condition> {operation: ConditionOperation.EQUAL_TO, values: []};
      return provider.getExpressionTypes(condition);
   };

   it("offers only the JS expression type for a highlight", () => {
      expect(types(true)).toEqual([ExpressionType.JS]);
   });

   it("keeps both expression types for a non-highlight condition", () => {
      expect(types(false)).toEqual([ExpressionType.JS, ExpressionType.SQL]);
   });

   // Bug #82270: the value of a text operator on a number column is converted to the column
   // type and pushed to SQL, so the operators are not offered there. A highlight is evaluated
   // in memory.
   describe("text operators", () => {
      const textOps = [ConditionOperation.STARTING_WITH, ConditionOperation.CONTAINS,
                       ConditionOperation.LIKE];
      const operations = (dataType: string, isHighlight: boolean) => {
         const provider = new VSConditionItemPaneProvider(
            {} as any, "rt1", "Table1", "Table1", [], isHighlight, []);
         const condition = <Condition> {
            field: {attribute: "col", dataType: dataType},
            operation: ConditionOperation.EQUAL_TO, values: []
         };
         return provider.getConditionOperations(condition);
      };

      it("does not offer them on a number column", () => {
         for(let type of ["integer", "double", "long", "float", "short", "byte"]) {
            const ops = operations(type, false);
            expect(ops).toContain(ConditionOperation.EQUAL_TO);
            expect(ops.filter(op => textOps.includes(op))).toEqual([]);
         }
      });

      it("keeps them on a string column", () => {
         const ops = operations("string", false);
         expect(textOps.every(op => ops.includes(op))).toBe(true);
      });

      it("keeps them on a number column of a highlight", () => {
         const ops = operations("double", true);
         expect(textOps.every(op => ops.includes(op))).toBe(true);
      });
   });
});
