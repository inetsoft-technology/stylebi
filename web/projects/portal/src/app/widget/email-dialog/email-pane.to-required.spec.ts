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
 * EmailPane - the required-To error in the Modern look
 *
 * Modern: a fresh dialog shows no "To address is required" text and no red border until the field
 * is touched or edited (the footer reason already says why OK is off). Classic: shown at once.
 */

import { EmailPaneModel } from "../../vsobjects/model/email-pane-model";
import { EmailPane } from "./email-pane.component";

function makePane(toAddress: string): EmailPane {
   const pane = new EmailPane({ open: vi.fn() } as any);
   pane.model = {
      toAddress,
      ccAddress: "",
      bccAddress: "",
      fromAddress: "from@example.com",
      fromAddressEnabled: false,
      subject: "",
      message: "",
      userDialogEnabled: true,
      emailAddrDialogModel: {} as any,
      users: [],
      groups: [],
      emailGroups: [],
   } as EmailPaneModel;
   pane.ngOnInit();
   return pane;
}

describe("EmailPane - required To error", () => {
   afterEach(() => document.body.classList.remove("viz-shell", "viz-classic"));

   it("modern: hides the required error and the red border on a fresh empty field", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("");

      expect(pane.form.get("toAddress").errors["required"]).toBe(true);
      expect(pane.showToRequired).toBe(false);
      expect(pane.showToInvalid).toBe(false);
   });

   it("modern: shows the required error once the field is touched", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("");

      pane.form.get("toAddress").markAsTouched();

      expect(pane.showToRequired).toBe(true);
      expect(pane.showToInvalid).toBe(true);
   });

   it("modern: shows the required error after the field was edited and emptied again", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("");

      pane.form.get("toAddress").setValue("a@b.com");
      pane.form.get("toAddress").markAsDirty();
      pane.form.get("toAddress").setValue("");

      expect(pane.showToRequired).toBe(true);
   });

   it("modern: a bad address is flagged before it is touched (not a required error)", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("not-an-address");

      expect(pane.showToRequired).toBe(false);
      expect(pane.showToInvalid).toBe(true);
   });

   it("classic: shows the required error at once, as before", () => {
      document.body.classList.add("viz-classic");
      const pane = makePane("");

      expect(pane.showToRequired).toBe(true);
      expect(pane.showToInvalid).toBe(true);
   });

   it("a valid address shows no error", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("to@example.com");

      expect(pane.showToRequired).toBe(false);
      expect(pane.showToInvalid).toBe(false);
   });
});

describe("EmailPane - CC, BCC and From red border", () => {
   afterEach(() => document.body.classList.remove("viz-shell", "viz-classic"));

   function badCc(): EmailPane {
      const pane = makePane("a@b.com");
      pane.form.get("ccAddress").setValue("not an address");
      return pane;
   }

   it("modern: waits until the field is touched or edited", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("a@b.com");
      pane.form.get("ccAddress").setValue("not an address");
      pane.form.get("ccAddress").markAsPristine();

      expect(pane.form.get("ccAddress").valid).toBe(false);
      expect(pane.showInvalid("ccAddress")).toBe(false);

      pane.form.get("ccAddress").markAsTouched();
      expect(pane.showInvalid("ccAddress")).toBe(true);
   });

   it("classic: shows it at once, as before", () => {
      const pane = badCc();
      pane.form.get("ccAddress").markAsPristine();

      expect(pane.showInvalid("ccAddress")).toBe(true);
   });

   it("a valid field never shows it", () => {
      document.body.classList.add("viz-shell");
      const pane = makePane("a@b.com");
      pane.form.get("ccAddress").markAsTouched();

      expect(pane.showInvalid("ccAddress")).toBe(false);
   });
});
