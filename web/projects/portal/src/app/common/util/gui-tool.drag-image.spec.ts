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
import { GuiTool } from "./gui-tool";

// Bug #79407 (hardening): drag image labels are names, never markup.
describe("GuiTool.createDragImage", () => {
   beforeEach(() => document.querySelectorAll(".show-drag-field").forEach(e => e.remove()));
   afterEach(() => vi.restoreAllMocks());
   afterEach(() => {
      document.querySelectorAll(".show-drag-field").forEach(e => e.remove());
   });

   it("should render labels as text with br separators and not parse markup", () => {
      vi.spyOn(GuiTool, "isSafari").mockReturnValue(false);
      const elem = GuiTool.createDragImage(["a<img src=x onerror=alert(1)>", "b"]);

      expect(elem.querySelector("img")).toBeNull();
      expect(elem.querySelectorAll("br").length).toBe(1);
      expect(elem.textContent).toBe("a<img src=x onerror=alert(1)>b");
   });

   it("should render a createDragLabel node as an icon and a text name", () => {
      vi.spyOn(GuiTool, "isSafari").mockReturnValue(false);
      const elem = GuiTool.createDragImage([
         GuiTool.createDragLabel("worksheet-icon", "<b>My</b> Ws"),
         GuiTool.createDragLabel("folder-icon", "F")]);

      expect(elem.querySelectorAll("span.worksheet-icon").length).toBe(1);
      expect(elem.querySelectorAll("span.folder-icon").length).toBe(1);
      expect(elem.querySelector("label").textContent).toBe("<b>My</b> Ws");
      expect(elem.querySelector("b")).toBeNull();
      expect(elem.textContent).toBe("<b>My</b> WsF");
   });

   it("should replace previous content when the drag image element is reused", () => {
      vi.spyOn(GuiTool, "isSafari").mockReturnValue(false);
      GuiTool.createDragImage(["one", "two"]);
      const elem = GuiTool.createDragImage(["three"]);

      expect(elem.textContent).toBe("three");
      expect(elem.querySelectorAll("br").length).toBe(0);
   });
});

// Bug #84914: the browser's own drag ghost must be hidden behind the custom drag image. Chrome
// ignores an Image that has no source and falls back to a ghost of the dragged element, so the
// image handed to dataTransfer.setDragImage() has to carry pixel data.
describe("GuiTool.setDragImage", () => {
   const zone: any = {runOutsideAngular: (fn: () => any) => fn()};
   const domService: any = {requestRead: vi.fn(), requestWrite: vi.fn()};

   const startDrag = (): any => {
      const setDragImage = vi.fn();
      const elem = document.createElement("div");
      document.body.appendChild(elem);
      GuiTool.setDragImage({dataTransfer: {setDragImage}}, elem, zone, domService);
      elem.remove();
      return setDragImage;
   };

   beforeEach(() => vi.spyOn(GuiTool, "isSafari").mockReturnValue(false));
   afterEach(() => vi.restoreAllMocks());

   it("should hide the default ghost with an image that has a source", () => {
      const setDragImage: any = startDrag();

      expect(setDragImage).toHaveBeenCalledTimes(1);
      const [img, x, y] = setDragImage.mock.calls[0];
      expect(img instanceof Image).toBe(true);
      expect(img.src).toMatch(/^data:image\//);
      expect([x, y]).toEqual([0, 0]);
   });

   it("should reuse one preloaded image for every drag", () => {
      const first: any = startDrag();
      const second: any = startDrag();

      expect(second.mock.calls[0][0]).toBe(first.mock.calls[0][0]);
   });

   it("should pass an Image argument through unchanged", () => {
      const setDragImage = vi.fn();
      const own = new Image();
      GuiTool.setDragImage({dataTransfer: {setDragImage}}, own, zone, domService);

      expect(setDragImage).toHaveBeenCalledWith(own, 0, 0);
   });
});
