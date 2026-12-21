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

import { ComponentFixture, TestBed } from "@angular/core/testing";
import { vi } from "vitest";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { PresentationSettingsChanges } from "../presentation-settings-view/presentation-settings-view.component";
import { PresentationAISettingsModel } from "./presentation-ai-settings-model";
import { PresentationAISettingsViewComponent } from "./presentation-ai-settings-view.component";

/**
 * The wiz settings of the AI Integration card (wiz migration D33) are shown only when the server
 * sends them: a server with the wiz service always sends both keys (a missing URL as null), a
 * community server sends neither, and then the card shows only its own settings.
 */
describe("PresentationAISettingsViewComponent — wiz settings", () => {
   const COMMUNITY: PresentationAISettingsModel = {
      aiAssistantVisible: true,
      chatAppInternalUrl: "http://chat:3000",
      chatAppServerUrl: "https://chat.example.com",
      chatAppTitle: "Assistant",
      chatAppVendorName: "Vendor",
      chatAppLogoUrl: null,
   } as PresentationAISettingsModel;

   function renderCard(model: PresentationAISettingsModel): HTMLElement {
      TestBed.configureTestingModule({
         imports: [NoopAnimationsModule, PresentationAISettingsViewComponent]
      });
      const fixture = TestBed.createComponent(PresentationAISettingsViewComponent);
      fixture.componentInstance.model = model;
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   }

   function labels(element: HTMLElement): string[] {
      return Array.from(element.querySelectorAll("mat-checkbox, mat-label"))
         .map(e => e.textContent.trim());
   }

   it("shows only the community settings when the server sends no wiz keys", () => {
      const element = renderCard({ ...COMMUNITY });

      expect(labels(element)).toEqual([
         "_#(ai.assistant.visible)",
         "_#(AI Assistant Internal URL)",
         "_#(AI Assistant Server URL)",
         "_#(AI Assistant Title)",
         "_#(AI Assistant Vendor Name)",
         "_#(AI Assistant Logo URL)",
      ]);
      expect(element.textContent).not.toContain("wiz");
   });

   it("shows the wiz settings when the server sends them, a missing URL included", () => {
      const element = renderCard({ ...COMMUNITY, wizPortalVisible: false, wizServiceUrl: null });

      expect(labels(element)).toContain("_#(wiz.portal.visible)");
      expect(labels(element)).toContain("_#(Wiz Service URL)");
   });

   it("does not add wiz keys to a community model it sends back", () => {
      TestBed.configureTestingModule({
         imports: [NoopAnimationsModule, PresentationAISettingsViewComponent]
      });
      const fixture = TestBed.createComponent(PresentationAISettingsViewComponent);
      const model = { ...COMMUNITY };
      fixture.componentInstance.model = model;
      const emitted: any[] = [];
      fixture.componentInstance.modelChanged.subscribe(change => emitted.push(change.model));
      fixture.detectChanges();

      fixture.componentInstance.emitModel();

      expect(Object.keys(emitted[0]).sort()).toEqual(Object.keys(COMMUNITY).sort());
   });
});

/**
 * The identity events Redis settings (Bug #84174) live in the wiz block and are shown only when the
 * server sends "wizEventsRedisUrl". A stored password arrives as an opaque placeholder that is
 * shown in the single password field and sent back unchanged; a typed one is sent, and emptying
 * the field clears a stored password.
 */
