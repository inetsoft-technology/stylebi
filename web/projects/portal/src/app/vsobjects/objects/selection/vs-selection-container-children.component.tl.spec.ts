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
 * VSSelectionContainerChildren - single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] - vsObject setter and service subscriptions initialize actions and cached layout
 *   Group 2 [Risk 3] - drag/drop flows: internal reorder, viewer tableBinding insert, invalid drop payload
 *   Group 3 [Risk 2] - drag helpers and context-menu/remove-child delegation
 *   Group 4 [Risk 2] - keyNavigation forwarding/focus and layout helper methods
 *
 * Confirmed bugs (it.fails): none
 *
 * Out of scope:
 *   - focusSub teardown: component has no ngOnDestroy hook, so this is a broader lifecycle bug candidate
 *     that should be handled alongside keyboard-navigation cleanup work.
 *
 * Mocking strategy:
 *   - no direct HttpClient usage here; trap and viewsheet services are stubbed
 *   - imported standalone children/directive are replaced with lightweight stubs
 */

import { Component, Directive, EventEmitter, Input, NO_ERRORS_SCHEMA, Output } from "@angular/core";
import { render } from "@testing-library/angular";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subject } from "rxjs";

import { Tool } from "../../../../../../shared/util/tool";
import { TestUtils } from "../../../common/test/test-utils";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { OutOfZoneDirective } from "../../../widget/directive/out-of-zone.directive";
import { DomService } from "../../../widget/dom-service/dom.service";
import { AssemblyActionFactory } from "../../action/assembly-action-factory.service";
import { CurrentSelection } from "./current-selection.component";
import { SelectionContainerChildrenService } from "./services/selection-container-children.service";
import { VSRangeSlider } from "../range-slider/vs-range-slider.component";
import { VSSelection } from "./vs-selection.component";
import { ContextProvider } from "../../context-provider.service";
import { VSTrapService } from "../../util/vs-trap.service";
import { FocusObjectEventModel } from "../../model/focus-object-event-model";
import { NavigationKeys } from "../navigation-keys";
import { OuterSelection, VSSelectionContainerModel } from "../../model/vs-selection-container-model";
import { VSObjectModel } from "../../model/vs-object-model";
import { VSSelectionContainerChildren } from "./vs-selection-container-children.component";

@Directive({
   selector: "[outOfZone]",
   standalone: true,
})
class OutOfZoneDirectiveStub {
   @Output() onDragover = new EventEmitter<any>();
}

@Component({
   selector: "current-selection",
   template: "",
   standalone: true,
})
class CurrentSelectionStub {
   @Input() selection: any;
   @Input() model: any;
   @Input() titleHeight: number;
   @Input() titleFormat: any;
   @Input() titleRatio: number;
   @Input() actions: any;
   @Input() draggable: boolean;
}

@Component({
   selector: "vs-range-slider",
   template: "",
   standalone: true,
})
class VSRangeSliderStub {
   @Input() actions: any;
   @Input() model: any;
   @Input() vsInfo: any;
   @Input() keyNavigation: any;
}

@Component({
   selector: "vs-selection",
   template: "",
   standalone: true,
   providers: [{ provide: VSSelection, useExisting: VSSelectionStub }],
})
class VSSelectionStub {
   onShow = vi.fn();
   onHide = vi.fn();
   @Input() actions: any;
   @Input() model: any;
   @Input() vsInfo: any;
   @Input() keyNavigation: any;
}

function makeSelectionChild(
   name: string,
   objectType: VSObjectModel["objectType"] = "VSSelectionList",
   overrides: Partial<VSObjectModel> = {},
): VSObjectModel {
   return Object.assign(TestUtils.createMockVSObjectModel(objectType, name), {
      absoluteName: name,
      objectType,
      titleFormat: { height: 24 },
      objectFormat: {
         ...TestUtils.createMockVSFormatModel(),
         width: 120,
         height: 36,
      },
      dropdown: false,
   }, overrides);
}

function makeOuterSelection(name: string, overrides: Partial<OuterSelection> = {}): OuterSelection {
   return {
      name,
      title: name,
      value: name,
      ...overrides,
   };
}

