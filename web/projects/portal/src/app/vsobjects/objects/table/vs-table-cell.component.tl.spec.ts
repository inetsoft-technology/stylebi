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
 * VSTableCell - single-pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] - updateCellType branches for input, HTML, image, presenter, and plain text
 *   Group 2 [Risk 2] - selection, link, and form-edit event routing
 *   Group 3 [Risk 1] - display getters and date/calendar helpers
 */

import { BehaviorSubject, Subject } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { ColumnOptionType } from "../../model/column-option-type";
import { TableDataPathTypes } from "../../../common/data/table-data-path-types";
import { VSTableCell, CellType } from "./vs-table-cell.component";
import { BaseTableCellModel } from "../../model/base-table-cell-model";
import { BaseTableModel } from "../../model/base-table-model";
import { Viewsheet } from "../../../composer/data/vs/viewsheet";

afterEach(() => vi.restoreAllMocks());

interface CellContextOverrides {
   viewer?: boolean;
   preview?: boolean;
   composer?: boolean;
   binding?: boolean;
   vsWizard?: boolean;
   vsWizardPreview?: boolean;
}

interface VSTableCellTestOverrides {
   cell?: Partial<BaseTableCellModel>;
   table?: Partial<BaseTableModel>;
   context?: CellContextOverrides;
   zoom?: number;
}

function makeCell(overrides: Partial<BaseTableCellModel> = {}): BaseTableCellModel {
   return {
      cellData: "value",
      cellLabel: "value",
      row: 0,
      col: 0,
      hyperlinks: [],
      underline: false,
      drillOp: null,
      period: false,
      grouped: false,
      isImage: false,
      presenter: null,
      editable: false,
      editorType: null,
      options: [],
      dataPath: {
         level: 0,
         col: false,
         row: false,
         type: TableDataPathTypes.DETAIL,
         dataType: "String",
         path: [],
         index: 0,
         colIndex: 0,
      } as any,
      vsFormatModel: {
         foreground: "#000000",
         background: "#ffffff",
         font: "12px Arial",
         decoration: "",
         alpha: 1,
         hAlign: "",
         vAlign: "",
         justifyContent: "flex-start",
         alignItems: "stretch",
         border: { top: "", bottom: "", left: "", right: "" },
         wrapping: { whiteSpace: "", wordWrap: "", overflow: "" },
         top: 0,
         left: 0,
         zIndex: 1,
         bringToFrontEnabled: true,
         sendToBackEnabled: true,
         position: ""
      } as any,
      ...overrides,
   } as BaseTableCellModel;
}

function makeTable(overrides: Partial<BaseTableModel> = {}): BaseTableModel {
   return {
      absoluteName: "Table1",
      enabled: true,
      hasFlyover: false,
      dataTipAlpha: 0.8,
      editing: false,
      cubeType: null,
      objectType: "VSTable",
      rowCount: 2,
      headerRowCount: 1,
      colCount: 2,
      headerColCount: 1,
      dateComparisonDefined: false,
      dateComparisonEnabled: false,
      ...overrides,
   } as BaseTableModel;
}

