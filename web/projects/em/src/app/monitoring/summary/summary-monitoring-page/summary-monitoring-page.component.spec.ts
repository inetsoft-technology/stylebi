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
import { HttpClient } from "@angular/common/http";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { MatDialog } from "@angular/material/dialog";
import { Router } from "@angular/router";
import { of as observableOf } from "rxjs";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { AuthorizationService } from "../../../authorization/authorization.service";
import { PageHeaderService } from "../../../page-header/page-header.service";
import { ClusterTlsStatus } from "../../cluster/cluster-monitoring-model/cluster-tls-status";
import { ClusterNodesService } from "../../cluster/cluster-nodes.service";
import { ClusterTlsWarningComponent } from "../../cluster/cluster-tls-warning/cluster-tls-warning.component";
import { MonitoringDataService } from "../../monitoring-data.service";
import { SummaryMonitoringPageComponent } from "./summary-monitoring-page.component";
import { ServerModel } from "../summary-monitoring-view/server-model";

describe("SummaryMonitoringPageComponent", () => {
   let component: SummaryMonitoringPageComponent;
   let monitoringDataService: { cluster: string };

   beforeEach(() => {
      monitoringDataService = { cluster: "" };

      component = new SummaryMonitoringPageComponent(
         null, null, null, monitoringDataService as any, null, null, null, null, null, null);

      component.serverModel = <ServerModel> {
         serverUpTimeMap: {},
         serverDateTimeMap: {
            "node1": "10:00:00 AM",
            "node2": "3:00:00 PM",
            "local": "12:00:00 PM"
         },
         schedulerUpTimeMap: {},
         timestamp: Date.now(),
         isCloud: false,
         externalStoragePath: ""
      };
   });

   it("should read the local server time when clustering is disabled", () => {
      component.clusterNodes = [];

      expect(component.serverTime).toBe("12:00:00 PM");
   });

   it("should read the selected node's server time when clustering is enabled", () => {
      component.clusterNodes = ["node1", "node2"];

      component.selectedClusterNode = "node1";
      expect(component.serverTime).toBe("10:00:00 AM");

      component.selectedClusterNode = "node2";
      expect(component.serverTime).toBe("3:00:00 PM");
   });
});

describe("SummaryMonitoringPageComponent cluster TLS", () => {
   function render(clusterTls: ClusterTlsStatus): HTMLElement {
      const http = {
         get: vi.fn((url: string) => observableOf(url.includes("/server/summary") ?
            { versionNumber: "1", buildNumber: "2", currentNode: null, legends: {}, clusterTls } :
            { enable: false }))
      };
      const serverModel = {
         serverUpTimeMap: {}, serverDateTimeMap: {}, schedulerUpTimeMap: {}, timestamp: 0,
         isCloud: false, externalStoragePath: ""
      };

      TestBed.configureTestingModule({
         imports: [SummaryMonitoringPageComponent],
         providers: [
            { provide: HttpClient, useValue: http },
            { provide: PageHeaderService, useValue: {} },
            { provide: DownloadService, useValue: {} },
            { provide: Router, useValue: {} },
            { provide: MatDialog, useValue: {} },
            { provide: AppInfoService, useValue: { isEnterprise: () => observableOf(false) } },
            { provide: ClusterNodesService, useValue: { getClusterNodes: () => observableOf([]) } },
            {
               provide: AuthorizationService,
               useValue: { getPermissions: () => observableOf({ permissions: {} }) }
            },
            {
               provide: MonitoringDataService,
               useValue: { cluster: "", connect: () => observableOf(serverModel) }
            }
         ]
      }).overrideComponent(SummaryMonitoringPageComponent, {
         set: { imports: [ClusterTlsWarningComponent], schemas: [NO_ERRORS_SCHEMA] }
      });

      const fixture = TestBed.createComponent(SummaryMonitoringPageComponent);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   it.each<[ClusterTlsStatus, string, boolean]>([
      ["enabled", "_#(js:Enabled)", false],
      ["disabled", "_#(js:Disabled)", true],
      ["notApplicable", "_#(js:em.cluster.tls.notApplicable)", false]
   ])("shows the state %s", (status, label, warned) => {
      const element = render(status);

      expect(element.querySelector(".cluster-tls").textContent).toBe(label);
      expect(!!element.querySelector("em-cluster-tls-warning")).toBe(warned);
   });

   it("shows nothing when the state is not known", () => {
      const element = render(null);

      expect(element.querySelector(".cluster-tls")).toBeNull();
      expect(element.querySelector("em-cluster-tls-warning")).toBeNull();
   });
});
