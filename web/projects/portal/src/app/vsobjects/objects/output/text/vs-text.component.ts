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
import { ɵparseCookieValue as parseCookieValue } from "@angular/common";
import {
  AfterViewChecked,
  AfterViewInit,
  ChangeDetectorRef,
  Component,
  ElementRef,
  EventEmitter,
  Inject,
  Input,
  NgZone,
  OnChanges,
  OnDestroy,
  OnInit,
  Optional,
  Output, Renderer2,
  SecurityContext,
  SimpleChanges,
  ViewChild,
  DOCUMENT
} from "@angular/core";
import { DomSanitizer, SafeResourceUrl } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subscription } from "rxjs";
import { Tool } from "../../../../../../../shared/util/tool";
import { AssemblyActionEvent } from "../../../../common/action/assembly-action-event";
import { GuiTool } from "../../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../../common/viewsheet-client";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../../widget/services/debounce.service";
import {
   presenterImageScale,
   presenterScaleParam
} from "../../../../widget/services/scale/presenter-image-scale";
import { ScaleService } from "../../../../widget/services/scale/scale-service";
import { TextActions } from "../../../action/text-actions";
import { ForceEditModeCommand } from "../../../command/force-edit-mode-command";
import { UpdateExternalUrlCommand } from "../../../command/update-external-url-command";
import { ContextProvider } from "../../../context-provider.service";
import { RichTextService } from "../../../dialog/rich-text-dialog/rich-text.service";
import { ChangeVSObjectTextEvent } from "../../../event/change-vs-object-text-event";
import { PrintLayoutSection } from "../../../model/layout/print-layout-section";
import { VSTextModel } from "../../../model/output/vs-text-model";
import { ShowHyperlinkService } from "../../../show-hyperlink.service";
import { AbstractVSObject } from "../../abstract-vsobject.component";
import { DataTipService } from "../../data-tip/data-tip.service";
import { PopComponentService } from "../../data-tip/pop-component.service";
import { AutoCompleteModel } from "../../../../widget/auto-complete/auto-complete-model";
import { VSLoadingDisplay } from "../../vs-loading-display/vs-loading-display.component";
import { VSAnnotation } from "../../annotation/vs-annotation.component";
import { VSHiddenAnnotation } from "../../annotation/vs-hidden-annotation.component";
import { AutoCompleteText } from "../../../../widget/auto-complete/auto-complete-text.component";
import { SafeFontDirective } from "../../../directives/safe-font.directive";
import { TooltipDirective } from "../../../../widget/tooltip/tooltip.directive";
import { OutOfZoneDirective } from "../../../../widget/directive/out-of-zone.directive";
import { VSPopComponentDirective } from "../../data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "../../data-tip/vs-data-tip.directive";
import { VSKpiCard } from "./vs-kpi-card.component";

const DEFAULT_WHITESPACE_FORMAT = "normal";

interface ExternalUrlsMessage {
   type: string;
   token: string;
   urls: {[name: string]: string};
}

