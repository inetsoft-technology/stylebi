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
import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { MatSelect } from "@angular/material/select";
import { By } from "@angular/platform-browser";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { PresentationSettingsChanges } from "../presentation-settings-view/presentation-settings-view.component";
import { LookAndFeelSettingsModel } from "./look-and-feel-settings-model";
import { LookAndFeelSettingsViewComponent } from "./look-and-feel-settings-view.component";

const DASHBOARD_DARK = "_#(em.presentation.lookAndFeel.dashboardDarkMode)";
const DASHBOARD_DARK_HINT = "_#(em.presentation.lookAndFeel.dashboardDarkMode.hint)";
const HEADING = "_#(em.presentation.lookAndFeel.shell.heading)";
const SCOPE = "_#(em.presentation.lookAndFeel.shell.scope)";
const ALLOW = "_#(em.presentation.lookAndFeel.shell.allowUsers)";
const ALLOWED = "_#(em.presentation.lookAndFeel.shell.allowed)";
const NOT_ALLOWED = "_#(em.presentation.lookAndFeel.shell.notAllowed)";
const KEPT = "_#(em.presentation.lookAndFeel.shell.keptChoices)";
const DEFAULT_APPEARANCE = "_#(em.presentation.lookAndFeel.shell.defaultAppearance)";
const APPEARANCE = "_#(Appearance)";
const HINT = "_#(em.presentation.lookAndFeel.shell.hint)";
const SITE_LIGHT = "_#(em.presentation.lookAndFeel.shell.siteSettingLight)";
const SITE_DARK = "_#(em.presentation.lookAndFeel.shell.siteSettingDark)";
const SITE_ALLOWED = "_#(em.presentation.lookAndFeel.shell.siteSettingAllowed)";
const SITE_NOT_ALLOWED = "_#(em.presentation.lookAndFeel.shell.siteSettingNotAllowed)";
const EVERYONE_DARK = "_#(em.presentation.lookAndFeel.shell.everyoneDark)";
const EVERYONE_LIGHT = "_#(em.presentation.lookAndFeel.shell.everyoneLight)";
const EVERYONE_DARK_MT = "_#(em.presentation.lookAndFeel.shell.everyoneDarkMultiTenant)";
const EVERYONE_LIGHT_MT = "_#(em.presentation.lookAndFeel.shell.everyoneLightMultiTenant)";
const ORG_EVERYONE_DARK = "_#(em.presentation.lookAndFeel.shell.orgEveryoneDark)";

interface Site {
   defaultAppearance: string;
   allowUsersChoose: string;
}

const lafModel = (changes: Partial<LookAndFeelSettingsModel> = {}): LookAndFeelSettingsModel => ({
   ascending: true,
   repositoryTree: true,
   expand: true,
   defaultLogo: true,
   defaultFavicon: true,
   defaultViewsheet: true,
   defaultFont: true,
   logoName: null,
   faviconName: null,
   viewsheetName: null,
   fontFaces: [],
   vsEnabled: true,
   modernVisualization: true,
   darkMode: false,
   visualizationDensity: "compact",
   shellDefaultAppearance: "light",
   shellAllowUsersChoose: "yes",
   ...changes
} as LookAndFeelSettingsModel);

