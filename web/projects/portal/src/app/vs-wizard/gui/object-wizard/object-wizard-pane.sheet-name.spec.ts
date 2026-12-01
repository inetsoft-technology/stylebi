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

/**
 * ObjectWizardPane.sheetName: the name of the dashboard for the header's trail, taken from the
 * asset id ("scope^type^user^path^org") as the binding editor takes it. The getter is read off the
 * prototype, as the full-editor chain spec reads the pane's methods, so no pane has to be built.
 */
import { ObjectWizardPane } from "./object-wizard-pane.component";

function sheetName(assetId: string): string | null {
   const getter = Object.getOwnPropertyDescriptor(ObjectWizardPane.prototype, "sheetName").get;
   return getter.call({ assetId });
}

describe("ObjectWizardPane — sheetName", () => {
   it("should be the last segment of the path in the asset id", () => {
      expect(sheetName("1^128^__NULL__^Examples/Presenter Image Demo^host-org"))
         .toBe("Presenter Image Demo");
   });

   it("should be the whole path when it has no folder", () => {
      expect(sheetName("1^128^__NULL__^Dashboard1^host-org")).toBe("Dashboard1");
   });

   it("should be null when there is no asset id or no path in it", () => {
      expect(sheetName(null)).toBeNull();
      expect(sheetName(undefined)).toBeNull();
      expect(sheetName("1^128")).toBeNull();
   });
});
