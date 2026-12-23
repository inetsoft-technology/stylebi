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
import { HyperlinkModel } from "../../common/data/hyperlink-model";
import { ViewsheetCommand } from "../../common/viewsheet-client";
import { BaseTableCellModel } from "../model/base-table-cell-model";
import { RichTitleModel } from "../model/rich-title-model";

/**
 * Command used to instruct the client to add or update an assembly object.
 */
export interface LoadTableDataCommand extends ViewsheetCommand {
   /**
    * The table cells to display. This contains cell data and
    * the format model
    */
   tableCells: BaseTableCellModel[][];
   tableHeaderCells: BaseTableCellModel[][];
   prototypeCache: {
      [key: number]: {
         [p in keyof BaseTableCellModel]: BaseTableCellModel[p];
      };
   };

   /**
    * The first row to load
    */
   start: number;

   /**
    * The last row to load
    */
   end: number;

   runtimeRowHeaderCount: number;
   runtimeColHeaderCount: number;
   runtimeDataRowCount: number;
   colWidths: number[];
   rowCount: number;
   colCount: number;
   dataRowCount: number;
   headerRowCount: number;
   headerColCount: number;
   headerRowHeights: number[];
   dataRowHeight: number;
   headerRowPositions: number[];
   dataRowPositions: number[];
   scrollHeight: number;
   wrapped: boolean;
   formChanged: boolean;
   limitMessage: string;
   limitKind?: string;
   limitRows?: number;
   rowHyperlinks: HyperlinkModel[];

   /**
    * A shrunk table's rich title laid out at its drawn width, and the lane height it takes
    */
   richTitle?: RichTitleModel;
   titleHeight?: number;
}
