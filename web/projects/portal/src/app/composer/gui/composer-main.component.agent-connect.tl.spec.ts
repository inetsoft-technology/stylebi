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
 * ComposerMainComponent — AI agent connect state (bug #82242)
 *
 * The toolbar's link icon shows whether an agent is connected to this Composer tab, as the server
 * says, not a count of connected sheets; and no blank viewsheet is opened to anchor a pairing.
 */

import "@angular/compiler";
import { Viewsheet } from "../data/vs/viewsheet";
import { renderComponent } from "./composer-main.spec-helpers";

beforeAll(() => {
   (window as any).BroadcastChannel = (window as any).BroadcastChannel ?? class {
      onmessage: any = null;
      postMessage() {}
      close() {}
      addEventListener() {}
      removeEventListener() {}
   };
});

afterEach(() => {
   vi.restoreAllMocks();
   localStorage.clear();
});

function addSheet(comp: any, id: number, agentConnected = false): Viewsheet {
   const vs = new Viewsheet();
   vs.localId = id;
   vs.agentConnected = agentConnected;
   comp.sheets.push(vs);
   return vs;
}

describe("ComposerMainComponent — Composer-level agent state (Bug #82242)", () => {
   it("starts not connected", async () => {
      const { comp } = await renderComponent();
      expect(comp.composerAgentState.active).toBe(false);
   });

   it("does not derive the toolbar's connected state from open sheets", async () => {
      const { fixture, comp } = await renderComponent();
      addSheet(comp, 101, true);
      fixture.detectChanges();
      const toolbarEl = fixture.nativeElement.querySelector("composer-toolbar");
      expect(toolbarEl.composerAgentConnected).toBe(false);

      comp.composerAgentState = { active: true, ownerLabel: "alice" };
      comp.sheets.length = 0;
      fixture.detectChanges();
      expect(toolbarEl.composerAgentConnected).toBe(true);
      expect(toolbarEl.composerAgentOwner).toBe("alice");
   });

   it("no longer opens a blank viewsheet to anchor a pairing", async () => {
      const { comp } = await renderComponent();
      expect((comp as any).openNewViewsheetForAgent).toBeUndefined();
   });
});