function createComponent(overrides: VSTableCellTestOverrides = {}) {
   const renderer = {
      setStyle: vi.fn(),
      setAttribute: vi.fn(),
      removeAttribute: vi.fn(),
   };
   const elementRef = {
      nativeElement: {
         getBoundingClientRect: vi.fn(() => ({ right: 200 })),
      },
   };
   const dropdownSubject = new Subject<any>();
   const dropdownRef = {
      componentInstance: {
         onDateChange: dropdownSubject.asObservable(),
         date: null,
      },
      close: vi.fn(),
   };
   const dropdownService = {
      open: vi.fn(() => dropdownRef),
   };
   const viewsheetClientService = { runtimeId: "viewsheet-1" };
   const dataTipService = {
      isFrozen: vi.fn(() => false),
      unfreeze: vi.fn(),
      freeze: vi.fn(),
      hideDataTip: vi.fn(),
      showDataTip: vi.fn(),
   };
   const contextProvider = {
      viewer: true,
      preview: false,
      composer: false,
      binding: false,
      vsWizard: false,
      vsWizardPreview: false,
      ...overrides.context,
   };
   const debounceService = { debounce: vi.fn((_key: string, fn: () => void) => fn()) };
   const changeDetectionRef = { detectChanges: vi.fn(), markForCheck: vi.fn() };
   const popComponentService = {
      isPopComponent: vi.fn(() => false),
      isPopComponentVisible: vi.fn(() => false),
    };
   const zone = { run: (fn: any) => fn() };
   const zoomSubject = new BehaviorSubject<number>(overrides.zoom ?? 1);
   const scaleService = {
      getScale: () => zoomSubject.asObservable(),
      getCurrentScale: () => zoomSubject.getValue(),
   };

   const comp = new VSTableCell(
      renderer as any,
      elementRef as any,
      dropdownService as any,
      viewsheetClientService as any,
      dataTipService as any,
      contextProvider as any,
      debounceService as any,
      changeDetectionRef as any,
      popComponentService as any,
      zone as any,
      scaleService as any,
   );

   comp.cell = makeCell(overrides.cell);
   comp.table = makeTable(overrides.table);
   comp.viewsheet = {} as Viewsheet;

   return {
      comp,
      renderer,
      elementRef,
      dropdownService,
      dropdownSubject,
      dropdownRef,
      viewsheetClientService,
      dataTipService,
      contextProvider,
      debounceService,
      changeDetectionRef,
      popComponentService,
      zone,
      zoomSubject,
   };
}

