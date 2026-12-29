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
import {
   Component,
   ElementRef,
   EventEmitter,
   Input,
   OnInit,
   Output,
   ViewChild
} from "@angular/core";
import { UntypedFormGroup } from "@angular/forms";
import { TrapInfo } from "../../../common/data/trap-info";
import { UIContextService } from "../../../common/services/ui-context.service";
import { VSTrapService } from "../../../vsobjects/util/vs-trap.service";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { GaugePropertyDialogModel } from "../../data/vs/gauge-property-dialog-model";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { PropertyDialog } from "./property-dialog.component";
import { ApplyButtonComponent } from "../../../widget/slide-out/apply-button.component";
import { VSAssemblyScriptPane } from "../../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane.component";
import { GaugeAdvancedPane } from "./gauge-advanced-pane.component";
import { DataOutputPane } from "./data-output-pane.component";
import { GaugeGeneralPane } from "./gauge-general-pane.component";
import { DashboardPaper } from "./dashboard-paper";
import { NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

const CHECK_TRAP_URI: string = "../api/composer/vs/gauge-property-dialog-model/checkTrap/";

@Component({
    selector: "gauge-property-dialog",
    templateUrl: "gauge-property-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    NgbNav,
    NgbNavItem,
    NgbNavLink,
    NgbNavLinkBase,
    NgbNavContent,
    GaugeGeneralPane,
    DataOutputPane,
    GaugeAdvancedPane,
    VSAssemblyScriptPane,
    NgbNavOutlet,
    ApplyButtonComponent
]
})
export class GaugePropertyDialog extends PropertyDialog implements OnInit {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: GaugePropertyDialogModel;
   @Input() scriptTreeModel: ScriptPaneTreeModel;
   @Input() linkUri: string;
   @Input() dashboardPaper: DashboardPaper = "light";
   @ViewChild("okButton") okButton: ElementRef;
   form: UntypedFormGroup;
   generalTab: string = "gauge-property-dialog-general-tab";
   scriptTab: string = "gauge-property-dialog-script-tab";
   formValid = () => this.model && this.form && this.form.valid;

   public constructor(protected uiContextService: UIContextService,
                      protected trapService: VSTrapService,
                      protected propertyDialogService: PropertyDialogService)
   {
      super(uiContextService, trapService, propertyDialogService);
   }

   ngOnInit(): void {
      super.ngOnInit();
      this.form = new UntypedFormGroup({
         gaugeGeneralPaneForm: new UntypedFormGroup({})
      });
   }

   get defaultTab(): string {
      return this.openToScript ? this.scriptTab
         : this.uiContextService.getDefaultTab("gauge-property-dialog", this.generalTab);
   }

   set defaultTab(tab: string) {
      this.uiContextService.setDefaultTab("gauge-property-dialog", tab);
   }

   checkTrap(isApply: boolean, collapse: boolean = false): void {
      const trapInfo = new TrapInfo(CHECK_TRAP_URI, this.assemblyName, this.runtimeId,
         this.model);
      const payload = {collapse: collapse, result: this.model};

      this.trapService.checkTrap(
         trapInfo,
         () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(this.model),
         () => {},
         () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(this.model),
      );
   }

   isBulletGraphGauge(): boolean {
      return this.model.gaugeGeneralPaneModel.facePaneModel.face === 90820;
   }

   /**
    * Whether the face has a target: the Bullet graph and the modern bullet (face 11056, whose
    * picker id is the prefix 11050).
    */
   isTargetSupported(): boolean {
      const face = this.model.gaugeGeneralPaneModel.facePaneModel.face;
      // every modern face but none of the older dials; a blank target shows no line
      return face === 90820 || this.isModernFace();
   }

   /**
    * The modern faces that draw the ranges apart from the value (outer band, strip, segment
    * tints); the bullet's bands are its background.
    */
   isRangeBandSupported(): boolean {
      return this.isModernFace() &&
         this.model.gaugeGeneralPaneModel.facePaneModel.face !== 11050;
   }

   /**
    * The range gradient has no effect on the bullets, which draw bands, or on the segmented arc,
    * which draws separate segments.
    */
   isGradientSupported(): boolean {
      const face = this.model.gaugeGeneralPaneModel.facePaneModel.face;
      return !(face === 90820 || face === 11050 || face === 11080);
   }

   /**
    * Whether the face is one of the modern faces (picker ids 11000 to 11999), which draw the end
    * marker.
    */
   isModernFace(): boolean {
      const face = this.model.gaugeGeneralPaneModel.facePaneModel.face;
      return face >= 11000 && face < 12000;
   }

   /**
    * The end marker applies to the modern faces that have a value arc or bar end; the needle and
    * segmented arcs have their own indicator.
    */
   isMarkerSupported(): boolean {
      const face = this.model.gaugeGeneralPaneModel.facePaneModel.face;
      // the bullet has a target tick, the needle faces a pointer and the segmented arc segments
      return this.isModernFace() && face !== 11050 && face !== 11060 && face !== 11070 &&
         face !== 11080;
   }

   getNumRangesToDisplay(): number {
      return this.isBulletGraphGauge() ? 3 : 5;
   }

   protected closing(isApply: boolean, collapse: boolean = false) {
      this.checkTrap(isApply, collapse);
   }

   protected getScripts(): string[] {
      return [this.model.vsAssemblyScriptPaneModel.expression];
   }
}
