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
 * EditableObjectContainer — script and lock icons of a Line (#85044).
 * Renders the real template with the real LineActions; child components are dropped.
 */

import { NgIf } from "@angular/common";
import { ElementRef, NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { AssemblyActionFactory } from "../../../../vsobjects/action/assembly-action-factory.service";
import { LineActions } from "../../../../vsobjects/action/line-actions";
import { AdhocFilterService } from "../../../../vsobjects/objects/data-tip/adhoc-filter.service";
import { DataTipService } from "../../../../vsobjects/objects/data-tip/data-tip.service";
import { MiniToolbarService } from "../../../../vsobjects/objects/mini-toolbar/mini-toolbar.service";
import { SelectionContainerChildrenService } from "../../../../vsobjects/objects/selection/services/selection-container-children.service";
import { DragService } from "../../../../widget/services/drag.service";
import { ScaleService } from "../../../../widget/services/scale/scale-service";
import { DialogService } from "../../../../widget/slide-out/dialog-service.service";
import { Viewsheet } from "../../../data/vs/viewsheet";
import { LineAnchorService } from "../../../services/line-anchor.service";
import { ComposerObjectService } from "../composer-object.service";
import { ComposerVsSearchService } from "../composer-vs-search.service";
import { EditableObjectContainer } from "./editable-object-container.component";
import {
   makeComposerObjectService,
   makeComposerVsSearchService,
   makeDialogService,
   makeLineAnchorService,
   makeMiniToolbarService,
   makeScaleService,
   makeVsObjectModel,
} from "./editable-object-container.component.test-helpers";

interface LineEnds {
   startLeft: number;
   startTop: number;
   endLeft: number;
   endTop: number;
}

const HORIZONTAL: LineEnds = { startLeft: 0, startTop: 0, endLeft: 200, endTop: 0 };

function renderLine(extra: any = {}, ends: LineEnds = HORIZONTAL) {
   const model = Object.assign(makeVsObjectModel("VSLine", "Line1"),
      { script: "value = 1", locked: false }, ends, extra);
   const actions = new LineActions(model as any, { composer: true } as any);
   const events: string[] = [];
   actions.onAssemblyActionEvent.subscribe((e) => events.push(e.id));

   TestBed.overrideComponent(EditableObjectContainer, {
      set: { imports: [NgIf], schemas: [NO_ERRORS_SCHEMA] }
   });
   TestBed.configureTestingModule({
      providers: [
         { provide: MiniToolbarService, useValue: makeMiniToolbarService() },
         { provide: ElementRef, useValue: new ElementRef(document.createElement("div")) },
         { provide: ComposerObjectService, useValue: makeComposerObjectService() },
         { provide: ViewsheetClientService, useValue: {} },
         { provide: SelectionContainerChildrenService, useValue: {} },
         { provide: NgbModal, useValue: {} },
         { provide: DragService, useValue: {} },
         { provide: DataTipService, useValue: {} },
         { provide: AdhocFilterService, useValue: {} },
         { provide: DialogService, useValue: makeDialogService() },
         { provide: LineAnchorService, useValue: makeLineAnchorService() },
         { provide: AssemblyActionFactory, useValue: { createActions: () => actions } },
         { provide: ScaleService, useValue: makeScaleService() },
         { provide: ComposerVsSearchService, useValue: makeComposerVsSearchService() },
      ]
   });

   const fixture = TestBed.createComponent(EditableObjectContainer);
   fixture.componentInstance.viewsheet = new Viewsheet();
   fixture.componentInstance.vsObjectModel = model as any;

   const render = (selected: boolean = false) => {
      fixture.componentInstance.selected = selected;
      fixture.changeDetectorRef.markForCheck();
      fixture.detectChanges();
   };
   const box = () =>
      fixture.nativeElement.querySelector(".line-icons-position") as HTMLElement;
   const scriptIcon = () => box().querySelector(".javascript-icon") as HTMLElement;
   return { render, box, scriptIcon, events };
}

describe("EditableObjectContainer — Line icons", () => {
   it("shows the same clickable script icon as other objects", () => {
      const { render, scriptIcon, events } = renderLine();
      render(true);

      expect(scriptIcon()).not.toBeNull();
      expect(scriptIcon().classList).toContain("script-icon-position");
      expect(scriptIcon().style.left).toBe("");

      scriptIcon().click();
      expect(events).toEqual(["line edit-script"]);
   });

   it("shows no script icon for a Line without a script", () => {
      const { render, scriptIcon } = renderLine({ script: null });
      render(true);

      expect(scriptIcon()).toBeNull();
   });

   it("moves the script icon beside the lock icon of a selected locked Line", () => {
      const { render, box, scriptIcon } = renderLine({ locked: true });
      render(true);

      expect(box().querySelector(".lock-icon")).not.toBeNull();
      expect(scriptIcon().style.left).toBe("18px");
   });

   // start point is at (100, 100) + the line's own offset
   it.each([
      ["horizontal, rightward", HORIZONTAL, "105px"],
      ["horizontal, leftward", { startLeft: 200, startTop: 0, endLeft: 0, endTop: 0 }, "105px"],
      ["vertical, downward", { startLeft: 0, startTop: 0, endLeft: 0, endTop: 200 }, "105px"],
      ["vertical, upward", { startLeft: 0, startTop: 200, endLeft: 0, endTop: 0 }, "305px"],
      ["diagonal, up-right", { startLeft: 0, startTop: 200, endLeft: 200, endTop: 0 }, "305px"],
      ["diagonal, down-left", { startLeft: 200, startTop: 0, endLeft: 0, endTop: 200 }, "105px"],
      ["diagonal, up-left", { startLeft: 200, startTop: 200, endLeft: 0, endTop: 0 }, "305px"],
      ["diagonal, down-right", { startLeft: 0, startTop: 0, endLeft: 200, endTop: 200 }, "79px"],
   ])("keeps the icons off the line: %s", (_name, ends, top) => {
      const { render, box } = renderLine({}, ends as LineEnds);
      render();

      expect(box().style.top).toBe(top);
   });

   it("keeps the icons below the start point when there is no room above it", () => {
      const model = makeVsObjectModel("VSLine", "Line1");
      const { render, box } = renderLine(
         { objectFormat: { ...model.objectFormat, top: 10 } },
         { startLeft: 0, startTop: 0, endLeft: 200, endTop: 200 });
      render();

      expect(box().style.top).toBe("15px");
   });
});
