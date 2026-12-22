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
import { AssemblyAction } from "./assembly-action";

export class AssemblyActionGroup {
   /**
    * Optional heading drawn above the group in a menu. Declared only, so a group without one has
    * no such property at all.
    */
   declare heading?: string;

   /**
    * Whether any group in the list has a visible action, i.e. whether showing a menu built from
    * them would show anything at all. Lives here rather than in each caller because the test is
    * needed in a dozen places - every embed component owns a copy of onOpenContextMenu(), and
    * every "More" button hides itself on the same condition.
    */
   public static anyVisible(groups: AssemblyActionGroup[]): boolean {
      return groups?.some((group) => group?.visible) ?? false;
   }

   /**
    * A boolean flag indicating if this group is visible.
    */
   public get visible(): boolean {
      return this.actions && this.actions.some(v => v && v.visible());
   }

   public getVisible(checkVisible?: Function): boolean {
      if(checkVisible) {
         return this.actions && this.actions.some(v => v && v.visible() && checkVisible(v));
      }

      return this.actions && this.actions.some(v => v && v.visible());
   }

   /**
    * Creates a new instance of AssemblyActionGroup.
    *
    * @param actions the actions in the group.
    */
   constructor(public actions: AssemblyAction[] = [],
               public label: () => string = () => "options...",
               public icon: () => string = () => "menu-vertical-icon")
   {
   }
}