function makeVsObject(overrides: Partial<VSSelectionContainerModel> = {}): VSSelectionContainerModel {
   return Object.assign(TestUtils.createMockVSSelectionContainerModel("SelectionContainer1"), {
      absoluteName: "SelectionContainer1",
      titleVisible: true,
      titleRatio: 0.5,
      dataRowHeight: 22,
      outerSelections: [],
      childObjects: [],
      supportRemoveChild: true,
      objectFormat: {
         ...TestUtils.createMockVSFormatModel(),
         top: 10,
         left: 20,
         width: 300,
         height: 180,
         zIndex: 3,
         font: "12px Arial",
         border: {
            top: "1px solid #111",
            left: "2px solid #111",
            right: "3px solid #111",
            bottom: "4px solid #111",
         },
      },
      titleFormat: { height: 30 },
   }, overrides);
}

async function renderComponent(opts: {
   model?: VSSelectionContainerModel;
   viewer?: boolean;
   preview?: boolean;
   mobile?: boolean;
} = {}) {
   const childUpdateSubject = new Subject<number>();
   const childModelUpdateSubject = new Subject<any>();
   const viewsheetClient = {
      runtimeId: "runtime-1",
      sendEvent: vi.fn(),
      commands: new Subject<any>().asObservable(),
   };
   const actionFactory = {
      createActions: vi.fn((model: VSObjectModel | undefined) => ({ actionFor: model?.absoluteName })),
      createCurrentSelectionActions: vi.fn(() => ({ type: "current-selection-action" })),
   };
   const selectionContainerChildrenService = {
      onChildUpdate: childUpdateSubject.asObservable(),
      onChildModelUpdate: childModelUpdateSubject.asObservable(),
      updateChild: vi.fn(),
      updateChildModel: vi.fn(),
   };
   const trapService = { checkTrap: vi.fn() };
   const context = {
      viewer: opts.viewer ?? false,
      preview: opts.preview ?? false,
   };
   const containerRef = {
      getBoundingClientRect: vi.fn(() => ({ top: 15, left: 25 })),
   };
   const placeholderDragElementModel = {
      height: 0,
      text: "",
      top: 0,
      left: 0,
      width: 0,
      font: "",
      visible: false,
   };

   vi.spyOn(GuiTool, "measureScrollbars").mockReturnValue(12);
   vi.spyOn(GuiTool, "measureText").mockReturnValue(96);
   vi.spyOn(GuiTool, "setDragImage").mockResolvedValue();
   vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(!!opts.mobile);

   const { fixture } = await render(VSSelectionContainerChildren, {
      providers: [
         { provide: ViewsheetClientService, useValue: viewsheetClient },
         { provide: AssemblyActionFactory, useValue: actionFactory },
         { provide: SelectionContainerChildrenService, useValue: selectionContainerChildrenService },
         { provide: ContextProvider, useValue: context },
         { provide: VSTrapService, useValue: trapService },
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: DomService, useValue: {} },
      ],
      componentInputs: {
      vsInfo: { isAssemblyFocused: vi.fn(() => false) },
         runtimeId: "runtime-1",
         containerRef,
         placeholderDragElementModel,
         vsObject: opts.model ?? makeVsObject(),
      },
      importOverrides: [
         { replace: OutOfZoneDirective, with: OutOfZoneDirectiveStub },
         { replace: CurrentSelection, with: CurrentSelectionStub },
         { replace: VSRangeSlider, with: VSRangeSliderStub },
         { replace: VSSelection, with: VSSelectionStub },
      ],
      schemas: [NO_ERRORS_SCHEMA],
   });

   return {
      comp: fixture.componentInstance,
      fixture,
      childUpdateSubject,
      childModelUpdateSubject,
      viewsheetClient,
      actionFactory,
      trapService,
      placeholderDragElementModel,
   };
}

afterEach(() => vi.restoreAllMocks());

