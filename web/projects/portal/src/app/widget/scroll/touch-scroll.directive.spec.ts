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
import { ElementRef } from "@angular/core";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TouchScrollDirective } from "./touch-scroll.directive";

function touch(x: number, y: number): any {
   return { touches: [{ pageX: x, pageY: y }] };
}

describe("TouchScrollDirective", () => {
   let elem: HTMLElement;
   let dir: TouchScrollDirective;
   let frames: FrameRequestCallback[];
   let v: number[];
   let h: number[];

   beforeEach(() => {
      frames = [];
      vi.stubGlobal("requestAnimationFrame", (cb: FrameRequestCallback) => frames.push(cb));
      vi.stubGlobal("cancelAnimationFrame", (id: number) => frames[id - 1] = () => {});
      elem = document.createElement("div");
      dir = new TouchScrollDirective(new ElementRef(elem));
      dir.vScroll.subscribe((d) => v.push(d));
      dir.hScroll.subscribe((d) => h.push(d));
      v = [];
      h = [];
      dir.ngAfterViewInit();
   });

   afterEach(() => vi.unstubAllGlobals());

   const runFrames = () => frames.splice(0).forEach((cb) => cb(0));

   it("applies several touchmoves as one update per frame", () => {
      dir.touchStart(touch(0, 0));
      dir.touchMove(touch(0, 5));
      dir.touchMove(touch(0, 12));
      expect(v).toEqual([]);
      expect(frames.length).toBe(1);
      runFrames();
      expect(v).toEqual([12]);
   });

   it("does not emit the axis that did not move", () => {
      dir.touchStart(touch(0, 0));
      dir.touchMove(touch(0, 10));
      runFrames();
      expect(v).toEqual([10]);
      expect(h).toEqual([]);
   });

   it("emits both axes for a diagonal move", () => {
      dir.touchStart(touch(0, 0));
      dir.touchMove(touch(-4, 6));
      runFrames();
      expect(h).toEqual([-4]);
      expect(v).toEqual([6]);
   });

   it("flushes the pending movement on touchend", () => {
      dir.touchStart(touch(0, 0));
      dir.touchMove(touch(0, 9));
      dir.touchEnd(touch(0, 9));
      expect(v).toEqual([9]);
      runFrames();
      expect(v).toEqual([9]);
   });

   it("ignores touches while disabled", () => {
      dir.touchScrollEnabled = false;
      dir.touchStart(touch(0, 0));
      elem.dispatchEvent(new Event("touchmove"));
      expect(frames.length).toBe(0);
   });
});
