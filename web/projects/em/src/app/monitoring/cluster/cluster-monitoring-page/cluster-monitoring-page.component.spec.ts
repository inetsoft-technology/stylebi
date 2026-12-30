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
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { MatSnackBar } from "@angular/material/snack-bar";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { BehaviorSubject, of as observableOf } from "rxjs";
import { AuthorizationService } from "../../../authorization/authorization.service";
import { PageHeaderService } from "../../../page-header/page-header.service";
import { MonitorLevelService } from "../../monitor-level.service";
import { MonitoringDataService } from "../../monitoring-data.service";
import { ReportClusterNodeModel } from "../cluster-monitoring-model/report-cluster-node-model";
import { ClusterMonitoringPageComponent } from "./cluster-monitoring-page.component";

describe("ClusterMonitoringPageComponent cluster TLS", () => {
   let fixture: ComponentFixture<ClusterMonitoringPageComponent>;
   let nodes: BehaviorSubject<ReportClusterNodeModel[]>;

   beforeEach(() => {
      nodes = new BehaviorSubject<ReportClusterNodeModel[]>([]);
      TestBed.configureTestingModule({
         imports: [ClusterMonitoringPageComponent, NoopAnimationsModule],
         providers: [
            provideHttpClient(),
            provideHttpClientTesting(),
            { provide: MatSnackBar, useValue: { open: vi.fn() } },
            { provide: PageHeaderService, useValue: {} },
            {
               provide: MonitorLevelService,
               useValue: { monitorLevel: () => observableOf(0), filterColumns: (cols: any[]) => cols }
            },
            {
               provide: AuthorizationService,
               useValue: {
                  getPermissions: () => observableOf({ permissions: { reportCluster: true } })
               }
            },
            { provide: MonitoringDataService, useValue: { connect: () => nodes } }
         ]
      });
      fixture = TestBed.createComponent(ClusterMonitoringPageComponent);
      TestBed.inject(HttpTestingController)
         .expectOne("../api/em/monitoring/cluster/cluster-enabled")
         .flush({ enabled: true, pauseEnabled: false });
   });

   function show(...models: ReportClusterNodeModel[]): void {
      nodes.next(models);
      fixture.detectChanges();
   }

   function warning(): Element {
      return fixture.nativeElement.querySelector("em-cluster-tls-warning");
   }

   function tlsCells(): string[] {
      return Array.from<Element>(fixture.nativeElement.querySelectorAll("td.mat-column-tls"))
         .map((cell) => cell.textContent.trim());
   }

   it("shows the state of each node and warns when a node runs without TLS", () => {
      show({ server: "node1", status: "Running", tls: "enabled" },
           { server: "node2", status: "Running", tls: "disabled" });

      expect(tlsCells()).toEqual(["_#(js:Enabled)", "_#(js:Disabled)"]);
      expect(warning().textContent).toContain("_#(em.cluster.tls.disabledWarning)");
   });

   it("does not warn when TLS is enabled", () => {
      show({ server: "node1", status: "Running", tls: "enabled" });

      expect(tlsCells()).toEqual(["_#(js:Enabled)"]);
      expect(warning()).toBeNull();
   });

   it("does not warn for a single node", () => {
      show({ server: "node1", status: "Running", tls: "notApplicable" });

      expect(tlsCells()).toEqual(["_#(js:em.cluster.tls.notApplicable)"]);
      expect(warning()).toBeNull();
   });

   it("leaves the state empty for a node that has not reported it", () => {
      show({ server: "node1", status: "Stopped", tls: null });

      expect(tlsCells()).toEqual([""]);
      expect(warning()).toBeNull();
   });
});