describe("VSTableCell", () => {
   describe("presenter image url", () => {
      const originalRatio = window.devicePixelRatio;

      function setRatio(ratio: number) {
         Object.defineProperty(window, "devicePixelRatio", {value: ratio, configurable: true});
      }

      afterEach(() => setRatio(originalRatio));

      function presenterCell(zoom?: number) {
         const created = createComponent({
            cell: { row: 1, col: 2, presenter: "P" } as any,
            table: { genTime: 9 } as any,
            zoom,
         });
         created.comp.tableName = "Table1";
         created.comp.linkUri = "/";
         created.comp.width = 104;
         created.comp.height = 32;
         return created;
      }

      it("should keep the original url at a device pixel ratio and zoom of 1", () => {
         setRatio(1);
         const { comp } = presenterCell();

         expect(comp.presenter).toBe("/vs/table/presenter/Table1/1/2/100/30/viewsheet-1?9");
      });

      it("should size the image to the cell", () => {
         const { comp } = presenterCell();

         expect(comp.presenterWidth).toBe(100);
         expect(comp.presenterHeight).toBe(30);
      });

      it("should request the image at the device pixel ratio", () => {
         setRatio(2);
         const { comp } = presenterCell();

         expect(comp.presenter).toMatch(/viewsheet-1\?9&scale=2$/);
      });

      it("should request the image at the viewsheet zoom", () => {
         setRatio(1);
         const { comp } = presenterCell(1.4);

         expect(comp.presenter).toMatch(/viewsheet-1\?9&scale=2$/);
      });

      it("should combine the device pixel ratio and the zoom, limited to 3", () => {
         setRatio(2);
         const { comp } = presenterCell(1.2);

         expect(comp.presenter).toMatch(/viewsheet-1\?9&scale=3$/);
      });

      it("should refresh the OnPush cell when the zoom crosses a scale step", () => {
         setRatio(1);
         const { comp, zoomSubject, changeDetectionRef } = presenterCell();
         comp.updateCellType();
         changeDetectionRef.markForCheck.mockClear();

         zoomSubject.next(1.2);
         expect(changeDetectionRef.markForCheck).toHaveBeenCalledTimes(1);
         expect(comp.presenter).toMatch(/viewsheet-1\?9&scale=2$/);

         zoomSubject.next(1.4);
         expect(changeDetectionRef.markForCheck).toHaveBeenCalledTimes(1);
      });

      it("should not follow the zoom for a cell without a presenter image", () => {
         const { comp, zoomSubject, changeDetectionRef } = createComponent({
            cell: { cellLabel: "plain" },
         });
         comp.updateCellType();

         zoomSubject.next(1.4);

         expect(changeDetectionRef.markForCheck).not.toHaveBeenCalled();
      });

      it("should stop following the zoom once destroyed", () => {
         const { comp, zoomSubject, changeDetectionRef } = presenterCell();
         comp.updateCellType();
         comp.ngOnDestroy();
         changeDetectionRef.markForCheck.mockClear();

         zoomSubject.next(1.4);

         expect(changeDetectionRef.markForCheck).not.toHaveBeenCalled();
      });
   });

   describe("updateCellType", () => {
      it("should switch to input mode for selected embedded header cells", () => {
         const { comp, changeDetectionRef } = createComponent({
            cell: { cellLabel: "Edit me" },
            context: { viewer: true },
         });
         comp.isHeader = true;
         comp.isEmbedded = true;
         comp.nameable = true;
         comp.selected = true;
         comp.editing = true;

         comp.updateCellType();

         expect(comp.cellType).toBe(CellType.INPUT);
         expect(changeDetectionRef.detectChanges).toHaveBeenCalled();
      });

      it("should convert multiline labels to HTML", () => {
         const { comp } = createComponent({
            cell: { cellLabel: "Line 1\nLine 2" },
         });

         comp.updateCellType();

         expect(comp.htmlText).toBe("Line 1<br>Line 2");
         expect(comp.cellType).toBe(CellType.HTML);
      });
   });

   describe("Selection and links", () => {
      it("should emit onSelectCell when the cell is pressed", () => {
         const { comp } = createComponent();
         const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

         comp.onDown({ target: {}, stopPropagation: vi.fn(), preventDefault: vi.fn() } as any);

         expect(emitSpy).toHaveBeenCalledWith(expect.objectContaining({ target: {} }));
      });

      describe("touch", () => {
         const start = (x: number, y: number) =>
            ({ target: {}, touches: [{ clientX: x, clientY: y }] } as any);
         const end = (x: number, y: number) =>
            ({ target: {}, changedTouches: [{ clientX: x, clientY: y }] } as any);

         it("should not select on touchstart alone", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            comp.onTouchStart(start(10, 10));

            expect(emitSpy).not.toHaveBeenCalled();
         });

         it("should select on a short press that has not moved", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");
            const down = start(10, 10);

            comp.onTouchStart(down);
            comp.onTouchEnd(end(12, 13));

            expect(emitSpy).toHaveBeenCalledTimes(1);
            expect(emitSpy).toHaveBeenCalledWith(down);
         });

         // Angular keeps one handler per event name, and turnOnEditMode owns "touchend" (with
         // "dblclick"). A separate onTouchEnd HostListener was silently dropped in the browser
         // while tests that called it directly passed, so the tap must go through this entry.
         it("should select a short press when the browser calls the touchend handler", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            comp.onTouchStart(start(10, 10));
            comp.turnOnEditMode({ type: "touchend", ...end(11, 12) } as any);

            expect(emitSpy).toHaveBeenCalledTimes(1);
         });

         it("should not select from the touchend handler after the finger moved", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            comp.onTouchStart(start(10, 10));
            comp.turnOnEditMode({ type: "touchend", ...end(10, 80) } as any);

            expect(emitSpy).not.toHaveBeenCalled();
         });

         it("should not treat a dblclick as a touch end", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            comp.turnOnEditMode({ type: "dblclick" } as any);

            expect(emitSpy).not.toHaveBeenCalled();
         });

         it("should not select when the finger moved, as in a scroll", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            comp.onTouchStart(start(10, 10));
            comp.onTouchEnd(end(10, 60));

            expect(emitSpy).not.toHaveBeenCalled();
         });

         it("should not select a long press", () => {
            const now = vi.spyOn(Date, "now");
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            now.mockReturnValue(1000);
            comp.onTouchStart(start(10, 10));
            now.mockReturnValue(1800);
            comp.onTouchEnd(end(10, 10));
            now.mockRestore();

            expect(emitSpy).not.toHaveBeenCalled();
         });

         it("should not select after the touch is cancelled", () => {
            const { comp } = createComponent();
            const emitSpy = vi.spyOn(comp.onSelectCell, "emit");

            comp.onTouchStart(start(10, 10));
            comp.onTouchCancel();
            comp.onTouchEnd(end(10, 10));

            expect(emitSpy).not.toHaveBeenCalled();
         });
      });

      it("should emit link metadata on clickLink", () => {
         const { comp } = createComponent({
            cell: { hyperlinks: [{ href: "/detail" } as any] },
         });
         comp.numLinks = 1;
         const emitSpy = vi.spyOn(comp.onLinkClicked, "emit");
         const event = {
            button: 0,
            ctrlKey: false,
            metaKey: false,
            shiftKey: false,
            clientX: 11,
            clientY: 22,
            preventDefault: vi.fn(),
         } as any;

         comp.clickLink(event);

         expect(event.preventDefault).toHaveBeenCalled();
         expect(emitSpy).toHaveBeenCalledWith({
            hyperlinks: comp.cell.hyperlinks,
            xPos: 11,
            yPos: 22,
            numLinks: 1,
         });
      });

      it("should close the dropdown on destroy", () => {
         const { comp, dropdownRef } = createComponent();
         comp["dropdownRef"] = dropdownRef as any;

         comp.ngOnDestroy();

         expect(dropdownRef.close).toHaveBeenCalled();
      });
   });

   describe("Form editing", () => {
      it("should round integer input and emit rename in embedded mode", () => {
         const { comp } = createComponent({
            context: { viewer: false, preview: false },
         });
         comp.isEmbedded = true;
         const renameSpy = vi.spyOn(comp.rename, "emit");

         comp.changeFormInput("3.6", ColumnOptionType.INTEGER);

         expect(renameSpy).toHaveBeenCalledWith("4");
      });

      it("should emit formInputChanged outside embedded mode", () => {
         const { comp } = createComponent({
            context: { viewer: true, preview: false },
         });
         const emitSpy = vi.spyOn(comp.formInputChanged, "emit");

         comp.changeFormInput("abc");

         expect(emitSpy).toHaveBeenCalledWith("abc");
      });

      it("should select the first option when the cell has no value", () => {
         const { comp } = createComponent({
            cell: { cellData: null, options: ["first", "second"] },
         });
         const changeFormInputSpy = vi.spyOn(comp, "changeFormInput").mockImplementation(() => {});

         expect(comp.selectedOption).toBeNull();
         expect(changeFormInputSpy).toHaveBeenCalledWith("first");
      });

      it("should emit a timestamp string from updateDate", () => {
         const { comp } = createComponent();
         const emitSpy = vi.spyOn(comp.formInputChanged, "emit");
         const date = { year: 2024, month: 1, day: 2 };

         comp.updateDate(date);

         expect(emitSpy).toHaveBeenCalledWith(new Date(2024, 0, 2, 0, 0, 0, 0).getTime() + "");
      });

      it("should open the date picker and apply the chosen date", () => {
         const { comp, dropdownService, dropdownSubject } = createComponent({
            context: { viewer: true, preview: false },
            cell: {
               editable: true,
               editorType: ColumnOptionType.DATE,
               dataPath: { dataType: "Date", path: [], type: TableDataPathTypes.DETAIL } as any,
            },
         });
         comp.date = { year: 2024, month: 1, day: 1 };
         const emitSpy = vi.spyOn(comp.formInputChanged, "emit");
         const event = { pageX: 44, pageY: 55 } as any;

         comp.openCalendar(event);
         dropdownSubject.next({ year: 2024, month: 1, day: 3 });

         expect(dropdownService.open).toHaveBeenCalled();
         expect(emitSpy).toHaveBeenCalledWith(new Date(2024, 0, 3, 0, 0, 0, 0).getTime() + "");
      });

      it("should hand the owning table's viz mark to the calendar it opens", () => {
         const { comp, dropdownRef } = createComponent({
            table: { vizModern: true, vizDark: true },
         });

         comp.openCalendar({ pageX: 1, pageY: 2 } as any);

         expect((dropdownRef.componentInstance as any).vizModern).toBe(true);
         expect((dropdownRef.componentInstance as any).vizDark).toBe(true);
      });

      it("should open an unmarked table's calendar with no viz mark", () => {
         const { comp, dropdownRef } = createComponent();

         comp.openCalendar({ pageX: 1, pageY: 2 } as any);

         expect((dropdownRef.componentInstance as any).vizModern).toBe(false);
         expect((dropdownRef.componentInstance as any).vizDark).toBe(false);
      });
   });

   describe("Display getters", () => {
      it("should hide the drill icon when the cell is empty in a cube table", () => {
         const { comp } = createComponent({
            cell: { cellData: "", drillOp: "+" },
            table: { cubeType: "cube" },
         });

         expect(comp.drillVisible).toBe(false);
      });

      it("should show the drill icon for a drillable non-wizard cell", () => {
         const { comp } = createComponent({
            cell: { cellData: "value", drillOp: "+" },
            table: { cubeType: null },
         });

         expect(comp.drillVisible).toBe(true);
      });

      it("should report linked header visibility only when links exist", () => {
         const { comp } = createComponent({
            cell: { hyperlinks: [{ href: "/detail" } as any] },
         });
         comp.isEmbedded = false;
         comp.selected = false;
         comp.editing = false;
         comp.numLinks = 1;

         expect(comp.isShowLinkedHeader).toBe(true);
      });

      it("should request a presenter image that fits inside the cell's own padding", () => {
         const { comp } = createComponent({
            cell: {
               vsFormatModel: {
                  padding: { top: 4, left: 6, bottom: 4, right: 6 },
               } as any,
            },
         });
         comp.linkUri = "/";
         comp.tableName = "Table1";
         comp.width = 100;
         comp.height = 24;

         // 100 - (6 + 6) wide and 24 - (4 + 4) high
         expect(comp.presenter).toContain("/Table1/0/0/88/16/");
      });

      it("should also leave room for the cell's borders, so the image is not clipped", () => {
         const { comp } = createComponent({
            cell: {
               vsFormatModel: {
                  padding: { top: 4, left: 6, bottom: 4, right: 6 },
               } as any,
            },
         });
         comp.linkUri = "/";
         comp.tableName = "Table1";
         comp.width = 100;
         comp.height = 24;
         // what updateCell derives from 1px borders all round: the content box is 99 by 23
         comp.hBorderWidth = 1;
         comp.vBorderWidth = 1;

         // 100 - 1 - (6 + 6) wide and 24 - 1 - (4 + 4) high
         expect(comp.presenter).toContain("/Table1/0/0/87/15/");
      });

      it("should not take the borders off the image of a cell without padding of its own", () => {
         const { comp } = createComponent();
         comp.linkUri = "/";
         comp.tableName = "Table1";
         comp.width = 100;
         comp.height = 20;
         // a classic table's cell with 1px borders all round
         comp.hBorderWidth = 1;
         comp.vBorderWidth = 1;

         // 100 - 4 wide and 20 - 2 high, as before the borders were considered
         expect(comp.presenter).toContain("/Table1/0/0/96/18/");

         comp.width = 300;
         expect(comp.presenter).toContain("/Table1/0/0/296/18/");
      });

      it("should keep the default padding allowance for a cell without padding of its own", () => {
         const { comp } = createComponent();
         comp.linkUri = "/";
         comp.tableName = "Table1";
         comp.width = 100;
         comp.height = 24;

         // 100 - 4 wide and 24 - 2 high
         expect(comp.presenter).toContain("/Table1/0/0/96/22/");
      });

      it("should never request an image smaller than one pixel", () => {
         const { comp } = createComponent({
            cell: {
               vsFormatModel: {
                  padding: { top: 4, left: 6, bottom: 4, right: 6 },
               } as any,
            },
         });
         comp.linkUri = "/";
         comp.tableName = "Table1";
         comp.width = 8;
         comp.height = 6;

         expect(comp.presenter).toContain("/Table1/0/0/1/1/");
      });

      it("should format the cell height string for the current browser", () => {
         const { comp } = createComponent();
         comp.height = 40;
         comp.vBorderWidth = 6;

         expect(comp.getCellHeight(false)).toBe("34px");
      });

      it("should validate dates only for supported data path types", () => {
         const { comp } = createComponent({
            cell: {
               dataPath: {
                  dataType: "Long",
                  path: [],
                  type: TableDataPathTypes.DETAIL,
               } as any,
            },
         });

         expect(comp.isValidDate(new Date(2024, 0, 1), comp.cell)).toBe(true);
      });
   });
});

