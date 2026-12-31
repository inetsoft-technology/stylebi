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
   afterNextRender, Component, EventEmitter, HostListener, inject, Injector, Input, OnDestroy,
   OnInit, Output, ViewChild
} from "@angular/core";
import { HttpClient, HttpHeaders } from "@angular/common/http";
import { FormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable, Subject, Subscription, of, timer } from "rxjs";
import { catchError, map, switchMap } from "rxjs/operators";
import { Tool } from "../../../../../../shared/util/tool";
import { ComponentTool } from "../../../common/util/component-tool";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { VSRichTitle } from "../../objects/title/vs-rich-title.component";
import {
   RichTitleBoxPreview, RichTitleCellDraft, RichTitleColumnDraft, RichTitleComparison,
   RichTitleDraft, RichTitleIcon,
   RichTitleLegendSymbolEdits, RichTitlePreviewModel,
   RichTitlePreviewOverrides, RichTitlePreviewRequest, RichTitleRunDraft, RichTitleRunPreview,
   RichTitleRunType, RichTitleTextValue, RichTitleTone
} from "./rich-title-draft";
import { RichTitleCapabilities, RichTitleHost } from "./rich-title-capabilities";
import { hasClientNotes, missingFontText, shownFindings } from "./rich-title-checks";
import {
   addColumn, addKey, addLastUpdated, addRow, addRun, canAddLastUpdated, canMoveRun, capMessage,
   deleteColumn, deleteRow, deleteRun, FOOTER_PLACES, hasKey, isEmptyFooter, isInfoSymbol,
   legendSymbolSizeOutOfRange, moveRun, RICH_TITLE_CAPS, rowEntries, RowEntry,
   rowTargetColumn, ensureRunNames, runNameError, trimRunNames, unknownRunNames
} from "./rich-title-draft-ops";
import { RichTitleCellPane } from "./rich-title-cell-pane.component";
import { RichTitleComparisonMenu } from "./rich-title-comparison-menu.component";
import { addComparisonRun, RichTitleComparisonChoice } from "./rich-title-comparison-ops";
import { RichTitleHighlightPane } from "./rich-title-highlight-pane.component";
import { RichTitleRowPane } from "./rich-title-row-pane.component";
import { RichTitleRunPane } from "./rich-title-run-pane.component";
import { RichTitleTitlePane } from "./rich-title-title-pane.component";
import { GuiTool } from "../../../common/util/gui-tool";

const PREVIEW_URI = "../api/composer/vs/rich-title/preview/";
const TONES_URI = "../api/composer/vs/rich-title/tones";
const ICONS_URI = "../api/composer/vs/rich-title/icons";
const TEXT_VALUES_URI = "../api/composer/vs/rich-title/text-values/";
const COMPARISON_URI = "../api/composer/vs/rich-title/comparison/";
const PREVIEW_DELAY = 400;

export interface RichTitleDialogResult {
   draft: RichTitleDraft | null;
   toPlain: boolean;
   plainValue: string | null;
   flatText: string | null;
   hideColorLegend?: boolean;
   legendSymbols?: RichTitleLegendSymbolEdits;
}

export type RichTitleSelection =
   { cell: RichTitleCellDraft, run: RichTitleRunDraft } | { row: number } | null;

@Component({
   selector: "rich-title-dialog",
   templateUrl: "rich-title-dialog.component.html",
   styleUrls: ["rich-title-warning-line.scss", "rich-title-dialog.component.scss"],
   providers: [RichTitleHost],
   imports: [
      FormsModule, ModalHeaderComponent, VSRichTitle, RichTitleRunPane, RichTitleHighlightPane,
      RichTitleCellPane, RichTitleRowPane, RichTitleTitlePane, RichTitleComparisonMenu
   ]
})
export class RichTitleDialog implements OnInit, OnDestroy {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() draft: RichTitleDraft;
   @Input() rich: boolean = false;
   @Input() scriptSetsTitle: boolean = false;
   // the run names the object's own script uses
   @Input() scriptRunNames: string[] = [];
   @Input() runtimeId: string;
   @Input() objectId: string;
   @Input() overrides: RichTitlePreviewOverrides | null = null;
   @Input() variableValues: string[] = [];
   @Input() scriptTreeModel: ScriptPaneTreeModel;
   // pending from the host's earlier OK, so its note shows and OK keeps it
   @Input() hideColorLegend: boolean = false;
   // the author's unsaved legend symbol edits, seeded by the host's earlier OK
   @Input() legendSymbols: RichTitleLegendSymbolEdits | null = null;
   @Output() onCommit = new EventEmitter<RichTitleDialogResult>();
   @Output() onCancel = new EventEmitter<void>();

