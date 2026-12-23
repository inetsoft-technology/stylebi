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
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../common/util/component-tool";
import { TitlePropPaneModel } from "../model/title-prop-pane-model";

/**
 * Goes on with OK or Apply. Asks first when the author typed over the text of a rich title that
 * the object, no longer modern, only shows flattened; a dismissed question goes nowhere.
 */
export function confirmTitleReplaced(modalService: NgbModal, tp: TitlePropPaneModel | null,
                                     proceed: () => void): void
{
   if(tp?.richTitleMarked !== false || tp.flatTitle == null || tp.title === tp.flatTitle) {
      proceed();
      return;
   }

   ComponentTool.showConfirmDialog(
      modalService, "_#(js:Confirm)",
      "_#(js:Replace the rich title with this plain title?)",
      {"yes": "_#(js:Yes)", "no": "_#(js:No)"})
      .then(answer => {
         if(answer === "no") {
            tp.title = tp.flatTitle;
         }
         else {
            tp.flatTitle = null;
         }

         proceed();
      }, () => {});
}