describe("VSSelectionContainerChildren - setter and subscriptions", () => {
   it("should create child actions and cache layout metrics when vsObject is assigned", async () => {
      const model = makeVsObject({
         outerSelections: [makeOuterSelection("Current Selection")],
         childObjects: [
            makeSelectionChild("SelectionA"),
            makeSelectionChild("SliderB", "VSRangeSlider"),
         ],
      });
      const { comp, actionFactory } = await renderComponent({ model });

      expect(actionFactory.createActions).toHaveBeenCalledWith(model.childObjects[0]);
      expect(actionFactory.createActions).toHaveBeenCalledWith(model.childObjects[1]);
      expect(actionFactory.createCurrentSelectionActions).toHaveBeenCalledTimes(1);
      expect(comp.childActions).toEqual([
         { actionFor: "SelectionA" },
         { actionFor: "SliderB" },
      ]);
      expect(comp.currentSelectionActions).toEqual([{ type: "current-selection-action" }]);
      expect(comp.cachedBodyHeight).toBe(150);
      expect(comp.cachedBodyTop).toBe(40);
      expect(comp.cachedBodyLeft).toBe(20);
      expect(comp.cachedBodyWidth).toBe(300);
      expect(comp.cachedInnerWidth).toBe(295);
   });

   it("should bind each out-selection row height to the model value", async () => {
      const model = makeVsObject({
         dataRowHeight: 30,
         outerSelections: [makeOuterSelection("StateFilter"), makeOuterSelection("CityFilter")],
      });
      const { fixture } = await renderComponent({ model });
      const rows = fixture.debugElement.queryAll(By.directive(CurrentSelectionStub));

      expect(rows.length).toBe(2);
      rows.forEach(r => expect(r.componentInstance.titleHeight).toBe(30));
   });

   it("should refresh a child action when onChildUpdate emits an index", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("SelectionA"), makeSelectionChild("SelectionB")],
      });
      const { comp, childUpdateSubject, actionFactory } = await renderComponent({ model });

      actionFactory.createActions.mockClear();
      childUpdateSubject.next(1);

      expect(actionFactory.createActions).toHaveBeenCalledWith(model.childObjects[1]);
      expect(comp.childActions[1]).toEqual({ actionFor: "SelectionB" });
   });

   it("should replace the current model when onChildModelUpdate emits", async () => {
      const oldModel = makeVsObject({ childObjects: [makeSelectionChild("OldChild")] });
      const newModel = makeVsObject({
         absoluteName: "SelectionContainer2",
         childObjects: [makeSelectionChild("NewChild")],
      });
      const { comp, childModelUpdateSubject } = await renderComponent({ model: oldModel });

      childModelUpdateSubject.next(newModel);

      expect(comp.vsObject.absoluteName).toBe("SelectionContainer2");
      expect(comp.childActions[0]).toEqual({ actionFor: "NewChild" });
   });
});

describe("VSSelectionContainerChildren - delegation helpers", () => {
   it("should prevent default, stop propagation, and emit the context-menu payload", async () => {
      const { comp } = await renderComponent();
      const preventDefault = vi.fn();
      const stopPropagation = vi.fn();
      const emitted: Array<{ actions: unknown; event: unknown }> = [];

      comp.containerChildContextMenu.subscribe(value => emitted.push(value));
      comp.showContextMenu({ preventDefault, stopPropagation } as any, { id: "menu-actions" } as any);

      expect(preventDefault).toHaveBeenCalled();
      expect(stopPropagation).toHaveBeenCalled();
      expect(emitted).toEqual([{ actions: { id: "menu-actions" }, event: { preventDefault, stopPropagation } }]);
   });

   it("should send a remove event and remove the target child when more than one child exists", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1"), makeSelectionChild("Child2")],
      });
      const { comp, viewsheetClient } = await renderComponent({ model });

      comp.onRemoveChild(0);

      expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/objects/remove",
         expect.any(Object),
      );
      expect(comp.vsObject.childObjects.map(child => child.absoluteName)).toEqual(["Child2"]);
      expect(comp.childActions).toEqual([{ actionFor: "Child2" }]);
   });

   it("should clear child arrays when the last child is removed", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("OnlyChild")],
      });
      const { comp } = await renderComponent({ model });

      comp.onRemoveChild(0);

      expect(comp.vsObject.childObjects).toEqual([]);
      expect(comp.childActions).toEqual([]);
   });
});