   private readonly host = inject(RichTitleHost);

   // what the object's title offers, a chart's unless set
   @Input() set caps(caps: RichTitleCapabilities) {
      this.host.caps = caps;
   }

   get caps(): RichTitleCapabilities {
      return this.host.caps;
   }

   @Input() set accent(accent: string | null) {
      this.host.accent = accent;
   }

   tones: RichTitleTone[] = [];
   textValues: RichTitleTextValue[] = [];
   // empty where icons aren't offered, and until loaded
   icons: RichTitleIcon[] = [];
   // null until loaded, and after a failure
   comparison: RichTitleComparison | null = null;
   comparisonLoaded: boolean = false;
   readonly structureMarkTitle =
      "_#(js:Font, character or expression warnings: select the run.)";
   selected: RichTitleSelection = null;
   selectedColumn: number = -1;
   preview: RichTitlePreviewModel = null;
   previewError: string = null;
   // true sends at once, false after the delay
   private queue = new Subject<boolean>();
   private subscription: Subscription;
   private revision = 0;
   private answeredRevision = -1;
   // waits for the answer to the current draft
   private pendingCommit: ((answered: boolean) => void) | null = null;

   @ViewChild(RichTitleRunPane) runPane: RichTitleRunPane;

   constructor(private http: HttpClient, private modalService: NgbModal,
               private injector: Injector)
   {
   }

   ngOnInit(): void {
      this.draft = JSON.parse(JSON.stringify(this.draft));
      ensureRunNames(this.draft);
      this.subscription = this.queue.pipe(
         switchMap(now => (now ? of(0) : timer(PREVIEW_DELAY)).pipe(
            switchMap(() => {
               const revision = this.revision;
               return this.requestPreview().pipe(map(result => ({ result, revision })));
            })
         ))
      ).subscribe(({ result, revision }) => this.answer(result, revision));
      this.subscription.add(this.http.get<RichTitleTone[]>(TONES_URI, {
         headers: new HttpHeaders({ "X-Requested-With": "XMLHttpRequest" })
      }).pipe(catchError(() => of([] as RichTitleTone[])))
         .subscribe(tones => this.tones = tones || []));
      this.subscription.add(this.http.get<RichTitleTextValue[]>(this.objectUri(TEXT_VALUES_URI), {
         headers: new HttpHeaders({ "X-Requested-With": "XMLHttpRequest" })
      }).pipe(catchError(() => of([] as RichTitleTextValue[])))
         .subscribe(values => this.textValues = values || []));

      if(this.caps.icons) {
         this.subscription.add(this.http.get<RichTitleIcon[]>(ICONS_URI, {
            headers: new HttpHeaders({ "X-Requested-With": "XMLHttpRequest" })
         }).pipe(catchError(() => of([] as RichTitleIcon[])))
            .subscribe(icons => this.icons = icons || []));
      }

      if(this.caps.comparison) {
         this.subscription.add(this.http.get<RichTitleComparison>(this.objectUri(COMPARISON_URI), {
            headers: new HttpHeaders({ "X-Requested-With": "XMLHttpRequest" })
         }).pipe(catchError(() => of(null as RichTitleComparison)))
            .subscribe(comparison => {
               this.comparison = comparison;
               this.comparisonLoaded = true;
            }));
      }

      this.edited();
   }

   private objectUri(uri: string): string {
      return uri + Tool.encodeURIPath(this.objectId) + "/" +
         Tool.byteEncode(this.runtimeId);
   }

   hasWarnings(run: RichTitleRunDraft): boolean {
      return shownFindings(this.previewOf(run)?.findings).length > 0 || hasClientNotes(run) ||
         !!runNameError(this.draft, run);
   }

