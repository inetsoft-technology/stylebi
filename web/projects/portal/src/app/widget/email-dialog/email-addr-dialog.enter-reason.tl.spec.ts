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
 * #85258: Select Emails: Enter submits through a valued enterSubmit, and the modern footer
 * explains a disabled OK in an aria-live reason line that OK points to with aria-describedby.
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

function pressEnter(root: HTMLElement, target: Element = root.querySelector(".modal-body")): void {
   const ev = new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true });
   Object.defineProperty(ev, "keyCode", { value: 13 });
   target.dispatchEvent(ev);
}

describe("Select Emails Enter and footer reason (#85258)", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("Enter submits when the form is valid", async () => {
      const { fixture } = await open();
      const ok = vi.spyOn(fixture.componentInstance, "ok").mockImplementation(() => {});

      pressEnter(fixture.nativeElement);

      expect(ok).toHaveBeenCalledTimes(1);
   });

   it("Enter does nothing when the form is invalid", async () => {
      const { fixture } = await open();
      const ok = vi.spyOn(fixture.componentInstance, "ok").mockImplementation(() => {});

      typeOthers(fixture.nativeElement, "not-an-email");
      pressEnter(fixture.nativeElement);

      expect(ok).not.toHaveBeenCalled();
   });

   it("Enter in the Others box submits when valid", async () => {
      const { fixture } = await open();
      const ok = vi.spyOn(fixture.componentInstance, "ok").mockImplementation(() => {});
      const input = fixture.nativeElement.querySelector("input[formcontrolname='otherEmail']");
      typeOthers(fixture.nativeElement, "a@b.com");
      input.focus();

      pressEnter(fixture.nativeElement, input);

      expect(ok).toHaveBeenCalledTimes(1);
   });

   it("Enter right after typing in Others commits the typed address (flush before debounce)", async () => {
      const { fixture } = await open();
      const committed: any[] = [];
      fixture.componentInstance.onCommit.subscribe(v => committed.push(v));
      const input = fixture.nativeElement.querySelector("input[formcontrolname='otherEmail']");
      input.focus();
      typeOthers(fixture.nativeElement, "a@b.com");

      pressEnter(fixture.nativeElement, input);

      expect(committed).toHaveLength(1);
      expect(committed[0].emails).toBe("a@b.com");
   });

   it("Enter in the Search box or on a list row does not submit", async () => {
      const { fixture } = await open();
      const ok = vi.spyOn(fixture.componentInstance, "ok").mockImplementation(() => {});
      const root: HTMLElement = fixture.nativeElement;
      const search = root.querySelector<HTMLInputElement>("input[placeholder='_#(Search)']");
      const row = document.createElement("div");
      row.tabIndex = -1;
      root.querySelector(".modal-body").appendChild(row);

      for(const el of [search, row]) {
         el.focus();
         pressEnter(root, el);
      }

      expect(ok).not.toHaveBeenCalled();
   });

   it("modern look: a reason line and aria-describedby appear only while OK is disabled", async () => {
      document.body.classList.add("viz-shell");
      const { fixture } = await open();
      const root: HTMLElement = fixture.nativeElement;
      const reason = () => root.querySelector<HTMLElement>(".modal-footer .dialog-footer-reason");
      const okButton = () => root.querySelector<HTMLButtonElement>(".modal-footer .btn-primary");

      expect(reason().textContent.trim()).toBe("");
      expect(reason().getAttribute("aria-live")).toBe("polite");
      expect(okButton().hasAttribute("aria-describedby")).toBe(false);

      typeOthers(root, "not-an-email");
      fixture.detectChanges();

      expect(okButton().disabled).toBe(true);
      expect(reason().textContent.trim()).toBe("_#(js:viewer.mailto.invalidToEmail)");
      expect(okButton().getAttribute("aria-describedby")).toBe(reason().id);
   });

   it("modern look: Reset stays the first footer button, Cancel and OK follow", async () => {
      document.body.classList.add("viz-shell");
      const { fixture } = await open();
      const labels = Array.from(fixture.nativeElement.querySelectorAll(".modal-footer button"))
         .map((b: HTMLElement) => b.textContent.trim());

      expect(labels).toEqual(["_#(Reset)", "_#(Cancel)", "_#(OK)"]);
      expect(fixture.nativeElement.querySelector(".modal-footer button").classList).toContain("me-auto");
   });

   it("Classic: no reason line", async () => {
      const { fixture } = await open();

      expect(fixture.nativeElement.querySelector(".dialog-footer-reason")).toBeNull();
      expect(fixture.nativeElement.querySelector(".modal-footer button").classList).not.toContain("me-auto");
   });
});
