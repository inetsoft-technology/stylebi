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
import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { DropHighlightDirective } from "./drophighlight.directive";

@Component({
   template: `<div class="slot" dropHighlight [disabled]="disabled" [dropAccept]="dropAccept"></div>`,
   standalone: true,
   imports: [DropHighlightDirective]
})
class DropHighlightHost {
   disabled = false;
   dropAccept: () => boolean;
}

// the browser's normalized form of a border declaration
function normalized(border: string): string {
   const probe = document.createElement("div");
   probe.style.border = border;
   return probe.style.border;
}

describe("DropHighlightDirective", () => {
   let ACTIVE: string;
   let IDLE: string;
   let fixture: ComponentFixture<DropHighlightHost>;
   let host: DropHighlightHost;
   let slot: HTMLElement;

   function fire(type: string): void {
      slot.dispatchEvent(new Event(type, { bubbles: true, cancelable: true }));
   }

   function create(dropAccept?: () => boolean, disabled = false): void {
      fixture = TestBed.createComponent(DropHighlightHost);
      host = fixture.componentInstance;
      host.dropAccept = dropAccept;
      host.disabled = disabled;
      fixture.detectChanges();
      slot = fixture.nativeElement.querySelector(".slot");
   }

   beforeEach(() => {
      ACTIVE = normalized("2px solid #66DD66");
      IDLE = normalized("2px solid transparent");
      TestBed.configureTestingModule({ imports: [DropHighlightHost] });
   });

   it("highlights on dragover when no acceptance check is given", () => {
      create();

      expect(slot.style.border).toBe(IDLE);
      fire("dragover");
      expect(slot.style.border).toBe(ACTIVE);
   });

   it("highlights a drag the slot accepts", () => {
      create(() => true);

      fire("dragover");
      expect(slot.style.border).toBe(ACTIVE);
   });

   it("does not highlight a drag the slot refuses", () => {
      create(() => false);

      fire("dragover");
      expect(slot.style.border).toBe(IDLE);
   });

   it("asks the acceptance check on every dragover, not at change detection", () => {
      let accept = false;
      const check = vi.fn(() => accept);
      create(check);
      expect(check).not.toHaveBeenCalled();

      fire("dragover");
      expect(slot.style.border).toBe(IDLE);

      // no change detection between the drags
      accept = true;
      fire("dragover");
      expect(slot.style.border).toBe(ACTIVE);
      expect(check).toHaveBeenCalledTimes(2);
   });

   it("clears a highlight once the slot refuses the drag", () => {
      let accept = true;
      create(() => accept);

      fire("dragover");
      expect(slot.style.border).toBe(ACTIVE);

      accept = false;
      fire("dragover");
      expect(slot.style.border).toBe(IDLE);
   });

   it("does not highlight a disabled slot even when the drag is accepted", () => {
      create(() => true, true);

      fire("dragover");
      expect(slot.style.border).toBe(IDLE);
   });

   it("restores the border on dragleave and drop", () => {
      create(() => true);

      fire("dragover");
      fire("dragleave");
      expect(slot.style.border).toBe(IDLE);

      fire("dragover");
      fire("drop");
      expect(slot.style.border).toBe(IDLE);
   });
});
