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
 * Makes the schedule text of a task readable in the task list (Bug #85261).
 *
 * The server sends the conditions as "TimeCondition: every day at 01:30, CompletionCondition:
 * INETSOFT_SYSTEM:__asset file backup__". The type prefix of each condition is dropped, and the
 * internal name of a system task is shown as its label.
 */
export function formatScheduleLabel(schedule: string): string {
   if(!schedule) {
      return "";
   }

   return schedule
      .split(", ")
      .map(part => part.replace(/^[^:,]{1,40}:\s+/, ""))
      .join(", ")
      .replace(/INETSOFT_SYSTEM:/g, "")
      .replace(/__([^_]+(?:_[^_]+)*)__/g, "$1");
}
