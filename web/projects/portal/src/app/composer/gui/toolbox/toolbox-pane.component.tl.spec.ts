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
 * ToolboxPane — single pass (+memory leak)
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — ngOnInit: deployed=true → toolbox=toolboxDeployed; deployed=false → toolbox=toolbox
 *   Group 2 [Risk 2] — ngOnChanges inactive=true: calls cd.detach(); does NOT call cd.reattach()
 *   Group 3 [Risk 2] — ngOnChanges inactive=false: calls cd.reattach(); calls subscribeVScroll when inactive key changes
 *   Group 4 [Risk 2] — ngOnChanges containerView set: calls subscribeVScroll()
 *   Group 5 [Risk 2] — treeNodesLoaded with bindingRoot: combinationTreeRoot has the binding root only; doNotShowNodes contains bindingRoot
 *   Group 6 [Risk 2] — treeNodesLoaded without bindingRoot: combinationTreeRoot has no children; doNotShowNodes is empty
 *   Group 7 [Risk 1] — ngOnDestroy: unsubscribes vScrollSubscription (memory-leak guard)
 *   Group 8 [Risk 2] — Bug #76714: replayed binding tree settles useVirtualScroll before the first check (no NG0100)
 *   Group 9 [Risk 2] — pinned component tiles: one per component, drag data as the tree gave, collapse remembered
 */

import { Component, NO_ERRORS_SCHEMA, SimpleChange } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { render } from "@testing-library/angular";
import { BehaviorSubject } from "rxjs";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ToolboxPane } from "./toolbox-pane.component";
import { DomService } from "../../../widget/dom-service/dom.service";
import { TreeTool } from "../../../common/util/tree-tool";
import { toolbox, toolboxDeployed } from "./toolbox.config";
import { GuiTool } from "../../../common/util/gui-tool";
import { DragService } from "../../../widget/services/drag.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { BindingTreeService } from "../../../binding/widget/binding-tree/binding-tree.service";
import { ComposerBindingTree } from "./composer-binding-tree.component";
import { TreeComponent } from "../../../widget/tree/tree.component";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { ModelService } from "../../../widget/services/model.service";
import { ComposerObjectService } from "../vs/composer-object.service";

const DOM_SERVICE_MOCK = { requestAnimationFrame: vi.fn() };

@Component({ selector: "tree", template: "", standalone: true })
class TreeComponentStub {}

function makeTreeServiceMock(subject = new BehaviorSubject<TreeNodeModel>(null)) {
   return { bindingTreeChanged: vi.fn(() => subject.asObservable()) };
}

const objectService = {
   addNewObject: vi.fn(), removeObjects: vi.fn(), revealNextAddedObject: vi.fn()
};

async function renderComponent(inputs: Partial<ToolboxPane> = {}) {
   return render(ToolboxPane, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [],
      providers: [
         { provide: BindingTreeService, useValue: makeTreeServiceMock() },
         { provide: ComposerObjectService, useValue: objectService },
      ],
      componentProviders: [
         { provide: DomService, useValue: DOM_SERVICE_MOCK },
      ],
      componentProperties: inputs,
   });
}

/**
 * Renders ToolboxPane with its real ComposerBindingTree child (grandchildren stubbed) and runs
 * a single dev-mode change-detection pass followed by an explicit checkNoChanges(), which is the
 * only way to surface NG0100 in this harness.
 */
async function renderWithRealBindingTree(root: TreeNodeModel) {
   const subject = new BehaviorSubject<TreeNodeModel>(root);

   return render(ToolboxPane, {
      schemas: [NO_ERRORS_SCHEMA],
      detectChangesOnRender: false,
      autoDetectChanges: false,
      importOverrides: [{ replace: TreeComponent, with: TreeComponentStub }],
      providers: [
         { provide: BindingTreeService, useValue: makeTreeServiceMock(subject) },
         { provide: FixedDropdownService, useValue: { open: vi.fn() } },
         { provide: NgbModal, useValue: {} },
         { provide: ModelService, useValue: { getModel: vi.fn() } },
         { provide: ComposerObjectService, useValue: { removeObjects: vi.fn() } },
      ],
      componentProviders: [
         { provide: DomService, useValue: DOM_SERVICE_MOCK },
      ],
      componentProperties: { inactive: false },
      configureTestBed: (testBed: TestBed) => {
         testBed.overrideComponent(ComposerBindingTree, {
            set: { imports: [], schemas: [NO_ERRORS_SCHEMA] }
         });
      },
   });
}