describe("VSSelectionContainerChildren - drag helpers", () => {
   it("should populate placeholder state for current-selection drag starts", async () => {
      const model = makeVsObject({
         outerSelections: [makeOuterSelection("Current Selection A")],
      });
      const { comp, placeholderDragElementModel } = await renderComponent({ model });
      const dataTransfer = { getData: vi.fn(() => ""), setData: vi.fn() };

      comp.onDragStart({ pageX: 140, pageY: 90, dataTransfer } as any, 0, true);

      expect(placeholderDragElementModel.height).toBe(22);
      expect(placeholderDragElementModel.text).toBe("Current Selection A");
      expect(placeholderDragElementModel.top).toBe(76);
      expect(placeholderDragElementModel.left).toBe(116);
      expect(placeholderDragElementModel.width).toBe(96);
      expect(placeholderDragElementModel.visible).toBe(true);
      expect(dataTransfer.setData).not.toHaveBeenCalled();
      expect(comp.childDragModel).toEqual(expect.objectContaining({
         dragging: true,
         fromIndex: 0,
         isCurrentSelection: true,
         isContainerChild: true,
      }));
   });

   it("should write transfer data and child placeholder state for child drag starts", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("ChildA")],
      });
      const { comp, placeholderDragElementModel } = await renderComponent({ model });
      const dataStore: Record<string, string> = {};
      const dataTransfer = {
         getData: vi.fn((key: string) => dataStore[key] ?? ""),
         setData: vi.fn((key: string, value: string) => {
            dataStore[key] = value;
         }),
      };

      comp.onDragStart({ pageX: 140, pageY: 90, dataTransfer } as any, 0, false);

      expect(placeholderDragElementModel.height).toBe(24);
      expect(placeholderDragElementModel.text).toBe("ChildA");
      expect(JSON.parse(dataStore.text)).toEqual(expect.objectContaining({
         dragName: ["tableBinding"],
         objectName: "ChildA",
         container: "SelectionContainer1",
       }));
      expect(comp.childDragModel).toEqual(expect.objectContaining({
         dragging: true,
         fromIndex: 0,
         isCurrentSelection: false,
         isContainerChild: true,
      }));
   });

   it("should move the placeholder while dragging and reset it on drag end", async () => {
      const { comp, placeholderDragElementModel } = await renderComponent();
      comp.childDragModel = {
         dragging: true,
         eventX: 50,
         eventY: 60,
         originalX: 20,
         originalY: 30,
         isContainerChild: true,
      } as any;
      placeholderDragElementModel.visible = true;

      comp.onDrag({ pageX: 65, pageY: 78 } as any);

      expect(placeholderDragElementModel.left).toBe(35);
      expect(placeholderDragElementModel.top).toBe(48);

      comp.onDragEnd({} as any);

      expect(comp.childDragModel.dragging).toBe(false);
      expect(comp.childDragModel.isContainerChild).toBe(false);
      expect(placeholderDragElementModel.visible).toBe(false);
   });
});

