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
 * FormulaEditorDialog — Connect to Claude needs the wiz service (wiz migration D34).
 *
 * A dialog that can pair (runtime, socket, addressable location) shows the Connect to Claude
 * control only when the server said it has the wiz service; on a community server it shows the
 * dialog as it was before the wiz client existed.
 */
import { Component, Input, NO_ERRORS_SCHEMA } from "@angular/core";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { of, Subject } from "rxjs";
import { FollowFocusService } from "../../composer/gui/wiz/services/follow-focus.service";
import { provideWizAvailable } from "../../composer/gui/wiz/services/wiz-availability.test-helpers";
import { CustomSelectComponent } from "../custom-select/custom-select.component";
import { FixedDropdownService } from "../fixed-dropdown/fixed-dropdown.service";
import { FormulaEditorDialog } from "./formula-editor-dialog.component";
import { FormulaEditorService } from "./formula-editor.service";

@Component({ selector: "wiz-connect-to-claude", template: "", standalone: true })
class ConnectToClaudeStub {
   @Input() runtimeId: string;
   @Input() sheetType: string;
   @Input() socketConnection: any;
   @Input() editorContext: any;
   @Input() sqlMode: boolean;
   @Input() aggregateMode: boolean;
   @Input() returnType: string;
}

async function renderDialog(wizService: boolean, pairingEnabled = true) {
   const editorService = {
      getColumnTreeNode: vi.fn(() => of({ children: [] })),
      getFunctionTreeNode: vi.fn(() => of({ children: [] })),
      getOperationTreeNode: vi.fn(() => of({ children: [] })),
      getScriptDefinitions: vi.fn(() => of({})),
      getTaskScriptDefinitions: vi.fn(() => of({})),
   };
   const followFocusService = {
      isEnabled: vi.fn(() => false),
      pushFocus: vi.fn(() => false),
      reportPaneState: vi.fn(),
      popFocus: vi.fn(),
   };

   return render(FormulaEditorDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [FormsModule, ReactiveFormsModule, ConnectToClaudeStub,
                         CustomSelectComponent],
      providers: [
         { provide: FormulaEditorService, useValue: editorService },
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: FixedDropdownService, useValue: { open: vi.fn() } },
         { provide: FollowFocusService, useValue: followFocusService },
         ...(wizService ? [provideWizAvailable(pairingEnabled)] : []),
      ],
      componentProperties: {
         // a fully addressed calculated field of a viewsheet, with a runtime and a socket
         runtimeId: "vs-1",
         socketConnection: { commands: new Subject() } as any,
         isVSContext: true,
         isCalc: true,
         assemblyName: "Query1",
         formulaName: "Margin",
      },
   });
}

function connect(container: Element): Element | null {
   return container.querySelector("wiz-connect-to-claude");
}

describe("FormulaEditorDialog — Connect to Claude needs the wiz service [D34]", () => {
   it("shows the control for a pairable location on a server with the wiz service", async () => {
      const { container, fixture } = await renderDialog(true);

      expect(fixture.componentInstance.canPair).toBe(true);
      expect(connect(container)).not.toBeNull();
   });

   it("shows no control on a server without the wiz service", async () => {
      const { container, fixture } = await renderDialog(false);

      // the location is just as pairable; only the server decides
      expect(fixture.componentInstance.canPair).toBe(true);
      expect(fixture.componentInstance.pairingOffered).toBe(false);
      expect(connect(container)).toBeNull();
   });

   it("shows no control while agent pairing is off (bug #85240)", async () => {
      const { container, fixture } = await renderDialog(true, false);

      expect(fixture.componentInstance.canPair).toBe(true);
      expect(connect(container)).toBeNull();
   });
});
