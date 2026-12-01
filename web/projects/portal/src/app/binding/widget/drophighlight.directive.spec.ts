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
import "@angular/compiler";
import { ElementRef } from "@angular/core";
import { DropHighlightDirective } from "./drophighlight.directive";

const ACTIVE_BORDER = "2px solid var(--inet-composer-overlay-stroke, #66DD66)";
const ACTIVE_SHADOW = "0 0 0 2px var(--inet-composer-overlay-halo)";

describe("DropHighlightDirective", () => {
   let elem: HTMLElement;
   let detectChanges: ReturnType<typeof vi.fn>;
   let directive: DropHighlightDirective;

   function create(initialStyle: string = ""): void {
      elem = document.createElement("div");

      if(initialStyle) {
         elem.setAttribute("style", initialStyle);
      }

      detectChanges = vi.fn();
      const zone: any = { runOutsideAngular: (fn: () => any) => fn() };
      directive = new DropHighlightDirective(
         new ElementRef(elem), { detectChanges } as any, zone);
      directive.ngAfterViewInit();
   }

   function dragOver(): void {
      elem.dispatchEvent(new Event("dragover"));
   }

   it("activeBorderUsesTheOverlayStrokeWithTodaysFallback", () => {
      create();
      dragOver();
      expect(elem.style.border).toBe(ACTIVE_BORDER);
      expect(elem.getAttribute("style")).toContain(ACTIVE_BORDER);
   });

   it("activeHaloHasNoFallback", () => {
      create();
      dragOver();
      expect(elem.style.boxShadow).toBe(ACTIVE_SHADOW);
      expect(elem.getAttribute("style")).toContain(ACTIVE_SHADOW);

      create();
      directive.disabled = true;
      dragOver();
      expect(elem.style.border + "|" + elem.style.boxShadow,
         "disabled pane: no border, no shadow").toBe("2px solid transparent|");
      expect(elem.getAttribute("style")).not.toContain("box-shadow");
      expect(elem.getAttribute("style")).not.toContain("--inet-composer-overlay");
   });

   it("leaveRestoresBorderAndShadow", () => {
      create("border: 1px solid red; box-shadow: 1px 1px 2px blue");
      const border = elem.style.border;
      const shadow = elem.style.boxShadow;
      expect(shadow).not.toBe("");

      dragOver();
      expect(elem.style.border).toBe(ACTIVE_BORDER);
      expect(elem.style.boxShadow).toBe(ACTIVE_SHADOW);

      directive.dragLeave(null);
      expect(elem.style.border).toBe(border);
      expect(elem.style.boxShadow).toBe(shadow);

      dragOver();
      expect(elem.style.boxShadow).toBe(ACTIVE_SHADOW);
      directive.drop({ preventDefault: () => {} } as any);
      expect(elem.style.border).toBe(border);
      expect(elem.style.boxShadow).toBe(shadow);
   });

   it("noDetectChangesStormOnRepeatedDragover", () => {
      create();

      dragOver();
      expect(elem.style.border).toBe(ACTIVE_BORDER);

      // model a browser: it reads a var() shorthand back in a normalised form
      Object.defineProperty(elem.style, "border", {
         configurable: true,
         get: () => "2px solid var(--inet-composer-overlay-stroke,#66DD66)",
         set: () => {}
      });

      for(let i = 0; i < 4; i++) {
         dragOver();
      }

      expect(detectChanges).toHaveBeenCalledTimes(1);

      delete (elem.style as any).border;
      directive.dragLeave(null);
      dragOver();
      expect(detectChanges).toHaveBeenCalledTimes(2);
   });
});
