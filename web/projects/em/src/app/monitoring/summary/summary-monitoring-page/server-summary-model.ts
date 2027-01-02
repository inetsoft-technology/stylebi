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
import { ClusterTlsStatus } from "../../cluster/cluster-monitoring-model/cluster-tls-status";
import { ReverseProxyModel } from "../summary-monitoring-view/reverse-proxy-model";
import { SummaryChartLegends } from "../summary-monitoring-view/summary-monitoring-chart-view/summary-chart-legend";
import { JvmModel } from "../summary-monitoring-view/jvm-model";

export interface ServerSummaryModel {
   versionNumber: string;
   buildNumber: string;
   currentNode: string;
   jvmModel?: JvmModel;
   reverseProxyModel?: ReverseProxyModel;
   legends: SummaryChartLegends;
   clusterTls?: ClusterTlsStatus;
}