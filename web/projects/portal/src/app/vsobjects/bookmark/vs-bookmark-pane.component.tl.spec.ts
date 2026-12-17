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
 * VsBookmarkPaneComponent — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 2] — bookmarkVisible(): three-branch filter + search-string contract
 *   Group 2 [Risk 2] — deleteBookmarks(): principal/addBookmarkDisabled guard before emit
 *   Group 3 [Risk 2] — isEditBookmarkDisabled(): owner key must match principal exactly
 *   Group 4 [Risk 1] — Bookmark action dispatchers: all six EventEmitter outputs
 *   Group 5 [Risk 1] — Visibility helpers: isSetDefaultBookmarkVisible, isEditBookmarkVisible
 *   Group 6 [Risk 1] — resetSearchMode, closeFilterDropDown null guard
 *   Group 7 [Risk 2] — Row buttons: click/Enter must not bubble to the row's gotoBookmark (Bug #78628)
 *
 * Confirmed bugs:
 *   Bug #78628 (fixed) — Edit click and Enter on Edit/Remove/Set Default bubbled to the row and went to the bookmark
 *
 * Out of scope:
 *   ngOnInit() — empty body, no observable side effects
 *   isBookmarkHome() — covered transitively via isEditBookmarkVisible tests
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render } from "@testing-library/angular";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";

import { VsBookmarkPaneComponent } from "./vs-bookmark-pane.component";
import { VSBookmarkInfoModel } from "../model/vs-bookmark-info-model";

const MODAL_MOCK = { open: vi.fn() };

function makeBookmark(overrides: Partial<VSBookmarkInfoModel> = {}): VSBookmarkInfoModel {
   return {
      name: "My Bookmark",
      label: "My Bookmark",
      owner: { name: "alice", orgID: "org1" },
      defaultBookmark: false,
      currentBookmark: false,
      ...overrides,
   };
}

async function renderComp(): Promise<VsBookmarkPaneComponent> {
   const { fixture } = await render(VsBookmarkPaneComponent, {
      providers: [{ provide: NgbModal, useValue: MODAL_MOCK }],
      schemas: [NO_ERRORS_SCHEMA],
   });
   return fixture.componentInstance;
}