describe("LookAndFeelSettingsViewComponent, the portal appearance and its lock", () => {
   let fixture: ComponentFixture<LookAndFeelSettingsViewComponent>;
   let component: LookAndFeelSettingsViewComponent;
   let http: HttpTestingController;
   let emitted: PresentationSettingsChanges[];

   const el = (): HTMLElement => fixture.nativeElement;
   const text = (): string => el().textContent;
   const html = (): string => el().innerHTML;

   // site is null at site scope (the global settings), the inherited values at org scope
   const create = (model: LookAndFeelSettingsModel, site: Site | null = null, multiTenant = false) => {
      fixture = TestBed.createComponent(LookAndFeelSettingsViewComponent);
      component = fixture.componentInstance;
      http = TestBed.inject(HttpTestingController);
      emitted = [];
      component.modelChanged.subscribe(c => emitted.push(c));
      fixture.componentRef.setInput("shellSite", site);
      fixture.componentRef.setInput("model", model);
      // the view asks whether the site is multi-tenant when it is created
      http.expectOne("../api/em/navbar/isMultiTenant").flush(multiTenant);
      fixture.detectChanges();
   };

   // the view subscribes to its form changes after a 200 ms delay
   const settle = async () => {
      await new Promise(r => setTimeout(r, 250));
      fixture.detectChanges();
      await fixture.whenStable();
   };

   const select = (field: string): MatSelect => {
      const de = fixture.debugElement.query(By.css(`.${field} mat-select`));
      return de ? de.injector.get(MatSelect) : null;
   };

   const options = (field: string): string[][] =>
      select(field).options.map(o => [o.value, o.viewValue]);

   const allowCheckbox = (): HTMLInputElement =>
      el().querySelector(".shell-allow-users input[type=checkbox]");

   const lastModel = (): LookAndFeelSettingsModel =>
      emitted[emitted.length - 1].model as LookAndFeelSettingsModel;

   beforeEach(async () => {
      await TestBed.configureTestingModule({
         imports: [LookAndFeelSettingsViewComponent, HttpClientTestingModule, NoopAnimationsModule]
      }).compileComponents();
   });

   afterEach(() => {
      http.verify();
   });

   // Review Focus 1: the dashboards checkbox keeps its condition and its form control; only its
   // label and a hint change (E1, E2). The gating half is a guard (BASE behaviour).
   it("dashboardCheckboxStillGated", async () => {
      create(lafModel({ modernVisualization: false }));
      expect(text()).not.toContain(DASHBOARD_DARK);
      expect(text()).not.toContain(DASHBOARD_DARK_HINT);
      expect(el().querySelector("mat-checkbox[formcontrolname=darkMode]")).toBeNull();

      component.form.get("modernVisualization").setValue(true);
      fixture.detectChanges();
      const box = el().querySelector("mat-checkbox[formcontrolname=darkMode]");
      expect(box).not.toBeNull();
      expect(box.textContent.trim()).toBe(DASHBOARD_DARK);
      expect(text()).toContain(DASHBOARD_DARK_HINT);
      expect(text()).not.toContain("_#(Dark Mode)");

      await settle();
      (box.querySelector("input[type=checkbox]") as HTMLInputElement).click();
      fixture.detectChanges();
      expect(component.form.get("darkMode").value).toBe(true);
      expect(lastModel().darkMode).toBe(true);
   });

   it("shellControlsAlwaysShown", () => {
      for(const modern of [false, true]) {
         for(const site of [null, { defaultAppearance: "light", allowUsersChoose: "yes" }]) {
            create(lafModel({ modernVisualization: modern,
               shellDefaultAppearance: site ? "site" : "light",
               shellAllowUsersChoose: site ? "site" : "yes" }), site);
            expect(text()).toContain(HEADING);
            expect(text()).toContain(SCOPE);
            expect(text()).toContain(ALLOW);
            expect(text()).toContain(DEFAULT_APPEARANCE);
            expect(select("shell-appearance")).not.toBeNull();
            fixture.destroy();
         }
      }
   });

   // r6 C7: assistive technology reads the section title as a heading
   it("sectionTitleIsAHeading", () => {
      create(lafModel({}), null);
      const heading = el().querySelector(".shell-heading");
      expect(heading.getAttribute("role")).toBe("heading");
      expect(heading.getAttribute("aria-level")).toBe("3");
      expect(heading.textContent.trim()).toContain(HEADING);
   });

   it("allowAboveAppearance", () => {
      for(const site of [null, { defaultAppearance: "light", allowUsersChoose: "yes" }]) {
         create(lafModel({ shellDefaultAppearance: site ? "site" : "light",
            shellAllowUsersChoose: site ? "site" : "yes" }), site);
         const order = [DASHBOARD_DARK, HEADING, SCOPE, ALLOW, DEFAULT_APPEARANCE, HINT]
            .map(m => html().indexOf(m));
         expect(order.every(i => i >= 0)).toBe(true);
         expect([...order].sort((a, b) => a - b)).toEqual(order);
         fixture.destroy();
      }
   });

   it("siteScopeCheckboxOrgScopeSelect", () => {
      create(lafModel({ shellAllowUsersChoose: "yes" }));
      expect(allowCheckbox()).not.toBeNull();
      expect(allowCheckbox().checked).toBe(true);
      expect(select("shell-allow-users")).toBeNull();
      expect(options("shell-appearance")).toEqual([["light", "_#(Light)"], ["dark", "_#(Dark)"]]);
      fixture.destroy();

      create(lafModel({ shellAllowUsersChoose: "no" }));
      expect(allowCheckbox().checked).toBe(false);
      fixture.destroy();

      create(lafModel({ shellDefaultAppearance: "site", shellAllowUsersChoose: "site" }),
             { defaultAppearance: "light", allowUsersChoose: "yes" });
      expect(allowCheckbox()).toBeNull();
      expect(options("shell-allow-users").map(o => o[0])).toEqual(["site", "yes", "no"]);
      expect(options("shell-allow-users").slice(1).map(o => o[1])).toEqual([ALLOWED, NOT_ALLOWED]);
      expect(options("shell-appearance").map(o => o[0])).toEqual(["site", "light", "dark"]);
      expect(select("shell-allow-users").value).toBe("site");
      expect(select("shell-appearance").value).toBe("site");
   });

   it("siteOptionShowsInherited", () => {
      create(lafModel({ shellDefaultAppearance: "site", shellAllowUsersChoose: "site" }),
             { defaultAppearance: "dark", allowUsersChoose: "no" });
      expect(options("shell-appearance")[0]).toEqual(["site", SITE_DARK]);
      expect(options("shell-allow-users")[0]).toEqual(["site", SITE_NOT_ALLOWED]);
      fixture.destroy();

      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }),
             { defaultAppearance: "light", allowUsersChoose: "yes" });
      expect(options("shell-appearance")[0]).toEqual(["site", SITE_LIGHT]);
      expect(options("shell-allow-users")[0]).toEqual(["site", SITE_ALLOWED]);
   });

   it("lockedRelabelsAndHints", () => {
      // site scope, allowed: the default appearance and the Preferences hint
      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "yes" }));
      expect(text()).toContain(DEFAULT_APPEARANCE);
      expect(text()).toContain(HINT);
      expect(text()).not.toContain(KEPT);
      expect(text()).not.toContain(EVERYONE_DARK);

      // unchecking relabels at once
      allowCheckbox().click();
      fixture.detectChanges();
      expect(text()).not.toContain(DEFAULT_APPEARANCE);
      expect(text()).toContain(APPEARANCE);
      expect(text()).toContain(EVERYONE_DARK);
      expect(text()).toContain(KEPT);
      expect(text()).not.toContain(HINT);
      fixture.destroy();

      // site scope, not allowed, light
      create(lafModel({ shellDefaultAppearance: "light", shellAllowUsersChoose: "no" }));
      expect(text()).toContain(EVERYONE_LIGHT);
      fixture.destroy();

      // org scope following a locked dark site: the effective values decide
      create(lafModel({ shellDefaultAppearance: "site", shellAllowUsersChoose: "site" }),
             { defaultAppearance: "dark", allowUsersChoose: "no" });
      expect(text()).not.toContain(DEFAULT_APPEARANCE);
      expect(text()).toContain(APPEARANCE);
      expect(text()).toContain(ORG_EVERYONE_DARK);
      expect(text()).not.toContain(EVERYONE_DARK);
      expect(text()).toContain(KEPT);

      // the org's own "Allowed" overrides the site lock (E6)
      component.form.get("shellAllowUsersChoose").setValue("yes");
      fixture.detectChanges();
      expect(text()).toContain(DEFAULT_APPEARANCE);
      expect(text()).toContain(HINT);
      expect(text()).not.toContain(KEPT);
   });

   // R1: on a multi-tenant site an organization's own setting wins over the site lock, so the
   // site-scope hint says so; single-tenant and org-scope hints keep their text
   it("multiTenantSiteLockNamesOrgSetting", () => {
      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }), null, true);
      expect(text()).toContain(EVERYONE_DARK_MT);
      expect(text()).not.toContain(EVERYONE_DARK);
      fixture.destroy();

      create(lafModel({ shellDefaultAppearance: "light", shellAllowUsersChoose: "no" }), null, true);
      expect(text()).toContain(EVERYONE_LIGHT_MT);
      expect(text()).not.toContain(EVERYONE_LIGHT);
      fixture.destroy();

      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }));
      expect(text()).toContain(EVERYONE_DARK);
      expect(text()).not.toContain(EVERYONE_DARK_MT);
      fixture.destroy();

      create(lafModel({ shellDefaultAppearance: "site", shellAllowUsersChoose: "site" }),
             { defaultAppearance: "dark", allowUsersChoose: "no" }, true);
      expect(text()).toContain(ORG_EVERYONE_DARK);
      expect(text()).not.toContain(EVERYONE_DARK_MT);
   });

   // R6: each control names its hints, so a screen reader reads them with it
   it("hintsDescribeTheirControls", () => {
      const describedBy = (control: Element): string[] => {
         const ids = (control.getAttribute("aria-describedby") ?? "").split(" ").filter(id => id);
         return ids.map(id => {
            const hints = el().querySelectorAll(`[id="${id}"]`);
            expect(hints.length).toBe(1);
            return hints[0].textContent.trim();
         });
      };
      const appearanceSelect = (): Element => el().querySelector(".shell-appearance mat-select");
      const allowSelect = (): Element => el().querySelector(".shell-allow-users mat-select");
      const dashboardCheckbox = (): Element =>
         el().querySelector("mat-checkbox[formcontrolname=darkMode] input[type=checkbox]");

      // site scope, locked dark: the checkbox reads the kept-choices line, the select the hint
      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }));
      expect(describedBy(allowCheckbox())).toEqual([KEPT]);
      expect(describedBy(appearanceSelect())).toContain(EVERYONE_DARK);
      // the dashboards checkbox reads its own hint
      expect(describedBy(dashboardCheckbox())).toEqual([DASHBOARD_DARK_HINT]);

      // allowed: no kept-choices line, the select reads the Preferences hint
      allowCheckbox().click();
      fixture.detectChanges();
      expect(describedBy(allowCheckbox())).toEqual([]);
      expect(describedBy(appearanceSelect())).toContain(HINT);
      fixture.destroy();

      // org scope, locked by the site
      create(lafModel({ shellDefaultAppearance: "site", shellAllowUsersChoose: "site" }),
             { defaultAppearance: "dark", allowUsersChoose: "no" });
      expect(describedBy(allowSelect())).toContain(KEPT);
      expect(describedBy(appearanceSelect())).toContain(ORG_EVERYONE_DARK);

      // org scope, the org's own "Allowed": no kept-choices line, so the select names nothing
      component.form.get("shellAllowUsersChoose").setValue("yes");
      fixture.detectChanges();
      expect(describedBy(allowSelect())).toEqual([]);
      expect(describedBy(appearanceSelect())).toContain(HINT);
   });

   // Review 3 Minor 1: the app's own order. The view renders before the isMultiTenant reply
   // arrives (false), then the reply (true) and a full change detection with its dev-mode check.
   // The app runs on zone.js, whose tick after the reply refreshes the whole view; this TestBed
   // doesn't, so markForCheck stands in for it
   it("multiTenantReplyAfterFirstRender", () => {
      fixture = TestBed.createComponent(LookAndFeelSettingsViewComponent);
      component = fixture.componentInstance;
      http = TestBed.inject(HttpTestingController);
      fixture.componentRef.setInput("shellSite", null);
      fixture.componentRef.setInput(
         "model", lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }));
      fixture.detectChanges();
      expect(text()).toContain(EVERYONE_DARK);

      http.expectOne("../api/em/navbar/isMultiTenant").flush(true);
      fixture.changeDetectorRef.markForCheck();
      fixture.detectChanges();
      expect(text()).toContain(EVERYONE_DARK_MT);
      expect(text()).not.toContain(EVERYONE_DARK);
   });

   it("untouchedSendsNull", async () => {
      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }));
      await settle();
      component.form.get("ascending").setValue(false);
      expect(lastModel().ascending).toBe(false);
      expect(lastModel().shellDefaultAppearance).toBeNull();
      expect(lastModel().shellAllowUsersChoose).toBeNull();

      // a changed value is sent
      component.form.get("shellDefaultAppearance").setValue("light");
      expect(lastModel().shellDefaultAppearance).toBe("light");
      expect(lastModel().shellAllowUsersChoose).toBeNull();
      allowCheckbox().click();
      fixture.detectChanges();
      expect(lastModel().shellAllowUsersChoose).toBe("yes");
      fixture.destroy();

      // org scope: an untouched "site" sends null, a chosen "site" is sent
      create(lafModel({ shellDefaultAppearance: "site", shellAllowUsersChoose: "no" }),
             { defaultAppearance: "light", allowUsersChoose: "yes" });
      await settle();
      component.form.get("ascending").setValue(false);
      expect(lastModel().shellDefaultAppearance).toBeNull();
      expect(lastModel().shellAllowUsersChoose).toBeNull();
      component.form.get("shellAllowUsersChoose").setValue("site");
      expect(lastModel().shellAllowUsersChoose).toBe("site");
   });

   it("revertedSendsNull", async () => {
      create(lafModel({ shellDefaultAppearance: "light", shellAllowUsersChoose: "yes" }));
      await settle();
      component.form.get("shellDefaultAppearance").setValue("dark");
      expect(lastModel().shellDefaultAppearance).toBe("dark");
      component.form.get("shellDefaultAppearance").setValue("light");
      expect(lastModel().shellDefaultAppearance).toBeNull();

      allowCheckbox().click();
      fixture.detectChanges();
      expect(lastModel().shellAllowUsersChoose).toBe("no");
      allowCheckbox().click();
      fixture.detectChanges();
      expect(lastModel().shellAllowUsersChoose).toBeNull();
   });

   // Apply and Reset replace the model with the saved settings: the new model is the baseline, so
   // the next unrelated change doesn't resend the values just saved
   it("newModelResetsBaseline", async () => {
      create(lafModel({ shellDefaultAppearance: "dark", shellAllowUsersChoose: "no" }));
      await settle();
      component.form.get("shellDefaultAppearance").setValue("light");
      allowCheckbox().click();
      fixture.detectChanges();
      expect(lastModel().shellDefaultAppearance).toBe("light");
      expect(lastModel().shellAllowUsersChoose).toBe("yes");

      fixture.componentRef.setInput(
         "model", lafModel({ shellDefaultAppearance: "light", shellAllowUsersChoose: "yes" }));
      fixture.detectChanges();
      expect(component.form.get("shellDefaultAppearance").value).toBe("light");
      expect(allowCheckbox().checked).toBe(true);

      component.form.get("ascending").setValue(false);
      expect(lastModel().ascending).toBe(false);
      expect(lastModel().shellDefaultAppearance).toBeNull();
      expect(lastModel().shellAllowUsersChoose).toBeNull();
   });
});
