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
 * Keyboard focus of a slide out (Redmine #84507): focus moves into the panel when it opens,
 * and goes back to the element that opened it when it closes. Criterion ids (A1, A2, A3, B2,
 * B3) are those of the run's criteria.md.
 */

import { ComponentRef, EventEmitter } from "@angular/core";
import { render } from "@testing-library/angular";
import { SlideOutComponent } from "./slide-out.component";
import { DialogService } from "./dialog-service.service";
import { DropdownObserver } from "../services/dropdown-observer.service";
import { SlideOutRef } from "./slide-out-ref";

const dialogService = {
   openPopups: 0,
   getCurrentSlideOuts: () => [],
   dismissAllSlideouts: () => {},
   showSlideout: () => {},
   isSlideoutOnTop: () => false,
};
const dropdownObserver = { onDropdownOpened: () => {}, onDropdownClosed: () => {} };

const dialogHtml = `
   <slide-out>
     <div class="modal-header">
       <h3 class="modal-title">Chart Properties</h3>
       <button type="button" id="help">Help</button>
       <button type="button" id="close" class="btn-close">Close</button>
     </div>
     <div class="modal-body">
       <a id="tab1" tabindex="0">General</a>
       <input id="field" type="text">
     </div>
     <div class="modal-footer"><button type="button" id="ok">OK</button></div>
   </slide-out>`;

async function renderPanel(template: string = dialogHtml) {
   const result = await render(template, {
      imports: [SlideOutComponent],
      providers: [
         { provide: DialogService, useValue: dialogService },
         { provide: DropdownObserver, useValue: dropdownObserver },
      ],
   });
   const panel: SlideOutComponent =
      result.fixture.debugElement.children[0].componentInstance;
   return { panel, host: <HTMLElement> result.fixture.nativeElement, fixture: result.fixture };
}

function byId(id: string): HTMLElement {
   return <HTMLElement> document.getElementById(id);
}

function nextFrame(ms: number = 0): Promise<void> {
   return new Promise(resolve => setTimeout(resolve, ms));
}

describe("SlideOutComponent focus on open [A1, A2]", () => {
   afterEach(() => {
      (<HTMLElement> document.activeElement)?.blur?.();
   });

   it("[A1, A2] puts focus on the first control of the dialog body, not on the header buttons",
      async () => {
         const { panel } = await renderPanel();

         panel.focusInitial(null);

         expect(document.activeElement).toBe(byId("tab1"));
      });

   it("[A2] prefers an element marked ngbAutofocus", async () => {
      const { panel } = await renderPanel(
         dialogHtml.replace("<input id=\"field\"", "<input id=\"field\" ngbAutofocus"));

      panel.focusInitial(null);

      expect(document.activeElement).toBe(byId("field"));
   });

   it("[A2] falls back to the first control of the panel when there is no dialog body",
      async () => {
         const { panel } = await renderPanel(`
            <slide-out><div class="modal-header"><button id="help" type="button">?</button>
            <button id="close" type="button">x</button></div><p>text</p></slide-out>`);

         panel.focusInitial(null);

         expect(document.activeElement).toBe(byId("help"));
      });

   it("[B3] focuses a control that renders after the panel opened", async () => {
      const { panel, host } = await renderPanel(
         "<slide-out><div class=\"modal-header\"><h3>Title</h3></div></slide-out>");

      panel.focusInitial(null);
      expect(document.activeElement?.id).not.toBe("late");

      const body = document.createElement("div");
      body.className = "modal-body";
      body.innerHTML = "<button id=\"late\" type=\"button\">Late</button>";
      host.querySelector(".content-div").appendChild(body);
      await nextFrame(20);

      expect(document.activeElement).toBe(byId("late"));
   });

   it("[B2] does not take focus away from a control the dialog focused itself", async () => {
      const { panel } = await renderPanel();
      byId("field").focus();

      panel.focusInitial(null);

      expect(document.activeElement).toBe(byId("field"));
   });

   it("[B2] does not take focus away when the user moved it elsewhere", async () => {
      const { panel } = await renderPanel();
      const opener = document.createElement("button");
      const other = document.createElement("button");
      document.body.append(opener, other);
      other.focus();

      panel.focusInitial(opener);

      expect(document.activeElement).toBe(other);
      opener.remove();
      other.remove();
   });

   it("[A1] takes focus when it is still on the opener", async () => {
      const { panel } = await renderPanel();
      const opener = document.createElement("button");
      document.body.append(opener);
      opener.focus();

      panel.focusInitial(opener);

      expect(document.activeElement).toBe(byId("tab1"));
      opener.remove();
   });

   it("[I1] does not pull the caret out of a text field that opened the panel", async () => {
      const { panel } = await renderPanel();
      const field = document.createElement("input");
      field.type = "text";
      document.body.append(field);
      field.focus();

      panel.focusInitial(field);

      expect(document.activeElement).toBe(field);
      field.remove();
   });

   it("[I3] prefers the element the dialog marks as its default focus", async () => {
      const { panel } = await renderPanel(
         dialogHtml.replace("<input id=\"field\"", "<input id=\"field\" defaultFocus"));

      panel.focusInitial(null);

      expect(document.activeElement).toBe(byId("field"));
   });

   it("[I3] moves on from the dialog body that enterSubmit focused to a control", async () => {
      const { panel } = await renderPanel();
      const body = <HTMLElement> document.querySelector(".modal-body");
      body.setAttribute("tabindex", "-1");
      body.focus();
      expect(document.activeElement).toBe(body);

      panel.focusInitial(null);

      expect(document.activeElement).toBe(byId("tab1"));
   });

   it("tries the next control when the first one refuses the focus", async () => {
      const { panel } = await renderPanel();
      byId("tab1").focus = () => {};

      panel.focusInitial(null);

      expect(document.activeElement).toBe(byId("field"));
   });

   it("does nothing while the panel is collapsed", async () => {
      const { panel } = await renderPanel();
      panel.open = false;

      panel.focusInitial(null);

      expect(document.activeElement).toBe(document.body);
   });

   it("[B1] puts focus back into the panel when it is expanded again", async () => {
      const { panel, fixture } = await renderPanel();
      panel.open = false;
      fixture.detectChanges();

      panel.toggle();
      fixture.detectChanges();
      await nextFrame(30);

      expect(document.activeElement).toBe(byId("tab1"));
   });

   it("[B1] setExpanded(true) on a collapsed panel does the same, a second call does not",
      async () => {
         const { panel, fixture } = await renderPanel();
         panel.open = false;
         fixture.detectChanges();

         panel.setExpanded(true);
         fixture.detectChanges();
         await nextFrame(30);
         expect(document.activeElement).toBe(byId("tab1"));

         byId("ok").focus();
         panel.setExpanded(true);
         await nextFrame(30);
         expect(document.activeElement).toBe(byId("ok"));
      });

   it("[B1] does not move focus when it is collapsed", async () => {
      const { panel, fixture } = await renderPanel();
      const other = document.createElement("button");
      document.body.append(other);
      other.focus();

      panel.toggle();
      fixture.detectChanges();
      await nextFrame(30);

      expect(panel.open).toBe(false);
      expect(document.activeElement).toBe(other);
      other.remove();
   });

   it("leaves no tabindex on the panel once focus moved to a control", async () => {
      const { panel, host } = await renderPanel(
         "<slide-out><div class=\"modal-header\"><h3>Title</h3></div></slide-out>");

      panel.focusInitial(null);
      const container = host.querySelector(".slide-out-content-container");
      expect(document.activeElement).toBe(container);

      const body = document.createElement("div");
      body.className = "modal-body";
      body.innerHTML = "<button id=\"late\" type=\"button\">Late</button>";
      host.querySelector(".content-div").appendChild(body);
      await nextFrame(20);

      expect(document.activeElement).toBe(byId("late"));
      expect(container.hasAttribute("tabindex")).toBe(false);
   });
});

describe("SlideOutRef focus on close [A3]", () => {
   function makeRef(content: HTMLElement, opener: Element) {
      const dismiss = new EventEmitter<any>();
      const container = document.createElement("div");
      container.appendChild(content);
      document.body.appendChild(container);
      created.push(container);
      const compRef = <ComponentRef<SlideOutComponent>> <unknown> {
         instance: { dismiss, renameTitle: () => {}, title: "t" },
         location: { nativeElement: container },
         destroy: () => {},
      };
      const ref = new SlideOutRef(compRef, null, null, "obj", "sheet");
      ref.opener = opener;
      return { ref, container };
   }

   const created: Element[] = [];

   function button(id: string): HTMLButtonElement {
      const b = document.createElement("button");
      b.id = id;
      document.body.appendChild(b);
      created.push(b);
      return b;
   }

   afterEach(() => {
      created.splice(0).forEach(el => el.remove());
      (<HTMLElement> document.activeElement)?.blur?.();
   });

   it("[A3] gives focus back to the opener when it closes with focus inside", () => {
      const opener = button("opener");
      const inner = document.createElement("button");
      const { ref } = makeRef(inner, opener);
      inner.focus();

      ref.close();

      expect(document.activeElement).toBe(opener);
   });

   it("[A3] also when it is dismissed", () => {
      const opener = button("opener");
      const inner = document.createElement("button");
      const { ref } = makeRef(inner, opener);
      inner.focus();

      ref.dismiss("reason");

      expect(document.activeElement).toBe(opener);
   });

   it("[A3] does not take focus back from a control the user moved to", () => {
      const opener = button("opener");
      const other = button("other");
      const inner = document.createElement("button");
      const { ref } = makeRef(inner, opener);
      other.focus();

      ref.close();

      expect(document.activeElement).toBe(other);
   });

   it("[I2] falls back to the nearest focusable element around an opener that refuses focus",
      () => {
         const holder = document.createElement("div");
         holder.tabIndex = 0;
         const opener = document.createElement("button");
         opener.focus = () => {};
         holder.appendChild(opener);
         document.body.appendChild(holder);
         created.push(holder);
         const inner = document.createElement("button");
         const { ref } = makeRef(inner, opener);
         inner.focus();

         ref.close();

         expect(document.activeElement).toBe(holder);
      });

   it("[A3c] does nothing when the opener is gone", () => {
      const opener = button("opener");
      const inner = document.createElement("button");
      const { ref } = makeRef(inner, opener);
      inner.focus();
      opener.remove();

      expect(() => ref.close()).not.toThrow();
      expect(document.activeElement).toBe(document.body);
   });

   it("[A3c] does nothing when there was no opener", () => {
      const inner = document.createElement("button");
      const { ref } = makeRef(inner, null);
      inner.focus();

      expect(() => ref.close()).not.toThrow();
      expect(document.activeElement).toBe(document.body);
   });
});
