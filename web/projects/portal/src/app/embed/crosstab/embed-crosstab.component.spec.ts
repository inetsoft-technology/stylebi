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
import { EmbedTheme } from "../embed-theme";
import { TestUtils } from "../../common/test/test-utils";
import { EmbedAssemblyContextProviderFactory } from "../../vsobjects/context-provider.service";
import { AddVsObjectMode } from "../../vsobjects/command/add-vs-object-command";
import { VSCrosstabModel } from "../../vsobjects/model/vs-crosstab-model";
import { EmbedCrosstabComponent } from "./embed-crosstab.component";

/**
 * Regression coverage for the stylebi-side half of bug-75975: <inetsoft-crosstab> (like every
 * other embed element) never dispatched any DOM event a consumer could use to learn when it
 * actually finished rendering - a plain custom-element consumer had nothing but a fixed
 * client-side timeout to fall back on. A crosstab has no async per-tile image loading of its own
 * (its cells are plain DOM rendered synchronously from the model by Angular change detection),
 * so "rendered" here is just "the model this command carried has been applied and change
 * detection has run". Built off the prototype rather than through TestBed: EmbedCrosstabComponent
 * is an Angular Elements custom element wired to a websocket client, and standing all of that up
 * would test the DI setup instead of the dispatch - see embed-table.component.spec.ts for the
 * same pattern.
 */
describe("EmbedCrosstabComponent.dispatchLoaded", () => {
   let component: any;
   let host: HTMLElement;
   let crosstab: VSCrosstabModel;

   beforeEach(() => {
      crosstab = TestUtils.createMockVSCrosstabModel("Crosstab1");
      host = document.createElement("div");
      component = Object.create(EmbedCrosstabComponent.prototype);
      component.assemblyName = "Crosstab1";
      component.contextProvider = EmbedAssemblyContextProviderFactory();
      component.miniToolbarService = { hiddenFreeze: vi.fn(), hiddenUnfreeze: vi.fn() };
      component.cdRef = { detectChanges: vi.fn() };
      component.elementRef = { nativeElement: host };
      component.updateVSInfo = () => {};
   });

   it("dispatches a bubbling, composed 'loaded' CustomEvent on the host element", () => {
      const listener = vi.fn();
      host.addEventListener("loaded", listener);

      component.dispatchLoaded();

      expect(listener).toHaveBeenCalledTimes(1);
      const event: CustomEvent = listener.mock.calls[0][0];
      expect(event.bubbles).toBe(true);
      expect(event.composed).toBe(true);
   });

   it("dispatches 'loaded' after applying a fresh AddVSObjectCommand", () => {
      const listener = vi.fn();
      host.addEventListener("loaded", listener);

      component.processAddVSObjectCommand({
         name: "Crosstab1", mode: AddVsObjectMode.RUNTIME_MODE, model: crosstab, parent: null
      });

      expect(component.cdRef.detectChanges).toHaveBeenCalled();
      expect(listener).toHaveBeenCalledTimes(1);
   });

   it("dispatches 'loaded' after applying a RefreshVSObjectCommand", () => {
      const listener = vi.fn();
      host.addEventListener("loaded", listener);
      component.vsObject = crosstab;

      component.processRefreshVSObjectCommand({ info: crosstab });

      expect(component.cdRef.detectChanges).toHaveBeenCalled();
      expect(listener).toHaveBeenCalledTimes(1);
   });

   it("does not dispatch 'loaded' for a command addressed to a different assembly", () => {
      const listener = vi.fn();
      host.addEventListener("loaded", listener);

      component.processAddVSObjectCommand({
         name: "SomeOtherCrosstab", mode: AddVsObjectMode.RUNTIME_MODE, model: crosstab, parent: null
      });

      expect(listener).not.toHaveBeenCalled();
   });
});

/**
 * Bug #84538: the host page hides the assembly's own title through the hide-chart-title
 * attribute. It travels in a dedicated open-event field, never in the open parameters: any
 * parameter makes the server open the sheet in viewer mode.
 */
describe("EmbedCrosstabComponent hide-chart-title", () => {
   const openBodyFor = (hide?: string | boolean) => {
      const sendEvent = vi.fn();
      const component: any = Object.create(EmbedCrosstabComponent.prototype);
      component.assetId = "1^128^__NULL__^a";
      component.assemblyName = "Crosstab1";
      component.queryParams = {};
      component.appSize = { width: 540, height: 300 };
      component.setAppSize = () => {};
      component.viewsheetClient = { sendEvent };
      component._hideChartTitle = false;
      component.embedTheme = new EmbedTheme(); // field initializers do not run off the prototype

      if(hide !== undefined) {
         component.hideChartTitle = hide;
      }

      component.openViewsheet0();
      expect(sendEvent).toHaveBeenCalledTimes(1);
      return sendEvent.mock.calls[0][1];
   };

   it("asks the server to hide the title when the attribute is \"true\"", () => {
      for(const value of ["true", true]) {
         const event = openBodyFor(value);
         expect(event.embedHideChartTitle).toBe(true);
         expect(event.embed).toBe(true);
         expect(Object.keys(event.parameters ?? {}).length).toBe(0);
      }
   });

   it("keeps the title by default and for any other attribute value", () => {
      expect(openBodyFor().embedHideChartTitle).toBe(false);
      expect(openBodyFor("false").embedHideChartTitle).toBe(false);
      expect(openBodyFor(false).embedHideChartTitle).toBe(false);
   });
});