describe("VSSelectionContainerChildren - drop flows", () => {
   it("should send a move-child event for internal drops when fromIndex and toIndex differ", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1"), makeSelectionChild("Child2")],
      });
      const { comp, viewsheetClient } = await renderComponent({ model });
      const stopPropagation = vi.fn();

      comp.childDragModel = {
         dragging: true,
         isContainerChild: true,
         fromIndex: 0,
         toIndex: 1,
         isCurrentSelection: false,
      } as any;

      comp.onDrop({ preventDefault: vi.fn(), stopPropagation } as any);

      expect(stopPropagation).toHaveBeenCalled();
      expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
         "/events/selectionContainer/moveChild/SelectionContainer1",
         expect.objectContaining({ fromIndex: 0, toIndex: 1, currentSelection: false }),
      );
   });

   it("should send an insert-child event when a viewer tableBinding drop passes trap checking", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1")],
      });
      const { comp, trapService, viewsheetClient } = await renderComponent({ model, viewer: true });

         trapService.checkTrap.mockImplementation(
            (_info: unknown, continueFn?: () => void) => continueFn?.(),
         );
      comp.onDrop({
         preventDefault: vi.fn(),
         stopPropagation: vi.fn(),
         dataTransfer: {
            getData: vi.fn(() => JSON.stringify({
               dragName: ["tableBinding"],
               dragSource: { type: "details", table: null, objectName: "DraggedSource" },
            })),
         },
      } as any);

      expect(trapService.checkTrap).toHaveBeenCalledWith(
         expect.objectContaining({
            controllerURI: "../api/viewsheet/objects/checkSelectionTrap/runtime-1",
         }),
         expect.any(Function),
         expect.any(Function),
         expect.any(Function),
      );
      expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
         "/events/viewsheet/selectionContainer/insertChild/SelectionContainer1",
         expect.objectContaining({ toIndex: 1 }),
      );
   });

   it("should send an insert-child event through the noTrap callback when trap checking reports no trap", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1"), makeSelectionChild("Child2")],
      });
      const { comp, trapService, viewsheetClient } = await renderComponent({ model, viewer: true });

      trapService.checkTrap.mockImplementation(
         (
            _info: unknown,
            _continueFn?: () => void,
            _stopFn?: () => void,
            noTrapFn?: () => void,
         ) => noTrapFn?.(),
      );
      comp.onDrop({
         preventDefault: vi.fn(),
         stopPropagation: vi.fn(),
         dataTransfer: {
            getData: vi.fn(() => JSON.stringify({
               dragName: ["tableBinding"],
               dragSource: { type: "details", table: null, objectName: "DraggedSource" },
            })),
         },
      } as any);

      expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
         "/events/viewsheet/selectionContainer/insertChild/SelectionContainer1",
         expect.objectContaining({ toIndex: 2 }),
      );
   });

   it("should ignore malformed external drop payloads", async () => {
      const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
      const { comp, viewsheetClient, trapService } = await renderComponent({ viewer: true });

      try {
         comp.onDrop({
            preventDefault: vi.fn(),
            stopPropagation: vi.fn(),
            dataTransfer: {
               getData: vi.fn(() => "{not-json"),
            },
         } as any);

         expect(warnSpy).toHaveBeenCalled();
         expect(trapService.checkTrap).not.toHaveBeenCalled();
         expect(viewsheetClient.sendEvent).not.toHaveBeenCalled();
      } finally {
         warnSpy.mockRestore();
      }
   });
});

