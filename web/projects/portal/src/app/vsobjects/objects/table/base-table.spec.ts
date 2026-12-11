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
import { ViewsheetInfo } from "../../data/viewsheet-info";
import { createCalcTableComponent } from "./vs-calctable.component.test-helpers";
import { createCrosstabComponent } from "./vs-crosstab.component.test-helpers";
import { createTableComponent } from "./vs-table.component.test-helpers";

const tabs = (bottomTabs = true) =>
   new ViewsheetInfo([{ absoluteName: "tab1", bottomTabs }] as any, null, false, "vs1");

// lets the deferred model writes land
const flush = () => Promise.resolve();

const inBottomTab: any = { shrink: true, scrollHeight: 54, containerType: "VSTab", container: "tab1" };

afterEach(() => vi.restoreAllMocks());

// A shrunk table in a bottom-tabs tab draws its card below objectFormat.top; it publishes that
// shift so the container can place the strip and the focus outline on the card.
describe("BaseTable card top shift", () => {
   it("publishes a shrunk table's bottom-tabs shift after the pass, not during it", async () => {
      // 300x200 at top 50, 20px title and header: tableHeight 160, card 200 - 160 + 54 = 94
      const { comp } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();

      expect(comp.getObjectTop()).toBe(50 + 106);
      expect(comp.model.cardTopShift).toBeUndefined();

      await flush();

      expect(comp.model.cardTopShift).toBe(106);
   });

   it("marks the view for check when it publishes", async () => {
      const { comp, changeDetectorRef } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();
      vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);
      changeDetectorRef.markForCheck.mockClear();

      comp.getObjectTop();
      await flush();

      expect(comp.model.cardTopShift).toBe(80);
      expect(changeDetectorRef.markForCheck).toHaveBeenCalled();
   });

   it("publishes nothing for a table in a top-tabs tab", async () => {
      const { comp, changeDetectorRef } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs(false);
      vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);
      changeDetectorRef.markForCheck.mockClear();

      expect(comp.getObjectTop()).toBe(50);
      await flush();

      expect(comp.model.cardTopShift).toBeUndefined();
      expect(changeDetectorRef.markForCheck).not.toHaveBeenCalled();
   });

   it("publishes nothing outside the viewer", async () => {
      const { comp } = createTableComponent({
         contextProvider: {
            viewer: false, preview: false, binding: false, composer: true,
            vsWizard: false, vsWizardPreview: false, embedAssembly: false,
         },
         model: inBottomTab,
      });
      comp.vsInfo = tabs();

      expect(comp.getObjectTop()).toBe(50);
      await flush();

      expect(comp.model.cardTopShift).toBeUndefined();
   });

   it("publishes zero once the parent switches to top tabs", async () => {
      const { comp } = createTableComponent({ model: inBottomTab });
      const info = tabs();
      comp.vsInfo = info;
      vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);

      comp.getObjectTop();
      await flush();
      expect(comp.model.cardTopShift).toBe(80);

      (info.vsObjects[0] as any).bottomTabs = false;
      comp.getObjectTop();
      await flush();

      expect(comp.model.cardTopShift).toBe(0);
   });

   it("publishes zero once its rows fill the card", async () => {
      const { comp } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();
      const cardHeight = vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);

      comp.getObjectTop();
      await flush();
      expect(comp.model.cardTopShift).toBe(80);

      cardHeight.mockReturnValue(comp.model.objectFormat.height);
      expect(comp.getObjectTop()).toBe(50);
      await flush();

      expect(comp.model.cardTopShift).toBe(0);
   });

   it("publishes zero in max mode", async () => {
      const { comp } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();
      vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);

      comp.getObjectTop();
      await flush();
      comp.model.maxMode = true;
      comp.getObjectTop();
      await flush();

      expect(comp.model.cardTopShift).toBe(0);
   });

   it("publishes the latest shift when several passes run before the write lands", async () => {
      const { comp } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();
      const cardHeight = vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);

      comp.getObjectTop();
      cardHeight.mockReturnValue(150);
      comp.getObjectTop();
      await flush();

      expect(comp.model.cardTopShift).toBe(50);
   });

   it("does not write after the table is destroyed", async () => {
      const { comp } = createTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();
      vi.spyOn(comp as any, "getCardHeight").mockReturnValue(120);

      comp.getObjectTop();
      (comp as any).destroyed = true;
      await flush();

      expect(comp.model.cardTopShift).toBeUndefined();
   });

   it("publishes a crosstab's shift with its hidden title taken out of the card", async () => {
      // tableHeight 200 - 20 header - 20 title = 160; the base card 94 is what objectHeight carries,
      // the crosstab draws 94 - 20 = 74 with its title hidden
      const { comp } = createCrosstabComponent({ model: { ...inBottomTab, titleVisible: false } });
      comp.vsInfo = tabs();

      expect(comp.getObjectTop()).toBe(50 + 126);
      await flush();

      expect(comp.model.cardTopShift).toBe(126);
   });

   it("publishes a freehand table's shift", async () => {
      // 300x180 at top 20, 24px title, 20px header: tableHeight 136, card 180 - 136 + 54 = 98
      const { comp } = createCalcTableComponent({ model: inBottomTab });
      comp.vsInfo = tabs();

      expect(comp.getObjectTop()).toBe(20 + 82);
      await flush();

      expect(comp.model.cardTopShift).toBe(82);
   });
});

