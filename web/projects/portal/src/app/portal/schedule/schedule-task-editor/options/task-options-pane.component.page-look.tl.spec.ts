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
 * TaskOptionsPane - page look (#85259): the Time Zone shows the local zone when the model has none, the
 * markup carries the card and the type-select hook, and the modern rules (source-guarded) give the page
 * the Condition tab's family while Classic keeps its column.
 */

import { provideHttpClient } from "@angular/common/http";
import { FormBuilder } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { ScheduleUsersService } from "../../../../../../../shared/schedule/schedule-users.service";
import { TaskOptionsPane } from "./task-options-pane.component";
import {
   createScheduleUsersStub,
   makeTaskOptionsPaneModel,
   makeTimeZoneModel,
} from "./task-options-pane.component.test-helpers";

const dir = dirname(fileURLToPath(import.meta.url));
const scss = readFileSync(join(dir, "task-options-pane.component.scss"), "utf-8").replace(/\r\n/g, "\n");

async function renderPane(timeZone: string | null) {
   const usersService = createScheduleUsersStub();
   usersService.adminName$.next("admin");
   const result = await render(TaskOptionsPane, {
      providers: [
         {provide: ScheduleUsersService, useValue: usersService},
         {provide: NgbModal, useValue: {open: vi.fn()}},
         provideHttpClient(),
      ],
      componentInputs: {
         model: makeTaskOptionsPaneModel({timeZone}),
         taskName: "Nightly",
         parentForm: new FormBuilder().group({}),
         timeZoneOptions: [makeTimeZoneModel({timeZoneId: "UTC"})],
      },
   });
   return result.fixture.componentInstance;
}

describe("TaskOptionsPane - page look (#85259)", () => {
   it("criterion 2: a task with no stored time zone shows the local zone, not a blank", async () => {
      const local = Intl.DateTimeFormat().resolvedOptions().timeZone;
      const comp = await renderPane(null);

      expect(comp.form.get("timeZone").value).toBe(local);
      expect(comp._model.timeZone).toBeNull();
   });

   it("a stored time zone is kept", async () => {
      const comp = await renderPane("UTC");

      expect(comp.form.get("timeZone").value).toBe("UTC");
   });

   it("criteria 1 and 3: the fields sit in a card and the type select has its width hook", async () => {
      await renderPane(null);

      expect(document.querySelector(".task-options-pane > .task-options-pane__card")).not.toBeNull();
      expect(document.querySelector(".task-options-pane__execute-as-type")).not.toBeNull();
   });

   it("criteria 1, 3 and 6: modern rules are gated on .viz-shell; the wrappers are display:contents in Classic", () => {
      const modern = scss.slice(scss.indexOf(":host-context(.viz-shell) {"));

      expect(scss).toMatch(/\.task-options-pane__card,\s*\.task-options-pane__card-body \{\s*display: contents;/);
      expect(modern).toMatch(/\.task-options-pane \{[^}]*max-width: none;/);
      expect(modern).toMatch(/\.task-options-pane__card \{[^}]*background-color: var\(--inet-card-bg-color\)/);
      expect(modern).toMatch(/\.task-options-pane__execute-as-type \{[^}]*flex: 0 0 9em;[^}]*min-width: 9em;/);
      // the Classic column is untouched
      expect(scss).toMatch(/\.task-options-pane \{[^}]*width: 600px;/);
   });
});
