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
export interface QueryNode {
   description: string;
   tooltip: string;
   iconPath: string;
   name: string;
   nodes: QueryNode[];
   relation: string;
   sql: boolean;
   /** "database" or "memory", not set if neither is known to be true */
   location?: "database" | "memory";
   stepType?: string;
   kind?: string;
   sqlText?: string;
   parameters?: string;
   notes?: string[];
   operations?: string[];
   summary?: string;
   /** why the step is not merged, only set if a specific reason is known */
   reason?: string;
   suggestion?: string;
   /** the condition of a join written with column names, one line for each comparison */
   joinCondition?: string[];
}