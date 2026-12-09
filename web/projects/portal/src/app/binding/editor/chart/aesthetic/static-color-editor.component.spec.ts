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
import { readFileSync } from "fs";
import { join } from "path";
import { TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { StaticColorEditor } from "./static-color-editor.component";

/**
 * The disabled swatch takes the dark shell's disabled fill (V10); in light the token is undefined,
 * so the var() falls back to the #c0c0c0 used before.
 */
describe("StaticColorEditor swatchColor", () => {
   it("returns the colour when enabled", () => {
      const editor = new StaticColorEditor();
      editor.color = "#ff0000";
      editor.isDisabled = false;
      expect(editor.swatchColor).toBe("#ff0000");
   });

   it("returns the disabled fill token, falling back to #c0c0c0, when disabled", () => {
      const editor = new StaticColorEditor();
      editor.color = "#ff0000";
      editor.isDisabled = true;
      expect(editor.swatchColor).toBe("var(--inet-dark-disabled-primary-bg, #c0c0c0)");
   });

   it("binds the swatch fill and the tint icon through the getter", () => {
      const html = readFileSync(join(__dirname, "static-color-editor.component.html"), "utf-8")
         .replace(/\r\n/g, "\n");
      expect(html).toContain(`[ngStyle]="{'background': swatchColor}"`);
      expect(html).toContain(`[ngStyle]="{'color': swatchColor}"`);
      expect(html).not.toContain("'#c0c0c0'");
      expect(html).toContain(`[class.sce-flat]="noArrow"`);
      expect(html).toContain("@if (!noArrow)");
   });
});

/**
 * V10's dark value is the token at full opacity: [disabled]="isDisabled" binds FixedDropdownDirective's
 * own disabled input, not the button's property, so the button is never :disabled and takes no
 * $btn-disabled-opacity. If this changes, recompute V10 in shell-dark-binding-colours.spec.ts.
 */
describe("StaticColorEditor disabled binding (V10)", () => {
   afterEach(() => TestBed.resetTestingModule());

   it("disables the dropdown directive, not the button element", () => {
      const fixture = TestBed.createComponent(StaticColorEditor);
      fixture.componentRef.setInput("color", "#ff0000");
      fixture.componentRef.setInput("isDisabled", true);
      fixture.detectChanges();

      const button = fixture.debugElement.query(By.css("button.dropdown-toggle"));
      expect((button.nativeElement as HTMLButtonElement).disabled, "the button is not :disabled").toBe(false);
      expect(button.injector.get(FixedDropdownDirective).disabled, "the directive refuses to open").toBe(true);
   });
});
