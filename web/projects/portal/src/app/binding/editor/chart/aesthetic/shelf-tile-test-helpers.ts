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

/**
 * Helpers of the shelf summary tile specs (Bug #83489): measure fixtures, the catalog formatter
 * spy, hover and key helpers, and the hygiene hooks. The hooks are registered by a function the
 * spec calls, not at the top level of this module: a module is evaluated once per worker, so a
 * top-level hook would only reach the first spec file that imports it.
 */
import { Tool } from "../../../../../../../shared/util/tool";
import {
   StaticColorModel,
   StaticLineModel,
   StaticShapeModel,
   StaticTextureModel
} from "../../../../common/data/visual-frame-model";
import { TestUtils } from "../../../../common/test/test-utils";

let matchesDescriptor: PropertyDescriptor;

/**
 * Registers the hooks every tile spec needs: the Modern look on the body, jsdom's missing
 * :focus-visible, no tooltip, dropdown or timer left behind, every global put back.
 */
export function installTileHygiene(): void {
   beforeEach(() => {
      document.body.classList.add("viz-shell");
      matchesDescriptor = Object.getOwnPropertyDescriptor(Element.prototype, "matches");
      const original = matchesDescriptor.value;
      // jsdom has no :focus-visible: a focus given by the test counts as a keyboard focus
      Object.defineProperty(Element.prototype, "matches", {
         configurable: true,
         writable: true,
         value: function(this: Element, selector: string) {
            return selector === ":focus-visible" ? true : original.call(this, selector);
         }
      });
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      Object.defineProperty(Element.prototype, "matches", matchesDescriptor);
      document.body.classList.remove("viz-shell");
      document.querySelectorAll("w-tooltip, fixed-dropdown").forEach(e => e.remove());
   });
}

/**
 * Replaces the catalog formatter by one that joins its arguments, so the strings built through it
 * can be read. In vitest the markers are not translated.
 */
export function spyFormat() {
   return vi.spyOn(Tool, "formatCatalogString")
      .mockImplementation((format: string, args: any[]) => format + "[" + args.join("|") + "]");
}

export type MeasureKind = "color" | "shape" | "texture" | "line";

/**
 * A y-axis of n measures named Sum(m1)..Sum(mn), each with a static frame of the kind. The chart
 * type is the one whose Shape shelf shows that kind of frame.
 */
export function measures(n: number, kind: MeasureKind = "color", names?: string[]) {
   const refs: any[] = [];

   for(let i = 1; i <= n; i++) {
      const name = names ? names[i - 1] : "Sum(m" + i + ")";
      const aggr: any = TestUtils.createMockChartAggregateRef(name);
      aggr.view = name;
      aggr.fullName = name;

      if(kind === "color") {
         aggr.colorFrame = Object.assign(new StaticColorModel(), { color: i % 2 ? "#0490ff" : "#ff5a35" });
      }
      else if(kind === "shape") {
         aggr.shapeFrame = Object.assign(new StaticShapeModel(), { shape: i % 2 ? "8" : "9" });
      }
      else if(kind === "texture") {
         aggr.textureFrame = Object.assign(new StaticTextureModel(), { texture: -1 });
      }
      else {
         aggr.lineFrame = Object.assign(new StaticLineModel(), { line: 1 });
      }

      refs.push(aggr);
   }

   return refs;
}

/** Dispatches what a pointer does on entering the element and moving once inside it. */
export function hover(el: Element): void {
   el.dispatchEvent(new MouseEvent("mouseenter"));
   el.dispatchEvent(new MouseEvent("mousemove", { bubbles: true, clientX: 10, clientY: 10 }));
}

export function unhover(el: Element): void {
   el.dispatchEvent(new MouseEvent("mouseleave"));
}

export function key(el: Element, type: "keydown" | "keyup", k: string, init: KeyboardEventInit = {}): KeyboardEvent {
   const e = new KeyboardEvent(type, { key: k, bubbles: true, cancelable: true, ...init });
   el.dispatchEvent(e);
   return e;
}

/** A press of Enter or Space on the element: keydown, then keyup. */
export function press(el: Element, k: string): void {
   key(el, "keydown", k);
   key(el, "keyup", k);
}

export function tooltip(): HTMLElement {
   return document.querySelector(".shelf-tip");
}

export function tipRows(): string[] {
   return Array.from(document.querySelectorAll(".shelf-tip__row"))
      .map(r => r.textContent.trim());
}
