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

import { TestUtils } from "../../../common/test/test-utils";
import { VSTextModel } from "../../../vsobjects/model/output/vs-text-model";
import { VSGroupContainerModel } from "../../../vsobjects/model/vs-group-container-model";
import { Viewsheet } from "../../data/vs/viewsheet";
import { ComposerObjectService } from "./composer-object.service";

describe("AssemblyContextMenuItems tests", () => {
   let composerObjectService: ComposerObjectService;

   beforeEach(() => {
      let modelService: any = { getModel: vi.fn() };
      let modalService: any = { open: vi.fn() };
      let trapService: any = { checkTrap: vi.fn() };
      let eventQueueService: any = { addMoveEvent: vi.fn() };
      let uiContextService: any = {
         isVS: vi.fn(),
         isAdhoc: vi.fn(),
         getDefaultTab: vi.fn(),
         setDefaultTab: vi.fn(),
         objectAdded: vi.fn()
      };
      let lineAnchorService: any = {};
      let debounceService: any = {
         debounce: vi.fn((key, fn, delay, args, reducer) => fn(...args))
      };
      let zone: any = {};

      composerObjectService = new ComposerObjectService(modelService, modalService,
         trapService, eventQueueService, uiContextService, lineAnchorService, debounceService, zone);
   });

   // Bug #16276 dont compare to child objects zindex when enabling layer movement
   it("should not have layer movement enabled on container assembly", () => {
      let vs: Viewsheet = new Viewsheet();
      let text1: VSTextModel = Object.assign({
         text: "foo",
         shadow: false,
         autoSize: false,
         url: false,
         hyperlinks: [],
         presenter: false,
         clickable: false
      }, TestUtils.createMockVSObjectModel("VSText", "Text1"));
      let text2: VSTextModel = Object.assign({
         text: "bar",
         shadow: false,
         autoSize: false,
         url: false,
         hyperlinks: [],
         presenter: false,
         clickable: false
      }, TestUtils.createMockVSObjectModel("VSText", "Text2"));
      let group1: VSGroupContainerModel = Object.assign({
         noImageFlag: false,
         animateGif: false,
         imageAlpha: null
      }, TestUtils.createMockVSGroupContainerModel("GroupContainer1"));

      text1.objectFormat.zIndex = 1;
      text2.objectFormat.zIndex = 3;
      text1.container = group1.absoluteName;
      text2.container = group1.absoluteName;
      group1.objectFormat.zIndex = 2;
      vs.vsObjects = [text1, text2, group1];

      composerObjectService.updateLayerMovement(vs, group1);
      expect(group1.objectFormat.bringToFrontEnabled).toBeFalsy();
      expect(group1.objectFormat.sendToBackEnabled).toBeFalsy();
   });

   describe("a KPI card", () => {
      const add = (dragName: string): any => {
         const vs: any = new Viewsheet();
         vs.socketConnection = { sendEvent: vi.fn() };
         composerObjectService.addNewObject(vs, dragName, 80, 100, null);
         expect(vs.socketConnection.sendEvent).toHaveBeenCalledTimes(1);
         const [uri, event] = vs.socketConnection.sendEvent.mock.calls[0];
         expect(uri).toBe("/events/composer/viewsheet/objects/addNew");
         return JSON.parse(JSON.stringify(event));
      };

      it("should be added as a text in card mode", () => {
         expect(add("dragkpicard")).toMatchObject(
            { type: 111, xOffset: 80, yOffset: 100, kpiCard: true });
         expect(composerObjectService.getObjectDefaultSize("dragkpicard"))
            .toMatchObject({ width: 280, height: 100 });
      });

      it("should leave the event of a plain text as it was", () => {
         const event = add("dragtext");
         expect(event.type).toBe(111);
         expect(event).not.toHaveProperty("kpiCard");
      });
   });

   describe("reveal of a clicked-in object", () => {
      const vsWithSocket = () => {
         const vs: any = new Viewsheet();
         vs.id = "vs1";
         vs.socketConnection = { sendEvent: vi.fn() };
         return vs as Viewsheet;
      };

      it("should hand out a requested reveal once", () => {
         const vs = vsWithSocket();
         composerObjectService.revealNextAddedObject(vs);

         expect(composerObjectService.consumeRevealRequest(vs)).toBe(true);
         expect(composerObjectService.consumeRevealRequest(vs)).toBe(false);
      });

      it("should not reveal when nothing was requested", () => {
         expect(composerObjectService.consumeRevealRequest(vsWithSocket())).toBe(false);
      });

      it("should drop a request that an unrelated add follows", () => {
         const vs = vsWithSocket();
         composerObjectService.revealNextAddedObject(vs);
         composerObjectService.addNewObject(vs, "dragchart", 10, 10, null);

         expect(composerObjectService.consumeRevealRequest(vs)).toBe(false);
      });

      it("should keep a request made after its own add", () => {
         const vs = vsWithSocket();
         composerObjectService.addNewObject(vs, "dragchart", 10, 10, null);
         composerObjectService.revealNextAddedObject(vs);

         expect(composerObjectService.consumeRevealRequest(vs)).toBe(true);
      });
   });
});