beforeEach(() => {
   DOM_SERVICE_MOCK.requestAnimationFrame.mockReset();
   objectService.addNewObject.mockReset();
   objectService.revealNextAddedObject.mockReset();
});

afterEach(() => vi.restoreAllMocks());

describe("ToolboxPane — ngOnInit toolbox selection", () => {
   // 🔁 Regression-sensitive: deployed mode must use toolboxDeployed instead of toolbox so that
   // enterprise-only toolbox items appear in the deployed environment.
   it("should set toolbox to toolboxDeployed when deployed=true", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({ deployed: true });
      const comp = fixture.componentInstance;

      expect(comp.toolbox).toBe(toolboxDeployed);
   });

   it("should set toolbox to default toolbox when deployed=false", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({ deployed: false });
      const comp = fixture.componentInstance;

      expect(comp.toolbox).toBe(toolbox);
   });

   it("should set toolbox to default toolbox when deployed is undefined", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({});
      const comp = fixture.componentInstance;

      expect(comp.toolbox).toBe(toolbox);
   });
});

describe("ToolboxPane — KPI card", () => {
   const KPI = "dragkpicard";
   const outputNames = (root: TreeNodeModel): string[] =>
      root.children.find(g => g.label === "_#(js:Output)").children.map(n => n.dragName);
   const vs = (newObjectsModern: boolean): any =>
      ({ newObjectsModern, preview: false, vsObjects: [] });

   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should be the last Output entry where new objects are modern-marked", async () => {
      const { fixture } = await renderComponent({ focusedViewsheet: vs(true) });
      expect(outputNames(fixture.componentInstance.toolbox))
         .toEqual(["dragtext", "dragimage", "draggauge", KPI]);
   });

   it("should not be on a dashboard whose new objects are not", async () => {
      const classic = await renderComponent({ focusedViewsheet: vs(false) });
      expect(classic.fixture.componentInstance.toolbox).toBe(toolbox);
      expect(outputNames(toolbox)).toEqual(["dragtext", "dragimage", "draggauge"]);
   });

   it("should not follow the page's look or the modernize switch", async () => {
      document.body.classList.add("viz-shell");
      const { container } = await renderComponent(
         { focusedViewsheet: { ...vs(false), modernizeAvailable: true, revertable: true } });

      expect(container.querySelector("[aria-label='_#(js:Output)']")).not.toBeNull();
      expect(container.querySelector("[aria-label='_#(js:KPI Card)']")).toBeNull();
   });

   it("should be one tile that adds a card", async () => {
      document.body.classList.add("viz-shell");
      const sheet = vs(true);
      const { container } = await renderComponent({ focusedViewsheet: sheet });
      const tiles = container.querySelectorAll("[aria-label='_#(js:KPI Card)']");
      expect(tiles.length).toBe(1);

      (tiles[0] as HTMLElement).click();
      expect(objectService.addNewObject).toHaveBeenCalledWith(sheet, KPI, 10, 10, null);
   });

   it("should come and go with the mark while the dashboard is open", async () => {
      const sheet = vs(false);
      const { fixture } = await renderComponent({ focusedViewsheet: sheet });
      const comp = fixture.componentInstance;
      comp.toolbox.children[0].expanded = false;

      sheet.newObjectsModern = true;
      comp.ngDoCheck();
      expect(outputNames(comp.toolbox)).toContain(KPI);
      expect((comp as any).combinationTreeRoot.children).toContain(comp.toolbox);
      expect(comp.toolbox.children.map(g => g.expanded)).toEqual([false, true, true, true, true]);

      sheet.newObjectsModern = false;
      comp.ngDoCheck();
      expect(comp.toolbox).toBe(toolbox);
      expect((comp as any).combinationTreeRoot.children).toContain(toolbox);
   });

   it("should not be in the deployed toolbox", async () => {
      const { fixture } = await renderComponent({ deployed: true, focusedViewsheet: vs(true) });
      expect(fixture.componentInstance.toolbox).toBe(toolboxDeployed);
      expect(toolboxDeployed.children.map(n => n.dragName)).toEqual(["dragtext", "dragimage"]);
   });
});

