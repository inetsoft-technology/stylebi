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
 * ViewerAppComponent — Pass 2: Risk
 *
 * Covers async / modal-interaction paths deferred from Pass 1:
 *   Group 1  [Risk 3] — showBookmarks: fetches isDefaultOrgAsset + bookmark list;
 *                        auto-gotos matching bookmark from queryParameters
 *   Group 2  [Risk 3] — deleteBookmark: confirm dialog → STOMP delete; goto home
 *                        if deleted bookmark was currentBookmark
 *   Group 2b [Risk 2] — editBookmark / delete Yes: close the bookmark dropdown (Bug #78628)
 *   Group 3  [Risk 2] — addBookmark: isAddBookmarkDisabled guard; dialog → STOMP add
 *   Group 4  [Risk 3] — gotoBookmark: direct path (no check) vs. check-deleted path;
 *                        warning when deleted
 *   Group 5  [Risk 3] — closeViewsheet (non-inTabs): checkFormTables → direct close;
 *                        confirm dialog when form tables exist; cancel abort
 *   Group 6  [Risk 2] — processMessageCommand CONFIRM: confirm dialog; ok → send
 *                        events with confirmed=true; cancel → confirmed=false for
 *                        confirmEvent items
 *   Group 7  [Risk 2] — processMessageCommand PROGRESS: sends events; shows progress
 *                        dialog when checkMv URI is present
 *   Group 8  [Risk 2] — processRemoveVSObjectCommand: removes from vsObjects +
 *                        vsObjectActions; clears selectedActions; emits
 *                        onLoadingStateChanged when globalLoadingIndicator
 *   Group 8c [Risk 2] — selectedAssemblies (indexes into vsObjects) follow their objects
 *                        when vsObjects is spliced/unshifted/cleared (Bug #79420)
 *   Group 9  [Risk 2] — cancelViewsheetLoading: cancelled flag; assetLoadingService;
 *                        STOMP cancel event
 *   Group 10 [baseline] — setServerUpdateInterval / clearServerUpdateInterval
 *   Group 11 [baseline] — onFullScreenChange: reads fullScreenService.fullScreenMode
 *   Group 12 [baseline] — updateScrollLeft / processEmbedErrorCommand
 */

import { Subject, of } from "rxjs";
import { waitFor } from "@testing-library/angular";
import { VSObjectModel } from "./model/vs-object-model";
import { RemoveAnnotationEvent } from "./event/annotation/remove-annotation-event";

import {
   VS_CLIENT_MOCK,
   MODAL_MOCK,
   DIALOG_SERVICE_MOCK,
   MODEL_SERVICE_MOCK,
   HYPERLINK_SERVICE_MOCK,
   CHECK_FORM_DATA_SERVICE_MOCK,
   PAGING_CONTROL_SERVICE_MOCK,
   FULL_SCREEN_SERVICE_MOCK,
   ASSET_LOADING_SERVICE_MOCK,
   HEARTBEAT_WORKER_SERVICE_MOCK,
   ASSEMBLY_ACTION_FACTORY_MOCK,
   SELECTION_MOBILE_SERVICE_MOCK,
   commandsSubject,
   fullScreenChangeSubject,
   resetMocks,
   renderComponent,
} from "./viewer-app.test-fixtures";

beforeEach(() => {
   resetMocks();
});

// ---------------------------------------------------------------------------
// Group 1 — showBookmarks [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — showBookmarks()", () => {
   // 🔁 Regression-sensitive: showBookmarks fires two async calls simultaneously —
   // direct http.get for isDefaultOrgAsset and modelService.getModel for the list.
   // Both must complete before the component state is correct.
   it("should populate vsBookmarkList from getBookmarks response", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of([
         { name: "BK1", label: "BK1" },
         { name: "BK2", label: "BK2" },
      ]));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";

      comp.showBookmarks(false);

      await waitFor(() => {
         expect(comp.vsBookmarkList).toHaveLength(2);
         expect(comp.vsBookmarkList[0].name).toBe("BK1");
      });
   });

   it("should update isDefaultOrgAsset from the HTTP response (MSW returns false)", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.isDefaultOrgAsset = true; // start truthy so the change is observable

      comp.showBookmarks(false);

      await waitFor(() => {
         expect(comp.isDefaultOrgAsset).toBe(false);
      });
   });

   // 🔁 Regression-sensitive: when queryParameters contains bookmarkName, showBookmarks
   // must auto-goto that bookmark after fetching the list. If the goto is skipped, users
   // following a deep-link URL never land on the intended bookmark.
   it("should auto-goto matching bookmark when queryParameters has bookmarkName", async () => {
      const bk: any = { name: "DeepLink", owner: { name: "admin", orgID: null } };
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of([bk]));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.queryParameters = new Map([["bookmarkName", ["DeepLink"]]]);
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.showBookmarks(true);

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/vs/bookmark/goto-bookmark",
            expect.any(Object),
         );
      });
   });
});

