/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
import { Provider } from "@angular/core";
import { CodemirrorService } from "../../../../../shared/util/codemirror/codemirror.service";
import { DefaultCodemirrorService } from "../../../../../shared/util/codemirror/default-codemirror.service";

// The viewer element is bootstrapped with createApplication() and a hand-kept provider list, so
// without this the root-provided no-op CodemirrorService is injected and the script pane /
// Formula Editor fails with a null CodeMirror instance (Bug #84292). Kept out of
// embedElementConfig so the "elements" bundle does not pull CodeMirror in.
export const EMBED_VIEWER_CODEMIRROR_PROVIDERS: Provider[] = [
   { provide: CodemirrorService, useClass: DefaultCodemirrorService }
];