describe("ToolboxPane — ngOnChanges inactive=true", () => {
   it("should call cd.detach() when inactive becomes true", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({ inactive: false });
      const comp = fixture.componentInstance;
      const detachSpy = vi.spyOn((comp as any).cd, "detach");
      const reattachSpy = vi.spyOn((comp as any).cd, "reattach");

      comp.inactive = true;
      comp.ngOnChanges({
         inactive: new SimpleChange(false, true, false),
      });

      expect(detachSpy).toHaveBeenCalled();
      expect(reattachSpy).not.toHaveBeenCalled();
   });
});

describe("ToolboxPane — ngOnChanges inactive=false", () => {
   it("should call cd.reattach() when inactive becomes false", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({ inactive: true });
      const comp = fixture.componentInstance;
      const detachSpy = vi.spyOn((comp as any).cd, "detach");
      const reattachSpy = vi.spyOn((comp as any).cd, "reattach");

      comp.inactive = false;
      comp.ngOnChanges({
         inactive: new SimpleChange(true, false, false),
      });

      expect(reattachSpy).toHaveBeenCalled();
      expect(detachSpy).not.toHaveBeenCalled();
   });

   it("should call subscribeVScroll (via reattach path) when inactive key is present and inactive=false", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({ inactive: true });
      const comp = fixture.componentInstance;
      const subscribeVScrollSpy = vi.spyOn(comp as any, "subscribeVScroll");

      comp.inactive = false;
      comp.ngOnChanges({
         inactive: new SimpleChange(true, false, false),
      });

      expect(subscribeVScrollSpy).toHaveBeenCalled();
   });
});

describe("ToolboxPane — ngOnChanges containerView set", () => {
   it("should call subscribeVScroll when containerView changes to a truthy value", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({ inactive: false });
      const comp = fixture.componentInstance;
      // mockImplementation prevents the real subscribeVScroll from running
      // (the real impl calls element.addEventListener which requires a DOM node)
      const subscribeVScrollSpy = vi.spyOn(comp as any, "subscribeVScroll").mockImplementation(() => {});

      comp.containerView = { some: "view" };
      comp.ngOnChanges({
         containerView: new SimpleChange(null, { some: "view" }, false),
      });

      expect(subscribeVScrollSpy).toHaveBeenCalled();
   });

   it("should NOT call subscribeVScroll when containerView changes to null/undefined", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      // Do NOT pass containerView via componentInputs — that triggers ngOnChanges during
      // rendering, before any spy exists, and crashes on element.addEventListener.
      // Set it directly on the instance so ngOnChanges is only called manually below.
      const { fixture } = await renderComponent({ inactive: false });
      const comp = fixture.componentInstance;
      comp.containerView = { some: "view" } as any;
      const subscribeVScrollSpy = vi.spyOn(comp as any, "subscribeVScroll").mockImplementation(() => {});

      comp.containerView = null;
      comp.ngOnChanges({
         containerView: new SimpleChange({ some: "view" }, null, false),
      });

      expect(subscribeVScrollSpy).not.toHaveBeenCalled();
   });
});

describe("ToolboxPane — treeNodesLoaded with bindingRoot", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should set combinationTreeRoot with the binding root only and doNotShowNodes containing it", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      vi.spyOn(TreeTool, "needUseVirtualScroll").mockReturnValue(false);
      const { fixture } = await renderComponent({});
      const comp = fixture.componentInstance;

      const bindingRoot: TreeNodeModel = {
         label: "Binding Root",
         children: [],
         leaf: false,
      };

      comp.treeNodesLoaded(bindingRoot);

      const combinationTreeRoot: TreeNodeModel = (comp as any).combinationTreeRoot;
      const doNotShowNodes: TreeNodeModel[] = (comp as any).doNotShowNodes;

      // the components are pinned tiles above the tree, not rows of it
      expect(combinationTreeRoot.children).toHaveLength(1);
      expect(combinationTreeRoot.children[0]).toBe(bindingRoot);
      expect(combinationTreeRoot.children).not.toContain(comp.toolbox);
      expect(doNotShowNodes).toContain(bindingRoot);
   });
});

