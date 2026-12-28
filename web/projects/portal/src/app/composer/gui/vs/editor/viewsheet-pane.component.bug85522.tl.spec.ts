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
 * Bug #85522: a table, crosstab or freehand table added to a viewsheet tab that
 * is not active stayed blank until Refresh.
 *
 * The inactive VSPane detaches change detection, so the component for the new
 * assembly was not created when the LoadTableDataCommand addressed to it arrived.
 * The child is a stub CommandProcessor standing in for the table component.
 */
import { Component, inject, Input, NgZone, NO_ERRORS_SCHEMA, OnDestroy, provideZoneChangeDetection } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { EMPTY, of } from "rxjs";

import { VSPane } from "./viewsheet-pane.component";
import { makeMocks } from "./viewsheet-pane.component.test-helpers";
import { AiAssistantService } from "../../../../../../../shared/ai-assistant/ai-assistant.service";
import { DownloadService } from "../../../../../../../shared/download/download.service";
import { AppInfoService } from "../../../../../../../shared/util/app-info.service";
import { VSBindingTreeService } from "../../../../binding/widget/binding-tree/vs-binding-tree.service";
import { ChatService } from "../../../../common/chat/chat.service";
import { AiAssistantDialogService } from "../../../../common/services/ai-assistant-dialog.service";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { CommandProcessor } from "../../../../common/viewsheet-client/command-processor";
import { ViewsheetClientService } from "../../../../common/viewsheet-client/viewsheet-client.service";
import { ViewsheetCommandMessage } from "../../../../common/viewsheet-client/viewsheet-command-message";
import { AssemblyActionFactory } from "../../../../vsobjects/action/assembly-action-factory.service";
import { DataTipService } from "../../../../vsobjects/objects/data-tip/data-tip.service";
import { DomService } from "../../../../widget/dom-service/dom.service";
import { DebounceService } from "../../../../widget/services/debounce.service";
import { DragService } from "../../../../widget/services/drag.service";
import { FontService } from "../../../../widget/services/font.service";
import { ModelService } from "../../../../widget/services/model.service";
import { ScaleService } from "../../../../widget/services/scale/scale-service";
import { DialogService } from "../../../../widget/slide-out/dialog-service.service";
import { ResizeHandlerService } from "../../resize-handler.service";
import { ComposerObjectService } from "../composer-object.service";

const loads: string[] = [];

@Component({ selector: "stub-table", template: "" })
class StubTable extends CommandProcessor implements OnDestroy {
   @Input() model: any;

   constructor() {
      super(inject(ViewsheetClientService), inject(NgZone));
   }

   getAssemblyName(): string {
      return this.model?.absoluteName;
   }

   processLoadTableDataCommand(command: any): void {
      loads.push(this.model.absoluteName);
      this.model.colCount = command.colCount;
   }

   ngOnDestroy(): void {
      this.cleanup();
   }
}

async function setup() {
   const mocks = makeMocks();
   const { fixture } = await render(VSPane, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [StubTable],
      componentProperties: { vs: mocks.vs, active: true },
      configureTestBed: testBed => testBed.overrideTemplate(VSPane,
         "<div #vsPane>@for (object of vs.vsObjects; track object.absoluteName) { <stub-table [model]='object'></stub-table> }</div>"),
      componentProviders: [
         { provide: ViewsheetClientService, useValue: mocks.vsClient },
         { provide: DialogService, useValue: mocks.dialogService },
         { provide: ChatService, useValue: { closeSession: vi.fn() } },
         { provide: DataTipService, useValue: { clearDataTips: vi.fn() } },
         { provide: AssemblyActionFactory, useValue: { stateProvider: null } },
         { provide: DebounceService, useValue: { debounce: vi.fn() } },
      ],
      providers: [
         { provide: AppInfoService, useValue: { getCurrentOrgInfo: () => of({ key: "o", value: "O" }) } },
         { provide: AiAssistantService, useValue: {} },
         { provide: AiAssistantDialogService, useValue: mocks.aiAssistantDialogService },
         { provide: NgbModal, useValue: mocks.modalService },
         { provide: ModelService, useValue: mocks.modelService },
         { provide: DragService, useValue: { registerDragDataListener: () => EMPTY } },
         { provide: DownloadService, useValue: {} },
         { provide: ScaleService, useValue: { setScale: vi.fn() } },
         { provide: UIContextService, useValue: {} },
         { provide: VSBindingTreeService, useValue: {} },
         { provide: ComposerObjectService, useValue: mocks.composerObjectService },
         { provide: ResizeHandlerService, useValue: { anyResizeSubject: EMPTY } },
         { provide: DomService, useValue: { requestRead: vi.fn() } },
         { provide: FontService, useValue: { defaultFont: "Roboto" } },
         provideHttpClient(),
         // as main.ts does
         provideZoneChangeDetection(),
      ],
   });

   const send = (assembly: string, type: string, command: any) =>
      mocks.commandSubject.next(new ViewsheetCommandMessage(assembly, type, command));
   const refreshTable = () => send(null, "RefreshVSObjectCommand",
      { info: { absoluteName: "T1", objectType: "VSTable", objectFormat: {} } });
   const loadTable = (colCount: number) => send("T1", "LoadTableDataCommand", { colCount });
   const setActive = (active: boolean) => {
      fixture.componentRef.setInput("active", active);
      fixture.detectChanges();
   };

   const addTable = () => send(null, "AddVSObjectCommand", { name: "T1",
      model: { absoluteName: "T1", objectType: "VSTable", objectFormat: {} } });

   return { mocks, addTable, refreshTable, loadTable, setActive };
}

describe("VSPane data commands after a refresh (Bug #85522)", () => {
   beforeEach(() => loads.length = 0);

   it("active pane: a table added by refresh receives the following LoadTableDataCommand", async () => {
      const { refreshTable, loadTable, setActive } = await setup();
      refreshTable();
      setActive(true);
      loadTable(1);

      expect(loads).toEqual(["T1"]);
   });

   it("inactive pane: a table added by refresh receives the following LoadTableDataCommand", async () => {
      const { refreshTable, loadTable, setActive } = await setup();
      setActive(false);
      refreshTable();
      loadTable(1);

      expect(loads).toEqual(["T1"]);
   });

   it("inactive pane: a table added by add receives the following LoadTableDataCommand", async () => {
      const { addTable, loadTable, setActive } = await setup();
      setActive(false);
      addTable();
      loadTable(1);

      expect(loads).toEqual(["T1"]);
   });

   it("inactive pane: an existing table's refreshed model is bound before the load is applied", async () => {
      const { mocks, refreshTable, loadTable, setActive } = await setup();
      refreshTable();
      setActive(true);
      loadTable(1);
      setActive(false);
      refreshTable();
      loadTable(2);
      setActive(true);

      expect((mocks.vs.vsObjects[0] as any).colCount).toBe(2);
   });
});
