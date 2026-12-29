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
import { ApplicationRef, NO_ERRORS_SCHEMA, provideZonelessChangeDetection } from "@angular/core";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { BehaviorSubject, NEVER, Subject } from "rxjs";
import { VSObjectType } from "../common/data/vs-object-type";
import { TestUtils } from "../common/test/test-utils";
import { ViewsheetClientService } from "../common/viewsheet-client";
import { AddVsObjectMode } from "../vsobjects/command/add-vs-object-command";
import { VSObjectModel } from "../vsobjects/model/vs-object-model";
import { EmbedChartComponent } from "./chart/embed-chart.component";
import { EMBED_CHART_ROUTE_PROVIDERS } from "./chart/embed-chart.route-providers";
import { EmbedCrosstabComponent } from "./crosstab/embed-crosstab.component";
import { embedElementConfig } from "./embed-element.config";
import { EmbedTableComponent } from "./table/embed-table.component";

declare const window: any;

/**
 * Bug #85794: an element pointed at an assembly of a kind it cannot draw shows its error display,
 * instead of a blank box whose mini toolbar leads to an exception out of the wizMaximized setter.
 */
const ELEMENTS: {
   name: string, type: any, child: string, error: string, draws: VSObjectType[]
}[] = [
   {
      name: "chart", type: EmbedChartComponent, child: "vs-chart",
      error: "_#(Failed to generate graph)", draws: ["VSChart"]
   },
   {
      name: "table", type: EmbedTableComponent, child: "vs-table",
      error: "_#(Failed to generate table)", draws: ["VSTable", "VSCrosstab"]
   },
   {
      name: "crosstab", type: EmbedCrosstabComponent, child: "vs-crosstab",
      error: "_#(Failed to generate crosstab)", draws: ["VSCrosstab", "VSTable", "VSCalcTable"]
   }
];

const MODEL_TYPES: VSObjectType[] =
   ["VSChart", "VSTable", "VSCrosstab", "VSCalcTable", "VSText", "VSGauge"];

function model(objectType: VSObjectType): VSObjectModel {
   const base = objectType === "VSChart" ? TestUtils.createMockVSChartModel("Object1")
      : TestUtils.createMockVSTableModel("Object1");
   return Object.assign(base, { objectType });
}

describe.each(ELEMENTS)("Embed $name element and the assembly kind", ({ type, child, error, draws }) => {
   let fixture: ComponentFixture<any>;
   let component: any;
   let loaded: ReturnType<typeof vi.fn>;

   const query = (selector: string) => fixture.nativeElement.querySelector(selector);
   const add = (objectType: VSObjectType) => component.processAddVSObjectCommand({
      name: "Object1", mode: AddVsObjectMode.RUNTIME_MODE, model: model(objectType), parent: null
   });
   const refresh = (objectType: VSObjectType) =>
      component.processRefreshVSObjectCommand({ info: model(objectType) });

   beforeEach(() => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      window.inetsoftConnected = new BehaviorSubject<boolean>(true);
      const viewsheetClient = {
         commands: new Subject<any>(),
         onHeartbeat: NEVER,
         connectionError: () => NEVER,
         whenConnected: () => NEVER,
         connect: () => {},
         sendEvent: () => {},
         beforeDestroy: null
      };

      TestBed.configureTestingModule({
         providers: [
            provideZonelessChangeDetection(),
            ...embedElementConfig.providers,
            provideRouter([]),
            ...EMBED_CHART_ROUTE_PROVIDERS,
            provideHttpClientTesting()
         ]
      });
      TestBed.overrideComponent(type, { set: { imports: [], schemas: [NO_ERRORS_SCHEMA] } });
      // swaps the real client out of the component's own providers
      TestBed.overrideComponent(type, {
         remove: { providers: [ViewsheetClientService] },
         add: { providers: [{ provide: ViewsheetClientService, useValue: viewsheetClient }] }
      });

      fixture = TestBed.createComponent(type);
      fixture.componentRef.setInput("url", "global/folder/sheet/Object1");
      TestBed.inject(ApplicationRef).attachView(fixture.componentRef.hostView);
      fixture.detectChanges();
      component = fixture.componentInstance;
      component.runtimeId = "runtime1";
      loaded = vi.fn();
      fixture.nativeElement.addEventListener("loaded", loaded);
   });

   afterEach(() => {
      fixture.destroy();
      delete window.inetsoftConnected;
      vi.restoreAllMocks();
   });

   it.each(draws)("draws a %s model", (objectType) => {
      add(objectType);
      refresh(objectType);

      expect(query(child)).not.toBeNull();
      expect(query("mini-toolbar")).not.toBeNull();
      expect(query(".error-label")).toBeNull();
   });

   describe.each(MODEL_TYPES.filter(t => !draws.includes(t)))("given a %s model", (objectType) => {
      it.each([["added", add], ["refreshed", refresh]])(
         "shows the error display when it is %s", (_, send) =>
      {
         send(objectType);

         expect(query(".error-label").textContent.trim()).toBe(error);
         expect(query(child)).toBeNull();
         expect(query("mini-toolbar")).toBeNull();
         expect(component.vsObject).toBeFalsy();
         expect(loaded).not.toHaveBeenCalled();
         expect(() => component.wizMaximized = true).not.toThrow();
      });
   });

   it("draws a model it can draw that replaces one it could not", () => {
      add("VSText");
      refresh(draws[0]);

      expect(query(child)).not.toBeNull();
      expect(query(".error-label")).toBeNull();
   });
});
