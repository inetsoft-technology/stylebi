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

import { HttpClientTestingModule } from "@angular/common/http/testing";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { Router } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subject } from "rxjs";
import { AppInfoService } from "../../../../../../../shared/util/app-info.service";
import { LinkType } from "../../../../common/data/hyperlink-model";
import { TestUtils } from "../../../../common/test/test-utils";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { ViewDataService } from "../../../../viewer/services/view-data.service";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { ModelService } from "../../../../widget/services/model.service";
import { GaugeActions } from "../../../action/gauge-actions";
import { ContextProvider, ViewerContextProviderFactory } from "../../../context-provider.service";
import { ViewsheetInfo } from "../../../data/viewsheet-info";
import { RichTextService } from "../../../dialog/rich-text-dialog/rich-text.service";
import { VSGaugeModel } from "../../../model/output/vs-gauge-model";
import { ShowHyperlinkService } from "../../../show-hyperlink.service";
import { DataTipService } from "../../data-tip/data-tip.service";
import { PopComponentService } from "../../data-tip/pop-component.service";
import { VSGauge } from "./vs-gauge.component";

declare const window;

describe("VSGauge", () => {
   const createModel: () => VSGaugeModel = () => {
      return Object.assign({
         hyperlinks: [],
         locked: false,
         clickable: false
      }, TestUtils.createMockVSObjectModel("VSGauge", "Gauge1"));
   };

   let model: VSGaugeModel;
   let actions: GaugeActions;
   let viewsheetClient: any;
   let modalService: any;
   let dropdownService: any;
   let viewDataService: any;
   let contextProvider: any;
   let dataTipService: any;
   let popComponentService: any;
   let modelService: any;
   let router: any;
   let richTextService: any;

   beforeEach(() => {
      model = createModel();
      actions = new GaugeActions(model, ViewerContextProviderFactory(false));

      viewsheetClient = { sendEvent: vi.fn() };
      viewsheetClient.runtimeId = "Viewsheet1";
      modalService = { open: vi.fn() };
      dropdownService = { open: vi.fn() };
      contextProvider = {};
      viewDataService = {};
      dataTipService = { isDataTip: vi.fn(), isCurrentDataTip: vi.fn(), isDataTipVisible: vi.fn(), getVSObjectId: vi.fn(), isFrozen: vi.fn(), hideDataTip: vi.fn(), dataTipName: null, dataTipY: 0, dataTipX: 0, dataTipAlpha: 1, viewerOffset: {width: 0, height: 0}, scrolled: new Subject<void>() };
      popComponentService = { isPopComponent: vi.fn(), getPopComponent: vi.fn(), isCurrentPopComponent: vi.fn(), registerPopComponentChild: vi.fn(), clearPopViewerOffset: vi.fn(), getTriggerPopInfo: vi.fn(), getPopInfo: vi.fn(), getPopLocation: vi.fn(), popY: 0, popX: 0, popAlpha: 1, viewerOffset: {width: 0, height: 0}, componentRegistered: new Subject<{name: string, parent: string}>() };
      modelService = { sendModel: vi.fn() };
      router = {
         navigate: vi.fn(),
         events: new Subject<any>()
      };
      richTextService = {
         showAnnotationDialog: vi.fn()
      };

      TestBed.configureTestingModule({
         imports: [
            HttpClientTestingModule,
            VSGauge,
         ],
         
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            {provide: ViewsheetClientService, useValue: viewsheetClient},
            {provide: NgbModal, useValue: modalService},
            {provide: FixedDropdownService, useValue: dropdownService},
            {provide: ContextProvider, useValue: contextProvider},
            {provide: ViewDataService, useValue: viewDataService},
            {provide: DataTipService, useValue: dataTipService},
            {provide: PopComponentService, useValue: popComponentService},
            {provide: ModelService, useValue: modelService},
            { provide: Router, useValue: router },
            ShowHyperlinkService,
            { provide: RichTextService, useValue: RichTextService },
            AppInfoService
         ]
      });
      TestBed.compileComponents();
   });

   // Bug #17228
   it("should open hyperlink with self target in same window", () => {
      const oldOpen = window.open;

      try {
         model.hyperlinks = [{
            name: "Home",
            label: "Home",
            linkType: LinkType.WEB_LINK,
            link: "http://www.inetsoft.com",
            targetFrame: "",
            query: null,
            wsIdentifier: null,
            tooltip: null,
            bookmarkName: null,
            bookmarkUser: null,
            parameterValues: [],
            sendReportParameters: false,
            sendSelectionParameters: false,
            disablePrompting: false
         }];

         const fixture = TestBed.createComponent(VSGauge);
         fixture.componentInstance.actions = actions;
         fixture.componentInstance.model = model;
         fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
         fixture.detectChanges();

         window.open = vi.fn();

         const action = actions.clickAction;
         expect(action).toBeTruthy();
         expect(action.id()).toBe("gauge show-hyperlink");
         action.action(null);

         expect(window.open).toHaveBeenCalledWith("http://www.inetsoft.com/", "_self");
      }
      finally {
         window.open = oldOpen;
      }
   });

   // Bug #17228
   it("should open hyperlink with non-self target in new window", () => {
      const oldOpen = window.open;

      try {
         model.hyperlinks = [{
            name: "Home",
            label: "Home",
            linkType: LinkType.WEB_LINK,
            link: "http://www.inetsoft.com",
            targetFrame: "inetsoft",
            query: null,
            wsIdentifier: null,
            tooltip: null,
            bookmarkName: null,
            bookmarkUser: null,
            parameterValues: [],
            sendReportParameters: false,
            sendSelectionParameters: false,
            disablePrompting: false
         }];

         const fixture = TestBed.createComponent(VSGauge);
         fixture.componentInstance.actions = actions;
         fixture.componentInstance.model = model;
         fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
         fixture.detectChanges();

         window.open = vi.fn();

         const action = actions.clickAction;
         expect(action).toBeTruthy();
         expect(action.id()).toBe("gauge show-hyperlink");
         action.action(null);

         expect(window.open).toHaveBeenCalledWith("http://www.inetsoft.com/", "inetsoft");
      }
      finally {
         window.open = oldOpen;
      }
   });

   // Bug #10675 make sure gauge img updates in viewer
   // Bug #17315 gauge not disappearing when used as a data tip
   it("should have different src url when model changes", () => {
      let fixture = TestBed.createComponent(VSGauge);
      fixture.componentInstance.model = createModel();
      fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
      const src1 = fixture.componentInstance.getSrc();
      fixture.detectChanges();
      const newModel = createModel();
      newModel.genTime += 3;
      fixture.componentInstance.model = newModel;
      const src2 = fixture.componentInstance.getSrc();
      expect(src1).not.toEqual(src2);
   });

   // Bug #20250 should apply data tip alpha
   it("should apply correct alpha on gauge", () => { // broken test
      model.objectFormat.alpha = 0.3;
      const fixture = TestBed.createComponent(VSGauge);
      fixture.componentInstance.model = model;
      fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
      dataTipService.isDataTip.mockImplementation(() => true);
      contextProvider.preview = true;
      fixture.detectChanges();

      let gauge = fixture.nativeElement.querySelector("img.vs-gauge__image");
      expect(gauge.style["opacity"]).toBe("0.3");
   });

   // Regression coverage for the stylebi-side half of bug-75975: a consumer embedding
   // <inetsoft-gauge> as a plain custom element (e.g. wiz) had no DOM event to learn when the
   // gauge's underlying <img> (see getSrc()) actually finished loading, only a fixed client-side
   // timeout. AbstractImageComponent.onLoad is the new @Output that makes loaded()'s existing
   // "image settled" signal (already driving this component's own `loading` state) observable
   // from outside.
   it("emits onLoad with the load outcome when the underlying image finishes loading", () => {
      let fixture = TestBed.createComponent(VSGauge);
      fixture.componentInstance.model = model;
      fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
      fixture.detectChanges();

      let successSpy = vi.fn();
      let failureSpy = vi.fn();
      fixture.componentInstance.onLoad.subscribe((success: boolean) => {
         (success ? successSpy : failureSpy)(success);
      });

      fixture.componentInstance.loaded(true);
      expect(successSpy).toHaveBeenCalledWith(true);
      expect(fixture.componentInstance.loading).toBe(false);

      fixture.componentInstance.loaded(false);
      expect(failureSpy).toHaveBeenCalledWith(false);
   });

   it("should use the model summary as the image alternative text", () => {
      model.summary = "Gauge1: 62 [0, 100]";
      const fixture = TestBed.createComponent(VSGauge);
      fixture.componentInstance.model = model;
      fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
      fixture.detectChanges();

      const gauge = fixture.nativeElement.querySelector("img.vs-gauge__image");
      expect(gauge.getAttribute("alt")).toBe("Gauge1: 62 [0, 100]");
   });

   it("should fall back to the object type and name when the model has no summary", () => {
      const fixture = TestBed.createComponent(VSGauge);
      fixture.componentInstance.model = model;
      fixture.componentInstance.vsInfo = new ViewsheetInfo([], "/link/");
      fixture.detectChanges();

      const gauge = fixture.nativeElement.querySelector("img.vs-gauge__image");
      expect(gauge.getAttribute("alt")).toBe(model.objectType + " " + model.absoluteName);
   });
});
