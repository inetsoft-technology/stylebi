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
 * #85252: OK must take the current text of the Others box even when it is clicked right after
 * typing, before the 300 ms debounce of the box has fired.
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

function typeOthers(root: HTMLElement, text: string): void {
   const input = root.querySelector<HTMLInputElement>("input[formcontrolname='otherEmail']");
   input.value = text;
   input.dispatchEvent(new Event("input", { bubbles: true }));
}

describe("Select Emails: Others text is committed by OK (#85252)", () => {
   it("OK pressed immediately after typing emits the typed address", async () => {
      const { fixture } = await open();
      const committed: any[] = [];
      fixture.componentInstance.onCommit.subscribe(v => committed.push(v));

      typeOthers(fixture.nativeElement, "a@b.com");
      // no timer advance: the 300 ms debounce has not fired
      fixture.componentInstance.ok();

      expect(committed).toHaveLength(1);
      expect(committed[0].emails).toBe("a@b.com");
   });

   it("OK with an untouched Others box still emits the existing addresses", async () => {
      const { fixture } = await open();
      const committed: any[] = [];
      fixture.componentInstance.onCommit.subscribe(v => committed.push(v));
      fixture.componentInstance.addresses = "";

      fixture.componentInstance.ok();

      expect(committed).toHaveLength(1);
      expect(committed[0].emails).toBe("");
   });
});
