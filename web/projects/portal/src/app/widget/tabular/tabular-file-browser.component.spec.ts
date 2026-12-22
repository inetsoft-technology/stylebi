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
import { of } from "rxjs";
import { TabularFile } from "../../common/data/tabular/tabular-file";
import { TreeNodeModel } from "../tree/tree-node-model";
import { TabularFileBrowser } from "./tabular-file-browser.component";

// the pattern declared by ServerFileQuery for its File/Folder property
const PATTERN = [".*", "^.*\\.(txt|csv|xls|xlsx)$"];

function select(name: string): ComponentFixture<TabularFileBrowser> {
   TestBed.configureTestingModule({ imports: [TabularFileBrowser] });

   const fixture = TestBed.createComponent(TabularFileBrowser);
   fixture.componentRef.setInput("pattern", PATTERN);
   fixture.componentRef.setInput("browseFunction",
      () => of({ children: [] } as TreeNodeModel));
   fixture.detectChanges();

   const file: TabularFile = { path: name, absolutePath: "/data/" + name, folder: false };
   fixture.componentInstance.nodeSelected({ data: file } as TreeNodeModel);
   fixture.changeDetectorRef.markForCheck();
   fixture.detectChanges();

   return fixture;
}

function okButton(fixture: ComponentFixture<TabularFileBrowser>): HTMLButtonElement {
   return fixture.nativeElement.querySelector(".modal-footer .btn-primary");
}

describe("TabularFileBrowser", () => {
   // Bug #84910: the file pattern was matched case-sensitively, so a listed file such as
   // SUMMARY.XLSX could not be confirmed
   it.each(["SUMMARY.XLSX", "Summary.Xls", "DATA.CSV", "NOTES.TXT", "inventory.xlsx"])(
      "enables OK for %s", (name) =>
   {
      const fixture = select(name);

      expect(fixture.componentInstance.getPatternMessage()).toBeNull();
      expect(okButton(fixture).disabled).toBe(false);
   });

   it("keeps OK disabled for a file with another extension", () => {
      const fixture = select("REPORT.PDF");

      expect(fixture.nativeElement.querySelector(".shell-alert--danger").textContent)
         .toContain("File needs to match the following pattern");
      expect(okButton(fixture).disabled).toBe(true);
   });
});
