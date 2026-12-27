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

// Bug #85121: the CSS tab copied its form into the theme model 500 ms late, so a value typed just
// before Apply was not saved. These tests drive the whole themes page: the real inputs and the
// real Apply button.

import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { ChangeDetectorRef } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { MatDialog } from "@angular/material/dialog";
import { By } from "@angular/platform-browser";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { ColorPickerDirective } from "ngx-color-picker";
import { of } from "rxjs";
import { DownloadService } from "../../../../../../../shared/download/download.service";
import { CustomThemeModel } from "../custom-theme-model";
import { PresentationThemesViewComponent } from "../presentation-themes-view.component";

const THEMES_URI = "../api/em/settings/presentation/themes";
const THEME_URI = THEMES_URI + "/t1";

describe("ThemeCssViewComponent Apply (bug #85121)", () => {
   let component: PresentationThemesViewComponent;
   let fixture: ComponentFixture<PresentationThemesViewComponent>;
   let http: HttpTestingController;
   let dialog: { open: ReturnType<typeof vi.fn> };

   function theme(id: string): CustomThemeModel {
      return {
         id, name: id, global: false, defaultThemeGlobal: false, defaultThemeOrg: false,
         jar: null, portalCss: { variables: [] }, emCss: { variables: [] }
      };
   }

   function refresh(): void {
      fixture.debugElement.injector.get(ChangeDetectorRef).markForCheck();
      fixture.detectChanges();
   }

   function wait(millis: number): void {
      vi.advanceTimersByTime(millis);
      refresh();
   }

   beforeEach(async () => {
      dialog = { open: vi.fn(() => ({ afterClosed: () => of(true) })) };

      await TestBed.configureTestingModule({
         imports: [NoopAnimationsModule, HttpClientTestingModule, PresentationThemesViewComponent],
         providers: [
            { provide: MatDialog, useValue: dialog },
            { provide: DownloadService, useValue: { download: vi.fn() } }
         ]
      }).compileComponents();

      vi.useFakeTimers();
      fixture = TestBed.createComponent(PresentationThemesViewComponent);
      component = fixture.componentInstance;
      http = TestBed.inject(HttpTestingController);
      refresh();

      http.expectOne(THEMES_URI).flush({ themes: [theme("t1"), theme("t2")] });
      http.expectOne("../api/em/navbar/userInfo").flush({ key: "host-org", value: true });
      http.expectOne("../api/em/navbar/isMultiTenant").flush(false);

      component.onThemeSelected("t1");
      http.expectOne(THEME_URI).flush(theme("t1"));
      wait(0);

      const cssTab = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll("[role='tab']"))
         .find(tab => tab.textContent.includes("_#(CSS)"));
      cssTab.click();
      wait(1000);
      wait(1000);
   });

   afterEach(() => {
      fixture.destroy();
      vi.useRealTimers();

      try {
         http.verify();
      }
      finally {
         TestBed.resetTestingModule();
      }
   });

   function row(name: string): HTMLElement {
      return fixture.nativeElement.querySelector(`span.var-name[title='${name}']`).closest("tr");
   }

   /** Clicks the pencil of a color variable, if it still shows the color picker. */
   function edit(name: string): HTMLInputElement {
      if(!row(name).querySelector("input")) {
         row(name).querySelector<HTMLButtonElement>("button[title='_#(Edit)']").click();
         refresh();
      }

      return row(name).querySelector("input");
   }

   function type(name: string, value: string): void {
      const input = edit(name);
      input.value = value;
      input.dispatchEvent(new Event("input"));
      refresh();
   }

   function button(label: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(
         fixture.nativeElement.querySelectorAll("em-editor-panel .editor-panel-actions button"))
         .find(b => b.textContent.includes(label));
   }

   function apply(): void {
      button("_#(js:Apply)").click();
      // the editor panel debounces the click
      wait(200);
   }

   function sentValues(css: { variables: { name: string, value?: string }[] }): any {
      return Object.fromEntries(css.variables.map(v => [v.name, v.value]));
   }

   it("should not be modified when the CSS tab is only opened", () => {
      expect(component.themeModified).toBe(false);
      expect(button("_#(js:Apply)").disabled).toBe(true);
   });

   it("should save a value typed just before Apply, after an earlier edit", () => {
      type("--inet-icon-color", "#666666");
      wait(1000);
      type("--inet-hover-text-color", "#777777");
      wait(100);
      apply();

      const request = http.expectOne(THEME_URI);
      expect(sentValues(request.request.body.portalCss)).toEqual({
         "--inet-icon-color": "#666666",
         "--inet-hover-text-color": "#777777",
         "--inet-script-theme": "ECLIPSE"
      });
      request.flush({ id: "t1" });
      wait(1000);

      expect(edit("--inet-hover-text-color").value).toBe("#777777");
      expect(component.themeModified).toBe(false);
      expect(button("_#(js:Apply)").disabled).toBe(true);
   });

   it("should enable Apply as soon as the first value is typed", () => {
      type("--inet-icon-color", "#666666");

      expect(component.themeModified).toBe(true);
      expect(button("_#(js:Apply)").disabled).toBe(false);
      apply();

      const request = http.expectOne(THEME_URI);
      expect(sentValues(request.request.body.portalCss)["--inet-icon-color"]).toBe("#666666");
      request.flush({ id: "t1" });
   });

   it("should save an Enterprise Manager value typed just before Apply", () => {
      type("--inet-em-font-family", "serif");
      apply();

      const request = http.expectOne(THEME_URI);
      expect(sentValues(request.request.body.emCss)["--inet-em-font-family"]).toBe("serif");
      request.flush({ id: "t1" });
   });

   it("should save the last color of a color picker that is still emitting", () => {
      const picker = fixture.debugElement.queryAll(By.directive(ColorPickerDirective))
         .find(el => row("--inet-text-color").contains(el.nativeElement))
         .injector.get(ColorPickerDirective);

      for(let color of ["#111111", "#222222", "#333333"]) {
         picker.colorPickerChange.emit(color);
         wait(50);
      }

      apply();

      const request = http.expectOne(THEME_URI);
      expect(sentValues(request.request.body.portalCss)["--inet-text-color"]).toBe("#333333");
      request.flush({ id: "t1" });
   });

   it("should disable Apply as soon as an invalid value is typed", () => {
      type("--inet-icon-color", "#666666");
      type("--inet-primary-color", "not a color");

      expect(button("_#(js:Apply)").disabled).toBe(true);

      type("--inet-primary-color", "#ff0000");

      expect(button("_#(js:Apply)").disabled).toBe(false);
   });

   it("should ask before switching themes right after a value is typed", () => {
      dialog.open.mockImplementation(() => ({ afterClosed: () => of(false) }));
      type("--inet-icon-color", "#666666");

      component.onThemeSelected("t2");

      expect(dialog.open).toHaveBeenCalledTimes(1);
      expect(component.selectedTheme.id).toBe("t1");
   });

   it("should discard a value typed just before Reset", () => {
      type("--inet-icon-color", "#666666");
      button("_#(js:Reset)").click();
      wait(1000);

      expect(component.themeModified).toBe(false);
      expect(component.selectedTheme.portalCss.variables).toEqual([]);
   });

   it("should keep only the script themes after Clear", () => {
      type("--inet-icon-color", "#666666");
      type("--inet-em-font-family", "serif");
      wait(1000);
      button("_#(Clear)").click();
      refresh();
      apply();

      const request = http.expectOne(THEME_URI);
      expect(sentValues(request.request.body.portalCss))
         .toEqual({ "--inet-script-theme": "ECLIPSE" });
      expect(sentValues(request.request.body.emCss))
         .toEqual({ "--inet-em-script-theme": "ECLIPSE" });
      request.flush({ id: "t1" });
   });

   it("should not show a value typed during the save as saved", () => {
      type("--inet-icon-color", "#666666");
      apply();
      const first = http.expectOne(THEME_URI);

      type("--inet-hover-text-color", "#777777");
      wait(1000);
      first.flush({ id: "t1" });
      wait(1000);

      expect(edit("--inet-hover-text-color").value).toBe("#777777");
      expect(component.themeModified).toBe(true);
      expect(button("_#(js:Apply)").disabled).toBe(false);
      apply();

      const second = http.expectOne(THEME_URI);
      expect(sentValues(second.request.body.portalCss)["--inet-hover-text-color"]).toBe("#777777");
      second.flush({ id: "t1" });
   });
});
