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
import { NO_ERRORS_SCHEMA, Input, Component } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, render, screen, waitFor } from "@testing-library/angular";
import { delay, http, HttpResponse } from "msw";
import { tap } from "rxjs";
import { server } from "@test-mocks/server";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { ModelService } from "../../../widget/services/model.service";
import { ModernizeDialogModel, ModernizeDialogResult } from "../../data/vs/modernize-dialog-model";
import { ModernizeDialogComponent } from "./modernize-dialog.component";

@Component({ selector: "modal-header", template: "", standalone: true })
class ModalHeaderStub {
   @Input() title: any;
   @Input() cshid: any;
}

let checks: any[] = [];
let checkResponse: any = { exists: false, permissionDenied: "", invalidName: "" };

function baseModel(over: Partial<ModernizeDialogModel> = {}): ModernizeDialogModel {
   return { keepAvailable: true, neverSaved: false, suggestedName: "Sales (modern)", parentId: "",
      embedsDashboards: false, scriptWarning: null, dark: false, ...over };
}

async function renderDialog(model: ModernizeDialogModel, modified = false) {
   checks = [];
   server.use(http.post("*/api/composer/vs/modernize-dialog-model/check-name/*", async ({ request }) => {
      checks.push(await request.json());
      return HttpResponse.json(checkResponse);
   }));
   const commits: ModernizeDialogResult[] = [];
   const result = await render(ModernizeDialogComponent, {
      schemas: [NO_ERRORS_SCHEMA],
      importOverrides: [{ replace: ModalHeaderComponent, with: ModalHeaderStub }],
      providers: [provideHttpClient(), ModelService],
      inputs: { model, runtimeId: "vs-1", modified },
      on: { onCommit: (r: ModernizeDialogResult) => commits.push(r) },
   });
   return { ...result, commits };
}

const keepRadio = () => screen.getByRole("radio", { name: "_#(composer.vs.modernize.keep)" }) as HTMLInputElement;
const resetRadio = () => screen.getByRole("radio", { name: "_#(composer.vs.modernize.reset)" }) as HTMLInputElement;
const lightRadio = () => screen.getByRole("radio", { name: "_#(composer.vs.modernize.mode.light)" }) as HTMLInputElement;
const darkRadio = () => screen.getByRole("radio", { name: "_#(composer.vs.modernize.mode.dark)" }) as HTMLInputElement;
const saveAs = () => screen.getByLabelText("_#(composer.vs.modernize.saveAs)") as HTMLInputElement;
const primary = () => document.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;

async function settled() {
   await waitFor(() => expect(checks.length).toBeGreaterThan(0));
   await new Promise(r => setTimeout(r, 50));
}

function type(value: string) {
   fireEvent.input(saveAs(), { target: { value } });
   fireEvent.blur(saveAs());
}

beforeEach(() => {
   checkResponse = { exists: false, permissionDenied: "", invalidName: "" };
});

// A failed check makes ModelService open its error dialog through the real NgbModal. Close it, or
// its `modal-open` body class and overflow:hidden outlive the test and break unrelated spec files
// that run later in the same worker.
afterEach(async () => {
   TestBed.inject(NgbModal).dismissAll();
   // let ng-bootstrap finish removing the window and backdrop before the fixture is torn down
   await waitFor(() => expect(document.querySelector("ngb-modal-window, ngb-modal-backdrop")).toBeNull());
});

