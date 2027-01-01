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
import { of, Subject, throwError } from "rxjs";
import { vi } from "vitest";
import { ComponentTool } from "../../common/util/component-tool";
import { ComposerMainComponent } from "./composer-main.component";

const proto = ComposerMainComponent.prototype as any;

describe("A save from a tab that no longer has the focus (save on close)", () => {
   const libraryPage = () => ({ type: "rootPage",
      asset: { id: "root-page:library", label: "Library", isModified: false } });

   function page(focused: any, extra: any): any {
      // no editor pane: the focused tab is the Library page
      return { openedTabs: [focused], focusedTab: focused, closeLibTab: vi.fn(),
         savedScriptText: new WeakMap(), ...extra };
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

describe("A save on close that fails", () => {
   const failure = () => throwError(() => new Error("offline"));

   afterEach(() => vi.restoreAllMocks());

   it.each([
      ["saveTableStyleAs", { name: "Copy", folder: null }],
      ["saveScriptAs", { name: "Copy" }]
   ])("should keep the new asset's tab open and unsaved (%s)", async (method, answer) => {
      const shown = vi.spyOn(ComponentTool, "showHttpError").mockImplementation(() => null);
      const asset: any = { label: "Untitled-1", newAsset: true, isModified: true,
         id: "16^524288^__NULL__^Table Style/Untitled-1^host-org",
         currentIndex: 0, undoRedoList: [{}] };
      const page: any = { openedTabs: [], closeLibTab: vi.fn(), savedScriptText: new WeakMap(),
         modalService: { open: () => ({ result: Promise.resolve(answer) }) },
         http: { post: failure } };
      proto[method].call(page, asset, true);
      await vi.waitFor(() => expect(shown).toHaveBeenCalled());

      expect(page.closeLibTab).not.toHaveBeenCalled();
      expect([asset.newAsset, asset.isModified, asset.label]).toEqual([true, true, "Untitled-1"]);
   });

   it("should keep a saved table style's tab open", () => {
      const shown = vi.spyOn(ComponentTool, "showHttpError").mockImplementation(() => null);
      const library: any = { isModified: true, currentIndex: 0, undoRedoList: [{}] };
      const page: any = { closeLibTab: vi.fn(), http: { post: failure } };
      proto.postTableStyle.call(page, library, 0, true);

      expect(shown).toHaveBeenCalled();
      expect(page.closeLibTab).not.toHaveBeenCalled();
      expect(library.isModified).toBe(true);
   });

   it("should close a saved table style's tab only once it is stored", () => {
      const library: any = { isModified: true, currentIndex: 0, undoRedoList: [{}] };
      const answer = new Subject<any>();
      const page: any = { closeLibTab: vi.fn(), http: { post: () => answer } };
      proto.postTableStyle.call(page, library, 0, true);
      expect(page.closeLibTab).not.toHaveBeenCalled();

      answer.next({ lastModified: 2 });
      expect(page.closeLibTab).toHaveBeenCalledWith(library);
   });
});


describe("The text a script editor compares edits against", () => {
   const script = (): any => ({ type: "script", label: "kept", isModified: true,
      id: "4^4194305^__NULL__^kept^host-org", text: "edited" });
   const failure = () => throwError(() => new Error("offline"));

   function page(...answers: any[]): any {
      return { closeLibTab: vi.fn(), savedScriptText: new WeakMap(),
         http: { post: () => answers.shift() } };
   }

   afterEach(() => vi.restoreAllMocks());

   it("should be the text that was sent, set only once it is stored", () => {
      const asset = script();
      const answer = new Subject<string>();
      const target = page(of({}), answer);
      proto.saveScript.call(target, asset);
      expect(target.savedScriptText.has(asset)).toBe(false);

      asset.text = "edited while saving";
      answer.next("");
      expect(target.savedScriptText.get(asset)).toBe("edited");
   });

   it.each([
      ["the permission check request fails", () => [failure()]],
      ["the save request fails", () => [of({}), failure()]]
   ])("should stay unset and show the error when %s", (name, answers) => {
      const shown = vi.spyOn(ComponentTool, "showHttpError").mockImplementation(() => null);
      const asset = script();
      const target = page(...answers());
      proto.saveScript.call(target, asset, true);

      expect(shown).toHaveBeenCalled();
      expect(target.savedScriptText.has(asset)).toBe(false);
      expect(asset.isModified).toBe(true);
      expect(target.closeLibTab).not.toHaveBeenCalled();
   });

   it("should follow a Save As", async () => {
      const asset = script();
      const target = { ...page(of("4^4194305^__NULL__^Copy^host-org")), openedTabs: [],
         modalService: { open: () => ({ result: Promise.resolve({ name: "Copy" }) }) } };
      proto.saveScriptAs.call(target, asset);
      await vi.waitFor(() => expect(target.savedScriptText.get(asset)).toBe("edited"));
   });
});