describe("VSTableCell selection outline (modern look)", () => {
   const range = new Map<number, number[]>([[1, [1, 2]], [2, [1, 2]]]);

   function selected(row: number, col: number, table: Partial<BaseTableModel> = {}) {
      const { comp } = createComponent({
         cell: { row, col },
         table: { vizModern: true, selectedData: range, lastSelected: {row: 2, column: 2},
                  ...table },
      });
      comp.selected = true;
      return comp;
   }

   it("marks only the outer sides of a range", () => {
      const tl = selected(1, 1);
      expect([tl.selEdgeTop, tl.selEdgeRight, tl.selEdgeBottom, tl.selEdgeLeft])
         .toEqual([true, false, false, true]);

      const br = selected(2, 2);
      expect([br.selEdgeTop, br.selEdgeRight, br.selEdgeBottom, br.selEdgeLeft])
         .toEqual([false, true, true, false]);
   });

   it("adds nothing without the modern mark or when the cell is not selected", () => {
      const classic = selected(1, 1, { vizModern: false });
      expect(classic.selEdgeTop || classic.selEdgeLeft).toBe(false);

      const unselected = selected(1, 1);
      unselected.selected = false;
      expect(unselected.selEdgeTop).toBe(false);
   });

   it("uses the header map for header cells", () => {
      const { comp } = createComponent({
         cell: { row: 0, col: 0 },
         table: { vizModern: true, selectedHeaders: new Map([[0, [0]]]), selectedData: range },
      });
      comp.selected = true;
      comp.isHeader = true;
      expect(comp.selEdgeTop && comp.selEdgeRight && comp.selEdgeBottom && comp.selEdgeLeft)
         .toBe(true);
   });
});

