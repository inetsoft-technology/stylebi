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
import { TABLE_TITLE } from "../../../../vsobjects/dialog/rich-title/rich-title-capabilities";
import {
   openRichTitleDialog, sendRichTitle
} from "../../../../vsobjects/dialog/rich-title/rich-title-launcher";
import { BaseTableModel } from "../../../../vsobjects/model/base-table-model";
import { VSUtil } from "../../../../vsobjects/util/vs-util";
import { ModelService } from "../../../../widget/services/model.service";
import { DialogService } from "../../../../widget/slide-out/dialog-service.service";
import { Viewsheet } from "../../../data/vs/viewsheet";

/** Opens the rich title dialog for a table of any kind and sends its result. */
export function openTableRichTitle(viewsheet: Viewsheet, model: BaseTableModel,
                                   modelService: ModelService, dialogService: DialogService): void
{
   const name = model.absoluteName;
   openRichTitleDialog(
      { modelService, dialogService },
      { runtimeId: viewsheet.runtimeId, objectId: name,
        variableValues: VSUtil.getVariableList(viewsheet.vsObjects, name),
        capabilities: TABLE_TITLE },
      result => sendRichTitle(viewsheet.socketConnection, name, result));
}
