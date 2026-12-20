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
 * The "More (n)" and "Others..." rows of the modern list and tree (#84676): the whole row is the click
 * target, Classic keeps the click on the icon only, and in a multi-level tree the row starts where a
 * level-0 leaf's label does.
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

beforeEach(() => {
   vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: () => ({ width: 0 }),
   } as any);
});

afterEach(() => vi.restoreAllMocks());


beforeEach(() => {
   vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: () => ({ width: 0 }),
   } as any);
});

afterEach(() => vi.restoreAllMocks());

async function renderList(fields: any = {}) {
   const model = Object.assign(makeMockListModel(), {
      vizModern: true, enabled: true, dropdown: false, objectFormat: {
         ...TestUtils.createMockVSFormatModel(), width: 200, height: 200
      },
      titleFormat: { ...TestUtils.createMockVSFormatModel(), height: 24 },
      measureFormats: {
         "Measure Text0": TestUtils.createMockVSFormatModel(),
         "Measure Bar0": TestUtils.createMockVSFormatModel(),
         "Measure Bar(-)0": TestUtils.createMockVSFormatModel(),
      } as any,
   }, fields);
   model.selectionList.selectionValues = Array.from({ length: 3 }, (_, i) =>
      makeSelectionValue({ label: "Item " + i, value: "item" + i, state: 8 }));

   return renderComponent(model);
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


async function withOthers(r: any) {
   const comp: VSSelection = r.fixture.componentInstance;
   comp.controller.showOther = true;
   r.fixture.detectChanges();
   const row = r.container.querySelector(".show-others") as HTMLElement;
   const open = vi.spyOn(comp, "showAllValues").mockImplementation((e: any) => e.stopPropagation());
   return { comp, row, open };
}

describe("VSSelection Others row, rendered", () => {
   it("opens from a click anywhere on the row in the modern look", async () => {
      const r = await renderList();
      const { row, open } = await withOthers(r);

      await userEvent.click(row.querySelector(".show-others-label"));
      expect(open).toHaveBeenCalledTimes(1);
      await userEvent.click(row);
      expect(open).toHaveBeenCalledTimes(2);
   });

   it("opens once from a click on the icon", async () => {
      const r = await renderList();
      const { row, open } = await withOthers(r);

      await userEvent.click(row.querySelector(".show-others-icon"));
      expect(open).toHaveBeenCalledTimes(1);
   });

   it("keeps Classic on the icon only", async () => {
      const r = await renderList({ vizModern: false });
      const { row, open } = await withOthers(r);

      await userEvent.click(row.querySelector(".show-others-label"));
      await userEvent.click(row);
      expect(open).not.toHaveBeenCalled();
      await userEvent.click(row.querySelector(".show-others-icon"));
      expect(open).toHaveBeenCalledTimes(1);
   });

   it("indents the row of a multi-level tree by the tree indent", async () => {
      const t = await withOthers(await renderTree());
      expect(t.row.style.paddingLeft).toBe("18px");
      expect(t.row.style.marginLeft).toBe("0px");
   });

   it("does not indent the row of a one-level list", async () => {
      const l = await withOthers(await renderList());
      expect(l.row.style.paddingLeft).toBe("");
   });

   it("opens the More row from a click anywhere on it, once from the icon", async () => {
      const r = await renderList();
      const comp: VSSelection = r.fixture.componentInstance;
      comp.visibleValues = 2;
      r.fixture.detectChanges();
      const row = r.container.querySelector(".show-others") as HTMLElement;
      const expand = vi.spyOn(comp, "expandList").mockImplementation((e: any) => e.stopPropagation());

      await userEvent.click(row.querySelector(".show-others-label"));
      expect(expand).toHaveBeenCalledTimes(1);
      await userEvent.click(row.querySelector(".show-others-icon"));
      expect(expand).toHaveBeenCalledTimes(2);
   });

   it("opens once on Enter and on Space on the focused Others row", async () => {
      const r = await renderList();
      const { row, open } = await withOthers(r);

      row.focus();
      await userEvent.keyboard("{Enter}");
      expect(open).toHaveBeenCalledTimes(1);
      row.focus();
      await userEvent.keyboard(" ");
      expect(open).toHaveBeenCalledTimes(2);
   });

   it("sizes the modern More row like the body, Classic keeps the object width", async () => {
      const modern = await renderList();
      const mc: VSSelection = modern.fixture.componentInstance;
      mc.visibleValues = 2;
      mc.controller.showOther = true;
      modern.fixture.detectChanges();
      const rows = modern.container.querySelectorAll<HTMLElement>(".show-others");
      expect(rows.length).toBe(2);
      expect(rows[0].style.width).toBe(rows[1].style.width);
   });

   it("keeps the Classic More row at the object width", async () => {
      const classic = await renderList({ vizModern: false });
      const cc: VSSelection = classic.fixture.componentInstance;
      cc.visibleValues = 2;
      classic.fixture.detectChanges();
      const row = classic.container.querySelector(".show-others") as HTMLElement;
      expect(row.style.width).toBe("200px");
   });

   it("leaves a Classic tree row unpadded", async () => {
      const tree = await renderTree();
      tree.fixture.componentInstance.model.vizModern = false;
      const t = await withOthers(tree);
      expect(t.row.style.paddingLeft).toBe("");
   });
});
