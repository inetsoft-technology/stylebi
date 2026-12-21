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
export interface ToolbarAction {
   label: string;
   iconClass: string;
   buttonClass: string;
   enabled: () => boolean;
   visible: () => boolean;
   action: () => any;
   tooltip?: () => string;
   // Bug #84707: icon-only in a toolbar-group that has iconOnly on; false opts the action out
   iconOnly?: boolean;
   // Bug #84707: actions of a non-menu group with a different section get a divider between them
   section?: string;
}