// ---------------------------------------------------------------------------
// Group 1: bookmarkVisible()
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — bookmarkVisible", () => {

   // 🔁 Regression-sensitive: three filter branches share the same method; a change to one
   // silently breaks another — especially the home-bookmark bypass logic.
   it("should show all bookmarks when filter is ALL and searchString is empty", async () => {
      const comp = await renderComp();
      const other = makeBookmark({ owner: { name: "bob", orgID: "org1" } });
      expect(comp.bookmarkVisible(other)).toBe(true);
   });

   it("should hide other users' bookmarks in OWNED_BY_ME filter but keep home visible", async () => {
      const comp = await renderComp();
      comp.principal = "alice~;~org1";
      comp.filterByValue = comp.BookmarkFilter.OWNED_BY_ME;
      const other = makeBookmark({ name: "Bob's", owner: { name: "bob", orgID: "org1" } });
      const home = makeBookmark({ name: VSBookmarkInfoModel.HOME, owner: { name: "bob", orgID: "org1" } });
      expect(comp.bookmarkVisible(other)).toBe(false);
      expect(comp.bookmarkVisible(home)).toBe(true);
   });

   it("should hide own bookmarks in SHARE_BY_OTHERS filter but keep home visible", async () => {
      const comp = await renderComp();
      comp.principal = "alice~;~org1";
      comp.filterByValue = comp.BookmarkFilter.SHARE_BY_OTHERS;
      const own = makeBookmark({ owner: { name: "alice", orgID: "org1" } });
      const home = makeBookmark({ name: VSBookmarkInfoModel.HOME, owner: { name: "alice", orgID: "org1" } });
      expect(comp.bookmarkVisible(own)).toBe(false);
      expect(comp.bookmarkVisible(home)).toBe(true);
   });

   it("should filter case-insensitively by label and treat whitespace-only search as empty", async () => {
      const comp = await renderComp();
      comp.searchString = "sales";
      const matching = makeBookmark({ label: "Sales Dashboard" });
      const notMatching = makeBookmark({ label: "HR Overview" });
      expect(comp.bookmarkVisible(matching)).toBe(true);
      expect(comp.bookmarkVisible(notMatching)).toBe(false);

      comp.searchString = "   ";
      expect(comp.bookmarkVisible(notMatching)).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 2: deleteBookmarks()
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — deleteBookmarks", () => {

   // 🔁 Regression-sensitive: removing either guard allows anonymous or read-only users
   // to trigger bulk-delete, which is a destructive irreversible action.
   it("should not emit when principal is not set", async () => {
      const comp = await renderComp();
      comp.addBookmarkDisabled = false;
      const spy = vi.fn();
      comp.onDeleteBookmarks.subscribe(spy);
      comp.deleteBookmarks();
      expect(spy).not.toHaveBeenCalled();
   });

   it("should not emit when addBookmarkDisabled is true", async () => {
      const comp = await renderComp();
      comp.principal = "alice~;~org1";
      comp.addBookmarkDisabled = true;
      const spy = vi.fn();
      comp.onDeleteBookmarks.subscribe(spy);
      comp.deleteBookmarks();
      expect(spy).not.toHaveBeenCalled();
   });

   it("should emit onDeleteBookmarks when principal is set and not disabled", async () => {
      const comp = await renderComp();
      comp.principal = "alice~;~org1";
      comp.addBookmarkDisabled = false;
      const spy = vi.fn();
      comp.onDeleteBookmarks.subscribe(spy);
      comp.deleteBookmarks();
      expect(spy).toHaveBeenCalledTimes(1);
   });
});

// ---------------------------------------------------------------------------
// Group 3: isEditBookmarkDisabled()
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — isEditBookmarkDisabled", () => {

   // 🔁 Regression-sensitive: convertToKey formats owner as "name~;~orgID"; a format
   // change silently disables editing for all own bookmarks with no visible error.
   it("should be true when addBookmarkDisabled is true even for own bookmark", async () => {
      const comp = await renderComp();
      comp.addBookmarkDisabled = true;
      comp.principal = "alice~;~org1";
      expect(comp.isEditBookmarkDisabled(makeBookmark({ owner: { name: "alice", orgID: "org1" } }))).toBe(true);
   });

   it("should be true when bookmark owner key does not match principal", async () => {
      const comp = await renderComp();
      comp.addBookmarkDisabled = false;
      comp.principal = "alice~;~org1";
      expect(comp.isEditBookmarkDisabled(makeBookmark({ owner: { name: "bob", orgID: "org1" } }))).toBe(true);
   });

   it("should be false when owner key matches principal and not disabled", async () => {
      const comp = await renderComp();
      comp.addBookmarkDisabled = false;
      comp.principal = "alice~;~org1";
      expect(comp.isEditBookmarkDisabled(makeBookmark({ owner: { name: "alice", orgID: "org1" } }))).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 4: EventEmitter outputs (bookmark action dispatchers)
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — bookmark action dispatchers", () => {

   it("should emit the bookmark from setDefaultBookmark", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onSetDefaultBookmark.subscribe(spy);
      comp.setDefaultBookmark(makeBookmark());
      expect(spy).toHaveBeenCalledWith(makeBookmark());
   });

   it("should emit the bookmark from editBookmark", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onEditBookmark.subscribe(spy);
      comp.editBookmark(makeBookmark());
      expect(spy).toHaveBeenCalledWith(makeBookmark());
   });

   it("should emit the bookmark from deleteBookmark", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onDeleteBookmark.subscribe(spy);
      comp.deleteBookmark(makeBookmark());
      expect(spy).toHaveBeenCalledWith(makeBookmark());
   });

   it("should emit the bookmark from gotoBookmark", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onGoToBookmark.subscribe(spy);
      comp.gotoBookmark(makeBookmark());
      expect(spy).toHaveBeenCalledWith(makeBookmark());
   });

   it("should emit from addBookmark with no payload", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onAddBookmark.subscribe(spy);
      comp.addBookmark();
      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("should emit from saveBookmark with no payload", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onSaveBookmark.subscribe(spy);
      comp.saveBookmark();
      expect(spy).toHaveBeenCalledTimes(1);
   });
});

