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
   AfterViewChecked, AfterViewInit, Component, ElementRef, Input, Output, EventEmitter,
   ViewChild, ViewChildren, QueryList, OnChanges, SimpleChanges
} from "@angular/core";
import { Tool } from "../../../../../shared/util/tool";
import { FormatInfoModel } from "../../common/data/format-info-model";
import { StyleConstants } from "../../common/util/style-constants";
import { BaseHrefService } from "../../common/services/base-href.service";
import { ColorDropdown } from "../../widget/color-picker/color-dropdown.component";

import { BorderStylePane } from "./border-style-pane.component";
import { GuiTool } from "../../common/util/gui-tool";

// the sides of the Format panel's Border popup, in reading order (Bug #84170)
export type BorderSide = "top" | "left" | "all" | "right" | "bottom";

const BORDER_SIDES: BorderSide[] = ["top", "left", "all", "right", "bottom"];
let captionCounter = 0;

function emptySelection() {
   return {
      borderTop: false, borderLeft: false,
      borderBottom: false, borderRight: false
   };
}

@Component({
    selector: "binding-border-pane",
    styleUrls: ["binding-border-pane.component.scss", "../../widget/format/format-popup-panel.scss"],
    templateUrl: "binding-border-pane.component.html",
    imports: [BorderStylePane, ColorDropdown]
})
export class BindingBorderPane implements AfterViewInit, AfterViewChecked, OnChanges {
   // the Format panel's popup (Bug #84086): with footer on and Modern visualization on, the pane
   // renders the panel variant (card rhythm, a footer with a text Apply button in place of the
   // corner icon); every other host renders the main markup unchanged
   @Input() footer: boolean = false;

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   get panel(): boolean {
      return this.footer && this.vizShell;
   }

   @Input() formatModel: FormatInfoModel;
   @Input() composerPane: boolean = false;
   // the object the popup formats (the host's focused assemblies); a different value clears the
   // selection in the panel variant (Bug #84170). The format model is not compared: the server
   // sends a new one for the same object after every change.
   @Input() objectKey: string = null;
   @Output() onApply: EventEmitter<boolean> = new EventEmitter<boolean>();
   @ViewChild("myCanvas") myCanvas: ElementRef;
   @ViewChildren("sideRadio") sideRadios: QueryList<ElementRef<HTMLElement>>;
   @ViewChild("colorHost") colorHost: ElementRef<HTMLElement>;
   context: CanvasRenderingContext2D;
   // one object per pane (Bug #84170); the main look keeps its selection between opens
   selectedBorder: any = emptySelection();
   currentColor: { colorString: string } = { colorString: ""};
   defaultColor = "#DADADA";
   readonly sides = BORDER_SIDES;
   readonly edges: BorderSide[] = ["top", "right", "bottom", "left"];
   readonly captionId = "border-caption-" + (captionCounter++);
   readonly groupLabel = "_#(js:Border sides)";
   readonly lineStyleLabel = "_#(js:Line style)";
   readonly colourLabel = "_#(js:Colour)";

   constructor(private baseHrefService: BaseHrefService, private host: ElementRef) {
   }

   // the color for the nested color popup: the Format panel's popup (Bug #84086) compares it with the
   // lower case palette cells to mark the current one; the model holds an upper case hex. With All
   // sides chosen and the sides differing the swatch shows the neutral default (Bug #84170); the
   // value written by a later choice is currentColor, unchanged.
   get paletteColor(): string {
      if(this.panel && this.isMixedAll()) {
         return this.defaultColor.toLowerCase();
      }

      const color = this.currentColor.colorString;
      return this.panel && color ? color.toLowerCase() : color;
   }