describe("BaseTable cell height follow", () => {
   const composer = {
      viewer: false, preview: false, binding: false, composer: true,
      vsWizard: false, vsWizardPreview: false, embedAssembly: false,
   };
   const cell = (row: number, rowSpan = 1): any => ({ row, col: 0, rowSpan, colSpan: 1 });
   const table = (model: any, contextProvider: any = composer) =>
      createTableComponent({
         contextProvider,
         model: { vizModern: true, headerRowCount: 1, ...model },
      }).comp as any;

   it("a data cell follows while data rows are not pinned", () => {
      expect(table({ dataRowHeightPinned: false }).cellHeightFollowsDensity(cell(1))).toBe(true);
      expect(table({ dataRowHeightPinned: true }).cellHeightFollowsDensity(cell(1))).toBe(false);
   });

   it("a header cell reads the header pin", () => {
      const comp = table({ headerRowHeightPinned: true, dataRowHeightPinned: false });

      expect(comp.cellHeightFollowsDensity(cell(0))).toBe(false);
   });

   it("a span cell starting in the header reads the header pin", () => {
      const comp = table({ headerRowCount: 2, headerRowHeightPinned: false, dataRowHeightPinned: true });

      expect(comp.cellHeightFollowsDensity(cell(0, 3))).toBe(true);
   });

   it("hides the box in the viewer", () => {
      const comp = createTableComponent({ model: { vizModern: true, headerRowCount: 1 } }).comp as any;

      expect(comp.cellHeightFollowsDensity(cell(1))).toBeNull();
   });

   it("hides the box in preview", () => {
      const comp = table({}, { ...composer, preview: true });

      expect(comp.cellHeightFollowsDensity(cell(1))).toBeNull();
   });

   it("hides the box on an unmarked table", () => {
      expect(table({ vizModern: false }).cellHeightFollowsDensity(cell(1))).toBeNull();
   });

   it("sends followsDensity with the cell size event", () => {
      const { comp, viewsheetClient } = createTableComponent({
         contextProvider: composer, model: { vizModern: true, headerRowCount: 1 },
      });

      (comp as any).loadedRows = { start: 0, end: 0 };
      (comp as any).updateCellSize({ width: 96, height: 16, followsDensity: true }, cell(1));

      expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/table/changeCellSize",
         expect.objectContaining({ followsDensity: true }));
   });

   it("sends no followsDensity when the dialog had no box", () => {
      const { comp, viewsheetClient } = createTableComponent({
         model: { vizModern: true, headerRowCount: 1 },
      });

      (comp as any).loadedRows = { start: 0, end: 0 };
      (comp as any).updateCellSize({ width: 96, height: 16 }, cell(1));

      const event = viewsheetClient.sendEvent.mock.calls.find(
         (c: any[]) => c[0] === "/events/composer/viewsheet/table/changeCellSize")[1];
      expect(event.followsDensity).toBeUndefined();
   });
});

// The sort icon keeps its own room in the header, so it never covers the header text. In a narrow
// column it shows only on hover or when sorted, and the room is taken then.
describe("BaseTable sort icon room", () => {
   it("keeps the room in a wide column and gives it only on hover in a narrow one", () => {
      const { comp } = createTableComponent();

      expect(comp.getSortSpace(140, true, false)).toBe("always");
      expect(comp.getSortSpace(99, true, false)).toBe("hover");
      expect(comp.getSortSpace(100, true, false)).toBe("always");
   });

   it("keeps the room in a narrow column that is sorted, because its icon always shows", () => {
      const { comp } = createTableComponent();

      expect(comp.getSortSpace(60, true, true)).toBe("always");
   });

   it("takes no room when the column has no sort icon", () => {
      const { comp } = createTableComponent();

      expect(comp.getSortSpace(60, false, false)).toBe("none");
      expect(comp.getSortSpace(300, false, true)).toBe("none");
   });

   it("calls a column narrow below 100px", () => {
      const { comp } = createTableComponent();

      expect(comp.isNarrowSort(99)).toBe(true);
      expect(comp.isNarrowSort(100)).toBe(false);
   });
});