// ---------------------------------------------------------------------------
// Group 5: Visibility helpers
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — visibility helpers", () => {

   it("isSetDefaultBookmarkVisible: should be false when defaultBookmark is true", async () => {
      const comp = await renderComp();
      expect(comp.isSetDefaultBookmarkVisible(makeBookmark({ defaultBookmark: true }))).toBe(false);
   });

   it("isSetDefaultBookmarkVisible: should be false when isDefaultOrgAsset is true", async () => {
      const comp = await renderComp();
      comp.isDefaultOrgAsset = true;
      expect(comp.isSetDefaultBookmarkVisible(makeBookmark({ defaultBookmark: false }))).toBe(false);
   });

   it("isSetDefaultBookmarkVisible: should be true when not default and not org asset", async () => {
      const comp = await renderComp();
      comp.isDefaultOrgAsset = false;
      expect(comp.isSetDefaultBookmarkVisible(makeBookmark({ defaultBookmark: false }))).toBe(true);
   });

   it("isEditBookmarkVisible: should be false for the home bookmark and true for others", async () => {
      const comp = await renderComp();
      expect(comp.isEditBookmarkVisible(makeBookmark({ name: VSBookmarkInfoModel.HOME }))).toBe(false);
      expect(comp.isEditBookmarkVisible(makeBookmark({ name: "Custom Report" }))).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 6: resetSearchMode / closeFilterDropDown
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — resetSearchMode / closeFilterDropDown", () => {

   it("resetSearchMode: should set searchString to null", async () => {
      const comp = await renderComp();
      comp.searchString = "foo";
      comp.resetSearchMode();
      expect(comp.searchString).toBeNull();
   });

   it("closeFilterDropDown: should not throw when dropdown ViewChild is not initialized", async () => {
      const comp = await renderComp();
      // NO_ERRORS_SCHEMA stubs the directive; the ViewChild will be undefined in this env
      expect(() => comp.closeFilterDropDown()).not.toThrow();
   });
});

