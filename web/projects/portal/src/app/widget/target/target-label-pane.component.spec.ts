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
 * Bug #84564: the label edit control of Add/Edit Target is a real, named button that opens the
 * editor from the keyboard; the editor textarea and Apply are named.
 */

import { ComponentFixture, TestBed } from "@angular/core/testing";
import { TargetLabelPane } from "./target-label-pane.component";

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

describe("TargetLabelPane keyboard and names (Bug #84564)", () => {
   let fixture: ComponentFixture<TargetLabelPane>;
   const trigger = (): HTMLButtonElement => fixture.nativeElement.querySelector("button");
   const isOpen = () => document.body.querySelector(".popup-editor__container") != null;

   beforeEach(async () => {
      document.body.classList.add("viz-shell");
      TestBed.configureTestingModule({ imports: [TargetLabelPane] });
      fixture = TestBed.createComponent(TargetLabelPane);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach((e) => e.remove());
   });

   it("#84564-1 the trigger is a named button with aria-haspopup and bound aria-expanded", async () => {
      const btn = trigger();
      expect(btn.tagName).toBe("BUTTON");
      expect(btn.getAttribute("type")).toBe("button");
      expect(btn.getAttribute("aria-label")).toBeTruthy();
      expect(btn.getAttribute("aria-haspopup")).toBe("dialog");
      expect(btn.getAttribute("aria-expanded")).toBe("false");
      btn.focus();
      expect(document.activeElement).toBe(btn);
      btn.click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
      expect(isOpen()).toBe(true);
      expect(btn.getAttribute("aria-expanded")).toBe("true");
   });

   it("#84564-2 the textarea and Apply are named", async () => {
      trigger().click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
      expect(document.body.querySelector("textarea").getAttribute("aria-label")).toBeTruthy();
      expect(document.body.querySelector(".popup-editor__button")
         .getAttribute("aria-label")).toBeTruthy();
   });

   it("#84564-3 Esc closes the editor and focus returns to the button", async () => {
      const btn = trigger();
      btn.click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
      (document.activeElement as HTMLElement)?.blur?.();
      document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      document.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
      await tick();
      fixture.detectChanges();
      expect(isOpen()).toBe(false);
      expect(document.activeElement).toBe(btn);
      expect(btn.getAttribute("aria-expanded")).toBe("false");
   });

   it("#84564-4 Classic keeps the old div trigger without the new attributes", async () => {
      fixture.destroy();
      document.body.classList.remove("viz-shell");
      fixture = TestBed.createComponent(TargetLabelPane);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector("button")).toBeNull();
      const old = fixture.nativeElement.querySelector("div > div.btn.btn-light.btn-sm");
      expect(old).not.toBeNull();
      expect(old.getAttribute("aria-haspopup")).toBeNull();
      old.click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
      expect(isOpen()).toBe(true);
      expect(document.body.querySelector("textarea").hasAttribute("aria-label")).toBe(false);
   });

   // ng-bootstrap's modal window dismisses on an Esc keydown that is not default-prevented
   // (checked a frame later), whichever element inside it had the focus
   function fakeModal(): { dismissed: () => boolean } {
      let dismissed = false;
      const modal = document.createElement("div");
      document.body.appendChild(modal);
      modal.appendChild(fixture.nativeElement);
      modal.addEventListener("keydown", (e: KeyboardEvent) => {
         if(e.key === "Escape") {
            requestAnimationFrame(() => {
               if(!e.defaultPrevented) {
                  dismissed = true;
               }
            });
         }
      });
      return { dismissed: () => dismissed };
   }

   it("#84564-5 Esc in the open editor closes only the editor, not the dialog", async () => {
      const modal = fakeModal();
      const btn = trigger();
      btn.focus();
      btn.click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
      expect(isOpen()).toBe(true);
      btn.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true,
                                                      cancelable: true }));
      document.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
      await tick(50);
      fixture.detectChanges();
      expect(modal.dismissed()).toBe(false);
      expect(isOpen()).toBe(false);
      expect(document.activeElement).toBe(btn);

      // a second Esc, with the editor closed, is the dialog's own (existing behaviour)
      btn.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true,
                                                      cancelable: true }));
      await tick(50);
      expect(modal.dismissed()).toBe(true);
      modal.dismissed();
   });
});
