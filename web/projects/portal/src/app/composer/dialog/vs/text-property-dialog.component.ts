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
import { HttpClient } from "@angular/common/http";
import { Component, inject, Injector, Input, OnDestroy, OnInit } from "@angular/core";
import { UntypedFormGroup } from "@angular/forms";
import { Subscription } from "rxjs";
import { RichTitleDraft } from "../../../vsobjects/dialog/rich-title/rich-title-draft";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { TrapInfo } from "../../../common/data/trap-info";
import { UIContextService } from "../../../common/services/ui-context.service";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { TextPropertyDialogModel } from "../../data/vs/text-property-dialog-model";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { PropertyDialog } from "./property-dialog.component";
import { ApplyButtonComponent } from "../../../widget/slide-out/apply-button.component";
import { ClickableScriptPane } from "./clickable-script-pane.component";
import { DataOutputPane } from "./data-output-pane.component";
import { cardTitle, keepAdvanced, openCardAdvanced, takeAdvanced, titleKey } from "./kpi-card-advanced";
import { cardErrors } from "./kpi-card-checks";
import { awaitsColumns, newMemory } from "./kpi-card-memory";
import { KpiCardPane } from "./kpi-card-pane.component";
import { TextGeneralPane } from "./text-general-pane.component";
import { NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

const CHECK_TRAP_URI: string = "../api/composer/vs/text-property-dialog-model/checkTrap/";
// a key of its own: a normal Text has no Card tab to go back to
const CARD_TAB_KEY: string = "text-property-dialog-card";

@Component({
    selector: "text-property-dialog",
    templateUrl: "text-property-dialog.component.html",
    imports: [ModalHeaderComponent, EnterSubmitDirective, NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, TextGeneralPane, DataOutputPane, KpiCardPane, ClickableScriptPane, NgbNavOutlet, ApplyButtonComponent]
})
export class TextPropertyDialog extends PropertyDialog implements OnInit, OnDestroy {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: TextPropertyDialogModel;
   @Input() scriptTreeModel: ScriptPaneTreeModel;
   form: UntypedFormGroup;
   generalTab: string = "text-property-dialog-general-tab";
   scriptTab: string = "text-property-dialog-script-tab";
   cardTab: string = "text-property-dialog-card-tab";
   // opens the Card tab whatever tab was used last
   openToCard: boolean = false;
   // the card's settings are being worked out, so what would be sent isn't complete
   cardBusy: boolean = false;
   advancedFailed: boolean = false;
   private cardRequest: Subscription | null = null;
   private readonly injector = inject(Injector);
   readonly cardMemory = newMemory();
   formValid = () => this.form && this.form.valid && !this.cardInvalid && !this.cardBusy &&
      !this.awaitsColumns || this.layoutObject;

   public constructor(protected uiContextService: UIContextService,
                      protected trapService: VSTrapService,
                      protected propertyDialogService: PropertyDialogService)
   {
      super(uiContextService, trapService, propertyDialogService);
   }

   ngOnInit(): void {
      super.ngOnInit();
      this.form = new UntypedFormGroup({
         textGeneralForm: new UntypedFormGroup({})
      });
   }

   ngOnDestroy(): void {
      super.ngOnDestroy();
      this.cardRequest?.unsubscribe();
   }

   /** Opens the card's title as the present settings make it. */
   openAdvanced(): void {
      const pane = this.model.cardPaneModel;

      if(this.cardBusy || this.cardInvalid || this.awaitsColumns || !pane.marked) {
         return;
      }

      const sent = titleKey(pane);
      this.cardBusy = true;
      this.advancedFailed = false;
      this.cardRequest = cardTitle(this.injector.get(HttpClient), pane).subscribe({
         next: answer => {
            this.cardBusy = false;

            // another table was chosen meanwhile
            if(this.awaitsColumns) {
               this.advancedFailed = true;
               return;
            }

            // a field was changed meanwhile
            if(titleKey(pane) !== sent) {
               this.openAdvanced();
               return;
            }

            openCardAdvanced(
               { modelService: this.injector.get(ModelService), dialogService: this.injector.get(DialogService) },
               { runtimeId: this.runtimeId, assemblyName: this.assemblyName, variableValues: this.variableValues,
                 pane, data: this.model.dataOutputPaneModel, general: this.model.textGeneralPaneModel },
               answer.title, draft => this.takeDraft(draft));
         },
         error: () => {
            this.cardBusy = false;
            this.advancedFailed = true;
         }
      });
   }

   // the form is worked out anew from what Advanced hands back; nothing is saved yet
   private takeDraft(draft: RichTitleDraft): void {
      const pane = this.model.cardPaneModel;
      const sent = JSON.parse(JSON.stringify({ card: pane.card, restored: pane.restored }));
      this.cardBusy = true;
      this.cardRequest = cardTitle(this.injector.get(HttpClient), pane, draft).subscribe({
         next: answer => {
            this.cardBusy = false;
            takeAdvanced(pane, answer, sent);
         },
         error: () => {
            this.cardBusy = false;
            keepAdvanced(pane, draft, sent);
         }
      });
   }

   get defaultTab(): string {
      if(this.openToScript) {
         return this.scriptTab;
      }

      if(!this.cardMode) {
         return this.uiContextService.getDefaultTab("text-property-dialog", this.generalTab);
      }

      // the print layout has nothing but General
      return this.layoutObject ? this.generalTab : this.openToCard ? this.cardTab :
         this.uiContextService.getDefaultTab(CARD_TAB_KEY, this.cardTab);
   }

   set defaultTab(tab: string) {
      this.uiContextService.setDefaultTab(this.cardMode ? CARD_TAB_KEY : "text-property-dialog", tab);
   }

   get cardMode(): boolean {
      return !!this.model?.cardPaneModel;
   }

   get cardInvalid(): boolean {
      return this.cardMode && Object.keys(cardErrors(this.model.cardPaneModel.card)).length > 0;
   }

   // the card has no value until the columns of its new table are known
   private get awaitsColumns(): boolean {
      return this.cardMode && awaitsColumns(this.cardMemory, this.model.cardPaneModel.card);
   }

   private checkTrap(isApply: boolean, collapse: boolean = false): void {
      const trapInfo = new TrapInfo(CHECK_TRAP_URI, this.assemblyName, this.runtimeId,
         this.model);

      const payload = {collapse: collapse, result: this.model};
      const submit = () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(this.model);

      this.trapService.checkTrap(trapInfo, submit, () => {}, submit);
   }

   protected closing(isApply: boolean, collapse: boolean = false) {
      this.checkTrap(isApply, collapse);
   }

   protected getScripts(): string[] {
      return [this.model.clickableScriptPaneModel.scriptExpression,
              this.model.clickableScriptPaneModel.onClickExpression];
   }
}
