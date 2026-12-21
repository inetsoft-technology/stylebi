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
import {
   ApplicationRef,
   NO_ERRORS_SCHEMA,
   provideZonelessChangeDetection
} from "@angular/core";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { BehaviorSubject, NEVER, Subject } from "rxjs";
import { TestUtils } from "../common/test/test-utils";
import { ViewsheetClientService } from "../common/viewsheet-client";
import { WizAvailabilityService } from "../composer/gui/wiz/services/wiz-availability.service";
import { AddVsObjectMode } from "../vsobjects/command/add-vs-object-command";
import { EmbedAssemblyContextProviderFactory } from "../vsobjects/context-provider.service";
import { VSObjectModel } from "../vsobjects/model/vs-object-model";
import { EmbedChartComponent } from "./chart/embed-chart.component";
import { EMBED_CHART_ROUTE_PROVIDERS } from "./chart/embed-chart.route-providers";
import { EmbedCrosstabComponent } from "./crosstab/embed-crosstab.component";
import { embedElementConfig } from "./embed-element.config";
import { EmbedTableComponent } from "./table/embed-table.component";

declare const window: any;

/**
 * The "Show Enlarged / Actual Size" toolbar toggle of the chart, crosstab and table elements (wiz
 * migration E84). It is shown on a server with the wiz service, which says so in the viewsheet
 * info, or to a page that set wizMaximized. The viewsheet info is needed because wiz sets
 * wizMaximized only when its maximized state changes, and replaces the element when the chart
 * or the runtime changes, so a new element does not get it. A community server never says so,
 * so there an embed that never gets wizMaximized has no toggle, as without the wiz client.
 *
 * Built off the prototype, as embed-crosstab.component.spec.ts is, to drive the command handlers
 * the server calls; the last group checks the component gets the service from its injector.
 */
const ELEMENTS: {
   name: string, type: any, actionId: string, model: (name: string) => VSObjectModel
}[] = [
   {
      name: "chart", type: EmbedChartComponent, actionId: "chart wiz-fullscreen",
      model: (name) => TestUtils.createMockVSChartModel(name)
   },
   {
      name: "crosstab", type: EmbedCrosstabComponent, actionId: "crosstab wiz-fullscreen",
      model: (name) => TestUtils.createMockVSCrosstabModel(name)
   },
   {
      name: "table", type: EmbedTableComponent, actionId: "table wiz-fullscreen",
      model: (name) => TestUtils.createMockVSTableModel(name)
   }
];

describe.each(ELEMENTS)("Embed $name wiz fullscreen toggle", ({ type, actionId, model }) => {
   let component: any;

   const viewsheetInfo = (properties: object = {}) =>
      component.processSetViewsheetInfoCommand({ linkUri: "http://host/", info: {}, ...properties });
   const addObject = () => component.processAddVSObjectCommand({
      name: "Object1", mode: AddVsObjectMode.RUNTIME_MODE, model: model("Object1"), parent: null
   });
   const toggle = () => TestUtils.findAction(component.vsObjectActions.toolbarActions, actionId);

   beforeEach(() => {
      component = Object.create(type.prototype);
      component.assemblyName = "Object1";
      component.contextProvider = EmbedAssemblyContextProviderFactory();
      component.miniToolbarService = { hiddenFreeze: vi.fn(), hiddenUnfreeze: vi.fn() };
      component.cdRef = { detectChanges: vi.fn() };
      component.elementRef = { nativeElement: document.createElement("div") };
      component.updateVSInfo = () => {};
      component.wizAvailability = new WizAvailabilityService();
   });

   it("is shown on a server with the wiz service though the page never set wizMaximized", () => {
      viewsheetInfo({ wizAvailable: true });
      addObject();

      expect(toggle().visible()).toBeTruthy();
      expect(toggle().label()).toBe("_#(js:Show Enlarged)");
   });

   it("is shown once the viewsheet info says so after the object was added", () => {
      addObject();
      expect(toggle().visible()).toBeFalsy();

      viewsheetInfo({ wizAvailable: true });
      expect(toggle().visible()).toBeTruthy();
   });

   it("is not shown on a community server to a page that never set wizMaximized", () => {
      viewsheetInfo();
      addObject();

      expect(component.wizAvailability.available).toBe(false);
      expect(toggle().visible()).toBeFalsy();
   });

   it("is shown to a page that set wizMaximized on a community server", () => {
      component.wizMaximized = true;
      viewsheetInfo();
      addObject();

      expect(toggle().visible()).toBeTruthy();
      expect(toggle().label()).toBe("_#(js:Show Actual Size)");
   });
});

describe("EmbedChartComponent wiz availability", () => {
   beforeEach(() => {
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
      TestBed.overrideComponent(EmbedChartComponent, {
         set: {
            imports: [],
            schemas: [NO_ERRORS_SCHEMA],
            providers: [{ provide: ViewsheetClientService, useValue: viewsheetClient }]
         }
      });
   });

   afterEach(() => {
      delete window.inetsoftConnected;
   });

   it("reads the property from the viewsheet info into the page's service", () => {
      const fixture = TestBed.createComponent(EmbedChartComponent);
      fixture.componentRef.setInput("url", "global/folder/chart/Chart1");
      TestBed.inject(ApplicationRef).attachView(fixture.componentRef.hostView);
      fixture.detectChanges();
      const component: any = fixture.componentInstance;

      expect(component.isWizFullscreenAvailable()).toBe(false);
      component.processSetViewsheetInfoCommand(
         { linkUri: "http://host/", info: {}, wizAvailable: true });

      expect(TestBed.inject(WizAvailabilityService).available).toBe(true);
      expect(component.isWizFullscreenAvailable()).toBe(true);
      fixture.destroy();
   });
});
