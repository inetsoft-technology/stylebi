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
 * NumberValueEditor - bug #82378: a whole number above 2^53 must not be rounded by
 * reading the number input as a JS number.
 */
import { XSchema } from "../../common/data/xschema";
import { NumberValueEditor } from "./number-value-editor.component";

describe("NumberValueEditor", () => {
   it("keeps a whole number above 2^53 as text for double and long", () => {
      expect(NumberValueEditor.parseInput("9007199254740995", XSchema.DOUBLE))
         .toBe("9007199254740995");
      expect(NumberValueEditor.parseInput("9007199254740995", XSchema.LONG))
         .toBe("9007199254740995");
      expect(NumberValueEditor.parseInput("-9223372036854775808", XSchema.LONG))
         .toBe("-9223372036854775808");
      expect(NumberValueEditor.parseInput("1152921504606846976", XSchema.DOUBLE))
         .toBe("1152921504606846976");
   });

   it("reads small, fractional and non double/long values as numbers", () => {
      expect(NumberValueEditor.parseInput("42", XSchema.DOUBLE)).toBe(42);
      expect(NumberValueEditor.parseInput("9007199254740991", XSchema.LONG))
         .toBe(9007199254740991);
      expect(NumberValueEditor.parseInput("1.5", XSchema.DOUBLE)).toBe(1.5);
      expect(NumberValueEditor.parseInput("9007199254740995", XSchema.INTEGER))
         .toBe(9007199254740996);
      expect(NumberValueEditor.parseInput("9007199254740995", undefined))
         .toBe(9007199254740996);
   });

   it("reads empty text as null", () => {
      expect(NumberValueEditor.parseInput("", XSchema.DOUBLE)).toBeNull();
   });
});