   // what a screen reader says for the mark; a blocked name is no mere warning
   markText(run: RichTitleRunDraft): string {
      return runNameError(this.draft, run) ?? "_#(js:has warnings)";
   }

   entryTitle(run: RichTitleRunDraft): string | null {
      return runNameError(this.draft, run) ??
         (this.hasWarnings(run) ? this.structureMarkTitle : null);
   }

   selectFromPane(event: { run: RichTitleRunDraft, focus: boolean }): void {
      const cell = this.draft.cells.find(c => c.runs.includes(event.run));

      if(!cell) {
         return;
      }

      this.selectRun(cell, event.run);

      if(event.focus) {
         afterNextRender(() => this.runPane?.focusValue(), { injector: this.injector });
      }
   }

   get dark(): boolean {
      return this.preview?.dark ?? false;
   }

   private answer(result: { model: RichTitlePreviewModel, error: string },
                  revision: number): void
   {
      const answered = result.error == null && !!result.model;

      if(result.error != null) {
         this.previewError = result.error;
      }
      else if(result.model) {
         this.preview = result.model;
         this.previewError = null;
         this.answeredRevision = revision;
      }

      if(revision === this.revision && this.pendingCommit) {
         const commit = this.pendingCommit;
         this.pendingCommit = null;
         commit(answered);
      }
   }

   private get answered(): boolean {
      return this.answeredRevision === this.revision;
   }

   // sends the current draft now, then commits with its answer
   private flush(commit: (answered: boolean) => void): void {
      this.pendingCommit = commit;
      this.queue.next(true);
   }

   ngOnDestroy(): void {
      this.subscription?.unsubscribe();
   }

   private requestPreview(): Observable<{ model: RichTitlePreviewModel, error: string }> {
      const request: RichTitlePreviewRequest = {
         draft: JSON.parse(JSON.stringify(this.draft)), ...this.overrides,
         openedPlain: !this.rich
      };

      if(this.caps.footer) {
         request.footer = true;
      }

      if(this.caps.legends && this.legendSymbols) {
         request.legendSymbols = JSON.parse(JSON.stringify(this.legendSymbols));
      }

      return this.sendPreview(request, true)
         .pipe(
            // no model, e.g. the object is no longer marked, fails like an error
            map(model => ({
               model, error: model ? null as string : "_#(js:The preview is not available.)"
            })),
            catchError(err => of({
               model: null as RichTitlePreviewModel, error: RichTitleDialog.errorText(err)
            }))
         );
   }

   private sendPreview(request: RichTitlePreviewRequest,
                       again: boolean): Observable<RichTitlePreviewModel | null>
   {
      const headers = new HttpHeaders({ "X-Requested-With": "XMLHttpRequest" });

      return this.http.post<RichTitlePreviewModel>(
         this.previewUri(), request, { headers, observe: "response" }).pipe(
         // a card's read that someone else cancelled is worth a second try
         switchMap(response => response.status === 204 && again && this.caps.previewUri ?
            timer(PREVIEW_DELAY).pipe(switchMap(() => this.sendPreview(request, false))) :
            of(response.body)));
   }

   private static errorText(err: any): string {
      const body = err?.error;
      const message = typeof body === "string" ? body : body?.message;
      return message || err?.statusText || String(err?.status || err);
   }

   private previewUri(): string {
      return this.objectUri(this.caps.previewUri ?? PREVIEW_URI);
   }

   edited(): void {
      this.revision++;
      this.queue.next(!!this.pendingCommit);
   }

   get entries(): RowEntry[] {
      return rowEntries(this.draft, this.scriptSetsTitle,
                        this.caps.footer ? FOOTER_PLACES : undefined);
   }

   get scriptNote(): boolean {
      return this.scriptSetsTitle && !this.draft.cells.some(
         c => c.runs.some(r => r.id === "title" && r.type !== "symbol"));
   }

   get scriptRunNamesNote(): string | null {
      const names = unknownRunNames(this.draft, this.scriptRunNames);
      return names.length === 0 ? null :
         Tool.formatCatalogString(this.caps.texts.scriptRunNames,
                                  [names.map(name => '"' + name + '"').join(", ")]);
   }

