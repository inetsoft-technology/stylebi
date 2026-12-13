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
import { NgTemplateOutlet } from "@angular/common";
import { ChangeDetectionStrategy, Component, Input } from "@angular/core";
import { TooltipDirective } from "../../../widget/tooltip/tooltip.directive";
import { RichTitleLineModel, RichTitleModel, RichTitleRunModel } from "../../model/rich-title-model";

const MAX_INFO_BUTTON = 24;

@Component({
    selector: "vs-rich-title",
    templateUrl: "vs-rich-title.component.html",
    styleUrls: ["vs-rich-title.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [NgTemplateOutlet, TooltipDirective]
})
export class VSRichTitle {
   @Input() model: RichTitleModel;
   @Input() spoken: string;
   @Input() interactive = false;

   infoName(run: RichTitleRunModel): string {
      return run.label ? "_#(js:About) " + run.label : "_#(js:Info)";
   }

   infoTip(run: RichTitleRunModel): string {
      return run.tooltip
         .replace(/&/g, "&amp;")
         .replace(/</g, "&lt;")
         .replace(/>/g, "&gt;")
         .replace(/"/g, "&quot;")
         .replace(/'/g, "&#39;")
         .replace(/\r\n|\r|\n/g, "<br>");
   }

   // the run's box grown to at most 24 px, centred on the icon and kept inside the line
   infoBox(run: RichTitleRunModel, line: RichTitleLineModel):
      { left: number, top: number, width: number, height: number }
   {
      const width = Math.max(run.width, Math.min(MAX_INFO_BUTTON, line.width));
      const height = Math.max(run.height, Math.min(MAX_INFO_BUTTON, line.height));
      const left = Math.min(Math.max(run.x + run.width / 2 - width / 2, 0),
                            Math.max(line.width - width, 0));
      const top = Math.min(Math.max(run.top + run.height / 2 - height / 2, 0),
                           Math.max(line.height - height, 0));
      return { left, top, width, height };
   }
}
