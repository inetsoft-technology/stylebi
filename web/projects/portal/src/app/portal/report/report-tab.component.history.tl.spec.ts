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
 * ReportTabComponent - the History button and its "Recent" list (Bug #84664, criteria B18, B21-B30).
 * The template is rendered with its child views stubbed; the list's dropdown is a fake service, so
 * the actions, the anchor point and the keyboard mode are asserted without the dropdown machinery.
 */
import { provideHttpClient } from "@angular/common/http";
import { Component, NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { ActivatedRoute, Router } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render, waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";
import { BehaviorSubject, Subject } from "rxjs";
import { server } from "@test-mocks/server";
import { PageTabService } from "../../viewer/services/page-tab.service";
import { AiAssistantService } from "../../../../../shared/ai-assistant/ai-assistant.service";
import { RepositoryEntry } from "../../../../../shared/data/repository-entry";
import { AssetLoadingService } from "../../common/services/asset-loading.service";
import { OpenComposerService } from "../../common/services/open-composer.service";
import { GuiTool } from "../../common/util/gui-tool";
import { LocalStorage } from "../../common/util/local-storage.util";
import { ViewsheetClientService } from "../../common/viewsheet-client";
import { FixedDropdownService } from "../../widget/fixed-dropdown/fixed-dropdown.service";
import { NotificationsComponent } from "../../widget/notifications/notifications.component";
import { RepositoryTreeService } from "../../widget/repository-tree/repository-tree.service";
import { CurrentRouteService } from "../services/current-route.service";
import { HideNavService } from "../services/hide-nav.service";
import { HistoryBarService } from "../services/history-bar.service";
import { RepositoryDesktopViewComponent } from "./desktop/repository-desktop-view.component";
import { CollapseRepositoryTreeService } from "./desktop/collapse-repository-tree.service.component";
import { RepositoryListViewComponent } from "./list/repository-list-view.component";
import { RepositoryMobileViewComponent } from "./mobile/repository-mobile-view.component";
import {
   createReportTabCurrentRouteStub,
   createReportTabModel,
   createReportTabRootNode,
   createReportTabViewsheetClientStub,
   makeReportEntry
} from "./report-tab.component.test-helpers";
import { ReportTabComponent } from "./report-tab.component";

@Component({ selector: "stub-child", template: "", standalone: true })
class StubChild {
}

const entries = (count: number, over: (i: number) => Partial<RepositoryEntry> = () => ({})) =>
   Array.from({ length: count }, (_, i) => makeReportEntry({
      path: `Examples/Dash${i}`, label: `Dash${i}`, entry: { identifier: `vs-${i}` } as any, ...over(i)
   }));

interface RenderOpts {
   recent?: RepositoryEntry[];
   barEnabled?: boolean;
   mobile?: boolean;
}

async function renderTab(opts: RenderOpts = {}) {
   vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(!!opts.mobile);
   vi.spyOn(LocalStorage, "getItem").mockReturnValue(JSON.stringify(opts.recent ?? []));
   vi.spyOn(LocalStorage, "setItem").mockImplementation(() => {});
   server.use(http.get("*/api/portal/get-current-user", () => HttpResponse.json({ name: "alice" })));

   const router = { events: new Subject<unknown>(), navigate: vi.fn().mockResolvedValue(true) };
   const afterClosed = new Subject<void>();
   const onOpen = new Subject<void>();
   const contextmenu: any = { onClose: new Subject<void>(), focusFirst: vi.fn() };
   const dropdownRef = { componentInstance: contextmenu, afterClosed,
                         dropdownInstance: { onOpen }, close: vi.fn() };
   const dropdownService = { open: vi.fn().mockReturnValue(dropdownRef) };
   const route = { data: new BehaviorSubject({ reportTabModel: createReportTabModel() }) };
   const currentRoute = createReportTabCurrentRouteStub();

   const result = await render(ReportTabComponent, {
      componentProviders: [{ provide: ViewsheetClientService, useValue: createReportTabViewsheetClientStub() }],
      providers: [
         provideHttpClient(),
         { provide: RepositoryTreeService, useValue: {
            onNotification: new Subject(),
            getRootFolder: vi.fn().mockReturnValue(new BehaviorSubject(createReportTabRootNode()))
         } },
         { provide: ActivatedRoute, useValue: route },
         { provide: Router, useValue: router },
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: HideNavService, useValue: { appendParameter: vi.fn().mockReturnValue({}) } },
         { provide: HistoryBarService, useValue: { isHistoryBarEnabled: opts.barEnabled ?? true } },
         { provide: CurrentRouteService, useValue: currentRoute },
         { provide: OpenComposerService, useValue: { composerOpen: new BehaviorSubject(false) } },
         { provide: CollapseRepositoryTreeService, useValue: { collapseTree: vi.fn() } },
         { provide: AssetLoadingService, useValue: { isLoading: vi.fn().mockReturnValue(false) } },
         { provide: AiAssistantService, useValue: { setContextTypeFieldValue: vi.fn() } },
         { provide: FixedDropdownService, useValue: dropdownService },
         PageTabService,
      ],
      importOverrides: [
         { replace: RepositoryListViewComponent, with: StubChild },
         { replace: RepositoryDesktopViewComponent, with: StubChild },
         { replace: RepositoryMobileViewComponent, with: StubChild },
         { replace: NotificationsComponent, with: StubChild },
      ],
      schemas: [NO_ERRORS_SCHEMA],
   });
   const comp = result.fixture.componentInstance;

   await waitFor(() => expect(comp.currentUser?.name).toBe("alice"));
   result.fixture.detectChanges();

   const root = result.fixture.nativeElement as HTMLElement;
   return {
      comp, router, root, dropdownService, dropdownRef, contextmenu, afterClosed, onOpen, currentRoute,
      fixture: result.fixture,
      button: () => root.querySelector("button.history-trigger") as HTMLButtonElement,
      strip: () => root.querySelectorAll(".report-tab-body > .portal-sub-navbar ul.nav > li")
   };
}

afterEach(() => {
   vi.restoreAllMocks();
   TestBed.resetTestingModule();
});

describe("ReportTabComponent History button (Bug #84664)", () => {
   it("[B18a, B18c, B18d] is a button first in the strip, with the Recent name and a static popup state", async () => {
      const t = await renderTab({ recent: entries(3) });
      const button = t.button();
      const strip = t.root.querySelector(".report-tab-body > .portal-sub-navbar");

      expect(button).not.toBeNull();
      expect(strip.querySelector("button, a, ul")).toBe(button);
      expect(button.getAttribute("type")).toBe("button");
      // the message markers are resolved by the product build, not in a spec: both carry the key Recent
      expect(button.getAttribute("title")).toBe("_#(Recent)");
      expect(button.getAttribute("aria-label")).toBe("_#(Recent)");
      expect(button.getAttribute("aria-haspopup")).toBe("menu");
      expect(button.getAttribute("aria-expanded")).toBe("false");
      expect(button.tabIndex).not.toBe(-1);
   });

   it("[B18e] keeps the glyph hidden from assistive technology and drops its title", async () => {
      const t = await renderTab({ recent: entries(1) });
      const glyph = t.button().querySelector("i.recent-outline-icon.icon-size-large");

      expect(glyph).not.toBeNull();
      expect(glyph.getAttribute("aria-hidden")).toBe("true");
      expect(glyph.hasAttribute("title")).toBe(false);
   });

   it("[D17] the strip tabs stay out of the Tab order", async () => {
      const t = await renderTab({ recent: entries(2) });

      t.root.querySelectorAll("ul.nav a.nav-link").forEach(a => expect(a.getAttribute("tabindex")).toBe("-1"));
   });

   it("[B30] no strip and no button when the history bar is off, or the history is empty, or on mobile", async () => {
      for(const opts of [{ recent: entries(2), barEnabled: false }, { recent: [] },
                         { recent: entries(2), mobile: true }])
      {
         const t = await renderTab(opts);
         expect(t.root.querySelector(".portal-sub-navbar")).toBeNull();
         expect(t.button()).toBeNull();
         TestBed.resetTestingModule();
         vi.restoreAllMocks();
      }
   });

   it("[B29, D11] the strip shows the first 5 entries of the same list, the list keeps 10", async () => {
      const t = await renderTab({ recent: entries(10) });

      expect(t.comp.recentlyViewed.length).toBe(10);
      expect(t.strip().length).toBe(5);
      expect(Array.from(t.strip()).map(li => li.textContent.trim()))
         .toEqual(["Dash0", "Dash1", "Dash2", "Dash3", "Dash4"]);
   });

   it("[B28] a label that looks like markup is shown as text in the strip", async () => {
      const t = await renderTab({ recent: entries(1, () => ({ label: "<b>x</b>" })) });

      expect(t.strip()[0].querySelector("b")).toBeNull();
      expect(t.strip()[0].textContent.trim()).toBe("<b>x</b>");
   });
});

describe("ReportTabComponent openHistory() (Bug #84664)", () => {
   const click = (button: HTMLElement, detail: number) =>
      button.dispatchEvent(new MouseEvent("click", { bubbles: true, detail }));
   const anchorAt = (button: HTMLElement) =>
      vi.spyOn(button, "getBoundingClientRect").mockReturnValue(
         { left: 12, bottom: 37, top: 3, right: 40, width: 28, height: 28, x: 12, y: 3,
           toJSON: () => ({}) } as DOMRect);

   it("[B21b, B22] opens at the button's left and bottom + 4, for a key press (detail 0) and a mouse (detail 1)", async () => {
      for(const detail of [0, 1]) {
         const t = await renderTab({ recent: entries(3) });
         anchorAt(t.button());

         click(t.button(), detail);

         expect(t.dropdownService.open).toHaveBeenCalledTimes(1);
         const options = t.dropdownService.open.mock.calls[0][1];
         expect(options.position).toEqual({ x: 12, y: 41 });
         expect(options.contextmenu).toBe(true);
         TestBed.resetTestingModule();
         vi.restoreAllMocks();
      }
   });

   it("[B21, B23] a key press opens the keyboard menu, the mouse a plain one", async () => {
      const key = await renderTab({ recent: entries(3) });
      click(key.button(), 0);
      expect(key.contextmenu.keyboardNav).toBe(true);
      expect(key.contextmenu.returnFocus).toBe(key.button());
      key.onOpen.next();
      expect(key.contextmenu.focusFirst).toHaveBeenCalled();
      TestBed.resetTestingModule();
      vi.restoreAllMocks();

      const mouse = await renderTab({ recent: entries(3) });
      click(mouse.button(), 1);
      expect(mouse.contextmenu.keyboardNav).toBeUndefined();
      expect(mouse.contextmenu.returnFocus).toBeUndefined();
      mouse.onOpen.next();
      expect(mouse.contextmenu.focusFirst).not.toHaveBeenCalled();
   });

   it("[B21a, B22, B23e] aria-expanded is true while the list is open and false after it closes", async () => {
      const t = await renderTab({ recent: entries(3) });

      click(t.button(), 1);
      expect(t.button().getAttribute("aria-expanded")).toBe("true");
      t.afterClosed.next();
      expect(t.button().getAttribute("aria-expanded")).toBe("false");

      click(t.button(), 0);
      expect(t.button().getAttribute("aria-expanded")).toBe("true");
      t.afterClosed.next();
      expect(t.button().getAttribute("aria-expanded")).toBe("false");
   });

   it("[B21c] one group headed Recent, one action per stored entry, newest first", async () => {
      const t = await renderTab({ recent: entries(10) });

      click(t.button(), 0);

      const groups = t.contextmenu.actions;
      expect(groups.length).toBe(1);
      expect(groups[0].heading).toBe("_#(js:Recent)");
      expect(groups[0].actions.length).toBe(10);
      expect(groups[0].actions.map(a => a.label())).toEqual(entries(10).map(e => e.label));
      expect(groups[0].actions.every(a => a.visible() && a.enabled())).toBe(true);
      expect(groups[0].actions.every(a => a.classes().includes("history-menu__item"))).toBe(true);
   });

   it("[B27] each action's title is the entry's full path", async () => {
      const t = await renderTab({ recent: entries(3) });

      click(t.button(), 0);

      expect(t.contextmenu.actions[0].actions.map(a => a.itemTitle()))
         .toEqual(["Examples/Dash0", "Examples/Dash1", "Examples/Dash2"]);
   });

   it("[B26a, B26b] only the open dashboard is current: aria-current page and the is-current class", async () => {
      const list = entries(3);
      const t = await renderTab({ recent: list });
      t.comp.selectedEntry = list[1];

      click(t.button(), 0);

      const actions = t.contextmenu.actions[0].actions;
      expect(actions.map(a => a.ariaCurrent())).toEqual(["", "page", ""]);
      expect(actions.map(a => a.classes().includes("is-current"))).toEqual([false, true, false]);
   });

   it("[B28] a label that looks like markup is escaped, so the menu's innerHTML shows the text", async () => {
      const t = await renderTab({ recent: entries(2, i => i === 0
         ? { label: "<b>x</b>", alias: null } : { label: "a & \"b\"" }) });

      click(t.button(), 0);

      const labels = t.contextmenu.actions[0].actions.map(a => a.label());
      expect(labels[0]).toBe("&lt;b&gt;x&lt;/b&gt;");

      const holder = document.createElement("span");
      holder.innerHTML = labels[0];
      expect(holder.querySelector("b")).toBeNull();
      expect(holder.textContent).toBe("<b>x</b>");
      holder.innerHTML = labels[1];
      expect(holder.textContent).toBe("a & \"b\"");
   });

   it("a stored label that is not a string does not throw", async () => {
      const t = await renderTab({ recent: entries(2, i => i === 0 ? { label: 42 as any, alias: null } : { label: null }) });

      click(t.button(), 0);

      expect(t.contextmenu.actions[0].actions.map(a => a.label())).toEqual(["42", ""]);
   });

   it("[B23b] choosing an entry opens that dashboard; choosing the open one reloads it", async () => {
      const list = entries(2);
      const t = await renderTab({ recent: list });
      t.comp.selectedEntry = list[0];
      click(t.button(), 0);
      const [first, second] = t.contextmenu.actions[0].actions;

      second.action(null);
      expect(t.router.navigate).toHaveBeenCalledWith(["/portal/tab/report/vs/view/vs-1"], expect.anything());

      t.router.navigate.mockClear();
      first.action(null);
      // the open dashboard goes through the reload path: a temporary route first
      expect(t.router.navigate).toHaveBeenCalledWith(["/portal/tab/report"],
         expect.objectContaining({ skipLocationChange: true }));
   });

   it("does nothing without a button or without history", async () => {
      const t = await renderTab({ recent: entries(1) });

      t.comp.recentlyViewed = [];
      click(t.button(), 0);

      expect(t.dropdownService.open).not.toHaveBeenCalled();
   });
});


describe("ReportTabComponent strip entries keyboard (Bug #84830)", () => {
   const links = (t: Awaited<ReturnType<typeof renderTab>>) =>
      Array.from(t.root.querySelectorAll<HTMLElement>(
         ".report-tab-body > .portal-sub-navbar ul.nav a.nav-link"));

   it("makes each entry a Tab stop link in the modern look, the open one aria-current", async () => {
      vi.spyOn(GuiTool, "isVizShell").mockReturnValue(true);
      const t = await renderTab({ recent: entries(3) });
      vi.spyOn(t.comp, "isOpenEntry").mockImplementation(e => e.path === "Examples/Dash1");
      t.fixture.detectChanges();
      expect(links(t).length).toBe(3);
      links(t).forEach(a => {
         expect(a.getAttribute("tabindex")).toBe("0");
         expect(a.getAttribute("role")).toBe("link");
      });
      expect(links(t).map(a => a.getAttribute("aria-current"))).toEqual([null, "page", null]);
   });

   it("keeps the entries out of the Tab order in Classic", async () => {
      vi.spyOn(GuiTool, "isVizShell").mockReturnValue(false);
      const t = await renderTab({ recent: entries(3) });
      links(t).forEach(a => {
         expect(a.getAttribute("tabindex")).toBe("-1");
         expect(a.hasAttribute("role")).toBe(false);
         expect(a.hasAttribute("aria-current")).toBe(false);
      });
   });

   it("opens an entry with Enter", async () => {
      vi.spyOn(GuiTool, "isVizShell").mockReturnValue(true);
      const t = await renderTab({ recent: entries(2) });
      const show = vi.spyOn(t.comp, "showEntry").mockImplementation(() => {});
      links(t)[1].dispatchEvent(new KeyboardEvent("keydown", { keyCode: 13, key: "Enter", bubbles: true }));
      expect(show).toHaveBeenCalledWith(expect.objectContaining({ path: "Examples/Dash1" }));
   });
});
