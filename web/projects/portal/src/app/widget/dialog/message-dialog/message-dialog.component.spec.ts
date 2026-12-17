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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { MessageDialog } from "./message-dialog.component";

describe("MessageDialog", () => {
   let fixture: ComponentFixture<MessageDialog>;

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [MessageDialog] });
      fixture = TestBed.createComponent(MessageDialog);
      fixture.componentInstance.title = "Confirm";
      fixture.componentInstance.message = "Restore?";
      fixture.componentInstance.options = [
         { label: "Yes", value: "yes" } as any,
         { label: "No", value: "no" } as any
      ];
   });

   afterEach(() => {
      vi.restoreAllMocks();
      document.body.classList.remove("viz-shell");
   });

   it("focuses the default button without showing keyboard focus in the modern shell", () => {
      document.body.classList.add("viz-shell");
      const focus = vi.spyOn(HTMLElement.prototype, "focus");
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();

      const buttons = fixture.nativeElement.querySelectorAll("button");
      expect(buttons.length).toBe(2);
      expect(document.activeElement).toBe(buttons[0]);
      expect(focus).toHaveBeenCalledTimes(1);
      expect(focus.mock.instances[0]).toBe(buttons[0]);
      expect(focus).toHaveBeenCalledWith({ focusVisible: false });

      fixture.nativeElement.remove();
   });

   it("focuses the default button with a plain focus() for a classic organization (Bug #82528)", () => {
      const focus = vi.spyOn(HTMLElement.prototype, "focus");
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();

      const buttons = fixture.nativeElement.querySelectorAll("button");
      expect(document.activeElement).toBe(buttons[0]);
      expect(focus).toHaveBeenCalledTimes(1);
      expect(focus.mock.instances[0]).toBe(buttons[0]);
      expect(focus).toHaveBeenCalledWith();

      fixture.nativeElement.remove();
   });
});