   // the whole card the colour popup opens under (Bug #84170): the outer 316 px .dropdown-pane that
   // holds this pane, not the 304 px container; null while the pane is not in a popup
   get cardAnchor(): Element {
      return this.panel ? this.host.nativeElement.closest(".dropdown-pane") : null;
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(this.panel && changes["objectKey"] && !changes["objectKey"].firstChange) {
         this.resetSelection();
      }

      // set the initial color from existing border setting
      // this should only be done on initialization of a new border setting.
      if(!changes["formatModel"]) {
         return;
      }

      if(!this.formatModel || (this.isToggleAll() && !this.isSameBorderColor())) {
         this.currentColor.colorString = this.defaultColor;
      }
      else if(this.selectedBorder.borderTop) {
         this.currentColor.colorString = this.formatModel.borderTopColor;
      }
      else if(this.selectedBorder.borderLeft) {
         this.currentColor.colorString = this.formatModel.borderLeftColor;
      }
      else if(this.selectedBorder.borderBottom) {
         this.currentColor.colorString = this.formatModel.borderBottomColor;
      }
      else if(this.selectedBorder.borderRight) {
         this.currentColor.colorString = this.formatModel.borderRightColor;
      }
      else {
         this.currentColor.colorString = this.defaultColor;
      }

      this.populateCanvas();
   }

   ngAfterViewInit() {
      this.populateCanvas();
   }

   // The colour swatch is the shared colour picker's button; the panel variant names it, ties it to
   // the caption and marks it aria-disabled while no side is chosen (Bug #84170). The picker refuses
   // to open then (its trigger directive is disabled, the button is not natively disabled).
   ngAfterViewChecked(): void {
      const host = this.colorHost ? this.colorHost.nativeElement : null;
      const button = host ? host.querySelector("button") : null;

      if(!button) {
         return;
      }

      button.setAttribute("aria-label", this.colourLabel);
      button.setAttribute("aria-describedby", this.captionId);

      if(this.isNullSelectedBorder()) {
         button.setAttribute("aria-disabled", "true");
      }
      else {
         button.removeAttribute("aria-disabled");
      }
   }

   // The panel variant starts empty on every open and for every object (Bug #84170): the host calls
   // this on open and the objectKey input calls it when the object changes. The main look keeps its
   // selection.
   resetSelection(): void {
      if(!this.panel) {
         return;
      }

      this.selectedBorder = emptySelection();
      this.currentColor.colorString = this.defaultColor;
   }

   selectedSide(): BorderSide {
      if(this.isToggleAll()) {
         return "all";
      }

      const sel = this.selectedBorder;
      const flags: [boolean, BorderSide][] = [[sel.borderTop, "top"], [sel.borderLeft, "left"],
         [sel.borderRight, "right"], [sel.borderBottom, "bottom"]];
      const on = flags.filter(f => f[0]);
      return on.length == 1 ? on[0][1] : null;
   }

   isChecked(side: BorderSide): boolean {
      return this.selectedSide() === side;
   }

   // roving focus: the checked radio is the tab stop, Top when none is checked
   tabIndexFor(side: BorderSide): number {
      const selected = this.selectedSide();
      return (selected ? selected === side : side === "top") ? 0 : -1;
   }

   // choosing the chosen side does nothing: a radio group has no un-choosing
   choose(side: BorderSide): void {
      if(side === this.selectedSide()) {
         return;
      }

      if(side === "all") {
         this.setAllSelectedBorder();
      }
      else {
         this.updateBorder(side);
      }
   }

   // arrows move to the next or previous radio (wrapping) and choose it
   onRadioKeydown(event: KeyboardEvent, side: BorderSide): void {
      const step = event.key === "ArrowRight" || event.key === "ArrowDown" ? 1 :
         event.key === "ArrowLeft" || event.key === "ArrowUp" ? -1 : 0;

      if(!step) {
         return;
      }

      event.preventDefault();
      const index = (BORDER_SIDES.indexOf(side) + step + BORDER_SIDES.length) % BORDER_SIDES.length;
      this.choose(BORDER_SIDES[index]);
      const radio = this.sideRadios ? this.sideRadios.get(index) : null;

      if(radio) {
         radio.nativeElement.focus();
      }
   }

   sideLabel(side: BorderSide): string {
      switch(side) {
      case "top": return "_#(js:Top)";
      case "left": return "_#(js:Left)";
      case "right": return "_#(js:Right)";
      case "bottom": return "_#(js:Bottom)";
      default: return "_#(js:All sides)";
      }
   }

