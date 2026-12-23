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
 * SortColumnDirective: the sort state exported for aria-sort (Bug #84403, additive), and the
 * existing click behaviour that other users rely on.
 */
import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { SortColumnDirective } from "./sort-column.directive";

@Component({
   template: `
      <table>
        <thead>
          <tr>
            <th id="a" sortColumn #sa="sortColumn" [sortKey]="'name'" [data]="rows" [sortType]="sortType"
                (sortTypeChanged)="sortType = $event">Name</th>
            <th id="b" sortColumn #sb="sortColumn" [sortKey]="'size'" [data]="rows" [sortType]="sortType"
                (sortTypeChanged)="sortType = $event">Size</th>
          </tr>
        </thead>
      </table>`,
   imports: [SortColumnDirective]
})
class HostComponent {
   rows: any[] = [{ name: "b", size: 2 }, { name: "a", size: 3 }, { name: "c", size: 1 }];
   sortType: any;
}

describe("SortColumnDirective", () => {
   let fixture: ComponentFixture<HostComponent>;
   let host: HostComponent;
   let a: HTMLElement;
   let b: HTMLElement;

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [HostComponent] });
      fixture = TestBed.createComponent(HostComponent);
      host = fixture.componentInstance;
      fixture.detectChanges();
      a = fixture.nativeElement.querySelector("#a");
      b = fixture.nativeElement.querySelector("#b");
   });

   const directive = (id: string): SortColumnDirective => {
      const th = fixture.nativeElement.querySelector(id);
      return fixture.debugElement.query(q => q.nativeElement === th).references[id === "#a" ? "sa" : "sb"];
   };

   it("[22/D32] exports itself as sortColumn and reports none before any click", () => {
      expect(directive("#a")).toBeInstanceOf(SortColumnDirective);
      expect(directive("#a").direction).toBe("none");
      expect(directive("#b").direction).toBe("none");
   });

   it("[22] the existing click sequence is unchanged: ascending, then descending", () => {
      a.click();
      fixture.detectChanges();
      expect(host.rows.map(r => r.name)).toEqual(["a", "b", "c"]);
      expect(directive("#a").direction).toBe("ascending");
      a.click();
      fixture.detectChanges();
      expect(host.rows.map(r => r.name)).toEqual(["c", "b", "a"]);
      expect(directive("#a").direction).toBe("descending");
      expect(host.sortType).toBe("name");
   });

   it("[7d] sorting another column resets this one to none", () => {
      a.click();
      fixture.detectChanges();
      b.click();
      fixture.detectChanges();
      expect(host.rows.map(r => r.size)).toEqual([1, 2, 3]);
      expect(directive("#b").direction).toBe("ascending");
      expect(directive("#a").direction).toBe("none");
   });

   // Bug #85255, the header is a keyboard control
   const key = (el: HTMLElement, k: string): KeyboardEvent => {
      const e = new KeyboardEvent("keydown", { key: k, bubbles: true, cancelable: true });
      el.dispatchEvent(e);
      fixture.detectChanges();
      return e;
   };

   it("[1] every sortable header is a Tab stop", () => {
      expect(a.getAttribute("tabindex")).toBe("0");
      expect(b.getAttribute("tabindex")).toBe("0");
   });

   it("[2] Enter and Space sort, a second press reverses, and Space does not scroll", () => {
      const enter = key(a, "Enter");
      expect(enter.defaultPrevented).toBe(true);
      expect(host.rows.map(r => r.name)).toEqual(["a", "b", "c"]);
      const space = key(a, " ");
      expect(space.defaultPrevented).toBe(true);
      expect(host.rows.map(r => r.name)).toEqual(["c", "b", "a"]);
   });

   it("[2] other keys and modified keys do nothing", () => {
      key(a, "a");
      key(a, "Tab");
      const e = new KeyboardEvent("keydown", { key: "Enter", ctrlKey: true, bubbles: true });
      a.dispatchEvent(e);
      expect(host.rows.map(r => r.name)).toEqual(["b", "a", "c"]);
   });

   it("[3] aria-sort follows clicks and keys on exactly one header", () => {
      expect(a.getAttribute("aria-sort")).toBe("none");
      key(a, "Enter");
      expect(a.getAttribute("aria-sort")).toBe("ascending");
      expect(b.getAttribute("aria-sort")).toBe("none");
      key(a, " ");
      expect(a.getAttribute("aria-sort")).toBe("descending");
      b.click();
      fixture.detectChanges();
      expect(b.getAttribute("aria-sort")).toBe("ascending");
      expect(a.getAttribute("aria-sort")).toBe("none");
   });
});
