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

/**
 * ARIA structure of the modern selection list and tree (#84677), through the real templates: the
 * null value has a name, the Clear Search button is not exposed while it is hidden, and the More and
 * Others rows are children the listbox or tree allows. axe-core is not a dependency of the repo, so
 * these assert the roles axe's aria-required-children, aria-allowed-role and aria-hidden-focus read.
 */

import { provideHttpClient } from "@angular/common/http";
import { ChangeDetectorRef } from "@angular/core";
import { render } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { of, Subject } from "rxjs";
import { TestUtils } from "../../../common/test/test-utils";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { ContextProvider } from "../../context-provider.service";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { GlobalSubmitService } from "../../util/global-submit.service";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DropdownStackService } from "../../../widget/fixed-dropdown/dropdown-stack.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { TimerService } from "../data-tip/timer.service";
import { InteractService } from "../../../widget/interact/interact.service";
import { VSSelection } from "./vs-selection.component";
import {
   makeMockListModel,
   makeMockTreeModel,
   makeSelectionValue
} from "./vs-selection.component.test-helpers";

beforeEach(() => {
   vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: () => ({ width: 0 }),
   } as any);
});

afterEach(() => vi.restoreAllMocks());

async function renderList(fields: any = {}, count = 4) {
   const sendEvent = vi.fn();
   const firstLabel: string = fields.firstLabel;
   fields = { ...fields };
   delete fields.firstLabel;
   const model = Object.assign(makeMockListModel(), {
      vizModern: true, enabled: true, dropdown: false, objectFormat: {
         ...TestUtils.createMockVSFormatModel(), width: 200, height: 200
      },
      titleFormat: { ...TestUtils.createMockVSFormatModel(), height: 24 },
      // the cells read these by key, as the server's object has them
      measureFormats: {
         "Measure Text0": TestUtils.createMockVSFormatModel(),
         "Measure Bar0": TestUtils.createMockVSFormatModel(),
         "Measure Bar(-)0": TestUtils.createMockVSFormatModel(),
      } as any,
   }, fields);
   model.selectionList.selectionValues = Array.from({ length: count }, (_, i) =>
      makeSelectionValue({ label: i === 0 && firstLabel != null ? firstLabel : "Item " + i, value: "item" + i, state: 8 }));

   return renderComponent(model, count, sendEvent);
}

async function renderComponent(model: any, count = 0, sendEvent = vi.fn()) {
   const result = await render(VSSelection, {
      providers: [
         provideHttpClient(),
         { provide: ViewsheetClientService, useValue: { sendEvent, commands: new Subject<any>().asObservable() } },
         { provide: CheckFormDataService, useValue: {
            checkFormData: (_r: string, _n: string, _s: string, ok: Function) => ok() } },
         { provide: AdhocFilterService, useValue: { showFilter: vi.fn(() => () => {}) } },
         DataTipService, PopComponentService, FixedDropdownService, DropdownStackService, DebounceService,
         TimerService, InteractService,
         { provide: ScaleService, useValue: { getScale: () => of(1) } },
         { provide: ContextProvider, useValue: new ContextProvider(true, false, false, false, false, false, false, false, false, false, false) },
         { provide: GlobalSubmitService, useValue: {
            globalSubmit: () => new Subject<string>().asObservable(),
            updateSelections: () => new Subject<any>().asObservable(),
            updateState: vi.fn() } },
      ],
      inputs: { model, vsInfo: { vsObjects: [] } as any },
   });

   return { ...result, sendEvent, model };
}

async function renderTree() {
   const child = makeSelectionValue({ label: "Child", value: "child", level: 1, state: 8 });
   const folder: any = {
      ...makeSelectionValue({ label: "Folder", value: "folder", level: 0, state: 8 }),
      selectionList: { selectionValues: [child], formats: { 0: TestUtils.createMockVSFormatModel() },
                       measureMin: 0, measureMax: 0 },
   };
   const sibling = makeSelectionValue({ label: "Sibling", value: "sibling", level: 0, state: 8 });
   const root: any = {
      ...makeSelectionValue({ label: "root", value: "root", level: -1 }),
      selectionList: { selectionValues: [folder, sibling], formats: { 0: TestUtils.createMockVSFormatModel() },
                       measureMin: 0, measureMax: 0 },
   };
   const model = Object.assign(makeMockTreeModel(), {
      vizModern: true, enabled: true, dropdown: false, root, levels: 2,
      objectFormat: { ...TestUtils.createMockVSFormatModel(), width: 200, height: 200 },
      titleFormat: { ...TestUtils.createMockVSFormatModel(), height: 24 },
      measureFormats: {
         "Measure Text0": TestUtils.createMockVSFormatModel(),
         "Measure Bar0": TestUtils.createMockVSFormatModel(),
         "Measure Bar(-)0": TestUtils.createMockVSFormatModel(),
         "Measure Text1": TestUtils.createMockVSFormatModel(),
         "Measure Bar1": TestUtils.createMockVSFormatModel(),
         "Measure Bar(-)1": TestUtils.createMockVSFormatModel(),
      } as any,
   });
   return renderComponent(model);
}


