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
import { GuiTool } from "../../common/util/gui-tool";
import { ColorPalette } from "./color-classes";

/**
 * The grids offered by the foreground and background color pickers. Which set is offered follows
 * the organization's Modern Visualization switch (GuiTool.isVizShell): an organization with the
 * switch off keeps the Office grids of the main branch, a modern one gets the grids below. A
 * picked color is stored as a plain hex, so which grid the editor shows changes what can be
 * clicked, not what an existing dashboard renders. The accessors below are the single selection
 * point; read them at use time, not into a static.
 *
 * Row 1 is a neutral ramp, row 2 the Modern palette's eight colors (VSChartPaletteDefaults
 * MODERN_HEAD), and rows 3 to 5 are lighter, lightest and darker steps of those eight, mixed in
 * OKLab toward white (35% and 65%) and toward black (35%).
 */
export class DefaultPalette {
   // the main branch's grids, offered when the modern switch is off
   private static readonly CLASSIC_PALETTE: ColorPalette = [
      ["#000000", "#993300", "#333300", "#003300", "#003366", "#000080", "#333399", "#333333"],
      ["#800000", "#ff6600", "#808000", "#008000", "#008080", "#0000ff", "#666699", "#808080"],
      ["#ff0000", "#ff9900", "#99cc00", "#339966", "#33cccc", "#3366ff", "#800080", "#969696"],
      ["#ff00ff", "#ffcc00", "#ffff00", "#00ff00", "#00ffff", "#00ccff", "#993366", "#c0c0c0"],
      ["#ff99cc", "#ffcc99", "#ffff99", "#ccffcc", "#ccffff", "#99ccff", "#cc99ff", "#ffffff"]];

   private static readonly CLASSIC_FG_WITH_TRANSPARENT: ColorPalette = [
      ["", "#000000", "#993300", "#003300", "#003366", "#000080", "#333399", "#333333"],
      DefaultPalette.CLASSIC_PALETTE[1], DefaultPalette.CLASSIC_PALETTE[2],
      DefaultPalette.CLASSIC_PALETTE[3], DefaultPalette.CLASSIC_PALETTE[4]];

   private static readonly CLASSIC_BG_WITH_TRANSPARENT: ColorPalette = [
      ["", "#ffffff", "#eeeeee", "#dddddd", "#cccccc", "#bbbbbb", "#aaaaaa", "#999999"],
      ["#e8efe8", "#ecebe6", "#fff8de", "#fffac3", "#faf1a2", "#f4f3b0", "#fee893", "#ffe19b"],
      ["#ffe4b7", "#fee4cb", "#fdcda7", "#fdd2c2", "#f9c8cb", "#f8cad7", "#feeae9", "#e9d0e5"],
      ["#c2a1da", "#ccb2d5", "#b6b2d7", "#aeb0d7", "#8ca4d4", "#d2e3f3", "#bae3f7", "#d6e9f8"],
      ["#dbf2f8", "#ceecec", "#c1e4dd", "#d0eadd", "#cce6bf", "#c5d9a6", "#dbe9c6", "#f0f6e8"]];

   private static readonly CLASSIC_BG_WITH_NO_TRANSPARENT: ColorPalette = [
      ["#ffffff", "#eeeeee", "#dddddd", "#cccccc", "#bbbbbb", "#aaaaaa", "#999999", "#888888"],
      DefaultPalette.CLASSIC_BG_WITH_TRANSPARENT[1], DefaultPalette.CLASSIC_BG_WITH_TRANSPARENT[2],
      DefaultPalette.CLASSIC_BG_WITH_TRANSPARENT[3], DefaultPalette.CLASSIC_BG_WITH_TRANSPARENT[4]];

   public static readonly MODERN_PALETTE: ColorPalette = [
      ["#ffffff", "#dddddd", "#bbbbbb", "#999999", "#777777", "#555555", "#333333", "#000000"],
      ["#0490ff", "#ff5a35", "#241c4f", "#03d9b3", "#9a2ddc", "#ffb020", "#e5197e", "#8ed604"],
      ["#77b9ff", "#ff9a81", "#67668b", "#8ae7cd", "#bd82ed", "#ffcd85", "#f77fa9", "#b6e681"],
      ["#b7daff", "#ffcabb", "#aaaac0", "#c4f3e4", "#dbbdf7", "#ffe5bf", "#ffbbd0", "#d7f2be"],
      ["#014e8f", "#8f2f19", "#0f0b28", "#017963", "#54147b", "#8f610d", "#800944", "#4d7701"]];

   // the same grid with a "no color" first cell; the neutral ramp keeps white and black and
   // drops one grey to make room
   public static readonly MODERN_FG_WITH_TRANSPARENT: ColorPalette = [
      ["", "#ffffff", "#dddddd", "#bbbbbb", "#999999", "#666666", "#333333", "#000000"],
      DefaultPalette.MODERN_PALETTE[1], DefaultPalette.MODERN_PALETTE[2],
      DefaultPalette.MODERN_PALETTE[3], DefaultPalette.MODERN_PALETTE[4]];

   public static get palette(): ColorPalette {
      return GuiTool.isVizShell() ? DefaultPalette.MODERN_PALETTE : DefaultPalette.CLASSIC_PALETTE;
   }

   public static chart: ColorPalette = [
      ["#518db9", "#b9dbf4", "#62a640", "#ade095", "#fc8f2a", "#fde3a7", "#d64541", "#fda7a5"],
      ["#9368be", "#be90d4", "#95a5a6", "#dadfe1", "#19b5fe", "#c5eff7", "#869530", "#c8d96f"],
      ["#a88637", "#d2b267", "#019875", "#68c3a3", "#99CCFF", "#999933", "#CC9933", "#006666"],
      ["#993300", "#666666", "#663366", "#CCCCCC", "#669999", "#CCCC66", "#CC6600", "#9999FF"],
      ["#0066CC", "#FFCC00", "#009999", "#99CC33", "#FF9900", "#66CCCC", "#339966", "#CCCC33"]];

   /**
    * The grid of a picker that is not bound to a chart series: the main branch's chart grid when
    * the modern switch is off, the neutral grid otherwise.
    */
   public static get picker(): ColorPalette {
      return GuiTool.isVizShell() ? DefaultPalette.MODERN_PALETTE : DefaultPalette.chart;
   }

   public static get fgWithTransparent(): ColorPalette {
      return GuiTool.isVizShell() ? DefaultPalette.MODERN_FG_WITH_TRANSPARENT
         : DefaultPalette.CLASSIC_FG_WITH_TRANSPARENT;
   }

   public static get bgWithTransparent(): ColorPalette {
      return GuiTool.isVizShell() ? DefaultPalette.MODERN_FG_WITH_TRANSPARENT
         : DefaultPalette.CLASSIC_BG_WITH_TRANSPARENT;
   }

   public static get bgWithNoTransparent(): ColorPalette {
      return GuiTool.isVizShell() ? DefaultPalette.MODERN_PALETTE
         : DefaultPalette.CLASSIC_BG_WITH_NO_TRANSPARENT;
   }
}