// ---------------------------------------------------------------------------
// Group 2 — deleteBookmark [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — deleteBookmark()", () => {
   it("should open a confirm dialog when called", async () => {
      const { comp } = await renderComponent();
      const bk: any = { name: "TestBK", readOnly: false };

      comp.deleteBookmark(bk);

      expect(MODAL_MOCK.open).toHaveBeenCalledOnce();
   });

   // Bug #76453: the still-open Bookmark panel (.fixed-dropdown, z-index 999900) painted
   // over this Confirm dialog (.modal, z-index 10500 by default), hiding its "Yes" button.
   // Fix: open it with windowClass/backdropClass that carry a z-index above 999900 (mirrors
   // the pre-existing .remove-bookmarks-dialog override for the batch-delete path).
   it("should open the confirm dialog with a z-index above the Bookmark panel's", async () => {
      const { comp } = await renderComponent();
      const bk: any = { name: "TestBK", readOnly: false };

      comp.deleteBookmark(bk);

      expect(MODAL_MOCK.open).toHaveBeenCalledWith(
         expect.anything(),
         expect.objectContaining({
            windowClass: "delete-bookmark-confirm-dialog",
            backdropClass: "delete-bookmark-confirm-dialog-backdrop",
         }),
      );
   });

   // 🔁 Regression-sensitive: clicking "yes" MUST send the STOMP delete event.
   // If the dialog result is not awaited or the event URI is wrong, bookmarks
   // are never removed server-side.
   it("should send STOMP delete-bookmark event when user clicks Yes", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("yes"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();
      const bk: any = { name: "TestBK", readOnly: false, currentBookmark: false };

      comp.deleteBookmark(bk);

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/vs/bookmark/delete-bookmark",
            expect.any(Object),
         );
      });
   });

   it("should NOT send any STOMP event when user clicks No", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("no"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent();
      VS_CLIENT_MOCK.sendEvent.mockClear();
      const bk: any = { name: "TestBK", readOnly: false, currentBookmark: false };

      comp.deleteBookmark(bk);

      // Positive gate: wait until the modal has opened, which lets the
      // Promise.resolve("no") microtask settle before asserting the negative.
      await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith(
         "/events/vs/bookmark/delete-bookmark",
         expect.any(Object),
      );
   });

   // 🔁 Regression-sensitive: when the deleted bookmark was currentBookmark, the
   // component must immediately goto the home bookmark so the viewer is not left
   // in a broken state showing a non-existent bookmark.
   it("should goto home bookmark when deleted bookmark was currentBookmark", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("yes"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const home: any = { name: "(Home)", label: "(Home)", currentBookmark: false };
      const deleted: any = { name: "TestBK", currentBookmark: true };
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.vsBookmarkList = [home, deleted];
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.deleteBookmark(deleted);

      await waitFor(() => {
         // Two sendEvent calls expected: delete then goto
         const uris = VS_CLIENT_MOCK.sendEvent.mock.calls.map((c: any[]) => c[0]);
         expect(uris).toContain("/events/vs/bookmark/delete-bookmark");
         expect(uris).toContain("/events/vs/bookmark/goto-bookmark");
      });
   });
});

// ---------------------------------------------------------------------------
// Group 2b — editBookmark / delete closing the bookmark dropdown [Risk 2]
// ---------------------------------------------------------------------------

// Bug #78628: the pane's Edit and Remove buttons stop the click from bubbling, so the
// document click that auto-closes the bookmark dropdown never fires. The viewer closes it.
describe("ViewerAppComponent — bookmark dropdown close on edit/delete", () => {
   it("editBookmark should close the bookmark dropdown and open the edit dialog", async () => {
      const { comp } = await renderComponent();
      const close = vi.fn();
      comp.bookmarkDropdownBtn = <any> { close };

      comp.editBookmark(<any> { name: "TestBK" });

      expect(close).toHaveBeenCalledOnce();
      expect(DIALOG_SERVICE_MOCK.open).toHaveBeenCalledOnce();
   });

   it("deleteBookmark should close the bookmark dropdown only after Yes", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("yes"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      const close = vi.fn();
      comp.bookmarkDropdownBtn = <any> { close };

      comp.deleteBookmark(<any> { name: "TestBK", currentBookmark: false });

      expect(close).not.toHaveBeenCalled();
      await waitFor(() => expect(close).toHaveBeenCalledOnce());
   });
});

// ---------------------------------------------------------------------------
// Group 3 — addBookmark [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — addBookmark()", () => {
   // isAddBookmarkDisabled() returns true when securityEnabled=false (default)
   it("should NOT open dialog when isAddBookmarkDisabled() returns true", async () => {
      const { comp } = await renderComponent();
      comp.securityEnabled = false; // default; isAddBookmarkDisabled() → true

      comp.addBookmark();

      expect(DIALOG_SERVICE_MOCK.open).not.toHaveBeenCalled();
   });

   // 🔁 Regression-sensitive: when the dialog resolves with a bookmark model, the
   // component must send the STOMP add event — if it uses the wrong URI or skips the
   // result handler, new bookmarks are silently lost.
   it("should open dialog and send STOMP add-bookmark when dialog confirms", async () => {
      const result: any = { name: "NewBK", readOnly: false, type: 1 };
      DIALOG_SERVICE_MOCK.open.mockReturnValue({
         closed: of(null),
         close: vi.fn(),
         result: Promise.resolve(result),
      });
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.securityEnabled = true;
      comp.principal = "admin^^^host_org";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.addBookmark();

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/vs/bookmark/add-bookmark",
            expect.any(Object),
         );
      });
   });
});