   // a side has a line when its style is neither empty nor "0"; an unknown style counts as a line
   hasLine(side: BorderSide): boolean {
      const model = this.formatModel;
      const style = !model ? null : side === "top" ? model.borderTopStyle :
         side === "left" ? model.borderLeftStyle : side === "right" ? model.borderRightStyle :
         model.borderBottomStyle;
      return style != null && String(style) !== "" && String(style) !== String(StyleConstants.NO_BORDER);
   }

   // All sides chosen and the four sides differ in style or colour (colours compared without case:
   // the palette writes lower case, the default writes upper case)
   isMixedAll(): boolean {
      if(!this.formatModel || !this.isToggleAll()) {
         return false;
      }

      const m = this.formatModel;
      const colors = [m.borderTopColor, m.borderLeftColor, m.borderBottomColor, m.borderRightColor]
         .map(c => (c || "").toLowerCase());
      return !this.isSameBorderStyle() || colors.some(c => c !== colors[0]);
   }

   // what the line style and colour will go to, said once for the caption (aria-live)
   get caption(): string {
      const side = this.selectedSide();

      if(!side) {
         return "_#(js:Pick a side or All sides to set its line.)";
      }

      if(side === "all" && this.isMixedAll()) {
         return "_#(js:Sides differ; a choice sets all four.)";
      }

      return Tool.formatCatalogString("_#(js:Line style and colour apply to: {0}.)",
                                      [this.sideLabel(side)]);
   }

   populateCanvas(): void {
      if(!this.myCanvas) {
         return;
      }

      let canvas = this.myCanvas.nativeElement;
      this.context = canvas.getContext("2d");
      canvas.width = 150;
      canvas.height = 115;

      this.drawBorders();
   }

   drawBackground(): void {
      let imagePaper = new Image();
      let ctx = this.context;

      imagePaper.onload = function() {
         ctx.drawImage(imagePaper, 0, 0);
         ctx.font = "14px Roboto";

         // change the font color depending on the theme
         const bodyCssStyle = window.getComputedStyle(document.body);
         let fillStyle = "black";

         if(bodyCssStyle && bodyCssStyle.color) {
            fillStyle = `${bodyCssStyle.color}`;
         }

         ctx.fillStyle = fillStyle;
         ctx.fillText("_#(js:Select All)", 45, 60);
      };

      imagePaper.src = this.baseHrefService.getBaseHref() + "/assets/format_style.gif";
   }

   drawBorders(): void {
      // the panel variant has no canvas
      if(!this.context) {
         return;
      }

      this.context.clearRect(0, 0, 150, 115);
      this.drawTopBorder();
      this.drawLeftBorder();
      this.drawBottomBorder();
      this.drawRightBorder();
      this.drawBackground();
   }

   /**
    * The stroke of a border with no colour of its own: the dark shell's stroke token (V11), else
    * black. A colour the user set is drawn as set.
    */
   fallbackStroke(): string {
      return getComputedStyle(document.documentElement)
         .getPropertyValue("--inet-dark-stroke-color").trim() || "black";
   }

   drawTopBorder(): void {
      let ctx = this.context;

      if(this.formatModel && this.formatModel.borderTopStyle &&
         this.formatModel.borderTopStyle != String(StyleConstants.NO_BORDER))
      {
         this.getCanvasSettings(this.formatModel.borderTopStyle, ctx);
         let btc = this.formatModel.borderTopColor;
         ctx.strokeStyle = btc ? btc : this.fallbackStroke();
         ctx.beginPath();
         ctx.moveTo(15, 20);
         ctx.lineTo(135, 20);

         if(this.formatModel.borderTopStyle == String(StyleConstants.DOUBLE_LINE)) {
            ctx.moveTo(15, 23);
            ctx.lineTo(135, 23);
         }

         ctx.stroke();
      }
   }

   drawLeftBorder(): void {
      let ctx = this.context;

      if(this.formatModel && this.formatModel.borderLeftStyle &&
         this.formatModel.borderLeftStyle != String(StyleConstants.NO_BORDER))
      {
         this.getCanvasSettings(this.formatModel.borderLeftStyle, ctx);
         let blc = this.formatModel.borderLeftColor;
         ctx.strokeStyle = blc ? blc : this.fallbackStroke();
         ctx.beginPath();
         ctx.moveTo(15, 20);
         ctx.lineTo(15, 95);

         if(this.formatModel.borderLeftStyle == String(StyleConstants.DOUBLE_LINE)) {
            ctx.moveTo(18, 20);
            ctx.lineTo(18, 95);
         }

         ctx.stroke();
      }
   }

