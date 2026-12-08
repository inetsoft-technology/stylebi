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
import { ComponentFixture, TestBed } from "@angular/core/testing";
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

   describe("DOM wiring", () => {
      let fixture: ComponentFixture<NumberValueEditor>;
      let input: HTMLInputElement;

      function create(value: number | string): void {
         TestBed.configureTestingModule({ imports: [NumberValueEditor] });
         fixture = TestBed.createComponent(NumberValueEditor);
         fixture.componentRef.setInput("type", XSchema.DOUBLE);
         fixture.componentRef.setInput("value", value);
         fixture.detectChanges();
         input = fixture.nativeElement.querySelector("input");
      }

      // Mimic a parent that binds the emitted value back through [(value)].
      function type(text: string): void {
         input.value = text;
         input.dispatchEvent(new Event("input"));
         fixture.componentRef.setInput("value", fixture.componentInstance.value);
         fixture.detectChanges();
      }

      it("shows the initial value", () => {
         create(5);
         expect(input.value).toBe("5");
      });

      it("does not wipe intermediate text typed over a filled field", () => {
         create(5);
         // a number input reports unparsable text such as "-" as "", like a browser does
         input.value = "-";
         input.dispatchEvent(new Event("input"));
         fixture.componentRef.setInput("value", fixture.componentInstance.value);
         fixture.detectChanges();
         expect(fixture.componentInstance.value).toBeNull();
         expect(input.value).toBe("");
      });

      it("keeps typed text when the emitted value is echoed back", () => {
         create(5);
         type("12");
         expect(input.value).toBe("12");
         expect(fixture.componentInstance.value).toBe(12);
      });

      it("writes a value that changes from outside", () => {
         create(5);
         fixture.componentRef.setInput("value", 7);
         fixture.detectChanges();
         expect(input.value).toBe("7");
      });
   });
});