// ---------------------------------------------------------------------------
// Group 4 — gotoBookmark [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — gotoBookmark()", () => {
   it("should send STOMP goto-bookmark directly when check=false (no deletion check)", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.vsBookmarkList = [];
      VS_CLIENT_MOCK.sendEvent.mockClear();
      const bk: any = { name: "BK1", owner: { name: "admin", orgID: null } };

      comp.gotoBookmark(bk, false);

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         "/events/vs/bookmark/goto-bookmark",
         expect.any(Object),
      );
   });

   // 🔁 Regression-sensitive: gotoBookmark(check=true) must query the server before
   // navigating. If the check is skipped, navigating to a deleted bookmark throws a
   // server-side error with no user feedback.
   it("should send STOMP goto-bookmark when check=true and bookmark is NOT deleted", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of("false"));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.vsBookmarkList = [];
      VS_CLIENT_MOCK.sendEvent.mockClear();
      const bk: any = { name: "BK1", owner: { name: "admin", orgID: null } };

      comp.gotoBookmark(bk, true);

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/vs/bookmark/goto-bookmark",
            expect.any(Object),
         );
      });
   });

   it("should show warning dialog and NOT send goto when check=true and bookmark IS deleted", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of("true"));
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();
      const bk: any = { name: "Gone", owner: { name: "admin", orgID: null } };

      comp.gotoBookmark(bk, true);

      await waitFor(() => {
         expect(MODAL_MOCK.open).toHaveBeenCalled();
      });
      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith(
         "/events/vs/bookmark/goto-bookmark",
         expect.any(Object),
      );
   });

   it("should mark the target bookmark as currentBookmark", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      const bk1: any = { name: "BK1", currentBookmark: true };
      const bk2: any = { name: "BK2", currentBookmark: false };
      comp.vsBookmarkList = [bk1, bk2];
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.gotoBookmark(bk2, false);

      expect(bk1.currentBookmark).toBe(false);
      expect(bk2.currentBookmark).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 5 — closeViewsheet (non-inTabs path) [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — closeViewsheet() non-inTabs path", () => {
   // 🔁 Regression-sensitive: the guard must use tabsHeight===0 (not inPortal or
   // preview) to determine the non-tabs path. If the condition is inverted,
   // closeViewsheet closes the ENTIRE session rather than the tab.
   it("should send STOMP close event when checkFormTables returns false", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of(false));
      const { comp } = await renderComponent({ tabsHeight: 0 });
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.closeViewsheet();

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/composer/viewsheet/close",
         );
      });
   });

   it("should emit closeClicked(true) after closing viewsheet", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of(false));
      const { comp } = await renderComponent({ tabsHeight: 0 });
      comp.runtimeId = "rt-test";
      const clicked: boolean[] = [];
      comp.closeClicked.subscribe((v: boolean) => clicked.push(v));
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.closeViewsheet();

      await waitFor(() => {
         expect(clicked).toContain(true);
      });
   });

   // 🔁 Regression-sensitive: when form tables exist, the user MUST be asked to
   // confirm. Skipping this dialog causes unsaved form data to be silently discarded.
   it("should show confirm dialog when checkFormTables returns true", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of(true));
      const { comp } = await renderComponent({ tabsHeight: 0 });
      comp.runtimeId = "rt-test";

      comp.closeViewsheet();

      await waitFor(() => {
         expect(MODAL_MOCK.open).toHaveBeenCalled();
      });
   });

   it("should close viewsheet after user confirms form-table dialog", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of(true));
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("ok"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent({ tabsHeight: 0 });
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.closeViewsheet();

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/composer/viewsheet/close",
         );
      });
   });

   it("should NOT close viewsheet when user cancels form-table dialog", async () => {
      MODEL_SERVICE_MOCK.getModel.mockReturnValue(of(true));
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("cancel"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent({ tabsHeight: 0 });
      comp.runtimeId = "rt-test";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.closeViewsheet();

      // Positive gate: wait until the modal has opened, which lets the
      // Promise.resolve("cancel") microtask settle before asserting the negative.
      await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith(
         "/events/composer/viewsheet/close",
      );
   });
});

// ---------------------------------------------------------------------------
// Group 6 — processMessageCommand CONFIRM [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processMessageCommand() CONFIRM type", () => {
   // 🔁 Regression-sensitive: CONFIRM messages must open a dialog — they are used
   // to ask permission before overwriting shared resources. Ignoring them silently
   // bypasses server-enforced user consent.
   it("should open confirm dialog for CONFIRM type", async () => {
      const { comp } = await renderComponent();

      comp.processMessageCommand({ type: "CONFIRM", message: "Overwrite?" } as any);

      expect(MODAL_MOCK.open).toHaveBeenCalled();
   });

   it("should send events with confirmed=true when user clicks ok", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("ok"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent();
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.processMessageCommand({
         type: "CONFIRM",
         message: "Are you sure?",
         events: { "/events/vs/someAction": { someData: true } },
      } as any);

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/vs/someAction",
            expect.objectContaining({ someData: true, confirmed: true }),
         );
      });
   });

   // 🔁 Regression-sensitive: cancelling a CONFIRM must send confirmed=false for
   // events that have confirmEvent=true. If this is skipped, the server waits
   // forever for the cancelled confirmation reply.
   it("should send events with confirmed=false when user clicks cancel (confirmEvent=true)", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("cancel"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent();
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.processMessageCommand({
         type: "CONFIRM",
         message: "Are you sure?",
         events: { "/events/vs/someAction": { someData: true, confirmEvent: true } },
      } as any);

      await waitFor(() => {
         expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
            "/events/vs/someAction",
            expect.objectContaining({ confirmed: false }),
         );
      });
   });

   it("should NOT send events on cancel when confirmEvent is falsy", async () => {
      MODAL_MOCK.open.mockImplementation(() => ({
         result: Promise.resolve("cancel"),
         componentInstance: { onCommit: new Subject<string>() },
         close: vi.fn(),
         dismiss: vi.fn(),
      }));
      const { comp } = await renderComponent();
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.processMessageCommand({
         type: "CONFIRM",
         message: "Are you sure?",
         events: { "/events/vs/someAction": { someData: true, confirmEvent: false } },
      } as any);

      // Positive gate: wait until the modal has opened, which lets the
      // Promise.resolve("cancel") microtask settle before asserting the negative.
      await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
      expect(VS_CLIENT_MOCK.sendEvent).not.toHaveBeenCalledWith(
         "/events/vs/someAction",
         expect.any(Object),
      );
   });
});