describe("VSTableCell capsule room (modern look)", () => {
   function drillCell(table: Partial<BaseTableModel>, width: number, sortSpace: string = "none",
                      drillOp: string = "+")
   {
      const { comp } = createComponent({
         cell: { cellData: "2022", drillOp },
         table: { cubeType: null, vizModern: true, ...table },
      });
      comp.width = width;
      comp.sortSpace = sortSpace;
      return comp;
   }

   it("keeps 28px at rest in a wide column for the drill chip alone", () => {
      expect(drillCell({}, 100).capsuleRoom).toEqual({ rest: 28, hover: 28 });
   });

   it("keeps 50px for the drill chip and the sort arrow", () => {
      expect(drillCell({}, 120, "always").capsuleRoom).toEqual({ rest: 50, hover: 50 });
   });

   it("takes the room only on hover in a narrow column", () => {
      expect(drillCell({}, 99).capsuleRoom).toEqual({ rest: 2, hover: 28 });
      expect(drillCell({}, 80, "hover").capsuleRoom).toEqual({ rest: 2, hover: 50 });
   });

   it("adds nothing without the modern mark, without a drill chip or in a drill-down-less cell", () => {
      expect(drillCell({ vizModern: false }, 100).capsuleRoom).toBeNull();
      expect(drillCell({}, 100, "always", null).capsuleRoom).toBeNull();
   });
});