   get titleFontNote(): string | null {
      const family = this.preview?.missingTitleFont;
      return family ? missingFontText(family, true, this.caps.texts.missingFont) : null;
   }

   get tooTallNote(): string {
      const need = this.preview.needHeight;

      if(need > 0) {
         return Tool.formatCatalogString("_#(js:richTitle.tooTallLegend)",
                                         [this.preview.setHeight, need]);
      }

      return Tool.formatCatalogString(this.caps.texts.tooTall ?? "_#(js:richTitle.tooTall)",
                                      [this.preview.setHeight]);
   }

   get previewSizeText(): string {
      return Tool.formatCatalogString(this.caps.texts.previewSize,
                                      [this.preview.laneWidth, this.preview.laneHeight]);
   }

   get rowsCapMessage(): string {
      return this.draft.rows.length >= this.caps.maxRows ? this.caps.texts.rowCap : null;
   }

   get columnsCapMessage(): string {
      return this.draft.columns.length >= RICH_TITLE_CAPS.columns ?
         this.caps.texts.columnCap ?? capMessage("columns") : null;
   }

   get columnWidthTitle(): string {
      return this.caps.texts.columnWidth ??
         "_#(js:Auto: as wide as its widest cell, but cut at the end of the title. Fill: takes the room left over, where long text can be cut, shrunk or wrapped.)";
   }

   get capRunsMessage(): string {
      return capMessage("runs");
   }

   get selectedRun(): { cell: RichTitleCellDraft, run: RichTitleRunDraft } | null {
      return this.selected && "run" in this.selected ? this.selected : null;
   }

   get selectedRowIndex(): number {
      return this.selected && "row" in this.selected ? this.selected.row : -1;
   }

   previewOf(run: RichTitleRunDraft): RichTitleRunPreview | null {
      return this.preview?.runs?.find(r => r.id === run.id) || null;
   }

   boxPreviewOf(cell: RichTitleCellDraft): RichTitleBoxPreview | null {
      return this.preview?.boxes?.find(b => b.row === cell.row && b.col === cell.col) || null;
   }

   paneChanged(): void {
      const sel = this.selected;

      if(sel && "run" in sel) {
         sel.cell = this.draft.cells.find(c => c.runs.includes(sel.run)) || sel.cell;
      }

      this.edited();
   }

   get isRunSelectedAny(): boolean {
      return !!this.selected && "run" in this.selected;
   }

   get textCapMessage(): string {
      return this.textTargetFull() ? capMessage("runs") : null;
   }

   chipLabel(col: RichTitleColumnDraft, index: number): string {
      return (index + 1) + " · " +
         (col.width === "FILL" ? "_#(js:richTitle.width.fill)" : "_#(js:Auto)") + " · " +
         (col.align === "START" ? "_#(js:richTitle.align.start)" :
            col.align === "CENTER" ? "_#(js:Center)" : "_#(js:richTitle.align.end)");
   }

   isRunSelected(run: RichTitleRunDraft): boolean {
      return !!this.selected && "run" in this.selected && this.selected.run === run;
   }

   isRowSelected(row: number): boolean {
      return !!this.selected && "row" in this.selected && this.selected.row === row;
   }

   selectRun(cell: RichTitleCellDraft, run: RichTitleRunDraft): void {
      this.selectedColumn = -1;
      this.selected = { cell, run };
   }

   selectRow(row: number): void {
      this.selectedColumn = -1;
      this.selected = { row };
   }

   selectColumn(col: number): void {
      this.selectedColumn = this.selectedColumn === col ? -1 : col;
   }

   setColumnWidth(col: number, width: "AUTO" | "FILL"): void {
      this.draft.columns[col].width = width;
      this.edited();
   }

   setColumnAlign(col: number, align: "START" | "CENTER" | "END"): void {
      this.draft.columns[col].align = align;
      this.edited();
   }

   addColumn(): void {
      if(addColumn(this.draft)) {
         this.edited();
      }
   }

   addRow(): void {
      if(addRow(this.draft, this.caps.maxRows)) {
         this.edited();
      }
   }

