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
 * #85226: footer button order of the Select Emails dialog. Modern look (body.viz-shell):
 * Reset, Cancel, OK. Classic: Reset, OK, Cancel as before.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { render } from "@testing-library/angular";
import { of } from "rxjs";

import { EmailAddrDialog } from "./email-addr-dialog.component";
import { ModelService } from "../services/model.service";
import { CurrentUserService } from "../../../../../shared/util/current-user.service";
import { DragService } from "../services/drag.service";

async function open() {
   return render(EmailAddrDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         provideHttpClient(),
         { provide: ModelService, useValue: { getModel: () => of([]) } },
         { provide: CurrentUserService, useValue: { getPortalCurrentUser: () => of(null) } },
         { provide: DragService, useValue: { reset: vi.fn(), put: vi.fn() } },
      ],
      componentInputs: { model: { rootTree: { children: [], label: "Users", expanded: true,
                                               leaf: false, type: "-2" } }, embeddedOnly: true },
   });
}

describe("Select Emails footer button order (#85226)", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   const labels = (root: HTMLElement) =>
      Array.from(root.querySelectorAll(".modal-footer button"))
         .map(b => b.textContent.replace(/\s+/g, " ").trim());

   it("modern look: Reset, Cancel, OK with OK primary", async () => {
      document.body.classList.add("viz-shell");
      const { fixture } = await open();
      const buttons = fixture.nativeElement.querySelectorAll(".modal-footer button");

      expect(labels(fixture.nativeElement)).toEqual(["_#(Reset)", "_#(Cancel)", "_#(OK)"]);
      expect(buttons[2].classList).toContain("btn-primary");
   });

   it("modern look: Cancel closes the dialog", async () => {
      document.body.classList.add("viz-shell");
      const { fixture } = await open();
      const spy = vi.spyOn(fixture.componentInstance, "close").mockImplementation(() => {});

      fixture.nativeElement.querySelectorAll(".modal-footer button")[1].click();

      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("Classic: Reset, OK, Cancel as before", async () => {
      const { fixture } = await open();

      expect(labels(fixture.nativeElement)).toEqual(["_#(Reset)", "_#(OK)", "_#(Cancel)"]);
   });
});
