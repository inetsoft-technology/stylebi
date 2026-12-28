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
 * Which create cards Composer's start page offers: the composer-main bindings, by mode.
 */
import "@angular/compiler";
import { NgIf } from "@angular/common";
import { http, HttpResponse } from "msw";
import { EMPTY } from "rxjs";
import { vi } from "vitest";
import { TestBed } from "@angular/core/testing";
import { server } from "@test-mocks/server";
import { makeMocks, renderComponent } from "./composer-main.spec-helpers";
import { ComposerEmptyEditor } from "./empty-editor/composer-empty-editor.component";
import { WizService } from "./wiz/services/wiz.service";

beforeEach(() => {
   document.body.classList.add("viz-shell");
   server.use(
      http.get("*/api/data/datasources/browser", () => HttpResponse.json({
         dataSourceList: [], currentFolder: [], root: true, newDatasourceEnabled: true,
         newVpmEnabled: true })));
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   // the service is provided in root, so a later file could see the flag
   TestBed.inject(WizService).wizComposer = false;
});

function mocksWithRecent() {
   const mocks = makeMocks();
   Object.assign(mocks.composerRecentService, {
      recentlyViewed: [], recentlyViewedChange: () => EMPTY, removeNonExistItems: vi.fn() });

   return mocks;
}

describe("ComposerMainComponent - start page cards", () => {
   it.each([
      ["the full Composer", false, false, ["dashboard", "worksheet", "datasource"]],
      ["the Wiz composer", false, true, ["dashboard"]],
      ["the deployed embed mode", true, false, []]
   ])("should offer the right cards in %s", async (_mode, deployed, wizComposer, cards) => {
      // the helper drops every import unless listed
      const { fixture } = await renderComponent({
         deployed, viewsheetPermission: true, worksheetPermission: true },
         mocksWithRecent(), [NgIf, ComposerEmptyEditor]);
      fixture.debugElement.injector.get(WizService).wizComposer = wizComposer;
      fixture.detectChanges();
      // the data source card waits for the permission request
      await new Promise(resolve => setTimeout(resolve, 100));
      fixture.detectChanges();

      const shown = ["dashboard", "worksheet", "datasource"].filter(
         card => !!fixture.nativeElement.querySelector(`.start-card-${card}`));

      expect(shown).toEqual(cards);
   });
});
