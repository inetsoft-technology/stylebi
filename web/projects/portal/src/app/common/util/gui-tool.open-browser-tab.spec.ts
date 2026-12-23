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
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GuiTool } from "./gui-tool";

describe("GuiTool.openBrowserTab CSRF token", () => {
   let openSpy: any;

   beforeEach(() => {
      document.cookie = "XSRF-TOKEN=secret-token";
      openSpy = vi.spyOn(window, "open").mockReturnValue(null);
   });

   afterEach(() => {
      openSpy.mockRestore();
      document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
   });

   it("keeps the token out of the URL by default (print/export navigation)", () => {
      GuiTool.openBrowserTab("../export/viewsheet/abc?match=true&current=true&previewPrintLayout=true");
      expect(openSpy).toHaveBeenCalledWith(
         "../export/viewsheet/abc?match=true&current=true&previewPrintLayout=true", "_blank");
      expect(openSpy.mock.calls[0][0]).not.toContain("_csrf");
      expect(openSpy.mock.calls[0][0]).not.toContain("secret-token");
   });

   it("still appends the token when a caller explicitly asks", () => {
      GuiTool.openBrowserTab("composer", null, "_blank", true);
      expect(openSpy.mock.calls[0][0]).toBe("composer?_csrf=secret-token");
   });
});