// ---------------------------------------------------------------------------
// Group 7: row buttons must not also go to the bookmark (Bug #78628)
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — row buttons do not go to the bookmark", () => {
   const q1 = makeBookmark({ name: "Q1", label: "Q1" });

   async function renderRows(): Promise<{ comp: VsBookmarkPaneComponent, row: HTMLElement }> {
      const { fixture } = await render(VsBookmarkPaneComponent, {
         providers: [{ provide: NgbModal, useValue: MODAL_MOCK }],
         schemas: [NO_ERRORS_SCHEMA],
         componentInputs: { vsBookmarkList: [q1], principal: "alice~;~org1", isDefaultOrgAsset: false },
      });
      const row: HTMLElement = fixture.nativeElement.querySelector("li.bookmark-item[aria-label='Q1']");
      return { comp: fixture.componentInstance, row };
   }

   const button = (row: HTMLElement, title: string): HTMLButtonElement =>
      row.querySelector(`button[title='${title}']`);

   it("emits edit and delete for the clicked row without going to that bookmark", async () => {
      const { comp, row } = await renderRows();
      const edit = vi.fn();
      const del = vi.fn();
      const goTo = vi.fn();
      comp.onEditBookmark.subscribe(edit);
      comp.onDeleteBookmark.subscribe(del);
      comp.onGoToBookmark.subscribe(goTo);

      button(row, "_#(Edit)").click();
      button(row, "_#(Remove)").click();

      expect(edit.mock.calls.map(c => c[0].name)).toEqual(["Q1"]);
      expect(del.mock.calls.map(c => c[0].name)).toEqual(["Q1"]);
      expect(goTo).not.toHaveBeenCalled();
   });

   // The row's enterClick turns any Enter keydown that bubbles to it into a row click, so
   // Enter on a focused row button must not reach the row either. jsdom has no keyboard
   // activation for buttons, so the browser's part (Enter clicks a button unless the
   // keydown's default is prevented) is played here by hand.
   it("runs only the focused button's action on Enter, without going to that bookmark", async () => {
      const { comp, row } = await renderRows();
      const edit = vi.fn();
      const del = vi.fn();
      const setDefault = vi.fn();
      const goTo = vi.fn();
      comp.onEditBookmark.subscribe(edit);
      comp.onDeleteBookmark.subscribe(del);
      comp.onSetDefaultBookmark.subscribe(setDefault);
      comp.onGoToBookmark.subscribe(goTo);
      const pressEnter = (target: HTMLButtonElement) => {
         const enter = new KeyboardEvent("keydown",
            { key: "Enter", keyCode: 13, bubbles: true, cancelable: true } as KeyboardEventInit);
         target.focus();

         if(target.dispatchEvent(enter)) {
            target.click();
         }
      };

      pressEnter(button(row, "_#(Edit)"));
      pressEnter(button(row, "_#(Remove)"));
      pressEnter(button(row, "_#(viewer.viewsheet.bookmark.setDefault)"));

      expect(goTo).not.toHaveBeenCalled();
      expect(edit.mock.calls.map(c => c[0].name)).toEqual(["Q1"]);
      expect(del.mock.calls.map(c => c[0].name)).toEqual(["Q1"]);
      expect(setDefault.mock.calls.map(c => c[0].name)).toEqual(["Q1"]);
   });

   it("still goes to the bookmark on a click or Enter on the row itself", async () => {
      const { comp, row } = await renderRows();
      const goTo = vi.fn();
      comp.onGoToBookmark.subscribe(goTo);

      row.click();
      row.dispatchEvent(new KeyboardEvent("keydown",
         { key: "Enter", keyCode: 13, bubbles: true } as KeyboardEventInit));

      expect(goTo.mock.calls.map(c => c[0].name)).toEqual(["Q1", "Q1"]);
   });
});

// ---------------------------------------------------------------------------
// Group 8: modern look (Bug #84351): list rows with a name button and sibling actions
// ---------------------------------------------------------------------------