const cellsOf = (c: HTMLElement) => Array.from(c.querySelectorAll<HTMLElement>(".selection-list-cell"));
const extras = (c: HTMLElement) => Array.from(c.querySelectorAll<HTMLElement>(".show-others"));

describe("VSSelection ARIA cleanup, rendered", () => {
   it("names a null-value cell 'Empty' in modern and leaves Classic as it was", async () => {
      const r = await renderList({ firstLabel: "" }, 2);
      expect(cellsOf(r.container)[0].getAttribute("aria-label")).toBe("_#(Empty)");
      expect(cellsOf(r.container)[1].getAttribute("aria-label")).toBe("Item 1");
   });

   it("leaves the Classic null-value cell without a name as it was", async () => {
      const r = await renderList({ vizModern: false, firstLabel: "" }, 2);
      expect(cellsOf(r.container)[0].getAttribute("aria-label")).toBeFalsy();
   });

   it("hides the empty Clear Search button from assistive technology, modern only", async () => {
      const r = await renderList({ searchDisplayed: true }, 2);
      const clear = () => r.container.querySelector<HTMLElement>(".selection-list-search-close");
      expect(clear().getAttribute("aria-hidden")).toBe("true");
      expect(clear().closest(".selection-list-body")).toBeNull();

      r.model.searchString = "it";
      r.fixture.detectChanges();
      expect(clear().hasAttribute("aria-hidden")).toBe(false);
   });

   it("leaves the Classic Clear Search button as it was", async () => {
      const r = await renderList({ searchDisplayed: true, vizModern: false }, 2);
      expect(r.container.querySelector(".selection-list-search-close").hasAttribute("aria-hidden")).toBe(false);
   });

   it("is not a list with no list items: the modern root is a group", async () => {
      const modern = await renderList({}, 2);
      expect(modern.container.querySelector(".vs-object").getAttribute("role")).toBe("group");
   });

   it("keeps the Classic root a list", async () => {
      const classic = await renderList({ vizModern: false }, 2);
      expect(classic.container.querySelector(".vs-object").getAttribute("role")).toBe("list");
   });

   it("draws More and Others in a list as options that announce a button", async () => {
      const r = await renderList({}, 4);
      r.fixture.componentInstance.visibleValues = 2;
      r.fixture.componentInstance.controller.showOther = true;
      r.fixture.detectChanges();
      const rows = extras(r.container);

      expect(rows.length).toBe(2);
      rows.forEach(row => {
         expect(row.closest(".selection-list-body").getAttribute("role")).toBe("listbox");
         expect(row.getAttribute("role")).toBe("option");
         expect(row.getAttribute("aria-roledescription")).toBe("_#(button)");
         expect(row.hasAttribute("aria-selected")).toBe(false);
      });
      // they stay reached by Down as stops
      expect(rows.map(x => x.getAttribute("tabindex"))).toEqual(["-1", "-1"]);
   });

   it("draws Others in a tree as a treeitem that announces a button", async () => {
      const r = await renderTree();
      r.fixture.componentInstance.controller.showOther = true;
      r.fixture.detectChanges();
      const rows = extras(r.container);

      expect(rows.length).toBe(1);
      expect(rows[0].getAttribute("role")).toBe("treeitem");
      expect(rows[0].getAttribute("aria-level")).toBe("1");
      expect(rows[0].getAttribute("aria-roledescription")).toBe("_#(button)");
      expect(rows[0].hasAttribute("aria-selected")).toBe(false);
   });

   it("keeps Classic More and Others free of roles", async () => {
      const r = await renderList({ vizModern: false }, 4);
      r.fixture.componentInstance.visibleValues = 2;
      r.fixture.componentInstance.controller.showOther = true;
      r.fixture.detectChanges();

      extras(r.container).forEach(row => {
         expect(row.hasAttribute("role")).toBe(false);
         expect(row.hasAttribute("aria-roledescription")).toBe(false);
      });
   });

   it("still reaches More with Down from the last cell", async () => {
      const user = userEvent.setup();
      const r = await renderList({}, 4);
      r.fixture.componentInstance.visibleValues = 2;
      r.fixture.detectChanges();
      const cells = cellsOf(r.container);
      cells[cells.length - 1].focus();
      await user.keyboard("{ArrowDown}");

      expect(document.activeElement).toBe(extras(r.container)[0]);
   });
});