   private textTargetFull(): boolean {
      const sel = this.selected;

      if(!sel) {
         return false;
      }

      if("run" in sel) {
         return sel.cell.runs.length >= RICH_TITLE_CAPS.runsPerCell;
      }

      const col = rowTargetColumn(this.draft, sel.row);

      if(col < 0) {
         return true;
      }

      const target = this.draft.cells.find(cell => cell.row === sel.row && cell.col === col);
      return !!target && target.runs.length >= RICH_TITLE_CAPS.runsPerCell;
   }

   get canAddText(): boolean {
      return !!this.selected && !this.textTargetFull();
   }

   addText(): void {
      this.addAndSelect("text");
   }

   addSymbol(): void {
      this.addAndSelect("symbol");
   }

   addBadge(): void {
      this.addAndSelect("badge");
   }

   addProgress(): void {
      this.addAndSelect("progress");
   }

   addIcon(): void {
      this.addAndSelect("icon");
   }

   addTrend(): void {
      this.addAndSelect("trend");
   }

   addComparison(choice: RichTitleComparisonChoice): void {
      if(this.canAddText && this.comparison) {
         this.selectAdded(addComparisonRun(this.draft, this.selected, this.comparison, choice));
      }
   }

   // the selected row, else the last one
   private get footerRow(): number {
      const sel = this.selected;
      return !sel ? this.draft.rows.length - 1 : "run" in sel ? sel.cell.row : sel.row;
   }

   get canAddLastUpdated(): boolean {
      return canAddLastUpdated(this.draft, this.footerRow);
   }

   addLastUpdated(): void {
      this.selectAdded(addLastUpdated(this.draft, this.footerRow));
   }

   removeFooter(): void {
      this.onCommit.emit({ draft: null, toPlain: false, plainValue: null, flatText: null });
   }

   // with nothing selected the key takes a new row
   get canAddKey(): boolean {
      return !hasKey(this.draft) && (this.selected ? !this.textTargetFull() :
         this.draft.rows.length < RICH_TITLE_CAPS.rows);
   }

   get keyCapMessage(): string {
      if(hasKey(this.draft)) {
         return "_#(js:This title already has a legend.)";
      }

      if(this.selected) {
         return this.textCapMessage;
      }

      return this.rowsCapMessage;
   }

   addKey(): void {
      if(!this.canAddKey) {
         return;
      }

      this.selectAdded(addKey(this.draft, this.selected ?? null));
   }

   private addAndSelect(type: RichTitleRunType): void {
      if(!this.canAddText) {
         return;
      }

      this.selectAdded(addRun(this.draft, this.selected, type, this.caps.runStyle));
   }

   private selectAdded(run: RichTitleRunDraft | null): void {
      if(run) {
         const cell = this.draft.cells.find(c => c.runs.includes(run));
         this.selectRun(cell, run);
         afterNextRender(() => this.runPane?.focusValue(true), { injector: this.injector });
         this.edited();
      }
   }

   canMove(dir: -1 | 1): boolean {
      const sel = this.selected;
      return !!sel && "run" in sel && canMoveRun(this.draft, sel.cell, sel.run, dir);
   }

   moveBlockedByCap(dir: -1 | 1): boolean {
      const sel = this.selected;

      if(!sel || !("run" in sel) || this.canMove(dir)) {
         return false;
      }

      const index = sel.cell.runs.indexOf(sel.run);

      if(index + dir >= 0 && index + dir < sel.cell.runs.length) {
         return false;
      }

      const ordered = [...this.draft.cells].sort((a, b) => a.row - b.row || a.col - b.col);
      return !!ordered[ordered.indexOf(sel.cell) + dir];
   }

   moveRun(dir: -1 | 1): void {
      const sel = this.selected;

      if(sel && "run" in sel && moveRun(this.draft, sel.cell, sel.run, dir)) {
         sel.cell = this.draft.cells.find(c => c.runs.includes(sel.run));
         this.edited();
      }
   }

   deleteSelectedRun(): void {
      const sel = this.selected;

      if(sel && "run" in sel) {
         deleteRun(this.draft, sel.cell, sel.run);
         this.selected = null;
         this.edited();
      }
   }

