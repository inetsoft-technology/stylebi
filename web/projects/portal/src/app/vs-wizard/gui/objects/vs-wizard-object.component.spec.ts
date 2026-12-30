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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { waitForAsync, ComponentFixture, TestBed } from "@angular/core/testing";
import { of as observableOf } from "rxjs";
import { InteractService } from "../../../widget/interact/interact.service";
import { VsWizardObjectComponent } from "./vs-wizard-object.component";

describe("VsWizardObjectComponent", () => {
  let component: VsWizardObjectComponent;
  let fixture: ComponentFixture<VsWizardObjectComponent>;

  beforeEach(waitForAsync(() => {
    TestBed.configureTestingModule({
      imports: [
         VsWizardObjectComponent
      ],
      providers: [
        { provide: InteractService, useValue: { addInteractable: vi.fn(), removeInteractable: vi.fn(), notify: vi.fn() } }
      ],
      schemas: [
         NO_ERRORS_SCHEMA
      ]
    }).compileComponents();
  }));

  beforeEach(() => {
    fixture = TestBed.createComponent(VsWizardObjectComponent);
    component = fixture.componentInstance;
    component.viewsheet = <any> {
      focusedAssemblies: observableOf([]),
      isAssemblyFocused: vi.fn(() => false)
    };
    component.vsObject = <any> {
      objectType: "",
      objectFormat: {}
    };
    fixture.detectChanges();
  });

  it("should create", () => {
    expect(component).toBeTruthy();
  });

  it("should not offer Edit for a KPI card", () => {
    const edit = component.miniToolbarActions[0].actions[0];
    component.vsObject = <any> { objectType: "VSText", objectFormat: {} };
    expect(edit.visible()).toBe(true);

    component.vsObject = <any> { objectType: "VSText", objectFormat: {}, kpiCard: true };
    expect(edit.visible()).toBe(false);
    expect(component.miniToolbarActions[0].actions[1].visible()).toBe(true);
  });
});