// ---------------------------------------------------------------------------
// Group 7 — processMessageCommand PROGRESS [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processMessageCommand() PROGRESS type", () => {
   it("should send all events from the command immediately", async () => {
      const { comp } = await renderComponent();
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.processMessageCommand({
         type: "PROGRESS",
         message: "Loading…",
         events: { "/events/vs/checkMV": { id: "mv1" } },
      } as any);

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         "/events/vs/checkMV",
         expect.objectContaining({ id: "mv1" }),
      );
   });

   it("should open progress dialog when event key contains 'checkMV'", async () => {
      const { comp } = await renderComponent();

      comp.processMessageCommand({
         type: "PROGRESS",
         message: "Building MV…",
         events: { "/events/vs/checkMV": {} },
      } as any);

      expect(MODAL_MOCK.open).toHaveBeenCalled();
   });

   it("should NOT open progress dialog when no event key contains 'checkMV'", async () => {
      const { comp } = await renderComponent();

      comp.processMessageCommand({
         type: "PROGRESS",
         message: "Loading…",
         events: { "/events/vs/someOther": {} },
      } as any);

      expect(MODAL_MOCK.open).not.toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 8 — processRemoveVSObjectCommand [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processRemoveVSObjectCommand()", () => {
   function makeObj(name: string): VSObjectModel {
      return {
         absoluteName: name,
         objectType: "VSChart",
         visible: true,
         objectFormat: { top: 0, left: 0, width: 100, height: 100 } as any,
      } as unknown as VSObjectModel;
   }

   // 🔁 Regression-sensitive: vsObjects and vsObjectActions must be kept in sync.
   // If one array is spliced without the other, subsequent action lookups by index
   // return the wrong action for the wrong object.
   it("should remove the named object from both vsObjects and vsObjectActions", async () => {
      const { comp } = await renderComponent();
      const chart = makeObj("Chart1");
      const table = makeObj("Table1");
      comp.vsObjects = [chart, table];
      comp.vsObjectActions = [{ label: "chart-actions" }, { label: "table-actions" }] as any[];

      comp.processRemoveVSObjectCommand({ name: "Table1" });

      expect(comp.vsObjects).toHaveLength(1);
      expect(comp.vsObjects[0].absoluteName).toBe("Chart1");
      expect(comp.vsObjectActions).toHaveLength(1);
   });

   it("should NOT remove any object when the name is not found", async () => {
      const { comp } = await renderComponent();
      comp.vsObjects = [makeObj("Chart1")];
      comp.vsObjectActions = [{} as any];

      comp.processRemoveVSObjectCommand({ name: "NoSuchObject" });

      expect(comp.vsObjects).toHaveLength(1);
   });

   // 🔁 Regression-sensitive: selectedActions must be cleared when the selected
   // assembly is removed. If not cleared, the mini-toolbar renders stale action
   // buttons for a non-existent object.
   it("should clear selectedActions when the removed object was selected", async () => {
      const { comp } = await renderComponent();
      const chart = makeObj("Chart1");
      comp.vsObjects = [chart];
      comp.vsObjectActions = [{} as any];
      comp.selectedActions = { getModel: () => ({ absoluteName: "Chart1" }) } as any;

      comp.processRemoveVSObjectCommand({ name: "Chart1" });

      expect(comp.selectedActions).toBeNull();
   });

   it("should NOT clear selectedActions when a different object is removed", async () => {
      const { comp } = await renderComponent();
      const chart = makeObj("Chart1");
      const table = makeObj("Table1");
      comp.vsObjects = [chart, table];
      comp.vsObjectActions = [{} as any, {} as any];
      const actions: any = { getModel: () => ({ absoluteName: "Chart1" }) };
      comp.selectedActions = actions;

      comp.processRemoveVSObjectCommand({ name: "Table1" });

      expect(comp.selectedActions).toBe(actions);
   });

   // 🔁 Regression-sensitive (Bug #76036): processAddVSObjectCommand recreates the actions
   // object for EVERY assembly, not just the updated one, and the assembly components
   // re-subscribe to their new instance. If selectedActions is not re-pointed at the new
   // instance, the mobile toolbar keeps firing events on an orphaned emitter and its
   // buttons silently do nothing.
   it("should re-point selectedActions after an update to a DIFFERENT assembly", async () => {
      const { comp } = await renderComponent();
      const chart = makeObj("Chart1");
      const text = makeObj("Text1");
      const staleChartActions: any = { getModel: () => ({ absoluteName: "Chart1" }) };
      comp.vsObjects = [chart, text];
      comp.vsObjectActions = [staleChartActions, {} as any];
      comp.selectedActions = staleChartActions;

      const freshChartActions: any = { getModel: () => ({ absoluteName: "Chart1" }) };
      ASSEMBLY_ACTION_FACTORY_MOCK.createActions.mockImplementation((model: any) =>
         model?.absoluteName === "Chart1" ? freshChartActions : {});

      comp.processAddVSObjectCommand(
         { name: "Text1", model: { ...text, genTime: 1 } } as any);

      expect(comp.vsObjectActions[0]).toBe(freshChartActions);
      expect(comp.selectedActions).toBe(freshChartActions);
   });

   it("should leave selectedActions alone when the selected assembly is gone", async () => {
      const { comp } = await renderComponent();
      const text = makeObj("Text1");
      const orphaned: any = { getModel: () => ({ absoluteName: "Chart1" }) };
      comp.vsObjects = [text];
      comp.vsObjectActions = [{} as any];
      comp.selectedActions = orphaned;

      comp.processAddVSObjectCommand(
         { name: "Text1", model: { ...text, genTime: 1 } } as any);

      expect(comp.selectedActions).toBe(orphaned);
   });

   it("should emit onLoadingStateChanged(false) when globalLoadingIndicator=true", async () => {
      const { comp } = await renderComponent();
      comp.vsObjects = [makeObj("Chart1")];
      comp.vsObjectActions = [{} as any];
      comp.globalLoadingIndicator = true;
      const states: any[] = [];
      comp.onLoadingStateChanged.subscribe((v: any) => states.push(v));

      comp.processRemoveVSObjectCommand({ name: "Chart1" });

      expect(states).toHaveLength(1);
      expect(states[0]).toEqual({ name: "Chart1", loading: false });
   });
});

// ---------------------------------------------------------------------------
// Group 8b — processAddVSObjectCommand: selectedActions resync [Risk 3]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processAddVSObjectCommand() selectedActions resync", () => {
   function makeObj(name: string, objectType: string = "VSChart"): VSObjectModel {
      return {
         absoluteName: name,
         objectType,
         visible: true,
         objectFormat: { top: 0, left: 0, width: 100, height: 100 } as any,
      } as unknown as VSObjectModel;
   }

   async function setup() {
      const { comp } = await renderComponent();
      // processAddVSObjectCommand touches these collaborators; the shared fixtures only
      // stub the members needed by other groups.
      (comp as any).dataTipService.registerDataTip = vi.fn();
      (comp as any).dataTipService.registerDataTipVisible = vi.fn();
      (comp as any).dataTipService.clearDataTipChild = vi.fn();
      (comp as any).popComponentService.registerPopComponent = vi.fn();
      (comp as any).popComponentService.registerPopComponentVisible = vi.fn();
      (comp as any).calculateAllAssemblyBounds = vi.fn();
      ASSEMBLY_ACTION_FACTORY_MOCK.createActions.mockImplementation((model: any) => ({
         getModel: () => model,
         menuActions: [],
         toolbarActions: [],
      }));
      return comp;
   }

   // 🔁 Regression-sensitive: processAddVSObjectCommand rebuilds the WHOLE
   // vsObjectActions array, so the actions instance for the selected assembly is
   // replaced even when the command targets a different assembly. The assembly
   // component re-subscribes to the new instance via its [actions] input; if
   // selectedActions still points at the old instance, the mobile toolbar buttons
   // emit onAssemblyActionEvent to nobody and appear dead.
   // Repro: mobile → select a selection value (refreshes the filtered chart) →
   // tap Sort in the mobile toolbar → nothing happens.
   it("should re-point selectedActions when a DIFFERENT assembly is refreshed", async () => {
      const comp = await setup();
      const selection = makeObj("SelectionList1", "VSSelectionList");
      const chart = makeObj("Chart1");
      comp.vsObjects = [selection, chart];
      const staleActions: any = { getModel: () => selection, menuActions: [], toolbarActions: [] };
      comp.vsObjectActions = [staleActions, { getModel: () => chart } as any];
      comp.selectedActions = staleActions;

      comp.processAddVSObjectCommand({ name: "Chart1", model: makeObj("Chart1") } as any);

      expect(comp.selectedActions).not.toBe(staleActions);
      expect(comp.selectedActions).toBe(comp.vsObjectActions[0]);
      expect(comp.selectedActions.getModel().absoluteName).toBe("SelectionList1");
   });

   it("should re-point selectedActions when the SELECTED assembly is refreshed", async () => {
      const comp = await setup();
      const selection = makeObj("SelectionList1", "VSSelectionList");
      comp.vsObjects = [selection];
      const staleActions: any = { getModel: () => selection, menuActions: [], toolbarActions: [] };
      comp.vsObjectActions = [staleActions];
      comp.selectedActions = staleActions;

      comp.processAddVSObjectCommand({
         name: "SelectionList1",
         model: makeObj("SelectionList1", "VSSelectionList"),
      } as any);

      expect(comp.selectedActions).toBe(comp.vsObjectActions[0]);
      expect(comp.selectedActions).not.toBe(staleActions);
   });

   it("should leave selectedActions null when nothing is selected", async () => {
      const comp = await setup();
      comp.vsObjects = [makeObj("Chart1")];
      comp.vsObjectActions = [{ getModel: () => makeObj("Chart1") } as any];
      comp.selectedActions = null;

      comp.processAddVSObjectCommand({ name: "Chart1", model: makeObj("Chart1") } as any);

      expect(comp.selectedActions).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 8c — selectedAssemblies remap on vsObjects position changes [Risk 2]
// ---------------------------------------------------------------------------

// 🔁 Regression-sensitive (Bug #79420): selectedAssemblies holds positions in vsObjects.
// Every writer that shifts positions (RemoveVSObjectCommand splice, VSGroupContainer
// unshift, reopenExpiredViewsheet clear) must remap it, or the selection silently moves
// to another object and the Delete key removes an annotation the user never selected.
describe("ViewerAppComponent — selectedAssemblies follow vsObjects position changes", () => {
   function obj(name: string, type: string): VSObjectModel {
      return {
         absoluteName: name,
         objectType: type,
         visible: true,
         objectFormat: { top: 0, left: 0, width: 100, height: 100 } as any,
      } as unknown as VSObjectModel;
   }

   // 10 objects: AnnoA@3, AnnoB@5, AnnoC@7, the rest charts
   function layout(): VSObjectModel[] {
      const names = ["C0", "C1", "C2", "AnnoA", "C4", "AnnoB", "C6", "AnnoC", "C8", "C9"];
      return names.map(n => obj(n, n.startsWith("Anno") ? "VSAnnotation" : "VSChart"));
   }

   async function setup() {
      const { comp, fixture } = await renderComponent();
      const c: any = comp;
      // keep the array reference shared with vsInfo, as the real viewer does
      c.vsObjects.splice(0, c.vsObjects.length, ...layout());
      c.vsObjectActions = c.vsObjects.map((o: any) => ({ getModel: () => o }));
      c.popComponentService.getPopComponent = vi.fn().mockReturnValue(null);
      (SELECTION_MOBILE_SERVICE_MOCK as any).toggleSelectionMaxMode = vi.fn();
      return { c, fixture };
   }

   function click(c: any, i: number, ctrl = false) {
      const ev: any = { ctrlKey: ctrl, button: 0, target: document.body };
      c.selectAssembly([i, c.vsObjectActions[i], ev]);
   }

   // global RemoveVSObjectCommand through the real CommandProcessor dispatch
   function remove(name: string) {
      commandsSubject.next({ type: "RemoveVSObjectCommand", command: { name } });
   }

   function pressDelete(fixture: any) {
      const ev = new KeyboardEvent("keyup", { bubbles: true });
      Object.defineProperty(ev, "keyCode", { get: () => 46 });
      fixture.nativeElement.dispatchEvent(ev);
   }

   function sentNames(): string[][] {
      return VS_CLIENT_MOCK.sendEvent.mock.calls
         .filter((call: any[]) => call[0] === RemoveAnnotationEvent.REMOVE_ANNOTATION_URI)
         .map((call: any[]) => call[1].names);
   }

   function selectedNames(c: any): string[] {
      return (c.selectedAssemblies || []).map((i: number) => c.vsObjects[i]?.absoluteName);
   }

   it("should leave an empty selection after an ascending multi-select delete", async () => {
      const { c, fixture } = await setup();
      click(c, 3);
      click(c, 5, true);

      pressDelete(fixture);
      expect(sentNames()).toEqual([["AnnoA", "AnnoB"]]);
      // the server removes the annotations in event order
      sentNames()[0].forEach(remove);

      expect(c.selectedAssemblies).toEqual([]);
   });

   it("should not remove an unselected annotation on a second Delete", async () => {
      const { c, fixture } = await setup();
      click(c, 3);
      click(c, 5, true);
      pressDelete(fixture);
      sentNames()[0].forEach(remove);

      pressDelete(fixture);

      expect(sentNames()).toEqual([["AnnoA", "AnnoB"]]);
      expect(c.vsObjects.map((o: any) => o.absoluteName)).toContain("AnnoC");
   });

   it("should leave an empty selection after a descending multi-select delete", async () => {
      const { c, fixture } = await setup();
      click(c, 5);
      click(c, 3, true);

      pressDelete(fixture);
      sentNames()[0].forEach(remove);

      expect(c.selectedAssemblies).toEqual([]);
   });

   it("should keep the selection on the same annotation when lower objects are removed", async () => {
      const { c, fixture } = await setup();
      click(c, 5); // AnnoB

      remove("C1");
      remove("C2");

      expect(selectedNames(c)).toEqual(["AnnoB"]);
      pressDelete(fixture);
      expect(sentNames()).toEqual([["AnnoB"]]);
   });

   it("should keep the selection on the same annotation when the object just before it is removed", async () => {
      const { c } = await setup();
      click(c, 5); // AnnoB
      const before = c.selectedAssemblies;

      remove("C4");

      expect(selectedNames(c)).toEqual(["AnnoB"]);
      // VSViewsheetComponent only reacts to a new array reference
      expect(c.selectedAssemblies).not.toBe(before);
   });

   it("should not move the selection when a higher object is removed", async () => {
      const { c } = await setup();
      click(c, 3); // AnnoA
      click(c, 5, true); // AnnoB

      remove("C8");

      expect(selectedNames(c)).toEqual(["AnnoA", "AnnoB"]);
   });

   it("should keep the selection on the same object when a group container is unshifted", async () => {
      const { c } = await setup();
      click(c, 5); // AnnoB
      const before = c.selectedAssemblies;

      c.processAddVSObjectCommand({
         name: "Group1",
         model: { ...obj("Group1", "VSGroupContainer"), genTime: 1 },
      } as any);

      expect(c.vsObjects[0].absoluteName).toBe("Group1");
      expect(selectedNames(c)).toEqual(["AnnoB"]);
      expect(c.selectedAssemblies).not.toBe(before);
   });

   it("should clear the selection when an expired viewsheet is reopened", async () => {
      const { c } = await setup();
      click(c, 5);
      c.openViewsheet = vi.fn();
      c.openPreviewViewsheet = vi.fn();

      c.reopenExpiredViewsheet();

      expect(c.vsObjects).toHaveLength(0);
      expect(c.selectedAssemblies).toBeNull();
      expect(c.selectedActions).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 9 — cancelViewsheetLoading [Risk 2]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — cancelViewsheetLoading()", () => {
   it("should set cancelled=true", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-cancel";

      comp.cancelViewsheetLoading();

      expect(comp.cancelled).toBe(true);
   });

   it("should call assetLoadingService.setLoading with false", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-cancel";
      comp.assetId = "128^4096^__NULL__^TestVS^host_org";

      comp.cancelViewsheetLoading();

      expect(ASSET_LOADING_SERVICE_MOCK.setLoading).toHaveBeenCalledWith(
         expect.any(String),
         false,
      );
   });

   // 🔁 Regression-sensitive: the STOMP cancel event must include the runtimeId.
   // A missing runtimeId causes the server to cancel the wrong viewsheet loading.
   it("should send STOMP cancelViewsheet event with runtimeId", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-cancel";
      VS_CLIENT_MOCK.sendEvent.mockClear();

      comp.cancelViewsheetLoading();

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         "/events/composer/viewsheet/cancelViewsheet",
         expect.objectContaining({ runtimeViewsheetId: "rt-cancel" }),
      );
   });
});

// ---------------------------------------------------------------------------
// Group 10 — setServerUpdateInterval / clearServerUpdateInterval [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — setServerUpdateInterval() / clearServerUpdateInterval()", () => {
   it("should NOT create a heartbeat when updateEnabled=false", async () => {
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-test";
      comp.updateEnabled = false;

      comp.setServerUpdateInterval();

      expect(HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat).not.toHaveBeenCalled();
   });

   it("should create a heartbeat keyed on runtimeId when updateEnabled=true", async () => {
      const heartbeatSubject = new Subject<void>();
      HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat.mockReturnValue(heartbeatSubject);
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-upd";
      comp.updateEnabled = true;

      comp.setServerUpdateInterval();

      expect(HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat).toHaveBeenCalledWith(
         "rt-upd-viewsheet-update",
         expect.any(Number),
      );
   });

   it("should send TOUCH_ASSET event when heartbeat ticks", async () => {
      const heartbeatSubject = new Subject<void>();
      HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat.mockReturnValue(heartbeatSubject);
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-upd";
      comp.updateEnabled = true;
      comp.setServerUpdateInterval();
      VS_CLIENT_MOCK.sendEvent.mockClear();

      heartbeatSubject.next();

      expect(VS_CLIENT_MOCK.sendEvent).toHaveBeenCalledWith(
         "/events/composer/touch-asset",
         expect.any(Object),
      );
   });

   // Server-side update re-sends every object, which resets a value the user is typing.
   describe("while the user is entering a value", () => {
      async function startUpdates() {
         const heartbeatSubject = new Subject<void>();
         HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat.mockReturnValue(heartbeatSubject);
         const { comp, fixture } = await renderComponent();
         comp.runtimeId = "rt-upd";
         comp.updateEnabled = true;
         comp.setServerUpdateInterval();
         VS_CLIENT_MOCK.sendEvent.mockClear();

         const input = document.createElement("input");
         input.type = "number";
         fixture.nativeElement.appendChild(input);
         input.focus();

         return { comp, fixture, heartbeatSubject, input };
      }

      function touchSent(): boolean {
         return VS_CLIENT_MOCK.sendEvent.mock.calls
            .some((call: any[]) => call[0] === "/events/composer/touch-asset");
      }

      it("should skip the update while a text field has an unsubmitted value", async () => {
         const { heartbeatSubject, input } = await startUpdates();

         input.dispatchEvent(new Event("input", { bubbles: true }));
         heartbeatSubject.next();

         expect(touchSent()).toBe(false);
      });

      it("should update again after the value is submitted with Enter", async () => {
         const { heartbeatSubject, input } = await startUpdates();

         input.dispatchEvent(new Event("input", { bubbles: true }));
         input.dispatchEvent(new KeyboardEvent("keyup", { key: "Enter", bubbles: true }));
         heartbeatSubject.next();

         expect(touchSent()).toBe(true);
      });

      it("should update again after the text field loses focus", async () => {
         const { heartbeatSubject, input } = await startUpdates();

         input.dispatchEvent(new Event("input", { bubbles: true }));
         input.blur();
         heartbeatSubject.next();

         expect(touchSent()).toBe(true);
      });

      it("should keep updating when a text field only has focus", async () => {
         const { heartbeatSubject } = await startUpdates();

         heartbeatSubject.next();

         expect(touchSent()).toBe(true);
      });
   });

   it("should unsubscribe existing heartbeat when clearServerUpdateInterval is called", async () => {
      const unsubscribeSpy = vi.fn();
      const heartbeatSubject = new Subject<void>();
      HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat.mockReturnValue(heartbeatSubject);
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-upd";
      comp.updateEnabled = true;
      comp.setServerUpdateInterval();
      // private field — bypass needed to intercept the subscription
      (comp as any)["serverUpdateSubscription"].unsubscribe = unsubscribeSpy;

      comp.clearServerUpdateInterval();

      expect(unsubscribeSpy).toHaveBeenCalledOnce();
      expect((comp as any)["serverUpdateSubscription"]).toBeNull();
   });

   it("should use touchInterval (seconds) if set", async () => {
      const heartbeatSubject = new Subject<void>();
      HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat.mockReturnValue(heartbeatSubject);
      const { comp } = await renderComponent();
      comp.runtimeId = "rt-upd";
      comp.updateEnabled = true;
      comp.touchInterval = 30; // 30 seconds

      comp.setServerUpdateInterval();

      expect(HEARTBEAT_WORKER_SERVICE_MOCK.createHeartbeat).toHaveBeenCalledWith(
         "rt-upd-viewsheet-update",
         30000, // 30 * 1000
      );
   });
});

