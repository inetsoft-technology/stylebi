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
import { RichTitleModel } from "../../model/rich-title-model";
import { SafeFontDirective } from "../../directives/safe-font.directive";

@Component({
    selector: "vs-rich-title",
    templateUrl: "vs-rich-title.component.html",
    styleUrls: ["vs-rich-title.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [SafeFontDirective, NgTemplateOutlet]
})
export class VSRichTitle {
   @Input() model: RichTitleModel;
}