describe("VSSelectionContainerChildren - drag targeting and navigation", () => {
   it("should update toIndex and request change detection during same-type drag over", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1"), makeSelectionChild("Child2")],
      });
      const { comp } = await renderComponent({ model });
      const detectChangesSpy = vi.spyOn(comp["changeRef"], "detectChanges");

      comp.childDragModel = {
         dragging: true,
         toIndex: -1,
         fromIndex: 0,
         isCurrentSelection: false,
      } as any;

      comp.onDragOver({ preventDefault: vi.fn(), stopPropagation: vi.fn() } as any, 1, false);

      expect(comp.childDragModel.toIndex).toBe(1);
      expect(detectChangesSpy).toHaveBeenCalled();
   });

   it("should route cross-type drag over to the outer-selection boundary", async () => {
      const model = makeVsObject({
         outerSelections: [makeOuterSelection("Outer1"), makeOuterSelection("Outer2")],
         childObjects: [makeSelectionChild("Child1")],
      });
      const { comp } = await renderComponent({ model });

      comp.childDragModel = {
         dragging: true,
         toIndex: -1,
         fromIndex: 0,
         isCurrentSelection: false,
      } as any;

      comp.onDragOver({ preventDefault: vi.fn(), stopPropagation: vi.fn() } as any, 0, true);

      expect(comp.childDragModel.toIndex).toBe(0);
   });

   it("should move container drag-over to the last child index and expose drop markers", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1"), makeSelectionChild("Child2")],
      });
      const { comp } = await renderComponent({ model });
      const detectChangesSpy = vi.spyOn(comp["changeRef"], "detectChanges");

      comp.childDragModel = {
         dragging: true,
         toIndex: -1,
         fromIndex: 0,
         isCurrentSelection: false,
      } as any;

      comp.onDragOverContainer({ preventDefault: vi.fn() } as any);

      expect(comp.childDragModel.toIndex).toBe(1);
      expect(comp.isDropChildBottom(1, false)).toBe(true);
      expect(comp.isDropChildTop(1, false)).toBe(false);
      expect(detectChangesSpy).toHaveBeenCalled();
   });

   it("should focus the addressed child element and forward a cloned focused child on key navigation", async () => {
      const model = makeVsObject({
         childObjects: [makeSelectionChild("Child1"), makeSelectionChild("Child2")],
      });
      const { comp } = await renderComponent({ model });
      const focus = vi.fn();
      const forwarded: FocusObjectEventModel[] = [];
      const keyNavigation = new Subject<FocusObjectEventModel>();

      comp.containerBody = {
         nativeElement: {
            children: [{ focus }, { focus: vi.fn() }],
         },
      } as any;
      comp.innerKeyNavigation.subscribe(evt => forwarded.push(evt));
      comp.keyNavigation = keyNavigation.asObservable();

      keyNavigation.next({
         focused: { absoluteName: "SelectionContainer1" } as any,
         key: NavigationKeys.TAB,
         index: 0,
      });

      expect(focus).toHaveBeenCalled();
      expect(forwarded[0].focused.absoluteName).toBe("Child1");
      expect(forwarded[0].focused).not.toBe(model.childObjects[0]);
      expect(forwarded[0].key).toBe(NavigationKeys.TAB);
   });
});

describe("VSSelectionContainerChildren - layout helpers", () => {
   it("should calculate body and inner dimensions from the container model", async () => {
      const model = makeVsObject();
      const { comp } = await renderComponent({ model });

      expect(comp.getAssemblyName()).toBe("SelectionContainer1");
      expect(comp.getBodyHeight()).toBe(150);
      expect(comp.getBodyWidth()).toBe(300);
      expect(comp.getBodyTop()).toBe(40);
      expect(comp.getBodyLeft()).toBe(20);
      expect(comp.getInnerWidth()).toBe(
         300 - Tool.getMarginSize(model.objectFormat.border.left) - Tool.getMarginSize(model.objectFormat.border.right),
      );
   });
});

describe("VSSelectionContainerChildren card layer", () => {
   it("paints no background of its own, even when the container format has one", async () => {
      const model = makeVsObject();
      model.objectFormat.background = "rgba(170,170,170,0.15)";
      const { fixture } = await renderComponent({ model });
      const layer = fixture.nativeElement.querySelector(".selection-container-children") as HTMLElement;

      expect(layer).not.toBeNull();
      expect(layer.style.backgroundColor).toBe("");
   });
});

// Bug #82561: a hidden title still takes its row in the composer, so the body must end at the
// container's bottom there; in the viewer the body fills the whole container.
describe("VSSelectionContainerChildren - hidden title body extent", () => {
   it("should subtract the title row from the body height in the composer", async () => {
      const { comp } = await renderComponent({ model: makeVsObject({ titleVisible: false }), viewer: false });

      expect(comp.getBodyTop()).toBe(40);
      expect(comp.getBodyTop() + comp.getBodyHeight()).toBe(10 + 180);
   });

   it("should use the whole container as the body in the viewer", async () => {
      const { comp } = await renderComponent({ model: makeVsObject({ titleVisible: false }), viewer: true });

      expect(comp.getBodyTop()).toBe(10);
      expect(comp.getBodyHeight()).toBe(180);
   });
});

