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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../../common/util/component-tool";
import { KpiCardLayout, KpiCardPaneModel } from "../../data/vs/kpi-card-model";

/** The four layouts; it asks before one that would undo what was made in Advanced. */
@Component({
   selector: "kpi-card-layouts",
   templateUrl: "kpi-card-layouts.component.html",
   styleUrls: ["kpi-card-layouts.component.scss"]
})
export class KpiCardLayouts {
   @Input() pane: KpiCardPaneModel;
   // an answer from Advanced is awaited, whose edits another layout would undo unasked
   @Input() busy: boolean = false;
   @Output() layoutChange = new EventEmitter<KpiCardLayout>();
   private asking: boolean = false;

   // each picture is made of bars, by the class of its parts
   readonly layouts: { value: KpiCardLayout, label: string, parts: string[] }[] = [
      { value: "TREND_BESIDE", label: "_#(js:composer.vs.kpiCard.layout.trendBeside)",
        parts: ["label", "value", "change", "trend"] },
      { value: "TREND_BELOW", label: "_#(js:composer.vs.kpiCard.layout.trendBelow)",
        parts: ["label", "value", "trend"] },
      { value: "CHANGE_BESIDE", label: "_#(js:composer.vs.kpiCard.layout.changeBeside)",
        parts: ["label", "value", "change"] },
      { value: "CENTRED", label: "_#(js:composer.vs.kpiCard.layout.centred)",
        parts: ["label", "value", "change"] }
   ];

   constructor(private modal: NgbModal) {
   }

   // another layout is built anew; its base keeps the edits, so the first one brings them back
   private get losesEdits(): boolean {
      return this.pane.edited && this.pane.card.layout === this.pane.baseCard.layout;
   }

   async choose(layout: KpiCardLayout): Promise<void> {
      if(this.busy || this.asking || layout === this.pane.card.layout) {
         return;
      }

      if(!this.losesEdits || await this.confirm()) {
         this.layoutChange.emit(layout);
      }
   }

   private async confirm(): Promise<boolean> {
      this.asking = true;

      try {
         return await ComponentTool.showConfirmDialog(
            this.modal, "_#(js:Confirm)", "_#(js:composer.vs.kpiCard.layoutConfirm)", undefined, undefined,
            false, { focusSymbol: "cancel" }) === "ok";
      }
      catch(dismissed) {
         return false;
      }
      finally {
         this.asking = false;
      }
   }
}