describe("ToolboxPane — treeNodesLoaded without bindingRoot", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should set combinationTreeRoot with no children and empty doNotShowNodes when bindingRoot is null", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      vi.spyOn(TreeTool, "needUseVirtualScroll").mockReturnValue(false);
      const { fixture } = await renderComponent({});
      const comp = fixture.componentInstance;

      comp.treeNodesLoaded(null);

      const combinationTreeRoot: TreeNodeModel = (comp as any).combinationTreeRoot;
      const doNotShowNodes: TreeNodeModel[] = (comp as any).doNotShowNodes;

      expect(combinationTreeRoot.children).toHaveLength(0);
      expect(doNotShowNodes).toHaveLength(0);
   });
});

describe("ToolboxPane — ngOnDestroy memory-leak guard", () => {
   it("should unsubscribe vScrollSubscription on destroy", async () => {
      vi.spyOn(TreeTool, "expandAllNodes").mockImplementation(() => {});
      const { fixture } = await renderComponent({});
      const comp = fixture.componentInstance;

      const mockSubscription = { unsubscribe: vi.fn() };
      (comp as any).vScrollSubscription = mockSubscription;

      comp.ngOnDestroy();

      expect(mockSubscription.unsubscribe).toHaveBeenCalledTimes(1);
   });
});

function makeLargeTree(): TreeNodeModel {
   const children: TreeNodeModel[] = [];

   for(let i = 0; i < 2000; i++) {
      children.push({ label: "Col" + i, leaf: true, children: [] });
   }

   return { label: "Data Source", expanded: true, leaf: false, children };
}

