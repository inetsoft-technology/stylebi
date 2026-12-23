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
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../../common/util/component-tool";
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
      // the default (first) option is drawn last in the modern look
      expect(document.activeElement).toBe(buttons[1]);
      expect(focus).toHaveBeenCalledTimes(1);
      expect(focus.mock.instances[0]).toBe(buttons[1]);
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

      expect(buttons[1].textContent.trim()).toBe("Delete");
      expect(buttons[1].classList.contains("btn-danger")).toBe(true);
      expect(buttons[1].classList.contains("btn-primary")).toBe(false);
      expect(buttons[0].classList.contains("btn-default")).toBe(true);
   });

   it("[D2] focuses the safe Cancel button first for a destructive confirm", () => {
      document.body.classList.add("viz-shell");
      const focus = vi.spyOn(HTMLElement.prototype, "focus");
      const buttons = open(DELETE, true).querySelectorAll("button");

      // modern order: Cancel, Delete; the safe Cancel button is focused
      expect(document.activeElement).toBe(buttons[0]);
      expect(focus).toHaveBeenCalledWith({ focusVisible: false });
      expect(buttons[1].hasAttribute("autofocus")).toBe(false);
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

      // modern order: Cancel, No, Yes (the first option, primary and focused, is last)
      expect(Array.from(buttons).map(b => b.textContent.trim())).toEqual(["Cancel", "No", "Yes"]);
      expect(buttons[2].classList.contains("btn-primary")).toBe(true);
      expect(document.activeElement).toBe(buttons[2]);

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

// Bug #84351: the optional destructive / focus / emphasize settings of a confirm
describe("MessageDialog — confirm options (#84351)", () => {
   let fixture: ComponentFixture<MessageDialog>;
   const OPTIONS = [{ symbol: "yes", label: "Delete" }, { symbol: "no", label: "Cancel" }];

   beforeEach(() => {
      document.body.classList.add("viz-shell");
      TestBed.configureTestingModule({ imports: [MessageDialog] });
      fixture = TestBed.createComponent(MessageDialog);
   });

   afterEach(() => {
      vi.restoreAllMocks();
      document.body.classList.remove("viz-shell");
      fixture.nativeElement.remove();
   });

   function open(init: (dialog: MessageDialog) => void): HTMLElement {
      init(fixture.componentInstance);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   // G3: a caller without options renders as before
   it("G3: without options the first button is primary, the others default, nothing destructive", () => {
      const root = open(dialog => {
         dialog.title = "Confirm";
         dialog.message = "Restore?";
         dialog.options = [{ symbol: "yes", label: "Yes" }, { symbol: "no", label: "No" }];
      });
      const [no, yes] = Array.from(root.querySelectorAll("button"));
      expect(yes.className).toBe("btn btn-primary");
      expect(no.className).toBe("btn btn-default");
      expect(yes.getAttribute("autofocus")).toBe("");
      expect(no.hasAttribute("autofocus")).toBe(false);
      expect(root.querySelector(".message-dialog--destructive")).toBeNull();
      expect(root.querySelector("strong")).toBeNull();
      expect(document.activeElement).toBe(yes);
      expect(root.querySelector(".modal-title").textContent).toBe("Confirm");
   });

   // G1, G2: the options give the destructive Delete, the focused Cancel and the bold name
   it("G2: the options give a destructive Delete, the focus on Cancel (without a ring at open) and a bold name", () => {
      const focus = vi.spyOn(HTMLElement.prototype, "focus");
      const root = open(dialog => {
         dialog.title = "Delete bookmark";
         dialog.message = "Do you want to delete the bookmark 'Team view'?";
         dialog.options = OPTIONS;
         dialog.destructiveSymbol = "yes";
         dialog.focusSymbol = "no";
         dialog.emphasize = "Team view";
      });
      const [cancel, del] = Array.from(root.querySelectorAll("button"));
      expect(root.querySelector(".message-dialog--destructive")).not.toBeNull();
      expect(del.classList).toContain("btn-destructive");
      expect(del.classList).not.toContain("btn-primary");
      expect(del.classList).not.toContain("btn-default");
      expect(cancel.classList).toContain("btn-default");
      expect(del.textContent).toBe("Delete");
      expect(document.activeElement).toBe(cancel);
      expect(focus.mock.instances[0]).toBe(cancel);
      expect(focus).toHaveBeenCalledWith({ focusVisible: false });
      expect(root.querySelector(".modal-title").textContent).toBe("Delete bookmark");
      const text = root.querySelector(".message-dialog__text");
      expect(text.textContent).toBe("Do you want to delete the bookmark 'Team view'?");
      expect(text.querySelector("strong").textContent).toBe("Team view");
   });

   it("G1c: a name with markup characters is shown as text", () => {
      const root = open(dialog => {
         dialog.message = "Delete '<img src=x onerror=alert(1)>'?";
         dialog.options = OPTIONS;
         dialog.emphasize = "<img src=x onerror=alert(1)>";
      });
      const text = root.querySelector(".message-dialog__text");
      expect(text.querySelector("img")).toBeNull();
      expect(text.querySelector("strong").textContent).toBe("<img src=x onerror=alert(1)>");
      expect(text.textContent).toBe("Delete '<img src=x onerror=alert(1)>'?");
   });

   it("an emphasized text that is not in the message changes nothing", () => {
      const root = open(dialog => {
         dialog.message = "Plain message";
         dialog.options = OPTIONS;
         dialog.emphasize = "missing";
      });
      expect(root.querySelector("strong")).toBeNull();
      expect(root.querySelector(".message-dialog__text").textContent).toBe("Plain message");
   });

   // the optional trailing parameters of the helpers reach the dialog; none leaves it as before
   it("showConfirmDialog passes its options to the dialog, and none sets nothing", async () => {
      const dialog = new MessageDialog();
      const modal = { componentInstance: dialog, result: Promise.resolve("no"), close: vi.fn() };
      const service = { open: vi.fn(() => modal) } as unknown as NgbModal;
      dialog.onCommit.subscribe(symbol => modal.close(symbol));

      await ComponentTool.showConfirmDialog(service, "Delete bookmark", "Delete 'A'?",
         { yes: "Delete", no: "Cancel" }, { backdrop: "static" }, false,
         { destructiveSymbol: "yes", focusSymbol: "no", emphasize: "A" });
      expect(dialog.destructiveSymbol).toBe("yes");
      expect(dialog.focusSymbol).toBe("no");
      expect(dialog.emphasize).toBe("A");
      expect(dialog.options.map(o => o.symbol)).toEqual(["yes", "no"]);

      const plain = new MessageDialog();
      const plainModal = { componentInstance: plain, result: Promise.resolve("ok"), close: vi.fn() };
      await ComponentTool.showMessageDialog(
         { open: vi.fn(() => plainModal) } as unknown as NgbModal, "T", "another message");
      expect(plain.destructiveSymbol).toBeNull();
      expect(plain.focusSymbol).toBeNull();
      expect(plain.emphasize).toBeNull();
   });
});

// #85226: the modern look draws the primary (first) option last: Cancel, primary
describe("MessageDialog - footer order (#85226)", () => {
   let fixture: ComponentFixture<MessageDialog>;

   function open(options: { symbol: string, label: string }[]): HTMLElement {
      TestBed.configureTestingModule({ imports: [MessageDialog] });
      fixture = TestBed.createComponent(MessageDialog);
      fixture.componentInstance.title = "Confirm";
      fixture.componentInstance.message = "Sure?";
      fixture.componentInstance.options = options;
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   const labels = (root: HTMLElement) =>
      Array.from(root.querySelectorAll(".modal-footer button")).map(b => b.textContent.trim());

   afterEach(() => {
      fixture?.nativeElement.remove();
      document.body.classList.remove("viz-shell");
   });

   const OK_CANCEL = [{ symbol: "ok", label: "OK" }, { symbol: "cancel", label: "Cancel" }];

   it("modern look: Cancel before OK, OK is primary and has the initial focus and autofocus", () => {
      document.body.classList.add("viz-shell");
      const root = open(OK_CANCEL);
      const buttons = root.querySelectorAll(".modal-footer button");

      expect(labels(root)).toEqual(["Cancel", "OK"]);
      expect(buttons[1].classList).toContain("btn-primary");
      expect(buttons[1].getAttribute("autofocus")).toBe("");
      expect(buttons[0].hasAttribute("autofocus")).toBe(false);
      expect(document.activeElement).toBe(buttons[1]);
   });

   it("modern look: a click answers with the symbol of the button, whatever the order", () => {
      document.body.classList.add("viz-shell");
      const root = open(OK_CANCEL);
      const committed: string[] = [];
      fixture.componentInstance.onCommit.subscribe((s: string) => committed.push(s));
      const buttons = root.querySelectorAll<HTMLElement>(".modal-footer button");

      buttons[1].click();
      buttons[0].click();

      expect(committed).toEqual(["ok", "cancel"]);
   });

   it("classic look: OK before Cancel as before", () => {
      const root = open(OK_CANCEL);
      const buttons = root.querySelectorAll(".modal-footer button");

      expect(labels(root)).toEqual(["OK", "Cancel"]);
      expect(buttons[0].classList).toContain("btn-primary");
      expect(document.activeElement).toBe(buttons[0]);
   });

   it("a single button is unchanged in both looks", () => {
      expect(labels(open([{ symbol: "ok", label: "OK" }]))).toEqual(["OK"]);
      fixture.nativeElement.remove();
      TestBed.resetTestingModule();
      document.body.classList.add("viz-shell");
      expect(labels(open([{ symbol: "ok", label: "OK" }]))).toEqual(["OK"]);
   });
});
