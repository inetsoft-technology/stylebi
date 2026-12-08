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
import { NgZone } from "@angular/core";
import { of, Subject } from "rxjs";
import { HyperlinkModel, LinkType } from "../common/data/hyperlink-model";
import { ComponentTool } from "../common/util/component-tool";
import { ShowHyperlinkService } from "./show-hyperlink.service";

describe("ShowHyperlinkService.showURL", () => {
   let service: ShowHyperlinkService;
   let pageTabService: any;
   let showMessage: any;
   let open: any;

   const createLink = (props: Partial<HyperlinkModel>): HyperlinkModel => Object.assign({
      name: "Inventory",
      label: "Inventory",
      link: null,
      query: null,
      wsIdentifier: null,
      targetFrame: "",
      tooltip: null,
      bookmarkName: null,
      bookmarkUser: null,
      parameterValues: [],
      sendReportParameters: false,
      sendSelectionParameters: false,
      disablePrompting: false,
      linkType: LinkType.WEB_LINK
   }, props);

   beforeEach(() => {
      const zone: any = { run: (fn: () => any) => fn() };
      const router: any = { url: "/viewer/view/global/Sales", events: new Subject() };
      const appInfoService: any = { getCurrentOrgInfo: () => of({ key: "host-org", value: "host-org" }) };
      pageTabService = {
         currentTab: {}, addTab: vi.fn(), refreshVSPage: vi.fn(), getVSTabLabel: vi.fn()
      };
      service = new ShowHyperlinkService(zone, <any> {}, <any> {}, pageTabService,
         <any> { data: null }, router, appInfoService);
      showMessage = vi.spyOn(ComponentTool, "showMessageDialog")
         .mockReturnValue(Promise.resolve("ok"));
      open = vi.spyOn(window, "open").mockReturnValue(null);
   });

   afterEach(() => {
      service.ngOnDestroy();
      vi.restoreAllMocks();
   });

   it("tells the user when a legacy report link cannot be opened", () => {
      const link = createLink({ link: "Examples/Inventory Detail", linkType: <LinkType> 0 });

      service.showURL(link, "http://localhost/sree/", "Sales-1");

      expect(showMessage).toHaveBeenCalledTimes(1);
      expect(showMessage.mock.calls[0][2]).toContain("Examples/Inventory Detail");
      expect(pageTabService.addTab).not.toHaveBeenCalled();
      expect(open).not.toHaveBeenCalled();
   });

   it("stays silent for a web link that has no target", () => {
      service.showURL(createLink({ link: "" }), "http://localhost/sree/", "Sales-1");

      expect(showMessage).not.toHaveBeenCalled();
      expect(open).not.toHaveBeenCalled();
   });

   it("opens a web link without a message", () => {
      const link = createLink({ link: "http://www.example.com/search", targetFrame: "_blank" });

      service.showURL(link, "http://localhost/sree/", "Sales-1");

      expect(open).toHaveBeenCalledTimes(1);
      expect(open.mock.calls[0][0]).toContain("www.example.com/search");
      expect(showMessage).not.toHaveBeenCalled();
   });
});
