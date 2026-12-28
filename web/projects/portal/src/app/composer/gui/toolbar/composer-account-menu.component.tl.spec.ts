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
 * Composer's account menu: the items and the user name follow the portal model.
 */
import "@angular/compiler";
import { provideHttpClient } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render, screen } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { vi } from "vitest";
import { LogoutService } from "../../../../../../shared/util/logout.service";
import { ComposerAccountMenu } from "./composer-account-menu.component";

async function open(model: any) {
   const logout = { setLogoutUrl: vi.fn(), logout: vi.fn() };
   await render(ComposerAccountMenu, {
      componentProperties: { model: { preferencesVisible: true, logoutVisible: true,
         logoutUrl: "../logout", ...model } },
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: LogoutService, useValue: logout }
      ]
   });
   await userEvent.click(screen.getByRole("button", { name: "_#(Settings)" }));

   return logout;
}

const items = () => screen.queryAllByRole("menuitem").map(i => i.textContent.trim());

describe("ComposerAccountMenu", () => {
   it("should show the alias, Preferences and Log Out, and log out to the model's URL", async () => {
      const logout = await open({
         currentUser: { alias: "Ana R.", name: { name: "ana" }, anonymous: false } });

      expect(screen.getByText("Ana R.")).toBeInTheDocument();
      expect(items()).toEqual(["_#(Preferences)", "_#(Log Out)"]);

      await userEvent.click(screen.getByRole("menuitem", { name: "_#(Log Out)" }));
      expect(logout.setLogoutUrl).toHaveBeenCalledWith("../logout");
      expect(logout.logout).toHaveBeenCalled();
   });

   it("should offer a guest Log In", async () => {
      await open({ currentUser: { name: { name: "anonymous" }, anonymous: true } });

      expect(screen.getByText("_#(js:Guest)")).toBeInTheDocument();
      expect(items()).toEqual(["_#(Preferences)", "_#(Log In)"]);
   });

   it("should hide the items the portal settings turn off", async () => {
      await open({ preferencesVisible: false, logoutVisible: false,
         currentUser: { name: { name: "ana" }, anonymous: false } });

      expect(screen.getByText("ana")).toBeInTheDocument();
      expect(items()).toEqual([]);
   });
});
