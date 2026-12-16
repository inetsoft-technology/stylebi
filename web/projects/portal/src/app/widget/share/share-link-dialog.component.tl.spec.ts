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
 * ShareLinkDialog — modern look (#84265, L1-L4, A5.1)
 *
 * The clipboard directive is stubbed: a real clipboard call fails in jsdom, so cbOnSuccess
 * would never fire. The stub emits cbOnSuccess on click, like ngx-clipboard does on success.
 * Message markers appear unresolved ("_#(Copy)") because the test build does not run the
 * message preprocessor.
 */

import { Directive, EventEmitter, HostListener, Input, NO_ERRORS_SCHEMA, Output } from "@angular/core";
import { ClipboardModule } from "ngx-clipboard";
import { render } from "@testing-library/angular";
import { of } from "rxjs";

import { ShareLinkDialog } from "./share-link-dialog.component";
import { ShareService } from "./share.service";

@Directive({ selector: "[ngxClipboard]", standalone: true })
class ClipboardStub {
   @Input() cbContent: string;
   @Output() cbOnSuccess = new EventEmitter<boolean>();

   @HostListener("click")
   onClick() {
      this.cbOnSuccess.emit(true);
   }
}

const SHARE_SERVICE_MOCK = {
   getViewsheetLinkAsync: vi.fn().mockReturnValue(of("http://host/sree/app/viewer/view/x")),
};

async function renderComponent() {
   const result = await render(ShareLinkDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      importOverrides: [{ replace: ClipboardModule, with: ClipboardStub }],
      providers: [{ provide: ShareService, useValue: SHARE_SERVICE_MOCK }],
      componentInputs: { viewsheetId: "1^2^__NULL__^x" },
   });
   return { comp: result.fixture.componentInstance, fixture: result.fixture, el: result.fixture.nativeElement as HTMLElement };
}

const buttons = (el: HTMLElement) =>
   Array.from(el.querySelectorAll<HTMLButtonElement>(".share-link-copy-btn"));
const status = (el: HTMLElement) => el.querySelector("[role=status]") as HTMLElement;

describe("ShareLinkDialog — modern look", () => {
   beforeEach(() => {
      document.body.classList.add("viz-shell");
   });

   afterEach(() => {
      vi.useRealTimers();
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   it("L1.1 captions are labels over the fields, without a colon", async () => {
      const { el } = await renderComponent();
      const captions = Array.from(el.querySelectorAll(".dlg-caption"));

      expect(captions.map(c => c.textContent!.trim())).toEqual(["_#(Link)", "_#(Embed)"]);
      expect(captions[0].getAttribute("for")).toBe("share-link-input");
      expect(el.textContent).not.toContain(":");
   });

   it("L2.1 each Copy button shows the icon and the word Copy", async () => {
      const { el } = await renderComponent();
      const btns = buttons(el);

      expect(btns.length).toBe(2);
      btns.forEach(b => {
         expect(b.querySelector(".share-link-copy-icon")).not.toBeNull();
         expect(b.textContent!.trim()).toBe("_#(Copy)");
      });
   });

   it("L3 the status element exists from the start and is empty", async () => {
      const { el } = await renderComponent();

      expect(status(el)).not.toBeNull();
      expect(status(el).classList.contains("visually-hidden")).toBe(true);
      expect(status(el).textContent!.trim()).toBe("");
   });

   it("L2.2/L3/L4.2 a click shows Copied on that button only and resets after 2000ms", async () => {
      const { el, fixture } = await renderComponent();
      vi.useFakeTimers();
      const [first, second] = buttons(el);

      first.click();
      fixture.detectChanges();

      expect(buttons(el)[0].textContent!.trim()).toBe("_#(Copied)");
      expect(buttons(el)[0].querySelector(".share-link-check-icon")).not.toBeNull();
      expect(buttons(el)[1].textContent!.trim()).toBe("_#(Copy)");
      expect(status(el).textContent!.trim()).toBe("_#(js:Copied)");
      expect(el.textContent).not.toContain("em.settings.share.copied");
      expect(vi.getTimerCount()).toBeGreaterThan(0);

      vi.advanceTimersByTime(1999);
      fixture.detectChanges();
      expect(buttons(el)[0].textContent!.trim()).toBe("_#(Copied)");

      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(buttons(el)[0].textContent!.trim()).toBe("_#(Copy)");
      expect(status(el).textContent!.trim()).toBe("");
      expect(second).toBe(buttons(el)[1]);
   });

   it("a second click takes over: only the clicked button shows Copied and the timer restarts", async () => {
      const { el, fixture } = await renderComponent();
      vi.useFakeTimers();

      buttons(el)[0].click();
      vi.advanceTimersByTime(1500);
      buttons(el)[1].click();
      fixture.detectChanges();

      expect(buttons(el)[0].textContent!.trim()).toBe("_#(Copy)");
      expect(buttons(el)[1].textContent!.trim()).toBe("_#(Copied)");

      vi.advanceTimersByTime(1999);
      fixture.detectChanges();
      expect(buttons(el)[1].textContent!.trim()).toBe("_#(Copied)");

      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(buttons(el)[1].textContent!.trim()).toBe("_#(Copy)");
   });

   it("L4.1 the hint sits under the embed field and describes it", async () => {
      const { el } = await renderComponent();
      const hint = el.querySelector(".dlg-reason") as HTMLElement;

      expect(hint.textContent!.trim()).toBe("_#(em.settings.share.linkIframeHint)");
      expect(el.querySelector("#share-embed-input")!.getAttribute("aria-describedby")).toBe(hint.id);
   });
});

describe("ShareLinkDialog — classic", () => {
   beforeEach(() => {
      document.body.classList.add("viz-classic");
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   it("A5.1 keeps the old markup: colon captions, icon-only buttons, no status element", async () => {
      const { el, fixture } = await renderComponent();
      const btns = Array.from(el.querySelectorAll<HTMLButtonElement>(".modal-body .btn-default"));

      expect(el.querySelectorAll(".description-row").length).toBe(3);
      expect(el.querySelector(".description-row p")!.textContent!.trim()).toBe("_#(Link):");
      expect(btns.length).toBe(2);
      expect(btns[0].querySelector(".visually-hidden")!.textContent!.trim()).toBe("_#(Copy)");
      expect(el.querySelector("[role=status]")).toBeNull();
      expect(el.querySelector(".dlg-caption")).toBeNull();

      btns[0].click();
      fixture.detectChanges();

      expect(el.textContent).toContain("_#(em.settings.share.copied)");
   });
});

describe("ShareLinkDialog � keyboard (#84301)", () => {
   const key = (el: HTMLElement, keyCode: number, key: string) => {
      const ev = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
      Object.defineProperty(ev, "keyCode", { value: keyCode });
      el.querySelector(".modal-body")!.dispatchEvent(ev);
   };

   it("Tab and Shift do not commit the dialog", async () => {
      const { comp, el } = await renderComponent();
      const committed = vi.fn();
      comp.onCommit.subscribe(committed);

      key(el, 9, "Tab");
      key(el, 16, "Shift");

      expect(committed).not.toHaveBeenCalled();
   });

   it("Enter commits the dialog once", async () => {
      const { comp, el } = await renderComponent();
      const committed = vi.fn();
      comp.onCommit.subscribe(committed);

      key(el, 13, "Enter");

      expect(committed).toHaveBeenCalledTimes(1);
   });
});