// Ctrl-click, and Shift-click or Cmd-click, add the column to a multi-column sort.
describe("VSTable header sort modifiers", () => {
   const sortWith = (init: any) => {
      const { comp, viewsheetClient } = createTableComponent();
      comp.sortColumn({ stopPropagation: () => {}, ctrlKey: false, shiftKey: false, metaKey: false,
                         ...init } as any,
                      { row: 0, col: 1, field: "a" } as any);
      return viewsheetClient.sendEvent.mock.calls.find(
         (c: any[]) => c[0] === "/events/table/sort-column")[1];
   };

   it("sorts one column on a plain click", () => {
      expect(sortWith({}).multi).toBe(false);
   });

   it("adds the column to the sort on Ctrl, Shift or Cmd click", () => {
      expect(sortWith({ ctrlKey: true }).multi).toBe(true);
      expect(sortWith({ shiftKey: true }).multi).toBe(true);
      expect(sortWith({ metaKey: true }).multi).toBe(true);
   });
});

// A one-time tip that Ctrl/Shift-click adds a column to the sort (#83864 follow-up).
describe("VSTable multi-sort tip", () => {
   const KEY = "inetsoft.table.sortHintShown";
   const click = (comp: any, init: any = {}, col = 1) => comp.sortColumn(
      { stopPropagation: () => {}, ctrlKey: false, shiftKey: false, metaKey: false, ...init } as any,
      { row: 0, col, field: "a" } as any);
   const make = (headersSortType?: number[]) => {
      const { comp } = createTableComponent();
      (comp as any).notificationsHost = { info: vi.fn() };
      comp.model.headersSortType = headersSortType;
      return comp;
   };

   beforeEach(() => localStorage.removeItem(KEY));
   afterEach(() => localStorage.removeItem(KEY));

   it("shows the tip after a plain click when no other column is sorted", () => {
      const comp = make([0, 0, 0]);
      click(comp);
      expect((comp as any).notificationsHost.info).toHaveBeenCalledTimes(1);
   });

   it("does not show it when another column is already sorted", () => {
      const comp = make([1, 0, 0]);
      click(comp);
      expect((comp as any).notificationsHost.info).not.toHaveBeenCalled();
   });

   it("does not show it for a Ctrl/Shift click, and never again after one", () => {
      const comp = make([0, 0, 0]);
      click(comp, { ctrlKey: true });
      click(comp);
      expect((comp as any).notificationsHost.info).not.toHaveBeenCalled();
   });

   it("shows it at most three times", () => {
      const comp = make([0, 0, 0]);
      for(let i = 0; i < 5; i++) {
         click(comp);
      }
      expect((comp as any).notificationsHost.info).toHaveBeenCalledTimes(3);
   });

   it("still sorts when storage is blocked", () => {
      const { comp, viewsheetClient } = createTableComponent();
      (comp as any).notificationsHost = { info: vi.fn() };
      comp.model.headersSortType = [0, 0, 0];
      vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => { throw new Error("blocked"); });

      expect(() => click(comp)).not.toThrow();
      expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
         "/events/table/sort-column", expect.anything());
      expect((comp as any).notificationsHost.info).not.toHaveBeenCalled();
   });

   it("does not show it on a Cmd click, and never again after one", () => {
      const comp = make([0, 0, 0]);
      click(comp, { metaKey: true });
      click(comp);

      expect((comp as any).notificationsHost.info).not.toHaveBeenCalled();
      expect(localStorage.getItem(KEY)).toBe("3");
   });

   it("does not show it on a touch-only device", () => {
      vi.stubGlobal("matchMedia", (query: string) => ({ matches: query === "(hover: none)" }));
      const comp = make([0, 0, 0]);

      try {
         click(comp);
         expect((comp as any).notificationsHost.info).not.toHaveBeenCalled();
         expect(localStorage.getItem(KEY)).toBeNull();
      }
      finally {
         vi.unstubAllGlobals();
      }
   });

   it("shows it on a device that can hover", () => {
      vi.stubGlobal("matchMedia", () => ({ matches: false }));
      const comp = make([0, 0, 0]);

      try {
         click(comp);
         expect((comp as any).notificationsHost.info).toHaveBeenCalledTimes(1);
      }
      finally {
         vi.unstubAllGlobals();
      }
   });
});
