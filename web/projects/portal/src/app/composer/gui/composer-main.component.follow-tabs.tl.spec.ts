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
 * ComposerMainComponent -- Bug #80379: with Follow Focus ticked, an agent edit of an open sheet
 * switches the Composer to that sheet's tab (FocusSheetCommand on /user/composer-client).
 *
 * Axis: sheet kind (viewsheet / worksheet / preview tab) x the focused sheet's state (plain,
 * preview, wizard, binding edit, layout, already the target) x Composer state (modal open, user
 * just clicked a tab, checkbox off, target not open).
 */

import "@angular/compiler";
import { TestBed } from "@angular/core/testing";
import { Subject } from "rxjs";
import { FocusSheetCommand } from "../command/focus-sheet-command";
import { Viewsheet } from "../data/vs/viewsheet";
import { Worksheet } from "../data/ws/worksheet";
import { ComposerMainComponent } from "./composer-main.component";
import { ComposerTabModel } from "./composer-tab-model";
import { makeMocks, renderComponent } from "./composer-main.spec-helpers";
import { FollowFocusService } from "./wiz/services/follow-focus.service";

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
   vi.useRealTimers();
   vi.restoreAllMocks();
   document.body.classList.remove("modal-open");
   localStorage.clear();
});

const QUIET = ComposerMainComponent.FOCUS_HINT_QUIET_MS;
const MAX_WAIT = ComposerMainComponent.FOCUS_HINT_MAX_WAIT_MS;
const DWELL = ComposerMainComponent.FOCUS_HINT_DWELL_MS;
const WINDOW = QUIET + 50;
const STEP = 10;

function worksheet(runtimeId: string, localId: number): Worksheet {
   const ws = new Worksheet();
   ws.id = "id-" + runtimeId;
   ws.localId = localId;
   ws.runtimeId = runtimeId;
   ws.closeOnServer = false;
   return ws;
}

function viewsheet(runtimeId: string, localId: number, preview = false): Viewsheet {
   const vs = new Viewsheet();
   vs.id = "id-" + runtimeId;
   vs.localId = localId;
   vs.runtimeId = runtimeId;
   vs.preview = preview;
   vs.socketConnection = { sendEvent: vi.fn() } as any;
   return vs;
}

interface Setup {
   comp: ComposerMainComponent;
   follow: FollowFocusService;
   tabs: Map<string, ComposerTabModel>;
   hint: (runtimeId: string) => void;
}

/** Renders the Composer with the given sheets open, `focused` focused, Follow Focus ticked. */
async function setup(sheets: (Worksheet | Viewsheet)[], focused: Worksheet | Viewsheet,
                     followOn = true): Promise<Setup>
{
   const hints = new Subject<FocusSheetCommand>();
   const mocks = makeMocks();
   mocks.composerClient.focusSheet = hints as any;
   const { comp } = await renderComponent({ deployed: false }, mocks);
   const follow = TestBed.inject(FollowFocusService);
   vi.spyOn(follow, "isFollowTabsEnabled").mockReturnValue(followOn);
   const tabs = new Map<string, ComposerTabModel>();

   for(const sheet of sheets) {
      const tab = new ComposerTabModel(sheet.type as any, sheet);
      comp.sheets.push(sheet);
      comp.openedTabs.push(tab);
      tabs.set(sheet.runtimeId, tab);
   }

   comp.focusedTab = comp.openedTabs.find(t => t.asset === focused);
   vi.useFakeTimers();

   return {
      comp, follow, tabs,
      hint: (runtimeId: string) => hints.next({ type: "focusSheet", runtimeId }),
   };
}

interface Switch {
   runtimeId: string;
   at: number;
}

/**
 * Plays `hints` ([ms from now, runtimeId]) against the Composer in STEP ms steps until `endMs`,
 * and returns every change of the focused sheet with the time it was seen.
 */
