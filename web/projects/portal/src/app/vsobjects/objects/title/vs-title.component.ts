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
import { ChangeDetectionStrategy, Component, EventEmitter, Input, Output, ViewChild,
         ElementRef, OnChanges, SimpleChanges, ChangeDetectorRef } from "@angular/core";
import { ContextProvider } from "../../context-provider.service";
import { VSFormatModel } from "../../model/vs-format-model";
import { GuiTool } from "../../../common/util/gui-tool";
import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { FormsModule } from "@angular/forms";
import { SafeFontDirective } from "../../directives/safe-font.directive";
import { InteractableDirective } from "../../../widget/interact/interactable.directive";
import { TooltipIfDirective } from "../../../widget/tooltip/tooltip-if.directive";
import { RichTitleModel } from "../../model/rich-title-model";
import { VSRichTitle } from "./vs-rich-title.component";


@Component({
    selector: "vs-title",
    templateUrl: "vs-title.component.html",
    styleUrls: ["vs-title.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [TooltipIfDirective, InteractableDirective, SafeFontDirective, FormsModule, DefaultFocusDirective,
               VSRichTitle]
})
export class VSTitle implements OnChanges {
   @Input() titleContent: string;
   @Input() richTitle: RichTitleModel;
   @Input() richTitleSpoken: string;
   /** The title is a rich one that is not shown, so its text is not edited here. */
   @Input() richTitleHidden: boolean;
   @Input() titleFormat: VSFormatModel;
   @Input() titleWidth: number;
   @Input() titleSelected: boolean;
   @Input() selected: boolean;
   @Input() titleVisible: boolean;
   @Input() zIndex: number;
   @Input() insetHeader: boolean;
   /** px the title text is lifted inside its lane; the lane's own border stays put. */
   @Input() titleLift = 0;
   @Input() formatPainterMode: boolean;
   @Input() cursorPointer: boolean;
   // set by a host whose title meets its card's corners, over the title's own radius
   @Input() cornerRadius: string;
   @Output() selectTitle = new EventEmitter<MouseEvent>();
   @Output() changeTitle = new EventEmitter<string>();
   @Output() editRichTitle = new EventEmitter<void>();
   @Output() titleResizeMove = new EventEmitter<number>();
   @Output() titleResizeEnd = new EventEmitter<any>();
   editingTitle: boolean = false;
   rowResizeLabel: string = null;

   constructor(private contextProvider: ContextProvider,
               private changeRef: ChangeDetectorRef) {
   }

   ngOnChanges(changes: SimpleChanges) {
      if(changes["titleSelected"] && !this.titleSelected) {
         this.editingTitle = false;
      }
   }

   startEditing() {
      if(this.richTitle || this.richTitleHidden) {
         if(!this.viewer && !this.preview && !this.binding && !this.vsWizard &&
            !this.vsWizardPreview)
         {
            this.editRichTitle.emit();
         }

         return;
      }

      this.editingTitle = true;
   }

   // a rich title's one-line text, on hover only when the drawn title leaves some of it out
   get richTitleTip(): string | null {
      return this.richTitle?.shortened ? this.titleContent : null;
   }

   public get viewer() {
      return this.contextProvider.viewer;
   }

   public get preview() {
      return this.contextProvider.preview;
   }

   public get binding() {
      return this.contextProvider.binding;
   }

   public get vsWizard() {
      return this.contextProvider.vsWizard;
   }

   get vsWizardPreview(): boolean {
      return this.contextProvider.vsWizardPreview;
   }

   get borderRadius(): string {
      const own = this.titleFormat.roundCorner;
      return this.cornerRadius ?? (own == null ? null : own + "px");
   }

   titleResizeMoving(event: any) {
      this.rowResizeLabel = Math.max(GuiTool.MINIMUM_TITLE_HEIGHT, event.rect.height) + "";
      this.titleResizeMove.emit(event);
   }

   titleResizeEnded() {
      this.rowResizeLabel = null;
      this.titleResizeEnd.emit();
   }

   getHTMLText(): string {
      return GuiTool.getHTMLText(this.titleContent);
   }
}