// Bug #82330: the children body is painted over the container's rounded box, so it must carry the
// container's corners itself (and its top border line when it starts at the container top).
describe("VSSelectionContainerChildren - rounded container corners", () => {
   function withRadius(radius: number, titleVisible: boolean): VSSelectionContainerModel {
      const model = makeVsObject({ titleVisible });
      model.objectFormat.roundCorner = radius;
      return model;
   }

   function query(fixture: any) {
      const host: HTMLElement = fixture.nativeElement;
      return {
         body: host.querySelector(".selection-container-children") as HTMLElement,
         scroll: host.querySelector(".scrollbar-container") as HTMLElement,
         inner: host.querySelector(".scrollbar-container-inner") as HTMLElement,
      };
   }

   it("should round only the bottom corners of the body when the container title is visible", async () => {
      const { fixture, comp } = await renderComponent({ model: withRadius(6, true), viewer: true });
      const { body, inner } = query(fixture);

      expect(body.style.borderRadius).toBe("0px 0px 6px 6px");
      expect(body.style.borderTopStyle).toBe("");
      expect(inner.style.borderRadius).toBe("");
      // bottom arcs only, elliptical inner radii (6 minus the 3px right / 2px left and 4px bottom borders)
      expect(comp.scrollClipPath).toContain("M 0 0 H 295 A 0 0 0 0 1 295 0 V 144 A 3 2 0 0 1 292 146 H 4 A 4 2 0 0 1 0 144");
   });

   it("should round all body corners, restore the top border and clip the scroll container's corners when the title is hidden", async () => {
      const { fixture, comp } = await renderComponent({ model: withRadius(6, false), viewer: true });
      const { body } = query(fixture);

      expect(body.style.borderRadius).toBe("6px");
      expect(body.style.borderTopWidth).toBe("1px");
      expect(body.style.borderTopStyle).toBe("solid");
      // container radius minus each border width (elliptical corners), plus the scrollbar strip
      expect(comp.scrollClipPath).toBe("path('M 4 0 H 292 A 3 5 0 0 1 295 5 V 173 A 3 2 0 0 1 292 175 " +
         "H 4 A 4 2 0 0 1 0 173 V 5 A 4 5 0 0 1 4 0 Z M 295 0 H 312 V 175 H 295 Z')");
   });

   it("should keep the hover scrollbar outside the body: no overflow hidden on the body, full scroll width", async () => {
      const { fixture } = await renderComponent({ model: withRadius(6, false), viewer: true });
      const { body, scroll } = query(fixture);

      expect(body.style.overflow).toBe("");
      expect(getComputedStyle(body).overflow).not.toBe("hidden");
      expect(scroll.style.width).toBe(`${300 + 12}px`);
   });

   it("should render a radius-0 container as before when the title is visible", async () => {
      const { fixture, comp } = await renderComponent({ model: withRadius(0, true), viewer: true });
      const { body, inner } = query(fixture);

      expect(body.style.borderRadius).toBe("");
      expect(body.style.borderTopStyle).toBe("");
      expect(inner.style.borderRadius).toBe("");
      expect(comp.scrollClipPath).toBeNull();
   });

   it("should render a radius-0 container as before when the title is hidden", async () => {
      const { fixture, comp } = await renderComponent({ model: withRadius(0, false), viewer: true });
      const { body, inner } = query(fixture);

      expect(body.style.borderRadius).toBe("");
      expect(body.style.borderTopStyle).toBe("");
      expect(inner.style.borderRadius).toBe("");
      expect(comp.scrollClipPath).toBeNull();
   });
});