describe("ModernizeDialogComponent", () => {
   it("selects keep by default and emits keep", async () => {
      const { commits } = await renderDialog(baseModel());
      expect(keepRadio().checked).toBe(true);
      expect(resetRadio().checked).toBe(false);
      expect(screen.queryByLabelText("_#(composer.vs.modernize.saveAs)")).toBeNull();
      expect(primary().textContent).toContain("_#(composer.vs.modernize.action)");
      fireEvent.click(primary());
      expect(commits).toEqual([{ choice: "keep", dark: false }]);
   });

   it("preselects dark when the model asks for it", async () => {
      await renderDialog(baseModel({ dark: true }));
      expect(darkRadio().checked).toBe(true);
      expect(lightRadio().checked).toBe(false);
   });

   it("preselects light when the model does not ask for dark", async () => {
      await renderDialog(baseModel({ dark: false }));
      expect(lightRadio().checked).toBe(true);
      expect(darkRadio().checked).toBe(false);
   });

   it("emits keep with the mode the author picked", async () => {
      const { commits } = await renderDialog(baseModel({ dark: true }));
      fireEvent.click(lightRadio());
      fireEvent.click(primary());
      expect(commits).toEqual([{ choice: "keep", dark: false }]);
   });

   it("emits the copy with the mode the author picked", async () => {
      const { commits } = await renderDialog(baseModel({ keepAvailable: false, dark: false }));
      fireEvent.click(darkRadio());
      await settled();
      fireEvent.click(primary());
      expect(commits).toEqual([{ choice: "copy", name: "Sales (modern)", dark: true }]);
   });

   it("disables keep and preselects reset when nothing is unmarked", async () => {
      await renderDialog(baseModel({ keepAvailable: false }));
      expect(keepRadio().disabled).toBe(true);
      expect(resetRadio().checked).toBe(true);
      expect(screen.getByText("_#(composer.vs.modernize.keep.none)")).toBeTruthy();
      expect(saveAs().value).toBe("Sales (modern)");
   });

   // clicking the button blurs the field first, and the trim directive re-sets the value on blur
   it("keeps the button enabled when the checked name loses focus unchanged", async () => {
      const { commits } = await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      expect(primary().disabled).toBe(false);

      fireEvent.blur(saveAs());

      expect(primary().disabled).toBe(false);
      fireEvent.click(primary());
      expect(commits).toEqual([{ choice: "copy", name: "Sales (modern)", dark: false }]);
      expect(checks).toEqual([{ name: "Sales (modern)" }]);
   });

   it("disables reset with the save-first line for a never-saved sheet", async () => {
      await renderDialog(baseModel({ neverSaved: true }));
      expect(resetRadio().disabled).toBe(true);
      expect(keepRadio().checked).toBe(true);
      expect(screen.getByText("_#(composer.vs.modernize.reset.neverSaved)")).toBeTruthy();
   });

   it("shows the save-as field, links line, unsaved, embedded and script lines for reset", async () => {
      await renderDialog(baseModel({ embedsDashboards: true, scriptWarning: "Scripts set formatting on Chart1." }), true);
      expect(screen.queryByText("_#(composer.vs.modernize.links)")).toBeNull();
      fireEvent.click(resetRadio());
      await settled();
      expect(saveAs().value).toBe("Sales (modern)");
      expect(screen.getByText("_#(composer.vs.modernize.links)")).toBeTruthy();
      expect(screen.getByText("_#(composer.vs.modernize.embedded)")).toBeTruthy();
      expect(screen.getByText("Scripts set formatting on Chart1.")).toBeTruthy();
      expect(document.querySelector(".modernize-unsaved")).toBeTruthy();
      expect(primary().textContent).toContain("_#(composer.vs.modernize.createCopy)");
      expect(checks).toEqual([{ name: "Sales (modern)" }]);
   });

   it("shows the name-exists error and keeps the button disabled", async () => {
      checkResponse = { exists: true, permissionDenied: "", invalidName: "" };
      await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      await waitFor(() => expect(screen.getByText("_#(composer.vs.modernize.nameExists)")).toBeTruthy());
      expect(primary().disabled).toBe(true);
   });

   it("shows the permission error from the server", async () => {
      checkResponse = { exists: false, permissionDenied: "No write permission here", invalidName: "" };
      await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      await waitFor(() => expect(screen.getByText("No write permission here")).toBeTruthy());
      expect(primary().disabled).toBe(true);
   });

   it("rejects a name with banned characters", async () => {
      await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      checks.length = 0;
      type("bad<name");
      await waitFor(() => expect(primary().disabled).toBe(true));
      expect(saveAs().classList.contains("is-invalid")).toBe(true);
      expect(document.querySelector(".invalid-feedback")).toBeTruthy();
      await new Promise(r => setTimeout(r, 450));
      expect(checks.length).toBe(0);
   });

   it("emits copy with the trimmed name once even when clicked twice", async () => {
      const { commits } = await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      checks.length = 0;
      type("  My Copy  ");
      await waitFor(() => expect(checks).toEqual([{ name: "My Copy" }]));
      await waitFor(() => expect(primary().disabled).toBe(false));
      fireEvent.click(primary());
      fireEvent.click(primary());
      expect(commits).toEqual([{ choice: "copy", name: "My Copy", dark: false }]);
   });

   it("ignores a slow response for an older name", async () => {
      const { fixture } = await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      const modelService = fixture.debugElement.injector.get(ModelService);
      const send = modelService.sendModel.bind(modelService);
      let aLanded = false;
      vi.spyOn(modelService, "sendModel").mockImplementation((uri: string, body: any) =>
         send(uri, body).pipe(tap(() => aLanded = aLanded || body.name === "a")));
      server.use(http.post("*/api/composer/vs/modernize-dialog-model/check-name/*", async ({ request }) => {
         const body: any = await request.json();
         checks.push(body);

         if(body.name === "a") {
            await delay(50);
         }

         return HttpResponse.json({ exists: false, permissionDenied: "", invalidName: "" });
      }));
      checks.length = 0;
      type("a");
      await waitFor(() => expect(checks).toEqual([{ name: "a" }]));
      type("ab");
      await waitFor(() => expect(aLanded).toBe(true));
      fixture.detectChanges();
      expect(checks).toEqual([{ name: "a" }]);
      expect(primary().disabled).toBe(true);
      await waitFor(() => expect(checks).toEqual([{ name: "a" }, { name: "ab" }]));
      await waitFor(() => expect(primary().disabled).toBe(false));
   });

   it("recovers from a failed check when the name is edited", async () => {
      await renderDialog(baseModel({ keepAvailable: false }));
      await settled();
      let calls = 0;
      server.use(http.post("*/api/composer/vs/modernize-dialog-model/check-name/*", async () => {
         calls++;
         return calls === 1 ? new HttpResponse(null, { status: 500 })
            : HttpResponse.json({ exists: false, permissionDenied: "", invalidName: "" });
      }));
      type("first");
      await waitFor(() => expect(calls).toBe(1));
      await new Promise(r => setTimeout(r, 100));
      expect(primary().disabled).toBe(true);
      type("second");
      await waitFor(() => expect(calls).toBe(2));
      await waitFor(() => expect(primary().disabled).toBe(false));
   });

   it("sends no check for a never-saved sheet", async () => {
      await renderDialog(baseModel({ keepAvailable: false, neverSaved: true }));
      await new Promise(r => setTimeout(r, 450));
      expect(checks.length).toBe(0);
      expect(primary().disabled).toBe(true);
   });
});
