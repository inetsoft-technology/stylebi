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
import { ChangeDetectionStrategy, Component, inject, Input } from "@angular/core";
import { DomSanitizer, SafeUrl } from "@angular/platform-browser";
import { TooltipDirective } from "../../../widget/tooltip/tooltip.directive";
import { RichTitleLineModel, RichTitleModel, RichTitleRunModel } from "../../model/rich-title-model";
import { infoButtonBox } from "./rich-title-info";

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
   private sanitizer = inject(DomSanitizer);
   private swatchUrls = new Map<string, SafeUrl>();

   swatchUrl(svg: string): SafeUrl {
      let url = this.swatchUrls.get(svg);

      if(!url) {
         url = this.sanitizer.bypassSecurityTrustUrl(
            "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg));
         this.swatchUrls.set(svg, url);
      }

      return url;
   }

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

   // a capsule's corner radius
   progressRadius(width: number, height: number): number {
      return Math.min(width, height) / 2;
   }

   infoBox(run: RichTitleRunModel, line: RichTitleLineModel):
      { left: number, top: number, width: number, height: number }
   {
      return infoButtonBox(run, line);
   }
}