// #84551: keyboard and screen-reader access to the drill chip and to a hyperlinked cell, modern look only
describe("VSTableCell keyboard access (#84551)", () => {
   // the server resolves _#(js:...) tokens and turns {0} into %s$0; the test does both by hand
   beforeEach(() => {
      vi.spyOn(Tool, "formatCatalogString").mockImplementation(
         (format: string, args: any[]) => format.replace(/^_#\(js:(.*)\)$/, "$1")
            .replace(/\{(\d)\}/g, (_m, i) => String(args[Number(i)])));
   });

   const el = {};
   const key = (k: string = "Enter") => ({ key: k, target: el, currentTarget: el, preventDefault: vi.fn(), stopPropagation: vi.fn() } as any);

   function drill(vizModern: boolean, drillOp: string = "+") {
      return createComponent({
         cell: { cellData: "2022", cellLabel: "2022", drillOp },
         // a plain table: no header columns, so no row/column suffix
         table: { vizModern, headerColCount: 0 },
      }).comp;
   }

   it("names the chip Expand or Collapse with the cell's value", () => {
      expect(drill(true, "+").drillLabel).toBe("Expand 2022");
      expect(drill(true, "-").drillLabel).toBe("Collapse 2022");
   });

   it("adds no name, role or key handling outside the modern look", () => {
      const comp = drill(false);
      const emit = vi.spyOn(comp.drillClicked, "emit");
      const event = key();

      expect(comp.a11yControls).toBe(false);
      expect(comp.drillLabel).toBeNull();
      comp.onDrillKey(event);
      expect(emit).not.toHaveBeenCalled();
      expect(event.preventDefault).not.toHaveBeenCalled();
   });

   it("drills on Enter and Space exactly as the click does, without scrolling the page", () => {
      const comp = drill(true);
      const emit = vi.spyOn(comp.drillClicked, "emit");
      const event = key();

      comp.onDrillKey(event);

      expect(emit).toHaveBeenCalledTimes(1);
      expect(event.preventDefault).toHaveBeenCalled();
   });

   function link(vizModern: boolean, viewer: boolean = true) {
      const t = createComponent({
         cell: { cellLabel: "Acme", cellData: "Acme", hyperlinks: [{ href: "/detail" } as any] },
         table: { vizModern },
         context: { viewer },
      });
      t.comp.numLinks = 1;
      t.comp.isEmbedded = false;
      t.comp.selected = false;
      t.comp.editing = false;
      t.elementRef.nativeElement.getBoundingClientRect =
         vi.fn(() => ({ left: 10, bottom: 40, right: 100 }));
      return t.comp;
   }

   it("makes a hyperlinked cell a named link in the viewer, modern look only", () => {
      expect(link(true).linkFocusable).toBe(true);
      expect(link(true).linkLabel).toBe("Acme");
      expect(link(false).linkFocusable).toBe(false);
      expect(link(true, false).linkFocusable).toBe(false);
   });

   it("opens the link on Enter, anchored under the cell", () => {
      const comp = link(true);
      const emit = vi.spyOn(comp.onLinkClicked, "emit");
      const event = key();

      comp.onLinkKey(event);

      expect(event.preventDefault).toHaveBeenCalled();
      expect(emit).toHaveBeenCalledWith({
         hyperlinks: comp.cell.hyperlinks, xPos: 10, yPos: 40, numLinks: 1,
         keyboardMenu: { returnFocus: el }
      });
   });

   it("opens the link on Space too, and not on other keys or with a modifier", () => {
      const comp = link(true);
      const emit = vi.spyOn(comp.onLinkClicked, "emit");

      comp.onLinkKey(key(" "));
      expect(emit).toHaveBeenCalledTimes(1);

      comp.onLinkKey(key("a"));
      comp.onLinkKey({ ...key(), shiftKey: true } as any);
      expect(emit).toHaveBeenCalledTimes(1);
   });

   it("does not run the link when Enter or Space is pressed on the drill chip inside it", () => {
      const comp = link(true);
      const emitLink = vi.spyOn(comp.onLinkClicked, "emit");
      const emitDrill = vi.spyOn(comp.drillClicked, "emit");
      const chip = {};
      const link$ = {};
      // the keydown reaches the link container from the chip: target is the chip, currentTarget the link
      const bubbled = { ...key(), target: chip, currentTarget: link$ } as any;

      comp.onDrillKey(key());
      comp.onLinkKey(bubbled);
      comp.onLinkKey({ ...bubbled, key: " " });

      expect(emitDrill).toHaveBeenCalledTimes(1);
      expect(emitLink).not.toHaveBeenCalled();
   });

   it("adds the field or row/column to the name of a crosstab header chip", () => {
      const row = createComponent({
         cell: { cellData: "2022", cellLabel: "2022", drillOp: "+", field: "Year", row: 2, col: 0 },
         table: { vizModern: true, headerRowCount: 1, headerColCount: 1 },
      }).comp;
      const col = createComponent({
         cell: { cellData: "2022", cellLabel: "2022", drillOp: "+", field: "2022", row: 0, col: 3 },
         table: { vizModern: true, headerRowCount: 1, headerColCount: 1 },
      }).comp;

      expect(row.drillLabel).toBe("Expand 2022, Year");
      expect(col.drillLabel).toBe("Expand 2022, column");
   });

   it("ignores Enter on a cell that is not a focusable link", () => {
      const comp = link(false);
      const emit = vi.spyOn(comp.onLinkClicked, "emit");
      comp.onLinkKey(key());
      expect(emit).not.toHaveBeenCalled();
   });
});
