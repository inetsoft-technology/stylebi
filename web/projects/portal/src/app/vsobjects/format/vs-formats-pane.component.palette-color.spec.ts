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
 * VSFormatsPane - the color form handed to the color popups and the vizShell flag (#84086, C-12,
 * G-2). Expected values come from the issue: the model sends a decimal RGB integer string ("0" for
 * black) or a hex string, the palette cells are lower case "#rrggbb"; "#000000" and "0" both give
 * "#000000", a color that is not in the palette stays out of it, empty stays empty. vizShell is the
 * plain GuiTool.isVizShell(), not the viewer-only grouped getter.
 */
import { DefaultPalette } from "../../widget/color-picker/default-palette";
import { VSFormatsPane } from "./vs-formats-pane.component";

function pane(viewer: boolean): VSFormatsPane {
   const p = Object.create(VSFormatsPane.prototype) as VSFormatsPane;
   p.viewer = viewer;
   return p;
}

describe("VSFormatsPane paletteColor [#84086 C-12]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   const normalise = (c: string) => pane(true).paletteColor(c);
   const cells = () => DefaultPalette.MODERN_PALETTE.flat();

   it("gives \"#000000\" for black as \"0\" and as \"#000000\"", () => {
      expect(normalise("0")).toBe("#000000");
      expect(normalise("#000000")).toBe("#000000");
      expect(normalise("0x000000")).toBe("#000000");
   });

   it("marks exactly one palette cell for black, the way the picker compares them", () => {
      expect(cells().filter(c => c === normalise("0"))).toHaveLength(1);
   });

   it("gives lower case hex for white in every form the model can hold", () => {
      expect(normalise("16777215")).toBe("#ffffff");
      expect(normalise("#FFFFFF")).toBe("#ffffff");
      expect(normalise("-1")).toBe("#ffffff");
      expect(cells().filter(c => c === normalise("16777215"))).toHaveLength(1);
   });

   it("pads a short decimal value to six digits", () => {
      expect(normalise("255")).toBe("#0000ff");
   });

   it("keeps a color that is not in the palette out of it", () => {
      expect(normalise("#123456")).toBe("#123456");
      expect(cells()).not.toContain(normalise("#123456"));
      expect(cells()).not.toContain(normalise("1193046"));
   });

   it("leaves an empty color empty", () => {
      expect(normalise("")).toBe("");
      expect(normalise(null)).toBeNull();
      expect(normalise(undefined)).toBeUndefined();
   });

   it("leaves a dynamic value as it is, so it never becomes black (N-13)", () => {
      expect(normalise("=field['color']")).toBe("=field['color']");
      expect(normalise("$(color)")).toBe("$(color)");
   });
});

describe("VSFormatsPane paletteColor in the classic look [#84086 C-13a]", () => {
   it("returns every color as it is, so a black \"0\" gets no marker", () => {
      const p = pane(true);

      expect(p.paletteColor("0")).toBe("0");
      expect(p.paletteColor("#FFFFFF")).toBe("#FFFFFF");
      expect(p.paletteColor("16777215")).toBe("16777215");
      expect(p.paletteColor("")).toBe("");
   });
});

describe("VSFormatsPane vizShell [#84086 G-2]", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("follows GuiTool.isVizShell() in the Composer Format tab, where grouped stays off", () => {
      document.body.classList.add("viz-shell");
      const composer = pane(false);

      expect(composer.vizShell).toBe(true);
      expect(composer.grouped).toBe(false);
   });

   it("is off in the classic look, in the viewer too", () => {
      const viewer = pane(true);

      expect(viewer.vizShell).toBe(false);
      expect(viewer.grouped).toBe(false);
   });
});