describe("VSSelectionContainerChildren - collapsed child Tab stop (#84662)", () => {
   const list = (name: string, o: any = {}) =>
      makeSelectionChild(name, "VSSelectionList", { dropdown: true, ...o } as any);

   const hosts = (fixture: any): HTMLElement[] =>
      fixture.debugElement.queryAll(By.directive(VSSelectionStub)).map(d => d.nativeElement);

   const press = (el: HTMLElement, key: string, init: any = {}) => {
      const e = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true, ...init });
      el.dispatchEvent(e);
      return e;
   };

   it("makes a collapsed modern child a button Tab stop and leaves an expanded one at -1", async () => {
      const model = makeVsObject({ childObjects: [
         list("Collapsed", { vizModern: true, hidden: true, title: "SEGMENT" }),
         list("Open", { vizModern: true, hidden: false }),
      ] });
      const { fixture } = await renderComponent({ model, viewer: true });
      const [a, b] = hosts(fixture);

      expect(a.getAttribute("tabindex")).toBe("0");
      expect(a.getAttribute("role")).toBe("button");
      expect(a.getAttribute("aria-expanded")).toBe("false");
      expect(a.getAttribute("aria-label")).toBe("SEGMENT");
      expect(a.classList).toContain("kb-collapsed-stop");
      expect(b.getAttribute("tabindex")).toBe("-1");
      expect(b.getAttribute("role")).toBeNull();
      expect(b.getAttribute("aria-expanded")).toBeNull();
   });

   it("is also a stop in preview", async () => {
      const model = makeVsObject({ childObjects: [list("C", { vizModern: true, hidden: true })] });
      const { fixture } = await renderComponent({ model, preview: true });

      expect(hosts(fixture)[0].getAttribute("tabindex")).toBe("0");
   });

   it.each([
      ["Classic", { vizModern: false, hidden: true }, {}],
      ["a disabled child", { vizModern: true, hidden: true, enabled: false }, {}],
      ["a touch device", { vizModern: true, hidden: true }, { mobile: true }],
      ["the composer", { vizModern: true, hidden: true }, { viewer: false }],
   ])("keeps tabindex -1 and no role for %s", async (_n, child, opts: any) => {
      const model = makeVsObject({ childObjects: [list("C", child)] });
      const { fixture } = await renderComponent({ model, viewer: true, ...opts });
      const h = hosts(fixture)[0];

      expect(h.getAttribute("tabindex")).toBe("-1");
      expect(h.getAttribute("role")).toBeNull();
      expect(h.getAttribute("aria-expanded")).toBeNull();
      expect(h.classList).not.toContain("kb-collapsed-stop");
   });

   it("opens a collapsed child with Enter and Space and closes an open one that keeps focus", async () => {
      const child: any = list("C", { vizModern: true, hidden: true });
      const { fixture } = await renderComponent({ model: makeVsObject({ childObjects: [child] }),
                                                  viewer: true });
      const h = hosts(fixture)[0];
      const stub: VSSelectionStub = fixture.debugElement.query(By.directive(VSSelectionStub)).componentInstance;

      expect(press(h, "Enter").defaultPrevented).toBe(true);
      expect(press(h, " ").defaultPrevented).toBe(true);
      expect(stub.onShow).toHaveBeenCalledTimes(2);
      expect(stub.onHide).not.toHaveBeenCalled();

      child.hidden = false;
      press(h, "Enter");
      expect(stub.onHide).toHaveBeenCalledTimes(1);
   });

   it("ignores other keys, modified keys and keys from inside the row (no trap, Tab untouched)", async () => {
      const child: any = list("C", { vizModern: true, hidden: true });
      const { fixture } = await renderComponent({ model: makeVsObject({ childObjects: [child] }),
                                                  viewer: true });
      const h = hosts(fixture)[0];
      const stub: VSSelectionStub = fixture.debugElement.query(By.directive(VSSelectionStub)).componentInstance;
      const inner = document.createElement("button");
      h.appendChild(inner);

      expect(press(h, "Tab").defaultPrevented).toBe(false);
      expect(press(h, "Tab", { shiftKey: true }).defaultPrevented).toBe(false);
      expect(press(h, "Enter", { ctrlKey: true }).defaultPrevented).toBe(false);
      expect(press(inner, "Enter").defaultPrevented).toBe(false);
      expect(stub.onShow).not.toHaveBeenCalled();
   });

   it("does nothing on Enter in Classic", async () => {
      const child: any = list("C", { vizModern: false, hidden: true });
      const { fixture } = await renderComponent({ model: makeVsObject({ childObjects: [child] }),
                                                  viewer: true });
      const stub: VSSelectionStub = fixture.debugElement.query(By.directive(VSSelectionStub)).componentInstance;

      expect(press(hosts(fixture)[0], "Enter").defaultPrevented).toBe(false);
      expect(stub.onShow).not.toHaveBeenCalled();
   });
});
