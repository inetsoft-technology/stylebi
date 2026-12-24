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
import { ViewsheetCommand } from "../../common/viewsheet-client/index";

/**
 * Command used to notify the client of the runtime identifier of the viewsheet instance.
 */
export interface SetRuntimeIdCommand extends ViewsheetCommand {
   /**
    * The runtime identifier of the viewsheet instance.
    */
   runtimeId: string;

   /**
    * The viewsheet permissions.
    */
   permissions: string[];

   /**
    * True when the host's theme was asked for but not applied because no assembly of the
    * dashboard carries a modern look.
    */
   themeIgnoredClassic?: boolean;
}