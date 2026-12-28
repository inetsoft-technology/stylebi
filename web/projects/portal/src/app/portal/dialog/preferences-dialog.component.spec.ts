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
import { HttpResponse } from "@angular/common/http";
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { asapScheduler, Observable, observeOn, of, throwError } from "rxjs";
import { ModelService } from "../../widget/services/model.service";
import { PreferencesDialogModel } from "./preferences-dialog-model";
import { PreferencesDialog } from "./preferences-dialog.component";

// The Appearance row (shell dark, Feature #80673, PR21): offered by the server, disabled under the
// organisation's lock, hidden otherwise; Save reloads the portal only when the shell's mode changes.
describe("PreferencesDialog: Appearance", () => {
   let fixture: ComponentFixture<PreferencesDialog>;
   let dialog: PreferencesDialog;
   let loaded: PreferencesDialogModel;
   let response: () => Observable<HttpResponse<PreferencesDialogModel>>;
   let modelService: any;
   let reload: any;
   let events: string[];
   let originalLocation: Location;

   const baseModel = (): PreferencesDialogModel => ({
      email: "jane@example.com",
      changePasswordAvailable: true,
      historyBarEnabled: false,
      disable: false
   });

   const offered = (extra: Partial<PreferencesDialogModel>): PreferencesDialogModel => ({
      ...baseModel(),
      shellAppearanceVisible: true,
      shellAppearanceLocked: false,
      shellDefaultDark: false,
      shellAppearance: "default",
      shellDark: null,
      ...extra
   });

   const reply = (shellDark: boolean | null) =>
      () => of(new HttpResponse<PreferencesDialogModel>({ body: { ...loaded, shellDark } }));

   async function open(model: PreferencesDialogModel): Promise<HTMLElement> {
      loaded = model;
      fixture = TestBed.createComponent(PreferencesDialog);
      dialog = fixture.componentInstance;
      reload = vi.spyOn(dialog as any, "reloadPortal").mockImplementation(() => events.push("reload"));
      dialog.onCommit.subscribe(() => events.push("commit"));
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   function choose(el: HTMLElement, value: string): void {
      const select = el.querySelector("select") as HTMLSelectElement;
      select.value = value;
      select.dispatchEvent(new Event("change"));
      fixture.detectChanges();
   }

   const text = (el: Element | null): string => (el?.textContent ?? "").replace(/\s+/g, " ").trim();
   const sent = (): PreferencesDialogModel => modelService.sendModel.mock.calls[0][1];

   beforeEach(() => {
      events = [];
      response = reply(null);
      modelService = {
         getModel: vi.fn(() => of(loaded)),
         sendModel: vi.fn(() => response())
      };

      TestBed.configureTestingModule({
         imports: [HttpClientTestingModule, NgbModule, PreferencesDialog],
         providers: [{ provide: ModelService, useValue: modelService }],
         schemas: [NO_ERRORS_SCHEMA]
      });
      TestBed.compileComponents();
   });

   afterEach(() => {
      document.documentElement.classList.remove("shell-dark");
   });

   // guard: BASE behaviour, green at BASE by design
   it("hiddenRendersBaseRows: a hidden row adds no element to the form", async () => {
      const el = await open({ ...baseModel(), shellAppearanceVisible: false });
      const form = el.querySelector("form");

      expect(el.querySelector("select")).toBeNull();
      expect(form.children.length).toBe(3);
      expect(el.querySelectorAll(".shell-form-group").length).toBe(3);
      expect(form.querySelector(".form-floating input.email-input-id")).not.toBeNull();
      expect(text(form)).toContain("_#(Change Password)");
      expect(text(form)).toContain("_#(portal.history.bar.enable)");
      expect(text(form)).not.toContain("_#(Appearance)");
   });

   // the guest with security off: no account, so no email
   it("emailHidden: no Email field, the dialog saves, the first field has the focus", async () => {
      vi.useFakeTimers();

      try {
         loaded = offered({ email: null, emailHidden: true, changePasswordAvailable: false });
         fixture = TestBed.createComponent(PreferencesDialog);
         dialog = fixture.componentInstance;
         document.body.appendChild(fixture.nativeElement);
         fixture.detectChanges();
         vi.runAllTimers();
         const el: HTMLElement = fixture.nativeElement;

         expect(el.querySelector("input.email-input-id")).toBeNull();
         expect(document.activeElement).toBe(el.querySelector("input[type=checkbox]"));
         const ok = el.querySelector("button.btn-primary") as HTMLButtonElement;
         expect(ok.disabled).toBe(false);
         ok.click();
         expect(sent().email).toBeNull();
         expect(sent().shellAppearance).toBeNull();

         modelService.sendModel.mockClear();
         choose(el, "dark");
         ok.click();
         expect(sent().email).toBeNull();
         expect(sent().shellAppearance).toBe("dark");
      }
      finally {
         vi.useRealTimers();
      }
   });

   it("emailDisabled: a named user whose email is not editable still sees it", async () => {
      // as over HTTP, the model arrives after the form control is there
      modelService.getModel = vi.fn(() => of(loaded).pipe(observeOn(asapScheduler)));
      const el = await open({ ...baseModel(), disable: true });
      const email = el.querySelector("input.email-input-id") as HTMLInputElement;
      expect(email).not.toBeNull();
      expect(email.disabled).toBe(true);
   });

   it("hiddenNeverReloads: a hidden row never reloads, whatever the response says", async () => {
      document.documentElement.classList.add("shell-dark");

      // control: the same page and response, the row visible: the mode differs, so it reloads once
      response = reply(false);
      await open(offered({ shellAppearance: "default" }));
      dialog.okClicked();
      expect(reload).toHaveBeenCalledTimes(1);
      expect(events).toEqual(["commit", "reload"]);

      // the row hidden: never
      events = [];
      modelService.sendModel.mockClear();
      response = reply(null);
      await open({ ...baseModel(), shellAppearanceVisible: false, shellAppearance: null });

      dialog.okClicked();
      response = reply(false);
      dialog.okClicked();

      expect(modelService.sendModel).toHaveBeenCalledTimes(2);
      expect(modelService.sendModel.mock.calls[0][1].shellAppearance).toBeNull();
      expect(modelService.sendModel.mock.calls[1][1].shellAppearance).toBeNull();
      expect(reload).not.toHaveBeenCalled();
      expect(events).toEqual(["commit", "commit"]);
   });

   it("showsThreeChoices: Default (Dark), Light and Dark, Default selected", async () => {
      const el = await open(offered({ shellDefaultDark: true, shellAppearance: "default" }));
      const select = el.querySelector("select") as HTMLSelectElement;
      const options = Array.from(select.options);

      expect(options.map(o => text(o))).toEqual(
         ["_#(portal.preferences.appearance.defaultDark)", "_#(Light)", "_#(Dark)"]);
      expect(options.map(o => o.value)).toEqual(["default", "light", "dark"]);
      expect(select.selectedIndex).toBe(0);
      expect(select.disabled).toBe(false);
      // a floating form-control, the height of the Email field above it
      expect(select.classList).toContain("form-control");
      expect(select.classList).not.toContain("form-select");
      expect(text(select.parentElement.querySelector("label"))).toBe("_#(Appearance)");

      const light = await open(offered({ shellDefaultDark: false, shellAppearance: "dark" }));
      const lightSelect = light.querySelector("select") as HTMLSelectElement;
      expect(text(lightSelect.options[0])).toBe("_#(portal.preferences.appearance.defaultLight)");
      expect(lightSelect.selectedIndex).toBe(2);
   });

   it("lockedIsDisabledWithReason: the enforced mode, disabled, with the lock note", async () => {
      const el = await open(offered({ shellAppearanceLocked: true, shellDefaultDark: false,
                                      shellAppearance: "dark" }));
      const select = el.querySelector("select") as HTMLSelectElement;

      expect(el.querySelectorAll("select").length).toBe(1);
      expect(select.disabled).toBe(true);
      expect(select.classList).toContain("shell-appearance-locked");
      expect(select.classList).toContain("form-control");
      expect(select.classList).not.toContain("form-select");
      expect(select.options.length).toBe(1);
      expect(text(select.options[0])).toBe("_#(Light)");

      const noteId = select.getAttribute("aria-describedby");
      const note = el.querySelector("#" + noteId);
      expect(note).not.toBeNull();
      expect(text(note)).toBe("_#(portal.preferences.appearance.locked)");
      expect(note.querySelector(".lock-icon").getAttribute("aria-hidden")).toBe("true");

      expect(text(el)).not.toContain("_#(portal.preferences.appearance.help)");
      expect(text(el)).not.toContain("_#(portal.preferences.appearance.reload)");
      expect(el.querySelector("[aria-live]")).toBeNull();

      const dark = await open(offered({ shellAppearanceLocked: true, shellDefaultDark: true,
                                        shellAppearance: "light" }));
      expect(text((dark.querySelector("select") as HTMLSelectElement).options[0])).toBe("_#(Dark)");
   });

   it("unchangedSendsNull: an untouched row sends no choice, a changed one sends it", async () => {
      await open(offered({ shellAppearance: "dark" }));
      dialog.okClicked();
      expect(sent().shellAppearance).toBeNull();

      modelService.sendModel.mockClear();
      await open(offered({ shellAppearanceLocked: true, shellAppearance: "dark" }));
      dialog.okClicked();
      expect(sent().shellAppearance).toBeNull();

      modelService.sendModel.mockClear();
      const el = await open(offered({ shellAppearance: "dark" }));
      choose(el, "light");
      dialog.okClicked();
      expect(sent().shellAppearance).toBe("light");

      // changed, then changed back to the loaded value: no change, so null
      modelService.sendModel.mockClear();
      const back = await open(offered({ shellAppearance: "dark" }));
      choose(back, "light");
      choose(back, "dark");
      dialog.okClicked();
      expect(sent().shellAppearance).toBeNull();
   });

   it("reloadHint: the reload line appears only when the choice changes the mode", async () => {
      const el = await open(offered({ shellDefaultDark: true, shellAppearance: "default" }));
      const select = el.querySelector("select") as HTMLSelectElement;
      const help = el.querySelector("#" + select.getAttribute("aria-describedby"));
      const live = () => el.querySelector("[aria-live=polite]");

      expect(text(help)).toBe("_#(portal.preferences.appearance.help)");
      expect(live()).not.toBeNull();
      expect(help.compareDocumentPosition(live()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(text(live())).toBe("_#(portal.preferences.appearance.reload)");
      expect(live().querySelector(".info-icon").getAttribute("aria-hidden")).toBe("true");
      expect(dialog.appearanceWillReload()).toBe(true);

      choose(el, "light");

      expect(dialog.appearanceWillReload()).toBe(false);
      expect(text(help)).toBe("_#(portal.preferences.appearance.help)");
      expect(live()).not.toBeNull();
      expect(text(live())).toBe("");
   });

   it("reloadsOnlyWhenModeChanges: reload after commit, only when the response's mode differs", async () => {
      response = reply(true);
      await open(offered({ shellAppearance: "default" }));
      dialog.okClicked();
      expect(reload).toHaveBeenCalledTimes(1);
      expect(events).toEqual(["commit", "reload"]);

      events = [];
      response = reply(false);
      await open(offered({ shellAppearance: "default" }));
      dialog.okClicked();
      expect(reload).not.toHaveBeenCalled();
      expect(events).toEqual(["commit"]);

      events = [];
      response = () => throwError(() => ({}));
      await open(offered({ shellAppearance: "default" }));
      choose(fixture.nativeElement, "dark");
      dialog.okClicked();
      expect(reload).not.toHaveBeenCalled();
      expect(events).toEqual([]);
   });

   describe("reloadDropsOpenDialog", () => {
      let replace: any;
      let locationReload: any;

      function stubLocation(href: string): void {
         replace = vi.fn();
         locationReload = vi.fn();
         Object.defineProperty(window, "location", {
            configurable: true,
            value: { href, replace, reload: locationReload }
         });
      }

      beforeEach(() => {
         originalLocation = window.location;
      });

      afterEach(() => {
         Object.defineProperty(window, "location", { configurable: true, value: originalLocation });
      });

      it("replaces the URL without openDialog, keeping the other parameters", async () => {
         await open(offered({}));
         reload.mockRestore();
         stubLocation("http://localhost:8080/sree/app/portal/tab/repository?openDialog=preferences&hideNav=true");

         (dialog as any).reloadPortal();

         expect(replace).toHaveBeenCalledWith("http://localhost:8080/sree/app/portal/tab/repository?hideNav=true");
         expect(locationReload).not.toHaveBeenCalled();
      });

      it("reloads a URL without openDialog", async () => {
         await open(offered({}));
         reload.mockRestore();
         stubLocation("http://localhost:8080/sree/app/portal/tab/repository?hideNav=true");

         (dialog as any).reloadPortal();

         expect(locationReload).toHaveBeenCalledTimes(1);
         expect(replace).not.toHaveBeenCalled();
      });
   });
});