describe("MessageDialog - modern look of confirm dialogs (Delete)", () => {
   let fixture: ComponentFixture<MessageDialog>;

   function open(options: { symbol: string, label: string }[], destructive: boolean): HTMLElement {
      TestBed.configureTestingModule({ imports: [MessageDialog] });
      fixture = TestBed.createComponent(MessageDialog);
      fixture.componentInstance.title = "Confirm";
      fixture.componentInstance.message = "Are you sure?";
      fixture.componentInstance.options = options;
      fixture.componentInstance.destructive = destructive;
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   const DELETE = [{ symbol: "ok", label: "Delete" }, { symbol: "cancel", label: "Cancel" }];

   afterEach(() => {
      vi.restoreAllMocks();
      fixture?.nativeElement.remove();
      document.body.classList.remove("viz-shell");
   });

   function escape(el: HTMLElement) {
      el.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
   }

   it("[D1] draws the first button of a destructive confirm as a danger button in the modern shell", () => {
      document.body.classList.add("viz-shell");
      const buttons = open(DELETE, true).querySelectorAll("button");

      expect(buttons[0].textContent.trim()).toBe("Delete");
      expect(buttons[0].classList.contains("btn-danger")).toBe(true);
      expect(buttons[0].classList.contains("btn-primary")).toBe(false);
      expect(buttons[1].classList.contains("btn-default")).toBe(true);
   });

   it("[D2] focuses the safe Cancel button first for a destructive confirm", () => {
      document.body.classList.add("viz-shell");
      const focus = vi.spyOn(HTMLElement.prototype, "focus");
      const buttons = open(DELETE, true).querySelectorAll("button");

      expect(document.activeElement).toBe(buttons[1]);
      expect(focus).toHaveBeenCalledWith({ focusVisible: false });
      expect(buttons[0].hasAttribute("autofocus")).toBe(false);
   });

   it("[D4] answers a confirm with its Cancel option on Escape", () => {
      document.body.classList.add("viz-shell");
      const el = open(DELETE, true);
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));

      escape(el.querySelector("button"));

      expect(committed).toEqual(["cancel"]);
   });

   it("[D9] keeps the first button primary and focused, and answers Yes/No/Cancel with Cancel on Escape", () => {
      document.body.classList.add("viz-shell");
      const el = open([{ symbol: "yes", label: "Yes" }, { symbol: "no", label: "No" },
                       { symbol: "cancel", label: "Cancel" }], false);
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));
      const buttons = el.querySelectorAll("button");

      expect(buttons[0].classList.contains("btn-primary")).toBe(true);
      expect(document.activeElement).toBe(buttons[0]);

      escape(buttons[0]);

      expect(committed).toEqual(["cancel"]);
   });

   it("[D9] never answers a Yes/No question with No on Escape (No may discard work)", () => {
      document.body.classList.add("viz-shell");
      const el = open([{ symbol: "yes", label: "Yes" }, { symbol: "no", label: "No" }], false);
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));

      escape(el.querySelector("button"));

      expect(committed).toEqual([]);
   });

   it("[D10] ignores Escape for a message with a single OK button", () => {
      document.body.classList.add("viz-shell");
      const el = open([{ symbol: "ok", label: "OK" }], false);
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));

      escape(el.querySelector("button"));

      expect(committed).toEqual([]);
   });

   it("[D11] ignores Escape for a choice without a cancel or no option (Trap)", () => {
      document.body.classList.add("viz-shell");
      const el = open([{ symbol: "undo", label: "Undo" }, { symbol: "continue", label: "Keep and Continue" }], false);
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));

      escape(el.querySelector("button"));

      expect(committed).toEqual([]);
   });

   function tab(el: Element, shiftKey: boolean): KeyboardEvent {
      const event = new KeyboardEvent("keydown", { key: "Tab", shiftKey, bubbles: true, cancelable: true });
      el.dispatchEvent(event);
      return event;
   }

   it("[D5] wraps Tab from the last button to the first and Shift+Tab back, inside the dialog", () => {
      document.body.classList.add("viz-shell");
      const buttons = open(DELETE, true).querySelectorAll("button");

      buttons[1].focus();
      expect(tab(buttons[1], false).defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(buttons[0]);

      expect(tab(buttons[0], true).defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(buttons[1]);
   });

   it("[D5] leaves Tab between the buttons to the browser", () => {
      document.body.classList.add("viz-shell");
      const buttons = open(DELETE, true).querySelectorAll("button");

      buttons[0].focus();

      expect(tab(buttons[0], false).defaultPrevented).toBe(false);
   });

   it("[D5] keeps focus on the only button of a message dialog", () => {
      document.body.classList.add("viz-shell");
      const buttons = open([{ symbol: "ok", label: "OK" }], false).querySelectorAll("button");

      expect(tab(buttons[0], false).defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(buttons[0]);
   });

   it("[D5] does not move focus that is on a link in the message", () => {
      document.body.classList.add("viz-shell");
      const el = open(DELETE, true);
      const link = document.createElement("a");
      link.href = "#";
      el.querySelector("p").appendChild(link);
      link.focus();

      expect(tab(link, false).defaultPrevented).toBe(false);
      expect(tab(link, true).defaultPrevented).toBe(false);
   });

   it("[C2] does not trap Tab in a classic organization", () => {
      const buttons = open(DELETE, true).querySelectorAll("button");

      buttons[1].focus();

      expect(tab(buttons[1], false).defaultPrevented).toBe(false);
   });

   it("[C2] keeps the main look for a destructive confirm in a classic organization", () => {
      const focus = vi.spyOn(HTMLElement.prototype, "focus");
      const el = open(DELETE, true);
      const buttons = el.querySelectorAll("button");
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));

      expect(buttons[0].classList.contains("btn-primary")).toBe(true);
      expect(buttons[0].classList.contains("btn-danger")).toBe(false);
      expect(document.activeElement).toBe(buttons[0]);
      expect(focus).toHaveBeenCalledWith();

      escape(buttons[0]);

      expect(committed).toEqual([]);
   });
});
