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

/**
 * ViewerAppComponent — disabled items of the Share menu (Bug #85687)
 *
 *   Group 1 — a disabled item is marked aria-disabled; Enter and a scripted click do nothing and the
 *             menu stays open
 *   Group 2 — an enabled item still runs its action and closes the menu
 *   Group 3 — a toolbar message from an embed host does not run a disabled action (a DOM click never
 *             reaches the handler guards, the message does)
 */

import {
   ApplicationRef, ComponentFactoryResolver, DOCUMENT, Injector, NgZone
} from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { fireEvent } from "@testing-library/angular";
import { of } from "rxjs";
import { DropdownStackService } from "../widget/fixed-dropdown/dropdown-stack.service";
import { FixedDropdownService } from "../widget/fixed-dropdown/fixed-dropdown.service";
import { ViewerToolbarMessageService } from "./iframe/viewer-toolbar-message.service";
import {
   DIALOG_SERVICE_MOCK, renderComponent, resetMocks, SHARE_SERVICE_MOCK
} from "./viewer-app.test-fixtures";

const shareCalls = {
   shareViewsheetOnFacebook: vi.fn(),
   shareViewsheetOnLinkedIn: vi.fn(),
   shareViewsheetOnTwitter: vi.fn()
};

// id: the item's label id, message: its toolbar button name, target: what running the item calls
const ITEMS = [
   { id: "email", message: "Share Email", target: "shareEmailDialog" },
   { id: "facebook", message: "Share Facebook", target: "shareViewsheetOnFacebook" },
   { id: "google-chat", message: "Share Hangouts", target: "shareHangoutsDialog" },
   { id: "linkedin", message: "Share LinkedIn", target: "shareViewsheetOnLinkedIn" },
   { id: "slack", message: "Share Slack", target: "shareSlackDialog" },
   { id: "twitter", message: "Share Twitter", target: "shareViewsheetOnTwitter" },
   { id: "link", message: "Share Link", target: "shareLinkDialog" }
];

function shareConfig(enabled: boolean) {
   return {
      emailEnabled: enabled, facebookEnabled: enabled, googleChatEnabled: enabled,
      linkedinEnabled: enabled, slackEnabled: enabled, twitterEnabled: enabled,
      linkEnabled: enabled
   };
}

const tick = () => new Promise(resolve => setTimeout(resolve, 5));
const menu = () => document.querySelector<HTMLElement>(".share-menu");
const item = (id: string) => menu().querySelector<HTMLElement>(`li[aria-labelledby='share-${id}']`);

async function setup(enabled: boolean, inputs: Record<string, any> = {}) {
   SHARE_SERVICE_MOCK.getConfig.mockReturnValue(of(shareConfig(enabled)));
   // The menu has to open and close for real
   TestBed.overrideProvider(FixedDropdownService, {
      useFactory: (app: any, injector: any, resolver: any, doc: any, stack: any) =>
         new FixedDropdownService(app, injector, resolver, doc, stack),
      deps: [ApplicationRef, Injector, ComponentFactoryResolver, DOCUMENT, DropdownStackService]
   });
   return renderComponent({ inputs });
}

/** Whether the item's action was run: its dialog was opened or its share call was made. */
function ran(comp: any, target: string): boolean {
   return target in shareCalls ? shareCalls[target].mock.calls.length > 0 :
      DIALOG_SERVICE_MOCK.open.mock.calls.some((args: any[]) => !!comp[target] && args[0] === comp[target]);
}

async function openMenu(fixture: any) {
   const button = document.querySelector<HTMLElement>("button[title='_#(Social Sharing)']");
   fireEvent.mouseDown(button);
   button.click();
   fixture.detectChanges();
   await tick();
   expect(menu()).not.toBeNull();
}

async function closeMenu() {
   document.body.click();
   await tick();
}

function clearRuns() {
   DIALOG_SERVICE_MOCK.open.mockClear();
   Object.values(shareCalls).forEach(fn => fn.mockClear());
}

beforeEach(() => {
   resetMocks();
   Object.assign(SHARE_SERVICE_MOCK, shareCalls);
   clearRuns();
});

afterEach(async () => {
   await closeMenu();
   // the mock is shared with the other spec files of this worker
   Object.keys(shareCalls).forEach(key => delete SHARE_SERVICE_MOCK[key]);
   vi.restoreAllMocks();
});

describe("ViewerAppComponent — disabled Share menu items (Bug #85687)", () => {
   it.each(ITEMS)("does nothing when the disabled $id item is activated", async ({ id, target }) => {
      const { comp, fixture } = await setup(false);
      await openMenu(fixture);
      const li = item(id);

      fireEvent.keyDown(li, { key: "Enter", keyCode: 13 });
      await tick();
      expect(ran(comp, target)).toBe(false);
      expect(menu()).not.toBeNull();

      // assistive technology or a script
      li.querySelector("span").click();
      await tick();
      expect(ran(comp, target)).toBe(false);
      expect(menu()).not.toBeNull();

      expect(li.getAttribute("role")).toBe("menuitem");
      expect(li.getAttribute("aria-disabled")).toBe("true");
      expect(li.getAttribute("tabindex")).toBe("0");
   });

   it.each(ITEMS)("runs the enabled $id item on Enter and closes the menu", async ({ id, target }) => {
      const { comp, fixture } = await setup(true);
      await openMenu(fixture);
      const li = item(id);

      expect(li.hasAttribute("aria-disabled")).toBe(false);

      fireEvent.keyDown(li, { key: "Enter", keyCode: 13 });
      await tick();
      expect(ran(comp, target)).toBe(true);
      expect(menu()).toBeNull();
   });

   it.each([false, true])("runs a toolbar message's share action only if enabled: %s", async enabled => {
      let status: any;
      vi.spyOn(window.parent, "postMessage").mockImplementation((message: any) => {
         status = message?.buttonStatuses ? message : status;
      });
      const { comp, fixture } = await setup(enabled, { isIframe: true });
      // the real service in place of the fixture's mock, so the message takes the production path
      const service = new ViewerToolbarMessageService(TestBed.inject(NgZone));
      (comp as any).viewerToolbarMessageService = service;

      try {
         fixture.detectChanges();

         for(const { message, target } of ITEMS) {
            const name = `_#(js:${message})`;
            expect(status.buttonStatuses.find((b: any) => b.name === name).disabled).toBe(!enabled);
            clearRuns();
            window.dispatchEvent(new MessageEvent("message",
               { data: { identifier: status.identifier, name } }));
            expect(ran(comp, target), message).toBe(enabled);
         }
      }
      finally {
         service.ngOnDestroy();
      }
   });
});
