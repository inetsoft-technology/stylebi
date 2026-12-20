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
 * Keyboard access to the modern selection list and tree, through the real templates (#84648).
 *
 * VSSelection and its cells are rendered for real with their services stubbed, and the keys are typed
 * with user-event, so what is checked is the DOM a keyboard user meets: which elements are Tab stops,
 * where focus goes on a key, the roles, and that Space and Enter reach the controller as a click does.
 */

import { provideHttpClient } from "@angular/common/http";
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

beforeAll(() => {
   vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: () => ({ width: 0 }),
   } as any);
});

afterEach(() => vi.restoreAllMocks());

async function renderList(fields: any = {}, count = 4, labels?: string[], extra: any = {}) {
   const sendEvent = vi.fn();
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
      makeSelectionValue({ label: labels?.[i] ?? "Item " + i, value: "item" + i, state: 8 }));

   return renderComponent(model, count, sendEvent, extra);
}

async function renderComponent(model: any, count = 0, sendEvent = vi.fn(), extra: any = {}) {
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
      inputs: { model, vsInfo: { vsObjects: [] } as any, ...extra },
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

const options = (container: HTMLElement) =>
   Array.from(container.querySelectorAll<HTMLElement>(".selection-list-cell"));

describe("VSSelection keyboard, rendered", () => {
   it("makes the list one Tab stop: only the first cell has tabindex 0", async () => {
      const { container } = await renderList();

      expect(options(container).map(c => c.getAttribute("tabindex"))).toEqual(["0", "-1", "-1", "-1"]);
   });

   it("enters the list once with Tab and leaves it with the next Tab", async () => {
      const user = userEvent.setup();
      const { container } = await renderList();
      const before = document.createElement("button");
      const after = document.createElement("button");
      document.body.prepend(before);
      document.body.append(after);
      before.focus();

      await user.tab();
      expect(document.activeElement).toBe(options(container)[0]);
      await user.tab();
      expect(document.activeElement).toBe(after);
      await user.tab({ shift: true });
      expect(document.activeElement).toBe(options(container)[0]);
   });

   it("moves with the arrow keys, Home and End, and the tab stop follows", async () => {
      const user = userEvent.setup();
      const { container } = await renderList();
      const cells = options(container);
      cells[0].focus();

      await user.keyboard("{ArrowDown}{ArrowDown}");
      expect(document.activeElement).toBe(cells[2]);
      expect(cells.map(c => c.getAttribute("tabindex"))).toEqual(["-1", "-1", "0", "-1"]);
      await user.keyboard("{End}");
      expect(document.activeElement).toBe(cells[3]);
      await user.keyboard("{Home}");
      expect(document.activeElement).toBe(cells[0]);
      await user.keyboard("{ArrowUp}");
      expect(document.activeElement).toBe(cells[0]);
   });

   it("is a listbox of options with aria-selected, not list items with aria-checked", async () => {
      const { container } = await renderList();
      const body = container.querySelector(".selection-list-body");

      expect(body.getAttribute("role")).toBe("listbox");
      expect(body.getAttribute("aria-multiselectable")).toBe("true");
      expect(options(container).every(c => c.getAttribute("role") === "option")).toBe(true);
      expect(options(container).map(c => c.getAttribute("aria-selected"))).toEqual(["false", "false", "false", "false"]);
      expect(options(container).some(c => c.hasAttribute("aria-checked"))).toBe(false);
   });

   it("sends the selection event for Space as it does for a click", async () => {
      const user = userEvent.setup();
      const { container, sendEvent } = await renderList();
      const cells = options(container);

      await user.click(cells[1].querySelector(".selection-value-text"));
      const forClick = sendEvent.mock.calls.map(c => c[0]);
      sendEvent.mockClear();
      cells[2].focus();
      await user.keyboard(" ");
      const forKey = sendEvent.mock.calls.map(c => c[0]);

      expect(forClick.length).toBeGreaterThan(0);
      // the same event to the same endpoint; only the value differs
      expect(forKey).toEqual(forClick);
   });

   it("toggles with Enter too", async () => {
      const user = userEvent.setup();
      const { container, sendEvent } = await renderList();
      options(container)[2].focus();
      await user.keyboard("{Enter}");

      expect(sendEvent).toHaveBeenCalled();
   });

   it("keeps the old markup in Classic: tabindex -1, list items, no keys", async () => {
      const user = userEvent.setup();
      const { container, sendEvent } = await renderList({ vizModern: false });
      const cells = options(container);

      expect(cells.map(c => c.getAttribute("tabindex"))).toEqual(["-1", "-1", "-1", "-1"]);
      expect(cells[0].getAttribute("role")).toBe("listitem");
      expect(cells[0].hasAttribute("aria-checked")).toBe(true);
      expect(container.querySelector(".selection-list-body").hasAttribute("role")).toBe(false);
      cells[0].focus();
      await user.keyboard("{ArrowDown}{ }");
      expect(document.activeElement).toBe(cells[0]);
      expect(sendEvent).not.toHaveBeenCalled();
   });

   it("takes no focus when the list is disabled", async () => {
      const user = userEvent.setup();
      const { container } = await renderList({ enabled: false });
      const cells = options(container);

      expect(cells.some(c => c.hasAttribute("tabindex"))).toBe(false);
      expect(container.querySelector(".selection-list-body").getAttribute("aria-disabled")).toBe("true");
      await user.tab();
      expect(container.contains(document.activeElement)).toBe(false);
   });
});


describe("VSSelection keyboard tree, rendered", () => {
   it("is one Tab stop of treeitems with a level", async () => {
      const { container } = await renderTree();
      const cells = options(container);

      expect(container.querySelector(".selection-list-body").getAttribute("role")).toBe("tree");
      expect(cells.map(c => c.getAttribute("role"))).toEqual(["treeitem", "treeitem"]);
      expect(cells.map(c => c.getAttribute("aria-level"))).toEqual(["1", "1"]);
      expect(cells.map(c => c.getAttribute("tabindex"))).toEqual(["0", "-1"]);
      expect(cells[0].getAttribute("aria-expanded")).toBe("false");
   });

   it("opens a folder with Right, steps into it and back out with Left", async () => {
      const user = userEvent.setup();
      const { container } = await renderTree();
      options(container)[0].focus();

      await user.keyboard("{ArrowRight}");
      let cells = options(container);
      expect(cells.length).toBe(3);
      expect(cells[0].getAttribute("aria-expanded")).toBe("true");
      expect(document.activeElement).toBe(cells[0]);
      await user.keyboard("{ArrowRight}");
      expect(document.activeElement).toBe(cells[1]);
      expect(cells[1].getAttribute("aria-level")).toBe("2");
      await user.keyboard("{ArrowLeft}");
      expect(document.activeElement).toBe(cells[0]);
      await user.keyboard("{ArrowLeft}");
      cells = options(container);
      expect(cells.length).toBe(2);
      expect(document.activeElement).toBe(cells[0]);
   });
});


describe("VSSelection keyboard extras, rendered (#84679)", () => {
   const fruit = ["Apple", "banana", "Cherry", "Blueberry", "date", "Elder", "Fig", "Grape"];

   it("moves focus by typing a letter, cycles on repeats and does not select", async () => {
      const user = userEvent.setup();
      const { container, sendEvent } = await renderList({}, 8, fruit);
      const cells = options(container);
      cells[0].focus();

      await user.keyboard("b");
      expect(document.activeElement).toBe(cells[1]);
      await user.keyboard("b");
      expect(document.activeElement).toBe(cells[3]);
      await user.keyboard("B");
      expect(document.activeElement).toBe(cells[1]);
      expect(sendEvent).not.toHaveBeenCalled();
   });

   it("keeps Space as activate when nothing was typed just before", async () => {
      const user = userEvent.setup();
      const { container, sendEvent } = await renderList({}, 8, fruit);
      options(container)[2].focus();

      await user.keyboard(" ");
      expect(sendEvent).toHaveBeenCalled();
   });

   it("types into the tree rows", async () => {
      const user = userEvent.setup();
      const { container } = await renderTree();
      const cells = options(container);
      cells[0].focus();

      await user.keyboard("s");
      expect(document.activeElement).toBe(cells[1]);
   });

   it("moves a page with PageDown and PageUp", async () => {
      const user = userEvent.setup();
      const { container, fixture } = await renderList({}, 40);
      const cells = options(container);
      const comp: VSSelection = fixture.componentInstance;
      const page = Math.max(1, Math.floor(comp.getBodyHeight() / comp.cellHeight));
      cells[0].focus();

      await user.keyboard("{PageDown}");
      expect(document.activeElement).toBe(options(container)[page]);
      await user.keyboard("{PageUp}");
      expect(document.activeElement).toBe(options(container)[0]);
   });

   it("does not take Ctrl+A from the search input", async () => {
      const { container, fixture } = await renderList({}, 4);
      const comp: VSSelection = fixture.componentInstance;
      const all = vi.spyOn(comp, "onSelectAll").mockImplementation(() => {});
      const input = container.querySelector<HTMLInputElement>(".selection-list-search-input");
      expect(input).toBeTruthy();
      input.focus();
      const event = new KeyboardEvent("keydown", { key: "a", ctrlKey: true, bubbles: true, cancelable: true });
      input.dispatchEvent(event);

      expect(all).not.toHaveBeenCalled();
      expect(event.defaultPrevented).toBe(false);

      // a typed letter in the search box does not move list focus either
      const letter = new KeyboardEvent("keydown", { key: "b", bubbles: true, cancelable: true });
      input.dispatchEvent(letter);
      expect(letter.defaultPrevented).toBe(false);
      expect(options(container).includes(document.activeElement as HTMLElement)).toBe(false);
   });

   it("selects all with Ctrl+A through onSelectAll when the action is shown", async () => {
      const user = userEvent.setup();
      const actions: any = {
         toolbarActions: [{ actions: [{ id: () => "selection-list select-all", visible: () => true }] }],
         menuActions: [], getMoreActions: () => [], onAssemblyActionEvent: new Subject<any>(),
      };
      const { container, fixture } = await renderList({}, 4, undefined, { actions });
      const all = vi.spyOn(fixture.componentInstance, "onSelectAll").mockImplementation(() => {});
      options(container)[1].focus();

      await user.keyboard("{Control>}a{/Control}");
      expect(all).toHaveBeenCalledTimes(1);
      await user.keyboard("{Control>}{Shift>}a{/Shift}{/Control}");
      expect(all).toHaveBeenCalledTimes(1);
   });

   it("leaves Ctrl+A alone in Classic", async () => {
      const user = userEvent.setup();
      const actions: any = {
         toolbarActions: [{ actions: [{ id: () => "selection-list select-all", visible: () => true }] }],
         menuActions: [], getMoreActions: () => [], onAssemblyActionEvent: new Subject<any>(),
      };
      const classic = await renderList({ vizModern: false }, 4, undefined, { actions });
      const classicAll = vi.spyOn(classic.fixture.componentInstance, "onSelectAll").mockImplementation(() => {});
      options(classic.container)[1].focus();
      await user.keyboard("{Control>}a{/Control}");
      expect(classicAll).not.toHaveBeenCalled();
   });

   it("keeps a multi-character prefix across the real focus moves type-ahead makes", async () => {
      const user = userEvent.setup();
      const { container } = await renderList({}, 4, ["Apple", "Cherry", "Cabbage", "Date"]);
      const cells = options(container);
      cells[0].focus();

      await user.keyboard("c");
      expect(document.activeElement).toBe(cells[1]);
      await user.keyboard("a");
      expect(document.activeElement).toBe(cells[2]);
   });

   it("ends the prefix when focus leaves the list body", async () => {
      const user = userEvent.setup();
      const { container, sendEvent } = await renderList({}, 4, ["Apple", "Cherry", "Cabbage", "Date"]);
      const outside = document.createElement("button");
      document.body.append(outside);
      const cells = options(container);
      cells[0].focus();

      try {
         await user.keyboard("c");
         expect(document.activeElement).toBe(cells[1]);
         outside.focus();
         cells[1].focus();
         await user.keyboard(" ");
         expect(sendEvent).toHaveBeenCalled();
      }
      finally {
         outside.remove();
      }
   });
});
