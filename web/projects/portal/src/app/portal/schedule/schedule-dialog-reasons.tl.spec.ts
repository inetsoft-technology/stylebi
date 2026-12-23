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
 * Schedule tab dialogs, modern look (#84941, #84940): the footer reason line, no red on open for a
 * required field, Enter only while OK is enabled, Move Task without its red block, and Classic unchanged.
 */

import { Component, Directive, EventEmitter, Input, Output } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, render } from "@testing-library/angular";

import { IdentityType } from "../../../../../shared/data/identity-type";
import { XSchema } from "../../common/data/xschema";
import { ValueTypes } from "../../vsobjects/model/dynamic-value-model";
import { IdentityTreeComponent } from "../../widget/identity-tree/identity-tree.component";
import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";
import { TreeComponent } from "../../widget/tree/tree.component";
import { CreateTaskFolderDialogComponent } from "./schedule-task-list/create-task-folder-dialog.component";
import { EditTaskFolderDialog } from "./schedule-task-list/edit-task-folder-dialog/edit-task-folder-dialog.component";
import { MoveTaskDialogComponent } from "./schedule-task-list/move-task-dialog/move-task-dialog.component";
import { TaskFolderBrowserComponent } from "./schedule-task-list/move-task-dialog/task-folder-browser/task-folder-browser.component";
import { AddParameterDialog } from "./schedule-task-editor/add-parameter-dialog/add-parameter-dialog.component";
import { ExecuteAsDialog } from "./schedule-task-editor/execute-as-dialog/execute-as-dialog.component";

@Component({ selector: "modal-header", standalone: true, template: "" })
class ModalHeaderStub {
   @Input() title = "";
   @Input() cshid = "";
   @Output() onCancel = new EventEmitter<void>();
}

@Component({ selector: "tree", standalone: true, template: "" })
class TreeStub {
   @Input() root: unknown;
   @Input() fillHeight: boolean;
   @Input() selectedNodes: unknown;
   @Input() isPortalDataSourcesTree: boolean;
   @Input() initSelectedNodesExpanded: boolean;
   @Output() nodesSelected = new EventEmitter<unknown>();
}

@Component({ selector: "task-folder-browser", standalone: true, template: "" })
class TaskFolderBrowserStub {
   @Input() rootLabel: string;
   @Input() openFolderRequest: unknown;
   @Input() openFolderPath: string;
   @Output() selectionChange = new EventEmitter<unknown>();
}

@Component({ selector: "identity-tree", standalone: true, template: "" })
class IdentityTreeStub {
   @Input() root: unknown;
   @Input() showRoot: boolean;
   @Input() searchMode: boolean;
   @Input() searchText: string;
   @Input() multiSelect: boolean;
   @Output() nodesSelected = new EventEmitter<unknown>();
}

@Directive({ selector: "[enterSubmit]", standalone: true })
class EnterSubmitStub {
   @Input() enterSubmit: (() => boolean) | boolean;
   @Output() onEnter = new EventEmitter<void>();
   @Output() onEsc = new EventEmitter<void>();
}

const MODAL_MOCK = { open: vi.fn() };
const HTTP_MOCK = { post: vi.fn(), get: vi.fn() };

function setLook(modern: boolean): void {
   document.body.classList.toggle("viz-shell", modern);
   document.body.classList.toggle("viz-classic", !modern);
}

function reasonOf(container: HTMLElement): HTMLElement | null {
   return container.querySelector(".modal-footer .dialog-footer-reason");
}

function okOf(container: HTMLElement): HTMLButtonElement {
   return container.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;
}

afterEach(() => {
   document.body.classList.remove("viz-shell", "viz-classic");
   vi.clearAllMocks();
});