describe("PresentationAISettingsViewComponent - identity events Redis settings", () => {
   const PLACEHOLDER = "********";
   const BASE = {
      aiAssistantVisible: true,
      wizPortalVisible: true,
      wizServiceUrl: "https://wiz.example.com",
   } as PresentationAISettingsModel;

   function eventsModel(overrides: Partial<PresentationAISettingsModel> = {}) {
      return {
         ...BASE,
         wizEventsRedisUrl: "",
         wizEventsRedisUser: "",
         wizEventsRedisPassword: "",
         wizEventsRedisPasswordSet: false,
         wizEventsRedisAllowPlaintext: false,
         wizEventsRedisCaFile: "",
         ...overrides
      } as PresentationAISettingsModel;
   }

   let fixture: ComponentFixture<PresentationAISettingsViewComponent>;
   let emitted: PresentationSettingsChanges[];

   function render(model: PresentationAISettingsModel): HTMLElement {
      TestBed.configureTestingModule({
         imports: [NoopAnimationsModule, PresentationAISettingsViewComponent]
      });
      fixture = TestBed.createComponent(PresentationAISettingsViewComponent);
      emitted = [];
      fixture.componentInstance.modelChanged.subscribe(change => emitted.push(change));
      fixture.componentInstance.model = model;
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   }

   function passwordInput(element: HTMLElement): HTMLInputElement {
      return element.querySelector<HTMLInputElement>("input[data-test=events-password]");
   }

   function textInput(element: HTMLElement, name: string): HTMLInputElement {
      return element.querySelector<HTMLInputElement>(`input[data-test=${name}]`);
   }

   function type(input: HTMLInputElement, value: string): void {
      input.value = value;
      input.dispatchEvent(new Event("input"));
      fixture.detectChanges();
   }

   function last(): PresentationSettingsChanges {
      return emitted[emitted.length - 1];
   }

   function visibleHints(element: HTMLElement): string[] {
      return Array.from(element.querySelectorAll<HTMLElement>("mat-hint > span"))
         .filter(h => h.closest("mat-form-field").contains(passwordInput(element)))
         .filter(h => h.style.display !== "none")
         .map(h => h.textContent.trim());
   }

   function lastModel(): PresentationAISettingsModel {
      return last().model as PresentationAISettingsModel;
   }

   it("hides the section when the server does not send wizEventsRedisUrl", () => {
      const element = render({ ...BASE } as PresentationAISettingsModel);

      expect(element.textContent).toContain("_#(Wiz Service URL)");
      expect(element.textContent).not.toContain("_#(em.presentation.wizEvents.title)");
      expect(passwordInput(element)).toBeNull();
   });

   it("shows the section with a single password field when the server sends wizEventsRedisUrl",
      () =>
   {
      const element = render(eventsModel());

      expect(element.textContent).toContain("_#(em.presentation.wizEvents.title)");
      expect(element.querySelectorAll("input[data-test=events-password]").length).toBe(1);
      expect(element.textContent).not.toContain("_#(Verify Password)");
      expect(textInput(element, "events-url")).toBeTruthy();
      expect(textInput(element, "events-user")).toBeTruthy();
      expect(textInput(element, "events-ca-file")).toBeTruthy();
   });

   it("shows a stored password as the placeholder and sends it back unchanged", () => {
      const element = render(eventsModel({
         wizEventsRedisUrl: "rediss://redis:6380",
         wizEventsRedisPassword: PLACEHOLDER,
         wizEventsRedisPasswordSet: true
      }));
      const password = passwordInput(element);

      expect(password.value).toBe(PLACEHOLDER);
      expect(password.type).toBe("text");
      expect(password.getAttribute("autocomplete")).toBe("off");

      type(textInput(element, "events-user"), "writer");

      expect(last().valid).toBe(true);
      expect(lastModel().wizEventsRedisPassword).toBe(PLACEHOLDER);
      expect(lastModel().wizEventsRedisPasswordClear).toBeFalsy();
      expect(visibleHints(element)).toEqual(["_#(em.presentation.wizEvents.password.hint)"]);
   });

   it("sends a typed password without Clear", () => {
      const element = render(eventsModel({
         wizEventsRedisPassword: PLACEHOLDER,
         wizEventsRedisPasswordSet: true
      }));

      type(passwordInput(element), "new-secret");

      expect(last().valid).toBe(true);
      expect(lastModel().wizEventsRedisPassword).toBe("new-secret");
      expect(lastModel().wizEventsRedisPasswordClear).toBeFalsy();
   });

   it("sends Clear and an empty password when a stored password is emptied", () => {
      const element = render(eventsModel({
         wizEventsRedisUrl: "rediss://redis:6380",
         wizEventsRedisPassword: PLACEHOLDER,
         wizEventsRedisPasswordSet: true
      }));

      type(passwordInput(element), "");

      expect(last().valid).toBe(true);
      expect(lastModel().wizEventsRedisPassword).toBe("");
      expect(lastModel().wizEventsRedisPasswordClear).toBe(true);
      expect(visibleHints(element)).toEqual(["_#(em.presentation.wizEvents.passwordRemoved)"]);
   });

   it("sends nothing when no password was stored and the field is empty", () => {
      const element = render(eventsModel());

      type(passwordInput(element), "abc");
      type(passwordInput(element), "");

      expect(lastModel().wizEventsRedisPassword).toBe("");
      expect(lastModel().wizEventsRedisPasswordClear).toBeFalsy();
   });

   it("selects the untouched placeholder on focus, but not a typed value", () => {
      const element = render(eventsModel({
         wizEventsRedisPassword: PLACEHOLDER,
         wizEventsRedisPasswordSet: true
      }));
      const password = passwordInput(element);
      const select = vi.spyOn(password, "select");

      password.dispatchEvent(new Event("focus"));
      expect(select).toHaveBeenCalledTimes(1);

      type(password, "typed");
      password.dispatchEvent(new Event("focus"));
      expect(select).toHaveBeenCalledTimes(1);
   });

   it("re-initialises the field from a fresh model and keeps no typed password", () => {
      const element = render(eventsModel({
         wizEventsRedisPassword: PLACEHOLDER,
         wizEventsRedisPasswordSet: true
      }));
      type(passwordInput(element), "typed-secret");

      fixture.componentInstance.model = eventsModel({
         wizEventsRedisPassword: "#saved#",
         wizEventsRedisPasswordSet: true
      });
      fixture.detectChanges();

      expect(passwordInput(element).value).toBe("#saved#");
      expect(JSON.stringify(fixture.componentInstance.model)).not.toContain("typed-secret");
   });

   it("emits the model when the URL, user, CA file or plaintext flag is edited", () => {
      const element = render(eventsModel());

      type(textInput(element, "events-url"), "rediss://redis:6380");
      expect(lastModel().wizEventsRedisUrl).toBe("rediss://redis:6380");

      type(textInput(element, "events-user"), "writer");
      expect(lastModel().wizEventsRedisUser).toBe("writer");

      type(textInput(element, "events-ca-file"), "/etc/ca.pem");
      expect(lastModel().wizEventsRedisCaFile).toBe("/etc/ca.pem");

      const checkbox = element.querySelector<HTMLInputElement>(
         "mat-checkbox[data-test=events-allow-plaintext] input");
      checkbox.click();
      fixture.detectChanges();
      expect(lastModel().wizEventsRedisAllowPlaintext).toBe(true);
   });

   it("shows exactly one password hint in each state", () => {
      const element = render(eventsModel({ wizEventsRedisUrl: "rediss://redis:6380" }));
      expect(visibleHints(element)).toEqual(["_#(em.presentation.wizEvents.passwordMissing)"]);

      type(passwordInput(element), "abc");
      expect(visibleHints(element)).toEqual(["_#(em.presentation.wizEvents.password.hint)"]);
   });
});
