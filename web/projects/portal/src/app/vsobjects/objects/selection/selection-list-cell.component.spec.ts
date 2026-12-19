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
import { type Mock } from "vitest";
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA, Renderer2 } from "@angular/core";
import { waitForAsync, ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule } from "@angular/forms";
import { BrowserModule, By } from "@angular/platform-browser";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { TestUtils } from "../../../common/test/test-utils";
import { TooltipIfDirective } from "../../../widget/tooltip/tooltip-if.directive";
import { InteractService } from "../../../widget/interact/interact.service";
import { InteractableDirective } from "../../../widget/interact/interactable.directive";
import { SelectionValueModel } from "../../model/selection-value-model";
import { VSFormatModel } from "../../model/vs-format-model";
import { VSSelectionListModel } from "../../model/vs-selection-list-model";
import { SelectionValue } from "../../../composer/data/vs/selection-value";
import { CellRegion } from "./cell-region";
import { SelectionListCell } from "./selection-list-cell.component";
import { VSSelection } from "./vs-selection.component";
import { ComposerContextProviderFactory, ContextProvider } from "../../context-provider.service";

describe("Selection List Cell Test", () => {
   /*
    * This file is intentionally kept intact — none of its tests have been migrated to TL specs.
    * The companion TL specs cover complementary, non-overlapping areas:
    *   selection-list-cell.component.interaction.tl.spec.ts — selectedCells setter,
    *     clickLabel routing, onDragStart, setMenuCell, resize events (new coverage)
    *   selection-list-cell.component.display.tl.spec.ts — getIconClass, ariaSelected,
    *     barY, setMeasureWidths/setTextWidths, height getters (new coverage)
    * Tests 1–7 (DOM rendering) and tests 8–32 (quick-switch, long-press, hover) are not
    * duplicated in TL specs because they test layout/animation behaviors already validated
    * end-to-end via the TestBed DOM approach here.
    */
   beforeAll(() => {
      vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
         font: "",
         measureText: (_text: string) => ({ width: 0 })
      } as any);
   });

   const createModel: () => SelectionValueModel = () => {
      return {
         formatIndex: 0,
         label: "AMG Logistics",
         level: 0,
         measureLabel: "19",
         measureValue: 0.6785714285714286,
         maxLines: 0,
         state: 8,
         value: "AMG Logistics",
         others: false,
         more: false,
         excluded: false,
         parentNode: null,
         path: null
      };
   };
   const createFormat: () => VSFormatModel = () => {
      return {
         alpha: 1,
         background: "",
         border: {
            bottom: null,
            left: null,
            right: null,
            top: null
         },
         decoration: "",
         font: "10px Roboto, Arial, verdana, arial, helvetica, sans-serif",
         foreground: "#2b2b2b",
         hAlign: "left",
         height: 0,
         left: 0,
         top: 0,
         vAlign: "top",
         justifyContent: "flex-start",
         alignItems: "stretch",
         width: 0,
         wrapping: {
            overflow: null,
            whiteSpace: "nowrap",
            wordWrap: null
         },
         zIndex: 0,
         bringToFrontEnabled: false,
         sendToBackEnabled: false,
         position: ""
      };
   };
   const createMeasureFormats: () => Map<string, VSFormatModel> = () => {
      return new Map([
         ["Measure Text0", TestUtils.createMockVSFormatModel()],
         ["Measure Bar0", TestUtils.createMockVSFormatModel()],
         ["Measure Bar(-)0", TestUtils.createMockVSFormatModel()]
      ]);
   };
   const createSelectionListModel: () => VSSelectionListModel = () => {
      return Object.assign({
         measureFormats: createMeasureFormats(),
         dropdown: true,
         hidden: true,
         listHeight: 3,
         cellHeight: 18,
         selectionList: null,
         sortType: 0,
         supportRemoveChild: true,
         adhocFilter: false,
         numCols: 1,
         titleRatio: 1,
         singleSelection: false,
         title: "title",
         titleVisible: true,
         titleFormat: TestUtils.createMockVSFormatModel(),
         showText: true,
         showBar: true,
         measure: "",
         barWidth: 0,
         textWidth: 0,
         showSubmitOnChange: false,
         submitOnChange: false,
         quickSwitchAllowed: false
      }, TestUtils.createMockVSObjectModel("VSSelectionList", "VSSelectionList1"));
   };
   let selectionListCell: SelectionListCell;
   let vsSelectionComponent: any;
   let selectionListController: any;
   let selectionTreeController: any;
   let interactService: any;
   let renderer: any;
   let cell: any;
   let fixture: ComponentFixture<SelectionListCell>;

   beforeEach(waitForAsync(() => {
      vsSelectionComponent = {
         getMarginSize: vi.fn(),
         setQuickSwitchHover: vi.fn(),
         clearQuickSwitchHoverIfOwner: vi.fn(),
         isQuickSwitchRetainTarget: vi.fn()
      };
      selectionListController = { getCellFormat: vi.fn() };
      selectionTreeController = { getCellFormat: vi.fn() };
      interactService = {
         notify: vi.fn(),
         addInteractable: vi.fn(),
         removeInteractable: vi.fn()
      };
      renderer = { listen: vi.fn(() => ({})) };

      vsSelectionComponent.model = createSelectionListModel();
      vsSelectionComponent.model.measureFormats["Measure Text0"] = TestUtils.createMockVSFormatModel();
      vsSelectionComponent.model.measureFormats["Measure Bar0"] = TestUtils.createMockVSFormatModel();
      vsSelectionComponent.model.measureFormats["Measure Bar(-)0"] = TestUtils.createMockVSFormatModel();
      selectionListController.getCellFormat.mockImplementation(() => createFormat());
      vsSelectionComponent.controller = selectionListController;
      vsSelectionComponent.getMarginSize.mockImplementation(() => 0);

      TestBed.configureTestingModule({
         imports: [ BrowserModule, HttpClientTestingModule, FormsModule, NgbModule,
            SelectionListCell, InteractableDirective ],
         providers: [
            { provide: VSSelection, useValue: vsSelectionComponent },
            { provide: Renderer2, useValue: renderer },
            { provide: ContextProvider, useFactory: ComposerContextProviderFactory },
            { provide: InteractService, useValue: interactService }
         ],
         schemas: [
            NO_ERRORS_SCHEMA
         ]
      }).compileComponents();
      fixture = TestBed.createComponent(SelectionListCell);
      selectionListCell = <SelectionListCell>fixture.componentInstance;
      selectionListCell.selectionValue = createModel();
      fixture.detectChanges();
   }));

   // #79566: the ellipsizing span clips itself, so it must carry the tooltipIf directive
   it("should wire tooltipIf on the label text span", () => {
      const span = fixture.debugElement.query(By.css("span.selection-value-text"));

      expect(span).not.toBe(null);
      expect(span.injector.get(TooltipIfDirective, null)).not.toBe(null);
   });

   // #82525: the label ellipsis belongs to the modern look only; classic clips silently
   describe("label text-overflow (#82525)", () => {
      const labelOverflow = () => {
         const span = fixture.debugElement.query(By.css("span.selection-value-text"));
         return (span.nativeElement as HTMLElement).style.textOverflow;
      };

      it("should clip silently by default (classic)", () => {
         expect(selectionListCell.vizModern).toBe(false);
         expect(labelOverflow()).toBe("clip");
      });

      it("should show an ellipsis when the assembly is modern", () => {
         selectionListCell.vizModern = true;
         fixture.detectChanges();

         expect(labelOverflow()).toBe("ellipsis");
      });

      it("should follow the cell's own vizModern when it changes back to classic", () => {
         selectionListCell.vizModern = true;
         fixture.detectChanges();
         selectionListCell.vizModern = false;
         fixture.detectChanges();

         expect(labelOverflow()).toBe("clip");
      });

      it("should apply to a tree cell the same way", () => {
         (<any>selectionListCell.vsSelectionComponent).model.objectType = "VSSelectionTree";
         selectionListCell.vizModern = true;
         fixture.detectChanges();

         expect(labelOverflow()).toBe("ellipsis");
      });

      it("should gate a list without measures the same way", () => {
         selectionListCell.showText = false;
         selectionListCell.showBar = false;
         selectionListCell.vizModern = true;
         fixture.detectChanges();

         expect(labelOverflow()).toBe("ellipsis");
         selectionListCell.vizModern = false;
         fixture.detectChanges();

         expect(labelOverflow()).toBe("clip");
      });
   });

   // #84634: state classes the modern cell overlay keys on. Selected and hover fills are drawn by the
   // stylesheet (selection-list-cell-states.spec.ts reads it); this block pins the markup contract.
   describe("modern cell state classes (#84634)", () => {
      const root = () => fixture.debugElement.query(By.css(".selection-list-cell")).nativeElement as HTMLElement;
      const viewer = () => new ContextProvider(true, false, false, false, false, false, false, false, false, false, false);
      const withState = (state: number, ctx = viewer()) => {
         selectionListCell.contextProvider = ctx;
         selectionListCell.selectionValue = { ...createModel(), state };
         fixture.detectChanges();
      };

      it("should mark a selected viewer cell as live and selected", () => {
         withState(SelectionValue.STATE_SELECTED);

         expect(root().classList).toContain("cell-live");
         expect(root().classList).toContain("cell-selected");
      });

      it("should mark a selected-but-excluded cell as selected too", () => {
         withState(SelectionValue.STATE_SELECTED | SelectionValue.STATE_EXCLUDED);

         expect(root().classList).toContain("cell-selected");
      });

      it("should leave included and excluded cells without the selected class", () => {
         withState(SelectionValue.STATE_INCLUDED);
         expect(root().classList).not.toContain("cell-selected");
         expect(root().classList).toContain("cell-live");

         withState(SelectionValue.STATE_EXCLUDED);
         expect(root().classList).not.toContain("cell-selected");
      });

      it("should keep included, excluded and selected distinguishable by icon shape, not colour", () => {
         const icon = (state: number) => {
            selectionListCell.selectionValue = { ...createModel(), state };
            return selectionListCell.getIconClass();
         };
         const icons = [SelectionValue.STATE_SELECTED, SelectionValue.STATE_INCLUDED, SelectionValue.STATE_EXCLUDED]
            .map(icon);

         expect(new Set(icons).size).toBe(3);
      });

      it("should draw no live or selected class in the composer", () => {
         withState(SelectionValue.STATE_SELECTED, new ContextProvider(false, false, false, false, false, false,
            false, false, false, false, false));

         expect(root().classList).not.toContain("cell-live");
         expect(root().classList).not.toContain("cell-selected");
      });

      it("should flag a cell whose format sets a background so the author colour wins", () => {
         withState(SelectionValue.STATE_SELECTED);
         expect(root().classList).not.toContain("has-format-bg");

         selectionListController.getCellFormat.mockImplementation(() => ({ ...createFormat(), background: "#ffeecc" }));
         selectionListCell.selectionValue = { ...createModel(), state: SelectionValue.STATE_SELECTED };
         selectionListCell.ngOnInit();
         fixture.detectChanges();

         expect(root().classList).toContain("has-format-bg");
         expect(root().style.backgroundColor).not.toBe("");
      });

      // #84650: the modern stylesheet dims the label of a cell carrying this class
      it("should mark only a plain excluded cell as excluded, and keep its icon and label elements", () => {
         withState(SelectionValue.STATE_EXCLUDED);
         expect(root().classList).toContain("cell-excluded");
         expect(root().querySelector(".selection-list-icon-layout")).not.toBeNull();
         expect(root().querySelector(".selection-list-cell-label")).not.toBeNull();

         withState(SelectionValue.STATE_SELECTED | SelectionValue.STATE_EXCLUDED);
         expect(root().classList).not.toContain("cell-excluded");

         withState(SelectionValue.STATE_INCLUDED);
         expect(root().classList).not.toContain("cell-excluded");

         withState(SelectionValue.STATE_SELECTED);
         expect(root().classList).not.toContain("cell-excluded");

         withState(0);
         expect(root().classList).not.toContain("cell-excluded");
      });

      it("should keep the excluded class together with the live class so the hover overlay still applies", () => {
         withState(SelectionValue.STATE_EXCLUDED);

         expect(root().classList).toContain("cell-live");
         expect(root().classList).not.toContain("cell-selected");
      });

      it("should not touch the cell height", () => {
         vsSelectionComponent.cellHeight = 18;
         withState(SelectionValue.STATE_SELECTED);

         expect(root().style.height).toBe("18px");
      });
   });

   // the label's own tooltipIf was never disabled in viewer/preview, where truncated names are seen
   it("should not disable the span tooltip in viewer mode", () => {
      selectionListCell.contextProvider =
         new ContextProvider(true, false, false, false, false, false, false, false, false, false, false);
      fixture.detectChanges();

      const span = fixture.debugElement.query(By.css("span.selection-value-text"));

      expect(selectionListCell.toggleEnabled).toBe(true);
      expect(span.injector.get(TooltipIfDirective).disableTooltipIf).toBeFalsy();
   });

   // Bug #10494 make sure selectionlist show text value properly.
   it("should show text value when 'Text' is set to true", () => new Promise<void>((done) => {
      selectionListCell.showText = true;
      fixture.detectChanges();

      fixture.whenStable().then(() => {
         cell = fixture.debugElement.query(By.css("div.selection-list-measure-text"));
         expect(cell).not.toBe(null);
         done();
      });
   }));

   it("should not show text value when 'Text' is set to false", () => new Promise<void>((done) => {
      selectionListCell.showText = false;
      fixture.detectChanges();

      fixture.whenStable().then(() => {
         fixture.detectChanges();
         cell = fixture.debugElement.query(By.css("div.selection-list-measure-text"));
         expect(cell).toBe(null);
         done();
      });
   }));

   // Bug #10050 make sure selectionlist bar is displayed properly.
   it("should show bar when 'Bar' is set to true", () => new Promise<void>((done) => {
      selectionListCell.showBar = true;
      fixture.detectChanges();

      fixture.whenStable().then(() => {
         cell = fixture.debugElement.query(By.css("div.selection-list-bar-outer"));
         expect(cell).not.toBe(null);
         done();
      });
   }));

   it("should not show bar when 'Bar' is set to false", () => new Promise<void>((done) => {
      selectionListCell.showBar = false;
      fixture.detectChanges();

      fixture.whenStable().then(() => {
         fixture.detectChanges();
         cell = fixture.debugElement.query(By.css("div.selection-list-bar-outer"));
         expect(cell).toBe(null);
         done();
      });
   }));

   // Bug #16317 use measure text format
   it("should use measure text format", () => new Promise<void>((done) => {
      vsSelectionComponent.model.showText = true;
      vsSelectionComponent.model.measureFormats["Measure Text0"].decoration = "underline line-through";
      selectionListCell.ngOnInit();
      fixture.detectChanges();

      fixture.whenStable().then(() => {
         fixture.detectChanges();
         cell = fixture.nativeElement.querySelector("div.selection-list-measure-text");
         expect(cell.style["text-decoration"]).toEqual("underline line-through");
         done();
      });
   }));

   //Bug #18047 should apply backgroud color on selection measure bar and text
   it("should set backgound color on selection measure bar and text", () => {
      vsSelectionComponent.model.showText = true;
      vsSelectionComponent.model.showBar = true;
      let vsformatModel = TestUtils.createMockVSFormatModel();
      vsformatModel.background = "rgba(255,255,0,1.0)";
      vsSelectionComponent.model.measureFormats["Measure Text0"] = vsformatModel;
      vsSelectionComponent.model.measureFormats["Measure Bar0"] = vsformatModel;
      selectionListCell.ngOnInit();
      fixture.detectChanges();
      fixture.detectChanges();

      let cellText = fixture.nativeElement.querySelector("div.selection-list-measure-text");
      let cellBar = fixture.nativeElement.querySelector("div.selection-list-bar-outer");
      expect(cellText.style["background-color"]).toBe("rgb(255, 255, 0)");
      expect(cellBar.style["background-color"]).toBe("rgb(255, 255, 0)");
   });

   describe("Quick-switch behavior", () => {
      const viewerContext = () =>
         new ContextProvider(true, false, false, false, false, false, false, false, false, false, false);

      // click() — switching path (quick-switch button or long-press)
      it("should emit { toggle: true, toggleAll: false } on switching click for a list cell", () => {
         selectionListCell.contextProvider = viewerContext();
         let emitted: any;
         selectionListCell.selectionStateChanged.subscribe(v => emitted = v);

         selectionListCell.click(new MouseEvent("click"), true);

         expect(emitted).toEqual({ toggle: true, toggleAll: false });
      });

      it("should emit { toggle: false, toggleAll: true } on switching click for a parent-ID tree cell", () => {
         selectionListCell.contextProvider = viewerContext();
         selectionListCell.isParentIDTree = true;
         let emitted: any;
         selectionListCell.selectionStateChanged.subscribe(v => emitted = v);

         selectionListCell.click(new MouseEvent("click"), true);

         expect(emitted).toEqual({ toggle: false, toggleAll: true });
      });

      // quickSwitchAllowed field — computed in updateModelInfo()
      it("should set quickSwitchAllowed to true in viewer context for a list assembly", () => {
         vsSelectionComponent.model.quickSwitchAllowed = true;
         selectionListCell.contextProvider = viewerContext();
         selectionListCell.ngOnInit();

         expect(selectionListCell.quickSwitchAllowed).toBe(true);
      });

      it("should set quickSwitchAllowed to false when not in viewer or preview", () => {
         vsSelectionComponent.model.quickSwitchAllowed = true;
         // Default context from ComposerContextProviderFactory: viewer=false, preview=false
         selectionListCell.ngOnInit();

         expect(selectionListCell.quickSwitchAllowed).toBe(false);
      });

      it("should set quickSwitchAllowed to true on mobile in viewer context", () => {
         vsSelectionComponent.model.quickSwitchAllowed = true;
         selectionListCell.contextProvider = viewerContext();
         selectionListCell.mobile = true;
         selectionListCell.ngOnInit();

         expect(selectionListCell.quickSwitchAllowed).toBe(true);
      });

      // Long-press timer cancellation
      it("should cancel the long-press timer on touchmove", () => {
         selectionListCell.contextProvider = viewerContext();
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         expect((selectionListCell as any).touchTimeout).not.toBeNull();

         selectionListCell.onTouchMove();

         expect((selectionListCell as any).touchTimeout).toBeNull();
      });

      it("should cancel the long-press timer on touchcancel", () => {
         selectionListCell.contextProvider = viewerContext();
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         expect((selectionListCell as any).touchTimeout).not.toBeNull();

         selectionListCell.onTouchCancel();

         expect((selectionListCell as any).touchTimeout).toBeNull();
      });

      // Post-long-press click suppression
      it("should suppress the real browser click that follows a long-press", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();
         const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");

         // Long-press: start timer, let it fire
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         vi.runAllTimers(); // fires → switching emit

         expect(emitSpy).toHaveBeenCalledWith({ toggle: true, toggleAll: false });
         emitSpy.mockClear();

         // Real browser click arrives when the finger lifts — should be suppressed
         selectionListCell.click(new MouseEvent("click"));

         expect(emitSpy).not.toHaveBeenCalled();
         vi.useRealTimers();
      });

      it("should not suppress a normal click that follows a regular tap", () => {
         selectionListCell.contextProvider = viewerContext();
         const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");

         // Normal tap: start timer, cancel before it fires
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         selectionListCell.onTouchEnd();

         selectionListCell.click(new MouseEvent("click"));

         expect(emitSpy).toHaveBeenCalled();
      });

      it("should not consume the suppression flag on a right-click after a long-press", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();
         const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");

         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         vi.runAllTimers(); // fires → switching emit
         emitSpy.mockClear();

         // Right-click arrives — must not consume the suppression flag
         selectionListCell.click(new MouseEvent("click", { button: 2 }));

         // The following left-click must still be suppressed
         selectionListCell.click(new MouseEvent("click"));
         expect(emitSpy).not.toHaveBeenCalled();
         vi.useRealTimers();
      });

      it("should reset the suppression flag when touchcancel fires after a long-press", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();
         const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");

         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         vi.runAllTimers(); // fires → switching emit
         emitSpy.mockClear();

         // OS intercepts (e.g. context menu) — touchcancel fires, browser click never arrives
         selectionListCell.onTouchCancel();

         // The next click (e.g. from mouse) must not be suppressed
         selectionListCell.click(new MouseEvent("click"));
         expect(emitSpy).toHaveBeenCalled();
         vi.useRealTimers();
      });

      // Tree-icon long-press: stale suppression flag cleanup
      it("should not toggle folder and should reset the suppression flag when a long-press fires on the tree icon", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();
         const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");
         vsSelectionComponent.controller.toggleNode = vi.fn();
         vsSelectionComponent.folderToggled = vi.fn();

         // Long-press fires
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         vi.runAllTimers(); // fires → switching emit
         emitSpy.mockClear();

         // Browser synthesizes click on tree icon — toggleFolder is called
         selectionListCell.toggleFolder(new MouseEvent("click"));

         // Folder must not have toggled (long-press already acted)
         expect(vsSelectionComponent.controller.toggleNode).not.toHaveBeenCalled();

         // The suppression flag must be cleared — next mouse click must NOT be suppressed
         selectionListCell.click(new MouseEvent("click"));
         expect(emitSpy).toHaveBeenCalled();
         vi.useRealTimers();
      });

      // Tree-icon long-press: synthesized click consumed by click() leaves stale longPressFired
      it("should toggle folder on a mouse click even when longPressFired is stale after a non-folder long-press", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();
         const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");
         vsSelectionComponent.controller.toggleNode = vi.fn();
         vsSelectionComponent.folderToggled = vi.fn();

         // Long-press fires on a non-folder cell (e.g. the selection icon)
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockEvent);
         vi.runAllTimers(); // fires → switching emit
         emitSpy.mockClear();

         // Synthesized click lands on the selection icon, not the tree icon — click() consumes
         // suppressNextClick but does NOT (before the fix) clear longPressFired
         selectionListCell.click(new MouseEvent("click"));
         expect(emitSpy).not.toHaveBeenCalled(); // suppressed as expected

         // Subsequent mouse click on the folder toggle must NOT be blocked by stale longPressFired
         selectionListCell.toggleFolder(new MouseEvent("click"));
         expect(vsSelectionComponent.controller.toggleNode).toHaveBeenCalled();

         vi.useRealTimers();
      });

      // Bubbling path: click() stopPropagation prevents label-container selectRegion call
      it("should stop event propagation when suppressing the click after a long-press", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();

         const mockTouchEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockTouchEvent);
         vi.runAllTimers(); // fires long-press

         const clickEvent = new MouseEvent("click");
         const stopPropSpy = vi.spyOn(clickEvent, "stopPropagation");

         selectionListCell.click(clickEvent);

         expect(stopPropSpy).toHaveBeenCalled();
         vi.useRealTimers();
      });

      // Direct-hit path: selectRegion() guard suppresses a synthesized click landing on the
      // label-container or measure areas directly, without click() or toggleFolder() clearing
      // the flag first.
      it("should not emit regionClicked when a long-press synthesized click lands directly on a selectRegion target", () => {
         vi.useFakeTimers();
         selectionListCell.contextProvider = viewerContext();
         const regionSpy = vi.spyOn(selectionListCell.regionClicked, "emit");

         const mockTouchEvent = { touches: [{}] } as unknown as TouchEvent;
         selectionListCell.onTouchStart(mockTouchEvent);
         vi.runAllTimers(); // fires long-press

         // Synthesized click lands directly on the label-container (no child handler fires first)
         selectionListCell.selectRegion(new MouseEvent("click"), CellRegion.LABEL);

         expect(regionSpy).not.toHaveBeenCalled();

         // Flags must be cleared — next real mouse click must go through normally
         selectionListCell.selectRegion(new MouseEvent("click"), CellRegion.LABEL);
         expect(regionSpy).toHaveBeenCalled();

         vi.useRealTimers();
      });

      // Mobile non-max-mode guard
      it("should not start the long-press timer in non-max-mode on mobile", () => {
         selectionListCell.mobile = true;
         selectionListCell.maxMode = false;
         const mockEvent = { touches: [{}] } as unknown as TouchEvent;

         selectionListCell.onTouchStart(mockEvent);

         expect((selectionListCell as any).touchTimeout).toBeNull();
      });

      // alt+click → overlay update (Bug #74380)
      it("should call setQuickSwitchHover with negated singleSelection on alt+click when quickSwitchAllowed", () => {
         vsSelectionComponent.model.quickSwitchAllowed = true;
         selectionListCell.contextProvider = viewerContext();
         selectionListCell.ngOnInit();
         (vsSelectionComponent.setQuickSwitchHover as Mock).mockClear();

         const altClick = new MouseEvent("click", { altKey: true });
         selectionListCell.click(altClick);

         expect(vsSelectionComponent.setQuickSwitchHover).toHaveBeenCalledWith(
            selectionListCell.cell?.nativeElement ?? null,
            !selectionListCell.singleSelection,
            expect.any(Function)
         );
      });

      it("should not call setQuickSwitchHover on alt+click when quickSwitchAllowed is false", () => {
         vsSelectionComponent.model.quickSwitchAllowed = false;
         selectionListCell.contextProvider = viewerContext();
         selectionListCell.ngOnInit();
         (vsSelectionComponent.setQuickSwitchHover as Mock).mockClear();

         const altClick = new MouseEvent("click", { altKey: true });
         selectionListCell.click(altClick);

         expect(vsSelectionComponent.setQuickSwitchHover).not.toHaveBeenCalled();
      });

      it("should not call setQuickSwitchHover on a normal click without alt key", () => {
         vsSelectionComponent.model.quickSwitchAllowed = true;
         selectionListCell.contextProvider = viewerContext();
         selectionListCell.ngOnInit();
         (vsSelectionComponent.setQuickSwitchHover as Mock).mockClear();

         selectionListCell.click(new MouseEvent("click"));

         expect(vsSelectionComponent.setQuickSwitchHover).not.toHaveBeenCalled();
      });

      describe("hover delegation (onMouseEnter / onMouseLeave)", () => {
         beforeEach(() => {
            selectionListCell.contextProvider = viewerContext();
            (vsSelectionComponent.setQuickSwitchHover as Mock).mockClear();
            (vsSelectionComponent.clearQuickSwitchHoverIfOwner as Mock).mockClear();
            (vsSelectionComponent.isQuickSwitchRetainTarget as Mock).mockClear();
         });

         it("should hide overlay on enter when quickSwitchAllowed is false", () => {
            vsSelectionComponent.model.quickSwitchAllowed = false;
            selectionListCell.ngOnInit();

            selectionListCell.onMouseEnter();

            expect(vsSelectionComponent.setQuickSwitchHover).toHaveBeenCalledWith(null, false, null);
         });

         it("should show overlay with cell element and callback on enter when quickSwitchAllowed is true", () => {
            vsSelectionComponent.model.quickSwitchAllowed = true;
            selectionListCell.ngOnInit();
            expect(selectionListCell.quickSwitchAllowed).toBe(true);

            selectionListCell.onMouseEnter();

            const [cellArg, singleArg, callbackArg] =
               (vsSelectionComponent.setQuickSwitchHover as Mock).mock.calls[0];
            expect(cellArg).not.toBeNull();
            expect(singleArg).toBe(selectionListCell.singleSelection);
            expect(typeof callbackArg).toBe("function");
         });

         it("should invoke the quick-switch callback when the callback from onMouseEnter is called", () => {
            vsSelectionComponent.model.quickSwitchAllowed = true;
            selectionListCell.ngOnInit();
            const emitSpy = vi.spyOn(selectionListCell.selectionStateChanged, "emit");

            selectionListCell.onMouseEnter();

            const callbackArg =
               (vsSelectionComponent.setQuickSwitchHover as Mock).mock.calls[0][2];
            callbackArg();

            expect(emitSpy).toHaveBeenCalledWith({ toggle: true, toggleAll: false });
         });

         it("should retain overlay on leave when relatedTarget is in the retain zone", () => {
            vsSelectionComponent.isQuickSwitchRetainTarget.mockReturnValue(true);

            selectionListCell.onMouseLeave(new MouseEvent("mouseleave"));

            expect(vsSelectionComponent.setQuickSwitchHover).not.toHaveBeenCalled();
         });

         it("should hide overlay on leave when relatedTarget is outside the retain zone", () => {
            vsSelectionComponent.isQuickSwitchRetainTarget.mockReturnValue(false);

            selectionListCell.onMouseLeave(new MouseEvent("mouseleave"));

            expect(vsSelectionComponent.setQuickSwitchHover).toHaveBeenCalledWith(null, false, null);
         });

         it("should clear overlay ownership on destroy", () => {
            selectionListCell.ngOnDestroy();

            expect(vsSelectionComponent.clearQuickSwitchHoverIfOwner).toHaveBeenCalled();
         });
      });
   });

   //Bug #18841 should apply border on selection tree
   it("should apply border format on selection tree", () => { // broken
      let vsformats = TestUtils.createMockVSFormatModel();
      vsformats.border = {
         top: "2px solid #ff00ff",
         left: "2px solid #ff00ff",
         right: "2px solid #ff00ff",
         bottom: "2px solid #ff00ff"
      };

      selectionTreeController.getCellFormat.mockImplementation(() => vsformats);
      vsSelectionComponent.controller = selectionTreeController;
      vsSelectionComponent.getMarginSize.mockImplementation(() => 0);

      vsSelectionComponent.model = TestUtils.createMockVSSelectionTreeModel("trees");
      vsSelectionComponent.model.root = {
         formatIndex: -1,
         lavel: -1,
         state: 0,
         label: null,
         value: null,
         selectionList: {
            formats: [vsformats],
            selectionValues: [{
               label: "USA East",
               level: 0,
               path: "null/USA East",
               value: "USA East",
               selectionList: {
                  formats: null,
                  selectionValues: [{
                     label: "CA",
                     level: 1,
                     path: "null/USA East/CA",
                     value: "CA"
                  }]
               }
            }]
         }
      };
      selectionListCell.cellFormat = vsformats;
      fixture.detectChanges();
      fixture.detectChanges();

      let listCell = fixture.debugElement.queryAll(By.css("div.selection-list-cell"))[0];
      // expect(listCell.styles).toBeFalsy();
      expect(listCell.styles["border-bottom-width"]).toBe("2px");
      expect(listCell.styles["border-bottom-style"]).toBe("solid");
      // jsdom 26+ normalizes hex colors to rgb() form when read back from styles.
      expect(listCell.styles["border-bottom-color"]).toBe("rgb(255, 0, 255)");
   });

   // Bug #79407 the HTML label must go through Angular's sanitizer (real DomSanitizer here).
   describe("HTML label sanitization (Bug #79407)", () => {
      const renderLabel = (label: string): HTMLElement => {
         selectionListCell.selectionValue = Object.assign(createModel(), { label, value: label });
         selectionListCell.ngOnChanges({} as any);
         fixture.detectChanges();
         return fixture.nativeElement as HTMLElement;
      };

      it("should strip the onerror attribute from an <img> label", () => {
         const root = renderLabel("Acme<img src=x onerror=\"window.__xss=1\">");
         const img = root.querySelector(".selection-value img");

         expect(img).not.toBeNull();
         expect(img.hasAttribute("onerror")).toBe(false);
         expect(root.querySelector(".selection-value").innerHTML).not.toContain("onerror");
      });

      it("should drop javascript: hrefs and inline style from a label", () => {
         const root = renderLabel("<a href=\"javascript:alert(1)\" style=\"color:red\">go</a>");
         const a = root.querySelector(".selection-value a");

         expect(a).not.toBeNull();
         expect(a.getAttribute("href") || "").not.toMatch(/^javascript:/i);
         expect(a.hasAttribute("style")).toBe(false);
      });

      it("should still render simple markup", () => {
         const root = renderLabel("<b>bold</b><br><i>it</i>");

         expect(root.querySelector(".selection-value b").textContent).toBe("bold");
         expect(root.querySelector(".selection-value i").textContent).toBe("it");
         expect(root.querySelector(".selection-value br")).not.toBeNull();
      });

      it("should keep a plain-text label as text", () => {
         const root = renderLabel("a < b & c");

         expect(selectionListCell.htmlLabel).toBeNull();
         expect(root.querySelector(".selection-value").textContent).toContain("a < b & c");
      });

      it("should render a leading <script> label as inert text", () => {
         const root = renderLabel("<script>window.__xss=2</script>x");

         expect(root.querySelector("script")).toBeNull();
      });
   });
});