function play(comp: ComposerMainComponent, hint: (runtimeId: string) => void,
              hints: [number, string][], endMs: number): Switch[]
{
   const switches: Switch[] = [];
   let last = comp.focusedSheet;
   let next = 0;

   for(let t = 0; t <= endMs; t += STEP) {
      while(next < hints.length && hints[next][0] <= t) {
         hint(hints[next++][1]);
      }

      if(comp.focusedSheet !== last) {
         last = comp.focusedSheet;
         switches.push({ runtimeId: last?.runtimeId, at: t });
      }

      vi.advanceTimersByTime(STEP);
   }

   return switches;
}

/** `count` hints alternating between "V-A" and "V-B", `gap` ms apart, starting at 0. */
function alternating(count: number, gap: number): [number, string][] {
   return Array.from({ length: count },
      (_, i) => [i * gap, i % 2 == 0 ? "V-A" : "V-B"] as [number, string]);
}

describe("ComposerMainComponent -- Follow Focus tab switching (Bug #80379)", () => {
   it("worksheet: switches to the edited tab", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(b);
   });

   it("viewsheet: switches like a user click, including the binding-tree refresh", async () => {
      const a = worksheet("W-1", 1);
      const v = viewsheet("V-2", 2);
      const { comp, hint } = await setup([a, v], a);

      hint("V-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(v);
      expect((v.socketConnection as any).sendEvent).toHaveBeenCalledWith(
         "/events/vs/bindingtree/gettreemodel", expect.anything());
   });

   it("does nothing when Follow Focus is off", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a, false);

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(a);
   });

   it("is a no-op while a modal dialog is open, and does not retry afterwards", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);
      document.body.classList.add("modal-open");

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);
      document.body.classList.remove("modal-open");
      vi.advanceTimersByTime(5000);

      expect(comp.focusedSheet).toBe(a);
   });

   it("is a no-op while the focused sheet is in preview mode", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);
      comp.previewMode = true;

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(a);
   });

   it("is a no-op while the focused sheet is in the wizard", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);
      comp.wizardEditMode = true;

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(a);
   });

   it("is a no-op while the focused viewsheet is in binding edit", async () => {
      const v = viewsheet("V-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([v, b], v);
      v.bindingEditMode = true;

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(v);
   });

   it("is a no-op while the focused viewsheet is in layout mode", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);
      comp.layoutMode = true;

      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(a);
   });

   it("is a no-op for the tab that is already focused (no second sheetShow)", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);
      const changed = vi.spyOn(comp, "onFocusedSheetChanged");

      hint("W-1");
      vi.advanceTimersByTime(WINDOW);

      expect(changed).not.toHaveBeenCalled();
      expect(comp.focusedSheet).toBe(a);
   });

   it("never opens a tab for a sheet that is not open in this Composer", async () => {
      const a = worksheet("W-1", 1);
      const { comp, hint } = await setup([a], a);
      const openWs = vi.spyOn(comp, "openWorksheet");
      const openVs = vi.spyOn(comp, "openViewsheet");

      hint("W-closed");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(a);
      expect(comp.openedTabs.length).toBe(1);
      expect(openWs).not.toHaveBeenCalled();
      expect(openVs).not.toHaveBeenCalled();
   });

   it("selects the sheet's own tab, never the preview tab that shares its runtime id", async () => {
      const a = worksheet("W-1", 1);
      const parent = viewsheet("V-2", 2);
      const preview = viewsheet("V-2", 3, true);
      const { comp, hint } = await setup([a, preview, parent], a);

      hint("V-2");
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(parent);
   });

   it("a burst of hints becomes one switch, to the last sheet", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const c = worksheet("W-3", 3);
      const { comp, hint } = await setup([a, b, c], a);
      const changed = vi.spyOn(comp, "onFocusedSheetChanged");

      hint("W-2");
      hint("W-3");
      hint("W-2");
      vi.advanceTimersByTime(WINDOW);

      expect(changed).toHaveBeenCalledTimes(1);
      expect(comp.focusedSheet).toBe(b);
   });

   it("does not pull the user away right after they clicked a tab, then follows again", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, tabs, hint } = await setup([a, b], a);

      comp.onTabSelected(tabs.get("W-1"));
      vi.advanceTimersByTime(500);
      hint("W-2");
      vi.advanceTimersByTime(WINDOW);
      expect(comp.focusedSheet).toBe(a);

      vi.advanceTimersByTime(ComposerMainComponent.FOCUS_HINT_SUPPRESS_AFTER_USER_TAB_MS);
      hint("W-2");
      vi.advanceTimersByTime(WINDOW);
      expect(comp.focusedSheet).toBe(b);
   });

   it("reads the checkbox when it acts, so unticking inside the window cancels the switch", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, follow, hint } = await setup([a, b], a);

      hint("W-2");
      (follow.isFollowTabsEnabled as any).mockReturnValue(false);
      vi.advanceTimersByTime(WINDOW);

      expect(comp.focusedSheet).toBe(a);
   });

   it("a pending hint dies with the component", async () => {
      const a = worksheet("W-1", 1);
      const b = worksheet("W-2", 2);
      const { comp, hint } = await setup([a, b], a);

      hint("W-2");
      comp.ngOnDestroy();
      vi.advanceTimersByTime(WINDOW);

      expect(vi.getTimerCount()).toBe(0);
      expect(comp.focusedSheet).toBe(a);
   });

   // Feedback round 2: an agent alternating edits between two sheets a few hundred ms apart
   // flipped the tab on every edit, because each hint opened its own fixed 150 ms window
   it("6 hints alternating 300 ms apart: one switch, to the last sheet, after the agent settles",
      async () =>
   {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);
      const hints = alternating(6, 300);
      const lastHint = hints[hints.length - 1][0];

      const switches = play(comp, hint, hints, lastHint + QUIET + 5000);

      expect(switches).toEqual([{ runtimeId: "V-B", at: lastHint + QUIET }]);
   });

   it("6 hints alternating 200 ms apart: one switch, to the last sheet", async () => {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);
      const hints = alternating(6, 200);
      const lastHint = hints[hints.length - 1][0];

      const switches = play(comp, hint, hints, lastHint + QUIET + 5000);

      expect(switches).toEqual([{ runtimeId: "V-B", at: lastHint + QUIET }]);
   });

   it("hints alternating slower than the quiet period: holds each agent switch for the dwell, " +
      "and still ends on the last sheet", async () =>
   {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);
      const hints = alternating(6, 1000);

      const switches = play(comp, hint, hints, 15000);

      expect(switches.length).toBeGreaterThan(0);
      expect(switches.length).toBeLessThan(hints.length);

      for(let i = 1; i < switches.length; i++) {
         expect(switches[i].at - switches[i - 1].at).toBeGreaterThanOrEqual(DWELL);
      }

      expect(comp.focusedSheet.runtimeId).toBe("V-B");
   });

   it("a hint that arrives during the dwell is deferred to its end, not dropped", async () => {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);

      const switches = play(comp, hint, [[0, "V-A"], [1000, "V-B"]], 6000);

      expect(switches).toEqual([
         { runtimeId: "V-A", at: QUIET },
         { runtimeId: "V-B", at: QUIET + DWELL },
      ]);
   });

   it("an agent editing another sheet non-stop is followed by the max wait, not starved",
      async () =>
   {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-B", 2)], w);
      const hints = Array.from({ length: 25 }, (_, i) => [i * 400, "V-B"] as [number, string]);

      const switches = play(comp, hint, hints, 12000);

      expect(switches).toEqual([{ runtimeId: "V-B", at: MAX_WAIT }]);
   });

   it("a hint that arrives soon after the user clicked a tab is dropped, not just delayed",
      async () =>
   {
      const w = worksheet("W-0", 0);
      const { comp, tabs, hint } = await setup([w, viewsheet("V-B", 2)], w);
      const changed = vi.spyOn(comp, "onFocusedSheetChanged");

      comp.onTabSelected(tabs.get("W-0"));
      changed.mockClear();
      vi.advanceTimersByTime(1400);
      hint("V-B");
      vi.advanceTimersByTime(QUIET + DWELL + MAX_WAIT + 5000);

      expect(changed).not.toHaveBeenCalled();
      expect(comp.focusedSheet).toBe(w);
   });

   it("a user tab click discards the hint pending at that moment", async () => {
      const w = worksheet("W-0", 0);
      const { comp, tabs, hint } = await setup([w, viewsheet("V-B", 2)], w);
      const seen = new Set<string>();

      hint("V-B");

      for(let t = 0; t < 300; t += STEP) {
         seen.add(comp.focusedSheet.runtimeId);
         vi.advanceTimersByTime(STEP);
      }

      comp.onTabSelected(tabs.get("W-0"));

      for(let t = 0; t < 10000; t += STEP) {
         seen.add(comp.focusedSheet.runtimeId);
         vi.advanceTimersByTime(STEP);
      }

      expect([...seen]).toEqual(["W-0"]);
   });

   it("a dwell-deferred hint that then meets a modal dialog is dropped", async () => {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);

      play(comp, hint, [[0, "V-A"], [1000, "V-B"]], 1100);
      expect(comp.focusedSheet.runtimeId).toBe("V-A");

      document.body.classList.add("modal-open");
      vi.advanceTimersByTime(DWELL);
      document.body.classList.remove("modal-open");
      vi.advanceTimersByTime(5000);

      expect(comp.focusedSheet.runtimeId).toBe("V-A");
   });

   it("a later alternating run that ends on the sheet already shown causes no switch at all",
      async () =>
   {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);
      const first = alternating(6, 300);
      const firstEnd = first[first.length - 1][0] + QUIET;
      // second run starts well after the first switch's dwell and ends on V-B again
      const second = alternating(6, 300).map(([t, id]) => [t + 5000, id] as [number, string]);

      const switches = play(comp, hint, [...first, ...second], 12000);

      expect(switches).toEqual([{ runtimeId: "V-B", at: firstEnd }]);
   });

   it("a dwell-deferred hint whose sheet is closed before it acts is dropped, never reopened",
      async () =>
   {
      const w = worksheet("W-0", 0);
      const vb = viewsheet("V-B", 2);
      vb.closeOnServer = false;
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), vb], w);
      const openVs = vi.spyOn(comp, "openViewsheet");

      play(comp, hint, [[0, "V-A"], [1000, "V-B"]], 1100);
      expect(comp.focusedSheet.runtimeId).toBe("V-A");

      comp.onSheetClosed(vb, true);
      vi.advanceTimersByTime(DWELL + 5000);

      expect(comp.focusedSheet.runtimeId).toBe("V-A");
      expect(comp.openedTabs.some(t => (t.asset as Viewsheet).runtimeId === "V-B")).toBe(false);
      expect(openVs).not.toHaveBeenCalled();
      expect(vi.getTimerCount()).toBe(0);
   });

   it("a dwell-deferred hint dies with the component", async () => {
      const w = worksheet("W-0", 0);
      const { comp, hint } = await setup([w, viewsheet("V-A", 1), viewsheet("V-B", 2)], w);

      play(comp, hint, [[0, "V-A"], [1000, "V-B"]], 1100);
      expect(comp.focusedSheet.runtimeId).toBe("V-A");

      comp.ngOnDestroy();

      expect(vi.getTimerCount()).toBe(0);
      vi.advanceTimersByTime(5000);
      expect(comp.focusedSheet.runtimeId).toBe("V-A");
   });
});