describe("VSSelection modern dropdown ARIA (#84689), rendered", () => {
   const action = (id: string) => ({ id: () => "selection-list " + id, visible: () => true,
      label: () => id, icon: () => "", enabled: () => true });

   async function renderDropdown(fields: any = {}) {
      const r = await renderList({ dropdown: true, maxMode: false, hidden: false, ...fields }, 3);
      r.fixture.componentInstance.actions = {
         onAssemblyActionEvent: new Subject<any>(),
         toolbarActions: [{ actions: [action("select-all"), action("unselect")] }],
         menuActions: []
      } as any;
      // the model setter closes a dropdown; open the panel as the operator would
      r.model.hidden = false;
      r.fixture.detectChanges();
      return r;
   }

   it("makes the open modern dropdown root a group, not a list without list items", async () => {
      const r = await renderDropdown();
      const root = r.container.querySelector(".vs-object");
      expect(root.classList.contains("dd-modern")).toBe(true);
      expect(root.getAttribute("role")).toBe("group");
   });

   it("keeps the combobox header and the listbox panel", async () => {
      const r = await renderDropdown();
      const header = r.container.querySelector(".selection-list-header");
      expect(header.getAttribute("role")).toBe("combobox");
      expect(header.getAttribute("aria-haspopup")).toBe("listbox");
      expect(header.getAttribute("aria-expanded")).toBe("true");
      expect(r.container.querySelector(".dd-panel-body").getAttribute("role")).toBe("listbox");
   });

   it("names the Clear button by its visible text", async () => {
      const r = await renderDropdown();
      const buttons = Array.from(r.container.querySelectorAll<HTMLElement>(".dd-action"));
      const clear = buttons.find(b => b.textContent.trim() === "_#(Clear)");
      expect(clear).toBeTruthy();
      expect(clear.hasAttribute("aria-label")).toBe(false);
   });

   // the component is OnPush: a state changed in place is shown after its own change detection
   const refresh = (r: any) => r.fixture.componentRef.injector.get(ChangeDetectorRef).detectChanges();

   it("shows the selected values with a separate count, and names them all", async () => {
      const r = await renderDropdown({ title: "Cities" });
      const values = (r.fixture.componentInstance as any).controller.model.selectionList.selectionValues;
      values.forEach((v: any) => v.state = 9);
      refresh(r);
      const header = r.container.querySelector(".selection-list-header");
      expect(r.container.querySelector(".dd-summary").textContent.trim())
         .toBe("Item 0, Item 1, Item 2");
      expect(r.container.querySelector(".dd-count").textContent.trim()).toBe("3");
      expect(header.getAttribute("aria-label")).toMatch(/^Cities: Item 0, Item 1, Item 2, .*selected/);
   });

   it("shows no count for one selected value or for none", async () => {
      const r = await renderDropdown();
      expect(r.container.querySelector(".dd-summary").textContent.trim()).toBe("_#(js:All)");
      expect(r.container.querySelector(".dd-count")).toBeNull();
      (r.fixture.componentInstance as any).controller.model.selectionList.selectionValues[1].state = 9;
      refresh(r);
      expect(r.container.querySelector(".dd-summary").textContent.trim()).toBe("Item 1");
      expect(r.container.querySelector(".dd-count")).toBeNull();
   });

   it("leaves the Classic dropdown root a list", async () => {
      const r = await renderList({ dropdown: true, vizModern: false }, 3);
      expect(r.container.querySelector(".vs-object").getAttribute("role")).toBe("list");
   });
});
