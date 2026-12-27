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
import { Injectable } from "@angular/core";
import { DropdownObserver } from "../services/dropdown-observer.service";
import { FixedDropdownComponent } from "./fixed-dropdown.component";

/**
 * Tracks dropdown stack. Separate from FixedDropdownService to avoid recursive dependency.
 */
@Injectable({
   providedIn: "root"
})
export class DropdownStackService {
   private dropdowns: Array<any> = [];

   constructor(private dropdownObserver: DropdownObserver) {}

   public push(dropdown: FixedDropdownComponent): void {
      this.dropdowns.push(dropdown);
      this.dropdownObserver.onDropdownOpened();
   }

   public pop(dropdown: FixedDropdownComponent): void {
      if(this.isCurrent(dropdown)) {
         this.dropdowns.pop();
         this.dropdownObserver.onDropdownClosed();
      }
      else {
         // this shouldn't happen
         console.log("Pop dropdown is not on top, ignored!");
      }
   }

   // check if the dropdown is on top
   public isCurrent(dropdown: FixedDropdownComponent): boolean {
      return this.dropdowns[this.dropdowns.length - 1] == dropdown;
   }

   // the dropdown on top, if any
   public current(): FixedDropdownComponent {
      return this.dropdowns[this.dropdowns.length - 1];
   }

   /**
    * Close the open dropdowns that are unrelated to a trigger that is about to open its own, from
    * the top down. A dropdown that contains the trigger (a parent popup, Bug #78604) is left open
    * and so is everything below it, and so is one that opted out of outside-click closing.
    * Needed for a trigger that blocks mouse events (see DropdownView), whose mousedown never
    * reaches the document listener that closes the open dropdowns (Bug #84145).
    */
   public closeUnrelated(trigger: Node): void {
      let top = this.current();

      while(top && top.closeOnOutsideClick && !top.containsNode(trigger)) {
         top.onClose.emit();

         // closing pops the dropdown; stop if it did not, so this can not loop
         if(this.current() === top) {
            break;
         }

         top = this.current();
      }
   }

   /**
    * Close every open dropdown, from the top down. For a choice made in a submenu, which by itself
    * closes only the submenu and leaves its parent menu over whatever the choice opened.
    */
   public closeAll(): void {
      let top = this.current();

      while(top) {
         top.onClose.emit();

         if(this.current() === top) {
            break;
         }

         top = this.current();
      }
   }

   public isDropdownOpened(): boolean {
      return this.dropdowns.length > 0;
   }
}