// ---------------------------------------------------------------------------
// Group 11 — onFullScreenChange [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — onFullScreenChange()", () => {
   it("should update fullScreen from fullScreenService.fullScreenMode", async () => {
      const { comp } = await renderComponent();
      FULL_SCREEN_SERVICE_MOCK.fullScreenMode = true;

      fullScreenChangeSubject.next();

      expect(comp.fullScreen).toBe(true);
   });

   it("should emit fullScreenChange with the new value", async () => {
      const { comp } = await renderComponent();
      const emitted: boolean[] = [];
      comp.fullScreenChange.subscribe((v: boolean) => emitted.push(v));
      FULL_SCREEN_SERVICE_MOCK.fullScreenMode = false;

      fullScreenChangeSubject.next();

      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toBe(false);
   });

   it("should not force a server refresh when the layout does not scale to the screen", async () => {
      const { comp } = await renderComponent();
      comp.scaleToScreen = false;
      const resize = vi.spyOn(comp, "onViewerRootResize").mockImplementation(() => {});

      fullScreenChangeSubject.next();

      expect(resize).not.toHaveBeenCalled();
   });

   it("should force a resize refresh when the layout scales to the screen", async () => {
      const { comp } = await renderComponent();
      comp.scaleToScreen = true;
      const resize = vi.spyOn(comp, "onViewerRootResize").mockImplementation(() => {});

      fullScreenChangeSubject.next();

      expect(resize).toHaveBeenCalledWith(true);
   });
});

