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

/** Whether a running server uses TLS for cluster traffic; null if the server has not reported it. */
export type ClusterTlsStatus = "enabled" | "disabled" | "notApplicable";

export function getClusterTlsLabel(status: ClusterTlsStatus | null | undefined): string {
   switch(status) {
   case "enabled":
      return "_#(js:Enabled)";
   case "disabled":
      return "_#(js:Disabled)";
   case "notApplicable":
      return "_#(js:em.cluster.tls.notApplicable)";
   default:
      return "";
   }
}
