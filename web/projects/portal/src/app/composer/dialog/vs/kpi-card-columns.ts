/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
import { HttpClient, HttpParams } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { merge, Observable, of, timer } from "rxjs";
import { catchError, map, shareReplay, takeUntil } from "rxjs/operators";
import { Tool } from "../../../../../../shared/util/tool";
import { AggregateFormula } from "../../../binding/util/aggregate-formula";
import { AssetUtil } from "../../../binding/util/asset-util";
import { XSchema } from "../../../common/data/xschema";
import { CustomSelectOption } from "../../../widget/custom-select/custom-select.component";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { OutputColumnModel } from "../../data/vs/output-column-model";
import { OutputCubeModel } from "../../data/vs/output-cube-model";

const TABLE_COLUMNS_URI = "../vs/dataOutput/table/columns";
const CUBE_COLUMNS_URI = "../vs/dataOutput/cube/columns";
// after this the columns count as failed until they do come
const COLUMNS_LIMIT = 30000;

export interface KpiCardColumn {
   // what is stored
   value: string;
   label: string;
   type: string;
   tooltip?: string;
   aggregateCalcField?: boolean;
   defaultFormula?: string;
}

export interface KpiCardColumns {
   columns: KpiCardColumn[];
   // false for a cube that can't aggregate
   sqlProvider: boolean;
   failed: boolean;
}

export const NO_COLUMNS: KpiCardColumns = { columns: [], sqlProvider: true, failed: false };
const FAILED_COLUMNS: KpiCardColumns = { ...NO_COLUMNS, failed: true };

/** Reads the columns of a table once per form; a failed read is tried again. */
@Injectable()
export class KpiCardColumnLoader {
   private readonly answers = new Map<string, Observable<KpiCardColumns>>();

   constructor(private http: HttpClient) {
   }

   load(runtimeId: string, table: string | null, cube: boolean): Observable<KpiCardColumns> {
      if(!table) {
         return of(NO_COLUMNS);
      }

      if(!this.answers.has(table)) {
         this.answers.set(table, this.request(runtimeId, table, cube).pipe(
            catchError(() => {
               this.answers.delete(table);
               return of(FAILED_COLUMNS);
            }),
            shareReplay(1)));
      }

      const answer = this.answers.get(table);
      return merge(answer, timer(COLUMNS_LIMIT).pipe(map(() => FAILED_COLUMNS), takeUntil(answer)));
   }

   private request(runtimeId: string, table: string, cube: boolean): Observable<KpiCardColumns> {
      const params = new HttpParams().set("table", table).set("runtimeId", runtimeId);

      if(cube) {
         return this.http.get<OutputCubeModel[]>(
            CUBE_COLUMNS_URI, { params: params.set("columnType", "measures") }).pipe(
            map(data => ({
               columns: (data ?? []).map(column => ({ ...toColumn(column), value: column.data })),
               sqlProvider: !data?.length || data[0].sqlProvider, failed: false
            })));
      }

      return this.http.get<OutputColumnModel[]>(TABLE_COLUMNS_URI, { params }).pipe(
         map(data => ({ columns: (data ?? []).map(toColumn), sqlProvider: true, failed: false })));
   }
}

function toColumn(column: OutputColumnModel): KpiCardColumn {
   return {
      value: column.name, label: column.label || column.name, type: column.type,
      tooltip: column.tooltip, aggregateCalcField: column.aggregateCalcField,
      defaultFormula: column.defaultFormula
   };
}

export function isDateColumn(column: KpiCardColumn): boolean {
   return column.type === XSchema.DATE || column.type === XSchema.TIME_INSTANT;
}

export function isNumberColumn(column: KpiCardColumn): boolean {
   return XSchema.isNumericType(column.type) && !column.aggregateCalcField;
}

export function findColumn(from: KpiCardColumns | null, name: string | null): KpiCardColumn | null {
   return from?.columns.find(column => column.value === name) ?? null;
}

/** The first number column, else the first one. */
export function presetColumn(columns: KpiCardColumn[]): KpiCardColumn | null {
   return columns.find(isNumberColumn) ?? columns[0] ?? null;
}

/** The aggregates a column can have; a dynamic or unknown column gets those of a text. */
export function aggregatesOf(column: KpiCardColumn | null): CustomSelectOption<string>[] {
   const type = column?.type === "cubeNode" ? "cube" : column?.type ?? XSchema.STRING;
   return AssetUtil.getFormulas(type).map(toOption);
}

/** The aggregates of a trend's measure: one column, no number beside it. */
export function trendAggregatesOf(column: KpiCardColumn | null): CustomSelectOption<string>[] {
   return AssetUtil.getFormulas(column?.type ?? XSchema.DOUBLE, true)
      .filter(formula => !formula.twoColumns && !formula.hasN).map(toOption);
}

export function presetAggregate(column: KpiCardColumn | null): string {
   return column?.aggregateCalcField ? "none" : column?.defaultFormula ||
      AggregateFormula.getDefaultFormula(column?.type ?? XSchema.STRING).formulaName;
}

function toOption(formula: AggregateFormula): CustomSelectOption<string> {
   return { label: formula.label, value: formula.formulaName };
}

function missingLabel(name: string): string {
   return Tool.formatCatalogString("_#(js:composer.vs.kpiCard.missing)", [name]);
}

/** Adds a stored value that the list lacks, marked; a list that isn't known yet marks nothing. */
export function keepStored(options: CustomSelectOption<string>[], stored: string | null,
                           known: boolean): CustomSelectOption<string>[]
{
   return !stored || Tool.isDynamic(stored) || options.some(option => option.value === stored) ? options :
      [...options, { label: known ? missingLabel(stored) : stored, value: stored }];
}

export function columnOptions(columns: KpiCardColumn[],
                              grayedOut: string[] = []): CustomSelectOption<string>[]
{
   return columns.map(column => ({
      label: column.label, value: column.value, title: column.tooltip || column.label,
      cssClass: grayedOut.includes(column.value) ? "grayed-out-field" : ""
   }));
}

/** The tables of the binding tree as one list, a cube with its folder's name. */
export function tableOptions(tree: TreeNodeModel | null, cubes: boolean): CustomSelectOption<string>[] {
   const options: CustomSelectOption<string>[] = [];
   const add = (nodes: TreeNodeModel[] | undefined, folder: string) => (nodes ?? []).forEach(node => {
      if(node.children?.length) {
         add(node.children, node.label + " / ");
      }
      else if(node.data && node.leaf !== false && (cubes || node.type !== "cube")) {
         options.push({
            label: folder + node.label, value: node.data, title: node.tooltip || folder + node.label
         });
      }
   });

   add(tree?.children, "");
   return options;
}