@Component({
    selector: "vs-text",
    templateUrl: "vs-text.component.html",
    styleUrls: ["vs-text.component.scss"],
    imports: [VSDataTipDirective, VSPopComponentDirective, OutOfZoneDirective, TooltipDirective, SafeFontDirective, AutoCompleteText, VSHiddenAnnotation, VSAnnotation, VSLoadingDisplay, VSKpiCard]
})
export class VSText extends AbstractVSObject<VSTextModel>
   implements OnInit, OnDestroy, OnChanges, AfterViewInit, AfterViewChecked
{
   private static readonly WARNING_TEXT_NAME = "VS^WARNING^TEXT";
   @ViewChild("textView") textView: ElementRef;
   @Input() editableLayout: boolean = false;
   @Input() layoutRegion: PrintLayoutSection = PrintLayoutSection.HEADER;
   @Input() alwaysAllowClickPropagation: boolean = false;
   /**
    * The page-level text the server appends the row-cap warning to (Viewsheet.VS_WARNING_TEXT).
    * It is an unmarked runtime assembly, so its own vizModern is false; it follows the page:
    * a quiet notice when the dashboard carries any modern object, as written in the viewer.
    */
   get limitNotice(): boolean {
      return !!this.model && this.viewer && this.model.absoluteName === VSText.WARNING_TEXT_NAME &&
         !!this.vsInfo?.vsObjects?.some(o => o.vizModern);
   }

   get limitNoticeDark(): boolean {
      return this.limitNotice && !!this.vsInfo.vsObjects.some(o => o.vizModern && o.vizDark);
   }

   @Input() set selected(selected: boolean) {
      this._selected = selected;

      if(!selected && this.model) {
         this.model.selectedAnnotations = [];
         this.model.editing = false;

         if(this.createdByDblClick) {
            this.createdByDblClick = false;
            this.updateWidth.emit(this.model.objectFormat.width);
         }
      }
   }

   get selected(): boolean {
      return this._selected;
   }

   @ViewChild("objectContentTd") objectContentTd: ElementRef;
   @ViewChild("objectContentTextarea") objectContentTextarea: ElementRef;
   @ViewChild("externalFrame") externalFrame: ElementRef;
   @Output() textHeightChanged: EventEmitter<number> = new EventEmitter<number>();
   @Output() updateWidth: EventEmitter<number> = new EventEmitter<number>();
   @Output() onOpenFormatPane = new EventEmitter<VSTextModel>();
   textHeight: number = 18;
   cursor: string = "cursor";
   tooltip: string = "";
   wordWrap: boolean = true;
   private actionSubscription: Subscription;
   private _actions: TextActions;
   private _updateOnChange = true;
   private pendingChange = false;
   private _selected: boolean;
   htmlText: string;
   displayText: string;
   createdByDblClick: boolean = false;
   safeUrlText: SafeResourceUrl;
   private _clientText: string = null;
   private _clientWidth: number = 0;
   private _clientHeight: number = 0;
   private messageListener: (event: any) => void;
   private dataChanged: boolean = false;
   // the auto size height is still to be measured because the object was hidden
   private heightPending = false;
   private heightTimer: ReturnType<typeof setTimeout>;

   @Input()
   set actions(actions: TextActions) {
      this._actions = actions;
      this.unsubscribe();

      if(actions) {
         this.actionSubscription = actions.onAssemblyActionEvent.subscribe((event) => {
            switch(event.id) {
            case "text annotate":
               this.showAnnotateDialog(event.event);
               break;
            case "text show-hyperlink":
               this.hyperlinkService.showHyperlinks(event.event,
                                    this.model.hyperlinks, this.dropdownService,
                                    this.viewsheetClient.runtimeId, this.vsInfo.linkUri,
                                    this.isForceTab());
               break;
            case "text show-format-pane":
               this.onOpenFormatPane.emit(this.model);
               break;
            }
         });
      }
   }

   get actions(): TextActions {
      return this._actions;
   }

   @Input()
   set updateOnChange(value: boolean) {
      if(!this._updateOnChange && value && this.pendingChange) {
         this.sendChangeEvent();
      }

      this._updateOnChange = value;
   }

   get updateOnChange(): boolean {
      return this._updateOnChange;
   }

   @Input() set model(m: VSTextModel) {
      // don't lose edited text after resize
      if(this.model && m && this.model.editing && !m.kpiCard) {
         m.text = this.model.text;
      }

      this._model = m;
      this.dataChanged = true;
   }

   get model(): VSTextModel {
      return this._model;
   }

   constructor(protected viewsheetClient: ViewsheetClientService,
               private popComponentService: PopComponentService,
               protected dataTipService: DataTipService,
               private modalService: NgbModal,
               private dropdownService: FixedDropdownService,
               private contextProvider: ContextProvider,
               private changeDetectionRef: ChangeDetectorRef,
               private hyperlinkService: ShowHyperlinkService,
               private domSanitizer: DomSanitizer,
               private debounceService: DebounceService,
               zone: NgZone,
               private renderer: Renderer2,
               private richTextService: RichTextService,
               @Inject(DOCUMENT) private document: HTMLDocument,
               @Optional() private scaleService?: ScaleService)
   {
      super(viewsheetClient, zone, contextProvider, dataTipService);
   }

   ngOnInit() {
      this.textChanged();

      if(!!this.model?.url && !!this.document.defaultView) {
         this.messageListener = evt => {
            if(evt.origin === this.getExternalFrameOrigin() &&
               evt.data?.type === "inetsoftGetExternalUrls")
            {
               this.sendExternalUrls();
            }
         };
         this.document.defaultView.addEventListener("message", this.messageListener, false);
      }
   }

   ngOnChanges(changes: SimpleChanges) {
      const modelChanges = changes["model"];

      if(modelChanges) {
         this.textChanged();
         this.changeHeightOfTextarea();

         if(this.hasPopComponentChange(modelChanges)) {
            const currentPopComponent: string = modelChanges.currentValue?.popComponent;

            if(currentPopComponent) {
               this.popComponentService.registerOnClickFlagged(currentPopComponent);
            }         }
      }

      if(this.model.url && modelChanges != null) {
         const prevModel = modelChanges.previousValue as VSTextModel | null;

         if(prevModel == null || !prevModel.url || this.model.text != prevModel.text) {
            this.updateUrlText(this.model.text);
         }
      }
   }

   hasPopComponentChange(modelChange): boolean {
      const currentPopComponent: string = modelChange.currentValue?.popComponent;
      const previousPopComponent: string = modelChange.previousValue?.popComponent;

      return currentPopComponent != previousPopComponent;
   }


   textChanged() {
      this.htmlText = this.getHTMLText();
      this.displayText = this.getDisplayText();
      this.wordWrap = !this.model.breakAll;
   }

   getDisplayText() {
      // If not auto size and html text, should using ... show longer content.
      if(this.viewer && !this.model.autoSize && !this.model.cardLook &&
         !this.isHTMLContent(this.htmlText)) {
         return this.getEllipsisText(this.htmlText,  this.model.objectFormat.font);
      }

      return this.htmlText;
   }

   // EllipsisText according its width and height.
   // 1. is not wrap, using text-overflow to cut text and add ellipsis.
   // 2. is wrap, it will wrap by word, so using word to calculate if wrap, if one wrod is wrapped,
   //  cut it and add ellipsis to end.
   // 3. for br, add br to check if height is more than text height, if yes, do not add br and
   // add ellipsis before br.
   getEllipsisText(ostr, font): string {
      if(ostr == null) {
         return ostr;
      }

      // trailing space should be ignored
      while(ostr.endsWith("&nbsp;")) {
         ostr = ostr.substring(0, ostr.length - 6);
      }

      const lineH = this.model.objectFormat.lineHeight;
      const textW = this.model.objectFormat.width;
      let textH = this.model.objectFormat.height;

      // Measuring adds a div to the page and reads its height, which forces a layout for every
      // text object. A short plain text that can't be wider than the object even if every
      // character were a wide glyph never wraps, and is shown as it is below.
      if(this.fitsOnOneLine(ostr, font, textW)) {
         return ostr;
      }

      const test = window.document.createElement("div");
      test.style.padding = "1px";
      test.style.overflowWrap = this.model.objectFormat.wrapping.wordWrap;
      test.style.whiteSpace = this.model.objectFormat.wrapping.whiteSpace;
      test.style.font = this.model.objectFormat.font;
      this.setMeasureHtml(test, ostr);
      window.document.body.appendChild(test);

      test.style.width = "99999999px";
      // height without wrapping
      const nowrapH = test.clientHeight;

      // allow small margin of error where a small truncation is not noticeable.
      test.style.width = (textW + 1) + "px";
      const actualH = test.clientHeight;

      // if only one line, should not cut off the text.
      // if text fits in textW without wrapping, don't truncate.
      // if text is very samller to one line, should show as original.
      if(actualH <= textH || actualH == nowrapH || textH < lineH / 2) {
         window.document.body.removeChild(test);
         return ostr;
      }

      // if text is samller only to one line, using large text height to calculate to show one row.
      if(textH < lineH + 5 && textH > lineH / 2) {
         textH = lineH + lineH / 2;
      }

      // If only one string, should calculate according to every characters.
      if(ostr.indexOf(" ") < 0) {
         return this.getNoWordString(ostr, test, textH);
      }

      // For text is word wrap, so we should split string by word, so should add the string word by
      // word, then to check if wrap(height is larger), then if one word is longer to some rows,
      // should add one chart to check every chart to wrap.
      return this.getWordString(ostr, test, textH);
   }

   /**
    * True if the plain text is certain to fit the width in one line: no markup, entity or
    * line break, and an upper bound of 1.1 em per character is within the width.
    */
   private fitsOnOneLine(str: string, font: string, width: number): boolean {
      if(!str || !font || !(width > 0) || /[<>&\r\n\t]/.test(str)) {
         return false;
      }

      const match = /(\d+(?:\.\d+)?)(px|pt)/.exec(font);

      if(!match) {
         return false;
      }

      // 1.1 em per character covers the widest glyphs of common fonts, such as a capital W
      const size = parseFloat(match[1]) * (match[2] === "pt" ? 4 / 3 : 1) * 1.1;
      // padding of the measuring div is 1px each side
      return str.length * size + 2 <= width;
   }

   getNoWordString(ostr: string, test: HTMLElement, textH: number): string {
      // keep old string do not change, using nestringn to change.
      let nstring = "";
      let actualH = 0;

      // If only one string, should calculate according to every characters.
      this.setMeasureHtml(test, "");
      let lastString = "";
      let textCut = false;

      for(let str of ostr) {
         nstring += str;
         this.setMeasureHtml(test, nstring + "...");
         actualH = test.clientHeight;

         // if new html is large, should revert to old strings.
         if(actualH >= textH) {
            textCut = true;

            if(nstring.endsWith("<br>")) {
               lastString = nstring.substring(0, nstring.length - 4);
            }

            break;
         }

         lastString = nstring;
      }

      nstring = textCut ? lastString + "..." : lastString;
      window.document.body.removeChild(test);

      return nstring;
   }

   getWordString(ostr: string, test: HTMLElement, textH: number): string {
      let wordArray = ostr.split(" ");
      this.setMeasureHtml(test, "");
      let lastString = "";
      let nstring = "";
      let actualH = 0;
      let textCut = false;

      // if height is larger, pop one word, if there is only one word, or current word is smaller
      // than one row, should add character by character to check warp characters.
      for(let i = 0; i < wordArray.length; i++) {
         let prefix = i == 0 ? "" : " ";
         nstring += prefix + wordArray[i];
         this.setMeasureHtml(test, nstring + "...");
         actualH = test.clientHeight;

         // If current word is larger than text height, add one character by character to check.
         // since maybe last word is long, so cut it off and add "..." in the end.
         if(actualH >= textH) {
            textCut = true;
            nstring = lastString + prefix;
            this.setMeasureHtml(test, nstring + "...");
            actualH = test.clientHeight;

            // If can not add one characters, should only return old string.
            if(actualH >= textH) {
               window.document.body.removeChild(test);
               return lastString + "...";
            }

            for(let char of wordArray[i]) {
               nstring += char;
               this.setMeasureHtml(test, nstring + "...");
               actualH = test.clientHeight;

               if(actualH >= textH) {
                  break;
               }

               lastString = nstring;
            }

            nstring = lastString;
         }

         lastString = nstring;
      }

      nstring = textCut ? lastString.substring(0, nstring.length - 1) + "..." : lastString;
      window.document.body.removeChild(test);

      return nstring;
   }

   isHTMLContent(str): boolean {
      // parse in an inert document so the text is never executed (e.g. <img onerror>)
      const doc = new DOMParser().parseFromString("<!DOCTYPE html><body>" + (str ?? ""),
                                                  "text/html");
      const c = doc.body.childNodes;

      for(let i = c.length; i--; i > -1) {
         // if only enter in text, support it to cut and add ellipsis
         if(c[i].nodeType == 1 && c[i].nodeName != "BR") {
            return true;
         }
      }

      return false;
   }

   /**
    * Put text into the measuring element. The text is sanitized first (the same sanitizer the
    * final [innerHTML] binding applies) so that markup such as <img onerror> is never parsed
    * live by the measuring element; the measured height matches what is finally displayed.
    */
   private setMeasureHtml(el: HTMLElement, html: string): void {
      el.innerHTML = this.domSanitizer.sanitize(SecurityContext.HTML, html) ?? "";
   }

   modelChanged() {
      if(this.model.tooltipVisible) {
         if(!!this.model.customTooltipString) {
            this.tooltip = this.model.customTooltipString;
         }
         else {
            // Tooltip should be a hyperlink tooltip if it is present
            if(this.model.hyperlinks && this.model.hyperlinks[0] &&
               this.model.hyperlinks[0].tooltip)
            {
               this.tooltip = this.model.hyperlinks[0].tooltip;
            }
            else if(!!this.model.defaultAnnotationContent) {
               this.tooltip = this.model.defaultAnnotationContent;
            }
            else if(this.model.cardLook) {
               this.tooltip = this.model.richTitle?.shortened && this.model.text ?
                  this.model.text.replace(/&nbsp;/g, "") : "";
            }
            // Otherwise tooltip should be the text when it overflows the container
            else if(this.objectContentTd) {
               const size = this.getContentSize();
               this.updateClientSize();
               this.tooltip = this.model.text && (size.width < this._clientWidth ||
                  size.height < this._clientHeight || !Tool.isEquals(this.displayText, this.model.text))
                  ? this.model.text.replace(/&nbsp;/g, "") : "";
            }
         }
      }
      else {
         this.tooltip = "";
      }

      this.changeDetectionRef.detectChanges();
   }

   // optimization
   private updateClientSize() {
      const key = this.model.text + ":" + this.model.objectFormat.font;
      const isNoWrap = this.model.objectFormat.wrapping.whiteSpace == "nowrap";

      if(this._clientText != key && this.objectContentTd) {
         const element = this.objectContentTd.nativeElement;

         // don't cache the zero size of an element in a hidden pane (Bug #85522)
         if(element.clientWidth == 0 && element.clientHeight == 0) {
            return;
         }

         this._clientText = key;
         this._clientWidth = isNoWrap ? this.getNoWrapMaxWidth() : element.clientWidth;
         this._clientHeight = element.clientHeight;
      }
   }

   private getNoWrapMaxWidth(): number {
      let maxWidth: number = 0;
      let lines = this.model.text?.split("\n") || [];
      lines.forEach(l =>
         maxWidth = Math.max(GuiTool.measureText(l, this.model.objectFormat.font), maxWidth));
      return maxWidth;
   }

   private getHTMLText(): string {
      return GuiTool.getHTMLText(this.model.text);
   }

   ngAfterViewInit() {
      this.changeHeightOfTextarea();
   }

   ngAfterViewChecked() {
      this.modelChanged();

      if(this.heightPending) {
         this.measurePendingHeight();
      }
      // check height on visibility change since height is returned as 0 when div is not visible
      else if(this.dataChanged || this.textHeight == 0 || this.model.containerType == "VSTab") {
         if(this.changeHeightOfTextarea()) {
            this.dataChanged = false;
            this.changeDetectionRef.detectChanges();
         }
      }
   }

   ngOnDestroy(): void {
      super.ngOnDestroy();
      clearTimeout(this.heightTimer);

      if(this.pendingChange) {
         this.sendChangeEvent();
      }

      this.unsubscribe();

      if(!!this.messageListener) {
         this.document.defaultView.removeEventListener("message", this.messageListener);
      }
   }

   protected detectChanges() {
      super.detectChanges();
      this.changeDetectionRef.detectChanges();
   }

   private unsubscribe(): void {
      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }
   }

   onKeyDown(event: KeyboardEvent) {
      //Backspace
      if((event.keyCode === 8 || event.keyCode === 37 ||
         event.keyCode === 38 || event.keyCode === 39 ||
         event.keyCode === 40) && this.model.editing)
      {
         event.stopPropagation();
      }
   }

   getAutoTextModel() {
      let amodel = new AutoCompleteModel();
      amodel.parameters = this.model.parameters;
      amodel.text = this.model.text;
      amodel.shadow = this.model.shadow;
      amodel.overflow = this.createdByDblClick ? "hidden" : null;
      amodel.autoSize = this.model.autoSize;
      amodel.color = this.model.objectFormat.foreground;
      amodel.background = this.model.objectFormat.background;
      amodel.wordWrap = this.model.objectFormat.wrapping.wordWrap;
      amodel.textDecoration = this.model.objectFormat.decoration;
      amodel.height = this.textHeight;
      amodel.font = this.model.objectFormat.font;

      return amodel;
   }

   textDblClicked(event: MouseEvent): void {
      if(!this.model.kpiCard) {
         this.model.editing = !(this.viewer || this.vsWizardPreview);
      }
      else if(this.context.composer && !this.vsWizard && !this.vsWizardPreview) {
         this._actions?.onAssemblyActionEvent.emit(
            new AssemblyActionEvent<VSTextModel>("text properties", this.model, event));
      }
   }

   changeText(value: string) {
      // a card's text is made from its pieces
      if(this.model.kpiCard) {
         return;
      }

      this.model.text = value;

      if(!this.viewer) {
         if(this.updateOnChange) {
            this.debounceService.debounce(
               `ChangeVSObjectTextEvent.${this.model.absoluteName}`,
               () => this.sendChangeEvent(), 500, []);
         }
         else {
            this.pendingChange = true;
         }
      }
   }

   private sendChangeEvent() {
      this.pendingChange = false;
      const event: ChangeVSObjectTextEvent = new ChangeVSObjectTextEvent(
         this.model.absoluteName, this.model.text);

      if(!this.editableLayout) {
         this.viewsheetClient.sendEvent("/events/composer/viewsheet/vsText/changeText", event);
      }
      else {
         this.viewsheetClient.sendEvent(
            "/events/composer/viewsheet/printLayout/vsText/changeText/" + this.layoutRegion, event);
      }
   }

   clicked(event: MouseEvent) {
      this.popComponentService.setPopLocation(this.model.popLocation);
      if(this.viewer && this.model.popComponent && !this.dataTipService.isDataTip(this.model.absoluteName)) {
         this.popComponentService.toggle(this.model.popComponent, event.clientX, event.clientY,
                                         this.model.popAlpha, this.model.absoluteName);
      }

      this.clickHyperlink(event);
      this.changeHeightOfTextarea();

      if(this.viewer) {
         let target = "/events/onclick/" + this.model.absoluteName + "/" + event.offsetX +
            "/" + event.offsetY;
         this.viewsheetClient.sendEvent(target);
      }
   }

   clickHyperlink(event: MouseEvent) {
      let links = this.model.hyperlinks;
      let mobile: boolean = GuiTool.isMobileDevice();

      if(this.viewer && (!mobile || this.hyperlinkService.singleClick) &&
         links != null && links.length == 1)
      {
         const link = Tool.clone(links[0]);

         if(this.context.preview && !link.targetFrame) {
            link.targetFrame = "previewTab";
         }

         this.hyperlinkService.clickLink(link, this.viewsheetClient.runtimeId,
            this.vsInfo.linkUri);

         return;
      }

      if(this._actions) {
         const clickActions = this._actions.clickAction;

         if(clickActions && event.button === 0) {
            if(!this.alwaysAllowClickPropagation) {
               event.stopPropagation();
            }
         }
      }
   }

   private changeHeightOfTextarea(): boolean {
      if(this.model.autoSize) {
         const oheight = this.textHeight;
         let borderHeight: number = 0;

         if(!!this.objectContainer) {
            const assemblyStyle: CSSStyleDeclaration =
               window.getComputedStyle(this.objectContainer.nativeElement);
            borderHeight = parseInt(assemblyStyle.borderBottomWidth, 10) +
               parseInt(assemblyStyle.borderTopWidth, 10);
         }

         const content = this.autoSizeContent;

         // in a hidden pane the height can't be measured, and emitting it would
         // overwrite the object height (Bug #85522)
         this.heightPending = !!content && this.isHidden(content);

         if(!!content && !this.heightPending) {
            this.textHeight = content.scrollHeight + borderHeight;
            this.textHeightChanged.emit(this.textHeight);
         }

         return oheight != this.textHeight;
      }

      // nothing left to measure if auto size was turned off while hidden
      this.heightPending = false;
      return false;
   }

   private get autoSizeContent(): HTMLElement {
      return (this.objectContentTextarea ?? this.objectContentTd)?.nativeElement;
   }

   private isHidden(element: HTMLElement): boolean {
      return element.scrollHeight == 0 && element.offsetWidth == 0;
   }

   // the pane has just been shown and is being checked, so measure after the check, or the
   // new height changes bindings of the parent which are already checked
   private measurePendingHeight(): void {
      const content = this.autoSizeContent;

      // still pending until measured, this may be checked again before that
      if(!this.heightTimer && !!content && !this.isHidden(content)) {
         this.heightTimer = setTimeout(() => {
            this.heightTimer = null;

            if(this.changeHeightOfTextarea()) {
               this.dataChanged = false;
               this.changeDetectionRef.detectChanges();
            }
         });
      }
   }

   changeCursor(): void {
      if(this.viewer && !!this.model.hyperlinks && this.model.hyperlinks.length > 0) {
         this.cursor = "pointer";
      }
   }

   private showAnnotateDialog(event: MouseEvent): void {
      this.richTextService.showAnnotationDialog((content) => {
         this.addAnnotation(content, event);
      }).subscribe(dialog => {
         dialog.initialContent = this.model.defaultAnnotationContent;
      });
   }

   get presenter(): string {
      return this.vsInfo.linkUri + "vs/text/presenter/" +
         encodeURIComponent(this.model.absoluteName) +
         "/" + this.model.objectFormat.width +
         "/" + this.model.objectFormat.height +
         "/" + this.editableLayout +
         "/" + this.layoutRegion +
         "/" + Tool.encodeURIPath(this.viewsheetClient.runtimeId) +
         "?" + this.model.genTime + this.presenterScaleParam;
   }

   /**
    * The presenter image is a bitmap rendered on the server, requested at the device pixel
    * ratio times the viewsheet zoom so it is not upscaled (and blurred).
    */
   private get presenterScaleParam(): string {
      return presenterScaleParam(
         presenterImageScale(this.scaleService?.getCurrentScale()));
   }

   getContentSize(): {width: number, height: number} {
      let w: number = this.model.objectFormat.width;
      let h: number = this.model.autoSize ? this.textHeight : this.model.objectFormat.height;

      w -= Tool.getMarginSize(this.model.objectFormat.border.left);
      w -= Tool.getMarginSize(this.model.objectFormat.border.right);
      h -= Tool.getMarginSize(this.model.objectFormat.border.top);
      h -= Tool.getMarginSize(this.model.objectFormat.border.bottom);

      return {width: w, height: h};
   }

   /**
    * Force this object to go into select and edit mode.
    * @param command the command.
    */
   private processForceEditModeCommand(command: ForceEditModeCommand): void {
      if(this.model.kpiCard) {
         return;
      }

      this.createdByDblClick = true;
      this.model.editing = true;
      this.vsInfo.selectAssembly(this.model);

      if(!this.context.vsWizard) {
         this.model.objectFormat.wrapping.whiteSpace = "nowrap";
         this.model.text = "";
      }

      //if text assembly is create by dbclick in composer or insert action in wizard,
      // it should not support resize initially.
      this.model.interactionDisabled = true;
   }

   private processUpdateExternalUrlCommand(command: UpdateExternalUrlCommand): void {
      const urls = {};
      urls[command.name] = command.url;
      this.sendMessageToExternalFrame(this.createExternalUrlsMessage(urls));
   }

   private sendExternalUrls(): void {
      if(!!this.model?.url && !!this.model?.externalUrls) {
         this.sendMessageToExternalFrame(this.createExternalUrlsMessage(this.model.externalUrls));
      }
   }

   private sendMessageToExternalFrame(message: any): void {
      if(!!this.externalFrame && !!this.externalFrame.nativeElement &&
         !!this.externalFrame.nativeElement.contentWindow)
      {
         this.externalFrame.nativeElement.contentWindow.postMessage(message, this.getExternalFrameOrigin());
      }
   }

   private createExternalUrlsMessage(urls: {[name: string]: string}): ExternalUrlsMessage {
      const cookies = this.document.cookie || "";
      const token = parseCookieValue(cookies, "XSRF-TOKEN");
      const normalizedUrls = Object.assign({}, urls);

      for(const key in normalizedUrls) {
         if(normalizedUrls.hasOwnProperty(key)) {
            const url = normalizedUrls[key];

            if((typeof url === "string" && url.startsWith("../"))) {
               normalizedUrls[key] = GuiTool.resolveUrl(url);
            }
         }
      }

      return {
         type: "inetsoftExternalUrls",
         token: token,
         urls: normalizedUrls
      };
   }

   private getExternalFrameOrigin(): string {
      let domain = this.domSanitizer.sanitize(SecurityContext.RESOURCE_URL, this.safeUrlText);
      let index = domain.indexOf("//");

      if(index < 0) {
         // relative
         domain = GuiTool.resolveUrl(domain);
         index = domain.indexOf("//");
      }

      index = domain.indexOf("/", index + 2);

      if(index >= 0) {
         domain = domain.substring(0, index);
      }

      return domain;
   }

   onEnterDown(event: KeyboardEvent): void {
      if(event.keyCode !== 13) {
         return;
      }

      if(this.createdByDblClick) {
         event.preventDefault();
         this.sendChangeEvent();
         this.vsInfo.deselectAssembly(this.model);
         this.createdByDblClick = false;
         this.updateWidth.emit(this.model.objectFormat.width);
      }
   }

   get width(): number {
      if(this.createdByDblClick && this.objectContentTextarea) {
         this.model.objectFormat.width =
            Math.max(this.model.objectFormat.width,
               this.objectContentTextarea.nativeElement.scrollWidth);
      }

      return this.model.objectFormat.width;
   }

   isForceTab(): boolean {
      return this.contextProvider.composer;
   }

   private updateUrlText(urlText: string): void {
      const safeUrlText = this.domSanitizer.sanitize(SecurityContext.URL, urlText);
      // the URL is sanitized with SecurityContext.URL on the line above.
      // nosemgrep: typescript.angular.security.audit.angular-domsanitizer.angular-bypasssecuritytrust
      this.safeUrlText = this.domSanitizer.bypassSecurityTrustResourceUrl(safeUrlText);
   }

   get whiteSpace(): string {
      const whiteSpace = this.model.objectFormat.wrapping.whiteSpace;

      // Bug #37752. The white-space default value is 'pre-wrap' in the textarea(chrome ff etc..).
      // So don't set it when the style value is the default format value,
      // so that the textarea applies the default value of browser.
      return whiteSpace == DEFAULT_WHITESPACE_FORMAT ? null : whiteSpace;
   }

   protected isPopupOrDataTipSource(): boolean {
      return this.popComponentService.isPopSource(this.model.absoluteName);
   }
}
