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
 * ScriptPane — Connect to Claude needs the wiz service (wiz migration D34).
 *
 * A pane with a runtime and a socket shows the Connect to Claude control only when the server
 * said it has the wiz service. The code editor itself is not under test here: its view hooks are
 * stubbed for the render and restored afterwards.
 */
import { Component, Input, NO_ERRORS_SCHEMA } from "@angular/core";
import { render } from "@testing-library/angular";
import { of, Subject } from "rxjs";
import { CodemirrorService } from "../../../../../../shared/util/codemirror/codemirror.service";
import { FollowFocusService } from "../../../composer/gui/wiz/services/follow-focus.service";
import { provideWizAvailable } from "../../../composer/gui/wiz/services/wiz-availability.test-helpers";
import { HelpUrlService } from "../../help-link/help-url.service";
import { FormulaFunctionAnalyzerService } from "./formula-function-analyzer.service";
import { ScriptPane } from "./script-pane.component";
import { ScriptSettingsService } from "./script-settings.service";

@Component({ selector: "wiz-connect-to-claude", template: "", standalone: true })
class ConnectToClaudeStub {
   @Input() runtimeId: string;
   @Input() sheetType: string;
   @Input() socketConnection: any;
   @Input() editorContext: any;
}

async function renderPane(wizService: boolean, pairingEnabled = true) {
   vi.spyOn(ScriptPane.prototype, "ngAfterViewInit").mockImplementation(() => {});
   vi.spyOn(ScriptPane.prototype, "ngAfterViewChecked").mockImplementation(() => {});
   vi.spyOn(ScriptPane.prototype, "ngOnDestroy").mockImplementation(() => {});

   return render(ScriptPane, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [ConnectToClaudeStub],
      providers: [
         { provide: CodemirrorService, useValue: {} },
         { provide: FormulaFunctionAnalyzerService, useValue: { syntaxAnalysis: vi.fn(() => []) } },
         { provide: HelpUrlService, useValue: { getScriptHelpUrl: vi.fn(() => of("")) } },
         { provide: ScriptSettingsService, useValue: { isCursorTop: vi.fn(() => of(false)) } },
         { provide: FollowFocusService, useValue: { pushFocus: vi.fn(() => false) } },
         ...(wizService ? [provideWizAvailable(pairingEnabled)] : []),
      ],
      componentProperties: {
         runtimeId: "vs-1",
         socketConnection: { commands: new Subject() } as any,
      },
   });
}

afterEach(() => vi.restoreAllMocks());

describe("ScriptPane — Connect to Claude needs the wiz service [D34]", () => {
   it("shows the control for a pane with a runtime and a socket on a server with the wiz service", async () => {
      const { container } = await renderPane(true);

      expect(container.querySelector("wiz-connect-to-claude")).not.toBeNull();
   });

   it("shows no control on a server without the wiz service", async () => {
      const { container, fixture } = await renderPane(false);

      expect(fixture.componentInstance.pairingOffered).toBe(false);
      expect(container.querySelector("wiz-connect-to-claude")).toBeNull();
   });

   it("shows no control while agent pairing is off (bug #85240)", async () => {
      const { container } = await renderPane(true, false);

      expect(container.querySelector("wiz-connect-to-claude")).toBeNull();
   });
});
