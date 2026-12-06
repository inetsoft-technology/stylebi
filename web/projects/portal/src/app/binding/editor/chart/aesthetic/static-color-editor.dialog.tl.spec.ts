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
 * StaticColorEditor — Bug #83370: forward the Select Color dialog state and clear it whenever the
 * nested swatch dropdown opens or closes
 *
 * Criteria (criteria.md / issue 83370):
 *   B2.4, 4d  dialogOpened(false) is emitted when the nested dropdown opens and when it closes, so
 *             a dialogOpened(false) lost to a close by another route cannot leave the colour popup
 *             veiled and inert
 *   B3.6      the nested pane's dialogOpened is forwarded as dialogOpened
 *   6a        the nested dropdown pane carries no dropdown-pane--behind-dialog class itself
 *
 * HTTP: no HTTP
 */

import { DebugElement, getDebugNode } from "@angular/core";
import { render } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { StaticColorEditor } from "./static-color-editor.component";

describe("StaticColorEditor — Bug #83370 dialog state", () => {
   afterEach(() => {
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });

   async function renderEditor() {
      const emitted: boolean[] = [];
      const result = await render(StaticColorEditor, {
         componentProperties: {
            color: "#518db9",
            dialogOpened: { emit: (v: boolean) => emitted.push(v) } as any
         }
      });
      return { ...result, emitted };
   }

   async function settle(fixture: { detectChanges(): void }) {
      await new Promise(resolve => setTimeout(resolve, 10));
      fixture.detectChanges();
   }

   it("[B2.4/4d] should clear the forwarded state when the nested dropdown opens and closes",
      async () => {
         const { container, fixture, emitted } = await renderEditor();
         const button = container.querySelector("button") as HTMLElement;

         await userEvent.click(button);
         await settle(fixture);
         expect(document.querySelector("color-field-pane")).toBeTruthy();
         expect(emitted).toEqual([false]);

         fixture.componentInstance.dropdown.close();
         await settle(fixture);
         expect(emitted).toEqual([false, false]);
      });

   it("[B3.6] should forward the dialog state of the nested colour pane", async () => {
      const { container, fixture, emitted } = await renderEditor();
      await userEvent.click(container.querySelector("button") as HTMLElement);
      await settle(fixture);
      const pane = getDebugNode(document.querySelector("color-field-pane")!) as DebugElement;

      pane.triggerEventHandler("dialogOpened", true);
      pane.triggerEventHandler("dialogOpened", false);

      expect(emitted).toEqual([false, true, false]);
   });

   it("[6a] should not veil the nested dropdown itself", async () => {
      const { container, fixture } = await renderEditor();
      await userEvent.click(container.querySelector("button") as HTMLElement);
      await settle(fixture);

      expect(document.querySelector(".dropdown-pane--behind-dialog")).toBeNull();
   });
});
