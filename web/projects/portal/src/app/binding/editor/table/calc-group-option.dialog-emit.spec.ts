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
 * CalcGroupOption — Bug #83370, criterion 5 / B3.1-B3.4: the order of dialogOpen emissions of the
 * manual-order flow (Variable Input dialog, availableValues request, Manual Ordering dialog).
 *
 * Expected values come from the issue, not from the code:
 *   B3.1  true immediately before each showDialog, not at the start of the method
 *   B3.2  false on a GET error and on a PUT error if a true was already emitted
 *   B3.3  false on Variable cancel and on Manual cancel
 *   B3.4  no false between Variable commit and the Manual dialog; false on Manual commit
 *   B3.5  a second pencil click while a dialog is open is ignored
 */

import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { of } from "rxjs";
import { DateLevelExamplesService } from "../../../common/services/date-level-examples.service";
import { TestUtils } from "../../../common/test/test-utils";
import { ComponentTool } from "../../../common/util/component-tool";
import { VSCalcTableEditorService } from "../../services/table/vs-calc-table-editor.service";
import { CellBindingInfo } from "../../data/table/cell-binding-info";
import { CalcGroupOption } from "./calc-group-option.component";

type Step = "true" | "false" | "dialog:Variable" | "dialog:Manual";

describe("CalcGroupOption — Bug #83370 dialogOpen emit order", () => {
   let comp: CalcGroupOption;
   let http: HttpTestingController;
   let steps: Step[];
   let dialogs: { name: string, commit: (v: any) => void, cancel: () => void }[];

   beforeEach(() => {
      const layout: any = { tableRows: [], selectedRect: { x: 1, y: 2 } };
      TestBed.configureTestingModule({
         imports: [HttpClientTestingModule, CalcGroupOption],
         providers: [
            { provide: VSCalcTableEditorService,
              useValue: { getTableLayout: () => layout, namedGroups: null } },
            { provide: DateLevelExamplesService,
              useValue: { loadDateLevelExamples: () => of({ dateLevelExamples: {} }) } }
         ]
      });
      http = TestBed.inject(HttpTestingController);
      const fixture = TestBed.createComponent(CalcGroupOption);
      comp = fixture.componentInstance;
      comp.cellBinding = <CellBindingInfo> {
         order: { type: 1, option: 0, manualOrder: [], info: null } as any
      };
      comp.field = TestUtils.createMockDataRef("state");
      comp.runtimeId = "vs1";
      comp.assemblyName = "Calc1";
      steps = [];
      dialogs = [];
      comp.dialogOpen.subscribe((open: boolean) => steps.push(open ? "true" : "false"));

      vi.spyOn(ComponentTool, "showDialog").mockImplementation(
         (_modal: any, type: any, onCommit: any, _options: any, onCancel: any) => {
            const name = type.name.includes("Variable") ? "Variable" : "Manual";
            steps.push(<Step> ("dialog:" + name));
            dialogs.push({ name, commit: onCommit, cancel: onCancel });
            return <any> {};
         });
   });

   afterEach(() => {
      http.verify();
      vi.restoreAllMocks();
   });

   const checkVariables = () => http.expectOne(r => r.url.endsWith("api/vsdata/check-variables"));
   const availableValues = () => http.expectOne(r => r.url.endsWith("api/vsdata/availableValues"));
   const VARS = [{ name: "v1" }];

   it("[5/B3.1] should emit nothing before a dialog when no variables are needed until the " +
      "Manual dialog", () => {
      comp.openManualDialog();
      checkVariables().flush([]);
      expect(steps).toEqual([]);

      availableValues().flush({ list: [] });
      expect(steps).toEqual(["true", "dialog:Manual"]);
   });

   it("[5/B3.4] should hold true from the Variable dialog across the commit and the request",
      () => {
         comp.openManualDialog();
         checkVariables().flush(VARS);
         expect(steps).toEqual(["true", "dialog:Variable"]);

         dialogs[0].commit({ varInfos: VARS });
         expect(steps).not.toContain("false");

         availableValues().flush({ list: [] });
         expect(steps).toEqual(["true", "dialog:Variable", "true", "dialog:Manual"]);
         expect(steps).not.toContain("false");
      });

   it("[5/B3.4] should emit false on Manual commit", () => {
      comp.openManualDialog();
      checkVariables().flush([]);
      availableValues().flush({ list: [] });

      dialogs[0].commit(["a"]);

      expect(steps).toEqual(["true", "dialog:Manual", "false"]);
      expect(comp.cellBinding.order.manualOrder).toEqual(["a"]);
   });

   it("[5/B3.3] should emit false on Manual cancel", () => {
      comp.openManualDialog();
      checkVariables().flush([]);
      availableValues().flush({ list: [] });

      dialogs[0].cancel();

      expect(steps).toEqual(["true", "dialog:Manual", "false"]);
   });

   it("[5/B3.3] should emit false on Variable cancel and open no Manual dialog", () => {
      comp.openManualDialog();
      checkVariables().flush(VARS);

      dialogs[0].cancel();

      expect(steps).toEqual(["true", "dialog:Variable", "false"]);
   });

   it("[5/B3.2] should emit nothing when the check-variables GET fails before any dialog", () => {
      comp.openManualDialog();
      checkVariables().error(new ProgressEvent("error"));

      expect(steps).toEqual([]);
   });

   it("[5/B3.2] should emit nothing when the PUT fails and no true was emitted", () => {
      comp.openManualDialog();
      checkVariables().flush([]);
      availableValues().error(new ProgressEvent("error"));

      expect(steps).toEqual([]);
   });

   it("[5/B3.2] should emit false when the PUT fails after the Variable dialog was committed",
      () => {
         comp.openManualDialog();
         checkVariables().flush(VARS);
         dialogs[0].commit({ varInfos: VARS });

         availableValues().error(new ProgressEvent("error"));

         expect(steps).toEqual(["true", "dialog:Variable", "false"]);
      });

   it("[B3.5] should ignore a second pencil click while a dialog is open", () => {
      comp.openManualDialog();
      checkVariables().flush(VARS);

      comp.openManualDialog();

      http.expectNone(r => r.url.endsWith("api/vsdata/check-variables"));
      expect(dialogs.length).toBe(1);
   });

   it("[B3.5] should accept a new pencil click after the dialog was cancelled", () => {
      comp.openManualDialog();
      checkVariables().flush(VARS);
      dialogs[0].cancel();

      comp.openManualDialog();

      checkVariables().flush([]);
      availableValues().flush({ list: [] });
      expect(dialogs.length).toBe(2);
   });
});
