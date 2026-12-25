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

import { HttpErrorResponse } from "@angular/common/http";
import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { MatButtonModule } from "@angular/material/button";
import { MatCardModule } from "@angular/material/card";
import { MatCheckboxModule } from "@angular/material/checkbox";
import { MatDialogModule } from "@angular/material/dialog";
import { MatFormFieldModule } from "@angular/material/form-field";
import { MatIconModule } from "@angular/material/icon";
import { MatInputModule } from "@angular/material/input";
import { MatPaginatorModule } from "@angular/material/paginator";
import { MatSelectModule } from "@angular/material/select";
import { MatSortModule } from "@angular/material/sort";
import { MatTableModule } from "@angular/material/table";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { RouterModule } from "@angular/router";
import { Subject } from "rxjs";
import { SsoHeartbeatService } from "../../../../../../../shared/sso/sso-heartbeat.service";
import { ErrorHandlerService } from "../../../../common/util/error/error-handler.service";
import { EditorPanelComponent } from "../../../../common/util/editor-panel/editor-panel.component";
import { LoadingSpinnerComponent } from "../../../../common/util/loading-spinner/loading-spinner.component";
import { MessageDialog } from "../../../../common/util/message-dialog";
import { TableView } from "../../../../common/util/table/table-view.component";
import { MVChangeService } from "./mv-change.service";
import { MvManagementViewComponent } from "./mv-management-view.component";

describe("MvManagementViewComponent", () => {
   let component: MvManagementViewComponent;
   let fixture: ComponentFixture<MvManagementViewComponent>;
   let ssoHeartbeatService: any;
   let changes = new Subject<void>();

   beforeEach(waitForAsync(() => {
      ssoHeartbeatService = { heartbeat: vi.fn() };
      const changeService = {
        mvChanged: changes.asObservable()
      };

      TestBed.configureTestingModule({
         imports: [
            NoopAnimationsModule,
            FormsModule,
            HttpClientTestingModule,
            RouterModule.forRoot([]),
            LoadingSpinnerComponent,
            MatButtonModule,
            MatCardModule,
            MatCheckboxModule,
            MatDialogModule,
            MatFormFieldModule,
            MatIconModule,
            MatInputModule,
            MatPaginatorModule,
            MatSelectModule,
            MatSortModule,
            MatTableModule,
            MessageDialog,
            ReactiveFormsModule,
            TableView,
            EditorPanelComponent,
            MvManagementViewComponent],
         providers: [
            { provide: SsoHeartbeatService, useValue: ssoHeartbeatService }
         ],
         schemas: [
            NO_ERRORS_SCHEMA
         ]
      })
       .overrideComponent(MvManagementViewComponent, {
          set: {
             providers: [
                { provide: MVChangeService, useValue: changeService },
             ]
          }
      })
       .compileComponents();
   }));

   beforeEach(() => {
      fixture = TestBed.createComponent(MvManagementViewComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
   });

   it("should create", () => {
      expect(component).toBeTruthy();
   });

   it("should show the server error and refresh the list when update fails", () => {
      const http = TestBed.inject(HttpTestingController);
      const errorService = TestBed.inject(ErrorHandlerService);
      const showDialog = vi.spyOn(errorService, "showDialog").mockImplementation(() => null);
      const refresh = vi.spyOn(component, "refreshMVList").mockImplementation(() => {});

      vi.useFakeTimers();

      try {
         component.apply();
         vi.advanceTimersByTime(0);
      }
      finally {
         vi.useRealTimers();
      }

      expect(component.loading).toBe(true);

      const req = http.expectOne(r => r.url.includes("materialized-view/update"));
      req.flush({message: "source is gone"}, {status: 500, statusText: "Server Error"});

      expect(component.loading).toBe(false);
      expect(refresh).toHaveBeenCalled();
      expect(showDialog).toHaveBeenCalledTimes(1);
      const error = showDialog.mock.calls[0][0] as HttpErrorResponse;
      expect(error.error.message).toBe("source is gone");
   });
});
