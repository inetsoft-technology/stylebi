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
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { KpiCardIconPicker } from "./kpi-card-icon-picker.component";

describe("KpiCardIconPicker", () => {
   const ICONS = Array.from({ length: 40 }, (_, i) => ({ name: "icon" + i, path: "M" + i }));
   let fixture: ComponentFixture<KpiCardIconPicker>;
   let http: HttpTestingController;
   let chosen: (string | null)[];

   const button = (): HTMLButtonElement => fixture.nativeElement.querySelector("button");
   const options = () => Array.from(document.querySelectorAll<HTMLElement>(".kpi-card-icon-list [role=option]"));
   const tick = () => new Promise(resolve => setTimeout(resolve, 5));
   const press = (key: string) => {
      const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
      document.activeElement.dispatchEvent(event);
      fixture.detectChanges();
   };

   function render(icon: string | null = null): void {
      fixture = TestBed.createComponent(KpiCardIconPicker);
      fixture.componentRef.setInput("icon", icon);
      fixture.componentRef.setInput("buttonId", "b");
      fixture.componentRef.setInput("labelId", "l");
      chosen = [];
      fixture.componentInstance.iconChange.subscribe(value => chosen.push(value));
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   }

   async function open(): Promise<void> {
      button().click();
      fixture.detectChanges();
      await tick();
   }

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [KpiCardIconPicker],
         providers: [provideHttpClient(), provideHttpClientTesting(), { provide: NgbModal, useValue: {} }]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => fixture.destroy());

   it("should offer None first and then every icon with its picture and its name", async () => {
      render("icon3");
      http.expectOne("../api/composer/vs/rich-title/icons").flush(ICONS);
      fixture.detectChanges();
      expect(button().textContent.trim()).toBe("icon3");
      expect(button().querySelector("path").getAttribute("d")).toBe("M3");
      expect(button().getAttribute("aria-labelledby")).toBe("l b");
      await open();

      expect(options().length).toBe(41);
      expect(options()[0].textContent.trim()).toBe("_#(None)");
      expect(options().slice(1).map(o => o.getAttribute("aria-label"))).toEqual(ICONS.map(i => i.name));
      expect(options().slice(1).map(o => o.querySelector("path").getAttribute("d")))
         .toEqual(ICONS.map(i => i.path));
      expect(options().filter(o => o.getAttribute("aria-selected") === "true")).toEqual([options()[4]]);
      expect(document.activeElement).toBe(options()[4]);
   });

   it("should be a grid of eight for the arrow keys, and give the focus back", async () => {
      render();
      http.expectOne(() => true).flush(ICONS);
      await open();
      const at = () => options().indexOf(document.activeElement as HTMLElement);

      expect(at()).toBe(0);
      press("ArrowUp");
      expect(at()).toBe(0);
      press("ArrowDown");
      expect(at()).toBe(1);
      press("ArrowDown");
      expect(at()).toBe(9);
      press("ArrowRight");
      expect(at()).toBe(10);
      press("ArrowLeft");
      press("ArrowUp");
      expect(at()).toBe(1);
      press("ArrowUp");
      expect(at()).toBe(0);
      press("End");
      expect(at()).toBe(40);
      press("ArrowDown");
      expect(at()).toBe(40);
      press("Enter");

      expect(chosen).toEqual(["icon39"]);
      expect(options()).toEqual([]);
      expect(document.activeElement).toBe(button());
   });

   it("should set no icon with None, and nothing when the same one is chosen", async () => {
      render("icon0");
      http.expectOne(() => true).flush(ICONS);
      await open();
      options()[1].click();
      expect(chosen).toEqual([]);
      await open();
      options()[0].click();
      expect(chosen).toEqual([null]);
   });

   it("should keep a stored icon whose name isn't in the list", async () => {
      render("unicorn");
      http.expectOne(() => true).flush(ICONS);
      fixture.detectChanges();

      expect(button().textContent.trim()).toBe("unicorn");
      expect(button().querySelector("path")).toBeNull();
      expect(chosen).toEqual([]);
   });

   it("should ask once for all pickers, and again after a failure", () => {
      render();
      http.expectOne(() => true).flush(null, { status: 500, statusText: "x" });
      expect(fixture.componentInstance.icons.map(icon => icon.path)).toEqual(Array(40).fill(null));
      fixture.destroy();

      render("coin");
      expect(button().textContent.trim()).toBe("_#(js:richTitle.icon.coin)");
      http.expectOne(() => true).flush(ICONS);
      fixture.destroy();

      render();
      http.expectNone(() => true);
      expect(fixture.componentInstance.icons.length).toBe(40);
   });
});
