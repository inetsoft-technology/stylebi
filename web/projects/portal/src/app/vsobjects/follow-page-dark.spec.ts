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


import { applyFollowPageDark } from "./follow-page-dark";

describe("applyFollowPageDark", () => {
   let body: HTMLElement;

   beforeEach(() => {
      body = document.createElement("body");
   });

   it("shows the Follow dashboard's own theme, whatever the org says", () => {
      applyFollowPageDark(body, true, true, true, false);
      expect(body.classList.contains("viz-shell-dark")).toBe(true);

      applyFollowPageDark(body, true, true, false, true);
      expect(body.classList.contains("viz-shell-dark")).toBe(false);
   });

   it("puts the org value back for a dashboard that is not Follow", () => {
      applyFollowPageDark(body, true, true, true, false);
      applyFollowPageDark(body, true, false, true, false);
      expect(body.classList.contains("viz-shell-dark")).toBe(false);

      applyFollowPageDark(body, true, false, false, true);
      expect(body.classList.contains("viz-shell-dark")).toBe(true);
   });

   it("is never dark when the org's modern switch is off", () => {
      applyFollowPageDark(body, false, true, true, true);
      expect(body.classList.contains("viz-shell-dark")).toBe(false);

      applyFollowPageDark(body, false, false, true, true);
      expect(body.classList.contains("viz-shell-dark")).toBe(false);
   });
});
