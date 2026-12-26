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
import { ViewsheetCommand } from "../../common/viewsheet-client";

/**
 * Sent by the server when a Date field selection was clamped to Min/Max or its two ends were
 * swapped; {@code message} is the localized text for the message line.
 */
export interface CalendarSelectionResultCommand extends ViewsheetCommand {
   assemblyName: string;
   swapped: boolean;
   beginLimitedTo: string;
   endLimitedTo: string;
   message: string;
}
