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
import { Injector } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { UntypedFormGroup } from "@angular/forms";
import { TitlePropPane } from "./title-prop-pane.component";
import { By } from "@angular/platform-browser";
import { ModelService } from "../../widget/services/model.service";
import { DialogService } from "../../widget/slide-out/dialog-service.service";
import { TableViewGeneralPaneModel } from "../model/table-view-general-pane-model";
import { TitlePropPaneModel } from "../model/title-prop-pane-model";
import { TABLE_TITLE } from "./rich-title/rich-title-capabilities";
import { draftFromPlain } from "./rich-title/rich-title-draft-ops";
import { RichTitleDialogResult } from "./rich-title/rich-title-dialog.component";
import { TableViewGeneralPane } from "./table-view-general-pane.component";

function paneModel(title: Partial<TitlePropPaneModel> = {}): TableViewGeneralPaneModel {
   return {
      generalPropPaneModel: { enabled: "True", basicGeneralPaneModel: {} },
      titlePropPaneModel: { visible: true, title: "Plain", richTitleMarked: true, ...title },
      tableStylePaneModel: {},
      sizePositionPaneModel: {
         top: 0, left: 0, width: 640, height: 300, container: false, locked: false,
         titleHeight: 41, cellHeight: 0, titleHeightFollowsDensity: false
      },
      paddingPaneModel: { top: 1, left: 2, bottom: 3, right: 4 },
      cellPaddingPaneModel: { top: 9, left: 9, bottom: 9, right: 9 },
      showMaxRows: false, showSubmitOnChange: false
   } as any;
}

function result(over: Partial<RichTitleDialogResult>): RichTitleDialogResult {
   return { draft: null, toPlain: false, plainValue: null, flatText: null, ...over };
}

describe("TableViewGeneralPane rich title", () => {
   const modelService = {} as ModelService;
   const dialogService = {} as DialogService;
   const open = vi.fn();

   function pane(title: Partial<TitlePropPaneModel> = {}): TableViewGeneralPane {
      const injector = Injector.create({ providers: [
         { provide: ModelService, useValue: modelService },
         { provide: DialogService, useValue: dialogService }
      ] });
      const comp = new TableViewGeneralPane(injector);
      comp.openRichTitle = open;
      comp.vsId = "rt-1";
      comp.assemblyName = "Table1";
      comp.variableValues = ["v1"];
      comp.model = paneModel(title);
      return comp;
   }

   beforeEach(() => { open.mockReset(); });

   it("opens a table's dialog on the unsaved title and layout", () => {
      const comp = pane({ scriptSetsTitle: true, scriptRunNames: ["delta"] });
      comp.editRichTitle();

      const [deps, args] = open.mock.calls[0];
      expect(deps.modelService).toBe(modelService);
      expect(deps.dialogService).toBe(dialogService);
      expect(args).toEqual({
         runtimeId: "rt-1", objectId: "Table1", variableValues: ["v1"],
         capabilities: TABLE_TITLE,
         seed: {
            draft: draftFromPlain("Plain"), rich: false, scriptSetsTitle: true,
            scriptRunNames: ["delta"]
         },
         // the card's padding, not the cells'
         overrides: {
            width: 640, padding: { top: 1, left: 2, bottom: 3, right: 4 },
            userTitleHeight: true, titleHeight: 41
         }
      });
      expect(args.capabilities).toBe(TABLE_TITLE);
   });

   it("keeps the result until the property dialog's OK, and drops a set height once", () => {
      const comp = pane();
      const follow = vi.fn();
      comp.sizePositionPane = { titleHeightFollowChanged: follow } as any;
      const draft = draftFromPlain("A");
      open.mockImplementation((...a: any[]) => a[2](result({ draft, flatText: "A flat" })));

      comp.editRichTitle();
      const tp = comp.model.titlePropPaneModel;
      expect(tp.richTitle).toBe(draft);
      expect(tp.flatTitle).toBe("A flat");
      expect(tp.title).toBe("Plain");
      expect("hideColorLegend" in tp || "legendSymbols" in tp).toBe(false);
      expect(follow).toHaveBeenCalledTimes(1);
      expect(follow).toHaveBeenCalledWith(true);

      comp.editRichTitle();
      expect(open.mock.calls[1][1].seed).toEqual({ draft, rich: true });
      expect(follow).toHaveBeenCalledTimes(1);
   });

   it("converts to plain", () => {
      const comp = pane({ richTitle: draftFromPlain("old"), flatTitle: "old" });
      open.mockImplementation((...a: any[]) => a[2](
         result({ toPlain: true, plainValue: "Plain text" })));
      comp.editRichTitle();
      expect(comp.model.titlePropPaneModel).toEqual({
         visible: true, title: "Plain text", richTitleMarked: true, richTitle: null,
         flatTitle: null
      });
   });

   it("changes nothing when the title's dialog is cancelled", () => {
      const comp = pane({ richTitle: draftFromPlain("old"), flatTitle: "old" });
      const before = JSON.stringify(comp.model);
      comp.editRichTitle();
      expect(JSON.stringify(comp.model)).toBe(before);
   });

   it("has the button on a modern table only", () => {
      TestBed.configureTestingModule({ imports: [TableViewGeneralPane] });

      for(const richTitleMarked of [true, false, undefined]) {
         const fixture = TestBed.createComponent(TableViewGeneralPane);
         fixture.componentInstance.openRichTitle = open;
         fixture.componentInstance.form = new UntypedFormGroup({});
         fixture.componentInstance.model = paneModel({ richTitleMarked });
         fixture.detectChanges();
         const button: HTMLButtonElement =
            fixture.nativeElement.querySelector(".rich-title-button");
         expect(!!button).toBe(richTitleMarked === true);

         if(button) {
            expect(fixture.debugElement.query(By.directive(TitlePropPane))).not.toBeNull();
            fixture.componentInstance.editRichTitle = vi.fn();
            button.click();
            expect(fixture.componentInstance.editRichTitle).toHaveBeenCalledTimes(1);
            expect(fixture.componentInstance.sizePositionPane).toBeTruthy();
         }

         fixture.destroy();
      }
   });
});
