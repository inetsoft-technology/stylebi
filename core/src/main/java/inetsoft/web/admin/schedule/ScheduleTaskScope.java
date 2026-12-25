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
package inetsoft.web.admin.schedule;

/**
 * Which tasks a save through {@link ScheduleTaskService} may change. The task is built and
 * validated the same way in every scope; only the tasks the caller may act on differ.
 */
public enum ScheduleTaskScope {
   /**
    * Every task the caller's permissions allow: their own, those of the users they administer and
    * those shared with their group. This is what the portal Schedule tab and the Enterprise
    * Manager do.
    */
   PERMITTED,

   /**
    * Only the caller's own tasks: a task of another owner, including one shared with the caller's
    * group, is refused, and the owner cannot be changed. Used by the AI plugin's non-admin
    * schedule endpoints.
    */
   OWN
}
