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
 * The scrollTop that shows a whole object with the least scrolling, or null when the object is
 * already fully visible. An object that does not fit in the view is aligned by its top.
 */
export function revealScrollTop(top: number, bottom: number, scrollTop: number,
                                clientHeight: number, margin: number = 10): number | null
{
   if(top < scrollTop || bottom - top + 2 * margin > clientHeight) {
      return Math.max(0, top - margin);
   }

   if(bottom + margin > scrollTop + clientHeight) {
      return bottom + margin - clientHeight;
   }

   return null;
}