describe("Create Task Folder dialog", () => {
   async function open() {
      return render(CreateTaskFolderDialogComponent, {
         importOverrides: [
            { replace: ModalHeaderComponent, with: ModalHeaderStub },
            { replace: TreeComponent, with: TreeStub },
         ],
         providers: [{ provide: NgbModal, useValue: MODAL_MOCK },
                     { provide: HttpClient, useValue: HTTP_MOCK }],
         componentInputs: { selectedNodes: [], rootNode: null },
      });
   }

   it("modern: opens with the reason in the footer and no red field", async () => {
      setLook(true);
      const { container } = await open();
      const reason = reasonOf(container);
      const input = container.querySelector("#inputNameField") as HTMLInputElement;

      expect(reason.textContent.trim()).toBe("Name is required");
      expect(reason.getAttribute("aria-live")).toBe("polite");
      expect(okOf(container).disabled).toBe(true);
      expect(okOf(container).getAttribute("aria-describedby")).toBe(reason.id);
      expect(input.classList.contains("is-invalid")).toBe(false);
      expect(container.querySelector(".invalid-feedback")).toBeNull();
      expect(container.querySelector("label.dlg-caption")).not.toBeNull();
      expect(container.querySelector("fieldset.dlg-section > legend").textContent).toContain("Scope");
   });

   it("modern: a field that was touched turns red and a valid name clears the reason", async () => {
      setLook(true);
      const { container, fixture } = await open();
      const input = container.querySelector("#inputNameField") as HTMLInputElement;
      fixture.componentInstance.control.markAsTouched();
      fixture.detectChanges();

      expect(input.classList.contains("is-invalid")).toBe(true);
      expect(input.getAttribute("aria-invalid")).toBe("true");

      fixture.componentInstance.control.setValue("Reports");
      fixture.detectChanges();

      expect(reasonOf(container)).toBeNull();
      expect(okOf(container).disabled).toBe(false);
   });

   it("classic: keeps its inline error on open and has no footer reason", async () => {
      setLook(false);
      const { container } = await open();

      expect(reasonOf(container)).toBeNull();
      expect(container.querySelector(".invalid-feedback").textContent).toContain("Name is required");
      expect(container.querySelector("label.dlg-caption")).toBeNull();
   });
});

describe("Edit Task Folder dialog", () => {
   async function open(folderName: string) {
      return render(EditTaskFolderDialog, {
         importOverrides: [{ replace: ModalHeaderComponent, with: ModalHeaderStub }],
         providers: [{ provide: HttpClient, useValue: HTTP_MOCK }],
         componentInputs: { model: <any> { folderName, owner: null } },
      });
   }

   it("modern: an empty name says why in the footer but the field is not red until touched", async () => {
      setLook(true);
      const { container, fixture } = await open("");
      const input = container.querySelector("#inputNameField") as HTMLInputElement;

      expect(reasonOf(container).textContent.trim()).toBe("_#(js:viewer.nameValid)");
      expect(okOf(container).disabled).toBe(true);
      expect(input.classList.contains("is-invalid")).toBe(false);

      fixture.componentInstance.form.get("folderName").markAsTouched();
      fixture.detectChanges();

      expect(input.classList.contains("is-invalid")).toBe(true);
   });

   it("modern: a valid name has no reason; an unchanged name says so after OK", async () => {
      setLook(true);
      const { container, fixture } = await open("Reports");

      expect(reasonOf(container)).toBeNull();

      okOf(container).click();
      fixture.detectChanges();

      expect(reasonOf(container).textContent.trim()).toBe("_#(js:Name is unchanged)");
   });

   it("classic: no footer reason", async () => {
      setLook(false);
      const { container } = await open("");

      expect(reasonOf(container)).toBeNull();
      expect(container.querySelector("label.dlg-caption")).toBeNull();
   });
});

describe("Move Task dialog", () => {
   async function open() {
      return render(MoveTaskDialogComponent, {
         importOverrides: [
            { replace: ModalHeaderComponent, with: ModalHeaderStub },
            { replace: TaskFolderBrowserComponent, with: TaskFolderBrowserStub },
         ],
         providers: [{ provide: HttpClient, useValue: HTTP_MOCK },
                     { provide: NgbModal, useValue: MODAL_MOCK }],
         componentInputs: { folders: [], items: [] },
      });
   }

   it("modern: no red block, a muted footer reason instead, gone once a folder is chosen", async () => {
      setLook(true);
      const { container, fixture } = await open();

      expect(container.querySelector(".shell-alert")).toBeNull();
      expect(reasonOf(container).textContent.trim()).toBe("_#(js:schedule.tasks.targetTaskRequired)");
      expect(okOf(container).getAttribute("aria-describedby")).toBe(reasonOf(container).id);

      fixture.componentInstance.folderSelected(<any> { data: { path: "/a" } });
      fixture.detectChanges();

      expect(reasonOf(container)).toBeNull();
      expect(okOf(container).disabled).toBe(false);
   });

   it("classic: keeps the red block and has no footer reason", async () => {
      setLook(false);
      const { container } = await open();

      expect(container.querySelector(".shell-alert--danger")).not.toBeNull();
      expect(reasonOf(container)).toBeNull();
   });
});