describe("VsBookmarkPaneComponent — modern look (#84351)", () => {
   const ALICE = { name: "alice", orgID: "org1" };
   const MARIA = { name: "maria", orgID: "org1" };
   const home = makeBookmark({ name: VSBookmarkInfoModel.HOME, label: "(Home)", owner: ALICE, type: 1 });
   const mine = makeBookmark({ name: "Q3 review", label: "Q3 review", owner: ALICE, type: 0,
                               defaultBookmark: true });
   const current = makeBookmark({ name: "West", label: "West", owner: ALICE, type: 0,
                                  currentBookmark: true });
   const shared = makeBookmark({ name: "Weekly", label: "Weekly(maria)", owner: MARIA, type: 1 });
   // a name that itself ends with ")" is not an owner suffix
   const parens = makeBookmark({ name: "Plan (v2)", label: "Plan (v2)", owner: ALICE, type: 0 });
   const sharedParens = makeBookmark({ name: "Plan (v3)", label: "Plan (v3)(maria)", owner: MARIA, type: 2 });
   const list = [home, mine, current, shared, parens, sharedParens];

   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   async function renderModern(inputs: Partial<VsBookmarkPaneComponent> = {}) {
      const result = await render(VsBookmarkPaneComponent, {
         providers: [{ provide: NgbModal, useValue: MODAL_MOCK }],
         schemas: [NO_ERRORS_SCHEMA],
         componentInputs: { vsBookmarkList: list, principal: "alice~;~org1", isDefaultOrgAsset: false,
                            addBookmarkDisabled: false, saveCurrentBookmarkDisabled: false,
                            setDefaultBookmarkDisabled: false, ...inputs },
      });
      const root: HTMLElement = result.fixture.nativeElement;
      const row = (label: string): HTMLElement => root.querySelector(`li.bookmark-item[aria-label='${label}']`);
      return { ...result, comp: result.fixture.componentInstance, root, row };
   }

   // C1a, C1b, C1c, DS10: a named list, one name button and sibling actions per row, nothing nested
   it("C1: the pane is a list named Bookmarks; each row is an li with a name button and sibling actions", async () => {
      const { root } = await renderModern();
      const ul = root.querySelector("ul.bookmark-dropdown");
      expect(ul.getAttribute("aria-label")).toBe("_#(Bookmarks)");
      expect(ul.hasAttribute("role")).toBe(false);
      expect(root.querySelectorAll("li.bookmark-item.dropdown-item").length).toBe(list.length);
      expect(root.querySelectorAll("li.bookmark-item.hover-bg-primary").length).toBe(0);
      expect(root.querySelectorAll("li[role=button]").length).toBe(0);
      expect(root.querySelectorAll("button button").length).toBe(0);
      expect(root.querySelectorAll("[aria-selected]").length).toBe(0);
      expect(root.querySelectorAll("li.dropdown-divider[role=separator]").length).toBeGreaterThan(0);

      for(const li of Array.from(root.querySelectorAll("li.bookmark-item"))) {
         const names = li.querySelectorAll(":scope > button.bookmark-name-btn");
         expect(names.length).toBe(1);
         expect(names[0].hasAttribute("title")).toBe(false);
         expect(li.querySelector(":scope > .bookmark-actions")).not.toBeNull();
         expect(li.hasAttribute("tabindex")).toBe(false);
      }
   });

   // C2a: aria-current on the current row only
   it("C2a: the current row's name button has aria-current and carries bg-bold-selected", async () => {
      const { root, row } = await renderModern();
      expect(row("West").classList).toContain("bg-bold-selected");
      expect(row("West").querySelector("button.bookmark-name-btn").getAttribute("aria-current")).toBe("true");
      expect(root.querySelectorAll("[aria-current]").length).toBe(1);
   });

   // C2b, DS16, A12: label text, owner suffix, Shared tag and the hidden Default text in order
   it("C2b: the name button reads Name(Owner) Shared Default; the owner suffix and Shared tag are inside it", async () => {
      const { row } = await renderModern({
         vsBookmarkList: [home, makeBookmark({ name: "Weekly", label: "Weekly(maria)", owner: MARIA, type: 1,
                                               defaultBookmark: true })]
      });
      const button = row("Weekly(maria)").querySelector("button.bookmark-name-btn");
      expect(button.textContent.replace(/\s+/g, " ").trim()).toBe("Weekly(maria) _#(Shared) _#(Default)");
      const label = button.querySelector(".bookmark-label");
      expect(label.textContent).toBe("Weekly(maria)");
      expect(label.querySelector(".bookmark-owner").textContent).toBe("(maria)");
      expect(label.querySelector(".bookmark-shared")).toBeNull();
      expect(button.querySelector(":scope > .bookmark-shared")).not.toBeNull();
      expect(button.querySelector(".visually-hidden").textContent).toBe("_#(Default)");
      expect(row("(Home)").querySelector(".bookmark-shared")).toBeNull();
   });

   it("N4: a name ending with a parenthesis is not split as an owner suffix", async () => {
      const { comp } = await renderModern();
      expect(comp.ownerSuffix(parens)).toBeNull();
      expect(comp.labelBase(parens)).toBe("Plan (v2)");
      expect(comp.ownerSuffix(sharedParens)).toBe("(maria)");
      expect(comp.labelBase(sharedParens)).toBe("Plan (v3)");
      expect(comp.ownerSuffix(home)).toBeNull();
   });

   // A8: the star slot, default row
   it("A8: the default row has the star icon class", async () => {
      const { row } = await renderModern();
      expect(row("Q3 review").querySelector("i.bookmark-default-icon")).not.toBeNull();
      expect(row("West").querySelector("i.bookmark-default-icon")).toBeNull();
   });

   // C4, DS23: dimmed actions of another user's bookmark
   it("C4: Edit and Remove of another user's bookmark are disabled, aria-disabled, described by the reason", async () => {
      const { comp, row } = await renderModern();
      const li = row("Weekly(maria)");
      const edit = li.querySelector<HTMLButtonElement>("button[title='_#(Edit)']");
      const remove = li.querySelector<HTMLButtonElement>("button[title='_#(Remove)']");
      expect(edit.disabled).toBe(true);
      expect(edit.getAttribute("aria-disabled")).toBe("true");
      expect(remove.disabled).toBe(true);
      expect(remove.getAttribute("aria-disabled")).toBe("true");
      const reason = comp.ownerOnlyReason(shared);
      expect(reason).toContain("Only the owner can change this bookmark.");
      expect(li.querySelector(".bookmark-actions").getAttribute("title")).toBe(reason);
      const describedBy = li.querySelector("button.bookmark-name-btn").getAttribute("aria-describedby");
      expect(li.querySelector("#" + describedBy).textContent).toBe(reason);
   });

   it("C4: an own bookmark has enabled actions and no reason", async () => {
      const { row } = await renderModern();
      const li = row("West");
      expect(li.querySelector<HTMLButtonElement>("button[title='_#(Edit)']").disabled).toBe(false);
      expect(li.querySelector("button[title='_#(Edit)']").hasAttribute("aria-disabled")).toBe(false);
      expect(li.querySelector(".bookmark-actions").hasAttribute("title")).toBe(false);
      expect(li.querySelector("button.bookmark-name-btn").hasAttribute("aria-describedby")).toBe(false);
   });

   // N5: the owner-only sentence is not given when Edit/Remove are dimmed for another reason
   it("N5: an own bookmark dimmed only because bookmarks can not be changed gives no owner-only reason", async () => {
      const { row } = await renderModern({ addBookmarkDisabled: true });
      const li = row("West");
      expect(li.querySelector<HTMLButtonElement>("button[title='_#(Edit)']").disabled).toBe(true);
      expect(li.querySelector(".bookmark-actions").hasAttribute("title")).toBe(false);
   });

   // T1: row click goes to the bookmark via the name button; edit and remove do not
   it("goes to the bookmark from the name button, and edit / remove do not", async () => {
      const { comp, row } = await renderModern();
      const goTo = vi.fn();
      const edit = vi.fn();
      const del = vi.fn();
      comp.onGoToBookmark.subscribe(goTo);
      comp.onEditBookmark.subscribe(edit);
      comp.onDeleteBookmark.subscribe(del);
      const li = row("West");

      li.querySelector<HTMLButtonElement>("button.bookmark-name-btn").click();
      expect(goTo.mock.calls.map(c => c[0].name)).toEqual(["West"]);
      li.querySelector<HTMLButtonElement>("button[title='_#(Edit)']").click();
      li.querySelector<HTMLButtonElement>("button[title='_#(Remove)']").click();
      expect(edit.mock.calls.map(c => c[0].name)).toEqual(["West"]);
      expect(del.mock.calls.map(c => c[0].name)).toEqual(["West"]);
      expect(goTo).toHaveBeenCalledTimes(1);
   });

   // DS11, DS14: Save buttons and the search band
   it("DS11: Save as New and Save Current are buttons filling their li; the disabled state is on both", async () => {
      const { root } = await renderModern({ saveCurrentBookmarkDisabled: true });
      const first = root.querySelector("li.dropdown-item:has(#save-as-bookmark)");
      const second = root.querySelector("li.dropdown-item:has(#save-current-bookmark)");
      expect(first.querySelector("button[aria-labelledby=save-as-bookmark]")).not.toBeNull();
      expect(second.classList).toContain("disabled");
      expect(second.querySelector<HTMLButtonElement>("button").disabled).toBe(true);
      expect(first.classList).not.toContain("disabled");
   });

   it("DS14: the search input is named Search bookmarks; trash and Filter keep role, tabindex and aria-disabled", async () => {
      const { root } = await renderModern({ addBookmarkDisabled: true });
      expect(root.querySelector("input[type=text]").getAttribute("aria-label")).toBe("_#(Search bookmarks)");
      expect(root.querySelector("[role=group]").getAttribute("aria-label")).toBe("_#(Search and filter)");

      for(const title of ["_#(Remove Bookmarks)", "_#(Filter)"]) {
         const a = root.querySelector(`a[title='${title}']`);
         expect(a.getAttribute("role")).toBe("button");
         expect(a.getAttribute("tabindex")).toBe("0");
         expect(a.getAttribute("aria-disabled")).toBe("true");
      }
   });

   // C3b: the clear button
   it("C3b: the clear search button is a real button shown only with text, and clears the search", async () => {
      const { comp, fixture, root } = await renderModern();
      expect(root.querySelector("button[aria-label='_#(Clear search)']")).toBeNull();
      comp.searchString = "west";
      fixture.detectChanges();
      const clear = root.querySelector<HTMLButtonElement>("button[aria-label='_#(Clear search)']");
      expect(clear).not.toBeNull();
      clear.click();
      fixture.detectChanges();
      expect(comp.searchString).toBeNull();
      expect(root.querySelector("button[aria-label='_#(Clear search)']")).toBeNull();
   });

   // A14, C7, DS24: no match
   it("A14: a search with no match shows No bookmarks match in a live region that exists before", async () => {
      const { comp, fixture, root } = await renderModern();
      const region = root.querySelector("li.bookmark-empty");
      expect(region.getAttribute("role")).toBe("status");
      expect(region.getAttribute("aria-live")).toBe("polite");
      expect(region.textContent).toBe("");
      comp.searchString = "zzz-no-such";
      fixture.detectChanges();
      expect(region.textContent).toBe("_#(No bookmarks match)");
      expect(root.querySelectorAll("li.bookmark-item").length).toBe(0);
   });

   // A13: the filter dot
   it("A13: the filter dot shows while the filter is not All", async () => {
      const { comp, fixture, root } = await renderModern();
      expect(root.querySelector(".bookmark-filter-dot")).toBeNull();
      comp.filterByValue = comp.BookmarkFilter.OWNED_BY_ME;
      fixture.detectChanges();
      expect(root.querySelector("a[title='_#(Filter)'] .bookmark-filter-dot")).not.toBeNull();
      comp.filterByValue = comp.BookmarkFilter.ALL;
      fixture.detectChanges();
      expect(root.querySelector(".bookmark-filter-dot")).toBeNull();
   });

   it("J: Classic keeps the role=menu pane and the li rows (no name button)", async () => {
      document.body.classList.remove("viz-shell");
      const { root } = await renderModern();
      expect(root.querySelector("ul.bookmark-dropdown").getAttribute("role")).toBe("menu");
      expect(root.querySelectorAll("button.bookmark-name-btn").length).toBe(0);
      expect(root.querySelector("li.bookmark-item").classList).toContain("hover-bg-primary");
      expect(root.querySelector("li.bookmark-empty")).toBeNull();
   });
});
