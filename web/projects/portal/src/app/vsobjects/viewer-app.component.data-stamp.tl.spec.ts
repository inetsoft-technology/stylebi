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
 * Bug #83868: the data stamp and the Refresh tooltip in ViewerAppComponent. Criteria ids are in
 * the test names. The test build does not localize _#(), so the catalog texts are set on the
 * component the way the server would give them.
 */
import { renderComponent, resetMocks } from "./viewer-app.test-fixtures";

// another spec file in the same worker can unstub the global the fixtures stubbed at import
beforeEach(() => {
   vi.stubGlobal("IntersectionObserver", class {
      observe() {}
      unobserve() {}
      disconnect() {}
   });
   resetMocks();
});


async function render0(modern = true) {
   const result = await renderComponent();
   const comp: any = result.comp;
   comp.dataStampAsOfTemplate = "Data as of %s$0";
   comp.dataStampMvText = "MV data";
   comp.modernVisualization = modern;
   comp.toolbarVisible = true;
   return {...result, comp};
}

const stamp = (fixture: any): HTMLElement | null =>
   (fixture.nativeElement as HTMLElement).querySelector(".viewer-data-stamp");

const command = (time: number | null, mv = false, mvTime: number | null = null) =>
   ({oldestFetchTime: time, mvBacked: mv, mvTime});

describe("ViewerAppComponent data stamp (#83868)", () => {
   // criterion 10: no time, no stamp; appears when the time arrives
   it("c10: no stamp before the first time, stamp after, first child of the right group", async () => {
      const {fixture, comp} = await render0();
      fixture.detectChanges();
      expect(stamp(fixture)).toBeNull();

      comp.processSetDataFreshnessCommand(command(new Date(2026, 11, 10, 3, 0).getTime()));
      fixture.detectChanges();

      const el = stamp(fixture);
      expect(el).not.toBeNull();
      expect(el.textContent).toContain("Data as of ");
      // criteria 15 and D3: first in the right group, plain text
      expect(el.parentElement.classList.contains("viewer-right-toolbar")).toBe(true);
      expect(el.parentElement.children[0]).toBe(el);
      expect(el.getAttribute("role")).toBeNull();
      expect(el.getAttribute("aria-live")).toBeNull();
      expect(el.getAttribute("tabindex")).toBeNull();
      expect(el.getAttribute("title")).toBeNull();
      expect(el.querySelector(".clock-icon")).toBeNull();
   });

   // criterion 5: MV clock glyph, aria-hidden
   it("c5: MV-backed shows the clock glyph, aria-hidden, and the MV text", async () => {
      const {fixture, comp} = await render0();
      const t = new Date(2026, 11, 10, 3, 0).getTime();
      comp.processSetDataFreshnessCommand(command(t, true, t));
      fixture.detectChanges();

      const el = stamp(fixture);
      expect(el.querySelector(".clock-icon").getAttribute("aria-hidden")).toBe("true");
      expect(el.textContent).toContain("\u00b7 MV data");
   });

   // criteria 12, 16, D13: no stamp in classic, hideToolbar, mobile, snapshot, preview, iframe
   it.each([
      ["classic look", (c: any) => c.modernVisualization = false],
      ["hideToolbar", (c: any) => c.hideToolbar = true],
      ["mobile device", (c: any) => c.mobileDevice = true],
      ["snapshot", (c: any) => c.snapshot = true],
      ["preview", (c: any) => c.preview = true],
      ["iframe", (c: any) => c.isIframe = true],
   ])("c12/c16: no stamp for %s", async (_name, setup) => {
      const {fixture, comp} = await render0();
      comp.processSetDataFreshnessCommand(command(new Date(2026, 11, 10, 3, 0).getTime()));
      setup(comp);
      fixture.detectChanges();
      expect(comp.showDataStamp).toBe(false);
      expect(stamp(fixture)).toBeNull();
   });

   // criterion 13 / 20: tooltip selection
   it("c13: tooltip is the plain one, the MV one only when every table is MV-backed", async () => {
      const {comp} = await render0();
      expect(comp.getRefreshTooltip()).toContain("viewer.refresh.tooltip");
      expect(comp.getRefreshTooltip()).not.toContain("tooltip.mv");

      comp.processSetDataFreshnessCommand(command(1000, true, 1000));
      expect(comp.getRefreshTooltip()).toContain("viewer.refresh.tooltip.mv");

      // mixed: a later (not older) command with mvBacked=false gives the plain tooltip again
      comp.processSetDataFreshnessCommand(command(2000, false, null));
      expect(comp.getRefreshTooltip()).not.toContain("tooltip.mv");
   });

   // criteria 9, 10: older never lowers; failed refresh (no command) leaves the text
   it("c9/c10: the text does not go back and a refresh with no command leaves it", async () => {
      const {fixture, comp} = await render0();
      const t = (h: number, m: number) => new Date(2026, 11, 10, h, m).getTime();
      comp.processSetDataFreshnessCommand(command(t(10, 20)));
      fixture.detectChanges();
      const before = stamp(fixture).textContent;

      // after the first user action an older time does not lower it
      comp.onUserActionSettleDataFreshness();
      comp.processSetDataFreshnessCommand(command(t(9, 0)));
      fixture.detectChanges();
      expect(stamp(fixture).textContent).toBe(before);

      // a failed refresh sends nothing: still the same
      fixture.detectChanges();
      expect(stamp(fixture).textContent).toBe(before);
   });

   // while the first data is still arriving, an older table is part of the first value, however
   // long the user takes: only the first user action ends the window
   it("c9: during the first load an older time replaces the value", async () => {
      const {comp} = await render0();
      const t = (h: number, m: number) => new Date(2026, 11, 10, h, m).getTime();
      comp.processSetDataFreshnessCommand(command(t(10, 20)));
      comp.processSetDataFreshnessCommand(command(t(9, 0), true, t(9, 0)));
      expect(comp.dataFreshness.oldestFetchTime).toBe(t(9, 0));
      expect(comp.dataFreshness.mvBacked).toBe(true);
   });

   // the first user action ends the window; Refresh still brings the new time
   it("c9b: after a user action an older time does not lower it, Refresh shows the new one",
      async () => {
         const {fixture, comp} = await render0();
         const t = (h: number, m: number) => new Date(2026, 11, 10, h, m).getTime();
         comp.processSetDataFreshnessCommand(command(t(10, 20)));
         fixture.nativeElement.dispatchEvent(new Event("click"));
         comp.processSetDataFreshnessCommand(command(t(9, 0)));
         expect(comp.dataFreshness.oldestFetchTime).toBe(t(10, 20));

         comp.processSetDataFreshnessCommand(command(t(10, 40)));
         expect(comp.dataFreshness.oldestFetchTime).toBe(t(10, 40));
         comp.chartService = {requestRefresh: () => {}};
         comp.refreshViewsheet = () => {};
         comp.refreshViewsheetByUser();
         comp.processSetDataFreshnessCommand(command(t(10, 50)));
         expect(comp.dataFreshness.oldestFetchTime).toBe(t(10, 50));
      });

   // criterion 14: the stamp does not depend on the Refresh permission
   it("c14: the stamp is shown when Refresh is forbidden", async () => {
      const result = await renderComponent({toolbarPermissions: ["Refresh"]});
      const comp: any = result.comp;
      comp.modernVisualization = true;
      comp.toolbarVisible = true;
      comp.processSetDataFreshnessCommand(command(new Date(2026, 11, 10, 3, 0).getTime()));
      result.fixture.detectChanges();
      expect(stamp(result.fixture)).not.toBeNull();
   });
});