describe("Execute As dialog", () => {
   async function open(modern: boolean) {
      setLook(modern);
      const result = await render(ExecuteAsDialog, {
         importOverrides: [
            { replace: ModalHeaderComponent, with: ModalHeaderStub },
            { replace: IdentityTreeComponent, with: IdentityTreeStub },
         ],
         componentInputs: { type: IdentityType.USER },
      });
      const commit = vi.fn();
      result.fixture.componentInstance.onCommit.subscribe(commit);
      return { ...result, commit };
   }

   function pressEnter(container: HTMLElement): void {
      fireEvent.keyDown(container.querySelector(".modal-body"), { keyCode: 13, which: 13 });
   }

   function select(comp: ExecuteAsDialog): void {
      comp.nodeSelected([<any> { type: String(IdentityType.USER), label: "Ann", data: { name: "ann" } }]);
   }

   it("modern: names the search input and shows the reason while nothing is chosen", async () => {
      const { container, fixture } = await open(true);
      const search = container.querySelector("input[type=text]") as HTMLInputElement;

      expect(search.getAttribute("aria-label")).toBe("_#(Search)");
      expect(search.getAttribute("name")).toBeTruthy();
      expect(reasonOf(container).textContent.trim()).toBe("_#(js:schedule.executeAs.selectUser)");
      expect(okOf(container).getAttribute("aria-describedby")).toBe(reasonOf(container).id);

      select(fixture.componentInstance);
      fixture.detectChanges();

      expect(reasonOf(container)).toBeNull();
   });

   it("modern: Enter does nothing while OK is disabled and submits once a user is chosen", async () => {
      const { container, fixture, commit } = await open(true);

      pressEnter(container);
      expect(commit).not.toHaveBeenCalled();

      select(fixture.componentInstance);
      fixture.detectChanges();
      pressEnter(container);

      expect(commit).toHaveBeenCalledWith({ name: "ann", type: IdentityType.USER, alias: "Ann" });
   });

   async function searchEnterReaches(modern: boolean): Promise<number> {
      const { container } = await open(modern);
      const reached = vi.fn();
      container.querySelector(".modal-body").addEventListener("keydown", reached);
      const search = container.querySelector("input[type=text]") as HTMLInputElement;
      fireEvent.keyDown(search, { key: "Enter", keyCode: 13, which: 13 });
      return reached.mock.calls.length;
   }

   it("modern: Enter in the search box does not bubble to the dialog Enter handler", async () => {
      expect(await searchEnterReaches(true)).toBe(0);
   });

   it("classic: Enter in the search box still bubbles as before", async () => {
      expect(await searchEnterReaches(false)).toBe(1);
   });

   it("classic: markup keeps the bare enterSubmit, the unnamed input and no reason", async () => {
      const { container, fixture, commit } = await open(false);
      const search = container.querySelector("input[type=text]") as HTMLInputElement;

      expect(search.hasAttribute("aria-label")).toBe(false);
      expect(reasonOf(container)).toBeNull();

      select(fixture.componentInstance);
      fixture.detectChanges();
      pressEnter(container);

      expect(commit).not.toHaveBeenCalled();
   });
});

describe("Add Parameter dialog", () => {
   function make(name: string, value: string): AddParameterDialog {
      const dialog = new AddParameterDialog(<any> MODAL_MOCK, <any> HTTP_MOCK);
      dialog.index = -1;
      dialog.parameters = [];
      dialog.ngOnInit();
      dialog.model.name = name;
      dialog.model.value.value = value;
      dialog.form.controls["name"].setValue(name);
      dialog.form.controls["value"].setValue(value);
      return dialog;
   }

   it("names the first failing field, then clears when everything is valid", () => {
      const dialog = make("", "x");
      expect(dialog.footerReason).toBe("_#(js:parameter.name.emptyValid)");

      dialog.form.controls["name"].setValue("1 bad name!");
      expect(dialog.footerReason).toBe("_#(js:parameter.name.characterValid)");

      dialog.model.value.value = "";
      dialog.form.controls["name"].setValue("good");
      dialog.form.controls["value"].setValue("");
      expect(dialog.footerReason).toBe("_#(js:parameter.value.emptyValid)");

      dialog.model.value.value = "x";
      dialog.form.controls["value"].setValue("x");
      expect(dialog.footerReason).toBeNull();
   });

   it("Enter respects validity in the modern look and always submits in Classic", () => {
      const dialog = make("", "x");

      setLook(true);
      expect(dialog.enterSubmit()).toBe(false);
      dialog.form.controls["name"].setValue("good");
      expect(dialog.enterSubmit()).toBe(true);

      setLook(false);
      dialog.form.controls["name"].setValue("");
      expect(dialog.enterSubmit()).toBe(true);
   });
});