   drawBottomBorder(): void {
      let ctx = this.context;

      if(this.formatModel && this.formatModel.borderBottomStyle &&
         this.formatModel.borderBottomStyle != String(StyleConstants.NO_BORDER))
      {
         this.getCanvasSettings(this.formatModel.borderBottomStyle, ctx);
         let bbc = this.formatModel.borderBottomColor;
         ctx.strokeStyle = bbc ? bbc : this.fallbackStroke();
         ctx.beginPath();
         ctx.moveTo(15, 95);
         ctx.lineTo(135, 95);

         if(this.formatModel.borderBottomStyle == String(StyleConstants.DOUBLE_LINE)) {
            ctx.moveTo(15, 92);
            ctx.lineTo(135, 92);
         }

         ctx.stroke();
      }
   }

   drawRightBorder(): void {
      let ctx = this.context;

      if(this.formatModel && this.formatModel.borderRightStyle &&
         this.formatModel.borderRightStyle != String(StyleConstants.NO_BORDER))
      {
         this.getCanvasSettings(this.formatModel.borderRightStyle, ctx);
         let brc = this.formatModel.borderRightColor;
         ctx.strokeStyle = brc ? brc : this.fallbackStroke();
         ctx.beginPath();
         ctx.moveTo(135, 20);
         ctx.lineTo(135, 95);

         if(this.formatModel.borderRightStyle == String(StyleConstants.DOUBLE_LINE)) {
            ctx.moveTo(132, 20);
            ctx.lineTo(132, 95);
         }

         ctx.stroke();
      }
   }

   updateBorder(op: string): void {
      if(op == "top") {
         this.selectedBorder = {
            borderTop: true,
            borderLeft: false,
            borderBottom: false,
            borderRight: false
         };

         if(!this.formatModel.borderTopColor) {
            this.formatModel.borderTopColor = this.defaultColor;
         }

         this.currentColor.colorString = this.formatModel.borderTopColor;
      }
      else if(op == "left") {
         this.selectedBorder = {
            borderTop: false,
            borderLeft: true,
            borderBottom: false,
            borderRight: false
         };

         if(!this.formatModel.borderLeftColor) {
            this.formatModel.borderLeftColor = this.defaultColor;
         }

         this.currentColor.colorString = this.formatModel.borderLeftColor;
      }
      else if(op == "bottom") {
         this.selectedBorder = {
            borderTop: false,
            borderLeft: false,
            borderBottom: true,
            borderRight: false
         };

         if(!this.formatModel.borderBottomColor) {
            this.formatModel.borderBottomColor = this.defaultColor;
         }

         this.currentColor.colorString = this.formatModel.borderBottomColor;
      }
      else if(op == "right") {
         this.selectedBorder = {
            borderTop: false,
            borderLeft: false,
            borderBottom: false,
            borderRight: true
         };

         if(!this.formatModel.borderRightColor) {
            this.formatModel.borderRightColor = this.defaultColor;
         }

         this.currentColor.colorString = this.formatModel.borderRightColor;
      }
   }

   repaintBorder(color: string): void {
      this.currentColor.colorString = color;

      if(this.selectedBorder.borderTop) {
         this.formatModel.borderTopColor = color;
      }

      if(this.selectedBorder.borderLeft) {
         this.formatModel.borderLeftColor = color;
      }

      if(this.selectedBorder.borderBottom) {
         this.formatModel.borderBottomColor = color;
      }

      if(this.selectedBorder.borderRight) {
         this.formatModel.borderRightColor = color;
      }

      this.drawBorders();

      if(this.panel) {
         // a new object tells the line style dropdown to read the model again (Mixed comes and
         // goes with the colours)
         this.selectedBorder = {...this.selectedBorder};
      }
   }

   setDefault(): void {
      this.setNullBorderStyle();
      this.setNullSelectedBorder();
      this.setDefaultBorderColor();
      this.drawBorders();
   }