// ---------------------------------------------------------------------------
// Group 12 — updateScrollLeft / processEmbedErrorCommand [baseline]
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — updateScrollLeft() / processEmbedErrorCommand()", () => {
   it("updateScrollLeft should delegate to pagingControlService.scrollLeftChange", async () => {
      const { comp } = await renderComponent();

      comp.updateScrollLeft(250);

      expect(PAGING_CONTROL_SERVICE_MOCK.scrollLeftChange).toHaveBeenCalledWith(250);
   });

   it("processEmbedErrorCommand should emit the error message via onEmbedError", async () => {
      const { comp } = await renderComponent();
      const errors: string[] = [];
      comp.onEmbedError.subscribe((msg: string) => errors.push(msg));

      comp.processEmbedErrorCommand({ message: "embed-failed" } as any);

      expect(errors).toHaveLength(1);
      expect(errors[0]).toBe("embed-failed");
   });
});

// ---------------------------------------------------------------------------
// Bug #81672 — processRefreshVSObjectCommand registers a newly set pop component
// ---------------------------------------------------------------------------

describe("ViewerAppComponent — processRefreshVSObjectCommand() pop relation", () => {
   function makeImage(popComponent?: string): VSObjectModel {
      return {
         absoluteName: "Image1",
         objectType: "VSImage",
         visible: true,
         popComponent,
         popLocation: popComponent ? "CENTER" : undefined,
         objectFormat: { top: 1, left: 2, width: 30, height: 40 } as any,
      } as unknown as VSObjectModel;
   }

   async function setup() {
      const { comp } = await renderComponent();
      (comp as any).popComponentService.registerPopComponent = vi.fn();
      (comp as any).popComponentService.setPopLocation = vi.fn();
      (comp as any).registerPopCompVisible = vi.fn();
      (comp as any).calculateAllAssemblyBounds = vi.fn();
      ASSEMBLY_ACTION_FACTORY_MOCK.createActions.mockImplementation((model: any) => ({
         getModel: () => model,
         menuActions: [],
         toolbarActions: [],
      }));
      comp.vsObjects = [makeImage()];
      comp.vsObjectActions = [{ getModel: () => makeImage() } as any];
      return comp;
   }

   it("should register the pop relation when a refresh carries a popComponent", async () => {
      const comp = await setup();

      comp.processRefreshVSObjectCommand({ info: makeImage("Gauge1") } as any);

      expect((comp as any).popComponentService.registerPopComponent).toHaveBeenCalledWith(
         "Gauge1", "Image1", 1, 2, 30, 40, "Image1", expect.anything(), undefined);
      expect((comp as any).popComponentService.setPopLocation).toHaveBeenCalledWith("CENTER");
      expect((comp as any).registerPopCompVisible).toHaveBeenCalledWith("Gauge1");
   });

   it("should not register anything when the refreshed object has no popComponent", async () => {
      const comp = await setup();

      comp.processRefreshVSObjectCommand({ info: makeImage() } as any);

      expect((comp as any).popComponentService.registerPopComponent).not.toHaveBeenCalled();
   });
});
