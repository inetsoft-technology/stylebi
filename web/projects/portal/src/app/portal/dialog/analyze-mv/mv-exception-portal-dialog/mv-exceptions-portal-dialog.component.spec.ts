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
 * MV Analysis Exceptions dialog - modern look (Bug #84403). In a unit test the localization
 * markers stay in the text.
 */
import { provideHttpClient } from "@angular/common/http";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { MVExceptionsPortalDialogComponent } from "./mv-exceptions-portal-dialog.component";

const K = (text: string) => `_#(${text})`;

describe("MVExceptionsPortalDialogComponent - modern look (#84403)", () => {
   let fixture: ComponentFixture<MVExceptionsPortalDialogComponent>;
   let comp: MVExceptionsPortalDialogComponent;
   let el: HTMLElement;

   async function open(modern: boolean, exceptions: any[] = [{ viewsheet: "Examples/Census", reasons: "Because" }]) {
      document.body.classList.toggle("viz-shell", modern);
      document.body.classList.toggle("viz-classic", !modern);
      TestBed.configureTestingModule({
         imports: [MVExceptionsPortalDialogComponent],
         providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      fixture = TestBed.createComponent(MVExceptionsPortalDialogComponent);
      comp = fixture.componentInstance;
      comp.exceptions = exceptions;
      el = fixture.nativeElement;
      document.body.appendChild(el);
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
   }

   const escape = (target: Element) => {
      const event = new KeyboardEvent("keydown", { key: "Escape", keyCode: 27, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      return event;
   };

   afterEach(() => {
      fixture?.destroy();
      el?.remove();
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   it("[16b/D33] intro with the exact text, then the table shell class, Asset and Reasons columns", async () => {
      await open(true);
      expect(el.querySelector(".mv-exceptions-intro").textContent.trim()).toBe(K(
         "The analysis found issues with the assets below. Proceed to continue to the result, or Cancel to go back."));
      expect(el.querySelector(".mv-exceptions-intro").nextElementSibling.classList
         .contains("mv-exceptions-table-shell")).toBe(true);
      expect(Array.from(el.querySelectorAll("th")).map(th => th.textContent.trim()))
         .toEqual([K("Asset"), K("Reasons")]);
      expect(el.querySelector("td.mv-exceptions-asset").textContent.trim()).toBe("Examples/Census");
   });

   it("[5c/16] the Empty row is a muted centred cell", async () => {
      await open(true, []);
      expect(el.querySelector("td.mv-exceptions-empty").textContent.trim()).toBe(K("Empty"));
   });

   it("[16e/15c] Proceed (primary) then Cancel, Proceed has the initial focus", async () => {
      await open(true);
      const buttons = Array.from(el.querySelectorAll<HTMLElement>(".modal-footer button"));
      expect(buttons.map(b => b.textContent.trim())).toEqual([K("Proceed"), K("Cancel")]);
      expect(buttons[0].classList.contains("btn-primary")).toBe(true);
      expect(document.activeElement).toBe(buttons[0]);
   });

   it("[16e] Proceed commits, Cancel cancels, Escape is Cancel (also from the body)", async () => {
      await open(true);
      const commit = vi.fn();
      const cancel = vi.fn();
      comp.onCommit.subscribe(commit);
      comp.onCancel.subscribe(cancel);
      const buttons = Array.from(el.querySelectorAll<HTMLElement>(".modal-footer button"));
      buttons[0].click();
      expect(commit).toHaveBeenCalledTimes(1);
      buttons[1].click();
      expect(cancel).toHaveBeenCalledTimes(1);
      const event = escape(el.querySelector("td"));
      expect(event.defaultPrevented).toBe(true);
      expect(cancel).toHaveBeenCalledTimes(2);
      expect(commit).toHaveBeenCalledTimes(1);
   });

   it("[20] Classic keeps the old table and buttons, Escape in the body does nothing", async () => {
      await open(false);
      expect(el.querySelector(".mv-exceptions-intro")).toBeNull();
      expect(el.querySelector(".mv-exceptions-table-shell")).toBeNull();
      expect(el.querySelector("table.table-bordered")).not.toBeNull();
      expect(el.querySelector(".mv-footer-btn")).toBeNull();
      const cancel = vi.fn();
      comp.onCancel.subscribe(cancel);
      escape(el.querySelector("td"));
      expect(cancel).not.toHaveBeenCalled();
   });
});