   setNullBorderStyle(): void {
      this.formatModel.borderTopStyle = null;
      this.formatModel.borderLeftStyle = null;
      this.formatModel.borderBottomStyle = null;
      this.formatModel.borderRightStyle = null;
   }

   setDefaultBorderStyle(): void {
      this.formatModel.borderTopStyle = StyleConstants.THIN_LINE + "";
      this.formatModel.borderLeftStyle = StyleConstants.THIN_LINE + "";
      this.formatModel.borderBottomStyle = StyleConstants.THIN_LINE + "";
      this.formatModel.borderRightStyle = StyleConstants.THIN_LINE + "";
   }

   setDefaultBorderColor(): void {
      this.formatModel.borderTopColor = this.defaultColor;
      this.formatModel.borderLeftColor = this.defaultColor;
      this.formatModel.borderBottomColor = this.defaultColor;
      this.formatModel.borderRightColor = this.defaultColor;
      this.currentColor.colorString = this.defaultColor;
   }

   setNullSelectedBorder(): void {
      this.selectedBorder = {
         borderTop: false,
         borderLeft: false,
         borderBottom: false,
         borderRight: false
      };

      this.currentColor.colorString = this.defaultColor;
   }

   setAllSelectedBorder(): void {
      this.selectedBorder = {
         borderTop: true,
         borderLeft: true,
         borderBottom: true,
         borderRight: true
      };

      if(this.isSameBorderColor()) {
         this.currentColor.colorString = this.formatModel.borderTopColor;
      }
      else {
         this.currentColor.colorString = this.defaultColor;
      }
   }

   isDefaultBorder(): boolean {
      return this.formatModel.borderTopStyle == StyleConstants.THIN_LINE + "" &&
         this.formatModel.borderLeftStyle == StyleConstants.THIN_LINE + "" &&
         this.formatModel.borderBottomStyle == StyleConstants.THIN_LINE + "" &&
         this.formatModel.borderRightStyle == StyleConstants.THIN_LINE + "";
   }

   selectAll(): void {
      if(this.isToggleAll()) {
         this.setNullSelectedBorder();
      }
      else {
         this.setAllSelectedBorder();
      }
   }

   isSameBorderStyle(): boolean {
      return this.formatModel.borderTopStyle == this.formatModel.borderLeftStyle &&
         this.formatModel.borderTopStyle == this.formatModel.borderBottomStyle &&
         this.formatModel.borderTopStyle == this.formatModel.borderRightStyle;
   }

   isSameBorderColor(): boolean {
      if(!this.formatModel) {
         return true;
      }

      return this.formatModel.borderTopColor == this.formatModel.borderLeftColor &&
         this.formatModel.borderTopColor == this.formatModel.borderBottomColor &&
         this.formatModel.borderTopColor == this.formatModel.borderRightColor;
   }

   isToggleAll(): boolean {
      return this.selectedBorder.borderTop && this.selectedBorder.borderLeft &&
         this.selectedBorder.borderBottom && this.selectedBorder.borderRight;
   }


   isNullSelectedBorder(): boolean {
      return !this.selectedBorder.borderTop && !this.selectedBorder.borderLeft &&
         !this.selectedBorder.borderBottom && !this.selectedBorder.borderRight;
   }

   getCanvasSettings(style: string, context): void {
      context.lineWidth = 1;
      context.setLineDash([1, 0]);

      if(style == String(StyleConstants.MEDIUM_LINE)) {
         context.lineWidth = 2;
      }
      else if(style == String(StyleConstants.THICK_LINE)) {
         context.lineWidth = 3;
      }

      if(style == String(StyleConstants.DOT_LINE)) {
         context.setLineDash([2, 1]);
      }
      else if(style == String(StyleConstants.DASH_LINE)) {
         context.setLineDash([4, 3]);
      }
      else if(style == String(StyleConstants.MEDIUM_DASH)) {
         context.setLineDash([7, 7]);
      }
      else if(style == String(StyleConstants.LARGE_DASH)) {
         context.setLineDash([11, 11]);
      }
   }

   selectBorderStyle(borderStyle: any): void {
      this.selectedBorder = borderStyle;
      this.repaintBorder(this.currentColor.colorString);
   }
}
