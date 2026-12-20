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
 * Interface for classes that provide the implementation of a toolbar or menu action.
 */
import { AssemblyActionGroup } from "./assembly-action-group";

export interface AssemblyAction {
   /**
    * The id for the menu item or toolbar button.
    */
   id: () => string;

   /**
    * The label for the menu item or tooltip text for the toolbar button.
    */
   label: () => string;

   /**
    * Optional longer tooltip for the toolbar button, when the label alone does not say how far
    * the action reaches. The label is used when this is absent or returns an empty string.
    */
   tooltip?: () => string;

   /**
    * Optional aria-current value of a menu item (for example "page" for the item that is open).
    * No attribute is drawn when this is absent or returns an empty string.
    */
   ariaCurrent?: () => string;

   /**
    * Optional title (native tooltip) of a menu item, for example the full path of an entry. No
    * title is drawn when this is absent or returns an empty string. Menus only.
    */
   itemTitle?: () => string;

   /**
    * Optional muted text shown after the label in a menu, for how far the action reaches
    * (for example "all" or "this chart"). Menus only; the toolbar button does not draw it.
    */
   suffix?: () => string;

   /**
    * The CSS class used for the toolbar button icon.
    */
   icon: () => string;

   /**
    * Determines if the action is currently displayed.
    */
   visible: () => boolean;

   /**
    * Determines if the action is currently enabled.
    */
   enabled: () => boolean;

   /**
    * Action to be performed when the action is invoked.
    */
   action?: (sourceEvent: MouseEvent) => any;

   /**
    * URL to be opened when the action is clicked.
    */
   link?: () => string;

   /**
    * The target window in which the link URL should be opened.
    */
   target?: () => string;

   /**
    * Space-separated classes to apply to the context menu action.
    */
   classes?: () => string;

   /**
    * child action.
    */
   childAction?: () => AssemblyActionGroup[];
}
