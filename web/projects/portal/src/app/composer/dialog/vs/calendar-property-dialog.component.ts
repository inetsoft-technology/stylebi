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
import { Component, OnInit, Input, Output, EventEmitter } from "@angular/core";
import { TrapInfo } from "../../../common/data/trap-info";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { CalendarPropertyDialogModel } from "../../data/vs/calendar-property-dialog-model";
import { CalendarGeneralPaneModel } from "../../data/vs/calendar-general-pane-model";
import { CalendarDataPaneModel } from "../../data/vs/calendar-data-pane-model";
import { CalendarAdvancedPaneModel } from "../../data/vs/calendar-advanced-pane-model";
import { VSAssemblyScriptPaneModel } from "../../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane-model";
import { TitlePropPaneModel } from "../../../vsobjects/model/title-prop-pane-model";
import { GeneralPropPaneModel } from "../../../vsobjects/model/general-prop-pane-model";
import { BasicGeneralPaneModel } from "../../../vsobjects/model/basic-general-pane-model";
import { UntypedFormGroup } from "@angular/forms";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { UIContextService } from "../../../common/services/ui-context.service";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { PropertyDialog } from "./property-dialog.component";
import { ApplyButtonComponent } from "../../../widget/slide-out/apply-button.component";
import { VSAssemblyScriptPane } from "../../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane.component";
import { CalendarAdvancedPane } from "./calendar-advanced-pane.component";
import { CalendarDataPane } from "./calendar-data-pane.component";
import { CalendarGeneralPane } from "./calendar-general-pane.component";
import { NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";
import { DATE_FIELD_MIN_WIDTH } from "../../gui/vs/editor/date-field-min-size";

const CHECK_TRAP_URI: string = "../api/composer/vs/calendar-property-dialog-model/checkTrap/";
const SINGLE_CALENDAR_MODE: number = 1;
const DOUBLE_CALENDAR_MODE: number = 2;
const CALENDAR_SHOW_TYPE: number = 1;
const DROPDOWN_SHOW_TYPE: number = 2;
const DEFAULT_HEIGHT = 20;

@Component({
    selector: "calendar-property-dialog",
    templateUrl: "calendar-property-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    NgbNav,
    NgbNavItem,
    NgbNavLink,
    NgbNavLinkBase,
    NgbNavContent,
    CalendarGeneralPane,
    CalendarDataPane,
    CalendarAdvancedPane,
    VSAssemblyScriptPane,
    NgbNavOutlet,
    ApplyButtonComponent
]
})
export class CalendarPropertyDialog extends PropertyDialog implements OnInit {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: CalendarPropertyDialogModel;
   @Input() scriptTreeModel: ScriptPaneTreeModel;
   @Output() onApply = new EventEmitter<{collapse: boolean, result: any}>();
   controller: string = "../api/composer/vs/calendar-property-dialog-model/";
   form: UntypedFormGroup;
   generalTab: string = "calendar-property-dialog-general-tab";
   scriptTab: string = "calendar-property-dialog-script-tab";
   formValid = () => this.form && this.form.valid;
   // the closed field height of this calendar (26 / 30 / 20), set by the action handler
   dateFieldHeight: number = 26;
   readonly dateFieldMinWidth: number = DATE_FIELD_MIN_WIDTH;

   public constructor(protected uiContextService: UIContextService,
                      protected propertyDialogService: PropertyDialogService,
                      protected trapService: VSTrapService)
   {
      super(uiContextService, trapService, propertyDialogService);
   }

   ngOnInit(): void {
      super.ngOnInit();
      this.initForm();
   }

   initForm(): void {
      this.form = new UntypedFormGroup({
         calendarGeneralPaneForm: new UntypedFormGroup({
            generalPropPaneForm: new UntypedFormGroup({})
         }),
         calendarAdvancedPaneForm: new UntypedFormGroup({})
      });
   }

   get defaultTab(): string {
      return this.openToScript ? this.scriptTab
         : this.uiContextService.getDefaultTab("calendar-property-dialog", this.generalTab);
   }

   set defaultTab(tab: string) {
      this.uiContextService.setDefaultTab("calendar-property-dialog", tab);
   }

   /** why OK and Apply are disabled, "" while they are not */
   get footerReason(): string {
      if(!this.form || this.form.valid) {
         return "";
      }

      const advanced = this.form.get("calendarAdvancedPaneForm") as UntypedFormGroup;
      const entries = advanced?.get("quickRangeEntries")?.errors?.quickRangeEntries;

      if(entries) {
         return entries;
      }

      if(advanced?.get("min")?.errors || advanced?.get("max")?.errors) {
         return "_#(js:date.common.dateValid)";
      }

      if(advanced?.get("minGreaterThankMax")?.errors) {
         return "_#(js:viewer.viewsheet.dateRange.maxMinWarning)";
      }

      return "_#(js:General tab: a value is not valid.)";
   }

   get dateField(): boolean {
      return this.model?.calendarAdvancedPaneModel?.dateControl === "field";
   }

   changeShowType(type: number) {
      // a Date field is the closed field whatever Show as says: nothing changes the height
      if(this.dateField) {
         return;
      }

      // default height when switching from dropdown mode is 9 rows
      this.model.calendarGeneralPaneModel.sizePositionPaneModel.height =
         type == DROPDOWN_SHOW_TYPE ? DEFAULT_HEIGHT : DEFAULT_HEIGHT * 9;
   }

   changeViewMode(mode: number) {
      // a Mode change of a Date field never changes the width or the height
      if(this.dateField) {
         return;
      }

      let width: number = this.model.calendarGeneralPaneModel.sizePositionPaneModel.width;
      width = mode == DOUBLE_CALENDAR_MODE ? width * 2 : Math.ceil(width / 2);
      this.model.calendarGeneralPaneModel.sizePositionPaneModel.width = width;
   }

   protected closing(isApply: boolean, collapse: boolean = false) {
      const payload = {collapse: collapse, result: this.model};

      const trapInfo = new TrapInfo(CHECK_TRAP_URI,
         this.model.calendarGeneralPaneModel.generalPropPaneModel.basicGeneralPaneModel.name,
         this.runtimeId, this.model);

      this.trapService.checkTrap(trapInfo,
         () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(this.model),
         () => {},
         () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(this.model)
      );
   }

   protected getScripts(): string[] {
      return [this.model.vsAssemblyScriptPaneModel.expression];
   }
}