describe("ToolboxPane — Bug #76714 NG0100 on first check", () => {
   // 🔁 Regression (Bug #76714): the BindingTreeService BehaviorSubject replays synchronously.
   //    When only the child ComposerBindingTree consumed it, the replay called treeNodesLoaded()
   //    from the child's ngOnInit, flipping useVirtualScroll true -> false after the parent's
   //    [style.height.px] binding was already evaluated -> NG0100 'height': '0' -> ''.
   it("should not throw NG0100 when the binding tree is empty (new dashboard)", async () => {
      const { fixture } = await renderWithRealBindingTree(null);

      fixture.detectChanges(false);
      expect(() => fixture.checkNoChanges()).not.toThrow();
      expect(fixture.componentInstance.useVirtualScroll).toBe(false);
   });

   it("should not throw NG0100 when the binding tree is small (no virtual scroll)", async () => {
      const root: TreeNodeModel = {
         label: "Data Source",
         expanded: true,
         leaf: false,
         children: [
            { label: "Col1", leaf: true, children: [] },
            { label: "Col2", leaf: true, children: [] },
         ],
      };
      const { fixture } = await renderWithRealBindingTree(root);

      fixture.detectChanges(false);
      expect(() => fixture.checkNoChanges()).not.toThrow();
      expect(fixture.componentInstance.useVirtualScroll).toBe(false);
      expect((fixture.componentInstance as any).combinationTreeRoot.children[0]).toBe(root);
   });

   it("should keep virtual scroll on without NG0100 when the replayed tree is large", async () => {
      const { fixture } = await renderWithRealBindingTree(makeLargeTree());

      fixture.detectChanges(false);
      expect(() => fixture.checkNoChanges()).not.toThrow();
      expect(fixture.componentInstance.useVirtualScroll).toBe(true);
   });

   // Bug #76714 follow-up: the tree now reaches ToolboxPane via its own service subscription, not
   // the child output, so later emissions (data source added/changed) must still re-evaluate it.
   it("should re-evaluate useVirtualScroll when the binding tree changes after init", async () => {
      const subject = new BehaviorSubject<TreeNodeModel>(null);
      const { fixture } = await render(ToolboxPane, {
         schemas: [NO_ERRORS_SCHEMA],
         componentImports: [],
         providers: [
            { provide: BindingTreeService, useValue: makeTreeServiceMock(subject) },
            { provide: ComposerObjectService, useValue: objectService },
         ],
         componentProviders: [
            { provide: DomService, useValue: DOM_SERVICE_MOCK },
         ],
         componentProperties: { inactive: false },
      });
      expect(fixture.componentInstance.useVirtualScroll).toBe(false);

      const large = makeLargeTree();
      subject.next(large);
      fixture.detectChanges();
      expect(fixture.componentInstance.useVirtualScroll).toBe(true);
      expect((fixture.componentInstance as any).combinationTreeRoot.children[0]).toBe(large);

      subject.next(null);
      fixture.detectChanges();
      expect(fixture.componentInstance.useVirtualScroll).toBe(false);
   });

   it("should call treeNodesLoaded once per emission (no duplicate refresh via the child output)", async () => {
      const spy = vi.spyOn(ToolboxPane.prototype, "treeNodesLoaded");
      const { fixture } = await renderWithRealBindingTree(null);

      fixture.detectChanges(false);

      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("should unsubscribe from BindingTreeService on destroy", async () => {
      const subject = new BehaviorSubject<TreeNodeModel>(null);
      const { fixture } = await render(ToolboxPane, {
         schemas: [NO_ERRORS_SCHEMA],
         componentImports: [],
         providers: [
            { provide: BindingTreeService, useValue: makeTreeServiceMock(subject) },
            { provide: ComposerObjectService, useValue: objectService },
         ],
         componentProviders: [
            { provide: DomService, useValue: DOM_SERVICE_MOCK },
         ],
      });
      const spy = vi.spyOn(fixture.componentInstance, "treeNodesLoaded");

      fixture.destroy();
      subject.next({ label: "after-destroy", children: [], leaf: false });

      expect(spy).not.toHaveBeenCalled();
   });
});

describe("ToolboxPane — pinned component tiles (modern shell)", () => {
   const COLLAPSED_KEY = "inetsoft.composer.toolbox.componentsCollapsed";

   beforeEach(() => {
      localStorage.removeItem(COLLAPSED_KEY);
      document.body.classList.add("viz-shell");
   });
   afterEach(() => {
      localStorage.removeItem(COLLAPSED_KEY);
      document.body.classList.remove("viz-shell");
   });

   const leaves = (root: TreeNodeModel): TreeNodeModel[] =>
      (root.children || []).flatMap(c => c.leaf ? [c] : leaves(c));

   it("should show one tile for every component of the toolbox, named for its tooltip", async () => {
      const { container } = await renderComponent({});
      const tiles = Array.from(container.querySelectorAll(".toolbox-components__tile"));

      expect(tiles.map(t => t.getAttribute("aria-label")))
         .toEqual(leaves(toolbox).map(n => n.label));
      expect(container.querySelectorAll(".toolbox-components__group").length)
         .toBe(toolbox.children.length);
   });

   it("should show the deployed toolbox's components as one row without a group label", async () => {
      const { container } = await renderComponent({ deployed: true });

      expect(container.querySelectorAll(".toolbox-components__tile").length)
         .toBe(toolboxDeployed.children.length);
      expect(container.querySelectorAll(".toolbox-components__label").length).toBe(0);
   });

   it("should not list the components in the data tree any more", async () => {
      const { fixture } = await renderComponent({});
      fixture.componentInstance.treeNodesLoaded(null);

      expect((fixture.componentInstance as any).combinationTreeRoot.children).toEqual([]);
   });

   it("should fold the tiles away and unfold them again, remembering the choice", async () => {
      const { container, fixture } = await renderComponent({});
      const head = container.querySelector(".toolbox-components__head") as HTMLElement;

      head.click();
      fixture.detectChanges();

      expect(container.querySelectorAll(".toolbox-components__tile").length).toBe(0);
      expect(head.getAttribute("aria-expanded")).toBe("false");
      expect(localStorage.getItem(COLLAPSED_KEY)).toBe("true");

      head.click();
      fixture.detectChanges();

      expect(container.querySelectorAll(".toolbox-components__tile").length)
         .toBe(leaves(toolbox).length);
      expect(head.getAttribute("aria-expanded")).toBe("true");
      expect(localStorage.getItem(COLLAPSED_KEY)).toBe("false");
   });

   it("should start open and still fold when browser storage is blocked", async () => {
      vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => { throw new Error("blocked"); });
      vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => { throw new Error("blocked"); });
      const { container, fixture } = await renderComponent({});

      expect(container.querySelectorAll(".toolbox-components__tile").length)
         .toBe(leaves(toolbox).length);

      (container.querySelector(".toolbox-components__head") as HTMLElement).click();
      fixture.detectChanges();

      expect(container.querySelectorAll(".toolbox-components__tile").length).toBe(0);
   });

   it("should list the tiles as labelled, focusable list items", async () => {
      const { container } = await renderComponent({});
      const tile = container.querySelector(".toolbox-components__tile");

      expect(tile.getAttribute("role")).toBe("listitem");
      expect(tile.parentElement.getAttribute("role")).toBe("list");
      expect(tile.getAttribute("aria-label")).toBeTruthy();
      expect(tile.getAttribute("tabindex")).toBe("0");
   });

   it("should say in the tooltip that a tile can be clicked or dragged", async () => {
      const { container } = await renderComponent({});
      const tile = container.querySelector(".toolbox-components__tile");

      expect(tile.getAttribute("title")).toContain(tile.getAttribute("aria-label"));
      expect(tile.getAttribute("title")).toContain("Click to add, or drag onto the canvas");
   });

   describe("click to add", () => {
      const vsOf = (objects: any[], preview = false) => ({ vsObjects: objects, preview } as any);
      const tileAt = (container: HTMLElement, index: number) =>
         container.querySelectorAll(".toolbox-components__tile")[index] as HTMLElement;

      it("should add the component to an empty canvas at the top-left corner", async () => {
         const vs = vsOf([]);
         const { container } = await renderComponent({ focusedViewsheet: vs });

         tileAt(container, 0).click();   // Chart

         expect(objectService.addNewObject).toHaveBeenCalledWith(vs, "dragchart", 10, 10, null);
      });

      it("should ask for the added component to be scrolled into view", async () => {
         const vs = vsOf([{ objectFormat: { top: 0, height: 3000 } }]);
         const { container } = await renderComponent({ focusedViewsheet: vs });

         tileAt(container, 0).click();

         expect(objectService.revealNextAddedObject).toHaveBeenCalledWith(vs);
      });

      it("should place the component under the lowest object, ignoring objects in a container", async () => {
         const vs = vsOf([
            { objectFormat: { top: 0, height: 100 } },
            { objectFormat: { top: 150, height: 50 } },
            { objectFormat: { top: 500, height: 400 }, container: "Tab1" }
         ]);
         const { container } = await renderComponent({ focusedViewsheet: vs });

         tileAt(container, 1).click();   // Crosstab

         expect(objectService.addNewObject).toHaveBeenCalledWith(vs, "dragcrosstab", 10, 210, null);
      });

      it("should add on Enter and Space, and keep Space from scrolling the sidebar", async () => {
         const vs = vsOf([]);
         const { container } = await renderComponent({ focusedViewsheet: vs });
         const tile = tileAt(container, 2);   // Table

         for(const key of ["Enter", " "]) {
            const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
            tile.dispatchEvent(event);
            expect(event.defaultPrevented).toBe(true);
         }

         expect(objectService.addNewObject).toHaveBeenCalledTimes(2);
      });

      it("should do nothing without an open dashboard", async () => {
         const { container } = await renderComponent({});

         tileAt(container, 0).click();

         expect(tileAt(container, 0).getAttribute("aria-disabled")).toBe("true");
         expect(objectService.addNewObject).not.toHaveBeenCalled();
      });

      it("should do nothing while the dashboard is in preview", async () => {
         const { container } = await renderComponent({ focusedViewsheet: vsOf([], true) });

         tileAt(container, 0).click();

         expect(tileAt(container, 0).getAttribute("aria-disabled")).toBe("true");
         expect(objectService.addNewObject).not.toHaveBeenCalled();
      });
   });

   it("should start folded when it was left folded", async () => {
      localStorage.setItem(COLLAPSED_KEY, "true");
      const { container } = await renderComponent({});

      expect(container.querySelectorAll(".toolbox-components__tile").length).toBe(0);
      expect(container.querySelector(".toolbox-components__head")
         .getAttribute("aria-expanded")).toBe("false");
   });

   it("should start a drag with the transfer data the tree gave its leaf nodes", async () => {
      vi.spyOn(GuiTool, "createDragImage").mockReturnValue(document.createElement("div"));
      vi.spyOn(GuiTool, "setDragImage").mockResolvedValue(undefined);
      const { container, fixture } = await renderComponent({});
      const dragService = fixture.debugElement.injector.get(DragService);
      const setData = vi.fn();
      // the first tile is the Chart
      const chart = container.querySelector(".toolbox-components__tile") as HTMLElement;
      const event = new Event("dragstart", { bubbles: true }) as any;
      event.dataTransfer = { getData: () => "", setData };

      chart.dispatchEvent(event);

      expect(setData).toHaveBeenCalledTimes(1);
      const sent = JSON.parse(setData.mock.calls[0][1]);
      expect(sent.dragName).toEqual(["dragchart"]);
      expect(dragService.get("dragchart")).toBeDefined();
   });
});

