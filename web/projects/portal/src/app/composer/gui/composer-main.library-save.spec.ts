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

/** Saving a script or table style writes to that asset, whichever tab has the focus. */
import { of } from "rxjs";
import { vi } from "vitest";
import { ComposerMainComponent } from "./composer-main.component";

const proto = ComposerMainComponent.prototype as any;

describe("A save from a tab that no longer has the focus (save on close)", () => {
   const libraryPage = () => ({ type: "rootPage",
      asset: { id: "root-page:library", label: "Library", isModified: false } });

   function page(focused: any, extra: any): any {
      // no editor pane: the focused tab is the Library page
      return { openedTabs: [focused], focusedTab: focused, closeLibTab: vi.fn(), ...extra };
   }

   it("should rename the table style, not the focused tab", async () => {
      const library: any = { type: "tableStyle", label: "Untitled-1", newAsset: true,
         isModified: true, id: "16^524288^__NULL__^Table Style/Untitled-1^host-org",
         currentIndex: 0, undoRedoList: [{}] };
      const focused = libraryPage();
      const target = page(focused, {
         modalService: { open: () => ({ result: Promise.resolve({ name: "Copy", folder: null }) }) },
         http: { post: () => of({ styleId: "s", lastModified: 1 }) }
      });
      proto.saveTableStyleAs.call(target, library, true);
      await vi.waitFor(() => expect(library.label).toBe("Copy"));

      expect(library.isModified).toBe(false);
      expect(library.id).toContain("Copy");
      expect(focused.asset).toEqual(libraryPage().asset);
      expect(target.closeLibTab).toHaveBeenCalledWith(library);
   });

   it("should rename the script, not the focused tab", async () => {
      const script: any = { type: "script", label: "Untitled-1", newAsset: true,
         isModified: true, id: "4^4194305^__NULL__^Untitled-1^host-org" };
      const focused = libraryPage();
      const target = page(focused, {
         modalService: { open: () => ({ result: Promise.resolve({ name: "Copy" }) }) },
         http: { post: () => of("4^4194305^__NULL__^Copy^host-org") }
      });
      proto.saveScriptAs.call(target, script, true);
      await vi.waitFor(() => expect(script.label).toBe("Copy"));

      expect(script.id).toBe("4^4194305^__NULL__^Copy^host-org");
      expect(script.isModified).toBe(false);
      expect(focused.asset).toEqual(libraryPage().asset);
   });

   it("should save and close a script that is not focused", () => {
      const script: any = { type: "script", label: "kept", isModified: true,
         id: "4^4194305^__NULL__^kept^host-org", text: "" };
      const focused = libraryPage();
      const answers = [of({}), of("")];
      const target = page(focused, { http: { post: () => answers.shift() } });
      proto.saveScript.call(target, script, true);

      expect(script.isModified).toBe(false);
      expect(target.closeLibTab).toHaveBeenCalledWith(script);
      expect(focused.asset).toEqual(libraryPage().asset);
   });
});
