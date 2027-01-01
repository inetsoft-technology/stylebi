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

/** A click in the Composer's one function tree reaches only the script being edited. */
import { vi } from "vitest";
import { ScriptService } from "../script.service";
import { ScriptTreePane } from "../tree/script-tree-pane.component";
import { ScriptEditPaneComponent } from "./script-edit-pane.component";

const leaf: any = { leaf: true, data: { data: "abs()" } };
const folder: any = { leaf: false };

function setup() {
   const service = new ScriptService(null, null);
   const tree = new ScriptTreePane(service);

   // an editor as the Composer holds it: already saved as `saved`, now showing `text`
   const editor = (saved: string, text: string, active: boolean) => {
      const pane: any = new ScriptEditPaneComponent(null, null, null, service, null);
      pane.model = { text: saved, isModified: false };
      pane.ngOnInit();
      pane.model.text = text;
      pane.model.isModified = saved !== text;
      pane.active = active;
      pane.codemirrorInstanceEmitter({ focus: vi.fn(), getValue: () => pane.model.text,
         getCursor: () => ({ line: 0, ch: pane.model.text.length }) });
      return pane;
   };

   return { click: (node: any) => tree.itemClicked(node, "functionTree"), editor };
}

describe("A click in the script function tree", () => {
   beforeEach(() => vi.useFakeTimers());
   afterEach(() => vi.useRealTimers());

   it("should insert into the script being edited and leave it unsaved", () => {
      const { click, editor } = setup();
      const pane = editor("a;", "a;", true);
      click(leaf);

      expect(pane.model.text).toBe("a;abs()");
      expect(pane.model.isModified).toBe(true);
   });

   it("should leave a script in another tab alone", () => {
      const { click, editor } = setup();
      const other = editor("b;", "b;", false);
      editor("a;", "a;", true);
      click(leaf);

      expect(other.model.text).toBe("b;");
      expect(other.model.isModified).toBe(false);
   });

   it("should leave a closed script alone", () => {
      const { click, editor } = setup();
      const closed = editor("b;", "b;", true);
      closed.ngOnDestroy?.();
      click(leaf);

      expect(closed.model.text).toBe("b;");
   });

   it.each([
      ["unsaved", "a;x", true],
      ["saved", "a;", false]
   ])("should not change whether an %s script is modified when a folder is clicked",
      (name, text, modified) =>
   {
      const { click, editor } = setup();
      const pane = editor("a;", text, true);
      click(folder);

      expect(pane.model.isModified).toBe(modified);
   });
});