// Bug #82934: classic dashboards and organizations with the modern switch off keep the main
// branch's component tree; the pinned tiles are for the modern shell only.
describe("ToolboxPane — classic (no viz-shell) keeps the component tree", () => {
   const COLLAPSED_KEY = "inetsoft.composer.toolbox.componentsCollapsed";

   beforeEach(() => {
      localStorage.removeItem(COLLAPSED_KEY);
      document.body.classList.remove("viz-shell");
   });
   afterEach(() => {
      localStorage.removeItem(COLLAPSED_KEY);
      document.body.classList.remove("viz-shell");
   });

   it("should not render the pinned tiles and should render the toolbox tree", async () => {
      const { container } = await renderComponent({});

      expect(container.querySelector(".toolbox-components")).toBeNull();
      expect(container.querySelectorAll(".toolbox-components__tile").length).toBe(0);
      expect(container.querySelector("tree")).not.toBeNull();
   });

   it("should keep the components in the combined tree, after the binding root", async () => {
      vi.spyOn(TreeTool, "needUseVirtualScroll").mockReturnValue(false);
      const { fixture } = await renderComponent({});
      const comp = fixture.componentInstance;
      const bindingRoot: TreeNodeModel = { label: "Binding Root", children: [], leaf: false };

      comp.treeNodesLoaded(bindingRoot);

      const root: TreeNodeModel = (comp as any).combinationTreeRoot;
      expect(root.children).toEqual([bindingRoot, comp.toolbox]);
      expect((comp as any).doNotShowNodes).toEqual([bindingRoot]);
   });

   it("should not touch the modern tiles' remembered fold state", async () => {
      const getItem = vi.spyOn(Storage.prototype, "setItem");
      await renderComponent({});

      expect(getItem).not.toHaveBeenCalled();
   });

   it("should name a dragged component by its label for the drag image", async () => {
      const createDragImage = vi.spyOn(GuiTool, "createDragImage")
         .mockReturnValue(document.createElement("div"));
      vi.spyOn(GuiTool, "setDragImage").mockResolvedValue(undefined);
      const { fixture } = await renderComponent({});
      const event = {
         dataTransfer: { getData: () => JSON.stringify({ dragName: ["dragchart"] }) }
      } as any;

      fixture.componentInstance.nodeDrag(event);

      expect(createDragImage).toHaveBeenCalledWith([toolbox.children[0].children[0].label], ["dragchart"]);
   });

   it("should switch to tiles and a tree without the components when the shell turns modern", async () => {
      vi.spyOn(TreeTool, "needUseVirtualScroll").mockReturnValue(false);
      const { fixture, container } = await renderComponent({});
      const comp = fixture.componentInstance;
      const bindingRoot: TreeNodeModel = { label: "Binding Root", children: [], leaf: false };
      comp.treeNodesLoaded(bindingRoot);

      document.body.classList.add("viz-shell");
      fixture.detectChanges();

      expect(container.querySelector(".toolbox-components")).not.toBeNull();
      expect(container.querySelector("tree")).toBeNull();
      expect((comp as any).combinationTreeRoot.children).toEqual([bindingRoot]);
   });
});

