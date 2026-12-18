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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { FormGroup, UntypedFormGroup } from "@angular/forms";
import { AxisPropertyDialogModel } from "../model/dialog/axis-property-dialog-model";
import { UIContextService } from "../../common/services/ui-context.service";
import { ApplyButtonComponent } from "../../widget/slide-out/apply-button.component";
import { AliasPane } from "./alias-pane.component";
import { AxisLinePane } from "./axis-line-pane.component";
import { AxisLabelPane } from "./axis-label-pane.component";
import { NgbNav, NgbNavItem, NgbNavItemRole, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "axis-property-dialog",
    templateUrl: "axis-property-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    NgbNav,
    NgbNavItem,
    NgbNavItemRole,
    NgbNavLink,
    NgbNavLinkBase,
    NgbNavContent,
    AxisLabelPane,
    AxisLinePane,
    AliasPane,
    NgbNavOutlet,
    ApplyButtonComponent
]
})
export class AxisPropertyDialog {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() axisType: string;
   @Input() model: AxisPropertyDialogModel;
   form: UntypedFormGroup;
   formValid = () => this.isValid();
   @Output() onCommit: EventEmitter<AxisPropertyDialogModel> =
      new EventEmitter<AxisPropertyDialogModel>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @Output() onApply = new EventEmitter<{collapse: boolean, result: any}>();

   public constructor(private uiContextService: UIContextService) {
      this.form = new UntypedFormGroup({
         lineForm: new UntypedFormGroup({})
      });
   }

   get lineForm(): UntypedFormGroup {
      return this.form?.get("lineForm") as UntypedFormGroup;
   }

   get incrementValid(): boolean {
      const minor = this.model.axisLinePaneModel.minorIncrement;
      const increment = this.model.axisLinePaneModel.increment;

      if(minor == null && increment == null) {
         return true;
      }

      return isNaN(minor) || <any> minor == "" || isNaN(increment) ||
         <any> increment == "" || Number(minor) < Number(increment);
   }

   get minmaxValid(): boolean {
      const minimum = this.model.axisLinePaneModel.minimum;
      const maximum = this.model.axisLinePaneModel.maximum;

      if(minimum == null || maximum == null) {
         return true;
      }

      // a Gantt time axis bounds are yyyy-MM-dd dates, which sort as strings
      const datePattern = /^\d{4}-\d{2}-\d{2}$/;

      if(datePattern.test(String(minimum)) && datePattern.test(String(maximum))) {
         return String(minimum) <= String(maximum);
      }

      return isNaN(minimum) || <any> minimum == "" || isNaN(maximum) ||
         <any> maximum == "" || Number(minimum) < Number(maximum);
   }

   close(): void {
      this.onCancel.emit("cancel");
   }

   ok(): void {
      this.onCommit.emit(this.model);
   }

   apply(event: boolean): void {
      this.onApply.emit({collapse: event, result: this.model});
   }

   /**
    * Why OK and Apply are disabled, "" when they are not. The single predicate of the dialog:
    * isValid() is true exactly when this is empty, and OK, Apply and Enter all use it. The
    * first failing value in the order of the Line tab is named, a relation after its fields.
    */
   get footerReason(): string {
      const line = this.lineForm;

      if(line?.get("minimum")?.invalid) {
         return "_#(js:Line tab: minimum is out of range.)";
      }

      if(line?.get("maximum")?.invalid) {
         return "_#(js:Line tab: maximum is out of range.)";
      }

      if(!this.minmaxValid) {
         return "_#(js:Line tab: maximum must be greater than minimum.)";
      }

      if(line?.get("majorIncrement")?.invalid) {
         return "_#(js:Line tab: major increment must be greater than 0 and at most 2147483647.)";
      }

      if(line?.get("minorIncrement")?.invalid) {
         return "_#(js:Line tab: minor increment must be greater than 0 and at most 2147483647.)";
      }

      if(!this.incrementValid) {
         return "_#(js:Line tab: major increment must be larger than the minor increment.)";
      }

      if(this.form.invalid) {
         return "_#(js:Line tab: a value is not valid.)";
      }

      return "";
   }

   isValid(): boolean {
      return this.footerReason === "";
   }

   get defaultTab(): string {
      const defTab =
         this.uiContextService.getDefaultTab("axis-property-dialog", "labelTab");

      if(defTab === "aliasTab" && (this.model.linear || !this.model.aliasSupported)) {
         return "labelTab";
      }

      return defTab;
   }

   set defaultTab(tab: string) {
      this.uiContextService.setDefaultTab("axis-property-dialog", tab);
   }
}
