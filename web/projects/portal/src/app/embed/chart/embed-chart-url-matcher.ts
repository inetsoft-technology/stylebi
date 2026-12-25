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
import { UrlMatchResult, UrlSegment } from "@angular/router";
import { createEmbedUrlMatcher } from "../embed-url-matcher";

// Split out of embed-chart.routes.ts so embed-chart.component.ts (which needs the matcher to parse
// its `url` input) and embed-chart.routes.ts don't import each other.
// The url grammar is the same as the other embed assemblies', runtime/<runtimeId>/<assemblyName> included.
export function EMBED_CHART_URL_MATCHER(url: UrlSegment[]): UrlMatchResult {
   return createEmbedUrlMatcher(url);
}