// Bug #84837: Components and Data headings under the modern look; the custom theme keeps the pinned
// tiles under "Toolbox"; Classic keeps the tree root Toolbox.
describe("ToolboxPane - DATA heading", () => {
   const COLLAPSED_KEY = "inetsoft.composer.toolbox.componentsCollapsed";

   beforeEach(() => {
      localStorage.removeItem(COLLAPSED_KEY);
      document.body.classList.add("viz-shell");
      document.documentElement.classList.remove("custom-theme");
   });
   afterEach(() => {
      localStorage.removeItem(COLLAPSED_KEY);
      document.body.classList.remove("viz-shell");
      document.documentElement.classList.remove("custom-theme");
   });

   it("H1a: should head the pinned tiles Components, not Toolbox", async () => {
      const { container } = await renderComponent({});

      expect(container.querySelector(".toolbox-components__title").textContent.trim())
         .toBe("_#(Components)");
   });

   it("H1b/H4: should show the Data heading below the tiles in the same sticky wrapper", async () => {
      const { container } = await renderComponent({});
      const wrapper = container.querySelector(".toolbox-pinned");
      const data = container.querySelector(".toolbox-data-head");

      expect(data).not.toBeNull();
      expect(data.textContent.trim()).toBe("_#(Data)");
      expect(wrapper.contains(data)).toBe(true);
      expect(wrapper.contains(container.querySelector(".toolbox-components"))).toBe(true);
      expect(wrapper.children[0]).toBe(container.querySelector(".toolbox-components"));
      expect(wrapper.children[1]).toBe(data);
   });

   it("H3b: should keep the Data heading when the components are folded", async () => {
      localStorage.setItem(COLLAPSED_KEY, "true");
      const { container } = await renderComponent({});

      expect(container.querySelectorAll(".toolbox-components__tile").length).toBe(0);
      expect(container.querySelector(".toolbox-pinned .toolbox-data-head")).not.toBeNull();
   });

   it("P3: should keep Toolbox and show no Data heading with a custom theme", async () => {
      document.documentElement.classList.add("custom-theme");
      const { container } = await renderComponent({});

      expect(container.querySelector(".toolbox-components__title").textContent.trim())
         .toBe("_#(Toolbox)");
      expect(container.querySelector(".toolbox-data-head")).toBeNull();
      expect(container.querySelectorAll(".toolbox-components__tile").length).toBeGreaterThan(0);
   });

   it("D1: should follow html.custom-theme on every change detection", async () => {
      const { container, fixture } = await renderComponent({});
      expect(container.querySelector(".toolbox-data-head")).not.toBeNull();

      document.documentElement.classList.add("custom-theme");
      fixture.detectChanges();

      expect(container.querySelector(".toolbox-data-head")).toBeNull();
      expect(container.querySelector(".toolbox-components__title").textContent.trim())
         .toBe("_#(Toolbox)");
   });
});

describe("ToolboxPane - Classic keeps the tree root Toolbox", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("P1/P2: should show the Toolbox tree, no pinned section and no Data heading", async () => {
      const { container, fixture } = await renderComponent({});

      expect(container.querySelector(".toolbox-pinned")).toBeNull();
      expect(container.querySelector(".toolbox-data-head")).toBeNull();
      expect(container.querySelector("tree")).not.toBeNull();
      expect(fixture.componentInstance.toolbox.label).toBe("_#(js:Toolbox)");
   });
});