   canDeleteColumn(): boolean {
      return this.draft.columns.length > 1;
   }

   async deleteColumnAt(col: number): Promise<void> {
      if(!this.canDeleteColumn()) {
         return;
      }

      const holds = this.draft.cells.some(c => c.col === col && c.runs.length > 0);

      if(holds && !await this.confirm("_#(js:Delete Column)",
         "_#(js:The runs in this column will be deleted.)"))
      {
         return;
      }

      deleteColumn(this.draft, col);
      this.selectedColumn = -1;
      this.dropStaleSelection();
      this.edited();
   }

   async deleteRowAt(row: number): Promise<void> {
      const holds = this.draft.cells.some(c => c.row === row && c.runs.length > 0);

      if(holds && !await this.confirm("_#(js:Delete Row)",
         "_#(js:The runs in this row will be deleted.)"))
      {
         return;
      }

      deleteRow(this.draft, row);
      this.selected = null;
      this.edited();
   }

   private async confirm(title: string, message: string): Promise<boolean> {
      return await ComponentTool.showConfirmDialog(this.modalService, title, message) === "ok";
   }

   private dropStaleSelection(): void {
      const sel = this.selected;

      if(sel && "run" in sel && !this.draft.cells.includes(sel.cell)) {
         this.selected = null;
      }
   }

   isInfo(run: RichTitleRunDraft): boolean {
      return isInfoSymbol(run);
   }

   // applied on OK; the offer leaving keeps it
   setHideColorLegend(on: boolean): void {
      this.hideColorLegend = on;
   }

   setLegendSymbols(edits: RichTitleLegendSymbolEdits | null): void {
      this.legendSymbols = edits;
      this.edited();
   }

   get okBlocked(): boolean {
      return this.namesBlocked || this.symbolSizeBlocked;
   }

   get namesBlocked(): boolean {
      return this.draft.cells.some(c => c.runs.some(r => !!runNameError(this.draft, r)));
   }

   // a shown legend size outside the range blocks OK until the author edits it
   get symbolSizeBlocked(): boolean {
      const stored = this.caps.legends ? this.preview?.legendSymbols : null;

      if(!stored || !hasKey(this.draft) || this.preview.keyEmpty || !(stored.legends?.length > 0)) {
         return false;
      }

      return legendSymbolSizeOutOfRange(this.legendSymbols?.symbolSize ?? stored.symbolSize);
   }

   ok(): void {
      if(this.okBlocked) {
         return;
      }

      // a new footer that shows nothing changes nothing
      if(this.caps.footer && !this.rich && isEmptyFooter(this.draft)) {
         this.cancel();
         return;
      }

      // a failed preview leaves the last flat text
      const emit = () => {
         if(this.okBlocked) {
            return;
         }

         trimRunNames(this.draft);
         const result: RichTitleDialogResult = {
            // a footer that shows nothing is removed
            draft: this.caps.footer && isEmptyFooter(this.draft) ? null : this.draft,
            toPlain: false, plainValue: null,
            flatText: this.preview?.flatText ?? null
         };

         if(this.caps.legends && this.hideColorLegend) {
            result.hideColorLegend = true;
         }

         if(this.caps.legends && this.legendSymbols && hasKey(this.draft)) {
            result.legendSymbols = this.legendSymbols;
         }

         this.onCommit.emit(result);
      };

      if(this.answered) {
         emit();
      }
      else {
         this.flush(emit);
      }
   }

   @HostListener("keydown.escape")
   cancel(): void {
      this.onCancel.emit();
   }

   async convertToPlain(): Promise<void> {
      if(!await this.confirm("_#(js:Convert to Plain Title)",
         "_#(js:The rich title's layout, fonts and colours will be lost.)"))
      {
         return;
      }

      const emit = () => this.onCommit.emit({
         draft: this.draft, toPlain: true, plainValue: this.preview?.plainValue ?? null,
         flatText: null
      });

      if(this.answered) {
         emit();
      }
      else {
         // a failed preview shows its error and converts nothing
         this.flush(answered => {
            if(answered) {
               emit();
            }
         });
      }
   }
}
